package com.facevideo.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.facevideo.app.BuildConfig
import com.facevideo.app.appDarkTheme
import com.facevideo.app.appOrangeChocolateTheme
import com.facevideo.app.releaseUpdateCheckSignal
import com.facevideo.app.releaseUpdateCheckStatus
import com.facevideo.app.releaseUpdateCheckInProgress

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import androidx.core.content.FileProvider
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class AvailableRelease(
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val checksumUrl: String
)

internal object ReleaseUpdater {
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/arturwarlord/face_video/releases/latest"
    private const val APK_ASSET_NAME = "A-Chat.apk"
    private const val CHECKSUM_ASSET_NAME = "A-Chat.apk.sha256"
    private const val LEGACY_APK_ASSET_NAME = "ArturChat.apk"
    private const val LEGACY_CHECKSUM_ASSET_NAME = "ArturChat.apk.sha256"

    suspend fun findUpdate(): AvailableRelease? = withContext(Dispatchers.IO) {
        val response = getText(LATEST_RELEASE_URL)
        val release = JSONObject(response)
        val version = release.optString("tag_name").removePrefix("v").trim()
        if (version.isBlank() || !isNewerVersion(version, BuildConfig.VERSION_NAME)) {
            return@withContext null
        }

        val assets = release.optJSONArray("assets") ?: return@withContext null
        var apkUrl: String? = null
        var checksumUrl: String? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            when (asset.optString("name")) {
                APK_ASSET_NAME -> apkUrl = asset.optString("browser_download_url")
                CHECKSUM_ASSET_NAME -> checksumUrl = asset.optString("browser_download_url")
                LEGACY_APK_ASSET_NAME -> if (apkUrl.isNullOrBlank()) apkUrl = asset.optString("browser_download_url")
                LEGACY_CHECKSUM_ASSET_NAME -> if (checksumUrl.isNullOrBlank()) checksumUrl = asset.optString("browser_download_url")
            }
        }

        if (apkUrl.isNullOrBlank() || checksumUrl.isNullOrBlank()) return@withContext null
        AvailableRelease(
            versionName = version,
            notes = release.optString("body").take(1200),
            apkUrl = apkUrl,
            checksumUrl = checksumUrl
        )
    }

    suspend fun downloadAndInstall(
        context: Context,
        release: AvailableRelease,
        onProgress: (Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        val expectedHash = getText(release.checksumUrl)
            .trim()
            .substringBefore(' ')
            .lowercase()
        if (!expectedHash.matches(Regex("^[a-f0-9]{64}$"))) {
            throw IOException("Некорректная контрольная сумма обновления.")
        }

        val updateDirectory = File(context.cacheDir, "updates")
        if (!updateDirectory.exists() && !updateDirectory.mkdirs()) {
            throw IOException("Не удалось подготовить папку для обновления.")
        }
        val apkFile = File(updateDirectory, "A-Chat-update.apk")
        downloadFile(release.apkUrl, apkFile, onProgress)

        val actualHash = sha256(apkFile)
        if (!MessageDigest.isEqual(
                expectedHash.toByteArray(Charsets.US_ASCII),
                actualHash.toByteArray(Charsets.US_ASCII)
            )
        ) {
            apkFile.delete()
            throw IOException("Проверка целостности APK не пройдена. Обновление отменено.")
        }

        installApk(context, apkFile)
    }

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        fun parts(value: String): List<Int> = value.substringBefore('-')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }

        val left = parts(remote)
        val right = parts(current)
        for (index in 0 until maxOf(left.size, right.size)) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun getText(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "A-Chat-Android")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("Сервер обновлений ответил: HTTP $status")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun downloadFile(
        address: String,
        destination: File,
        onProgress: (Int) -> Unit
    ) {
        withContext(Dispatchers.IO) {
            val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "A-Chat-Android")
            }
            try {
                val status = connection.responseCode
                if (status !in 200..299) throw IOException("Не удалось скачать APK: HTTP $status")
                val total = connection.contentLengthLong
                var received = 0L
                connection.inputStream.use { input ->
                    FileOutputStream(destination).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            received += count
                            if (total > 0L) {
                                val percent = ((received * 100L) / total).toInt().coerceIn(0, 100)
                                withContext(Dispatchers.Main) { onProgress(percent) }
                            }
                        }
                        output.fd.sync()
                    }
                }
                if (!destination.isFile || destination.length() < 1_000_000L) {
                    throw IOException("Загруженный APK выглядит неполным.")
                }
            } catch (error: Exception) {
                destination.delete()
                throw error
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun installApk(context: Context, apkFile: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            throw InstallPermissionRequiredException()
        }

        // Launch Android's standard package installer directly with a temporary
        // read-only content URI. This avoids relying on an in-memory
        // PackageInstaller callback/StateFlow to surface the confirmation screen.
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }
}

internal class InstallPermissionRequiredException : IOException(
    "Нужно разрешить A-Chat устанавливать обновления из этого источника."
)

private const val ARTURCHAT_OFFICIAL_SITE = "https://arturwarlord.github.io/face_video/"

@Composable
fun ArturChatUpdateHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var availableRelease by remember { mutableStateOf<AvailableRelease?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    suspend fun refreshAvailableRelease() {
        releaseUpdateCheckInProgress.value = true
        releaseUpdateCheckStatus.value = "Проверяем наличие обновлений…"
        try {
            val release = ReleaseUpdater.findUpdate()
            availableRelease = release
            releaseUpdateCheckStatus.value = release?.let {
                "Доступно обновление ${it.versionName}"
            } ?: "Установлена последняя версия"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            releaseUpdateCheckStatus.value = "Не удалось проверить обновления"
            android.util.Log.w("ArturChatUpdater", "Could not check for a new release.", error)
        } finally {
            releaseUpdateCheckInProgress.value = false
        }
    }

    LaunchedEffect(Unit) {
        refreshAvailableRelease()
    }
    LaunchedEffect(releaseUpdateCheckSignal.value) {
        if (releaseUpdateCheckSignal.value > 0) {
            refreshAvailableRelease()
        }
    }

    content()

    val release = availableRelease
    if (release != null) {
        val updateHighlights = remember(release.notes) {
            release.notes.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("- ") || it.startsWith("• ") }
                .map {
                    it.removePrefix("- ")
                        .removePrefix("• ")
                        .replace("**", "")
                        .trim()
                }
                .filterNot {
                    it.startsWith("Следите за новостями", ignoreCase = true) ||
                        it.startsWith("Разработчик:", ignoreCase = true) ||
                        it.startsWith("Бета-тест:", ignoreCase = true)
                }
                .take(4)
                .map { if (it.length > 100) it.take(97).trimEnd() + "…" else it }
                .toList()
                .ifEmpty { listOf("Новые функции и улучшения") }
        }
        val isOrangeTheme = appOrangeChocolateTheme.value
        val isDarkTheme = appDarkTheme.value
        val dialogBackground = when {
            isOrangeTheme -> Color(0xFF2B160B)
            isDarkTheme -> Color(0xFF192231)
            else -> Color(0xFFFBFCFF)
        }
        val titleColor = when {
            isOrangeTheme -> Color(0xFFFFF1E6)
            isDarkTheme -> Color(0xFFF1F4FB)
            else -> Color(0xFF253047)
        }
        val bodyColor = when {
            isOrangeTheme -> Color(0xFFE8C9AD)
            isDarkTheme -> Color(0xFFC3CCDA)
            else -> Color(0xFF485464)
        }
        val mutedColor = when {
            isOrangeTheme -> Color(0xFFC7A58C)
            isDarkTheme -> Color(0xFF9AA8BC)
            else -> Color(0xFF788493)
        }
        val actionColor = when {
            isOrangeTheme -> Color(0xFFFF9B3D)
            isDarkTheme -> Color(0xFF91A4FF)
            else -> Color(0xFF5266D8)
        }
        val errorColor = when {
            isOrangeTheme -> Color(0xFFFFA08A)
            isDarkTheme -> Color(0xFFFFA7B1)
            else -> Color(0xFFBE5E67)
        }
        AlertDialog(
            onDismissRequest = { if (!isDownloading) availableRelease = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = dialogBackground,
            titleContentColor = titleColor,
            textContentColor = bodyColor,
            tonalElevation = 12.dp,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Доступно обновление",
                        color = titleColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        "Версия ${release.versionName}",
                        color = mutedColor,
                        fontSize = 12.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        "Что добавлено:",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = mutedColor
                    )
                    updateHighlights.forEach { item ->
                        Text(
                            "• $item",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = bodyColor
                        )
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(ARTURCHAT_OFFICIAL_SITE))
                                )
                            }.onFailure {
                                errorMessage = "Не удалось открыть сайт."
                            }
                        },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                    ) {
                        Text("Наш сайт ↗", fontSize = 12.sp, color = actionColor)
                    }
                    Text("Разработчик: Artur Ai", color = mutedColor, fontSize = 10.sp)
                    Text("Бета-тест: Rasul S, Radmir A", color = mutedColor, fontSize = 10.sp)

                    if (isDownloading) {
                        Spacer(Modifier.height(4.dp))
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            color = actionColor
                        )
                        Text("Загрузка: $progress%", fontSize = 11.sp, color = bodyColor)
                    }
                    if (errorMessage != null) {
                        Text(errorMessage.orEmpty(), fontSize = 11.sp, color = errorColor)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isDownloading,
                    onClick = {
                        scope.launch {
                            if (!context.packageManager.canRequestPackageInstalls()) {
                                errorMessage = "Разреши установку для A-Chat в системных настройках, вернись в приложение и нажми «Обновить» ещё раз."
                                ReleaseUpdater.openInstallPermissionSettings(context)
                                return@launch
                            }
                            isDownloading = true
                            errorMessage = null
                            progress = 0
                            try {
                                // The Android package installer opens immediately after
                                // the APK is downloaded and its SHA-256 is verified.
                                ReleaseUpdater.downloadAndInstall(context, release) { progress = it }
                            } catch (error: InstallPermissionRequiredException) {
                                errorMessage = error.message
                            } catch (error: Exception) {
                                errorMessage = error.message ?: "Не удалось установить обновление."
                            } finally {
                                isDownloading = false
                            }
                        }
                    }
                ) {
                    Text(
                        if (isDownloading) "Загрузка..." else "Обновить",
                        fontSize = 12.sp,
                        color = actionColor
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDownloading,
                    onClick = { availableRelease = null }
                ) { Text("Позже", fontSize = 12.sp, color = mutedColor) }
            }
        )
    }
}
