package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.GitHubCloudBuilder
import com.example.data.SettingsRepository
import com.example.data.TargetPackager
import com.example.data.ZipAnalyzer
import com.example.model.AnalyzerUiState
import com.example.model.BuildConfigOptions
import com.example.model.BuildUiState
import com.example.model.CloudVerifyState
import com.example.model.GeneratedArtifact
import com.example.model.GitHubSettings
import com.example.model.OutputMode
import com.example.model.ProjectAnalysis
import com.example.model.TargetPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ZipForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val analyzer = ZipAnalyzer(application)
    private val packager = TargetPackager(application)
    private val cloudBuilder = GitHubCloudBuilder(application)
    private val settingsRepo = SettingsRepository(application)

    val githubSettings: StateFlow<GitHubSettings> = settingsRepo.githubSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GitHubSettings())

    val darkTheme: StateFlow<Boolean> = settingsRepo.darkThemeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val savedArtifacts: StateFlow<List<GeneratedArtifact>> = settingsRepo.artifactsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _analyzerState = MutableStateFlow<AnalyzerUiState>(AnalyzerUiState.Idle)
    val analyzerState: StateFlow<AnalyzerUiState> = _analyzerState.asStateFlow()

    private val _buildConfig = MutableStateFlow(
        BuildConfigOptions(
            appName = "MyApp",
            packageId = "com.zipforge.myapp"
        )
    )
    val buildConfig: StateFlow<BuildConfigOptions> = _buildConfig.asStateFlow()

    private val _buildState = MutableStateFlow<BuildUiState>(BuildUiState.Idle)
    val buildState: StateFlow<BuildUiState> = _buildState.asStateFlow()

    private val _cloudVerifyState = MutableStateFlow<CloudVerifyState>(CloudVerifyState.Idle)
    val cloudVerifyState: StateFlow<CloudVerifyState> = _cloudVerifyState.asStateFlow()

    private val _activePreviewArtifact = MutableStateFlow<GeneratedArtifact?>(null)
    val activePreviewArtifact: StateFlow<GeneratedArtifact?> = _activePreviewArtifact.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    fun pickAndAnalyzeZip(uri: Uri) {
        viewModelScope.launch {
            _buildState.value = BuildUiState.Idle
            _analyzerState.value = AnalyzerUiState.Analyzing("در حال خواندن و بررسی ساختار ZIP...")
            analyzer.analyzeFromUri(uri)
                .onSuccess { analysis ->
                    _analyzerState.value = AnalyzerUiState.Ready(analysis)
                    val defaultTarget = when {
                        analysis.hasIndexHtml -> TargetPlatform.IOS_WEB_APP
                        analysis.hasGradleBuild || analysis.hasPubspec -> TargetPlatform.ANDROID_APK
                        analysis.hasRequirementsTxt || analysis.hasCsproj -> TargetPlatform.WINDOWS_EXE
                        else -> TargetPlatform.IOS_WEB_APP
                    }
                    _buildConfig.value = BuildConfigOptions(
                        appName = analysis.detectedAppName,
                        packageId = analysis.suggestedPackageId,
                        versionName = "1.0.0",
                        themeColorHex = "#0B101B",
                        startUrl = "./index.html",
                        targetPlatform = defaultTarget,
                        outputMode = OutputMode.LOCAL_PACKAGE
                    )
                }
                .onFailure { err ->
                    _analyzerState.value = AnalyzerUiState.Error(
                        err.localizedMessage ?: "خطا در تحلیل فایل ZIP"
                    )
                }
        }
    }

    fun updateAppName(name: String) {
        _buildConfig.update { it.copy(appName = name) }
    }

    fun updatePackageId(packageId: String) {
        _buildConfig.update { it.copy(packageId = packageId) }
    }

    fun updateVersion(version: String) {
        _buildConfig.update { it.copy(versionName = version) }
    }

    fun updateThemeColor(hex: String) {
        _buildConfig.update { it.copy(themeColorHex = hex) }
    }

    fun selectTargetPlatform(platform: TargetPlatform) {
        _buildConfig.update { current ->
            val adjustedMode = if (platform == TargetPlatform.IOS_WEB_APP) {
                OutputMode.LOCAL_PACKAGE
            } else {
                current.outputMode
            }
            current.copy(targetPlatform = platform, outputMode = adjustedMode)
        }
        _buildState.value = BuildUiState.Idle
    }

    fun selectOutputMode(mode: OutputMode) {
        _buildConfig.update { it.copy(outputMode = mode) }
        _buildState.value = BuildUiState.Idle
    }

    fun startBuild() {
        val ready = _analyzerState.value as? AnalyzerUiState.Ready ?: return
        val analysis: ProjectAnalysis = ready.analysis
        val config = _buildConfig.value.let {
            it.copy(
                appName = it.appName.trim().ifBlank { analysis.detectedAppName },
                packageId = it.packageId.trim().ifBlank { analysis.suggestedPackageId },
                versionName = it.versionName.trim().ifBlank { "1.0.0" }
            )
        }

        viewModelScope.launch {
            val logs = mutableListOf<String>()
            suspend fun appendLog(line: String, progress: Float) {
                logs.add(line)
                _buildState.value = BuildUiState.Running(
                    progress = progress,
                    statusMessage = line,
                    logs = logs.toList()
                )
            }

            try {
                appendLog("[ZipForge] شروع پردازش برای پلتفرم ${config.targetPlatform.persianTitle}...", 0.08f)
                val staged = packager.packageProject(analysis, config) { msg ->
                    appendLog(msg, 0.35f)
                }

                val finalArtifact = if (config.targetPlatform != TargetPlatform.IOS_WEB_APP &&
                    config.outputMode == OutputMode.GITHUB_CLOUD_BUILD
                ) {
                    val settings = githubSettings.value
                    cloudBuilder.runCloudBuild(settings, staged, config) { pct, msg ->
                        appendLog(msg, pct)
                    }
                } else {
                    staged.artifact
                }

                settingsRepo.addArtifact(finalArtifact)
                appendLog("[ZipForge] عملیات با موفقیت کامل شد: ${finalArtifact.fileName}", 1.0f)
                _buildState.value = BuildUiState.Success(finalArtifact, logs.toList())
            } catch (ex: Exception) {
                val errMsg = ex.localizedMessage ?: "خطای ناشناخته در هنگام ساخت خروجی"
                logs.add("[ERROR] $errMsg")
                _buildState.value = BuildUiState.Error(errMsg, logs.toList())
            }
        }
    }

    fun openPreview(artifact: GeneratedArtifact) {
        if (!artifact.previewDirPath.isNullOrBlank()) {
            _activePreviewArtifact.value = artifact
        }
    }

    fun closePreview() {
        _activePreviewArtifact.value = null
    }

    fun deleteArtifact(artifact: GeneratedArtifact) {
        viewModelScope.launch {
            settingsRepo.removeArtifact(artifact)
            _statusBannerMessage.value = "فایل ${artifact.fileName} حذف شد."
        }
    }

    fun exportArtifactToUri(artifact: GeneratedArtifact, destinationUri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val source = File(artifact.filePath)
                    if (!source.exists()) throw IllegalStateException("فایل خروجی یافت نشد.")
                    val out = getApplication<Application>().contentResolver.openOutputStream(destinationUri)
                        ?: throw IllegalStateException("امکان نوشتن در مسیر انتخاب‌شده نیست.")
                    out.use { output ->
                        source.inputStream().use { input -> input.copyTo(output) }
                    }
                }
            }.onSuccess {
                _statusBannerMessage.value = "فایل ${artifact.fileName} با موفقیت ذخیره شد."
            }.onFailure { err ->
                _statusBannerMessage.value = err.localizedMessage ?: "خطا در ذخیره فایل"
            }
        }
    }

    fun saveAndVerifyGitHub(settings: GitHubSettings) {
        viewModelScope.launch {
            settingsRepo.saveGitHubSettings(settings)
            _cloudVerifyState.value = CloudVerifyState.Checking
            _cloudVerifyState.value = cloudBuilder.verifyConnection(settings)
        }
    }

    fun saveGitHubOnly(settings: GitHubSettings) {
        viewModelScope.launch {
            settingsRepo.saveGitHubSettings(settings)
            _statusBannerMessage.value = "تنظیمات GitHub ذخیره شد."
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setDarkTheme(enabled)
        }
    }

    fun clearBanner() {
        _statusBannerMessage.value = null
    }
}
