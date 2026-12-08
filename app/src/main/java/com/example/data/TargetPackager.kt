package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.model.BuildConfigOptions
import com.example.model.DetectedProjectType
import com.example.model.GeneratedArtifact
import com.example.model.OutputMode
import com.example.model.ProjectAnalysis
import com.example.model.TargetPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TargetPackager(private val context: Context) {

    data class StagedPackageResult(
        val stagingDir: File,
        val zipFile: File,
        val workflowFileName: String,
        val artifact: GeneratedArtifact
    )

    suspend fun packageProject(
        analysis: ProjectAnalysis,
        config: BuildConfigOptions,
        onLog: suspend (String) -> Unit
    ): StagedPackageResult = withContext(Dispatchers.IO) {
        val buildId = UUID.randomUUID().toString().take(8)
        val slug = sanitizeSlug(config.appName)
        val outputsDir = File(context.filesDir, "outputs").apply { mkdirs() }

        when (config.targetPlatform) {
            TargetPlatform.IOS_WEB_APP -> buildIosWebApp(analysis, config, buildId, slug, outputsDir, onLog)
            TargetPlatform.ANDROID_APK -> buildAndroidStage(analysis, config, buildId, slug, outputsDir, onLog)
            TargetPlatform.WINDOWS_EXE -> buildWindowsStage(analysis, config, buildId, slug, outputsDir, onLog)
        }
    }

    private suspend fun buildIosWebApp(
        analysis: ProjectAnalysis,
        config: BuildConfigOptions,
        buildId: String,
        slug: String,
        outputsDir: File,
        onLog: suspend (String) -> Unit
    ): StagedPackageResult {
        onLog("[iOS PWA] Preparing output workspace...")
        val previewDir = File(context.filesDir, "previews/$buildId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val sourceRoot = File(analysis.extractedRootPath)

        // Locate web root (either root or dist/ or build/ or www/)
        val webRoot = resolveWebRoot(sourceRoot)
        onLog("[iOS PWA] Copying web assets from: ${webRoot.name}")
        copyDirectory(webRoot, previewDir)

        val indexFile = File(previewDir, "index.html")
        if (!indexFile.exists()) {
            onLog("[iOS PWA] No index.html found; generating responsive web shell...")
            indexFile.writeText(generateFallbackWebShell(analysis, config))
        }

        // Generate native PNG icons for Apple Touch & Manifest
        onLog("[iOS PWA] Rendering apple-touch-icon.png (180x180) & icon-512.png...")
        val themeColorInt = parseColorSafe(config.themeColorHex)
        generateAppIconPng(File(previewDir, "apple-touch-icon.png"), 180, config.appName, themeColorInt)
        generateAppIconPng(File(previewDir, "icon-512.png"), 512, config.appName, themeColorInt)

        // Generate manifest.webmanifest
        onLog("[iOS PWA] Writing manifest.webmanifest...")
        val manifestJson = JSONObject().apply {
            put("name", config.appName)
            put("short_name", config.appName.take(12))
            put("start_url", config.startUrl.ifBlank { "./index.html" })
            put("display", "standalone")
            put("background_color", config.themeColorHex)
            put("theme_color", config.themeColorHex)
            put("orientation", "portrait-primary")
            put(
                "icons",
                JSONArray().apply {
                    put(JSONObject().apply {
                        put("src", "./apple-touch-icon.png")
                        put("sizes", "180x180")
                        put("type", "image/png")
                    })
                    put(JSONObject().apply {
                        put("src", "./icon-512.png")
                        put("sizes", "512x512")
                        put("type", "image/png")
                        put("purpose", "any maskable")
                    })
                }
            )
        }
        File(previewDir, "manifest.webmanifest").writeText(manifestJson.toString(2))

        // Generate Service Worker sw.js
        val relativeFiles = collectRelativeFiles(previewDir)
            .filter { it != "sw.js" }
            .take(120)
            .map { "./$it" }
        val swContent = buildServiceWorkerJs(slug, config.versionName, relativeFiles)
        File(previewDir, "sw.js").writeText(swContent)
        onLog("[iOS PWA] Generated offline Service Worker (${relativeFiles.size} cached assets)")

        // Inject iOS meta tags into index.html
        val originalHtml = indexFile.readText()
        val patchedHtml = injectIosMetaTags(originalHtml, config)
        indexFile.writeText(patchedHtml)
        onLog("[iOS PWA] Injected Apple Web App meta tags into index.html")

        val outZip = File(outputsDir, "${slug}-ios-webapp-${buildId}.zip")
        zipDirectory(previewDir, outZip)
        onLog("[iOS PWA] Packaged ${outZip.name} (${formatBytes(outZip.length())})")

        val artifact = GeneratedArtifact(
            id = buildId,
            title = "${config.appName} (iOS Web App)",
            fileName = outZip.name,
            filePath = outZip.absolutePath,
            sizeBytes = outZip.length(),
            targetPlatform = TargetPlatform.IOS_WEB_APP,
            outputMode = OutputMode.LOCAL_PACKAGE,
            createdAtMillis = System.currentTimeMillis(),
            summary = "بسته کامل PWA قابل نصب در Safari آیفون + پیش‌نمایش زنده (${relativeFiles.size} فایل)",
            previewDirPath = previewDir.absolutePath
        )

        return StagedPackageResult(
            stagingDir = previewDir,
            zipFile = outZip,
            workflowFileName = "",
            artifact = artifact
        )
    }

    private suspend fun buildAndroidStage(
        analysis: ProjectAnalysis,
        config: BuildConfigOptions,
        buildId: String,
        slug: String,
        outputsDir: File,
        onLog: suspend (String) -> Unit
    ): StagedPackageResult {
        val stageDir = File(context.cacheDir, "stage/$buildId-android").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val sourceRoot = File(analysis.extractedRootPath)
        val workflowName = "zipforge-android.yml"

        when (analysis.detectedType) {
            DetectedProjectType.ANDROID_GRADLE -> {
                onLog("[Android] Detected native Gradle project; copying source tree...")
                copyDirectory(sourceRoot, stageDir)
                ensureWorkflowDir(stageDir, workflowName, buildAndroidGradleWorkflow(config.appName))
                onLog("[Android] Added GitHub Actions workflow (.github/workflows/$workflowName)")
            }

            DetectedProjectType.FLUTTER_APP -> {
                onLog("[Android] Detected Flutter project; copying source tree...")
                copyDirectory(sourceRoot, stageDir)
                ensureWorkflowDir(stageDir, workflowName, buildFlutterAndroidWorkflow())
                onLog("[Android] Added Flutter APK workflow (.github/workflows/$workflowName)")
            }

            else -> {
                onLog("[Android] Creating Android WebView Gradle wrapper project...")
                val webRoot = resolveWebRoot(sourceRoot)
                val wwwDir = File(stageDir, "app/src/main/assets/www").apply { mkdirs() }
                copyDirectory(webRoot, wwwDir)
                val indexHtml = File(wwwDir, "index.html")
                if (!indexHtml.exists()) {
                    indexHtml.writeText(generateFallbackWebShell(analysis, config))
                }
                writeAndroidWrapperFiles(stageDir, config)
                ensureWorkflowDir(stageDir, workflowName, buildAndroidGradleWorkflow(config.appName))
                onLog("[Android] Generated Kotlin MainActivity + WebViewAssetLoader + Gradle build scripts")
            }
        }

        val outZip = File(outputsDir, "${slug}-android-project-${buildId}.zip")
        zipDirectory(stageDir, outZip)
        onLog("[Android] Exported buildable project: ${outZip.name} (${formatBytes(outZip.length())})")

        val artifact = GeneratedArtifact(
            id = buildId,
            title = "${config.appName} (Android Project)",
            fileName = outZip.name,
            filePath = outZip.absolutePath,
            sizeBytes = outZip.length(),
            targetPlatform = TargetPlatform.ANDROID_APK,
            outputMode = OutputMode.LOCAL_PACKAGE,
            createdAtMillis = System.currentTimeMillis(),
            summary = "پروژه کامل Android Gradle + فایل Workflow برای ساخت APK در گیت‌هاب یا Android Studio"
        )

        return StagedPackageResult(
            stagingDir = stageDir,
            zipFile = outZip,
            workflowFileName = workflowName,
            artifact = artifact
        )
    }

    private suspend fun buildWindowsStage(
        analysis: ProjectAnalysis,
        config: BuildConfigOptions,
        buildId: String,
        slug: String,
        outputsDir: File,
        onLog: suspend (String) -> Unit
    ): StagedPackageResult {
        val stageDir = File(context.cacheDir, "stage/$buildId-windows").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val sourceRoot = File(analysis.extractedRootPath)
        val workflowName = "zipforge-windows.yml"

        when (analysis.detectedType) {
            DetectedProjectType.PYTHON_APP -> {
                onLog("[Windows] Detected Python project; configuring PyInstaller bundle...")
                copyDirectory(sourceRoot, stageDir)
                val entry = analysis.entryPoint ?: "main.py"
                File(stageDir, "build-win.bat").writeText(
                    "@echo off\r\npip install pyinstaller\r\nif exist requirements.txt pip install -r requirements.txt\r\npyinstaller --onefile --noconsole --name \"$slug\" \"$entry\"\r\npause\r\n"
                )
                ensureWorkflowDir(stageDir, workflowName, buildPythonWindowsWorkflow(slug, entry))
                onLog("[Windows] Generated build-win.bat & GitHub Windows PyInstaller workflow")
            }

            DetectedProjectType.DOTNET_APP -> {
                onLog("[Windows] Detected .NET project; configuring single-file win-x64 publish...")
                copyDirectory(sourceRoot, stageDir)
                File(stageDir, "build-win.bat").writeText(
                    "@echo off\r\ndotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -o dist\r\npause\r\n"
                )
                ensureWorkflowDir(stageDir, workflowName, buildDotnetWindowsWorkflow())
                onLog("[Windows] Generated dotnet publish script & Windows CI workflow")
            }

            else -> {
                onLog("[Windows] Wrapping web app into Electron Windows Portable builder...")
                val webRoot = resolveWebRoot(sourceRoot)
                val wwwDir = File(stageDir, "www").apply { mkdirs() }
                copyDirectory(webRoot, wwwDir)
                val indexHtml = File(wwwDir, "index.html")
                if (!indexHtml.exists()) {
                    indexHtml.writeText(generateFallbackWebShell(analysis, config))
                }
                writeElectronWrapperFiles(stageDir, config, slug)
                ensureWorkflowDir(stageDir, workflowName, buildElectronWindowsWorkflow())
                onLog("[Windows] Generated Electron main.js, package.json, build-win.bat & CI workflow")
            }
        }

        val outZip = File(outputsDir, "${slug}-windows-project-${buildId}.zip")
        zipDirectory(stageDir, outZip)
        onLog("[Windows] Exported buildable package: ${outZip.name} (${formatBytes(outZip.length())})")

        val artifact = GeneratedArtifact(
            id = buildId,
            title = "${config.appName} (Windows Builder)",
            fileName = outZip.name,
            filePath = outZip.absolutePath,
            sizeBytes = outZip.length(),
            targetPlatform = TargetPlatform.WINDOWS_EXE,
            outputMode = OutputMode.LOCAL_PACKAGE,
            createdAtMillis = System.currentTimeMillis(),
            summary = "پکیج آماده ساخت EXE ویندوز (${analysis.detectedType.label}) به همراه اسکریپت GitHub Actions"
        )

        return StagedPackageResult(
            stagingDir = stageDir,
            zipFile = outZip,
            workflowFileName = workflowName,
            artifact = artifact
        )
    }

    private fun resolveWebRoot(sourceRoot: File): File {
        if (File(sourceRoot, "index.html").exists()) return sourceRoot
        val candidates = listOf("dist", "build", "www", "public", "out")
        for (name in candidates) {
            val dir = File(sourceRoot, name)
            if (dir.isDirectory && File(dir, "index.html").exists()) return dir
        }
        return sourceRoot
    }

    private fun injectIosMetaTags(html: String, config: BuildConfigOptions): String {
        val escapedTitle = escapeHtml(config.appName)
        val iosMetaBlock = """
            <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
            <meta name="apple-mobile-web-app-capable" content="yes">
            <meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">
            <meta name="apple-mobile-web-app-title" content="$escapedTitle">
            <meta name="theme-color" content="${config.themeColorHex}">
            <link rel="apple-touch-icon" href="./apple-touch-icon.png">
            <link rel="manifest" href="./manifest.webmanifest">
        """.trimIndent()

        val swScript = """
            <script>
              if ('serviceWorker' in navigator) {
                window.addEventListener('load', function() {
                  navigator.serviceWorker.register('./sw.js').catch(function(){});
                });
              }
            </script>
        """.trimIndent()

        var result = html
        if (!result.contains("apple-mobile-web-app-capable", ignoreCase = true)) {
            result = if (result.contains("</head>", ignoreCase = true)) {
                result.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$iosMetaBlock\n</head>")
            } else {
                "$iosMetaBlock\n$result"
            }
        }
        if (!result.contains("serviceWorker.register", ignoreCase = true)) {
            result = if (result.contains("</body>", ignoreCase = true)) {
                result.replaceFirst(Regex("</body>", RegexOption.IGNORE_CASE), "$swScript\n</body>")
            } else {
                "$result\n$swScript"
            }
        }
        return result
    }

    private fun buildServiceWorkerJs(slug: String, version: String, files: List<String>): String {
        val urlsJson = files.joinToString(",\n  ") { "\"$it\"" }
        return """
            const CACHE_NAME = '$slug-v$version';
            const ASSETS = [
              $urlsJson
            ];
            self.addEventListener('install', (event) => {
              event.waitUntil(
                caches.open(CACHE_NAME).then((cache) => cache.addAll(ASSETS)).catch(() => {})
              );
              self.skipWaiting();
            });
            self.addEventListener('activate', (event) => {
              event.waitUntil(self.clients.claim());
            });
            self.addEventListener('fetch', (event) => {
              event.respondWith(
                caches.match(event.request).then((cached) => cached || fetch(event.request))
              );
            });
        """.trimIndent()
    }

    private fun generateFallbackWebShell(analysis: ProjectAnalysis, config: BuildConfigOptions): String {
        val fileRows = analysis.fileEntries.take(25).joinToString("") {
            "<li><code>${escapeHtml(it.relativePath)}</code> <span>${formatBytes(it.sizeBytes)}</span></li>"
        }
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <title>${escapeHtml(config.appName)}</title>
              <style>
                body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, sans-serif; background: #0B101B; color: #F1F5F9; padding: 24px; }
                .card { background: #111827; border: 1px solid #334155; border-radius: 18px; padding: 20px; max-width: 560px; margin: 20px auto; }
                h1 { margin: 0 0 8px; color: #22D3EE; font-size: 22px; }
                p { color: #94A3B8; line-height: 1.5; }
                ul { list-style: none; padding: 0; margin: 16px 0 0; }
                li { display: flex; justify-content: space-between; padding: 8px 0; border-bottom: 1px solid #1E293B; font-size: 13px; }
                code { color: #34D399; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>${escapeHtml(config.appName)}</h1>
                <p>Packaged as an iOS Web App shell from ${escapeHtml(analysis.sourceFileName)} (${analysis.detectedType.label}).</p>
                <ul>$fileRows</ul>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun generateAppIconPng(targetFile: File, sizePx: Int, appName: String, bgColor: Int) {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawRoundRect(rect, sizePx * 0.22f, sizePx * 0.22f, bgPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, 34, 211, 238)
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.04f
        }
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx * 0.34f, accentPaint)

        val letter = appName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Z"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = sizePx * 0.44f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val textY = sizePx / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(letter, sizePx / 2f, textY, textPaint)

        FileOutputStream(targetFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
    }

    private fun writeAndroidWrapperFiles(stageDir: File, config: BuildConfigOptions) {
        val pkg = config.packageId.ifBlank { "com.zipforge.app" }
        val pkgPath = pkg.replace('.', '/')

        File(stageDir, "settings.gradle.kts").writeText(
            """
            pluginManagement {
              repositories {
                google()
                mavenCentral()
                gradlePluginPortal()
              }
            }
            dependencyResolutionManagement {
              repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
              repositories {
                google()
                mavenCentral()
              }
            }
            rootProject.name = "${config.appName.replace("\"", "")}"
            include(":app")
            """.trimIndent()
        )

        File(stageDir, "gradle.properties").writeText(
            """
            org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
            android.useAndroidX=true
            kotlin.code.style=official
            """.trimIndent()
        )

        File(stageDir, "build.gradle.kts").writeText(
            """
            plugins {
              id("com.android.application") version "8.7.2" apply false
              id("org.jetbrains.kotlin.android") version "2.0.21" apply false
            }
            """.trimIndent()
        )

        File(stageDir, "app/build.gradle.kts").apply { parentFile?.mkdirs() }.writeText(
            """
            plugins {
              id("com.android.application")
              id("org.jetbrains.kotlin.android")
            }

            android {
              namespace = "$pkg"
              compileSdk = 35
              defaultConfig {
                applicationId = "$pkg"
                minSdk = 24
                targetSdk = 35
                versionCode = 1
                versionName = "${config.versionName}"
              }
              compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
              }
              kotlinOptions {
                jvmTarget = "17"
              }
            }

            dependencies {
              implementation("androidx.core:core-ktx:1.15.0")
              implementation("androidx.appcompat:appcompat:1.7.0")
              implementation("androidx.webkit:webkit:1.12.1")
            }
            """.trimIndent()
        )

        File(stageDir, "app/src/main/res/values/strings.xml").apply { parentFile?.mkdirs() }.writeText(
            """
            <resources>
              <string name="app_name">${escapeXml(config.appName)}</string>
            </resources>
            """.trimIndent()
        )

        File(stageDir, "app/src/main/AndroidManifest.xml").apply { parentFile?.mkdirs() }.writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
              <uses-permission android:name="android.permission.INTERNET" />
              <application
                  android:allowBackup="true"
                  android:label="@string/app_name"
                  android:theme="@style/Theme.AppCompat.DayNight.NoActionBar">
                <activity
                    android:name=".MainActivity"
                    android:exported="true">
                  <intent-filter>
                    <action android:name="android.intent.action.MAIN" />
                    <category android:name="android.intent.category.LAUNCHER" />
                  </intent-filter>
                </activity>
              </application>
            </manifest>
            """.trimIndent()
        )

        File(stageDir, "app/src/main/java/$pkgPath/MainActivity.kt").apply { parentFile?.mkdirs() }.writeText(
            """
            package $pkg

            import android.annotation.SuppressLint
            import android.os.Bundle
            import android.webkit.WebResourceRequest
            import android.webkit.WebResourceResponse
            import android.webkit.WebView
            import android.webkit.WebViewClient
            import androidx.activity.OnBackPressedCallback
            import androidx.appcompat.app.AppCompatActivity
            import androidx.webkit.WebViewAssetLoader

            class MainActivity : AppCompatActivity() {
              private lateinit var webView: WebView

              @SuppressLint("SetJavaScriptEnabled")
              override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                webView = WebView(this)
                setContentView(webView)

                val assetLoader = WebViewAssetLoader.Builder()
                  .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
                  .build()

                webView.settings.javaScriptEnabled = true
                webView.settings.domStorageEnabled = true
                webView.webViewClient = object : WebViewClient() {
                  override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                  ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)
                }

                onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                  override fun handleOnBackPressed() {
                    if (webView.canGoBack()) webView.goBack() else finish()
                  }
                })

                webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
              }
            }
            """.trimIndent()
        )
    }

    private fun writeElectronWrapperFiles(stageDir: File, config: BuildConfigOptions, slug: String) {
        val pkgJson = JSONObject().apply {
            put("name", slug)
            put("version", config.versionName)
            put("description", "${config.appName} desktop build")
            put("main", "main.js")
            put("scripts", JSONObject().apply {
                put("start", "electron .")
                put("dist", "electron-builder --win portable")
            })
            put("build", JSONObject().apply {
                put("appId", config.packageId)
                put("productName", config.appName)
                put("win", JSONObject().apply {
                    put("target", JSONArray().put("portable"))
                })
            })
            put("devDependencies", JSONObject().apply {
                put("electron", "^33.2.0")
                put("electron-builder", "^25.1.8")
            })
        }
        File(stageDir, "package.json").writeText(pkgJson.toString(2))

        File(stageDir, "main.js").writeText(
            """
            const { app, BrowserWindow } = require('electron');
            const path = require('path');

            function createWindow() {
              const win = new BrowserWindow({
                width: 1120,
                height: 760,
                title: "${config.appName.replace("\"", "")}",
                autoHideMenuBar: true,
                webPreferences: {
                  contextIsolation: true,
                  nodeIntegration: false
                }
              });
              win.loadFile(path.join(__dirname, 'www', 'index.html'));
            }

            app.whenReady().then(createWindow);
            app.on('window-all-closed', () => {
              if (process.platform !== 'darwin') app.quit();
            });
            """.trimIndent()
        )

        File(stageDir, "build-win.bat").writeText(
            "@echo off\r\nnpm install\r\nnpm run dist\r\npause\r\n"
        )
    }

    private fun ensureWorkflowDir(stageDir: File, fileName: String, yaml: String) {
        val wfDir = File(stageDir, ".github/workflows").apply { mkdirs() }
        File(wfDir, fileName).writeText(yaml)
    }

    private fun buildAndroidGradleWorkflow(appName: String): String = """
        name: ZipForge Android APK Build ($appName)
        on:
          workflow_dispatch:

        jobs:
          build-apk:
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-java@v4
                with:
                  distribution: 'temurin'
                  java-version: '17'
              - uses: android-actions/setup-android@v3
              - name: Build Debug APK
                run: |
                  if [ -f "./gradlew" ]; then
                    chmod +x ./gradlew
                    ./gradlew assembleDebug
                  else
                    gradle assembleDebug
                  fi
              - uses: actions/upload-artifact@v4
                with:
                  name: zipforge-output
                  path: |
                    **/*.apk
                    !**/intermediates/**
    """.trimIndent()

    private fun buildFlutterAndroidWorkflow(): String = """
        name: ZipForge Flutter APK Build
        on:
          workflow_dispatch:

        jobs:
          build-apk:
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-java@v4
                with:
                  distribution: 'temurin'
                  java-version: '17'
              - uses: subosito/flutter-action@v2
                with:
                  channel: 'stable'
              - run: flutter pub get
              - run: flutter build apk --release
              - uses: actions/upload-artifact@v4
                with:
                  name: zipforge-output
                  path: build/app/outputs/flutter-apk/*.apk
    """.trimIndent()

    private fun buildElectronWindowsWorkflow(): String = """
        name: ZipForge Windows EXE Build
        on:
          workflow_dispatch:

        jobs:
          build-exe:
            runs-on: windows-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-node@v4
                with:
                  node-version: '20'
              - run: npm install
              - run: npm run dist
              - uses: actions/upload-artifact@v4
                with:
                  name: zipforge-output
                  path: dist/*.exe
    """.trimIndent()

    private fun buildPythonWindowsWorkflow(slug: String, entry: String): String = """
        name: ZipForge Python Windows EXE Build
        on:
          workflow_dispatch:

        jobs:
          build-exe:
            runs-on: windows-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-python@v5
                with:
                  python-version: '3.12'
              - name: Install dependencies
                run: |
                  python -m pip install --upgrade pip pyinstaller
                  if (Test-Path requirements.txt) { pip install -r requirements.txt }
              - name: Build EXE
                run: pyinstaller --onefile --noconsole --name "$slug" "$entry"
              - uses: actions/upload-artifact@v4
                with:
                  name: zipforge-output
                  path: dist/*.exe
    """.trimIndent()

    private fun buildDotnetWindowsWorkflow(): String = """
        name: ZipForge .NET Windows EXE Build
        on:
          workflow_dispatch:

        jobs:
          build-exe:
            runs-on: windows-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-dotnet@v4
                with:
                  dotnet-version: '8.0.x'
              - run: dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -o out
              - uses: actions/upload-artifact@v4
                with:
                  name: zipforge-output
                  path: out/*.exe
    """.trimIndent()

    private fun copyDirectory(src: File, dst: File) {
        src.walkTopDown().forEach { file ->
            val rel = file.relativeTo(src).path
            if (rel.isEmpty()) return@forEach
            val destFile = File(dst, rel)
            if (file.isDirectory) {
                destFile.mkdirs()
            } else {
                destFile.parentFile?.mkdirs()
                file.copyTo(destFile, overwrite = true)
            }
        }
    }

    private fun collectRelativeFiles(root: File): List<String> {
        return root.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(root).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    private fun zipDirectory(sourceDir: File, outputZip: File) {
        outputZip.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            sourceDir.walkTopDown().forEach { file ->
                if (file.isFile) {
                    val rel = file.relativeTo(sourceDir).path.replace('\\', '/')
                    zos.putNextEntry(ZipEntry(rel))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }

    private fun sanitizeSlug(name: String): String {
        return name.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "zipforge-app" }
            .take(24)
    }

    private fun parseColorSafe(hex: String): Int {
        return runCatching { Color.parseColor(hex) }.getOrDefault(Color.parseColor("#0B101B"))
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escapeXml(text: String): String = escapeHtml(text).replace("'", "&apos;")

    companion object {
        fun formatBytes(bytes: Long): String {
            return when {
                bytes < 1024 -> "$bytes B"
                bytes < 1024 * 1024 -> "${bytes / 1024} KB"
                else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
            }
        }
    }
}
