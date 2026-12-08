package com.purrsi.live

import android.content.Context
import com.purrsi.data.PurrsiPreferences
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Process-wide Region-Safe Network Engine (v8.0):
 * - Forces IPv4 preference (fixes Google Gemini IPv6 "User location is not supported" false-positives)
 * - Encrypted DNS-over-HTTPS (Cloudflare 1.1.1.1 + Google 8.8.8.8) fallback against ISP DNS poisoning
 * - Clean US locale headers (Accept-Language: en-US) with zero client GeoIP header leaks
 * - Optional local/remote SOCKS5 or HTTP proxy support (e.g. 127.0.0.1:10808)
 */
object DexNetwork {
    private val sharedPool = ConnectionPool(6, 5, TimeUnit.MINUTES) // v13.13: keep warm TLS between voice turns
    private val dnsCache = ConcurrentHashMap<String, List<InetAddress>>()

    private val bootstrapDohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /**
     * IPv4-First + DNS-over-HTTPS Resilient Resolver
     */
    val ipv4AndDohDns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            // 1) System DNS with strict IPv4 priority
            runCatching {
                val sys = Dns.SYSTEM.lookup(hostname)
                if (sys.isNotEmpty()) {
                    val v4 = sys.filterIsInstance<Inet4Address>()
                    val ordered = if (v4.isNotEmpty()) v4 + sys.filterNot { it is Inet4Address } else sys
                    // Guard against bogus ISP sinkhole IPs (10.10.34.*, 0.0.0.0, 127.*)
                    val clean = ordered.filterNot { addr ->
                        val h = addr.hostAddress ?: ""
                        h == "0.0.0.0" || h.startsWith("10.10.34.") || (h.startsWith("127.") && hostname != "localhost" && hostname != "127.0.0.1")
                    }
                    if (clean.isNotEmpty()) {
                        dnsCache[hostname] = clean
                        return clean
                    }
                }
            }

            // 2) Cached clean resolution
            dnsCache[hostname]?.takeIf { it.isNotEmpty() }?.let { return it }

            // 3) Encrypted DNS-over-HTTPS (Cloudflare 1.1.1.1 -> Google 8.8.8.8)
            val dohEndpoints = listOf(
                "https://1.1.1.1/dns-query?name=$hostname&type=A",
                "https://8.8.8.8/resolve?name=$hostname&type=A"
            )
            for (url in dohEndpoints) {
                runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "application/dns-json")
                        .build()
                    bootstrapDohClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val root = JSONObject(resp.body?.string().orEmpty())
                            val answers = root.optJSONArray("Answer")
                            if (answers != null) {
                                val resolved = ArrayList<InetAddress>()
                                for (i in 0 until answers.length()) {
                                    val ans = answers.optJSONObject(i) ?: continue
                                    if (ans.optInt("type") == 1) {
                                        val ip = ans.optString("data", "").trim()
                                        if (ip.isNotBlank()) {
                                            val parts = ip.split(".")
                                            if (parts.size == 4) {
                                                val bytes = ByteArray(4) { idx -> parts[idx].toInt().toByte() }
                                                resolved.add(InetAddress.getByAddress(hostname, bytes))
                                            }
                                        }
                                    }
                                }
                                if (resolved.isNotEmpty()) {
                                    dnsCache[hostname] = resolved
                                    return resolved
                                }
                            }
                        }
                    }
                }
            }

            throw UnknownHostException("Unable to resolve $hostname via System DNS or DoH")
        }
    }

    private val regionCleanInterceptor = Interceptor { chain ->
        val orig = chain.request()
        val req = orig.newBuilder()
            .header("Accept-Language", "en-US,en;q=0.9")
            .removeHeader("X-Forwarded-For")
            .removeHeader("X-Real-IP")
            .removeHeader("CF-Connecting-IP")
            .removeHeader("CF-IPCountry")
            .build()
        chain.proceed(req)
    }

    val restClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedPool)
            .dns(ipv4AndDohDns)
            .addInterceptor(regionCleanInterceptor)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(42, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val wsClient: OkHttpClient by lazy {
        restClient.newBuilder()
            .connectTimeout(9, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    fun clientForContext(context: Context, isWebSocket: Boolean = false): OkHttpClient {
        val base = if (isWebSocket) wsClient else restClient
        val customProxy = PurrsiPreferences.getCustomProxyHostPort(context)
        if (customProxy.isBlank()) return base

        return runCatching {
            val isSocks = customProxy.startsWith("socks", ignoreCase = true)
            val cleaned = customProxy
                .replace(Regex("^(socks5h?|socks|https?|tcp)://", RegexOption.IGNORE_CASE), "")
                .trim()
            val host = cleaned.substringBeforeLast(":").trim()
            val port = cleaned.substringAfterLast(":", "10808").trim().toIntOrNull() ?: 10808
            if (host.isBlank()) return base
            val proxyType = if (isSocks) Proxy.Type.SOCKS else Proxy.Type.HTTP
            base.newBuilder()
                .proxy(Proxy(proxyType, InetSocketAddress(host, port)))
                .build()
        }.getOrDefault(base)
    }
}
