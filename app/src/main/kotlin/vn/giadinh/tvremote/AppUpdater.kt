package vn.giadinh.tvremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.giadinh.tvremote.core.AppRelease
import vn.giadinh.tvremote.core.AppUpdate

private const val MAX_APK_BYTES = 50L * 1024 * 1024

enum class InstallResult { Started, NeedsPermission }

/** Tai APK ban moi tu GitHub Releases va mo trinh cai dat he thong. */
class AppUpdater(private val context: Context) {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val currentVersion: String by lazy {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0"
    }

    suspend fun check(): AppRelease? {
        val latest = AppUpdate.fetchLatest() ?: return null
        return latest.takeIf { AppUpdate.isNewer(it.version, currentVersion) }
    }

    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "tv-remote-${release.version}.apk")
        if (target.exists() && release.apkSize > 0 && target.length() == release.apkSize) {
            onProgress(1f)
            return@withContext target
        }
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "tv-remote-${release.version}.apk.part")
        val request = Request.Builder()
            .url(release.apkUrl)
            .header("User-Agent", "RemoteTivi-Android")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Không tải được bản cập nhật (lỗi ${response.code})")
                if (!response.request.url.isHttps) throw IOException("Liên kết tải không an toàn")
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize
                if (total > MAX_APK_BYTES) throw IOException("Tệp cập nhật quá lớn")
                var readTotal = 0L
                val buffer = ByteArray(8192)
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            readTotal += n
                            if (readTotal > MAX_APK_BYTES) throw IOException("Tệp cập nhật quá lớn")
                            output.write(buffer, 0, n)
                            if (total > 0) onProgress((readTotal.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            if (!part.renameTo(target)) throw IOException("Không lưu được tệp cài đặt")
            onProgress(1f)
            target
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    fun install(apkFile: File): InstallResult {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settings)
            return InstallResult.NeedsPermission
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return InstallResult.Started
    }
}
