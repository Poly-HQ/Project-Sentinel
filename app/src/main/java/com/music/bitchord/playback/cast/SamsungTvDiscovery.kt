package com.music.bitchord.playback.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class DiscoveredTv(
    val id: String,
    val name: String,
    val host: String,
    val model: String? = null,
    val isSamsung: Boolean = false,
)

object SamsungTvDiscovery {
    private const val PREFS = "sentinel_tv_tokens"
    private const val SSDP_ADDRESS = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val APP_NAME = "Sentinel"

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1600, TimeUnit.MILLISECONDS)
            .readTimeout(1600, TimeUnit.MILLISECONDS)
            .build()
    }

    private val tvSocketClient: OkHttpClient by lazy {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            },
        )
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, trustAll, SecureRandom())
        }
        OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAll[0] as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(3500, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun scanLanTvs(context: Context, timeoutMs: Long = 2_400L): List<DiscoveredTv> =
        withContext(Dispatchers.IO) {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("sentinel-tv-ssdp")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
            val locations = linkedSetOf<String>()
            val hostHints = linkedMapOf<String, Boolean>()
            try {
                DatagramSocket(null).use { socket ->
                    socket.reuseAddress = true
                    socket.soTimeout = 350
                    socket.bind(InetSocketAddress(0))
                    val target = InetAddress.getByName(SSDP_ADDRESS)
                    val targets = listOf(
                        "urn:samsung.com:device:RemoteControlReceiver:1",
                        "urn:schemas-upnp-org:device:MediaRenderer:1",
                        "urn:dial-multiscreen-org:service:dial:1",
                        "ssdp:all",
                    )
                    for (st in targets) {
                        val payload = buildString {
                            append("M-SEARCH * HTTP/1.1\r\n")
                            append("HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n")
                            append("MAN: \"ssdp:discover\"\r\n")
                            append("MX: 2\r\n")
                            append("ST: $st\r\n\r\n")
                        }.toByteArray(Charsets.US_ASCII)
                        runCatching { socket.send(DatagramPacket(payload, payload.size, target, SSDP_PORT)) }
                    }
                    val buf = ByteArray(4096)
                    val deadline = System.currentTimeMillis() + timeoutMs
                    while (System.currentTimeMillis() < deadline) {
                        val packet = DatagramPacket(buf, buf.size)
                        val received = runCatching {
                            socket.receive(packet)
                            true
                        }.getOrDefault(false)
                        if (!received) continue
                        val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                        val location = extractHeader(text, "LOCATION")
                        val host = packet.address?.hostAddress?.takeIf { it.isNotBlank() }
                        if (!location.isNullOrBlank()) {
                            locations.add(location)
                        }
                        if (host != null) {
                            val samsungHint = text.contains("samsung", ignoreCase = true) ||
                                text.contains("tizen", ignoreCase = true)
                            hostHints[host] = (hostHints[host] == true) || samsungHint
                        }
                    }
                }
            } finally {
                runCatching { if (lock?.isHeld == true) lock.release() }
            }

            val fromLocations = coroutineScope {
                locations.take(24).map { url ->
                    async { fetchDeviceInfo(url) }
                }.awaitAll().filterNotNull()
            }
            val merged = linkedMapOf<String, DiscoveredTv>()
            for (tv in fromLocations) {
                val existing = merged[tv.host]
                if (existing == null || (tv.isSamsung && !existing.isSamsung) || existing.name == existing.host) {
                    merged[tv.host] = tv
                }
            }
            val extraSamsungHosts = hostHints.keys.filter { it !in merged.keys || merged[it]?.isSamsung != true }
            val samsungChecked = coroutineScope {
                extraSamsungHosts.take(16).map { host ->
                    async { probeSamsungV2(host) }
                }.awaitAll().filterNotNull()
            }
            for (tv in samsungChecked) {
                merged[tv.host] = tv
            }
            merged.values
                .sortedWith(compareByDescending<DiscoveredTv> { it.isSamsung }.thenBy { it.name.lowercase() })
        }

    suspend fun launchUrlOnSamsungTv(
        context: Context,
        tv: DiscoveredTv,
        url: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedToken = prefs.getString("token_${tv.host}", null)
        val encodedName = Base64.encodeToString(APP_NAME.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val wssUrl = buildString {
            append("wss://${tv.host}:8002/api/v2/channels/samsung.remote.control?name=$encodedName")
            if (!savedToken.isNullOrBlank()) append("&token=$savedToken")
        }
        val wsUrl = "ws://${tv.host}:8001/api/v2/channels/samsung.remote.control?name=$encodedName"
        val first = tryLaunch(prefs, tv, wssUrl, url)
        if (first.isSuccess) return@withContext first
        val firstMsg = first.exceptionOrNull()?.message.orEmpty()
        if (firstMsg.contains("Allow", ignoreCase = true) || firstMsg.contains("denied", ignoreCase = true)) {
            return@withContext first
        }
        tryLaunch(prefs, tv, wsUrl, url)
    }

    private suspend fun tryLaunch(
        prefs: android.content.SharedPreferences,
        tv: DiscoveredTv,
        endpoint: String,
        targetUrl: String,
    ): Result<String> {
        val outcome = CompletableDeferred<Result<String>>()
        val request = Request.Builder().url(endpoint).build()
        var socket: WebSocket? = null
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                val event = json.optString("event")
                when (event) {
                    "ms.channel.connect" -> {
                        val token = json.optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }
                        if (token != null) {
                            prefs.edit().putString("token_${tv.host}", token).apply()
                        }
                        val launch = JSONObject().apply {
                            put("method", "ms.channel.emit")
                            put(
                                "params",
                                JSONObject().apply {
                                    put("event", "ed.apps.launch")
                                    put("to", "host")
                                    put(
                                        "data",
                                        JSONObject().apply {
                                            put("appId", "org.tizen.browser")
                                            put("action_type", "NATIVE_LAUNCH")
                                            put("metaTag", targetUrl)
                                        },
                                    )
                                },
                            )
                        }
                        webSocket.send(launch.toString())
                        outcome.complete(Result.success("Opened on ${tv.name}"))
                    }
                    "ms.channel.unauthorized" -> {
                        outcome.complete(Result.failure(IllegalStateException("Permission denied on ${tv.name}. Tap Allow on the TV and retry.")))
                    }
                    "ms.channel.timeOut" -> {
                        outcome.complete(Result.failure(IllegalStateException("Timed out waiting for Allow on ${tv.name}.")))
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!outcome.isCompleted) {
                    outcome.complete(Result.failure(t))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!outcome.isCompleted) {
                    outcome.complete(Result.failure(IllegalStateException("TV closed connection ($code)")))
                }
            }
        }
        return try {
            socket = tvSocketClient.newWebSocket(request, listener)
            val result = withTimeoutOrNull(14_000L) { outcome.await() }
                ?: Result.failure(IllegalStateException("Timed out waiting for ${tv.name}. Check the TV screen for an Allow prompt."))
            if (result.isSuccess) delay(350L)
            result
        } finally {
            runCatching { socket?.close(1000, "done") }
        }
    }

    private fun fetchDeviceInfo(location: String): DiscoveredTv? = runCatching {
        val uri = URI(location)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val req = Request.Builder().url(location).build()
        probeClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val xml = resp.body?.string().orEmpty()
            val friendly = extractTag(xml, "friendlyName")
            val manufacturer = extractTag(xml, "manufacturer")
            val model = extractTag(xml, "modelName")
            val udn = extractTag(xml, "UDN") ?: host
            val combined = "$friendly $manufacturer $model $xml".lowercase()
            val isSamsung = combined.contains("samsung") || combined.contains("tizen")
            val looksLikeTv = isSamsung ||
                combined.contains("smart tv") ||
                combined.contains("mediarenderer") ||
                combined.contains("webos") ||
                combined.contains("bravia") ||
                combined.contains("android tv") ||
                combined.contains("google tv") ||
                combined.contains("roku") ||
                combined.contains("crystal") ||
                combined.contains("qled") ||
                combined.contains("uhd") ||
                Regex("\\btv\\b").containsMatchIn(combined)
            if (!looksLikeTv) return null
            DiscoveredTv(
                id = udn,
                name = friendly?.takeIf { it.isNotBlank() } ?: model ?: host,
                host = host,
                model = model?.takeIf { it.isNotBlank() },
                isSamsung = isSamsung,
            )
        }
    }.getOrNull()

    private fun probeSamsungV2(host: String): DiscoveredTv? = runCatching {
        val req = Request.Builder().url("http://$host:8001/api/v2/").build()
        probeClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            val json = JSONObject(body)
            val device = json.optJSONObject("device") ?: return null
            val name = device.optString("name").ifBlank { json.optString("name") }.ifBlank { "Samsung TV" }
            val model = device.optString("modelName").ifBlank { null }
            val id = device.optString("id").ifBlank { host }
            DiscoveredTv(
                id = id,
                name = name,
                host = host,
                model = model,
                isSamsung = true,
            )
        }
    }.getOrNull()

    private fun extractHeader(response: String, header: String): String? {
        val prefix = "$header:"
        return response.lineSequence()
            .firstOrNull { it.startsWith(prefix, ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun extractTag(xml: String, tag: String): String? {
        val match = Regex("<$tag[^>]*>([^<]+)</$tag>", RegexOption.IGNORE_CASE).find(xml)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }
}
