package com.music.bitchord.nfc

import org.json.JSONObject

data class TapSharePayload(
    val version: Int = 1,
    val mode: String = MODE_TRACK,
    val videoId: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String = "",
    val posMs: Long = 0L,
    val playing: Boolean = false,
    val sentAtMs: Long = System.currentTimeMillis(),
    val browseId: String = "",
    val browseTitle: String = "",
    val browseSubtitle: String = "",
    val browseType: String = "",
    val partyCode: String = "",
    val partyServer: String = "",
    val lanSyncUrl: String = "",
    val senderName: String = "",
    val accentHex: String = "#A855F7",
    val secondaryHex: String = "#38BDF8",
) {
    fun toJsonBytes(): ByteArray = JSONObject()
        .put("v", version)
        .put("m", mode)
        .put("vid", videoId)
        .put("t", title)
        .put("a", artist)
        .put("art", artworkUrl)
        .put("pos", posMs)
        .put("pl", playing)
        .put("ts", sentAtMs)
        .put("bid", browseId)
        .put("bt", browseTitle)
        .put("bs", browseSubtitle)
        .put("bty", browseType)
        .put("pc", partyCode)
        .put("ps", partyServer)
        .put("sync", lanSyncUrl)
        .put("sn", senderName)
        .put("c0", accentHex)
        .put("c1", secondaryHex)
        .toString()
        .toByteArray(Charsets.UTF_8)

    companion object {
        const val MODE_TRACK = "track"
        const val MODE_DETAIL = "detail"
        const val MODE_PARTY = "party"

        fun fromJsonBytes(bytes: ByteArray): TapSharePayload? = runCatching {
            val j = JSONObject(String(bytes, Charsets.UTF_8))
            TapSharePayload(
                version = j.optInt("v", 1),
                mode = j.optString("m", MODE_TRACK),
                videoId = j.optString("vid"),
                title = j.optString("t"),
                artist = j.optString("a"),
                artworkUrl = j.optString("art"),
                posMs = j.optLong("pos", 0L),
                playing = j.optBoolean("pl", false),
                sentAtMs = j.optLong("ts", System.currentTimeMillis()),
                browseId = j.optString("bid"),
                browseTitle = j.optString("bt"),
                browseSubtitle = j.optString("bs"),
                browseType = j.optString("bty"),
                partyCode = j.optString("pc"),
                partyServer = j.optString("ps"),
                lanSyncUrl = j.optString("sync"),
                senderName = j.optString("sn"),
                accentHex = j.optString("c0", "#A855F7").ifBlank { "#A855F7" },
                secondaryHex = j.optString("c1", "#38BDF8").ifBlank { "#38BDF8" },
            )
        }.getOrNull()
    }
}

object NfcTapProtocol {
    val AID: ByteArray = byteArrayOf(
        0xF0.toByte(),
        0x53, 0x45, 0x4E, 0x54, 0x49, 0x4E, 0x45, 0x4C,
        0x01,
    )

    val SELECT_APDU: ByteArray = byteArrayOf(
        0x00,
        0xA4.toByte(),
        0x04,
        0x00,
        AID.size.toByte(),
    ) + AID + byteArrayOf(0x00)

    const val CLA_SENTINEL: Byte = 0x80.toByte()
    const val INS_GET_PAYLOAD: Byte = 0x01
    const val INS_ACK_BURST: Byte = 0x02
    const val INS_PUT_PEER_PAYLOAD: Byte = 0x03
    const val INS_PUSH_ONE_WAY: Byte = 0x04

    val SW_OK: ByteArray = byteArrayOf(0x90.toByte(), 0x00)
    val SW_MORE: ByteArray = byteArrayOf(0x61, 0x00)
    val SW_ERR: ByteArray = byteArrayOf(0x6F, 0x00)
    const val CHUNK_SIZE = 180

    fun isSelectAid(apdu: ByteArray): Boolean {
        if (apdu.size < 5 + AID.size) return false
        if (apdu[0] != 0x00.toByte() || apdu[1] != 0xA4.toByte() || apdu[2] != 0x04.toByte()) return false
        val lc = apdu[4].toInt() and 0xFF
        if (lc != AID.size || apdu.size < 5 + lc) return false
        for (i in AID.indices) {
            if (apdu[5 + i] != AID[i]) return false
        }
        return true
    }

    fun getPayloadApdu(chunkIndex: Int): ByteArray = byteArrayOf(
        CLA_SENTINEL,
        INS_GET_PAYLOAD,
        (chunkIndex and 0xFF).toByte(),
        0x00,
        0x00,
    )

    fun ackBurstApdu(receiverName: String): ByteArray {
        val data = receiverName.take(48).toByteArray(Charsets.UTF_8)
        return byteArrayOf(
            CLA_SENTINEL,
            INS_ACK_BURST,
            0x00,
            0x00,
            data.size.toByte(),
        ) + data
    }

    fun putPeerPayloadApdu(chunkIndex: Int, hasMore: Boolean, chunk: ByteArray): ByteArray =
        byteArrayOf(
            CLA_SENTINEL,
            INS_PUT_PEER_PAYLOAD,
            (chunkIndex and 0xFF).toByte(),
            if (hasMore) 0x01 else 0x00,
            chunk.size.toByte(),
        ) + chunk

    fun pushOneWayApdu(chunkIndex: Int, hasMore: Boolean, chunk: ByteArray): ByteArray =
        byteArrayOf(
            CLA_SENTINEL,
            INS_PUSH_ONE_WAY,
            (chunkIndex and 0xFF).toByte(),
            if (hasMore) 0x01 else 0x00,
            chunk.size.toByte(),
        ) + chunk

    fun statusOk(resp: ByteArray): Boolean =
        resp.size >= 2 && resp[resp.size - 2] == 0x90.toByte() && resp[resp.size - 1] == 0x00.toByte()

    fun statusMore(resp: ByteArray): Boolean =
        resp.size >= 2 && resp[resp.size - 2] == 0x61.toByte()

    fun stripSw(resp: ByteArray): ByteArray =
        if (resp.size >= 2) resp.copyOfRange(0, resp.size - 2) else ByteArray(0)
}
