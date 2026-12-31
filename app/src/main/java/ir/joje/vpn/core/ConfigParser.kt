package ir.joje.vpn.core

import android.util.Base64
import java.net.URLDecoder
import org.json.JSONObject

/** Detects and validates imported configs/subscriptions. No credentials bundled. */
object ConfigParser {

    fun detect(raw: String): CoreType? {
        val t = raw.trim()
        return when {
            t.startsWith("vless://") || t.startsWith("trojan://") ||
                t.startsWith("vmess://") || t.startsWith("ss://") ||
                t.startsWith("hysteria2://") || t.startsWith("hy2://") ||
                t.startsWith("tuic://") || t.startsWith("ssr://") -> CoreType.SING_BOX
            t.contains("[Interface]") && t.contains("[Peer]") -> CoreType.WIREGUARD
            t.contains("client") && (t.contains("remote ") || t.contains("<ca>")) -> CoreType.OPENVPN
            t.startsWith("{") -> CoreType.SING_BOX // sing-box JSON
            else -> null
        }
    }

    /** Subscription bodies are often base64 of newline-separated share links. */
    fun expandSubscription(body: String): List<String> {
        val t = body.trim()
        val decoded = try {
            String(Base64.decode(t, Base64.DEFAULT)).trim()
        } catch (e: Exception) { "" }
        val source = if (decoded.contains("://")) decoded else t
        return source.lines().map { it.trim() }.filter { it.contains("://") }
    }

    fun nameOf(link: String): String {
        val hash = link.substringAfter('#', "")
        if (hash.isNotEmpty()) return try {
            URLDecoder.decode(hash, "UTF-8")
        } catch (e: Exception) { hash }
        return link.substringBefore("://").uppercase() + " config"
    }

    /** Minimal sing-box outbound JSON from a share link (same logic as web prototype). */
    fun singBoxOutbound(link: String): JSONObject {
        val scheme = link.substringBefore("://")
        val rest = link.substringAfter("://").substringBefore('#')
        val query = rest.substringAfter('?', "")
        val main = rest.substringBefore('?')
        val params = query.split('&').filter { it.contains('=') }.associate {
            it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val user = main.substringBefore('@')
        val hostPort = main.substringAfter('@')
        val host = hostPort.substringBefore(':')
        val port = hostPort.substringAfter(':', "443").toIntOrNull() ?: 443
        val o = JSONObject()
        o.put("tag", "proxy"); o.put("server", host); o.put("server_port", port)
        when (scheme) {
            "vless" -> {
                o.put("type", "vless"); o.put("uuid", user)
                params["flow"]?.let { o.put("flow", it) }
                if (params["security"] == "reality") {
                    o.put("tls", JSONObject().put("enabled", true)
                        .put("server_name", params["sni"] ?: host)
                        .put("utls", JSONObject().put("enabled", true).put("fingerprint", params["fp"] ?: "chrome"))
                        .put("reality", JSONObject().put("enabled", true)
                            .put("public_key", params["pbk"] ?: "")
                            .put("short_id", params["sid"] ?: "")))
                } else if (params["security"] == "tls") {
                    o.put("tls", JSONObject().put("enabled", true).put("server_name", params["sni"] ?: host))
                }
                if (params["type"] == "ws") {
                    o.put("transport", JSONObject().put("type", "ws")
                        .put("path", params["path"] ?: "/")
                        .put("headers", JSONObject().put("Host", params["host"] ?: host)))
                }
            }
            "trojan" -> {
                o.put("type", "trojan"); o.put("password", URLDecoder.decode(user, "UTF-8"))
                o.put("tls", JSONObject().put("enabled", true).put("server_name", params["sni"] ?: host))
                if (params["type"] == "ws") {
                    o.put("transport", JSONObject().put("type", "ws").put("path", params["path"] ?: "/"))
                }
            }
            "hysteria2", "hy2" -> {
                o.put("type", "hysteria2"); o.put("password", URLDecoder.decode(user, "UTF-8"))
                o.put("tls", JSONObject().put("enabled", true).put("server_name", params["sni"] ?: host))
            }
            "ss" -> {
                // ss://base64(method:password)@host:port or ss://method:password@host:port
                val cred = try {
                    String(Base64.decode(user, Base64.URL_SAFE or Base64.NO_PADDING))
                } catch (e: Exception) { URLDecoder.decode(user, "UTF-8") }
                o.put("type", "shadowsocks")
                o.put("method", cred.substringBefore(':'))
                o.put("password", cred.substringAfter(':', ""))
            }
            "tuic" -> {
                o.put("type", "tuic")
                o.put("uuid", user.substringBefore(':'))
                o.put("password", URLDecoder.decode(user.substringAfter(':', ""), "UTF-8"))
                o.put("congestion_control", params["congestion_control"] ?: "bbr")
                o.put("tls", JSONObject().put("enabled", true).put("server_name", params["sni"] ?: host))
            }
            "vmess" -> {
                val j = JSONObject(String(Base64.decode(link.removePrefix("vmess://").substringBefore('#'), Base64.DEFAULT)))
                o.put("type", "vmess"); o.put("server", j.getString("add"))
                o.put("server_port", j.optInt("port", 443)); o.put("uuid", j.getString("id"))
                o.put("security", j.optString("scy", "auto")); o.put("alter_id", j.optInt("aid", 0))
                if (j.optString("tls") == "tls") o.put("tls", JSONObject().put("enabled", true)
                    .put("server_name", j.optString("sni", j.optString("host", j.getString("add")))))
                when (j.optString("net")) {
                    "ws" -> o.put("transport", JSONObject().put("type", "ws")
                        .put("path", j.optString("path", "/"))
                        .put("headers", JSONObject().put("Host", j.optString("host", j.getString("add")))))
                    "grpc" -> o.put("transport", JSONObject().put("type", "grpc")
                        .put("service_name", j.optString("path", "")))
                }
            }
            else -> throw IllegalArgumentException("پروتکل پشتیبانی نمی‌شود: $scheme")
        }
        return o
    }

    /** Full sing-box config with TUN inbound, ready for libbox once bundled. */
    fun singBoxConfig(link: String): String {
        val root = JSONObject()
        root.put("log", JSONObject().put("level", "info"))
        root.put("dns", JSONObject().put("servers",
            org.json.JSONArray().put(JSONObject().put("tag", "remote").put("address", "https://1.1.1.1/dns-query").put("detour", "proxy"))))
        root.put("inbounds", org.json.JSONArray().put(
            JSONObject().put("type", "tun").put("tag", "tun-in")
                .put("address", org.json.JSONArray().put("172.19.0.1/30"))
                .put("auto_route", true).put("strict_route", true).put("stack", "mixed")))
        root.put("outbounds", org.json.JSONArray()
            .put(singBoxOutbound(link))
            .put(JSONObject().put("type", "direct").put("tag", "direct"))
            .put(JSONObject().put("type", "dns").put("tag", "dns-out")))
        root.put("route", JSONObject().put("final", "proxy").put("auto_detect_interface", true)
            .put("rules", org.json.JSONArray()
                .put(JSONObject().put("protocol", "dns").put("outbound", "dns-out"))
                .put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
                .put(JSONObject().put("domain_suffix", org.json.JSONArray().put(".ir")).put("outbound", "direct"))))
        return root.toString(2)
    }
}
