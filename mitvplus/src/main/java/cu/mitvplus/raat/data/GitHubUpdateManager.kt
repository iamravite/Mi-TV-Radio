package cu.mitvplus.raat.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import cu.mitvplus.raat.BuildConfig
import cu.mitvplus.raat.data.portal.DnsXResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class GitHubReleaseInfo(
    val tagName: String,
    val versionCode: Int,
    val releaseName: String,
    val notes: String,
    val apkUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val assetUpdatedAt: String = "",
    val assetId: Long = 0L,
    val assetDigest: String = "",
    val assetApiUrl: String = ""
) {
    fun normalizedSha256(): String = GitHubUpdateManager.normalizeSha256(assetDigest)

    fun fingerprint(): String {
        return listOf(
            versionCode.toString(),
            assetId.toString(),
            normalizedSha256(),
            assetUpdatedAt.trim(),
            apkSizeBytes.toString()
        ).joinToString("|")
    }
}

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val isUpToDate: Boolean = false,
    val availableRelease: GitHubReleaseInfo? = null,
    val showPromptDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val canInstallUnknownApps: Boolean = true,
    val errorMessage: String? = null,
    val statusMessage: String? = null
)

object GitHubUpdateManager {

    const val GITHUB_RELEASES_API_URL =
        "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/latest"

    fun parseVersionCode(tagOrVersion: String): Int {
        val cleaned = tagOrVersion.trim().removePrefix("v").removePrefix("V")
        val digitsOnly = cleaned.filter { it.isDigit() }
        if (digitsOnly.isEmpty()) return 0
        // Support YYMMDD (6 digits) or YYMMDDXX (trimmed/parsed safely)
        return digitsOnly.take(9).toIntOrNull() ?: 0
    }

    private data class CandidateApkAsset(
        val name: String,
        val url: String,
        val apiUrl: String,
        val size: Long,
        val updatedAt: String,
        val assetId: Long,
        val digest: String,
        val isMovil: Boolean,
        val isFireTv: Boolean
    )

    private fun isMiTvPlusAssetName(lowerName: String): Boolean {
        return "mitvplus" in lowerName ||
            "mitv+" in lowerName ||
            "mi-tv-plus" in lowerName ||
            "multivision" in lowerName
    }

    private fun isMovilAssetName(lowerName: String): Boolean {
        return "movil" in lowerName || "mobile" in lowerName
    }

    private fun isFireTvAssetName(lowerName: String): Boolean {
        return "firetv" in lowerName ||
            "fire-tv" in lowerName ||
            "fire_tv" in lowerName ||
            "-tv-" in lowerName ||
            "_tv_" in lowerName ||
            "-tv." in lowerName
    }

    private fun assetMatchesVariant(
        candidate: CandidateApkAsset,
        targetVariant: String,
        releaseHasVariantTags: Boolean
    ): Int {
        return when (targetVariant.trim().lowercase()) {
            "movil", "mobile" -> if (candidate.isMovil && !candidate.isFireTv) 2 else 0
            else -> when {
                candidate.isFireTv && !candidate.isMovil -> 2
                !releaseHasVariantTags && !candidate.isMovil -> 1
                else -> 0
            }
        }
    }

    fun normalizeSha256(raw: String?): String {
        val candidate = raw
            ?.trim()
            ?.takeUnless { it.equals("null", ignoreCase = true) }
            ?.removePrefix("sha256:")
            ?.removePrefix("SHA256:")
            ?.trim()
            ?.lowercase()
            .orEmpty()
        return if (candidate.length == 64 && candidate.all { it in '0'..'9' || it in 'a'..'f' }) {
            candidate
        } else {
            ""
        }
    }

    private fun extractSha256FromNotes(notes: String, assetName: String): String {
        if (notes.isBlank() || assetName.isBlank()) return ""
        val escapedName = Regex.escape(assetName.trim())
        val patterns = listOf(
            Regex("""$escapedName[^\r\n0-9a-fA-F]{1,32}([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE),
            Regex("""([0-9a-fA-F]{64})\s+\*?$escapedName""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val match = regex.find(notes) ?: continue
            val hex = normalizeSha256(match.groupValues.getOrNull(1))
            if (hex.isNotEmpty()) return hex
        }
        return ""
    }

    fun parseReleaseJson(
        rawJson: String,
        targetVariant: String = BuildConfig.APP_VARIANT
    ): GitHubReleaseInfo? {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        if (obj.optBoolean("draft", false)) return null

        val tag = obj.optString("tag_name", "").takeUnless { obj.isNull("tag_name") }?.trim().orEmpty()
        val releaseName = obj.optString("name", "").takeUnless { obj.isNull("name") }?.trim().orEmpty().ifEmpty { tag }
        val notes = obj.optString("body", "").takeUnless { obj.isNull("body") }?.trim().orEmpty()
        val assets = obj.optJSONArray("assets") ?: return null

        val apkAssets = mutableListOf<CandidateApkAsset>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "").takeUnless { asset.isNull("name") }?.trim().orEmpty()
            val browserUrl = asset.optString("browser_download_url", "")
                .takeUnless { asset.isNull("browser_download_url") }?.trim().orEmpty()
            val apiUrl = asset.optString("url", "")
                .takeUnless { asset.isNull("url") }?.trim().orEmpty()
            val usableUrl = browserUrl.takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: apiUrl.takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: ""
            if (name.endsWith(".apk", ignoreCase = true) && usableUrl.isNotEmpty()) {
                val lower = name.lowercase()
                if (!isMiTvPlusAssetName(lower)) continue
                val rawDigest = if (asset.isNull("digest")) "" else asset.optString("digest", "").trim()
                val resolvedDigest = normalizeSha256(rawDigest)
                    .ifEmpty { extractSha256FromNotes(notes, name) }
                apkAssets += CandidateApkAsset(
                    name = name,
                    url = usableUrl,
                    apiUrl = apiUrl.takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty(),
                    size = asset.optLong("size", 0L),
                    updatedAt = asset.optString("updated_at", "").takeUnless { asset.isNull("updated_at") }?.trim().orEmpty(),
                    assetId = asset.optLong("id", 0L),
                    digest = resolvedDigest,
                    isMovil = isMovilAssetName(lower),
                    isFireTv = isFireTvAssetName(lower)
                )
            }
        }
        if (apkAssets.isEmpty()) return null

        val releaseHasVariantTags = apkAssets.any { it.isMovil || it.isFireTv }
        var best: CandidateApkAsset? = null
        var bestScore = 0
        for (candidate in apkAssets) {
            val score = assetMatchesVariant(candidate, targetVariant, releaseHasVariantTags)
            if (score > bestScore) {
                bestScore = score
                best = candidate
            }
        }
        val selected = best ?: return null

        val parsedCode = parseVersionCode(tag).takeIf { it > 0 } ?: parseVersionCode(selected.name)
        if (parsedCode <= 0 && selected.digest.isEmpty()) return null

        val variantFileTag = if (targetVariant.equals("movil", ignoreCase = true) ||
            targetVariant.equals("mobile", ignoreCase = true)
        ) "Movil" else "TV"

        return GitHubReleaseInfo(
            tagName = tag.ifEmpty { selected.name },
            versionCode = parsedCode,
            releaseName = releaseName.ifEmpty { "Mi TV + $tag" },
            notes = notes,
            apkUrl = selected.url,
            apkFileName = selected.name.ifEmpty { "MiTVPlus-$variantFileTag-$parsedCode.apk" },
            apkSizeBytes = selected.size,
            assetUpdatedAt = selected.updatedAt,
            assetId = selected.assetId,
            assetDigest = selected.digest,
            assetApiUrl = selected.apiUrl
        )
    }

    fun isUpdateAvailable(
        release: GitHubReleaseInfo,
        currentVersionCode: Int,
        installedApkSizeBytes: Long = -1L,
        installedApkSha256: String? = null,
        acknowledgedFingerprint: String? = null
    ): Boolean {
        val remoteSha = release.normalizedSha256()
        val localSha = normalizeSha256(installedApkSha256)

        // Primary check: any change in the GitHub release APK SHA-256 vs the installed APK SHA-256
        // signals a new build to install, regardless of versionCode tag.
        if (remoteSha.isNotEmpty() && localSha.isNotEmpty()) {
            return remoteSha != localSha
        }

        // If local APK SHA-256 is unavailable on device, compare remote SHA-256 against the
        // acknowledged/previously installed release SHA-256 before falling back to versionCode/size.
        if (remoteSha.isNotEmpty() && !acknowledgedFingerprint.isNullOrBlank()) {
            val ackSha = acknowledgedFingerprint
                .split('|')
                .getOrNull(2)
                ?.let(::normalizeSha256)
                .orEmpty()
            if (ackSha.isNotEmpty()) {
                return remoteSha != ackSha
            }
        }

        if (release.versionCode > currentVersionCode) return true
        if (release.versionCode < currentVersionCode) return false

        if (!acknowledgedFingerprint.isNullOrBlank() && release.fingerprint() != acknowledgedFingerprint) {
            return true
        }

        if (release.apkSizeBytes > 0L && installedApkSizeBytes > 0L &&
            release.apkSizeBytes != installedApkSizeBytes
        ) {
            return true
        }

        return false
    }

    fun computeFileSha256(file: File): String? {
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    md.update(buf, 0, r)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    fun computeLocalApkInfo(context: Context): Triple<Long, String?, String> {
        return runCatching {
            val sourcePath = context.applicationInfo?.sourceDir.orEmpty()
            val apkFile = if (sourcePath.isNotBlank()) File(sourcePath) else null
            val size = if (apkFile != null && apkFile.exists()) apkFile.length() else -1L
            val pkgInfo = runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }.getOrNull()
            val updateTime = pkgInfo?.lastUpdateTime ?: 0L
            val sha256 = if (apkFile != null && apkFile.exists() && size in 1L..(300L * 1024L * 1024L)) {
                computeFileSha256(apkFile)
            } else {
                null
            }
            val sig = "${BuildConfig.VERSION_CODE}:$size:$updateTime:${sha256.orEmpty()}"
            Triple(size, sha256, sig)
        }.getOrDefault(Triple(-1L, null, "${BuildConfig.VERSION_CODE}:0:0:"))
    }

    /**
     * Removes temporary/partial downloads and already-installed or stale update APKs from cacheDir/updates.
     */
    fun cleanupUpdateApks(
        context: Context,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        installedApkSha256: String? = null,
        deleteAll: Boolean = false
    ): Int {
        val updatesDir = File(context.cacheDir, "updates")
        if (!updatesDir.exists() || !updatesDir.isDirectory) return 0
        val files = updatesDir.listFiles() ?: return 0
        var deletedCount = 0
        val now = System.currentTimeMillis()
        for (file in files) {
            if (!file.isFile) continue
            val lower = file.name.lowercase()
            val shouldDelete = when {
                deleteAll -> true
                lower.endsWith(".part") -> true
                lower.endsWith(".apk") -> {
                    val parsedVer = parseVersionCode(file.name)
                    val isForeignVariant = (isMovilAssetName(lower) && !BuildConfig.IS_MOBILE) ||
                        (isFireTvAssetName(lower) && BuildConfig.IS_MOBILE)
                    val localSha = normalizeSha256(installedApkSha256)
                    val fileSha = if (localSha.isNotEmpty()) normalizeSha256(computeFileSha256(file)) else ""
                    val isSameShaInstalled = localSha.isNotEmpty() && fileSha == localSha
                    val isSameOrOlderWithoutSha = localSha.isEmpty() &&
                        (parsedVer in 1 until currentVersionCode || parsedVer == currentVersionCode)
                    val isExpired = now - file.lastModified() > 24L * 60L * 60L * 1000L
                    isForeignVariant || isSameShaInstalled || isSameOrOlderWithoutSha || isExpired
                }
                else -> true
            }
            if (shouldDelete && runCatching { file.delete() }.getOrDefault(false)) {
                deletedCount++
            }
        }
        return deletedCount
    }

    private fun variantUserAgent(): String {
        val prefix = if (BuildConfig.IS_MOBILE) "MiTVPlus-Movil" else "MiTVPlus-TV"
        return "$prefix/${BuildConfig.VERSION_NAME}"
    }

    fun normalizedReleasesToken(rawToken: String = BuildConfig.RELEASES_READ_TOKEN): String {
        val cleaned = rawToken.trim().trim('"')
        if (cleaned.isEmpty() ||
            cleaned.equals("null", ignoreCase = true) ||
            cleaned.equals("RELEASES_READ_TOKEN", ignoreCase = true) ||
            cleaned.contains("DEFAULT_VALUE", ignoreCase = true)
        ) {
            return ""
        }
        return cleaned
    }

    fun resolveAssetDownloadTarget(
        release: GitHubReleaseInfo,
        rawToken: String = BuildConfig.RELEASES_READ_TOKEN
    ): Pair<String, Boolean> {
        val token = normalizedReleasesToken(rawToken)
        if (token.isNotEmpty()) {
            val apiAssetUrl = release.assetApiUrl
                .trim()
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: if (release.assetId > 0L) {
                    "https://api.github.com/repos/iamravite/Mi-TV-Radio/releases/assets/${release.assetId}"
                } else {
                    release.apkUrl
                }
            return apiAssetUrl to true
        }
        return release.apkUrl to false
    }

    private fun buildReleasesApiRequest(url: String, token: String): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", variantUserAgent())
        if (token.isNotEmpty()) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder.build()
    }

    private fun formatGitHubHttpError(code: Int, hasToken: Boolean, isDownload: Boolean): String {
        return when {
            code == 401 || code == 403 -> if (hasToken) {
                "Credencial de actualización inválida o sin permiso"
            } else {
                "Servicio de actualización temporalmente restringido"
            }
            code == 404 && !hasToken -> "No hay actualizaciones disponibles en este momento"
            isDownload -> "No se pudo descargar la actualización. Intenta más tarde."
            else -> "No se pudo comprobar si hay actualizaciones. Intenta más tarde."
        }
    }

    suspend fun fetchLatestRelease(
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        installedApkSizeBytes: Long = -1L,
        installedApkSha256: String? = null,
        acknowledgedFingerprint: String? = null,
        client: OkHttpClient = DnsXResolver.sharedOkHttpClient(),
        authToken: String = BuildConfig.RELEASES_READ_TOKEN
    ): Result<GitHubReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val token = normalizedReleasesToken(authToken)
            val request = buildReleasesApiRequest(GITHUB_RELEASES_API_URL, token)

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error(formatGitHubHttpError(response.code, token.isNotEmpty(), isDownload = false))
                }
                val body = response.body?.string().orEmpty()
                val release = parseReleaseJson(body) ?: return@runCatching null
                if (isUpdateAvailable(
                        release = release,
                        currentVersionCode = currentVersionCode,
                        installedApkSizeBytes = installedApkSizeBytes,
                        installedApkSha256 = installedApkSha256,
                        acknowledgedFingerprint = acknowledgedFingerprint
                    )
                ) {
                    release
                } else {
                    null
                }
            }
        }
    }

    suspend fun fetchRawLatestRelease(
        client: OkHttpClient = DnsXResolver.sharedOkHttpClient(),
        authToken: String = BuildConfig.RELEASES_READ_TOKEN
    ): Result<GitHubReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val token = normalizedReleasesToken(authToken)
            val request = buildReleasesApiRequest(GITHUB_RELEASES_API_URL, token)

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error(formatGitHubHttpError(response.code, token.isNotEmpty(), isDownload = false))
                }
                val body = response.body?.string().orEmpty()
                parseReleaseJson(body)
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: GitHubReleaseInfo,
        client: OkHttpClient = DnsXResolver.sharedOkHttpClient(),
        authToken: String = BuildConfig.RELEASES_READ_TOKEN,
        onProgress: (downloadedBytes: Long, totalBytes: Long, progress: Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val token = normalizedReleasesToken(authToken)
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.name != release.apkFileName) {
                    old.delete()
                }
            }
            if (release.apkSizeBytes > 0L &&
                updatesDir.usableSpace < release.apkSizeBytes + 20L * 1024L * 1024L
            ) {
                runCatching { File(context.cacheDir, "image_cache").deleteRecursively() }
            }
            if (release.apkSizeBytes > 0L &&
                updatesDir.usableSpace < release.apkSizeBytes + 4L * 1024L * 1024L
            ) {
                error("Espacio de almacenamiento insuficiente en el equipo para descargar la actualización.")
            }
            val destFile = File(context.cacheDir, "updates/${release.apkFileName}")
            val tempFile = File(updatesDir, "${release.apkFileName}.part")

            val (downloadUrl, useAuthAssetEndpoint) = resolveAssetDownloadTarget(release, token)
            val reqBuilder = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", variantUserAgent())
            if (useAuthAssetEndpoint && token.isNotEmpty()) {
                reqBuilder
                    .header("Accept", "application/octet-stream")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("Authorization", "Bearer $token")
            }
            val request = reqBuilder.build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error(formatGitHubHttpError(response.code, token.isNotEmpty(), isDownload = true))
                }
                val body = response.body ?: error("Archivo de actualización vacío")
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastUiReportAt = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastUiReportAt >= 120L) {
                                lastUiReportAt = now
                                val progress = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                                onProgress(downloaded, total, progress)
                            }
                        }
                        output.flush()
                        onProgress(downloaded, total.coerceAtLeast(downloaded), 1f)
                    }
                }
            }

            if (!tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                error("El paquete descargado está vacío")
            }
            if (release.apkSizeBytes > 0L && tempFile.length() != release.apkSizeBytes) {
                val actualLen = tempFile.length()
                tempFile.delete()
                error("Descarga incompleta ($actualLen / ${release.apkSizeBytes} bytes)")
            }
            val expectedSha = release.assetDigest
                .removePrefix("sha256:")
                .removePrefix("SHA256:")
                .trim()
                .lowercase()
            if (expectedSha.length == 64) {
                val actualSha = computeFileSha256(tempFile).orEmpty().lowercase()
                if (actualSha != expectedSha) {
                    tempFile.delete()
                    error("Integridad del APK inválida (SHA-256 no coincide)")
                }
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            destFile
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
        } else {
            true
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            apkFile
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return startFirstResolvableIntent(context, listOf(viewIntent))
    }

    /**
     * Opens Fire TV / Android settings to grant "Install Unknown Apps" permission for MultiVision.
     */
    fun openUnknownAppSourcesSettings(context: Context): Boolean {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
            // Fire TV My Fire TV / Security settings fallbacks
            add(
                Intent().apply {
                    component = ComponentName(
                        "com.amazon.tv.settings.v2",
                        "com.amazon.tv.settings.v2.tv.developer.DeveloperOptionsActivity"
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            add(
                Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            add(
                Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
        return startFirstResolvableIntent(context, candidates)
    }

    /**
     * Opens Developer Options ("Opciones para desarrolladores") on Fire TV / Android TV so
     * ADB debugging / "Apps from Unknown Sources" can be enabled easily.
     */
    fun openDeveloperOptionsSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName(
                    "com.amazon.tv.settings.v2",
                    "com.amazon.tv.settings.v2.tv.developer.DeveloperOptionsActivity"
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("com.amazon.device.settings.action.DEVELOPER_OPTIONS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        return startFirstResolvableIntent(context, candidates)
    }

    private fun startFirstResolvableIntent(context: Context, intents: List<Intent>): Boolean {
        val pm = context.packageManager
        for (intent in intents) {
            val resolved = runCatching { pm.resolveActivity(intent, 0) != null }.getOrDefault(false)
            if (resolved) {
                val started = runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (started) return true
            }
        }
        return false
    }
}
