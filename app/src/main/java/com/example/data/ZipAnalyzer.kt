package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.DetectedProjectType
import com.example.model.ProjectAnalysis
import com.example.model.ZipEntryInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

class ZipAnalyzer(private val context: Context) {

    companion object {
        private const val MAX_EXTRACT_BYTES = 120L * 1024L * 1024L // 120 MB safety cap
        private const val MAX_FILE_COUNT = 2500
    }

    suspend fun analyzeFromUri(uri: Uri): Result<ProjectAnalysis> = withContext(Dispatchers.IO) {
        runCatching {
            val (fileName, reportedSize) = queryDisplayNameAndSize(uri)
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("دسترسی به فایل انتخاب‌شده امکان‌پذیر نیست.")
            stream.use { input ->
                analyzeStream(
                    inputStream = input,
                    sourceFileName = fileName,
                    reportedSize = reportedSize
                )
            }
        }
    }

    fun analyzeStream(
        inputStream: InputStream,
        sourceFileName: String,
        reportedSize: Long = 0L
    ): ProjectAnalysis {
        val sessionId = UUID.randomUUID().toString().take(8)
        val rawExtractDir = File(context.cacheDir, "extracted/$sessionId/raw").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val rawCanonicalRoot = rawExtractDir.canonicalPath + File.separator

        val rawEntries = mutableListOf<ZipEntryInfo>()
        var totalExtractedBytes = 0L
        var skippedHeavyCount = 0
        val warnings = mutableListOf<String>()

        BufferedInputStream(inputStream).use { buffered ->
            ZipInputStream(buffered).use { zis ->
                val buffer = ByteArray(8192)
                var entry = zis.nextEntry
                while (entry != null) {
                    val normalizedName = entry.name.replace('\\', '/').trimStart('/')
                    if (normalizedName.isNotEmpty() && !normalizedName.startsWith("__MACOSX/")) {
                        val isSkippedHeavy = normalizedName.contains("node_modules/") ||
                            normalizedName.contains(".git/") ||
                            normalizedName.contains("build/") ||
                            normalizedName.contains(".gradle/")

                        val targetFile = File(rawExtractDir, normalizedName)
                        val targetCanonical = targetFile.canonicalPath
                        if (!targetCanonical.startsWith(rawCanonicalRoot) &&
                            targetCanonical != rawExtractDir.canonicalPath
                        ) {
                            throw SecurityException("مسیر ناامن در فایل ZIP شناسایی شد: $normalizedName")
                        }

                        if (entry.isDirectory) {
                            if (!isSkippedHeavy) {
                                targetFile.mkdirs()
                            }
                        } else if (isSkippedHeavy) {
                            skippedHeavyCount++
                        } else if (rawEntries.size >= MAX_FILE_COUNT) {
                            skippedHeavyCount++
                        } else {
                            targetFile.parentFile?.mkdirs()
                            var entryBytes = 0L
                            FileOutputStream(targetFile).use { fos ->
                                while (true) {
                                    val read = zis.read(buffer)
                                    if (read <= 0) break
                                    if (totalExtractedBytes + read > MAX_EXTRACT_BYTES) {
                                        throw IllegalStateException("حجم فایل‌های استخراج‌شده بیش از حد مجاز (۱۲۰ مگابایت) است.")
                                    }
                                    fos.write(buffer, 0, read)
                                    entryBytes += read
                                    totalExtractedBytes += read
                                }
                            }
                            val ext = normalizedName.substringAfterLast('.', "").lowercase(Locale.ROOT)
                            rawEntries.add(
                                ZipEntryInfo(
                                    relativePath = normalizedName,
                                    sizeBytes = entryBytes,
                                    isDirectory = false,
                                    extension = ext
                                )
                            )
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        if (rawEntries.isEmpty()) {
            throw IllegalArgumentException("فایل ZIP معتبر نیست یا هیچ فایلی داخل آن وجود ندارد.")
        }

        // Unwrap single top-level folder if all entries share the same root directory
        val (effectiveRootDir, normalizedEntries) = unwrapSingleRootFolder(rawExtractDir, rawEntries)

        if (skippedHeavyCount > 0) {
            warnings.add("$skippedHeavyCount فایل کمکی (مانند node_modules یا .git) برای سرعت بیشتر نادیده گرفته شد.")
        }

        val pathsLower = normalizedEntries.associateBy { it.relativePath.lowercase(Locale.ROOT) }
        val hasIndexHtml = pathsLower.containsKey("index.html") ||
            normalizedEntries.any { it.relativePath.lowercase(Locale.ROOT).endsWith("/index.html") && it.relativePath.count { c -> c == '/' } <= 1 }
        val indexEntry = pathsLower["index.html"]
            ?: normalizedEntries.firstOrNull { it.relativePath.lowercase(Locale.ROOT).endsWith("/index.html") && it.relativePath.count { c -> c == '/' } <= 1 }

        val packageJsonEntry = pathsLower["package.json"]
        val hasPackageJson = packageJsonEntry != null
        val hasRequirementsTxt = pathsLower.containsKey("requirements.txt") ||
            normalizedEntries.any { it.extension == "py" }
        val hasGradleBuild = pathsLower.containsKey("build.gradle.kts") ||
            pathsLower.containsKey("build.gradle") ||
            pathsLower.containsKey("app/build.gradle.kts") ||
            pathsLower.containsKey("app/build.gradle")
        val hasCsproj = normalizedEntries.any { it.extension == "csproj" || it.extension == "sln" }
        val hasPubspec = pathsLower.containsKey("pubspec.yaml")

        val packageJsonText = packageJsonEntry?.let { File(effectiveRootDir, it.relativePath).takeIf { f -> f.exists() }?.readText() }
        val indexHtmlText = indexEntry?.let { File(effectiveRootDir, it.relativePath).takeIf { f -> f.exists() }?.readText() }

        val detectedType = detectProjectType(
            hasIndexHtml = hasIndexHtml,
            hasPackageJson = hasPackageJson,
            packageJsonText = packageJsonText,
            hasRequirementsTxt = hasRequirementsTxt,
            hasGradleBuild = hasGradleBuild,
            hasCsproj = hasCsproj,
            hasPubspec = hasPubspec
        )

        val entryPoint = findEntryPoint(detectedType, normalizedEntries, indexEntry?.relativePath)
        val rawBaseName = sourceFileName.substringBeforeLast('.').ifBlank { "MyApp" }
        val detectedAppName = extractAppName(packageJsonText, indexHtmlText, rawBaseName)
        val suggestedPackageId = buildSafePackageId(detectedAppName)

        if (!hasIndexHtml && detectedType != DetectedProjectType.WEB_STATIC && detectedType != DetectedProjectType.REACT_VITE) {
            warnings.add("این پروژه فایل index.html ندارد؛ برای خروجی وب‌اپ iOS یک پوسته وب معرفی ساخته می‌شود و برای APK/EXE از بیلد ابری استفاده کنید.")
        }

        return ProjectAnalysis(
            sessionId = sessionId,
            sourceFileName = sourceFileName,
            archiveSizeBytes = if (reportedSize > 0) reportedSize else totalExtractedBytes,
            extractedRootPath = effectiveRootDir.absolutePath,
            totalFiles = normalizedEntries.size,
            totalUncompressedBytes = totalExtractedBytes,
            detectedType = detectedType,
            entryPoint = entryPoint,
            detectedAppName = detectedAppName,
            suggestedPackageId = suggestedPackageId,
            hasIndexHtml = hasIndexHtml,
            hasPackageJson = hasPackageJson,
            hasRequirementsTxt = hasRequirementsTxt,
            hasGradleBuild = hasGradleBuild,
            hasCsproj = hasCsproj,
            hasPubspec = hasPubspec,
            fileEntries = normalizedEntries.sortedBy { it.relativePath },
            warnings = warnings
        )
    }

    private fun unwrapSingleRootFolder(
        rawRoot: File,
        entries: List<ZipEntryInfo>
    ): Pair<File, List<ZipEntryInfo>> {
        val topSegments = entries.map { it.relativePath.substringBefore('/') }.distinct()
        if (topSegments.size == 1 && entries.all { it.relativePath.contains('/') }) {
            val singleDirName = topSegments.first()
            val candidateDir = File(rawRoot, singleDirName)
            if (candidateDir.isDirectory) {
                val prefix = "$singleDirName/"
                val unwrapped = entries.map {
                    it.copy(relativePath = it.relativePath.removePrefix(prefix))
                }
                return candidateDir to unwrapped
            }
        }
        return rawRoot to entries
    }

    private fun detectProjectType(
        hasIndexHtml: Boolean,
        hasPackageJson: Boolean,
        packageJsonText: String?,
        hasRequirementsTxt: Boolean,
        hasGradleBuild: Boolean,
        hasCsproj: Boolean,
        hasPubspec: Boolean
    ): DetectedProjectType {
        return when {
            hasGradleBuild -> DetectedProjectType.ANDROID_GRADLE
            hasPubspec -> DetectedProjectType.FLUTTER_APP
            hasCsproj -> DetectedProjectType.DOTNET_APP
            hasPackageJson && packageJsonText != null -> {
                val lower = packageJsonText.lowercase(Locale.ROOT)
                when {
                    lower.contains("\"vite\"") || lower.contains("\"react\"") || lower.contains("\"vue\"") ->
                        DetectedProjectType.REACT_VITE
                    else -> DetectedProjectType.NODE_WEB
                }
            }
            hasIndexHtml -> DetectedProjectType.WEB_STATIC
            hasRequirementsTxt -> DetectedProjectType.PYTHON_APP
            else -> DetectedProjectType.GENERIC_ARCHIVE
        }
    }

    private fun findEntryPoint(
        type: DetectedProjectType,
        entries: List<ZipEntryInfo>,
        indexPath: String?
    ): String? {
        return when (type) {
            DetectedProjectType.WEB_STATIC, DetectedProjectType.REACT_VITE ->
                indexPath ?: entries.firstOrNull { it.relativePath == "package.json" }?.relativePath
            DetectedProjectType.NODE_WEB ->
                entries.firstOrNull { it.relativePath == "package.json" }?.relativePath ?: indexPath
            DetectedProjectType.PYTHON_APP ->
                entries.firstOrNull { it.relativePath in listOf("main.py", "app.py", "run.py") }?.relativePath
                    ?: entries.firstOrNull { it.extension == "py" }?.relativePath
            DetectedProjectType.ANDROID_GRADLE ->
                entries.firstOrNull { it.relativePath.endsWith("MainActivity.kt") || it.relativePath.endsWith("MainActivity.java") }?.relativePath
                    ?: entries.firstOrNull { it.relativePath.endsWith("build.gradle.kts") || it.relativePath.endsWith("build.gradle") }?.relativePath
            DetectedProjectType.DOTNET_APP ->
                entries.firstOrNull { it.extension == "csproj" }?.relativePath
            DetectedProjectType.FLUTTER_APP ->
                entries.firstOrNull { it.relativePath == "lib/main.dart" }?.relativePath ?: "pubspec.yaml"
            DetectedProjectType.GENERIC_ARCHIVE ->
                entries.firstOrNull()?.relativePath
        }
    }

    private fun extractAppName(
        packageJson: String?,
        indexHtml: String?,
        fallback: String
    ): String {
        if (!indexHtml.isNullOrBlank()) {
            val titleMatch = Regex("<title>([^<]{1,40})</title>", RegexOption.IGNORE_CASE).find(indexHtml)
            val title = titleMatch?.groupValues?.getOrNull(1)?.trim()
            if (!title.isNullOrBlank() && !title.equals("Document", ignoreCase = true)) {
                return title
            }
        }
        if (!packageJson.isNullOrBlank()) {
            val nameMatch = Regex("\"name\"\\s*:\\s*\"([^\"]{1,40})\"").find(packageJson)
            val pkgName = nameMatch?.groupValues?.getOrNull(1)?.trim()
            if (!pkgName.isNullOrBlank()) {
                return pkgName.replace('-', ' ').replace('_', ' ')
                    .replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }
        return fallback.replace('-', ' ').replace('_', ' ').take(30).ifBlank { "MyApp" }
    }

    private fun buildSafePackageId(appName: String): String {
        val slug = appName.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]"), "")
            .take(18)
            .ifBlank { "webapp" }
        return "com.zipforge.$slug"
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "project.zip"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }
}
