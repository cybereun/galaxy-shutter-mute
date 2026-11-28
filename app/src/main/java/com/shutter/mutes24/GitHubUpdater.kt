package com.shutter.mutes24

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkUrl: String?,
    val apkName: String?,
    val apkSizeBytes: Long
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val latestVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object GitHubUpdater {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun latestReleaseApiUrl(): String {
        return "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest"
    }

    fun checkLatestRelease(onResult: (UpdateCheckResult) -> Unit) {
        executor.execute {
            val result = try {
                val conn = (URL(latestReleaseApiUrl()).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "GalaxyShutterMute/${BuildConfig.VERSION_NAME}")
                }
                val code = conn.responseCode
                if (code == 404) {
                    UpdateCheckResult.Error("등록된 GitHub 릴리즈가 아직 없습니다.")
                } else if (code !in 200..299) {
                    UpdateCheckResult.Error("서버 응답 오류 (HTTP $code)")
                } else {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name", "").trim()
                    val cleanVersion = tag.removePrefix("v").removePrefix("V")
                    val notes = json.optString("body", "").trim()
                    val htmlUrl = json.optString("html_url", "")

                    var apkUrl: String? = null
                    var apkName: String? = null
                    var apkSize = 0L
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            val name = asset.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = asset.optString("browser_download_url", "").ifBlank { null }
                                apkName = name
                                apkSize = asset.optLong("size", 0L)
                                break
                            }
                        }
                    }

                    val release = ReleaseInfo(
                        tagName = tag,
                        versionName = cleanVersion,
                        releaseNotes = notes,
                        htmlUrl = htmlUrl,
                        apkUrl = apkUrl,
                        apkName = apkName,
                        apkSizeBytes = apkSize
                    )

                    if (cleanVersion.isNotBlank() && compareVersions(cleanVersion, BuildConfig.VERSION_NAME) > 0) {
                        UpdateCheckResult.UpdateAvailable(release)
                    } else {
                        UpdateCheckResult.UpToDate(cleanVersion.ifBlank { BuildConfig.VERSION_NAME })
                    }
                }
            } catch (t: Throwable) {
                UpdateCheckResult.Error("네트워크 확인 실패: ${t.localizedMessage ?: t.javaClass.simpleName}")
            }

            mainHandler.post { onResult(result) }
        }
    }

    fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit,
        onComplete: (Result<File>) -> Unit
    ) {
        val downloadUrl = release.apkUrl
        if (downloadUrl.isNullOrBlank()) {
            mainHandler.post {
                onComplete(Result.failure(IllegalStateException("릴리즈에 APK 파일이 첨부되어 있지 않습니다.")))
            }
            return
        }

        val appContext = context.applicationContext
        executor.execute {
            val result = runCatching {
                val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                // Clean old cached APKs
                updatesDir.listFiles()?.forEach { it.delete() }

                val fileName = release.apkName ?: "GalaxyShutterMute-v${release.versionName}.apk"
                val outFile = File(updatesDir, fileName)

                val conn = openFollowingRedirects(downloadUrl)
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSizeBytes

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    mainHandler.post { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
                outFile
            }
            mainHandler.post { onComplete(result) }
        }
    }

    fun triggerApkInstall(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        return true
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "GalaxyShutterMute/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) {
                    throw IllegalStateException("리다이렉트 주소가 비어 있습니다.")
                }
                currentUrl = next
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("다운로드 실패 (HTTP $code)")
            }
        }
        throw IllegalStateException("리다이렉트 횟수가 초과되었습니다.")
    }

    fun compareVersions(v1: String, v2: String): Int {
        val parts1 = v1.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val parts2 = v2.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val a = parts1.getOrElse(i) { 0 }
            val b = parts2.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }
}
