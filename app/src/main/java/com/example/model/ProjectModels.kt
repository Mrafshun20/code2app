package com.example.model

enum class TargetPlatform(
    val id: String,
    val extensionLabel: String,
    val persianTitle: String
) {
    ANDROID_APK("android", ".apk / Gradle", "اندروید (APK)"),
    WINDOWS_EXE("windows", ".exe / Bundle", "ویندوز (EXE)"),
    IOS_WEB_APP("ios_pwa", "iOS Web App", "وب‌اپ آی‌او‌اس (PWA)")
}

enum class OutputMode(val id: String) {
    LOCAL_PACKAGE("local"),
    GITHUB_CLOUD_BUILD("cloud")
}

enum class DetectedProjectType(val label: String, val supportsDirectIosPwa: Boolean) {
    WEB_STATIC("HTML5 / CSS / JS", true),
    REACT_VITE("React / Vite / Web", true),
    NODE_WEB("Node.js / Electron", true),
    PYTHON_APP("Python Application", false),
    ANDROID_GRADLE("Android Gradle Project", false),
    DOTNET_APP(".NET / C# Project", false),
    FLUTTER_APP("Flutter Project", false),
    GENERIC_ARCHIVE("Source Archive", false)
}

data class ZipEntryInfo(
    val relativePath: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val extension: String
)

data class ProjectAnalysis(
    val sessionId: String,
    val sourceFileName: String,
    val archiveSizeBytes: Long,
    val extractedRootPath: String,
    val totalFiles: Int,
    val totalUncompressedBytes: Long,
    val detectedType: DetectedProjectType,
    val entryPoint: String?,
    val detectedAppName: String,
    val suggestedPackageId: String,
    val hasIndexHtml: Boolean,
    val hasPackageJson: Boolean,
    val hasRequirementsTxt: Boolean,
    val hasGradleBuild: Boolean,
    val hasCsproj: Boolean,
    val hasPubspec: Boolean,
    val fileEntries: List<ZipEntryInfo>,
    val warnings: List<String>
)

data class BuildConfigOptions(
    val appName: String,
    val packageId: String,
    val versionName: String = "1.0.0",
    val themeColorHex: String = "#0B101B",
    val startUrl: String = "./index.html",
    val targetPlatform: TargetPlatform = TargetPlatform.IOS_WEB_APP,
    val outputMode: OutputMode = OutputMode.LOCAL_PACKAGE
)

data class GeneratedArtifact(
    val id: String,
    val title: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val targetPlatform: TargetPlatform,
    val outputMode: OutputMode,
    val createdAtMillis: Long,
    val summary: String,
    val previewDirPath: String? = null
)

data class GitHubSettings(
    val token: String = "",
    val owner: String = "",
    val repo: String = "",
    val branch: String = "main"
) {
    val isConfigured: Boolean
        get() = token.isNotBlank() && owner.isNotBlank() && repo.isNotBlank()
}

sealed interface AnalyzerUiState {
    data object Idle : AnalyzerUiState
    data class Analyzing(val fileName: String) : AnalyzerUiState
    data class Ready(val analysis: ProjectAnalysis) : AnalyzerUiState
    data class Error(val message: String) : AnalyzerUiState
}

sealed interface BuildUiState {
    data object Idle : BuildUiState
    data class Running(val progress: Float, val statusMessage: String, val logs: List<String>) : BuildUiState
    data class Success(val artifact: GeneratedArtifact, val logs: List<String>) : BuildUiState
    data class Error(val message: String, val logs: List<String>) : BuildUiState
}

sealed interface CloudVerifyState {
    data object Idle : CloudVerifyState
    data object Checking : CloudVerifyState
    data class Verified(val login: String, val repoFullName: String, val defaultBranch: String) : CloudVerifyState
    data class Failed(val message: String) : CloudVerifyState
}
