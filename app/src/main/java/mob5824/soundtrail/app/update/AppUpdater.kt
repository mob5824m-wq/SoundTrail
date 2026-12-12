package mob5824.soundtrail.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import mob5824.soundtrail.app.integrations.EndpointPolicyException
import mob5824.soundtrail.app.integrations.TransportRule
import mob5824.soundtrail.app.integrations.httpDownloadToFile
import mob5824.soundtrail.app.integrations.httpRequest
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

internal enum class SignerTrustKind {
    PRODUCTION_RELEASE,
    SHARED_DEBUG,
    STORE_OR_CUSTOM,
    UNKNOWN
}

internal enum class CertificateCheck {
    /** Downloaded APK is signed with the exact same X.509 key as the installed app. */
    MATCHES_INSTALLED,

    /**
     * Installed app uses the committed `androiddebugkey`, and the update manifest + APK carry a
     * valid production release certificate from repository secrets (requires a one-time reinstall).
     */
    UPGRADE_FROM_DEBUG_TO_RELEASE,

    /** Unsigned, tampered, or signed by an unexpected key — installation is refused. */
    MISMATCH_REFUSED
}

internal data class ReleaseCandidate(
    val versionName: String,
    val versionCode: Long?,
    val tag: String,
    val channel: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
    val expectedSignerSha256: String?,
    val releaseNotes: String,
    val manifestUrl: String?,
    val checksumUrl: String?
)

internal sealed interface VerificationOutcome {
    data class Verified(
        val certificateCheck: CertificateCheck,
        val apkSha256: String,
        val signerCertSha256: String
    ) : VerificationOutcome

    data class Rejected(val reason: String) : VerificationOutcome
}

internal enum class AppUpdatePhase {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    VERIFIED_READY,
    INSTALLING,
    ERROR
}

internal data class AppUpdateUiState(
    val phase: AppUpdatePhase = AppUpdatePhase.IDLE,
    val installedVersionName: String = "",
    val installedVersionCode: Long = 0L,
    val installedSignerSha256: String = "",
    val installedSignerKind: SignerTrustKind = SignerTrustKind.UNKNOWN,
    val storeInstallerLabel: String? = null,
    val autoCheckEnabled: Boolean = false,
    val autoDownloadEnabled: Boolean = false,
    val available: ReleaseCandidate? = null,
    val downloadPercent: Int = 0,
    val verifiedApkPath: String? = null,
    val verifiedSha256: String? = null,
    val verifiedSignerSha256: String? = null,
    val certificateCheck: CertificateCheck? = null,
    val statusMessage: String? = null,
    val error: String? = null
)

/**
 * Pure, JVM-unit-tested policy for GitHub release parsing, allowlisted HTTPS asset hops, monotonic
 * anti-downgrade checks, constant-time SHA-256 verification, and X.509 signing certificate pinning.
 */
internal object AppUpdatePolicy {
    const val APPLICATION_ID = "mob5824.soundtrail.app"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/mob5824m-wq/SoundTrail/releases/latest"
    const val MANIFEST_ASSET_NAME = "soundtrail-release-manifest.json"
    const val SHARED_DEBUG_CERT_SHA256 =
        "b8b1bc42a817206d7125a3d745f735465558139841eb96bc694a75390fa6d4c8"
    const val MAX_APK_BYTES = 80L * 1024L * 1024L
    const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
    const val MAX_ALLOWED_REDIRECT_HOPS = 2

    private val hex64 = Regex("^[0-9a-f]{64}$")
    private val semverRegex = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)$")

    val ALLOWED_GITHUB_HOSTS: Set<String> = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "raw.githubusercontent.com"
    )

    val STORE_INSTALLER_PACKAGES: Map<String, String> = mapOf(
        "org.fdroid.fdroid" to "F-Droid",
        "org.fdroid.basic" to "F-Droid Basic",
        "com.looker.droidify" to "Droid-ify",
        "com.machiav3lli.fdroid" to "Neo Store",
        "nya.kitsunyan.foxydroid" to "Foxy Droid",
        "com.android.vending" to "Google Play"
    )

    fun storeLabelForInstaller(installerPackage: String?): String? {
        val clean = installerPackage?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return STORE_INSTALLER_PACKAGES[clean]
    }

    fun classifyInstalledSigner(
        certSha256: String?,
        installerPackage: String?
    ): SignerTrustKind {
        val norm = normalizeSha256(certSha256) ?: return SignerTrustKind.UNKNOWN
        if (norm == SHARED_DEBUG_CERT_SHA256) return SignerTrustKind.SHARED_DEBUG
        if (storeLabelForInstaller(installerPackage) != null) return SignerTrustKind.STORE_OR_CUSTOM
        return SignerTrustKind.PRODUCTION_RELEASE
    }

    fun normalizeSha256(raw: String?): String? {
        val cleaned = raw?.trim()?.replace(":", "")?.lowercase(Locale.ROOT) ?: return null
        return cleaned.takeIf { hex64.matches(it) }
    }

    fun formatShortFingerprint(sha256: String?): String {
        val norm = normalizeSha256(sha256) ?: return "Unknown"
        val upper = norm.uppercase(Locale.ROOT)
        val head = upper.take(8).chunked(2).joinToString(":")
        val tail = upper.takeLast(8).chunked(2).joinToString(":")
        return "$head\u2026$tail"
    }

    /**
     * Validates an explicit GitHub release or CDN asset URL: HTTPS only, no embedded credentials,
     * no path traversal, and host strictly inside [ALLOWED_GITHUB_HOSTS].
     */
    fun validateGitHubAssetUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: throw EndpointPolicyException("Update URL is not a valid URI.")
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            host.isBlank() ||
            host !in ALLOWED_GITHUB_HOSTS ||
            uri.userInfo != null ||
            trimmed.contains(' ') ||
            (uri.port != -1 && uri.port !in 1..65535) ||
            uri.path.orEmpty().split('/').any { it == ".." }
        ) {
            throw EndpointPolicyException(
                "Refused update asset outside GitHub's HTTPS release hosts (${host.ifBlank { "unknown" }})."
            )
        }
        return trimmed
    }

    fun parseGitHubRelease(releaseJson: String): ReleaseCandidate? {
        val root = runCatching { JSONObject(releaseJson) }.getOrNull() ?: return null
        if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) return null
        val tag = root.optString("tag_name").trim()
        val versionFromTag = tag.removePrefix("v").removePrefix("V").trim()
        if (versionFromTag.isBlank()) return null

        val assets = root.optJSONArray("assets") ?: return null
        var bestApkName = ""
        var bestApkUrl = ""
        var bestApkSize = 0L
        var bestIsProductionName = false
        var manifestUrl: String? = null
        val checksumUrlsByTarget = LinkedHashMap<String, String>()

        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val url = item.optString("browser_download_url").trim()
            val size = item.optLong("size", 0L)
            if (name.isBlank() || url.isBlank()) continue
            val safeUrl = runCatching { validateGitHubAssetUrl(url) }.getOrNull() ?: continue

            when {
                name.equals(MANIFEST_ASSET_NAME, ignoreCase = true) -> {
                    manifestUrl = safeUrl
                }
                name.endsWith(".apk.sha256", ignoreCase = true) -> {
                    val apkTarget = name.removeSuffix(".sha256").removeSuffix(".SHA256")
                    checksumUrlsByTarget[apkTarget.lowercase(Locale.ROOT)] = safeUrl
                }
                name.endsWith(".apk", ignoreCase = true) -> {
                    val isProd = !name.contains("debug", ignoreCase = true) &&
                        !name.contains("unsigned", ignoreCase = true)
                    if (!name.contains("unsigned", ignoreCase = true) &&
                        (bestApkUrl.isEmpty() || (isProd && !bestIsProductionName))
                    ) {
                        bestApkName = name
                        bestApkUrl = safeUrl
                        bestApkSize = size
                        bestIsProductionName = isProd
                    }
                }
            }
        }

        if (bestApkUrl.isEmpty()) return null
        val notes = root.optString("body").trim().take(1_200)
        return ReleaseCandidate(
            versionName = versionFromTag,
            versionCode = null,
            tag = tag,
            channel = if (bestIsProductionName) "production" else "debug-fallback",
            apkUrl = bestApkUrl,
            apkName = bestApkName,
            apkSizeBytes = bestApkSize,
            expectedSha256 = null,
            expectedSignerSha256 = null,
            releaseNotes = notes,
            manifestUrl = manifestUrl,
            checksumUrl = checksumUrlsByTarget[bestApkName.lowercase(Locale.ROOT)]
        )
    }

    /**
     * Enriches [candidate] with the cryptographic expectations from `soundtrail-release-manifest.json`.
     * Refuses manifests belonging to any other `applicationId`.
     */
    fun mergeManifest(candidate: ReleaseCandidate, manifestJson: String): ReleaseCandidate {
        val obj = runCatching { JSONObject(manifestJson) }.getOrNull()
            ?: throw IOException("Release verification manifest is not valid JSON.")
        val appId = obj.optString("applicationId").trim()
        if (appId != APPLICATION_ID) {
            throw SecurityException("Release manifest applicationId ($appId) does not match $APPLICATION_ID.")
        }
        val versionCode = obj.optLong("versionCode", -1L).takeIf { it > 0L }
            ?: throw IOException("Release manifest is missing a valid versionCode.")
        val versionName = obj.optString("versionName").trim().ifBlank { candidate.versionName }
        val apkSha = normalizeSha256(obj.optString("apkSha256"))
            ?: throw IOException("Release manifest is missing a valid 64-char apkSha256.")
        val signerSha = normalizeSha256(obj.optString("signerCertSha256"))
            ?: throw IOException("Release manifest is missing a valid 64-char signerCertSha256.")
        val sizeBytes = obj.optLong("apkSizeBytes", candidate.apkSizeBytes)
        val channel = obj.optString("channel").trim().ifBlank { candidate.channel }
        val notes = obj.optString("releaseNotes").trim().ifBlank { candidate.releaseNotes }
        return candidate.copy(
            versionName = versionName,
            versionCode = versionCode,
            channel = channel,
            apkSizeBytes = sizeBytes,
            expectedSha256 = apkSha,
            expectedSignerSha256 = signerSha,
            releaseNotes = notes
        )
    }

    fun parseSha256ChecksumFile(content: String): String? {
        val token = content.trim().lineSequence().firstOrNull()?.trim()?.split(Regex("\\s+"))?.firstOrNull()
        return normalizeSha256(token)
    }

    fun isNewerRelease(
        installedVersionCode: Long,
        installedVersionName: String,
        candidate: ReleaseCandidate
    ): Boolean {
        val remoteCode = candidate.versionCode
        if (remoteCode != null) {
            return remoteCode > installedVersionCode
        }
        val localSemver = parseSemver(installedVersionName) ?: return false
        val remoteSemver = parseSemver(candidate.versionName) ?: return false
        return compareSemver(remoteSemver, localSemver) > 0
    }

    fun verifySha256ConstantTime(actualHex: String, expectedHex: String): Boolean {
        val a = normalizeSha256(actualHex)?.let(::hexToBytes) ?: return false
        val b = normalizeSha256(expectedHex)?.let(::hexToBytes) ?: return false
        return MessageDigest.isEqual(a, b)
    }

    fun evaluateSignerCertificate(
        installedCertSha256s: Set<String>,
        apkCertSha256s: Set<String>,
        manifestSignerSha256: String?
    ): CertificateCheck {
        val installed = installedCertSha256s.mapNotNull(::normalizeSha256).toSet()
        val apkSigners = apkCertSha256s.mapNotNull(::normalizeSha256).toSet()
        val expectedManifestSigner = manifestSignerSha256?.let(::normalizeSha256)

        if (apkSigners.isEmpty()) return CertificateCheck.MISMATCH_REFUSED
        if (expectedManifestSigner != null && expectedManifestSigner !in apkSigners) {
            return CertificateCheck.MISMATCH_REFUSED
        }
        if (installed.isNotEmpty() && apkSigners.intersect(installed).isNotEmpty()) {
            return CertificateCheck.MATCHES_INSTALLED
        }
        if (installed == setOf(SHARED_DEBUG_CERT_SHA256) &&
            expectedManifestSigner != null &&
            expectedManifestSigner != SHARED_DEBUG_CERT_SHA256 &&
            expectedManifestSigner in apkSigners
        ) {
            return CertificateCheck.UPGRADE_FROM_DEBUG_TO_RELEASE
        }
        return CertificateCheck.MISMATCH_REFUSED
    }

    /**
     * Runs all 5 Play-Store-grade verification checks on a downloaded update package before
     * anything may reach `PackageInstaller`.
     */
    fun verifyDownloadedApkMetadata(
        installedPackageName: String,
        installedVersionCode: Long,
        installedCertSha256s: Set<String>,
        candidate: ReleaseCandidate,
        actualBytes: Long,
        actualSha256Hex: String,
        archivePackageName: String?,
        archiveVersionCode: Long?,
        archiveCertSha256s: Set<String>
    ): VerificationOutcome {
        if (actualBytes <= 0L || actualBytes > MAX_APK_BYTES) {
            return VerificationOutcome.Rejected("Downloaded APK size ($actualBytes bytes) is invalid.")
        }
        if (candidate.apkSizeBytes > 0L && actualBytes != candidate.apkSizeBytes) {
            return VerificationOutcome.Rejected(
                "APK byte length ($actualBytes) did not match expected release size (${candidate.apkSizeBytes})."
            )
        }
        val expectedHash = candidate.expectedSha256
            ?: return VerificationOutcome.Rejected(
                "Release has no SHA-256 digest or verification manifest; refusing unverified install."
            )
        if (!verifySha256ConstantTime(actualSha256Hex, expectedHash)) {
            return VerificationOutcome.Rejected(
                "SHA-256 digest mismatch — the downloaded APK did not match the signed release."
            )
        }
        if (archivePackageName != installedPackageName) {
            return VerificationOutcome.Rejected(
                "APK package name (${archivePackageName ?: "unreadable"}) does not match $installedPackageName."
            )
        }
        val pkgCode = archiveVersionCode ?: -1L
        if (pkgCode <= installedVersionCode) {
            return VerificationOutcome.Rejected(
                "Refusing downgrade or same-version APK (versionCode $pkgCode <= installed $installedVersionCode)."
            )
        }
        if (candidate.versionCode != null && pkgCode != candidate.versionCode) {
            return VerificationOutcome.Rejected(
                "APK versionCode ($pkgCode) does not match manifest versionCode (${candidate.versionCode})."
            )
        }
        val certCheck = evaluateSignerCertificate(
            installedCertSha256s = installedCertSha256s,
            apkCertSha256s = archiveCertSha256s,
            manifestSignerSha256 = candidate.expectedSignerSha256
        )
        if (certCheck == CertificateCheck.MISMATCH_REFUSED) {
            return VerificationOutcome.Rejected(
                "APK X.509 signing certificate does not match this app's verified release signer."
            )
        }
        val primarySigner = archiveCertSha256s.mapNotNull(::normalizeSha256).first()
        val normActualHash = normalizeSha256(actualSha256Hex)!!
        return VerificationOutcome.Verified(
            certificateCheck = certCheck,
            apkSha256 = normActualHash,
            signerCertSha256 = primarySigner
        )
    }

    private fun parseSemver(raw: String): Triple<Int, Int, Int>? {
        val m = semverRegex.find(raw.trim()) ?: return null
        val major = m.groupValues[1].toIntOrNull() ?: return null
        val minor = m.groupValues[2].toIntOrNull() ?: return null
        val patch = m.groupValues[3].toIntOrNull() ?: return null
        return Triple(major, minor, patch)
    }

    private fun compareSemver(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int {
        if (a.first != b.first) return a.first.compareTo(b.first)
        if (a.second != b.second) return a.second.compareTo(b.second)
        return a.third.compareTo(b.third)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val idx = i * 2
            out[i] = hex.substring(idx, idx + 2).toInt(16).toByte()
        }
        return out
    }
}

internal data class InstalledAppIdentity(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val certSha256s: Set<String>,
    val installerPackage: String?,
    val storeLabel: String?,
    val signerKind: SignerTrustKind
) {
    val primarySignerSha256: String get() = certSha256s.firstOrNull().orEmpty()
}

internal sealed interface InstallDispatch {
    data object CommittedToPackageInstaller : InstallDispatch
    data object NeedsUnknownSourcesPermission : InstallDispatch
    data class Blocked(val reason: String) : InstallDispatch
}

/**
 * Coordinates update discovery, allowlisted HTTPS download, 5-layer archive + X.509 certificate
 * verification, and `PackageInstaller.Session` self-installation.
 */
internal class AppUpdateManager(context: Context) {
    companion object {
        private val _installEvents = MutableSharedFlow<Pair<Boolean, String>>(extraBufferCapacity = 4)
        val installEvents = _installEvents.asSharedFlow()

        fun reportInstallResult(success: Boolean, message: String) {
            _installEvents.tryEmit(success to message)
        }
    }

    private val appContext = context.applicationContext

    fun readInstalledIdentity(): InstalledAppIdentity {
        val pm = appContext.packageManager
        val pkgName = appContext.packageName
        val pkgInfo = getInstalledPackageInfo(pm, pkgName)
        val versionName = pkgInfo?.versionName.orEmpty()
        val versionCode = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
        val certs = pkgInfo?.let(::extractCertificateSha256s).orEmpty()
        val installer = readInstallerPackage(pm, pkgName)
        val storeLabel = AppUpdatePolicy.storeLabelForInstaller(installer)
        val kind = AppUpdatePolicy.classifyInstalledSigner(certs.firstOrNull(), installer)
        return InstalledAppIdentity(
            packageName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            certSha256s = certs,
            installerPackage = installer,
            storeLabel = storeLabel,
            signerKind = kind
        )
    }

    fun canInstallPackages(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    fun unknownSourcesSettingsIntent(): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${appContext.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    suspend fun fetchLatestCandidate(): ReleaseCandidate? = withContext(Dispatchers.IO) {
        val resp = httpRequest(
            address = AppUpdatePolicy.LATEST_RELEASE_API,
            headers = mapOf("Accept" to "application/vnd.github+json"),
            transport = TransportRule.HTTPS
        )
        if (resp.code == 404) return@withContext null
        if (resp.code !in 200..299) {
            throw IOException("GitHub release check returned HTTP ${resp.code}.")
        }
        var candidate = AppUpdatePolicy.parseGitHubRelease(resp.body) ?: return@withContext null
        val manifestUrl = candidate.manifestUrl
        if (manifestUrl != null) {
            val manifestJson = fetchAllowlistedAssetText(manifestUrl)
            candidate = AppUpdatePolicy.mergeManifest(candidate, manifestJson)
        } else if (candidate.checksumUrl != null) {
            val checksumText = runCatching { fetchAllowlistedAssetText(candidate.checksumUrl) }.getOrNull()
            val parsedHash = checksumText?.let(AppUpdatePolicy::parseSha256ChecksumFile)
            if (parsedHash != null) {
                candidate = candidate.copy(expectedSha256 = parsedHash)
            }
        }
        candidate
    }

    suspend fun downloadAndVerify(
        candidate: ReleaseCandidate,
        identity: InstalledAppIdentity,
        onProgress: (Int) -> Unit
    ): Pair<File, VerificationOutcome.Verified> = withContext(Dispatchers.IO) {
        val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        // Clean out any older staged APKs first so cache usage stays bounded to one package.
        updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
        val targetFile = File(updatesDir, "soundtrail-${candidate.versionName}-verified.apk")

        val downloaded = downloadAllowlistedAssetFile(
            initialUrl = candidate.apkUrl,
            destination = targetFile,
            expectedBytes = candidate.apkSizeBytes,
            onProgress = onProgress
        )

        val archiveInfo = readArchivePackageInfo(appContext.packageManager, targetFile)
        val archiveCerts = archiveInfo?.let(::extractCertificateSha256s).orEmpty()
        val archiveCode = archiveInfo?.let { PackageInfoCompat.getLongVersionCode(it) }

        val outcome = AppUpdatePolicy.verifyDownloadedApkMetadata(
            installedPackageName = identity.packageName,
            installedVersionCode = identity.versionCode,
            installedCertSha256s = identity.certSha256s,
            candidate = candidate,
            actualBytes = downloaded.first,
            actualSha256Hex = downloaded.second,
            archivePackageName = archiveInfo?.packageName,
            archiveVersionCode = archiveCode,
            archiveCertSha256s = archiveCerts
        )
        when (outcome) {
            is VerificationOutcome.Rejected -> {
                runCatching { targetFile.delete() }
                throw SecurityException(outcome.reason)
            }
            is VerificationOutcome.Verified -> targetFile to outcome
        }
    }

    /**
     * Streams [apkFile] into Android's `PackageInstaller.Session` while re-verifying [expectedSha256]
     * on the exact bytes written so no TOCTOU modification can slip in between download and commit.
     */
    suspend fun installVerifiedApk(
        apkFile: File,
        expectedSha256: String,
        certificateCheck: CertificateCheck
    ): InstallDispatch = withContext(Dispatchers.IO) {
        if (!apkFile.isFile) {
            return@withContext InstallDispatch.Blocked("Verified update package is missing; download it again.")
        }
        if (certificateCheck == CertificateCheck.UPGRADE_FROM_DEBUG_TO_RELEASE) {
            return@withContext InstallDispatch.Blocked(
                "This release switches from the legacy debug key to Soundtrail's verified production " +
                    "release key. Export a backup in Settings first, uninstall once, and install the " +
                    "release APK — every update after that installs in place automatically."
            )
        }
        if (!canInstallPackages()) {
            return@withContext InstallDispatch.NeedsUnknownSourcesPermission
        }

        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        var committed = false
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(apkFile).use { input ->
                session.openWrite("soundtrail_update.apk", 0, apkFile.length()).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        digest.update(buf, 0, read)
                        out.write(buf, 0, read)
                    }
                    session.fsync(out)
                }
            }
            val streamedHex = digest.digest().joinToString("") { "%02x".format(it) }
            if (!AppUpdatePolicy.verifySha256ConstantTime(streamedHex, expectedSha256)) {
                session.abandon()
                runCatching { apkFile.delete() }
                return@withContext InstallDispatch.Blocked(
                    "Update file changed on disk before commit; installation aborted."
                )
            }

            val callbackIntent = Intent(appContext, UpdateInstallReceiver::class.java)
                .setAction(UpdateInstallReceiver.ACTION_INSTALL_STATUS)
                .setPackage(appContext.packageName)
            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(appContext, 94, callbackIntent, piFlags)
            session.commit(pending.intentSender)
            committed = true
            InstallDispatch.CommittedToPackageInstaller
        } finally {
            if (!committed) runCatching { session.abandon() }
            runCatching { session.close() }
        }
    }

    private suspend fun fetchAllowlistedAssetText(initialUrl: String): String {
        var currentUrl = AppUpdatePolicy.validateGitHubAssetUrl(initialUrl)
        for (hop in 0..AppUpdatePolicy.MAX_ALLOWED_REDIRECT_HOPS) {
            val resp = httpRequest(
                address = currentUrl,
                headers = mapOf("Accept" to "application/octet-stream, application/json, text/plain"),
                transport = TransportRule.HTTPS
            )
            if (resp.code in 200..299) return resp.body
            if (resp.isRedirect && hop < AppUpdatePolicy.MAX_ALLOWED_REDIRECT_HOPS) {
                val loc = resp.header("location")
                    ?: throw IOException("GitHub asset redirect was missing a Location header.")
                currentUrl = AppUpdatePolicy.validateGitHubAssetUrl(loc)
            } else {
                throw IOException("Failed to fetch release verification asset (HTTP ${resp.code}).")
            }
        }
        throw IOException("Too many redirects while fetching release verification asset.")
    }

    private suspend fun downloadAllowlistedAssetFile(
        initialUrl: String,
        destination: File,
        expectedBytes: Long,
        onProgress: (Int) -> Unit
    ): Pair<Long, String> {
        var currentUrl = AppUpdatePolicy.validateGitHubAssetUrl(initialUrl)
        for (hop in 0..AppUpdatePolicy.MAX_ALLOWED_REDIRECT_HOPS) {
            val resp = httpDownloadToFile(
                address = currentUrl,
                destination = destination,
                maxBytes = AppUpdatePolicy.MAX_APK_BYTES,
                onProgress = { written, contentLen ->
                    val denom = when {
                        expectedBytes > 0L -> expectedBytes
                        contentLen > 0L -> contentLen
                        else -> 0L
                    }
                    if (denom > 0L) {
                        val pct = ((written * 100L) / denom).toInt().coerceIn(0, 100)
                        onProgress(pct)
                    }
                },
                transport = TransportRule.HTTPS
            )
            if (resp.code in 200..299) {
                onProgress(100)
                return resp.bytesWritten to resp.sha256Hex
            }
            if (resp.isRedirect && hop < AppUpdatePolicy.MAX_ALLOWED_REDIRECT_HOPS) {
                val loc = resp.header("location")
                    ?: throw IOException("GitHub APK redirect was missing a Location header.")
                currentUrl = AppUpdatePolicy.validateGitHubAssetUrl(loc)
            } else {
                throw IOException("Failed to download update APK (HTTP ${resp.code}).")
            }
        }
        throw IOException("Too many redirects while downloading update APK.")
    }

    @Suppress("DEPRECATION")
    private fun getInstalledPackageInfo(pm: PackageManager, pkgName: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun readArchivePackageInfo(pm: PackageManager, apkFile: File): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun extractCertificateSha256s(pkgInfo: PackageInfo): Set<String> {
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pkgInfo.signingInfo
            when {
                info == null -> emptyArray()
                info.hasMultipleSigners() -> info.apkContentsSigners ?: emptyArray()
                else -> info.signingCertificateHistory ?: info.apkContentsSigners ?: emptyArray()
            }
        } else {
            pkgInfo.signatures ?: emptyArray()
        }
        val out = LinkedHashSet<String>()
        for (sig in signatures) {
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
            out += hash
        }
        return out
    }

    @Suppress("DEPRECATION")
    private fun readInstallerPackage(pm: PackageManager, pkgName: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(pkgName).installingPackageName
        } else {
            pm.getInstallerPackageName(pkgName)
        }
    }.getOrNull()
}
