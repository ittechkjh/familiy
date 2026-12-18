package com.family.childapp

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object AppUpdater {
    const val APK_DOWNLOAD_URL = "https://github.com/ittechkjh/familiy/releases/latest/download/family-child-app.apk"
    const val CURRENT_VERSION = "1.5.1"

    private val executor = Executors.newSingleThreadExecutor()

    fun downloadAndInstall(
        activity: Activity,
        onProgress: (String) -> Unit,
        onFinish: () -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                activity,
                "앱 업데이트를 위해 [이 출처 허용]을 켜주세요! 설정 후 다시 업데이트 버튼을 눌러주세요.",
                Toast.LENGTH_LONG
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(intent)
            onFinish()
            return
        }

        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                activity.runOnUiThread { onProgress("⬇️ 최신 APK 연결 중...") }

                var targetUrl = APK_DOWNLOAD_URL
                var redirects = 0
                while (redirects < 6) {
                    conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 15000
                        readTimeout = 30000
                        setRequestProperty("User-Agent", "FamilyChildApp/$CURRENT_VERSION")
                    }
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location") ?: break
                        conn.disconnect()
                        targetUrl = loc
                        redirects++
                    } else {
                        break
                    }
                }

                if (conn == null || conn.responseCode !in 200..299) {
                    val errCode = conn?.responseCode ?: -1
                    activity.runOnUiThread {
                        Toast.makeText(activity, "다운로드 실패 (HTTP $errCode). 잠시 후 다시 시도해 주세요.", Toast.LENGTH_LONG).show()
                        onFinish()
                    }
                    return@execute
                }

                val totalBytes = conn.contentLengthLong
                val outFile = File(activity.cacheDir, "family-child-app-latest.apk")
                if (outFile.exists()) outFile.delete()

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastPct = -1
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt()
                                if (pct != lastPct && pct % 5 == 0) {
                                    lastPct = pct
                                    activity.runOnUiThread { onProgress("⬇️ 다운로드 중... ${pct}%") }
                                }
                            } else {
                                val kb = downloaded / 1024
                                activity.runOnUiThread { onProgress("⬇️ 다운로드 중... ${kb}KB") }
                            }
                        }
                        output.flush()
                    }
                }

                val apkUri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    outFile
                )

                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                activity.runOnUiThread {
                    Toast.makeText(activity, "✅ 다운로드 완료! [업데이트/설치]를 눌러주세요.", Toast.LENGTH_LONG).show()
                    activity.startActivity(installIntent)
                    onFinish()
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "업데이트 오류: ${e.message ?: "네트워크 확인 필요"}", Toast.LENGTH_LONG).show()
                    onFinish()
                }
            } finally {
                conn?.disconnect()
            }
        }
    }
}
