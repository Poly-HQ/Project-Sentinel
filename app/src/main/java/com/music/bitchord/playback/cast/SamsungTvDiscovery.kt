package com.music.bitchord.playback.cast

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.util.Base64
import android.util.Log
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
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
    private const val TAG = "SentinelTvCast"
    private const val PREFS = "sentinel_tv_tokens"
    private const val SSDP_ADDRESS = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val APP_NAME = "Sentinel"
    private const val BROWSER_APP_ID = "org.tizen.browser"
    private const val PAIR_TIMEOUT_MS = 30_000L

    private fun decodeEntities(raw: String): String =
        HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().trim()

    private fun findWifiNetwork(context: Context): Network? {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        return runCatching {
            cm.allNetworks.firstOrNull { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        }.getOrNull()
    }

    private fun findWifiInterfaceAndAddress(): Pair<NetworkInterface, Inet4Address>? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val ordered = ifaces
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { iface ->
                val name = iface.name.lowercase()
                when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("ap") -> 1
                    name.startsWith("eth") -> 2
                    name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") -> 4
                    else -> 3
                }
            }
        for (iface in ordered) {
            val addr = iface.inetAddresses.toList()
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            if (addr != null) return@runCatching iface to addr
        }
        null
    }.getOrNull()

    private fun buildProbeClient(
        wifiNetwork: Network?,
        connectMs: Long = 1600L,
        readMs: Long = 1600L,
    ): OkHttpClient = OkHttpClient.Builder().apply {
        if (wifiNetwork != null) socketFactory(wifiNetwork.socketFactory)
        connectTimeout(connectMs, TimeUnit.MILLISECONDS)
        readTimeout(readMs, TimeUnit.MILLISECONDS)
    }.build()

    private fun buildTvSocketClient(wifiNetwork: Network?): OkHttpClient {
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
        return OkHttpClient.Builder().apply {
            if (wifiNetwork != null) socketFactory(wifiNetwork.socketFactory)
            sslSocketFactory(sslContext.socketFactory, trustAll[0] as X509TrustManager)
            hostnameVerifier { _, _ -> true }
            connectTimeout(4000, TimeUnit.MILLISECONDS)
            readTimeout(0, TimeUnit.MILLISECONDS)
            pingInterval(10, TimeUnit.SECONDS)
        }.build()
    }

    suspend fun scanLanTvs(context: Context, timeoutMs: Long = 2_400L): List<DiscoveredTv> =
        withContext(Dispatchers.IO) {
            val wifiNetwork = findWifiNetwork(context)
            val wifiPair = findWifiInterfaceAndAddress()
            val wifiIface = wifiPair?.first
            val wifiAddr = wifiPair?.second
            val probeClient = buildProbeClient(wifiNetwork)
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("sentinel-tv-ssdp")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
            val locations = linkedSetOf<String>()
            val hostHints = linkedMapOf<String, Boolean>()
            try {
                val socket: DatagramSocket = if (wifiIface != null && wifiAddr != null) {
                    MulticastSocket(null).apply {
                        reuseAddress = true
                        soTimeout = 350
                        bind(InetSocketAddress(wifiAddr, 0))
                        runCatching { networkInterface = wifiIface }
                    }
                } else {
                    DatagramSocket(null).apply {
                        reuseAddress = true
                        soTimeout = 350
                        bind(InetSocketAddress(0))
                    }
                }
                socket.use { s ->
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
                        runCatching { s.send(DatagramPacket(payload, payload.size, target, SSDP_PORT)) }
                    }
                    val buf = ByteArray(4096)
                    val deadline = System.currentTimeMillis() + timeoutMs
                    while (System.currentTimeMillis() < deadline) {
                        val packet = DatagramPacket(buf, buf.size)
                        val received = runCatching {
                            s.receive(packet)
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
                    async { fetchDeviceInfo(probeClient, url) }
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
                    async { probeSamsungV2(probeClient, host) }
                }.awaitAll().filterNotNull()
            }
            for (tv in samsungChecked) {
                merged[tv.host] = tv
            }
            if (merged.values.none { it.isSamsung } && wifiAddr != null) {
                val ownIp = wifiAddr.hostAddress.orEmpty()
                val prefix = ownIp.substringBeforeLast('.', "")
                val ownOctet = ownIp.substringAfterLast('.', "").toIntOrNull() ?: -1
                if (prefix.isNotBlank()) {
                    Log.i(TAG, "SSDP found no Samsung TV; sweeping $prefix.1-254:8001")
                    val sweepClient = buildProbeClient(wifiNetwork, connectMs = 350L, readMs = 600L)
                    val semaphore = Semaphore(48)
                    val swept = coroutineScope {
                        (1..254)
                            .filter { it != ownOctet }
                            .map { octet ->
                                async {
                                    semaphore.withPermit {
                                        probeSamsungV2(sweepClient, "$prefix.$octet")
                                    }
                                }
                            }
                            .awaitAll()
                            .filterNotNull()
                    }
                    for (tv in swept) {
                        merged[tv.host] = tv
                    }
                }
            }
            Log.i(TAG, "Scan finished: ${merged.size} TV(s) found")
            merged.values
                .sortedWith(compareByDescending<DiscoveredTv> { it.isSamsung }.thenBy { it.name.lowercase() })
        }

    suspend fun launchUrlOnSamsungTv(
        context: Context,
        tv: DiscoveredTv,
        url: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wifiNetwork = findWifiNetwork(context)
        val wsClient = buildTvSocketClient(wifiNetwork)
        val probeClient = buildProbeClient(wifiNetwork)
        val encodedName = Base64.encodeToString(APP_NAME.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        fun wssEndpoint(token: String?): String = buildString {
            append("wss://${tv.host}:8002/api/v2/channels/samsung.remote.control?name=$encodedName")
            if (!token.isNullOrBlank()) append("&token=$token")
        }

        val wsEndpoint = "ws://${tv.host}:8001/api/v2/channels/samsung.remote.control?name=$encodedName"

        val initialToken = prefs.getString("token_${tv.host}", null)
        var connected = tryLaunch(
            client = wsClient,
            prefs = prefs,
            tv = tv,
            endpoint = wssEndpoint(initialToken),
            targetUrl = url,
            actionType = "NATIVE_LAUNCH",
            hadToken = !initialToken.isNullOrBlank(),
        )
        if (connected.isFailure) {
            val msg = connected.exceptionOrNull()?.message.orEmpty()
            if (msg.contains("Allow", ignoreCase = true) || msg.contains("denied", ignoreCase = true) || msg.contains("Timed out", ignoreCase = true)) {
                return@withContext connected
            }
            Log.i(TAG, "WSS failed ($msg); falling back to WS :8001")
            connected = tryLaunch(
                client = wsClient,
                prefs = prefs,
                tv = tv,
                endpoint = wsEndpoint,
                targetUrl = url,
                actionType = "NATIVE_LAUNCH",
                hadToken = !initialToken.isNullOrBlank(),
            )
            if (connected.isFailure) return@withContext connected
        }

        delay(700L)
        if (isBrowserRunning(probeClient, tv.host)) {
            Log.i(TAG, "Browser confirmed running after NATIVE_LAUNCH")
            return@withContext Result.success("Opened on ${tv.name}")
        }

        val savedToken = prefs.getString("token_${tv.host}", null)
        if (!savedToken.isNullOrBlank()) {
            Log.i(TAG, "Browser not visible yet; retrying NATIVE_LAUNCH with saved token")
            tryLaunch(
                client = wsClient,
                prefs = prefs,
                tv = tv,
                endpoint = wssEndpoint(savedToken),
                targetUrl = url,
                actionType = "NATIVE_LAUNCH",
                hadToken = true,
            )
            delay(700L)
            if (isBrowserRunning(probeClient, tv.host)) {
                Log.i(TAG, "Browser confirmed running after token NATIVE_LAUNCH")
                return@withContext Result.success("Opened on ${tv.name}")
            }

            Log.i(TAG, "Browser not visible yet; retrying DEEP_LINK with saved token")
            tryLaunch(
                client = wsClient,
                prefs = prefs,
                tv = tv,
                endpoint = wssEndpoint(savedToken),
                targetUrl = url,
                actionType = "DEEP_LINK",
                hadToken = true,
            )
            delay(700L)
            if (isBrowserRunning(probeClient, tv.host)) {
                Log.i(TAG, "Browser confirmed running after DEEP_LINK")
                return@withContext Result.success("Opened on ${tv.name}")
            }
        }

        if (restLaunchBrowser(probeClient, tv.host)) {
            Log.i(TAG, "REST POST launched TV browser")
            return@withContext Result.success("Opened TV browser on ${tv.name} — type URL or scan QR if needed")
        }

        Result.failure(IllegalStateException("Paired with ${tv.name}, but Tizen blocked auto-launch. Open the URL/QR above in Samsung Internet."))
    }

    private suspend fun tryLaunch(
        client: OkHttpClient,
        prefs: SharedPreferences,
        tv: DiscoveredTv,
        endpoint: String,
        targetUrl: String,
        actionType: String,
        hadToken: Boolean,
    ): Result<String> {
        val connected = CompletableDeferred<Result<String?>>()
        val reply = CompletableDeferred<String>()
        val sentLaunch = java.util.concurrent.atomic.AtomicBoolean(false)
        val request = Request.Builder().url(endpoint).build()
        var socket: WebSocket? = null
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.i(TAG, "WS open ${response.code} -> $endpoint")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                Log.i(TAG, "WS msg: $text")
                if (sentLaunch.get() && !reply.isCompleted) {
                    reply.complete(text)
                }
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return
                val event = json.optString("event")
                when (event) {
                    "ms.channel.connect" -> {
                        val token = json.optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }
                        if (token != null) {
                            prefs.edit().putString("token_${tv.host}", token).apply()
                            Log.i(TAG, "Saved pairing token for ${tv.host}")
                        }
                        if (!connected.isCompleted) connected.complete(Result.success(token))
                    }
                    "ms.channel.unauthorized" -> {
                        if (!connected.isCompleted) {
                            connected.complete(Result.failure(IllegalStateException("Permission denied on ${tv.name}. Tap Allow on the TV and retry.")))
                        }
                    }
                    "ms.channel.timeOut" -> {
                        if (!connected.isCompleted) {
                            connected.complete(Result.failure(IllegalStateException("Timed out waiting for Allow on ${tv.name}.")))
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.i(TAG, "WS failure (${response?.code}): ${t.message}")
                if (!connected.isCompleted) {
                    connected.complete(Result.failure(t))
                }
                if (!reply.isCompleted) reply.complete("failure:${t.message}")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.i(TAG, "WS closed $code: $reason")
                if (!connected.isCompleted) {
                    connected.complete(Result.failure(IllegalStateException("TV closed connection ($code)")))
                }
                if (!reply.isCompleted) reply.complete("closed:$code")
            }
        }
        return try {
            socket = client.newWebSocket(request, listener)
            val connectResult = withTimeoutOrNull(PAIR_TIMEOUT_MS) { connected.await() }
                ?: return Result.failure(IllegalStateException("Timed out waiting for ${tv.name}. Check the TV screen for an Allow prompt."))
            if (connectResult.isFailure) {
                return Result.failure(connectResult.exceptionOrNull() ?: IllegalStateException("TV connection failed"))
            }
            if (!hadToken) delay(700L)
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
                                put("appId", BROWSER_APP_ID)
                                put("action_type", actionType)
                                put("metaTag", targetUrl)
                            },
                        )
                    },
                )
            }
            sentLaunch.set(true)
            val payload = launch.toString()
            Log.i(TAG, "WS send ($actionType): $payload")
            socket.send(payload)
            val followUp = withTimeoutOrNull(2_000L) { reply.await() }
            if (followUp != null) Log.i(TAG, "WS launch reply ($actionType): $followUp")
            Result.success("Sent $actionType to ${tv.name}")
        } finally {
            runCatching { socket?.close(1000, "done") }
        }
    }

    private fun isBrowserRunning(client: OkHttpClient, host: String): Boolean = runCatching {
        val req = Request.Builder().url("http://$host:8001/api/v2/applications/$BROWSER_APP_ID").build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            Log.i(TAG, "GET browser status ${resp.code}: $body")
            if (!resp.isSuccessful) return@runCatching false
            val json = JSONObject(body)
            json.optBoolean("visible") || json.optBoolean("running")
        }
    }.getOrDefault(false)

    private fun restLaunchBrowser(client: OkHttpClient, host: String): Boolean = runCatching {
        val req = Request.Builder()
            .url("http://$host:8001/api/v2/applications/$BROWSER_APP_ID")
            .post(ByteArray(0).toRequestBody(null))
            .build()
        client.newCall(req).execute().use { resp ->
            Log.i(TAG, "POST browser launch ${resp.code}: ${resp.body?.string().orEmpty()}")
            resp.isSuccessful
        }
    }.getOrDefault(false)

    private fun fetchDeviceInfo(client: OkHttpClient, location: String): DiscoveredTv? = runCatching {
        val uri = URI(location)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val req = Request.Builder().url(location).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val xml = resp.body?.string().orEmpty()
            val friendly = extractTag(xml, "friendlyName")?.let(::decodeEntities)
            val manufacturer = extractTag(xml, "manufacturer")?.let(::decodeEntities)
            val model = extractTag(xml, "modelName")?.let(::decodeEntities)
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

    private fun probeSamsungV2(client: OkHttpClient, host: String): DiscoveredTv? = runCatching {
        val req = Request.Builder().url("http://$host:8001/api/v2/").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            val json = JSONObject(body)
            val device = json.optJSONObject("device") ?: return null
            val rawName = device.optString("name").ifBlank { json.optString("name") }.ifBlank { "Samsung TV" }
            val rawModel = device.optString("modelName").ifBlank { null }
            val name = decodeEntities(rawName).ifBlank { "Samsung TV" }
            val model = rawModel?.let(::decodeEntities)?.takeIf { it.isNotBlank() }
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
