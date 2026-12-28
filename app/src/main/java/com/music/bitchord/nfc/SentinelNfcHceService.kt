package com.music.bitchord.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import android.util.Log
import java.io.ByteArrayOutputStream

class SentinelNfcHceService : HostApduService() {
    private var activePayload: TapSharePayload? = null
    private var activePayloadBytes: ByteArray = ByteArray(0)
    private val incomingPeerBuffer = ByteArrayOutputStream()

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        val apdu = commandApdu ?: return NfcTapProtocol.SW_ERR
        if (NfcTapProtocol.isSelectAid(apdu)) {
            Log.i(TAG, "HCE SELECT AID")
            incomingPeerBuffer.reset()
            NfcTapController.pauseDualRoleBriefly()
            val payload = NfcTapController.prepareOutgoingPayload(applicationContext)
            activePayload = payload
            activePayloadBytes = payload.toJsonBytes()
            NfcTapController.onSenderContact(applicationContext)
            return NfcTapProtocol.SW_OK
        }
        if (apdu.size >= 4 && apdu[0] == NfcTapProtocol.CLA_SENTINEL) {
            return when (apdu[1]) {
                NfcTapProtocol.INS_GET_PAYLOAD -> {
                    val chunkIdx = apdu[2].toInt() and 0xFF
                    val offset = chunkIdx * NfcTapProtocol.CHUNK_SIZE
                    if (offset >= activePayloadBytes.size) {
                        NfcTapProtocol.SW_OK
                    } else {
                        val end = minOf(offset + NfcTapProtocol.CHUNK_SIZE, activePayloadBytes.size)
                        val slice = activePayloadBytes.copyOfRange(offset, end)
                        val sw = if (end < activePayloadBytes.size) NfcTapProtocol.SW_MORE else NfcTapProtocol.SW_OK
                        slice + sw
                    }
                }
                NfcTapProtocol.INS_ACK_BURST -> {
                    val lc = if (apdu.size >= 5) (apdu[4].toInt() and 0xFF) else 0
                    val receiverName = if (lc > 0 && apdu.size >= 5 + lc) {
                        String(apdu, 5, lc, Charsets.UTF_8).trim()
                    } else {
                        "Nearby phone"
                    }
                    Log.i(TAG, "HCE ACK_BURST from $receiverName")
                    NfcTapController.onSenderBurst(applicationContext, receiverName)
                    NfcTapProtocol.SW_OK
                }
                NfcTapProtocol.INS_PUT_PEER_PAYLOAD -> {
                    val hasMore = (apdu[3].toInt() and 0xFF) == 1
                    val lc = if (apdu.size >= 5) (apdu[4].toInt() and 0xFF) else 0
                    if (lc > 0 && apdu.size >= 5 + lc) {
                        incomingPeerBuffer.write(apdu, 5, lc)
                    }
                    if (!hasMore) {
                        val peerPayload = TapSharePayload.fromJsonBytes(incomingPeerBuffer.toByteArray())
                        incomingPeerBuffer.reset()
                        if (peerPayload != null) {
                            Log.i(TAG, "HCE EXCHANGE completed with ${peerPayload.senderName}")
                            NfcTapController.onExchangeBurst(
                                context = applicationContext,
                                myOutgoing = activePayload ?: NfcTapController.prepareOutgoingPayload(applicationContext),
                                peerIncoming = peerPayload,
                            )
                        } else {
                            NfcTapController.onSenderBurst(applicationContext, "Nearby phone")
                        }
                    }
                    NfcTapProtocol.SW_OK
                }
                NfcTapProtocol.INS_PUSH_ONE_WAY -> {
                    val hasMore = (apdu[3].toInt() and 0xFF) == 1
                    val lc = if (apdu.size >= 5) (apdu[4].toInt() and 0xFF) else 0
                    if (lc > 0 && apdu.size >= 5 + lc) {
                        incomingPeerBuffer.write(apdu, 5, lc)
                    }
                    if (!hasMore) {
                        val peerPayload = TapSharePayload.fromJsonBytes(incomingPeerBuffer.toByteArray())
                        incomingPeerBuffer.reset()
                        if (peerPayload != null) {
                            Log.i(TAG, "HCE PUSH_ONE_WAY received from ${peerPayload.senderName}")
                            NfcTapController.onOneWayReceived(applicationContext, peerPayload)
                        }
                    }
                    NfcTapProtocol.SW_OK
                }
                else -> NfcTapProtocol.SW_ERR
            }
        }
        return NfcTapProtocol.SW_ERR
    }

    override fun onDeactivated(reason: Int) {
        incomingPeerBuffer.reset()
        NfcTapController.onSenderDeactivated()
    }

    companion object {
        private const val TAG = "SentinelNfcHce"
    }
}
