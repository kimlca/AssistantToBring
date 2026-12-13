package io.github.kimlca.assistanttobring.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import io.github.kimlca.assistanttobring.core.writeAtomically
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant

/**
 * In-app updates from this app's GitHub releases: check, download, verify,
 * hand to Android's package installer. Android itself also refuses an APK
 * signed with another key; the checks here stop such a file earlier and say why.
 */
class UpdateManager(
    context: Context,
    private val client: UpdateClient,
    private val stateFile: File,
    private val notify: (Version) -> Unit,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val context = context.applicationContext

    data class Settings(
        /** All test versions so far are prereleases, so they count by default. */
        val includePrereleases: Boolean = true,
        val lastCheck: Instant? = null,
        /** Version the last notification was about; each version is announced once. */
        val notifiedVersion: String? = null,
    )

    sealed interface InstallResult {
        data object Installed : InstallResult
        data object Cancelled : InstallResult
        data class Failed(val status: Int, val message: String?) : InstallResult
    }

    private val _installResult = MutableStateFlow<InstallResult?>(null)
    val installResult: StateFlow<InstallResult?> = _installResult.asStateFlow()

    val installedVersion: Version? get() = Version.parse(installedInfo(0).versionName)

    /** The newest release if it is newer than the installed version, else null. Records the check. */
    fun check(): Release? {
        val settings = settings()
        val latest = client.latest(settings.includePrereleases)
        update { it.copy(lastCheck = clock.instant()) }
        val installed = installedVersion ?: return null
        return latest?.takeIf { it.version > installed }
    }

    /** Daily background check: a notification once per new version. */
    fun checkInBackground() {
        val release = check() ?: return
        if (settings().notifiedVersion == release.version.toString()) return
        notify(release.version)
        update { it.copy(notifiedVersion = release.version.toString()) }
    }

    /** Downloads and verifies the APK; the result can go to [install]. */
    fun download(release: Release): File {
        val dir = File(context.cacheDir, "updates")
        dir.listFiles()?.forEach { it.delete() }
        val file = client.download(release, File(dir, "AssistantToBring-${release.version}.apk"))
        try {
            verify(file)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return file
    }

    /** Whether the user has allowed this app to install apps ("Install unknown apps"). */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /**
     * Hands [apk] to Android's package installer. Android asks the user to
     * confirm; [UpdateInstallReceiver] reports the outcome to [installResult].
     */
    fun install(apk: File) {
        _installResult.value = null
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Lets Android skip the confirmation for later updates once this app installed itself.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val intent = Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName)
            // Mutable: the installer adds the status and, if needed, the confirmation intent.
            val callback = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(callback.intentSender)
        }
    }

    internal fun reportInstall(result: InstallResult) {
        _installResult.value = result
    }

    @Synchronized
    fun settings(): Settings {
        if (!stateFile.exists()) return Settings()
        return runCatching {
            val json = Json.parseToJsonElement(stateFile.readText()) as JsonObject
            require((json["format"] as JsonPrimitive).intOrNull == FORMAT)
            Settings(
                includePrereleases = (json["includePrereleases"] as? JsonPrimitive)?.booleanOrNull ?: true,
                lastCheck = (json["lastCheck"] as? JsonPrimitive)?.longOrNull?.let(Instant::ofEpochMilli),
                notifiedVersion = (json["notifiedVersion"] as? JsonPrimitive)?.contentOrNull,
            )
        }.getOrElse { Settings() }
    }

    @Synchronized
    fun update(change: (Settings) -> Settings): Settings {
        val s = change(settings())
        val json = buildJsonObject {
            put("format", FORMAT)
            put("includePrereleases", s.includePrereleases)
            put("lastCheck", s.lastCheck?.toEpochMilli())
            put("notifiedVersion", s.notifiedVersion)
        }
        writeAtomically(stateFile, json.toString().toByteArray(Charsets.UTF_8))
        return s
    }

    /** Same package, higher version code, same signing certificate as the installed app. */
    private fun verify(apk: File) {
        val pm = context.packageManager
        val archive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        } ?: throw UpdateException.Mismatch("not an APK")
        val installed = installedInfo(PackageManager.GET_SIGNING_CERTIFICATES)
        if (archive.packageName != context.packageName) throw UpdateException.Mismatch("package name")
        if (archive.longVersionCode <= installed.longVersionCode) throw UpdateException.Mismatch("not newer")
        val signers = signers(archive)
        if (signers.isEmpty() || signers != signers(installed)) throw UpdateException.Mismatch("signing certificate")
    }

    private fun signers(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()

    private fun installedInfo(flags: Int): PackageInfo {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(context.packageName, flags)
        }
    }

    private companion object {
        const val FORMAT = 1
    }
}
