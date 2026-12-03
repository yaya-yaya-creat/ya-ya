package me.rerere.rikkahub.data.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * 聚合源专用的网络层。
 *
 * 为什么需要它：这些采集站的域名在国内经常被 DNS 污染/阻断，
 * 系统解析直接抛 "Unable to resolve host"，但**域名本身是能连通的** ——
 * 只要把解析换成 DNS over HTTPS（阿里 223.5.5.5 / Cloudflare）就能立刻正常。
 * 这里给 OkHttp 换一个 DoH 解析器，失败再退回系统解析，不影响其它请求。
 */
object VideoNet {

    const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val dohClients = listOf(
        "https://223.5.5.5/resolve",
        "https://dns.alidns.com/resolve",
    )

    /** DoH 解析：查不到/超时 → 退回系统解析，绝不阻断请求 */
    val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname.isBlank()) return Dns.SYSTEM.lookup(hostname)
            // 已经是 IP 就不查
            if (hostname.matches(Regex("^[0-9.]+$"))) return Dns.SYSTEM.lookup(hostname)

            for (base in dohClients) {
                val ip = runCatching { query(base, hostname) }.getOrNull()
                if (!ip.isNullOrEmpty()) return ip
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private fun query(base: String, hostname: String): List<InetAddress>? {
        val req = Request.Builder()
            .url(base + "?name=" + hostname + "&type=A")
            .header("Accept", "application/dns-json")
            .header("User-Agent", UA)
            .build()
        val body = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
            .newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string() ?: return null
            }
        val answers = JSONObject(body).optJSONArray("Answer") ?: return null
        val out = mutableListOf<InetAddress>()
        for (i in 0 until answers.length()) {
            val ans = answers.optJSONObject(i) ?: continue
            if (ans.optInt("type") != 1) continue
            val ip = ans.optString("data")
            if (ip.isBlank()) continue
            runCatching { out += InetAddress.getByName(ip) }
        }
        return out.ifEmpty { null }
    }

    /** 搜索/抓页共用客户端：DoH 解析 + 短超时 + 跟随重定向 */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}
