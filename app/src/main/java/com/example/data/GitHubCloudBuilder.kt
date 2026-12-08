package com.example.data

import android.content.Context
import android.util.Base64
import com.example.model.BuildConfigOptions
import com.example.model.CloudVerifyState
import com.example.model.GeneratedArtifact
import com.example.model.GitHubSettings
import com.example.model.OutputMode
import com.example.model.TargetPlatform
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class GitHubCloudBuilder(private val context: Context) {

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()
            chain.proceed(req)
        }
        .build()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val api: GitHubActionsApi = Retrofit.Builder()
        .baseUrl("https://api.github.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GitHubActionsApi::class.java)

    suspend fun verifyConnection(settings: GitHubSettings): CloudVerifyState = withContext(Dispatchers.IO) {
        if (!settings.isConfigured) {
            return@withContext CloudVerifyState.Failed("توکن، نام کاربری و نام مخزن را کامل وارد کنید.")
        }
        val auth = "Bearer ${settings.token.trim()}"
        runCatching {
            val userResp = api.getAuthenticatedUser(auth)
            if (!userResp.isSuccessful) {
                return@withContext CloudVerifyState.Failed("توکن گیت‌هاب نامعتبر است (کد ${userResp.code()}).")
            }
            val login = userResp.body()?.login ?: settings.owner

            val repoResp = api.getRepository(auth, settings.owner.trim(), settings.repo.trim())
            if (!repoResp.isSuccessful) {
                return@withContext CloudVerifyState.Failed("مخزن ${settings.owner}/${settings.repo} یافت نشد یا دسترسی وجود ندارد (کد ${repoResp.code()}).")
            }
            val repo = repoResp.body()!!
            CloudVerifyState.Verified(
                login = login,
                repoFullName = repo.fullName,
                defaultBranch = repo.defaultBranch
            )
        }.getOrElse { ex ->
            CloudVerifyState.Failed(ex.localizedMessage ?: "خطا در برقراری ارتباط با گیت‌هاب")
        }
    }

    suspend fun runCloudBuild(
        settings: GitHubSettings,
        stageResult: TargetPackager.StagedPackageResult,
        config: BuildConfigOptions,
        onProgress: suspend (Float, String) -> Unit
    ): GeneratedArtifact = withContext(Dispatchers.IO) {
        if (!settings.isConfigured) {
            throw IllegalStateException("ابتدا در تب «تنظیمات ابری» توکن و مخزن GitHub خود را ثبت کنید.")
        }
        val auth = "Bearer ${settings.token.trim()}"
        val owner = settings.owner.trim()
        val repo = settings.repo.trim()
        val baseBranch = settings.branch.trim().ifBlank { "main" }
        val workflowName = stageResult.workflowFileName
        if (workflowName.isBlank()) {
            throw IllegalStateException("این پلتفرم نیاز به بیلد ابری ندارد و به صورت مستقیم روی دستگاه ساخته می‌شود.")
        }

        onProgress(0.08f, "[GitHub] بررسی مخزن $owner/$repo...")
        val repoResp = api.getRepository(auth, owner, repo)
        if (!repoResp.isSuccessful) {
            throw IllegalStateException("خطا در دسترسی به مخزن گیت‌هاب (کد ${repoResp.code()})")
        }
        val defaultBranch = repoResp.body()?.defaultBranch ?: baseBranch

        val refResp = api.getBranchRef(auth, owner, repo, baseBranch)
        if (!refResp.isSuccessful) {
            throw IllegalStateException("شاخه $baseBranch در مخزن یافت نشد (کد ${refResp.code()}). مطمئن شوید مخزن حداقل یک کامیت دارد.")
        }
        val baseCommitSha = refResp.body()!!.obj.sha

        // Ensure workflow file exists on defaultBranch so GitHub allows workflow_dispatch
        val wfFile = File(stageResult.stagingDir, ".github/workflows/$workflowName")
        if (wfFile.exists()) {
            onProgress(0.16f, "[GitHub] ثبت فایل Workflow در شاخه $defaultBranch...")
            val wfPath = ".github/workflows/$workflowName"
            val existing = api.getContentFile(auth, owner, repo, wfPath, defaultBranch)
            val existingSha = if (existing.isSuccessful) existing.body()?.sha else null
            val wfBase64 = Base64.encodeToString(wfFile.readBytes(), Base64.NO_WRAP)
            val putResp = api.putContentFile(
                auth, owner, repo, wfPath,
                PutContentRequest(
                    message = "ZipForge: register $workflowName",
                    content = wfBase64,
                    branch = defaultBranch,
                    sha = existingSha
                )
            )
            if (!putResp.isSuccessful) {
                throw IllegalStateException("عدم دسترسی به ویرایش workflow در شاخه پیش‌فرض (کد ${putResp.code()}). دسترسی workflow را در توکن بررسی کنید.")
            }
        }

        // Upload staged project files as Git blobs into a dedicated build branch
        val files = stageResult.stagingDir.walkTopDown().filter { it.isFile }.toList()
        if (files.size > 250) {
            throw IllegalStateException("تعداد فایل‌های سورس (${files.size}) برای آپلود مستقیم بیشتر از سقف مجاز ۲۵۰ فایل است.")
        }

        val treeEntries = mutableListOf<TreeEntryRequest>()
        files.forEachIndexed { index, file ->
            val relPath = file.relativeTo(stageResult.stagingDir).path.replace('\\', '/')
            val pct = 0.20f + (index.toFloat() / files.size.coerceAtLeast(1)) * 0.30f
            if (index % 5 == 0 || index == files.lastIndex) {
                onProgress(pct, "[GitHub] آپلود فایل ${index + 1} از ${files.size}: $relPath")
            }
            val base64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
            val blobResp = api.createBlob(auth, owner, repo, CreateBlobRequest(content = base64))
            if (!blobResp.isSuccessful) {
                throw IllegalStateException("خطا در آپلود فایل $relPath (کد ${blobResp.code()})")
            }
            treeEntries.add(TreeEntryRequest(path = relPath, sha = blobResp.body()!!.sha))
        }

        val treeResp = api.createTree(auth, owner, repo, CreateTreeRequest(tree = treeEntries))
        if (!treeResp.isSuccessful) {
            throw IllegalStateException("خطا در ساخت Git Tree (کد ${treeResp.code()})")
        }

        val buildBranch = "zipforge-${UUID.randomUUID().toString().take(6)}"
        val commitResp = api.createCommit(
            auth, owner, repo,
            CreateCommitRequest(
                message = "ZipForge build for ${config.appName}",
                tree = treeResp.body()!!.sha,
                parents = listOf(baseCommitSha)
            )
        )
        if (!commitResp.isSuccessful) {
            throw IllegalStateException("خطا در ثبت Commit (کد ${commitResp.code()})")
        }

        val createRefResp = api.createRef(
            auth, owner, repo,
            CreateRefRequest(ref = "refs/heads/$buildBranch", sha = commitResp.body()!!.sha)
        )
        if (!createRefResp.isSuccessful) {
            throw IllegalStateException("خطا در ایجاد شاخه $buildBranch (کد ${createRefResp.code()})")
        }

        onProgress(0.55f, "[GitHub Actions] اجرای خط تولید در سرور ابری روی شاخه $buildBranch...")
        val dispatchResp = api.dispatchWorkflow(
            auth, owner, repo, workflowName,
            WorkflowDispatchRequest(ref = buildBranch)
        )
        if (!dispatchResp.isSuccessful) {
            throw IllegalStateException("خطا در شروع Workflow ابری (کد ${dispatchResp.code()})")
        }

        // Poll workflow run
        var runId: Long? = null
        var finalConclusion: String? = null
        var runUrl: String? = null
        val maxAttempts = 60 // up to ~5 minutes
        for (attempt in 1..maxAttempts) {
            delay(5000L)
            val runsResp = api.listWorkflowRuns(auth, owner, repo, branch = buildBranch)
            val latestRun = runsResp.body()?.workflowRuns?.firstOrNull()
            if (latestRun != null) {
                runId = latestRun.id
                runUrl = latestRun.htmlUrl
                val status = latestRun.status ?: "queued"
                val progress = (0.60f + (attempt.coerceAtMost(30) / 30f) * 0.25f).coerceAtMost(0.88f)
                onProgress(progress, "[GitHub Actions] وضعیت اجرا (#$attempt): $status")
                if (status == "completed") {
                    finalConclusion = latestRun.conclusion
                    break
                }
            } else {
                onProgress(0.58f, "[GitHub Actions] در انتظار شروع ماشین مجازی ($attempt)...")
            }
        }

        val resolvedRunId = runId ?: throw IllegalStateException("زمان انتظار برای شروع Workflow به پایان رسید.")
        if (finalConclusion != "success") {
            throw IllegalStateException("کامپایل ابری ناموفق بود (نتیجه: ${finalConclusion ?: "timeout"}). جزئیات: ${runUrl ?: ""}")
        }

        onProgress(0.92f, "[GitHub Actions] دریافت فایل خروجی کامپایل‌شده...")
        val artifactsResp = api.listRunArtifacts(auth, owner, repo, resolvedRunId)
        val targetArtifact = artifactsResp.body()?.artifacts?.firstOrNull()
            ?: throw IllegalStateException("فایل خروجی در Artifactهای اجرا پیدا نشد.")

        val downloadedFile = downloadAndExtractBinary(
            auth = auth,
            downloadUrl = targetArtifact.archiveDownloadUrl,
            targetPlatform = config.targetPlatform,
            appName = config.appName
        )

        onProgress(1.0f, "[GitHub Actions] فایل خروجی آماده شد: ${downloadedFile.name}")
        return@withContext GeneratedArtifact(
            id = UUID.randomUUID().toString().take(8),
            title = "${config.appName} (${config.targetPlatform.extensionLabel})",
            fileName = downloadedFile.name,
            filePath = downloadedFile.absolutePath,
            sizeBytes = downloadedFile.length(),
            targetPlatform = config.targetPlatform,
            outputMode = OutputMode.GITHUB_CLOUD_BUILD,
            createdAtMillis = System.currentTimeMillis(),
            summary = "فایل کامپایل‌شده مستقیم از GitHub Actions (${config.targetPlatform.persianTitle})"
        )
    }

    private fun downloadAndExtractBinary(
        auth: String,
        downloadUrl: String,
        targetPlatform: TargetPlatform,
        appName: String
    ): File {
        val request = Request.Builder()
            .url(downloadUrl)
            .header("Authorization", auth)
            .build()

        val outputsDir = File(context.filesDir, "outputs").apply { mkdirs() }
        val expectedExt = if (targetPlatform == TargetPlatform.ANDROID_APK) ".apk" else ".exe"
        val slug = appName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "app" }

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("خطا در دانلود خروجی از گیت‌هاب (کد ${response.code})")
            }
            val bodyStream = response.body?.byteStream()
                ?: throw IllegalStateException("پاسخ دانلود از گیت‌هاب خالی بود.")

            ZipInputStream(bodyStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(expectedExt)) {
                        val safeName = "$slug-${System.currentTimeMillis() % 10000}$expectedExt"
                        val outFile = File(outputsDir, safeName)
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos)
                        }
                        return outFile
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        throw IllegalStateException("فایل با پسوند $expectedExt داخل خروجی گیت‌هاب یافت نشد.")
    }
}
