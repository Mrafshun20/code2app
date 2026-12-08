package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.TargetPackager
import com.example.model.AnalyzerUiState
import com.example.model.BuildConfigOptions
import com.example.model.BuildUiState
import com.example.model.GeneratedArtifact
import com.example.model.GitHubSettings
import com.example.model.OutputMode
import com.example.model.ProjectAnalysis
import com.example.model.TargetPlatform
import com.example.ui.theme.AndroidBadgeColor
import com.example.ui.theme.IosBadgeColor
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WindowsBadgeColor

private val ThemeSwatches = listOf(
    "#0B101B" to Color(0xFF0B101B),
    "#0891B2" to Color(0xFF0891B2),
    "#059669" to Color(0xFF059669),
    "#4F46E5" to Color(0xFF4F46E5),
    "#E11D48" to Color(0xFFE11D48)
)

@Composable
fun BuilderScreen(
    analyzerState: AnalyzerUiState,
    buildConfig: BuildConfigOptions,
    buildState: BuildUiState,
    githubSettings: GitHubSettings,
    onPickZipClick: () -> Unit,
    onSelectPlatform: (TargetPlatform) -> Unit,
    onSelectOutputMode: (OutputMode) -> Unit,
    onAppNameChange: (String) -> Unit,
    onPackageIdChange: (String) -> Unit,
    onVersionChange: (String) -> Unit,
    onThemeColorChange: (String) -> Unit,
    onStartBuildClick: () -> Unit,
    onOpenCloudSettings: () -> Unit,
    onPreviewArtifact: (GeneratedArtifact) -> Unit,
    onSaveArtifact: (GeneratedArtifact) -> Unit,
    onShareArtifact: (GeneratedArtifact) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                HeroZipCard(
                    hasLoadedProject = analyzerState is AnalyzerUiState.Ready,
                    onPickZipClick = onPickZipClick
                )
            }

            when (analyzerState) {
                is AnalyzerUiState.Idle -> {
                    item {
                        SupportedFormatsCard()
                    }
                }

                is AnalyzerUiState.Analyzing -> {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(16.dp))
                                Text(
                                    text = analyzerState.fileName,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }

                is AnalyzerUiState.Error -> {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = analyzerState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                is AnalyzerUiState.Ready -> {
                    item {
                        ProjectAnalysisCard(analysis = analyzerState.analysis)
                    }

                    item {
                        TargetSelectionSection(
                            selectedPlatform = buildConfig.targetPlatform,
                            selectedMode = buildConfig.outputMode,
                            githubConfigured = githubSettings.isConfigured,
                            onSelectPlatform = onSelectPlatform,
                            onSelectOutputMode = onSelectOutputMode,
                            onOpenCloudSettings = onOpenCloudSettings
                        )
                    }

                    item {
                        OutputConfigCard(
                            config = buildConfig,
                            onAppNameChange = onAppNameChange,
                            onPackageIdChange = onPackageIdChange,
                            onVersionChange = onVersionChange,
                            onThemeColorChange = onThemeColorChange
                        )
                    }

                    item {
                        val isBuilding = buildState is BuildUiState.Running
                        Button(
                            onClick = onStartBuildClick,
                            enabled = !isBuilding,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .testTag("build_output_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            if (isBuilding) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(stringResource(R.string.action_building))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Build,
                                    contentDescription = null
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.action_build_now),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }

                    if (buildState !is BuildUiState.Idle) {
                        item {
                            BuildStatusAndLogsCard(
                                buildState = buildState,
                                onPreviewArtifact = onPreviewArtifact,
                                onSaveArtifact = onSaveArtifact,
                                onShareArtifact = onShareArtifact
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun HeroZipCard(
    hasLoadedProject: Boolean,
    onPickZipClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_workbench_1796742005393),
                contentDescription = stringResource(R.string.cd_hero_banner),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC0B101B),
                                Color(0xE60B101B)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.hero_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            text = "APK • EXE • iOS Web App",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.hero_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFCBD5E1)
                )

                Button(
                    onClick = onPickZipClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("pick_zip_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (hasLoadedProject) R.string.action_change_zip else R.string.action_pick_zip
                        ),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SupportedFormatsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "پشتیبانی هوشمند از پروژه‌های ZIP",
                style = MaterialTheme.typography.titleMedium
            )
            FormatBullet(
                icon = Icons.Rounded.PhoneIphone,
                tint = IosBadgeColor,
                title = "پروژه‌های وب (HTML/CSS/JS/React/Vite)",
                desc = "ساخت مستقیم بسته iOS Web App (PWA) روی گوشی + پیش‌نمایش زنده + تبدیل به پروژه Android/Windows"
            )
            FormatBullet(
                icon = Icons.Rounded.Android,
                tint = AndroidBadgeColor,
                title = "پروژه‌های Android Gradle و Flutter",
                desc = "تولید فایل .apk واقعی از طریق GitHub Actions یا آماده‌سازی کامل خط بیلد"
            )
            FormatBullet(
                icon = Icons.Rounded.DesktopWindows,
                tint = WindowsBadgeColor,
                title = "پروژه‌های Python، .NET و Node.js",
                desc = "ساخت خروجی .exe ویندوز (PyInstaller / Electron / dotnet) در بیلد ابری یا دانلود پکیج آماده"
            )
        }
    }
}

@Composable
private fun FormatBullet(
    icon: ImageVector,
    tint: Color,
    title: String,
    desc: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            color = tint.copy(alpha = 0.15f),
            shape = RoundedCornerShape(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .padding(8.dp)
                    .size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = desc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProjectAnalysisCard(analysis: ProjectAnalysis) {
    var showTree by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.section_analysis),
                    style = MaterialTheme.typography.titleLarge
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = analysis.detectedType.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = analysis.sourceFileName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${analysis.totalFiles} files • ${TargetPackager.formatBytes(analysis.totalUncompressedBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                analysis.entryPoint?.let { entry ->
                    Text(
                        text = "Entry: $entry",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            analysis.warnings.forEach { warn ->
                Surface(
                    color = WarningAmber.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = WarningAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = warn,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showTree = !showTree }
                    .padding(vertical = 6.dp, horizontal = 4.dp)
                    .testTag("toggle_file_tree_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "مشاهده لیست فایل‌ها (${analysis.fileEntries.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (showTree) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(visible = showTree) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            analysis.fileEntries.take(35).forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = entry.relativePath,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = TargetPackager.formatBytes(entry.sizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (analysis.fileEntries.size > 35) {
                                Text(
                                    text = "... +${analysis.fileEntries.size - 35} more files",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetSelectionSection(
    selectedPlatform: TargetPlatform,
    selectedMode: OutputMode,
    githubConfigured: Boolean,
    onSelectPlatform: (TargetPlatform) -> Unit,
    onSelectOutputMode: (OutputMode) -> Unit,
    onOpenCloudSettings: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.section_target),
            style = MaterialTheme.typography.titleLarge
        )

        TargetPlatformCard(
            title = stringResource(R.string.target_ios_title),
            subtitle = stringResource(R.string.target_ios_desc),
            badge = "ساخت مستقیم روی گوشی",
            icon = Icons.Rounded.PhoneIphone,
            accentColor = IosBadgeColor,
            selected = selectedPlatform == TargetPlatform.IOS_WEB_APP,
            testTag = "target_ios_card",
            onClick = { onSelectPlatform(TargetPlatform.IOS_WEB_APP) }
        )

        TargetPlatformCard(
            title = stringResource(R.string.target_android_title),
            subtitle = stringResource(R.string.target_android_desc),
            badge = ".APK",
            icon = Icons.Rounded.Android,
            accentColor = AndroidBadgeColor,
            selected = selectedPlatform == TargetPlatform.ANDROID_APK,
            testTag = "target_android_card",
            onClick = { onSelectPlatform(TargetPlatform.ANDROID_APK) }
        )

        TargetPlatformCard(
            title = stringResource(R.string.target_windows_title),
            subtitle = stringResource(R.string.target_windows_desc),
            badge = ".EXE",
            icon = Icons.Rounded.DesktopWindows,
            accentColor = WindowsBadgeColor,
            selected = selectedPlatform == TargetPlatform.WINDOWS_EXE,
            testTag = "target_windows_card",
            onClick = { onSelectPlatform(TargetPlatform.WINDOWS_EXE) }
        )

        AnimatedVisibility(visible = selectedPlatform != TargetPlatform.IOS_WEB_APP) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "روش تولید خروجی",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedMode == OutputMode.LOCAL_PACKAGE,
                            onClick = { onSelectOutputMode(OutputMode.LOCAL_PACKAGE) },
                            label = { Text(stringResource(R.string.mode_local_package)) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("mode_local_chip")
                        )
                        FilterChip(
                            selected = selectedMode == OutputMode.GITHUB_CLOUD_BUILD,
                            onClick = { onSelectOutputMode(OutputMode.GITHUB_CLOUD_BUILD) },
                            label = { Text(stringResource(R.string.mode_cloud_ci)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("mode_cloud_chip")
                        )
                    }

                    if (selectedMode == OutputMode.GITHUB_CLOUD_BUILD && !githubConfigured) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "برای دریافت فایل .apk / .exe مستقیم، مخزن گیت‌هاب را متصل کنید.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = WarningAmber,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onOpenCloudSettings,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("go_cloud_settings_button")
                            ) {
                                Text("تنظیم")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetPlatformCard(
    title: String,
    subtitle: String,
    badge: String,
    icon: ImageVector,
    accentColor: Color,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                accentColor.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accentColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = accentColor.copy(alpha = 0.2f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.padding(12.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    Surface(
                        color = accentColor.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OutputConfigCard(
    config: BuildConfigOptions,
    onAppNameChange: (String) -> Unit,
    onPackageIdChange: (String) -> Unit,
    onVersionChange: (String) -> Unit,
    onThemeColorChange: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.section_config),
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedTextField(
                value = config.appName,
                onValueChange = onAppNameChange,
                label = { Text(stringResource(R.string.label_app_name)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_name_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = config.packageId,
                        onValueChange = onPackageIdChange,
                        label = { Text(stringResource(R.string.label_package_id)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(2f)
                            .testTag("package_id_input")
                    )
                    OutlinedTextField(
                        value = config.versionName,
                        onValueChange = onVersionChange,
                        label = { Text(stringResource(R.string.label_version)) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("version_input")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.label_theme_color),
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ThemeSwatches.forEach { (hex, color) ->
                        val isSelected = config.themeColorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                                .clickable { onThemeColorChange(hex) }
                                .testTag("theme_swatch_$hex"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = hex,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildStatusAndLogsCard(
    buildState: BuildUiState,
    onPreviewArtifact: (GeneratedArtifact) -> Unit,
    onSaveArtifact: (GeneratedArtifact) -> Unit,
    onShareArtifact: (GeneratedArtifact) -> Unit
) {
    val logs = when (buildState) {
        is BuildUiState.Running -> buildState.logs
        is BuildUiState.Success -> buildState.logs
        is BuildUiState.Error -> buildState.logs
        BuildUiState.Idle -> emptyList()
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            when (buildState) {
                is BuildUiState.Success -> AndroidBadgeColor.copy(alpha = 0.6f)
                is BuildUiState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (buildState) {
                        is BuildUiState.Success -> Icons.Rounded.CheckCircle
                        is BuildUiState.Error -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.Terminal
                    },
                    contentDescription = null,
                    tint = when (buildState) {
                        is BuildUiState.Success -> AndroidBadgeColor
                        is BuildUiState.Error -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.section_build_log),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (buildState is BuildUiState.Running) {
                LinearProgressIndicator(
                    progress = { buildState.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            if (buildState is BuildUiState.Error) {
                Text(
                    text = buildState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Surface(
                    color = Color(0xFF070B14),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        logs.takeLast(12).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (line.startsWith("[ERROR]")) Color(0xFFFCA5A5) else Color(0xFF7DD3FC)
                            )
                        }
                    }
                }
            }

            if (buildState is BuildUiState.Success) {
                val artifact = buildState.artifact
                Text(
                    text = artifact.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!artifact.previewDirPath.isNullOrBlank()) {
                        Button(
                            onClick = { onPreviewArtifact(artifact) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("live_preview_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = IosBadgeColor)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_preview_ios))
                        }
                    }
                    OutlinedButton(
                        onClick = { onSaveArtifact(artifact) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("save_output_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save_file))
                    }
                    OutlinedButton(
                        onClick = { onShareArtifact(artifact) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("share_output_button")
                    ) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.action_share_file)
                        )
                    }
                }
            }
        }
    }
}
