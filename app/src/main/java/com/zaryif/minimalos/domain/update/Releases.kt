package com.zaryif.minimalos.domain.update

import org.json.JSONObject

/** A published GitHub release, reduced to what the updater needs. */
data class Release(
    val version: String,
    val notes: String,
    val pageUrl: String,
    /** The APK for this kind of build, or null if the release doesn't have one. */
    val apkUrl: String?,
    val apkName: String?,
    val apkSize: Long
)

object Versions {
    /**
     * Compares "2.1.10" with "v2.1.9" part by part as numbers. Anything after a
     * "-" (2.2.0-beta) sorts before the plain version.
     */
    fun compare(a: String, b: String): Int {
        val (ma, pa) = split(a)
        val (mb, pb) = split(b)
        for (i in 0 until maxOf(ma.size, mb.size)) {
            val c = (ma.getOrElse(i) { 0 }).compareTo(mb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return when {
            pa == pb -> 0
            pa == null -> 1
            pb == null -> -1
            else -> pa.compareTo(pb)
        }
    }

    fun isNewer(candidate: String, current: String) = compare(candidate, current) > 0

    private fun split(v: String): Pair<List<Int>, String?> {
        val clean = v.trim().removePrefix("v").removePrefix("V")
        val main = clean.substringBefore('-')
        val pre = clean.substringAfter('-', "").ifEmpty { null }
        return main.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 } to pre
    }
}

object ReleaseParser {
    /**
     * Reads GitHub's /releases/latest answer. [prayerBuild] picks the "-prayer.apk"
     * asset; otherwise the plain APK. Releases only carry the public APK, so a
     * prayer build gets no download and is sent to the release page instead
     * (installing the public APK would remove prayer times).
     */
    fun parse(json: String, prayerBuild: Boolean): Release? = try {
        val o = JSONObject(json)
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) null
        else {
            val tag = o.getString("tag_name")
            val assets = o.optJSONArray("assets")
            var apk: JSONObject? = null
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (!name.endsWith(".apk")) continue
                if (name.endsWith("-prayer.apk") == prayerBuild) { apk = a; break }
            }
            Release(
                version = tag.removePrefix("v"),
                notes = o.optString("body").trim(),
                pageUrl = o.optString("html_url"),
                apkUrl = apk?.optString("browser_download_url")?.ifEmpty { null },
                apkName = apk?.optString("name"),
                apkSize = apk?.optLong("size") ?: 0L
            )
        }
    } catch (_: Exception) {
        null
    }
}
