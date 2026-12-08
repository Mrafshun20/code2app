package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.model.GeneratedArtifact
import com.example.ui.ZipForgeViewModel
import com.example.ui.screens.BuilderScreen
import com.example.ui.screens.CloudSettingsScreen
import com.example.ui.screens.IosPreviewScreen
import com.example.ui.screens.OutputsScreen
import com.example.ui.theme.ZipForgeTheme
import java.io.File

const val ROUTE_BUILDER = "builder"
const val ROUTE_OUTPUTS = "outputs"
const val ROUTE_CLOUD = "cloud"

private data class NavItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopNavItems = listOf(
    NavItem(ROUTE_BUILDER, R.string.nav_builder, Icons.Rounded.Build, Icons.Outlined.Build, "nav_builder"),
    NavItem(ROUTE_OUTPUTS, R.string.nav_outputs, Icons.Rounded.Inventory2, Icons.Outlined.Inventory2, "nav_outputs"),
    NavItem(ROUTE_CLOUD, R.string.nav_cloud, Icons.Rounded.CloudDone, Icons.Outlined.CloudQueue, "nav_cloud")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: ZipForgeViewModel = viewModel()
            val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()

            ZipForgeTheme(darkTheme = darkTheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ZipForgeApp(viewModel = viewModel, darkTheme = darkTheme)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZipForgeApp(
    viewModel: ZipForgeViewModel,
    darkTheme: Boolean
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_BUILDER

    val analyzerState by viewModel.analyzerState.collectAsStateWithLifecycle()
    val buildConfig by viewModel.buildConfig.collectAsStateWithLifecycle()
    val buildState by viewModel.buildState.collectAsStateWithLifecycle()
    val githubSettings by viewModel.githubSettings.collectAsStateWithLifecycle()
    val savedArtifacts by viewModel.savedArtifacts.collectAsStateWithLifecycle()
    val cloudVerifyState by viewModel.cloudVerifyState.collectAsStateWithLifecycle()
    val activePreview by viewModel.activePreviewArtifact.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.statusBannerMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var pendingSaveArtifact by remember { mutableStateOf<GeneratedArtifact?>(null) }

    LaunchedEffect(bannerMessage) {
        bannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.pickAndAnalyzeZip(it) }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val target = pendingSaveArtifact
        pendingSaveArtifact = null
        if (uri != null && target != null) {
            viewModel.exportArtifactToUri(target, uri)
        }
    }

    fun requestSaveArtifact(artifact: GeneratedArtifact) {
        pendingSaveArtifact = artifact
        createDocumentLauncher.launch(artifact.fileName)
    }

    fun shareArtifact(artifact: GeneratedArtifact) {
        val file = File(artifact.filePath)
        if (!file.exists()) return
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = when {
            artifact.fileName.endsWith(".apk", ignoreCase = true) ->
                "application/vnd.android.package-archive"
            artifact.fileName.endsWith(".zip", ignoreCase = true) ->
                "application/zip"
            else -> "application/octet-stream"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, artifact.title))
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            TopNavItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(item.route) },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        val iconVector = if (selected) item.selectedIcon else item.unselectedIcon
                                        if (item.route == ROUTE_OUTPUTS && savedArtifacts.isNotEmpty()) {
                                            BadgedBox(badge = { Badge { Text("${savedArtifacts.size}") } }) {
                                                Icon(iconVector, contentDescription = stringResource(item.labelRes))
                                            }
                                        } else {
                                            Icon(iconVector, contentDescription = stringResource(item.labelRes))
                                        }
                                    },
                                    label = { Text(stringResource(item.labelRes)) }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail {
                            TopNavItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(item.route) },
                                    modifier = Modifier.testTag(item.testTag),
                                    icon = {
                                        val iconVector = if (selected) item.selectedIcon else item.unselectedIcon
                                        if (item.route == ROUTE_OUTPUTS && savedArtifacts.isNotEmpty()) {
                                            BadgedBox(badge = { Badge { Text("${savedArtifacts.size}") } }) {
                                                Icon(iconVector, contentDescription = stringResource(item.labelRes))
                                            }
                                        } else {
                                            Icon(iconVector, contentDescription = stringResource(item.labelRes))
                                        }
                                    },
                                    label = { Text(stringResource(item.labelRes)) }
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_BUILDER,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(ROUTE_BUILDER) {
                            BuilderScreen(
                                analyzerState = analyzerState,
                                buildConfig = buildConfig,
                                buildState = buildState,
                                githubSettings = githubSettings,
                                onPickZipClick = {
                                    zipPickerLauncher.launch(
                                        arrayOf(
                                            "application/zip",
                                            "application/x-zip-compressed",
                                            "application/octet-stream",
                                            "*/*"
                                        )
                                    )
                                },
                                onSelectPlatform = viewModel::selectTargetPlatform,
                                onSelectOutputMode = viewModel::selectOutputMode,
                                onAppNameChange = viewModel::updateAppName,
                                onPackageIdChange = viewModel::updatePackageId,
                                onVersionChange = viewModel::updateVersion,
                                onThemeColorChange = viewModel::updateThemeColor,
                                onStartBuildClick = viewModel::startBuild,
                                onOpenCloudSettings = { navigateTo(ROUTE_CLOUD) },
                                onPreviewArtifact = viewModel::openPreview,
                                onSaveArtifact = ::requestSaveArtifact,
                                onShareArtifact = ::shareArtifact
                            )
                        }

                        composable(ROUTE_OUTPUTS) {
                            OutputsScreen(
                                artifacts = savedArtifacts,
                                onPreviewArtifact = viewModel::openPreview,
                                onSaveArtifact = ::requestSaveArtifact,
                                onShareArtifact = ::shareArtifact,
                                onDeleteArtifact = viewModel::deleteArtifact
                            )
                        }

                        composable(ROUTE_CLOUD) {
                            CloudSettingsScreen(
                                settings = githubSettings,
                                verifyState = cloudVerifyState,
                                darkTheme = darkTheme,
                                onToggleDarkTheme = viewModel::setDarkTheme,
                                onSaveOnly = viewModel::saveGitHubOnly,
                                onSaveAndVerify = viewModel::saveAndVerifyGitHub
                            )
                        }
                    }
                }
            }
        }

        activePreview?.let { previewArtifact ->
            IosPreviewScreen(
                artifact = previewArtifact,
                onClose = viewModel::closePreview
            )
        }
    }
}
