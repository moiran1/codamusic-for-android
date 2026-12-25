package com.coda.android.core.plugins

import com.coda.android.core.model.PluginManifest
import com.coda.android.core.model.PluginSourceDecl
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.zip.ZipInputStream

data class PluginSourceIndexItem(
    val id: String = "",
    val name: String = "",
    val version: String = "",
    val url: String = "",
    val description: String = ""
)

data class UnpackedCodaPlugin(
    val manifest: PluginManifest,
    val scriptSource: String,
    val localesJson: String = "{}"
)

object PluginManifestValidator {
    fun parseManifest(rawJson: String): PluginManifest {
        val obj = JSONObject(rawJson)
        val id = obj.optString("id").trim()
        val name = obj.optString("name", id).trim()
        val version = obj.optString("version", "0.1.0").trim()
        require(id.isNotEmpty()) { "plugin.json 缺少 id" }
        require(name.isNotEmpty()) { "plugin.json 缺少 name" }

        val permissions = readStringList(obj.optJSONArray("permissions"))
        val hosts = readStringList(obj.optJSONArray("hosts"))
        val secrets = readStringList(obj.optJSONArray("secrets"))

        val sources = mutableListOf<PluginSourceDecl>()
        val rawSources = obj.optJSONArray("sources")
        if (rawSources != null) {
            for (i in 0 until rawSources.length()) {
                val s = rawSources.optJSONObject(i) ?: continue
                val sid = s.optString("id").trim()
                if (sid.isEmpty()) continue
                val sName = optLocalizedText(s.opt("name"), sid)
                val sShort = optLocalizedText(s.opt("shortName"), sName)
                sources.add(
                    PluginSourceDecl(
                        id = sid,
                        name = sName,
                        shortName = sShort,
                        requires = readStringList(s.optJSONArray("requires"))
                    )
                )
            }
        }
        return PluginManifest(
            id = id,
            name = optLocalizedText(obj.opt("name"), name),
            version = version,
            description = optLocalizedText(obj.opt("description"), ""),
            author = obj.optString("author", ""),
            main = obj.optString("main", "main.js").ifBlank { "main.js" },
            formatVersion = obj.optInt("formatVersion", 1),
            permissions = permissions,
            hosts = hosts,
            secrets = secrets,
            sources = sources
        )
    }

    fun unpackCodaPlugin(zipBytes: ByteArray): UnpackedCodaPlugin {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val norm = entry.name.trimStart('/').replace('\\', '/')
                    entries[norm] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val manifestEntry = entries.entries.firstOrNull {
            it.key == "plugin.json" || it.key.endsWith("/plugin.json")
        } ?: throw IllegalArgumentException("压缩包中缺少 plugin.json")

        val basePrefix = manifestEntry.key.removeSuffix("plugin.json")
        val manifest = parseManifest(String(manifestEntry.value, Charsets.UTF_8))

        val scriptBytes = entries["${basePrefix}${manifest.main}"]
            ?: entries[manifest.main]
            ?: entries.entries.firstOrNull { it.key.endsWith(".js") }?.value
            ?: throw IllegalArgumentException("压缩包中缺少主脚本：${manifest.main}")

        val localesObj = JSONObject()
        for ((path, bytes) in entries) {
            if (path.startsWith("${basePrefix}locales/") && path.endsWith(".json")) {
                val lang = path.substringAfterLast('/').removeSuffix(".json")
                try {
                    localesObj.put(lang, JSONObject(String(bytes, Charsets.UTF_8)))
                } catch (_: Exception) {
                }
            }
        }
        return UnpackedCodaPlugin(
            manifest = manifest,
            scriptSource = String(scriptBytes, Charsets.UTF_8),
            localesJson = localesObj.toString()
        )
    }

    fun parsePluginIndex(rawJson: String): List<PluginSourceIndexItem> {
        val trimmed = rawJson.trim()
        val arr = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("plugins") ?: obj.optJSONArray("items") ?: JSONArray()
            }
            else -> return emptyList()
        }
        val out = mutableListOf<PluginSourceIndexItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val url = item.optString("url").ifBlank { item.optString("downloadUrl") }.trim()
            if (url.isEmpty()) continue
            out.add(
                PluginSourceIndexItem(
                    id = item.optString("id", ""),
                    name = optLocalizedText(item.opt("name"), item.optString("id", url)),
                    version = item.optString("version", ""),
                    url = url,
                    description = optLocalizedText(item.opt("description"), "")
                )
            )
        }
        return out
    }

    fun extractUrlHost(url: String): String? = try {
        URI(url).host?.lowercase()
    } catch (_: Exception) {
        null
    }

    fun manifestAllowsHost(manifest: PluginManifest, host: String): Boolean {
        val norm = host.lowercase()
        if (manifest.hosts.isEmpty()) return false
        for (patternRaw in manifest.hosts) {
            val pattern = patternRaw.trim().lowercase()
            if (pattern == "*" || pattern == norm) return true
            if (pattern.startsWith("*.")) {
                val suffix = pattern.removePrefix("*.")
                if (norm == suffix || norm.endsWith(".$suffix")) return true
            }
        }
        return false
    }

    private fun readStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }

    private fun optLocalizedText(raw: Any?, fallback: String): String = when (raw) {
        is String -> raw.ifBlank { fallback }
        is JSONObject -> raw.optString("zh-Hans")
            .ifBlank { raw.optString("zh-CN") }
            .ifBlank { raw.optString("zh") }
            .ifBlank { raw.optString("en") }
            .ifBlank { fallback }
        else -> fallback
    }
}
