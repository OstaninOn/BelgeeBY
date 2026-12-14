package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.andrerinas.openheadunit.BuildConfig
import by.belgeeby.update.BelgeeUpdatePolicy
import io.github.queryparams.overtakelink.UpdateCheck
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preReleaseStage: Int, // 0 = alpha, 1 = beta, 2 = rc, 3 = stable release
    val preReleaseNumber: Int
) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (preReleaseStage != other.preReleaseStage) return preReleaseStage.compareTo(other.preReleaseStage)
        return preReleaseNumber.compareTo(other.preReleaseNumber)
    }

    companion object {
        fun parse(versionStr: String): AppVersion? {
            val clean = versionStr.trim()
                .removePrefix("v.")
                .removePrefix("V.")
                .removePrefix("v")
                .removePrefix("V")
                .trim()

            val parts = clean.split("-")
            val numParts = parts[0].split(".")
            val major = numParts.getOrNull(0)?.toIntOrNull() ?: return null
            val minor = numParts.getOrNull(1)?.toIntOrNull() ?: 0
            val patch = numParts.getOrNull(2)?.toIntOrNull() ?: 0

            var stage = 3 // default: stable
            var preNum = 0

            if (parts.size > 1) {
                val suffix = parts[1].lowercase()
                when {
                    suffix.startsWith("alpha") -> {
                        stage = 0
                        preNum = suffix.removePrefix("alpha").toIntOrNull() ?: 0
                    }
                    suffix.startsWith("beta") -> {
                        stage = 1
                        preNum = suffix.removePrefix("beta").toIntOrNull() ?: 0
                    }
                    suffix.startsWith("rc") -> {
                        stage = 2
                        preNum = suffix.removePrefix("rc").toIntOrNull() ?: 0
                    }
                }
            }

            return AppVersion(major, minor, patch, stage, preNum)
        }
    }
}

data class UpdateInfo(
    val isUpdateAvailable: Boolean,
    val latestVersionName: String,
    val currentVersionName: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val isPlayStore: Boolean
)

/** Compatibility entry point; all update checks use the BelgeeBY manifest policy. */
object UpdateChecker {
    const val GITHUB_RELEASES_WEB = BelgeeUpdatePolicy.RELEASES_URL

    fun isPlayStoreInstallation(context: Context): Boolean = try {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName == "com.android.vending"
    } catch (_: Exception) {
        false
    }

    suspend fun check(context: Context): Result<UpdateInfo> {
        if (!UpdateCheck.isEnabled(context)) {
            return Result.failure(IllegalStateException("OTA disabled for this build"))
        }
        return suspendCancellableCoroutine { continuation ->
            UpdateCheck.checkNow(context) { ok ->
                if (continuation.isActive) {
                    val version = UpdateCheck.availableVersion(context)
                    val result = if (ok) Result.success(UpdateInfo(
                        isUpdateAvailable = version != null,
                        latestVersionName = version ?: BuildConfig.VERSION_NAME,
                        currentVersionName = BuildConfig.VERSION_NAME,
                        releaseUrl = GITHUB_RELEASES_WEB,
                        apkUrl = UpdateCheck.apkUrl(context),
                        isPlayStore = false
                    )) else Result.failure(IllegalStateException("BelgeeBY OTA check failed"))
                    continuation.resume(result)
                }
            }
        }
    }

    fun openPlayStore(context: Context) {
        // BelgeeBY is distributed through its own channel, not the upstream Play Store listing.
        openGitHubReleases(context)
    }

    fun openGitHubReleases(context: Context, url: String = GITHUB_RELEASES_WEB) {
        if (!UpdateCheck.isEnabled(context) || !BelgeeUpdatePolicy.validReleaseLink(url)) return
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            AppLog.e("BelgeeBY OTA: Failed to open release link", e)
        }
    }
}
