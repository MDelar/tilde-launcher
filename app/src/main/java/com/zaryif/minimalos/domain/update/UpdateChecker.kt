package com.zaryif.minimalos.domain.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.zaryif.minimalos.BuildConfig
import com.zaryif.minimalos.MainActivity
import com.zaryif.minimalos.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Tells you when a newer Tilde release is on GitHub and installs it from inside
 * the launcher. It checks at most once a day, only when the launcher comes on
 * screen (no background service), and only asks GitHub for the latest release.
 * Android itself refuses an update that isn't signed with the same key.
 */
object UpdateChecker {
    private const val REPO = "MDelar/tilde-launcher"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val CHECK_EVERY_MS = 24 * 60 * 60_000L
    private const val CHANNEL_ID = "updates"
    private const val NOTIFICATION_ID = 7301
    const val ACTION_SHOW_UPDATE = "com.zaryif.minimalos.SHOW_UPDATE"

    private const val PREFS = "updates"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_LATEST_JSON = "latest_json"
    private const val KEY_NOTIFIED = "notified_version"

    /** Bumped to open the update window over whatever screen is showing. */
    val promptRequests = mutableIntStateOf(0)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun lastChecked(context: Context): Long = prefs(context).getLong(KEY_LAST_CHECK, 0L)

    /** The newest release seen, if it's newer than this build. */
    fun availableUpdate(context: Context): Release? =
        prefs(context).getString(KEY_LATEST_JSON, null)
            ?.let { ReleaseParser.parse(it, BuildConfig.PRAYER_TIMES) }
            ?.takeIf { Versions.isNewer(it.version, BuildConfig.VERSION_NAME) }

    /**
     * Asks GitHub for the latest release (unless checked in the last day, or
     * [force]), then notifies once per new version. Call off the main thread.
     * Returns the available update, if any. Throws if [force] and GitHub can't be
     * reached, so "check now" can say so.
     */
    fun check(context: Context, force: Boolean = false): Release? {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (!force && (!isEnabled(context) || now - p.getLong(KEY_LAST_CHECK, 0L) < CHECK_EVERY_MS)) {
            return availableUpdate(context)
        }
        val json = try {
            fetch(LATEST_URL)
        } catch (e: Exception) {
            if (force) throw e
            return availableUpdate(context)
        }
        p.edit().putLong(KEY_LAST_CHECK, now).putString(KEY_LATEST_JSON, json).apply()
        val update = availableUpdate(context) ?: return null
        if (p.getString(KEY_NOTIFIED, null) != update.version) {
            notify(context, update)
            p.edit().putString(KEY_NOTIFIED, update.version).apply()
        }
        return update
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "TildeLauncher/${BuildConfig.VERSION_NAME}")
            if (c.responseCode != 200) throw IllegalStateException("GitHub answered ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun notify(context: Context, update: Release) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Updates", NotificationManager.IMPORTANCE_LOW).apply {
                description = "When a new version of Tilde Launcher is out"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).setAction(ACTION_SHOW_UPDATE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle("Tilde Launcher ${update.version} is available")
                .setContentText("Tap to see what's new and update")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }

    fun clearNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    /** Downloads the update's APK into the cache, reporting progress from 0 to 1. Off the main thread. */
    fun download(context: Context, update: Release, onProgress: (Float) -> Unit): File {
        val url = update.apkUrl ?: throw IllegalStateException("No APK in this release")
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, update.apkName ?: "Tilde-${update.version}.apk")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "TildeLauncher/${BuildConfig.VERSION_NAME}")
            if (c.responseCode != 200) throw IllegalStateException("Download failed (${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: update.apkSize
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        return file
    }

    /** Whether Android lets Tilde open the installer (asked for once in system settings). */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Hands the downloaded APK to Android's installer, which checks the signature. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
