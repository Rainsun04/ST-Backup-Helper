package com.example.stbackup

import android.net.Uri
import android.util.Base64
import android.util.Base64OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Dispatcher
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object GitHubApi {
    private val activeUploadCalls = Collections.newSetFromMap(ConcurrentHashMap<okhttp3.Call, Boolean>())
    private val uploadAborted = AtomicBoolean(false)

    fun isUploadAborted(): Boolean = uploadAborted.get()

    fun resetUploadAbort() {
        uploadAborted.set(false)
    }

    fun cancelActiveUploads() {
        uploadAborted.set(true)
        activeUploadCalls.toList().forEach { runCatching { it.cancel() } }
        activeUploadCalls.clear()
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val dispatcher = Dispatcher().apply {
        maxRequests = 16
        maxRequestsPerHost = 8
    }

    private val metaClient = OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val client = OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * 检查 GitHub 最新 Release：
     * 1. 先走公开 API（latest -> releases?per_page=1）；
     * 2. 若 403/404 且用户填了 Token，自动带 Token 重试；
     * 3. 若遇未登录 API 限流，兜底直接访问 github.com/{repo}/releases/latest 网页重定向解析 tag。
     */
    fun fetchLatestRelease(repoPath: String, token: String = ""): Pair<AppReleaseInfo?, String?> {
        val clean = repoPath.trim().trim('/')
        if (!clean.contains('/')) return null to "仓库路径格式无效"

        fun parseReleaseObj(o: JSONObject): AppReleaseInfo? {
            val tag = o.optString("tag_name").trim()
            val html = o.optString("html_url").trim()
            val notes = o.optString("body").trim()
            if (tag.isBlank() || html.isBlank()) return null
            return AppReleaseInfo(tagName = tag, htmlUrl = html, body = notes)
        }

        fun queryApi(useToken: Boolean): Pair<AppReleaseInfo?, Int> {
            val urls = listOf(
                "https://api.github.com/repos/$clean/releases/latest",
                "https://api.github.com/repos/$clean/releases?per_page=1"
            )
            var lastCode = 0
            for (u in urls) {
                val b = Request.Builder().url(u)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "ST-Backup-App")
                if (useToken && token.isNotBlank()) {
                    b.header("Authorization", "Bearer ${token.trim()}")
                }
                metaClient.newCall(b.get().build()).execute().use { resp ->
                    lastCode = resp.code
                    if (resp.isSuccessful) {
                        val txt = resp.body?.string().orEmpty().trim()
                        val info = if (txt.startsWith("[")) {
                            val arr = JSONArray(txt)
                            if (arr.length() > 0) parseReleaseObj(arr.getJSONObject(0)) else null
                        } else if (txt.startsWith("{")) {
                            parseReleaseObj(JSONObject(txt))
                        } else null
                        if (info != null) return info to 200
                    }
                }
            }
            return null to lastCode
        }

        return try {
            val (r1, code1) = queryApi(useToken = false)
            if (r1 != null) return r1 to null

            if ((code1 == 403 || code1 == 404) && token.isNotBlank()) {
                val (r2, _) = queryApi(useToken = true)
                if (r2 != null) return r2 to null
            }

            // 兜底：网页重定向解析（绕过 API 限流）
            val webUrl = "https://github.com/$clean/releases/latest"
            val webReq = Request.Builder().url(webUrl)
                .header("User-Agent", "ST-Backup-App")
                .get().build()
            metaClient.newCall(webReq).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (resp.isSuccessful && finalUrl.contains("/releases/tag/")) {
                    val tag = finalUrl.substringAfter("/releases/tag/").substringBefore("?").substringBefore("#")
                    if (tag.isNotBlank()) {
                        return AppReleaseInfo(tagName = tag, htmlUrl = finalUrl, body = "") to null
                    }
                }
            }

            val hint = when (code1) {
                404 -> "仓库暂无公开 Release 或仓库为私有（HTTP 404）"
                403 -> "GitHub API 请求受限（HTTP 403）"
                else -> "未获取到 Release（HTTP $code1）"
            }
            null to hint
        } catch (e: Exception) {
            null to "网络检查失败：${e.message?.take(80) ?: e.javaClass.simpleName}"
        }
    }

    fun testConnection(repoUrl: String, token: String): String {
        val t = token.trim()
        require(t.isNotBlank()) { "Token 为空" }
        val userJson = callText("https://api.github.com/user", t, action = "验证 Token")
        val login = JSONObject(userJson).optString("login", "未知用户")
        if (repoUrl.isNotBlank()) {
            val (owner, repo) = parseRepo(repoUrl)
            val repoJson = callText("https://api.github.com/repos/$owner/$repo", t, action = "检查仓库")
            val canPush = JSONObject(repoJson).optJSONObject("permissions")?.optBoolean("push", false) ?: false
            return "✅ Token 有效（$login），仓库可访问（写入权限: ${if (canPush) "有" else "无"}）"
        }
        return "✅ Token 有效（用户: $login）"
    }

    fun parseRepo(repoUrl: String): Pair<String, String> {
        var s = repoUrl.trim().trimEnd('/')
        if (s.endsWith(".git")) s = s.removeSuffix(".git")
        s = s.substringAfter("github.com/", s)
        s = s.substringAfter("github.com:", s)
        val parts = s.split("/").filter { it.isNotBlank() }
        require(parts.size >= 2) { "仓库地址格式应为 https://github.com/用户名/仓库名" }
        return parts[parts.size - 2] to parts[parts.size - 1]
    }

    private fun headers(token: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer ${token.trim()}",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28",
        "User-Agent" to "ST-Backup-App"
    )

    private fun callText(
        url: String,
        token: String,
        method: String = "GET",
        body: RequestBody? = null,
        action: String = "请求",
        useLongTimeout: Boolean = false
    ): String {
        val builder = Request.Builder().url(url)
        headers(token).forEach { (k, v) -> builder.header(k, v) }
        when (method.uppercase(Locale.US)) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "{}".toRequestBody(jsonMedia))
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody(jsonMedia))
            "DELETE" -> builder.delete(body)
            "PUT" -> builder.put(body ?: "{}".toRequestBody(jsonMedia))
        }
        val httpClient = if (useLongTimeout) client else metaClient
        val call = httpClient.newCall(builder.build())
        if (useLongTimeout) {
            if (uploadAborted.get()) throw java.io.IOException("上传已取消")
            activeUploadCalls.add(call)
        }
        try {
            call.execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw RuntimeException("${action}失败 ${resp.code}: ${text.take(500)}")
                }
                return text
            }
        } finally {
            if (useLongTimeout) activeUploadCalls.remove(call)
        }
    }

    private fun getHeadCommitAndTree(
        owner: String,
        repo: String,
        branch: String,
        token: String
    ): Pair<String, String> {
        val br = branch.ifBlank { "main" }
        val refText = callText(
            "https://api.github.com/repos/$owner/$repo/git/ref/heads/$br",
            token,
            action = "读取分支"
        )
        val commitSha = JSONObject(refText).getJSONObject("object").getString("sha")
        val commitText = callText(
            "https://api.github.com/repos/$owner/$repo/git/commits/$commitSha",
            token,
            action = "读取提交"
        )
        val treeSha = JSONObject(commitText).getJSONObject("tree").getString("sha")
        return commitSha to treeSha
    }

    private fun listRemoteTree(
        owner: String,
        repo: String,
        treeSha: String,
        token: String
    ): Map<String, String> {
        val text = callText(
            "https://api.github.com/repos/$owner/$repo/git/trees/$treeSha?recursive=1",
            token,
            action = "读取目录树"
        )
        val arr = JSONObject(text).optJSONArray("tree") ?: return emptyMap()
        val map = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("type") == "blob") {
                map[o.optString("path")] = o.optString("sha")
            }
        }
        return map
    }

    private class GitBlobRequestBody(
        private val file: File,
        private val onBytesWritten: ((Long) -> Unit)? = null
    ) : RequestBody() {
        override fun contentType(): MediaType = "application/json; charset=utf-8".toMediaType()

        override fun contentLength(): Long {
            val len = file.length()
            val b64Len = 4L * ((len + 2) / 3)
            val prefix = "{\"content\":\"".toByteArray(Charsets.UTF_8).size
            val suffix = "\",\"encoding\":\"base64\"}".toByteArray(Charsets.UTF_8).size
            return prefix + b64Len + suffix
        }

        override fun writeTo(sink: BufferedSink) {
            val prefix = "{\"content\":\"".toByteArray(Charsets.UTF_8)
            val suffix = "\",\"encoding\":\"base64\"}".toByteArray(Charsets.UTF_8)
            sink.write(prefix)

            val rawOut = sink.outputStream()
            val nonClosing = object : OutputStream() {
                override fun write(b: Int) = rawOut.write(b)
                override fun write(b: ByteArray) = rawOut.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) = rawOut.write(b, off, len)
                override fun flush() = rawOut.flush()
                override fun close() {
                    rawOut.flush()
                }
            }
            val b64Out = Base64OutputStream(nonClosing, Base64.NO_WRAP)
            var sent = 0L
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (uploadAborted.get()) throw java.io.IOException("上传已取消")
                    val n = input.read(buf)
                    if (n <= 0) break
                    b64Out.write(buf, 0, n)
                    sent += n
                    onBytesWritten?.invoke(sent)
                }
            }
            b64Out.close()
            sink.write(suffix)
            sink.flush()
        }
    }

    private fun createBlob(
        owner: String,
        repo: String,
        token: String,
        file: File,
        partName: String,
        onBytesWritten: ((Long) -> Unit)? = null
    ): String {
        val url = "https://api.github.com/repos/$owner/$repo/git/blobs"
        val text = callText(
            url = url,
            token = token,
            method = "POST",
            body = GitBlobRequestBody(file, onBytesWritten),
            action = "上传分卷 $partName",
            useLongTimeout = true
        )
        return JSONObject(text).getString("sha")
    }

    private fun createTreeCommitAndUpdateRef(
        owner: String,
        repo: String,
        branch: String,
        token: String,
        headCommitSha: String,
        baseTreeSha: String,
        blobs: Map<String, String>,
        deletePaths: List<String>,
        existingTree: Map<String, String>? = null
    ) {
        val br = branch.ifBlank { "main" }
        val treeItems = JSONArray()
        val useBaseTree = deletePaths.isEmpty()

        if (useBaseTree) {
            blobs.forEach { (path, sha) ->
                treeItems.put(JSONObject().apply {
                    put("path", path)
                    put("mode", "100644")
                    put("type", "blob")
                    put("sha", sha)
                })
            }
        } else {
            val baseMap = existingTree ?: listRemoteTree(owner, repo, baseTreeSha, token)
            val deleteSet = deletePaths.toSet()
            val merged = LinkedHashMap<String, String>()
            baseMap.forEach { (path, sha) ->
                if (path !in deleteSet) merged[path] = sha
            }
            blobs.forEach { (path, sha) ->
                merged[path] = sha
            }

            if (merged.isEmpty()) {
                deletePaths.distinct().forEach { path ->
                    val sha = baseMap[path] ?: return@forEach
                    val encodedPath = path.split("/").joinToString("/") { Uri.encode(it) }
                    val delBody = JSONObject().apply {
                        put("message", "Delete $path")
                        put("sha", sha)
                        put("branch", br)
                    }.toString().toRequestBody(jsonMedia)
                    callText(
                        "https://api.github.com/repos/$owner/$repo/contents/$encodedPath",
                        token,
                        "DELETE",
                        delBody,
                        "删除文件 $path"
                    )
                }
                return
            }

            merged.forEach { (path, sha) ->
                treeItems.put(JSONObject().apply {
                    put("path", path)
                    put("mode", "100644")
                    put("type", "blob")
                    put("sha", sha)
                })
            }
        }

        val treeBody = JSONObject().apply {
            if (useBaseTree) put("base_tree", baseTreeSha)
            put("tree", treeItems)
        }.toString().toRequestBody(jsonMedia)

        val treeResp = callText(
            "https://api.github.com/repos/$owner/$repo/git/trees",
            token,
            "POST",
            treeBody,
            "创建目录树"
        )
        val newTreeSha = JSONObject(treeResp).getString("sha")

        val commitBody = JSONObject().apply {
            put("message", "ST backup batch")
            put("tree", newTreeSha)
            put("parents", JSONArray().put(headCommitSha))
        }.toString().toRequestBody(jsonMedia)

        val commitResp = callText(
            "https://api.github.com/repos/$owner/$repo/git/commits",
            token,
            "POST",
            commitBody,
            "创建提交"
        )
        val newCommitSha = JSONObject(commitResp).getString("sha")

        val refBody = JSONObject().apply {
            put("sha", newCommitSha)
            put("force", false)
        }.toString().toRequestBody(jsonMedia)

        callText(
            "https://api.github.com/repos/$owner/$repo/git/refs/heads/$br",
            token,
            "PATCH",
            refBody,
            "更新分支"
        )
    }

    fun listGitCommits(repoUrl: String, branch: String, token: String, limit: Int = 10): List<GitBackupCommit> {
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val url = "https://api.github.com/repos/$owner/$repo/commits?sha=${Uri.encode(br)}&path=st_snapshot&per_page=$limit"
        val builder = Request.Builder().url(url).get()
        headers(token).forEach { (k, v) -> builder.header(k, v) }
        metaClient.newCall(builder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404 || resp.code == 409) return emptyList()
            if (!resp.isSuccessful) throw RuntimeException("读取 Git 提交失败 ${resp.code}: ${body.take(200)}")
            val arr = JSONArray(body)
            val list = mutableListOf<GitBackupCommit>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val sha = o.optString("sha")
                val commit = o.optJSONObject("commit") ?: continue
                val msg = commit.optString("message").lineSequence().firstOrNull()?.trim().orEmpty()
                val rawDate = commit.optJSONObject("author")?.optString("date").orEmpty()
                val date = rawDate.replace("T", " ").removeSuffix("Z")
                if (sha.isNotBlank()) {
                    list.add(GitBackupCommit(sha = sha, shortSha = sha.take(7), message = msg.ifBlank { sha.take(7) }, date = date))
                }
            }
            return list
        }
    }

    fun listGroups(repoUrl: String, branch: String, token: String): List<BackupGroup> {
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val url = "https://api.github.com/repos/$owner/$repo/contents/backups?ref=$br"
        val builder = Request.Builder().url(url).get()
        headers(token).forEach { (k, v) -> builder.header(k, v) }
        metaClient.newCall(builder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404) return emptyList()
            if (!resp.isSuccessful) throw RuntimeException("读取列表失败 ${resp.code}: ${body.take(200)}")
            val arr = JSONArray(body)
            val groups = LinkedHashMap<String, MutableList<RemoteFile>>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optString("type") != "file") continue
                val name = o.optString("name")
                if (!name.contains(".zip")) continue
                val idx = name.indexOf(".zip")
                val base = name.substring(0, idx + 4)
                groups.getOrPut(base) { mutableListOf() }
                    .add(RemoteFile(name, o.optString("sha"), o.optLong("size")))
            }
            return groups.entries.map { (base, files) ->
                BackupGroup(base, files.sortedBy { it.name })
            }.sortedByDescending { it.baseName }
        }
    }

    suspend fun uploadBackupGroup(
        repoUrl: String,
        branch: String,
        token: String,
        outDir: File,
        baseName: String,
        partNames: List<String>,
        keepRemote: Int,
        onProgress: (String) -> Unit,
        onProgressFraction: (Float?) -> Unit = {},
        onProgressDetail: (UploadProgressInfo?) -> Unit = {}
    ): UploadOutcome = coroutineScope {
        resetUploadAbort()
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val partFiles = partNames.map { File(outDir, it) }
        val missing = partFiles.filter { !it.exists() }
        if (missing.isNotEmpty()) {
            throw RuntimeException("本地缺少分卷文件：${missing.joinToString(", ") { it.name }}")
        }

        val manifestFile = File(outDir, "$baseName.upload.json")
        val lock = Any()
        val manifest = loadOrInitManifest(manifestFile, baseName, partFiles)
        saveManifest(manifestFile, manifest)

        onProgress("正在读取 GitHub 分支...")
        val (headCommitSha, baseTreeSha) = getHeadCommitAndTree(owner, repo, br, token)
        onProgress("正在读取 GitHub 目录树...")
        val remoteTree = listRemoteTree(owner, repo, baseTreeSha, token)

        synchronized(lock) {
            manifest.parts.forEach { part ->
                val remoteSha = remoteTree["backups/${part.name}"]
                if (remoteSha != null) {
                    if (part.blobSha == null) {
                        part.blobSha = remoteSha
                        part.uploaded = true
                    } else if (part.blobSha == remoteSha) {
                        part.uploaded = true
                    }
                }
            }
            saveManifest(manifestFile, manifest)
        }

        if (manifest.committed && manifest.parts.all { it.uploaded && it.blobSha != null }) {
            val allRemoteMatch = manifest.parts.all { part ->
                remoteTree["backups/${part.name}"] == part.blobSha
            }
            if (allRemoteMatch) {
                onProgress("云端已存在完整备份，无需重复上传")
                return@coroutineScope UploadOutcome(
                    uploadedParts = manifest.parts.size,
                    totalParts = manifest.parts.size,
                    hadRetry = false,
                    committed = true
                )
            }
        }

        val alreadyDone = manifest.parts.count { it.uploaded && it.blobSha != null }
        val total = manifest.parts.size
        val pending = manifest.parts.filter { !it.uploaded || it.blobSha == null }
        val totalAllBytes = manifest.parts.sumOf { it.size }.coerceAtLeast(1L)
        val initialDoneBytes = manifest.parts.filter { it.uploaded && it.blobSha != null }.sumOf { it.size }
        onProgressFraction((initialDoneBytes.toDouble() / totalAllBytes.toDouble()).toFloat().coerceIn(0f, 1f))
        if (alreadyDone > 0) {
            onProgress("断点续传：已完成 $alreadyDone/$total 个分卷，准备上传剩余 ${pending.size} 个...")
        } else {
            onProgress("开始上传分卷 0/$total（共 ${pending.size} 个，单并发）...")
        }

        val semaphore = Semaphore(1)
        val failed = ConcurrentHashMap<String, String>()
        val hadRetry = AtomicBoolean(false)
        val uploadedCount = AtomicInteger(0)
        val fastSuccessStreak = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val fatalError = AtomicBoolean(false)
        val pendingBytesMap = ConcurrentHashMap<String, Long>()
        val lastProgressTime = AtomicLong(0L)
        val lastSpeedTime = AtomicLong(System.currentTimeMillis())
        val lastSpeedBytes = AtomicLong(0L)
        val totalSentCounter = AtomicLong(0L)

        pending.map { part ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    if (fatalError.get()) return@withPermit
                    val file = partFiles.first { it.name == part.name }
                    val partSize = file.length().coerceAtLeast(1L)
                    var lastErr: Throwable? = null

                    for (attempt in 1..3) {
                        if (fatalError.get() || uploadAborted.get()) break
                        val partStartMs = System.currentTimeMillis()
                        pendingBytesMap[part.name] = 0L
                        var prevWritten = 0L
                        synchronized(lock) {
                            part.attempts = attempt
                            saveManifest(manifestFile, manifest)
                        }
                        try {
                            val sha = createBlob(owner, repo, token, file, part.name) { written ->
                                val delta = (written - prevWritten).coerceAtLeast(0L)
                                prevWritten = written
                                totalSentCounter.addAndGet(delta)
                                pendingBytesMap[part.name] = written
                                val now = System.currentTimeMillis()
                                val prev = lastProgressTime.get()
                                if (now - prev >= 800 && lastProgressTime.compareAndSet(prev, now)) {
                                    val sentInFlight = pendingBytesMap.values.sum()
                                    val done = uploadedCount.get() + alreadyDone
                                    val failN = failedCount.get()
                                    val failTag = if (failN > 0) "（失败 $failN）" else ""
                                    val doneBytesNow = synchronized(lock) {
                                        manifest.parts.filter { it.uploaded && it.blobSha != null }.sumOf { it.size }
                                    }
                                    val totalDoneAndActive = doneBytesNow + sentInFlight
                                    val totalAllMb = totalAllBytes / (1024.0 * 1024.0)
                                    val totalDoneMb = totalDoneAndActive / (1024.0 * 1024.0)
                                    val totalPct = ((totalDoneAndActive * 100) / totalAllBytes).toInt().coerceIn(0, 99)
                                    val totalFrac = (totalDoneAndActive.toDouble() / totalAllBytes.toDouble()).toFloat().coerceIn(0f, 0.99f)

                                    val partMb = written / (1024.0 * 1024.0)
                                    val partTotalMb = partSize / (1024.0 * 1024.0)
                                    val partPct = ((written * 100) / partSize).toInt().coerceIn(0, 100)
                                    val partFrac = (written.toDouble() / partSize.toDouble()).toFloat().coerceIn(0f, 1f)

                                    val dtMs = (now - lastSpeedTime.getAndSet(now)).coerceAtLeast(1L)
                                    val curTotalSent = totalSentCounter.get()
                                    val dBytes = (curTotalSent - lastSpeedBytes.getAndSet(curTotalSent)).coerceAtLeast(0L)
                                    val bytesPerSec = dBytes * 1000.0 / dtMs
                                    val speedStr = if (bytesPerSec >= 1024 * 1024) {
                                        String.format(Locale.US, "%.2f MB/s", bytesPerSec / (1024.0 * 1024.0))
                                    } else {
                                        String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
                                    }

                                    onProgressFraction(totalFrac)
                                    onProgressDetail(
                                        UploadProgressInfo(
                                            partFraction = partFrac,
                                            partLabel = String.format(Locale.US, "当前分卷：%.1f/%.1f MB (%d%%)", partMb, partTotalMb, partPct),
                                            totalFraction = totalFrac,
                                            totalLabel = String.format(Locale.US, "总进度：%d/%d 卷 · %.1f/%.1f MB (%d%%)", done, total, totalDoneMb, totalAllMb, totalPct),
                                            speedText = speedStr
                                        )
                                    )
                                    onProgress(
                                        String.format(
                                            Locale.US,
                                            "上传中%s：%d/%d 卷 · %.1f/%.1f MB (%d%%) · %s",
                                            failTag, done, total, totalDoneMb, totalAllMb, totalPct, speedStr
                                        )
                                    )
                                }
                            }
                            pendingBytesMap.remove(part.name)
                            synchronized(lock) {
                                part.blobSha = sha
                                part.uploaded = true
                                part.lastError = null
                                saveManifest(manifestFile, manifest)
                            }
                            val done = uploadedCount.incrementAndGet() + alreadyDone
                            val elapsedMs = System.currentTimeMillis() - partStartMs
                            if (attempt == 1 && elapsedMs < 45_000L) {
                                fastSuccessStreak.incrementAndGet()
                            } else {
                                fastSuccessStreak.set(0)
                            }
                            val doneBytesNow = synchronized(lock) {
                                manifest.parts.filter { it.uploaded && it.blobSha != null }.sumOf { it.size }
                            }
                            onProgressFraction((doneBytesNow.toDouble() / totalAllBytes.toDouble()).toFloat().coerceIn(0f, 1f))
                            onProgress("上传分卷 $done/$total: ${part.name}")
                            lastErr = null
                            delay(300L)
                            break
                        } catch (e: Exception) {
                            if (uploadAborted.get()) {
                                pendingBytesMap.remove(part.name)
                                throw CancellationException("用户已暂停或取消上传")
                            }
                            lastErr = e
                            pendingBytesMap.remove(part.name)
                            val msg = e.message.orEmpty()
                            if (msg.contains("404")) {
                                fatalError.set(true)
                                break
                            }
                            val noRetry = msg.contains("413") ||
                                    msg.contains("422") ||
                                    msg.contains("too large", true)
                            if (noRetry) break
                            if (attempt < 3) {
                                hadRetry.set(true)
                                delay(2500L * attempt)
                            }
                        }
                    }

                    if (lastErr != null) {
                        pendingBytesMap.remove(part.name)
                        val emsg = lastErr.message ?: lastErr.javaClass.simpleName
                        synchronized(lock) {
                            part.lastError = emsg
                            part.uploaded = false
                            saveManifest(manifestFile, manifest)
                        }
                        failed[part.name] = emsg
                        val failN = failedCount.incrementAndGet()
                        onProgress("分卷 ${part.name} 失败(已失败 $failN): ${emsg.take(60)}")
                        if (uploadedCount.get() == 0 && failN >= 3) {
                            fatalError.set(true)
                        }
                    }
                }
            }
        }.awaitAll()

        if (failed.isNotEmpty()) {
            val successCount = manifest.parts.count { it.uploaded && it.blobSha != null }
            val firstErr = failed.entries.first()
            throw RuntimeException(
                "部分分卷上传失败（已成功 $successCount/$total）。\n" +
                        "本地分卷和断点进度已保存，可直接点该本地备份的“续传/上传”从失败分卷重试，无需重新打包。\n" +
                        "失败分卷：${failed.keys.joinToString(", ").take(200)}\n" +
                        "详情：${firstErr.value.take(300)}"
            )
        }

        onProgress("全部分卷上传完成，正在提交 GitHub 仓库...")
        val blobs = HashMap<String, String>()
        manifest.parts.forEach { part ->
            val sha = part.blobSha ?: throw RuntimeException("分卷 ${part.name} 缺少 blobSha")
            blobs["backups/${part.name}"] = sha
        }

        val existingGroups = LinkedHashMap<String, MutableList<String>>()
        remoteTree.keys.filter { it.startsWith("backups/") && it.contains(".zip") }.forEach { path ->
            val name = path.removePrefix("backups/")
            val idx = name.indexOf(".zip")
            if (idx >= 0) {
                val base = name.substring(0, idx + 4)
                existingGroups.getOrPut(base) { mutableListOf() }.add(path)
            }
        }

        val deletePaths = if (keepRemote > 0) {
            val allBases = (existingGroups.keys + baseName).distinct().sortedDescending()
            allBases.drop(keepRemote)
                .flatMap { existingGroups[it].orEmpty() }
                .filter { it !in blobs.keys }
        } else emptyList()

        createTreeCommitAndUpdateRef(
            owner = owner,
            repo = repo,
            branch = br,
            token = token,
            headCommitSha = headCommitSha,
            baseTreeSha = baseTreeSha,
            blobs = blobs,
            deletePaths = emptyList(),
            existingTree = remoteTree
        )

        if (deletePaths.isNotEmpty()) {
            val oldNames = deletePaths.map { it.removePrefix("backups/") }
            runCatching { deleteFilesBatch(repoUrl, br, token, oldNames) }
        }

        synchronized(lock) {
            manifest.committed = true
            saveManifest(manifestFile, manifest)
        }

        UploadOutcome(
            uploadedParts = manifest.parts.size,
            totalParts = manifest.parts.size,
            hadRetry = hadRetry.get(),
            committed = true,
            fastSuccessCount = fastSuccessStreak.get()
        )
    }

    fun deleteFilesBatch(
        repoUrl: String,
        branch: String,
        token: String,
        fileNames: List<String>
    ) {
        if (fileNames.isEmpty()) return
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val shaMap = HashMap<String, String>()
        listGroups(repoUrl, br, token).forEach { g ->
            g.files.forEach { rf -> shaMap[rf.name] = rf.sha }
        }
        fileNames.forEach { name ->
            val sha = shaMap[name] ?: return@forEach
            val delBody = JSONObject().apply {
                put("message", "Delete backup $name")
                put("sha", sha)
                put("branch", br)
            }.toString().toRequestBody(jsonMedia)
            callText(
                "https://api.github.com/repos/$owner/$repo/contents/backups/${Uri.encode(name)}",
                token,
                "DELETE",
                delBody,
                "删除云端文件 $name"
            )
        }
    }

    fun downloadGroup(
        repoUrl: String,
        branch: String,
        token: String,
        group: BackupGroup,
        outFile: File
    ) {
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        outFile.parentFile?.mkdirs()
        if (outFile.exists()) outFile.delete()

        group.files.forEachIndexed { index, rf ->
            val url = "https://api.github.com/repos/$owner/$repo/contents/backups/${rf.name}?ref=$br"
            val builder = Request.Builder().url(url)
                .header("Authorization", "Bearer ${token.trim()}")
                .header("Accept", "application/vnd.github.raw+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "ST-Backup-App")
                .get()
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    throw RuntimeException("下载 ${rf.name} 失败 ${resp.code}: ${err.take(200)}")
                }
                val body = resp.body ?: throw RuntimeException("下载内容为空")
                body.byteStream().use { input ->
                    FileOutputStream(outFile, index > 0).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
    }
}
