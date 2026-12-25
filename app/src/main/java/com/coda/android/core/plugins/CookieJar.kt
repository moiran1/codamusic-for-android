package com.coda.android.core.plugins

import java.net.URI

data class CookieEntry(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expires: Long? = null
)

class CookieJar {
    private val entries = mutableListOf<CookieEntry>()

    @Synchronized
    fun list(domain: String? = null): List<CookieEntry> {
        val nowSec = System.currentTimeMillis() / 1000L
        entries.removeAll { it.expires != null && it.expires in 1..nowSec }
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
    }

    @Synchronized
    fun remove(name: String? = null, domain: String? = null) {
        if (name == null && domain == null) {
            entries.clear()
            return
        }
        val norm = domain?.let(::normalizeDomain)
        entries.removeAll {
            (name == null || it.name == name) && (norm == null || normalizeDomain(it.domain) == norm)
        }
    }

    @Synchronized
    fun buildCookieHeader(url: String): String {
        val host = extractHost(url) ?: return ""
        return list(host).joinToString("; ") { "${it.name}=${it.value}" }
    }

    @Synchronized
    fun applySetCookieHeaders(url: String, headers: List<String>) {
        val defaultDomain = extractHost(url) ?: ""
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
                remove(name, domain)
            } else {
                set(CookieEntry(name = name, value = value, domain = domain, path = path))
            }
        }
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
}
