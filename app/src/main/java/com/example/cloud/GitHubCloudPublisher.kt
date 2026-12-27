package com.example.cloud

import android.util.Base64
import com.example.data.model.CloudConfig
import com.example.data.model.EpgSourceEntity
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class CloudDeployResult(
    val rawUrl: String,
    val message: String,
    val deployedAt: Long,
)

class GitHubCloudPublisher(
    private val okHttpClient: OkHttpClient = defaultClient(),
) {

    suspend fun deployToGitHubCloud(
        config: CloudConfig,
        sources: List<EpgSourceEntity>,
        localGzipFile: File?,
        onStep: (String) -> Unit,
    ): CloudDeployResult = withContext(Dispatchers.IO) {
        val owner = config.githubOwner.trim()
        val repo = config.githubRepo.trim().ifBlank { "exyu-epg-cloud" }
        val branch = config.githubBranch.trim().ifBlank { "main" }
        val token = config.githubToken.trim()

        require(owner.isNotEmpty()) { "Unesite GitHub korisničko ime." }
        require(token.isNotEmpty()) { "Unesite GitHub Personal Access Token." }

        onStep("Provjera repozitorija $owner/$repo…")
        ensurePublicRepositoryExists(owner, repo, token)

        onStep("Postavljanje skripte za spajanje EPG izvora…")
        val scriptContent = CloudWorkflowGenerator.generatePythonMergerScript(sources)
        putRepoFile(
            owner = owner,
            repo = repo,
            branch = branch,
            path = "scripts/merge_epg.py",
            contentBytes = scriptContent.toByteArray(StandardCharsets.UTF_8),
            commitMessage = "chore(epg): update Ex-YU EPG merger script",
            token = token,
        )

        onStep("Instalacija dnevnog Cloud rasporeda (GitHub Actions)…")
        val workflowYaml = CloudWorkflowGenerator.generateGitHubWorkflowYaml(
            branch = branch,
            cronHourUtc = config.cloudCronHourUtc,
        )
        putRepoFile(
            owner = owner,
            repo = repo,
            branch = branch,
            path = ".github/workflows/epg-daily.yml",
            contentBytes = workflowYaml.toByteArray(StandardCharsets.UTF_8),
            commitMessage = "ci(epg): configure daily automated EPG workflow",
            token = token,
        )

        var uploadedImmediateFile = false
        if (localGzipFile != null && localGzipFile.exists() && localGzipFile.length() in 1L..MAX_GITHUB_UPLOAD_BYTES) {
            onStep("Učitavanje spojenog epg.xml.gz na Cloud…")
            putRepoFile(
                owner = owner,
                repo = repo,
                branch = branch,
                path = "epg.xml.gz",
                contentBytes = localGzipFile.readBytes(),
                commitMessage = "chore(epg): publish merged Ex-YU epg.xml.gz",
                token = token,
            )
            uploadedImmediateFile = true
        }

        onStep("Pokretanje prvog Cloud ažuriranja…")
        val dispatchTriggered = runCatching {
            triggerWorkflowDispatch(owner, repo, branch, token)
            true
        }.getOrDefault(false)

        val rawUrl = "https://raw.githubusercontent.com/$owner/$repo/$branch/epg.xml.gz"
        val summary = when {
            uploadedImmediateFile && dispatchTriggered ->
                "EPG je podignut na Cloud i zakazan za dnevno automatsko ažuriranje!"
            uploadedImmediateFile ->
                "EPG je podignut na Cloud! Dnevni GitHub Actions raspored je spreman."
            dispatchTriggered ->
                "Cloud raspored je aktivan i prvo generiranje epg.xml.gz je pokrenuto (gotovo za ~1 min)."
            else ->
                "Cloud raspored je postavljen. Pokrenite lokalno ažuriranje ili GitHub Actions."
        }

        CloudDeployResult(
            rawUrl = rawUrl,
            message = summary,
            deployedAt = System.currentTimeMillis(),
        )
    }

    suspend fun uploadMergedGzipOnly(
        config: CloudConfig,
        localGzipFile: File,
    ): CloudDeployResult = withContext(Dispatchers.IO) {
        val owner = config.githubOwner.trim()
        val repo = config.githubRepo.trim().ifBlank { "exyu-epg-cloud" }
        val branch = config.githubBranch.trim().ifBlank { "main" }
        val token = config.githubToken.trim()

        require(owner.isNotEmpty() && token.isNotEmpty()) { "Cloud nije konfiguriran." }
        require(localGzipFile.exists() && localGzipFile.length() > 0L) { "Spojeni epg.xml.gz još ne postoji." }
        require(localGzipFile.length() <= MAX_GITHUB_UPLOAD_BYTES) {
            "Datoteka prelazi 45 MB limit GitHub API-ja; koristite Cloud workflow gumb."
        }

        putRepoFile(
            owner = owner,
            repo = repo,
            branch = branch,
            path = "epg.xml.gz",
            contentBytes = localGzipFile.readBytes(),
            commitMessage = "chore(epg): sync merged epg.xml.gz from Android app",
            token = token,
        )

        CloudDeployResult(
            rawUrl = "https://raw.githubusercontent.com/$owner/$repo/$branch/epg.xml.gz",
            message = "Svježi epg.xml.gz uspješno poslan na Cloud.",
            deployedAt = System.currentTimeMillis(),
        )
    }

    suspend fun triggerCloudRebuild(config: CloudConfig): String = withContext(Dispatchers.IO) {
        val owner = config.githubOwner.trim()
        val repo = config.githubRepo.trim().ifBlank { "exyu-epg-cloud" }
        val branch = config.githubBranch.trim().ifBlank { "main" }
        val token = config.githubToken.trim()

        require(owner.isNotEmpty() && token.isNotEmpty()) { "Unesite GitHub podatke za pokretanje Cloud ažuriranja." }
        triggerWorkflowDispatch(owner, repo, branch, token)
        "Cloud ažuriranje je pokrenuto na GitHubu! Svježi EPG bit će spreman za ~1 minutu."
    }

    private fun ensurePublicRepositoryExists(owner: String, repo: String, token: String) {
        val getReq = buildRequest("$API_BASE/repos/$owner/$repo", token).get().build()
        okHttpClient.newCall(getReq).execute().use { resp ->
            if (resp.isSuccessful) return
            if (resp.code != 404) {
                throw IllegalStateException(parseGitHubError(resp.code, resp.body?.string()))
            }
        }

        val payload = JSONObject().apply {
            put("name", repo)
            put("description", "Automated daily Ex-YU EPG Cloud feed")
            put("private", false)
            put("auto_init", true)
        }
        val createReq = buildRequest("$API_BASE/user/repos", token)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        okHttpClient.newCall(createReq).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 422) {
                throw IllegalStateException(parseGitHubError(resp.code, resp.body?.string()))
            }
        }
    }

    private fun putRepoFile(
        owner: String,
        repo: String,
        branch: String,
        path: String,
        contentBytes: ByteArray,
        commitMessage: String,
        token: String,
    ) {
        val url = "$API_BASE/repos/$owner/$repo/contents/$path"
        val existingSha = fetchExistingFileSha(url, branch, token)

        val encoded = Base64.encodeToString(contentBytes, Base64.NO_WRAP)
        val payload = JSONObject().apply {
            put("message", commitMessage)
            put("content", encoded)
            put("branch", branch)
            if (!existingSha.isNullOrBlank()) {
                put("sha", existingSha)
            }
        }

        val req = buildRequest(url, token)
            .put(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(parseGitHubError(resp.code, resp.body?.string()))
            }
        }
    }

    private fun fetchExistingFileSha(contentsUrl: String, branch: String, token: String): String? {
        val req = buildRequest("$contentsUrl?ref=$branch", token).get().build()
        return okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            runCatching { JSONObject(body).optString("sha").takeIf { it.isNotBlank() } }.getOrNull()
        }
    }

    private fun triggerWorkflowDispatch(owner: String, repo: String, branch: String, token: String) {
        val url = "$API_BASE/repos/$owner/$repo/actions/workflows/epg-daily.yml/dispatches"
        val payload = JSONObject().apply { put("ref", branch) }
        val req = buildRequest(url, token)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(parseGitHubError(resp.code, resp.body?.string()))
            }
        }
    }

    private fun buildRequest(url: String, token: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "EPGCloud-Android/1.0")
    }

    private fun parseGitHubError(code: Int, rawBody: String?): String {
        val msg = runCatching {
            if (!rawBody.isNullOrBlank()) JSONObject(rawBody).optString("message") else ""
        }.getOrDefault("")
        return when (code) {
            401 -> "Neispravan GitHub token (401). Provjerite token i pokušajte ponovo."
            403 -> "Nedovoljne dozvole tokena (403). Token treba 'repo' i 'workflow' dozvole. $msg"
            404 -> "Repozitorij ili workflow nije pronađen (404). $msg"
            else -> "GitHub greška ($code): ${msg.ifBlank { "Nepoznata greška" }}"
        }
    }

    companion object {
        private const val API_BASE = "https://api.github.com"
        private const val MAX_GITHUB_UPLOAD_BYTES = 45L * 1024L * 1024L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()
    }
}
