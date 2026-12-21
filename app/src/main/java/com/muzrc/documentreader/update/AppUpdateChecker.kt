package com.muzrc.documentreader.update

import android.os.Build
import com.muzrc.documentreader.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class UpdateReleaseInfo(
    val latestVersionName: String,
    val latestVersionCode: Int?,
    val releaseNotes: String,
    val releasePageUrl: String,
    val recommendedApkName: String,
    val recommendedDownloadUrl: String?,
    val sourceLabel: String
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(
        val currentVersionName: String,
        val currentVersionCode: Int,
        val release: UpdateReleaseInfo
    ) : UpdateCheckResult

    data class UpToDate(
        val currentVersionName: String,
        val currentVersionCode: Int,
        val latestVersionName: String,
        val sourceLabel: String
    ) : UpdateCheckResult

    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Penyemak kemas kini MANUAL melalui `version.json` di repositori GitHub MuzRC/Document-Reader
 * (tiada semakan automatik semasa aplikasi dibuka — hanya jalan apabila pengguna menekan butang).
 * Menyokong fallback ke GitHub Releases API jika `version.json` belum tersedia.
 */
object AppUpdateChecker {

    private const val REPO_OWNER = "MuzRC"
    private const val REPO_NAME = "Document-Reader"
    private const val VERSION_JSON_URL =
        "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/main/version.json"
    private const val RELEASES_API_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    fun currentDevicePreferredAbi(): String {
        val abis = Build.SUPPORTED_ABIS.orEmpty()
        return when {
            abis.any { it.equals("arm64-v8a", ignoreCase = true) } -> "arm64-v8a"
            abis.any { it.equals("armeabi-v7a", ignoreCase = true) } -> "armeabi-v7a"
            else -> abis.firstOrNull().orEmpty().ifBlank { "arm64-v8a" }
        }
    }

    suspend fun checkForUpdate(
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        preferredAbi: String = currentDevicePreferredAbi()
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val primary = fetchVersionJson(preferredAbi)
        val releaseInfo = when (primary) {
            is FetchOutcome.Ok -> primary.info
            is FetchOutcome.NotFound -> {
                when (val fallback = fetchLatestReleaseApi(preferredAbi)) {
                    is FetchOutcome.Ok -> fallback.info
                    is FetchOutcome.NotFound -> {
                        return@withContext UpdateCheckResult.Error(
                            "Fail version.json dan halaman release GitHub belum ditemui lagi."
                        )
                    }
                    is FetchOutcome.Failed -> {
                        return@withContext UpdateCheckResult.Error(fallback.message)
                    }
                }
            }
            is FetchOutcome.Failed -> {
                return@withContext UpdateCheckResult.Error(primary.message)
            }
        }

        val isNewer = isRemoteNewer(
            remoteVersion = releaseInfo.latestVersionName,
            remoteCode = releaseInfo.latestVersionCode,
            localVersion = currentVersionName,
            localCode = currentVersionCode
        )

        if (isNewer) {
            UpdateCheckResult.UpdateAvailable(
                currentVersionName = currentVersionName,
                currentVersionCode = currentVersionCode,
                release = releaseInfo
            )
        } else {
            UpdateCheckResult.UpToDate(
                currentVersionName = currentVersionName,
                currentVersionCode = currentVersionCode,
                latestVersionName = releaseInfo.latestVersionName,
                sourceLabel = releaseInfo.sourceLabel
            )
        }
    }

    internal fun isRemoteNewer(
        remoteVersion: String,
        remoteCode: Int?,
        localVersion: String,
        localCode: Int
    ): Boolean {
        val cmp = compareSemVer(remoteVersion, localVersion)
        if (cmp != 0) return cmp > 0
        if (remoteCode != null && remoteCode > 0 && localCode > 0) {
            return remoteCode > localCode
        }
        return false
    }

    internal fun compareSemVer(a: String, b: String): Int {
        val partsA = extractNumericParts(a)
        val partsB = extractNumericParts(b)
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun extractNumericParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val core = cleaned.substringBefore('-').substringBefore('+')
        return core.split('.').mapNotNull { it.trim().toIntOrNull() }
    }

    private sealed interface FetchOutcome {
        data class Ok(val info: UpdateReleaseInfo) : FetchOutcome
        data object NotFound : FetchOutcome
        data class Failed(val message: String) : FetchOutcome
    }

    private fun fetchVersionJson(preferredAbi: String): FetchOutcome {
        return when (val http = getHttps(VERSION_JSON_URL, acceptHeader = "application/json")) {
            is HttpOutcome.Success -> {
                val parsed = parseVersionJson(http.body, preferredAbi)
                if (parsed != null) {
                    FetchOutcome.Ok(parsed)
                } else {
                    FetchOutcome.Failed("Format fail version.json tidak dapat dibaca.")
                }
            }
            is HttpOutcome.HttpError -> {
                if (http.code == 404) {
                    FetchOutcome.NotFound
                } else {
                    FetchOutcome.Failed("Gagal menyemak version.json (HTTP ${http.code}).")
                }
            }
            is HttpOutcome.NetworkError -> FetchOutcome.Failed(http.message)
        }
    }

    private fun fetchLatestReleaseApi(preferredAbi: String): FetchOutcome {
        return when (val http = getHttps(RELEASES_API_URL, acceptHeader = "application/vnd.github+json")) {
            is HttpOutcome.Success -> {
                val parsed = parseGitHubReleaseApi(http.body, preferredAbi)
                if (parsed != null) {
                    FetchOutcome.Ok(parsed)
                } else {
                    FetchOutcome.Failed("Respons GitHub Releases tidak dapat dibaca.")
                }
            }
            is HttpOutcome.HttpError -> {
                if (http.code == 404) {
                    FetchOutcome.NotFound
                } else {
                    FetchOutcome.Failed("Gagal menyemak GitHub Releases (HTTP ${http.code}).")
                }
            }
            is HttpOutcome.NetworkError -> FetchOutcome.Failed(http.message)
        }
    }

    private fun parseVersionJson(rawJson: String, preferredAbi: String): UpdateReleaseInfo? {
        return runCatching {
            val obj = JSONObject(rawJson)
            val versionRaw = firstNonBlank(
                obj.optString("version"),
                obj.optString("versionName"),
                obj.optString("version_name"),
                obj.optString("latestVersion"),
                obj.optString("latest_version"),
                obj.optString("tag_name"),
                obj.optString("tag")
            )
            if (versionRaw.isBlank()) return@runCatching null

            val cleanVer = versionRaw.removePrefix("v").removePrefix("V")
            val versionCode = listOf(
                obj.optInt("versionCode", -1),
                obj.optInt("version_code", -1),
                obj.optInt("buildCode", -1),
                obj.optInt("build_code", -1),
                obj.optInt("build", -1)
            ).firstOrNull { it > 0 }

            val notes = firstNonBlank(
                obj.optString("changelog"),
                obj.optString("release_notes"),
                obj.optString("releaseNotes"),
                obj.optString("notes"),
                obj.optString("body")
            )

            val releasePage = sanitizeHttpsUrl(
                firstNonBlank(
                    obj.optString("release_url"),
                    obj.optString("releaseUrl"),
                    obj.optString("html_url"),
                    obj.optString("url")
                )
            ) ?: RELEASES_PAGE_URL

            val abiKeyCandidates = if (preferredAbi == "arm64-v8a") {
                listOf("arm64_url", "arm64Url", "apk_arm64", "arm64_v8a_url", "download_url", "downloadUrl")
            } else {
                listOf("armeabi_url", "armv7_url", "armeabiUrl", "apk_armeabi", "armeabi_v7a_url", "download_url", "downloadUrl")
            }
            var directUrl = abiKeyCandidates
                .map { obj.optString(it) }
                .firstNotNullOfOrNull { sanitizeHttpsUrl(it) }

            val assetsObj = obj.optJSONObject("apks") ?: obj.optJSONObject("downloads")
            if (directUrl == null && assetsObj != null) {
                directUrl = sanitizeHttpsUrl(assetsObj.optString(preferredAbi))
            }

            val apkFileName = "Document-Reader-v$cleanVer-$preferredAbi-signed.apk"
            UpdateReleaseInfo(
                latestVersionName = cleanVer,
                latestVersionCode = versionCode,
                releaseNotes = notes,
                releasePageUrl = releasePage,
                recommendedApkName = apkFileName,
                recommendedDownloadUrl = directUrl,
                sourceLabel = "version.json"
            )
        }.getOrNull()
    }

    private fun parseGitHubReleaseApi(rawJson: String, preferredAbi: String): UpdateReleaseInfo? {
        return runCatching {
            val obj = JSONObject(rawJson)
            val tagRaw = firstNonBlank(obj.optString("tag_name"), obj.optString("name"))
            if (tagRaw.isBlank()) return@runCatching null

            val cleanVer = tagRaw.removePrefix("v").removePrefix("V")
            val notes = obj.optString("body").orEmpty().trim()
            val htmlUrl = sanitizeHttpsUrl(obj.optString("html_url")) ?: RELEASES_PAGE_URL

            var directUrl: String? = null
            var apkName = "Document-Reader-v$cleanVer-$preferredAbi-signed.apk"
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val url = sanitizeHttpsUrl(asset.optString("browser_download_url"))
                    if (name.contains(preferredAbi, ignoreCase = true) && name.endsWith(".apk", ignoreCase = true) && url != null) {
                        apkName = name
                        directUrl = url
                        break
                    }
                }
            }

            UpdateReleaseInfo(
                latestVersionName = cleanVer,
                latestVersionCode = null,
                releaseNotes = notes,
                releasePageUrl = htmlUrl,
                recommendedApkName = apkName,
                recommendedDownloadUrl = directUrl,
                sourceLabel = "GitHub Releases"
            )
        }.getOrNull()
    }

    private sealed interface HttpOutcome {
        data class Success(val body: String) : HttpOutcome
        data class HttpError(val code: Int) : HttpOutcome
        data class NetworkError(val message: String) : HttpOutcome
    }

    private fun getHttps(urlString: String, acceptHeader: String): HttpOutcome {
        val safeUrl = sanitizeHttpsUrl(urlString)
            ?: return HttpOutcome.NetworkError("Alamat kemas kini tidak sah.")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(safeUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "Document-Reader-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.use { input ->
                    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
                }
                HttpOutcome.Success(body)
            } else {
                HttpOutcome.HttpError(code)
            }
        } catch (_: SocketTimeoutException) {
            HttpOutcome.NetworkError("Semakan kemas kini tamat tempoh (timeout). Semak sambungan internet anda.")
        } catch (_: UnknownHostException) {
            HttpOutcome.NetworkError("Tiada sambungan internet untuk menyemak kemas kini.")
        } catch (_: SSLException) {
            HttpOutcome.NetworkError("Ralat sijil keselamatan HTTPS semasa menyemak kemas kini.")
        } catch (t: Throwable) {
            HttpOutcome.NetworkError(
                "Gagal menyemak kemas kini: ${t.localizedMessage ?: "Ralat rangkaian."}"
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun firstNonBlank(vararg values: String?): String {
        for (value in values) {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isNotEmpty() && !trimmed.equals("null", ignoreCase = true)) {
                return trimmed
            }
        }
        return ""
    }

    fun sanitizeHttpsUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else null
    }
}
