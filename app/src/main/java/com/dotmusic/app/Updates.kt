package com.dotmusic.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Updates come from the app's own GitHub release, so a new build installs over this one.
 * Android always shows its own install dialog: nothing can replace an installed app silently
 * unless it is a system app.
 */
object Updates {
    private const val REPO = "kavinagarwalagarwal-coder/dotphone"
    private const val TAG = "latest"
    private const val INFO = "https://github.com/$REPO/releases/download/$TAG/update.json"
    private const val BASE = "https://github.com/$REPO/releases/download/$TAG"
    const val ACTION_INSTALLED = "com.dotmusic.app.INSTALL_RESULT"

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "dot-update").apply { priority = Thread.MIN_PRIORITY }
    }

    data class Release(val versionCode: Int, val versionName: String, val apk: String) {
        /** Just the asset's own name, so the release cannot point the download at another file. */
        val fileName: String get() = apk.substringAfterLast('/').ifBlank { "update.apk" }

        /** Where that asset sits in the release the app checks. */
        val url: String get() = "$BASE/$fileName"
    }

    /** Run blocking work off the main thread. */
    fun background(task: () -> Unit) {
        io.execute { task() }
    }

    /** The version installed right now. */
    fun installedCode(c: Context): Int = runCatching {
        val info = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt()
        else @Suppress("DEPRECATION") info.versionCode
    }.getOrDefault(0)

    fun installedName(c: Context): String = runCatching {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName
    }.getOrNull().orEmpty().ifEmpty { "1.0" }

    /**
     * The build published as the `latest` release, or null when offline. The name of the APK is
     * read from the release itself, not compiled in, so renaming a release's asset does not need
     * an app change that would break every installed copy still looking for the old name.
     */
    fun latest(): Release? = runCatching {
        val json = JSONObject(Net.get(INFO))
        val code = json.getInt("versionCode")
        // A release with no real version is not an update: installing it would only replace a
        // working app with the same build and leave the update prompt up forever.
        if (code <= 0) return@runCatching null
        Release(
            code,
            json.optString("versionName").ifBlank { code.toString() },
            json.optString("apk", "dotphone.apk")
        )
    }.getOrNull()

    /** Downloaded into the cache under the release's name; the installer reads it from there. */
    fun download(c: Context, release: Release): File {
        val apk = File(c.cacheDir, release.fileName)
        // Write beside the APK and move it into place only once it is whole, so a download that
        // drops halfway can never be handed to the installer as a complete update.
        val partial = File(c.cacheDir, release.fileName + ".part")
        runCatching { partial.delete() }
        try {
            Net.download(release.url, partial)
            if (partial.length() <= 0L) throw IOException("The update downloaded empty.")
            if (!partial.renameTo(apk)) {
                // Some phones refuse renameTo onto an existing file, so the old one is cleared
                // first and the copy is the fallback.
                runCatching { apk.delete() }
                partial.copyTo(apk, overwrite = true)
                if (!partial.delete()) partial.deleteOnExit()
            }
        } catch (e: Exception) {
            runCatching { partial.delete() }
            throw e
        }
        return apk
    }

    /** Android only lets apps install packages if you allowed Dot Phone to. */
    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    /** Hand the APK to the system installer, which asks for confirmation. */
    fun install(c: Context, apk: File) {
        // A missing or empty file would make the installer answer a confusing failure, or none.
        if (!apk.isFile || apk.length() <= 0L) throw IOException("The update file is missing.")
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite(apk.name, 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(
                    c, id,
                    Intent(c, InstallResultReceiver::class.java).setAction(ACTION_INSTALLED),
                    flags
                )
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            // A session that never reached the installer would otherwise sit there until the app dies.
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}

/** System installer's answer, so a failed update says why instead of vanishing. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)

        // The installer does not always draw its own confirmation: it replies with -1
        // (STATUS_PENDING_USER_ACTION) and an EXTRA_INTENT the app must open — either the install
        // prompt or the "allow installs from this source" screen. Dropping that intent is what
        // showed "did not install: status -1" and left the update stuck at the confirmation step.
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { context.startActivity(confirm) }.isSuccess) return
            }
            Toast.makeText(context, R.string.update_install_no_screen, Toast.LENGTH_LONG).show()
            return
        }

        if (status == PackageInstaller.STATUS_SUCCESS) return
        val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        Toast.makeText(
            context,
            context.getString(R.string.update_install_failed, reason.ifEmpty { "status $status" }),
            Toast.LENGTH_LONG
        ).show()
    }
}
