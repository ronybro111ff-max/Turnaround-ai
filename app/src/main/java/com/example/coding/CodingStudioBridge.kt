package com.example.coding

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GitHubRepoSummary(
    val fullName: String,
    val description: String,
    val htmlUrl: String,
    val defaultBranch: String
)

data class VercelDeploymentResult(
    val url: String,
    val state: String
)

class CodingStudioBridge {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchUserRepos(githubToken: String): List<GitHubRepoSummary> = withContext(Dispatchers.IO) {
        require(githubToken.isNotBlank()) { "Configure your GitHub Personal Access Token in Advanced Settings -> API Credentials first." }
        val req = Request.Builder()
            .url("https://api.github.com/user/repos?sort=updated&per_page=15")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("GitHub API ${resp.code}: ${body.take(180)}")
            }
            val arr = JSONArray(body)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                GitHubRepoSummary(
                    fullName = o.getString("full_name"),
                    description = o.optString("description").ifBlank { "No description" },
                    htmlUrl = o.getString("html_url"),
                    defaultBranch = o.optString("default_branch", "main")
                )
            }
        }
    }

    suspend fun pushFileToGitHub(
        githubToken: String,
        repoFullName: String,
        filePath: String,
        content: String,
        commitMessage: String = "Update via ARFIN AI Coding Studio"
    ): String = withContext(Dispatchers.IO) {
        require(githubToken.isNotBlank()) { "GitHub token not configured in Advanced Settings." }
        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        // Check if file exists to get sha
        val checkReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/contents/$filePath")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        val existingSha = client.newCall(checkReq).execute().use { resp ->
            if (resp.isSuccessful) JSONObject(resp.body?.string().orEmpty()).optString("sha").ifBlank { null }
            else null
        }

        val payload = JSONObject().apply {
            put("message", commitMessage)
            put("content", encoded)
            if (existingSha != null) put("sha", existingSha)
        }
        val putReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/contents/$filePath")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .put(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(putReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("GitHub push failed (${resp.code}): ${body.take(200)}")
            }
            JSONObject(body).optJSONObject("content")?.optString("html_url") ?: "https://github.com/$repoFullName"
        }
    }

    suspend fun deployHtmlToVercel(
        vercelToken: String,
        projectName: String,
        indexHtml: String
    ): VercelDeploymentResult = withContext(Dispatchers.IO) {
        require(vercelToken.isNotBlank()) { "Configure your Vercel API Token in Advanced Settings -> API Credentials first." }
        val safeName = projectName.lowercase().replace(Regex("[^a-z0-9-]"), "-").take(30).ifBlank { "arfin-site" }
        val filesArr = JSONArray().put(
            JSONObject().apply {
                put("file", "index.html")
                put("data", indexHtml)
            }
        )
        val payload = JSONObject().apply {
            put("name", safeName)
            put("files", filesArr)
            put("projectSettings", JSONObject().put("framework", JSONObject.NULL))
        }
        val req = Request.Builder()
            .url("https://api.vercel.com/v13/deployments")
            .header("Authorization", "Bearer $vercelToken")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Vercel deploy failed (${resp.code}): ${body.take(200)}")
            }
            val obj = JSONObject(body)
            val rawUrl = obj.optString("url").trim()
            val fullUrl = when {
                rawUrl.isBlank() -> ""
                rawUrl.startsWith("http://", ignoreCase = true) ||
                    rawUrl.startsWith("https://", ignoreCase = true) -> rawUrl
                else -> "https://$rawUrl"
            }
            val state = obj.optString("readyState", "BUILDING")
            VercelDeploymentResult(url = fullUrl, state = state)
        }
    }

    /** Creates a GitHub repository if it doesn't already exist, or returns the existing one. */
    suspend fun ensureOrCreateRepo(
        githubToken: String,
        repoName: String,
        isPrivate: Boolean = false
    ): GitHubRepoSummary = withContext(Dispatchers.IO) {
        require(githubToken.isNotBlank()) { "Settings -> Section N (API Credentials) এ তোমার GitHub Token যোগ করো।" }
        val userReq = Request.Builder()
            .url("https://api.github.com/user")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        val login = client.newCall(userReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("GitHub token invalid (${resp.code}): ${body.take(140)}")
            }
            JSONObject(body).getString("login")
        }

        val cleanRepoName = repoName.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "-").trim('-').take(50)
            .ifBlank { "arfin-generated-apk" }
        val fullName = if (repoName.contains("/")) repoName.trim() else "$login/$cleanRepoName"

        val checkReq = Request.Builder()
            .url("https://api.github.com/repos/$fullName")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(checkReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val o = JSONObject(resp.body?.string().orEmpty())
                return@withContext GitHubRepoSummary(
                    fullName = o.getString("full_name"),
                    description = o.optString("description").ifBlank { "ARFIN APK Project" },
                    htmlUrl = o.getString("html_url"),
                    defaultBranch = o.optString("default_branch", "main")
                )
            }
        }

        val createPayload = JSONObject().apply {
            put("name", cleanRepoName)
            put("description", "Android APK project generated by ARFIN AI Coding Studio")
            put("private", isPrivate)
            put("auto_init", true)
        }
        val createReq = Request.Builder()
            .url("https://api.github.com/user/repos")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .post(createPayload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Could not create GitHub repo (${resp.code}): ${body.take(180)}")
            }
            val o = JSONObject(body)
            GitHubRepoSummary(
                fullName = o.getString("full_name"),
                description = o.optString("description").ifBlank { "ARFIN APK Project" },
                htmlUrl = o.getString("html_url"),
                defaultBranch = o.optString("default_branch", "main")
            )
        }
    }

    /**
     * Pushes all Android project files + GitHub Actions workflow in a SINGLE atomic commit
     * using GitHub's Git Data API so the APK build workflow triggers exactly once.
     */
    suspend fun pushProjectAtomic(
        githubToken: String,
        repoFullName: String,
        branch: String = "main",
        files: Map<String, String>,
        commitMessage: String = "Build Android APK via ARFIN AI"
    ): String = withContext(Dispatchers.IO) {
        // 1. Get latest commit SHA on branch
        val refReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/git/ref/heads/$branch")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        val headCommitSha = client.newCall(refReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Branch ref error (${resp.code}): ${body.take(160)}")
            JSONObject(body).getJSONObject("object").getString("sha")
        }

        // 2. Get base tree SHA
        val commitReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/git/commits/$headCommitSha")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        val baseTreeSha = client.newCall(commitReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Commit read error (${resp.code}): ${body.take(160)}")
            JSONObject(body).getJSONObject("tree").getString("sha")
        }

        // 3. Create tree with all project files inline
        val treeEntries = JSONArray()
        files.forEach { (path, content) ->
            treeEntries.put(
                JSONObject().apply {
                    put("path", path)
                    put("mode", "100644")
                    put("type", "blob")
                    put("content", content)
                }
            )
        }
        val treePayload = JSONObject().apply {
            put("base_tree", baseTreeSha)
            put("tree", treeEntries)
        }
        val createTreeReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/git/trees")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .post(treePayload.toString().toRequestBody(jsonMediaType))
            .build()
        val newTreeSha = client.newCall(createTreeReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Tree push error (${resp.code}): ${body.take(180)}")
            JSONObject(body).getString("sha")
        }

        // 4. Create single commit
        val commitPayload = JSONObject().apply {
            put("message", commitMessage)
            put("tree", newTreeSha)
            put("parents", JSONArray().put(headCommitSha))
        }
        val newCommitReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/git/commits")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .post(commitPayload.toString().toRequestBody(jsonMediaType))
            .build()
        val newCommitSha = client.newCall(newCommitReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Commit create error (${resp.code}): ${body.take(180)}")
            JSONObject(body).getString("sha")
        }

        // 5. Advance branch ref
        val updateRefPayload = JSONObject().apply {
            put("sha", newCommitSha)
            put("force", true)
        }
        val updateRefReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/git/refs/heads/$branch")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .patch(updateRefPayload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(updateRefReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                throw IllegalStateException("Branch update failed (${resp.code}): ${body.take(180)}")
            }
        }
        "https://github.com/$repoFullName/actions"
    }

    /** Checks the latest GitHub Actions APK workflow run and returns artifact download URL when ready. */
    suspend fun fetchLatestApkWorkflowStatus(
        githubToken: String,
        repoFullName: String
    ): ApkWorkflowStatus = withContext(Dispatchers.IO) {
        val runsReq = Request.Builder()
            .url("https://api.github.com/repos/$repoFullName/actions/runs?per_page=1")
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        val runObj = client.newCall(runsReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("Workflow status error (${resp.code})")
            val arr = JSONObject(body).optJSONArray("workflow_runs") ?: JSONArray()
            if (arr.length() == 0) return@withContext ApkWorkflowStatus("waiting", null, "https://github.com/$repoFullName/actions", null)
            arr.getJSONObject(0)
        }
        val status = runObj.optString("status", "queued")
        val conclusion = runObj.optString("conclusion").ifBlank { null }
        val htmlUrl = runObj.optString("html_url", "https://github.com/$repoFullName/actions")
        val runId = runObj.optLong("id", 0L)

        var artifactUrl: String? = null
        if (status == "completed" && conclusion == "success" && runId > 0L) {
            val artReq = Request.Builder()
                .url("https://api.github.com/repos/$repoFullName/actions/runs/$runId/artifacts")
                .header("Authorization", "Bearer $githubToken")
                .header("Accept", "application/vnd.github+json")
                .build()
            artifactUrl = client.newCall(artReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arts = JSONObject(resp.body?.string().orEmpty()).optJSONArray("artifacts") ?: JSONArray()
                (0 until arts.length())
                    .map { arts.getJSONObject(it) }
                    .firstOrNull { !it.optBoolean("expired", false) }
                    ?.optString("archive_download_url")
            }
        }
        ApkWorkflowStatus(status, conclusion, htmlUrl, artifactUrl)
    }

    /** Downloads GitHub Actions artifact ZIP and extracts the real installable .apk file. */
    suspend fun downloadAndExtractApk(
        githubToken: String,
        artifactZipUrl: String,
        outputDir: java.io.File,
        baseName: String
    ): java.io.File = withContext(Dispatchers.IO) {
        if (!outputDir.exists()) outputDir.mkdirs()
        val req = Request.Builder()
            .url(artifactZipUrl)
            .header("Authorization", "Bearer $githubToken")
            .header("Accept", "application/vnd.github+json")
            .build()
        val zipBytes = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("APK artifact download failed (${resp.code})")
            resp.body?.bytes() ?: throw IllegalStateException("Empty APK artifact response")
        }
        val safeBase = baseName.lowercase().replace(Regex("[^a-z0-9_-]"), "_").take(32).ifBlank { "arfin_app" }
        val outApk = java.io.File(outputDir, "${safeBase}.apk")
        java.util.zip.ZipInputStream(zipBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                    outApk.outputStream().use { fos -> zis.copyTo(fos) }
                    break
                }
                entry = zis.nextEntry
            }
        }
        if (!outApk.exists() || outApk.length() == 0L) {
            throw IllegalStateException("No .apk found inside GitHub Actions artifact archive")
        }
        outApk
    }
}

data class ApkWorkflowStatus(
    val status: String, // waiting, queued, in_progress, completed
    val conclusion: String?, // success, failure, cancelled
    val htmlUrl: String,
    val artifactDownloadUrl: String?
)
