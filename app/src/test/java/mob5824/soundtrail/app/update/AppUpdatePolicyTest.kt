package mob5824.soundtrail.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import mob5824.soundtrail.app.data.AppSettingsPolicy
import mob5824.soundtrail.app.integrations.EndpointPolicyException

class AppUpdatePolicyTest {

    private val prodCertSha = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
    private val otherCertSha = "ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00ff00"
    private val sampleApkSha = "1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef"

    @Test fun `parseGitHubRelease prefers production release APK over debug and ignores drafts`() {
        val releaseJson = "{" +
            "\"tag_name\":\"v1.3.0\"," +
            "\"draft\":false," +
            "\"prerelease\":false," +
            "\"body\":\"Verified Car Play release.\"," +
            "\"assets\":[" +
            "{\"name\":\"app-release-unsigned.apk\",\"size\":12000,\"browser_download_url\":\"https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/app-release-unsigned.apk\"}," +
            "{\"name\":\"soundtrail-1.3.0-debug.apk\",\"size\":14000,\"browser_download_url\":\"https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail-1.3.0-debug.apk\"}," +
            "{\"name\":\"soundtrail-1.3.0.apk\",\"size\":13500,\"browser_download_url\":\"https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail-1.3.0.apk\"}," +
            "{\"name\":\"soundtrail-1.3.0.apk.sha256\",\"size\":90,\"browser_download_url\":\"https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail-1.3.0.apk.sha256\"}," +
            "{\"name\":\"soundtrail-release-manifest.json\",\"size\":512,\"browser_download_url\":\"https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail-release-manifest.json\"}" +
            "]}"

        val candidate = AppUpdatePolicy.parseGitHubRelease(releaseJson)
        assertNotNull(candidate)
        assertEquals("1.3.0", candidate!!.versionName)
        assertEquals("soundtrail-1.3.0.apk", candidate.apkName)
        assertEquals("production", candidate.channel)
        assertEquals(13500L, candidate.apkSizeBytes)
        assertNotNull(candidate.manifestUrl)
        assertNotNull(candidate.checksumUrl)

        val draftJson = releaseJson.replace("\"draft\":false", "\"draft\":true")
        assertNull(AppUpdatePolicy.parseGitHubRelease(draftJson))
    }

    @Test fun `mergeManifest attaches exact versionCode, SHA-256, and X509 signer and refuses wrong applicationId`() {
        val base = ReleaseCandidate(
            versionName = "1.3.0",
            versionCode = null,
            tag = "v1.3.0",
            channel = "production",
            apkUrl = "https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail-1.3.0.apk",
            apkName = "soundtrail-1.3.0.apk",
            apkSizeBytes = 13500L,
            expectedSha256 = null,
            expectedSignerSha256 = null,
            releaseNotes = "",
            manifestUrl = null,
            checksumUrl = null
        )
        val manifestJson = "{" +
            "\"schema\":1," +
            "\"applicationId\":\"mob5824.soundtrail.app\"," +
            "\"versionName\":\"1.3.0\"," +
            "\"versionCode\":26," +
            "\"channel\":\"production\"," +
            "\"apkSizeBytes\":13500," +
            "\"apkSha256\":\"$sampleApkSha\"," +
            "\"signerCertSha256\":\"$prodCertSha\"," +
            "\"releaseNotes\":\"Signed release\"" +
            "}"

        val merged = AppUpdatePolicy.mergeManifest(base, manifestJson)
        assertEquals(26L, merged.versionCode)
        assertEquals(sampleApkSha, merged.expectedSha256)
        assertEquals(prodCertSha, merged.expectedSignerSha256)
        assertEquals("Signed release", merged.releaseNotes)

        val wrongAppJson = manifestJson.replace("mob5824.soundtrail.app", "com.evil.impostor")
        try {
            AppUpdatePolicy.mergeManifest(base, wrongAppJson)
            fail("Expected SecurityException for mismatched applicationId")
        } catch (_: SecurityException) {
            // Expected
        }
    }

    @Test fun `validateGitHubAssetUrl allows only HTTPS GitHub release hosts without credentials or traversal`() {
        val validCdn = "https://objects.githubusercontent.com/github-production-release-asset/123/soundtrail-1.3.0.apk"
        assertEquals(validCdn, AppUpdatePolicy.validateGitHubAssetUrl(validCdn))

        val rejected = listOf(
            "http://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail.apk",
            "https://evil.example.com/soundtrail-1.3.0.apk",
            "https://token@objects.githubusercontent.com/asset.apk",
            "https://objects.githubusercontent.com/a/../b/asset.apk"
        )
        rejected.forEach { bad ->
            try {
                AppUpdatePolicy.validateGitHubAssetUrl(bad)
                fail("Should have refused $bad")
            } catch (_: EndpointPolicyException) {
                // Expected
            }
        }
    }

    @Test fun `verifyDownloadedApkMetadata enforces size, SHA-256, packageName, monotonic versionCode, and X509 signer`() {
        val candidate = ReleaseCandidate(
            versionName = "1.3.0",
            versionCode = 26L,
            tag = "v1.3.0",
            channel = "production",
            apkUrl = "https://github.com/mob5824m-wq/SoundTrail/releases/download/v1.3.0/soundtrail-1.3.0.apk",
            apkName = "soundtrail-1.3.0.apk",
            apkSizeBytes = 50_000L,
            expectedSha256 = sampleApkSha,
            expectedSignerSha256 = prodCertSha,
            releaseNotes = "",
            manifestUrl = null,
            checksumUrl = null
        )

        val ok = AppUpdatePolicy.verifyDownloadedApkMetadata(
            installedPackageName = "mob5824.soundtrail.app",
            installedVersionCode = 25L,
            installedCertSha256s = setOf(prodCertSha),
            candidate = candidate,
            actualBytes = 50_000L,
            actualSha256Hex = sampleApkSha.uppercase(),
            archivePackageName = "mob5824.soundtrail.app",
            archiveVersionCode = 26L,
            archiveCertSha256s = setOf(prodCertSha)
        )
        assertTrue(ok is VerificationOutcome.Verified)
        assertEquals(
            CertificateCheck.MATCHES_INSTALLED,
            (ok as VerificationOutcome.Verified).certificateCheck
        )

        // Tampered SHA-256 -> Rejected
        val badHash = AppUpdatePolicy.verifyDownloadedApkMetadata(
            installedPackageName = "mob5824.soundtrail.app",
            installedVersionCode = 25L,
            installedCertSha256s = setOf(prodCertSha),
            candidate = candidate,
            actualBytes = 50_000L,
            actualSha256Hex = otherCertSha,
            archivePackageName = "mob5824.soundtrail.app",
            archiveVersionCode = 26L,
            archiveCertSha256s = setOf(prodCertSha)
        )
        assertTrue(badHash is VerificationOutcome.Rejected)

        // Rollback / downgrade attack (versionCode 25 <= installed 25) -> Rejected
        val downgrade = AppUpdatePolicy.verifyDownloadedApkMetadata(
            installedPackageName = "mob5824.soundtrail.app",
            installedVersionCode = 25L,
            installedCertSha256s = setOf(prodCertSha),
            candidate = candidate.copy(versionCode = 25L),
            actualBytes = 50_000L,
            actualSha256Hex = sampleApkSha,
            archivePackageName = "mob5824.soundtrail.app",
            archiveVersionCode = 25L,
            archiveCertSha256s = setOf(prodCertSha)
        )
        assertTrue(downgrade is VerificationOutcome.Rejected)

        // Forged / mismatched X.509 signing certificate -> Rejected
        val forgedCert = AppUpdatePolicy.verifyDownloadedApkMetadata(
            installedPackageName = "mob5824.soundtrail.app",
            installedVersionCode = 25L,
            installedCertSha256s = setOf(prodCertSha),
            candidate = candidate.copy(expectedSignerSha256 = otherCertSha),
            actualBytes = 50_000L,
            actualSha256Hex = sampleApkSha,
            archivePackageName = "mob5824.soundtrail.app",
            archiveVersionCode = 26L,
            archiveCertSha256s = setOf(otherCertSha)
        )
        assertTrue(forgedCert is VerificationOutcome.Rejected)
    }

    @Test fun `evaluateSignerCertificate recognizes one-time upgrade from debug key to production release key`() {
        val upgrade = AppUpdatePolicy.evaluateSignerCertificate(
            installedCertSha256s = setOf(AppUpdatePolicy.SHARED_DEBUG_CERT_SHA256),
            apkCertSha256s = setOf(prodCertSha),
            manifestSignerSha256 = prodCertSha
        )
        assertEquals(CertificateCheck.UPGRADE_FROM_DEBUG_TO_RELEASE, upgrade)

        // Without matching manifest signer expectation, a key change from debug is refused.
        val unverifiedSwitch = AppUpdatePolicy.evaluateSignerCertificate(
            installedCertSha256s = setOf(AppUpdatePolicy.SHARED_DEBUG_CERT_SHA256),
            apkCertSha256s = setOf(prodCertSha),
            manifestSignerSha256 = null
        )
        assertEquals(CertificateCheck.MISMATCH_REFUSED, unverifiedSwitch)
    }

    @Test fun `auto-update defaults are on for direct installs and F-Droid installer packages are recognized`() {
        assertTrue(AppSettingsPolicy.DEFAULT_AUTO_CHECK_UPDATES)
        assertTrue(AppSettingsPolicy.DEFAULT_AUTO_DOWNLOAD_UPDATES)
        assertEquals("F-Droid", AppUpdatePolicy.storeLabelForInstaller("org.fdroid.fdroid"))
        assertEquals("Droid-ify", AppUpdatePolicy.storeLabelForInstaller("com.looker.droidify"))
        assertNull(AppUpdatePolicy.storeLabelForInstaller(null))

        val manifest = MainSources.mainDir().resolve("AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        assertTrue(manifest.contains("android:name=\".update.UpdateInstallReceiver\""))
    }
}
