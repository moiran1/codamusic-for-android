package com.coda.android.core.plugins

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

data class CookieEntry(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expires: Long? = null
)

class CookieJar(private val prefs: SharedPreferences? = null) {
    private val entries = mutableListOf<CookieEntry>()

    init {
        load()
    }

    private fun load() {
        val raw = prefs?.getString(KEY_COOKIES, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name")
                if (name.isBlank()) continue
                entries.add(
                    CookieEntry(
                        name = name,
                        value = o.optString("value"),
                        domain = normalizeDomain(o.optString("domain")),
                        path = o.optString("path", "/"),
                        expires = if (o.has("expires") && !o.isNull("expires")) o.optLong("expires") else null
                    )
                )
            }
        }
    }

    private fun persist() {
        val p = prefs ?: return
        runCatching {
            val arr = JSONArray()
            for (c in entries) {
                arr.put(
                    JSONObject()
                        .put("name", c.name)
                        .put("value", c.value)
                        .put("domain", c.domain)
                        .put("path", c.path)
                        .apply { c.expires?.let { put("expires", it) } }
                )
            }
            p.edit().putString(KEY_COOKIES, arr.toString()).apply()
        }
    }

    @Synchronized
    fun list(domain: String? = null): List<CookieEntry> {
        val nowSec = System.currentTimeMillis() / 1000L
        val removed = entries.removeAll { it.expires != null && it.expires in 1..nowSec }
        if (removed) persist()
        if (domain.isNullOrBlank()) return entries.toList()
        val norm = normalizeDomain(domain)
        return entries.filter { domainMatches(norm, normalizeDomain(it.domain)) }
    }

    @Synchronized
    fun set(entry: CookieEntry) {
        if (entry.name.isBlank()) return
        val normDomain = normalizeDomain(entry.domain)
        entries.removeAll { it.name == entry.name && normalizeDomain(it.domain) == normDomain }
        entries.add(entry.copy(domain = normDomain))
        persist()
    }

    @Synchronized
    fun remove(name: String? = null, domain: String? = null) {
        val changed = if (name == null && domain == null) {
            val had = entries.isNotEmpty()
            entries.clear()
            had
        } else {
            val norm = domain?.let(::normalizeDomain)
            entries.removeAll {
                (name == null || it.name == name) && (norm == null || normalizeDomain(it.domain) == norm)
            }
        }
        if (changed) persist()
    }

    @Synchronized
    fun buildCookieHeader(url: String): String {
        val host = extractHost(url) ?: return ""
        return list(host).joinToString("; ") { "${it.name}=${it.value}" }
    }

    @Synchronized
    fun applySetCookieHeaders(url: String, headers: List<String>) {
        val defaultDomain = extractHost(url) ?: ""
        var dirty = false
        for (raw in headers) {
            val parts = raw.split(';').map(String::trim)
            if (parts.isEmpty()) continue
            val pair = parts[0]
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val name = pair.substring(0, eq).trim()
            val value = pair.substring(eq + 1).trim()
            var domain = defaultDomain
            var path = "/"
            for (i in 1 until parts.size) {
                val attr = parts[i]
                val aEq = attr.indexOf('=')
                if (aEq <= 0) continue
                val ak = attr.substring(0, aEq).trim().lowercase()
                val av = attr.substring(aEq + 1).trim()
                if (ak == "domain" && av.isNotBlank()) domain = normalizeDomain(av)
                if (ak == "path" && av.isNotBlank()) path = av
            }
            if (value.isEmpty()) {
                entries.removeAll { it.name == name && normalizeDomain(it.domain) == normalizeDomain(domain) }
                dirty = true
            } else {
                val normDomain = normalizeDomain(domain)
                entries.removeAll { it.name == name && normalizeDomain(it.domain) == normDomain }
                entries.add(CookieEntry(name = name, value = value, domain = normDomain, path = path))
                dirty = true
            }
        }
        if (dirty) persist()
    }

    private fun extractHost(url: String): String? = try {
        URI(url).host?.lowercase()
    } catch (_: Exception) {
        null
    }

    private fun normalizeDomain(d: String): String = d.trim().lowercase().trimStart('.')

    private fun domainMatches(host: String, cookieDomain: String): Boolean {
        if (cookieDomain.isEmpty()) return false
        return host == cookieDomain || host.endsWith(".$cookieDomain")
    }

    companion object {
        private const val KEY_COOKIES = "saved_cookies_json"
    }
}
