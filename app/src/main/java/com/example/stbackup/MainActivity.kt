package com.example.stbackup

import android.util.Base64OutputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Dispatcher
import okio.BufferedSink
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

const val TERMUX_PERM = "com.termux.permission.RUN_COMMAND"

data class RemoteFile(
    val name: String,
    val sha: String,
    val size: Long
)

data class GitBackupCommit(
    val sha: String,
    val shortSha: String,
    val message: String,
    val date: String
)

data class BackupGroup(
    val baseName: String,
    val files: List<RemoteFile>
) {
    val totalSize: Long get() = files.sumOf { it.size }
    val isParts: Boolean get() = files.size > 1 || files.any { it.name.contains(".part") }
}

enum class TabPage(val title: String) {
    CONFIG("配置"),
    BACKUPS("备份"),
    SETTINGS("设置")
}

// 主色：道奇蓝 #1E90FF
val PrimaryBlue = Color(0xFF1E90FF)
val PrimaryBlueDeep = Color(0xFF1565C0)
val BlueCapsuleDark = Color(0xFF172B47)
val BlueCapsuleLight = Color(0xFFD6EAF8)
val GrayUnselectedDark = Color(0xFF8B93A7)
val GrayUnselectedLight = Color(0xFF7A8294)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UploadNotifier.cancel(this)
        setContent {
            var isDark by remember { mutableStateOf(Prefs.isDark(this)) }
            AppTheme(darkTheme = isDark) {
                BackupScreen(
                    isDark = isDark,
                    onToggleTheme = {
                        isDark = !isDark
                        Prefs.setDark(this, isDark)
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        GitHubApi.cancelActiveUploads()
        UploadNotifier.cancel(this)
        super.onDestroy()
    }
}

@Composable
fun AppTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val colors = if (darkTheme) {
        darkColorScheme(
            primary = PrimaryBlue,
            onPrimary = Color.White,
            primaryContainer = BlueCapsuleDark,
            onPrimaryContainer = Color(0xFFD6EAF8),
            secondary = PrimaryBlueDeep,
            background = Color(0xFF0B0D12),
            onBackground = Color(0xFFE6E8EF),
            surface = Color(0xFF151821),
            onSurface = Color(0xFFE6E8EF),
            surfaceVariant = Color(0xFF1E2230),
            onSurfaceVariant = Color(0xFF9AA3B5),
            error = Color(0xFFFF6B6B)
        )
    } else {
        // 日间米白主题
        lightColorScheme(
            primary = PrimaryBlue,
            onPrimary = Color.White,
            primaryContainer = BlueCapsuleLight,
            onPrimaryContainer = Color(0xFF0B3C6D),
            secondary = PrimaryBlueDeep,
            background = Color(0xFFF7F3EA),
            onBackground = Color(0xFF1F2430),
            surface = Color(0xFFFFFDF8),
            onSurface = Color(0xFF1F2430),
            surfaceVariant = Color(0xFFEFE9DC),
            onSurfaceVariant = Color(0xFF5B6475),
            error = Color(0xFFD93025)
        )
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun TabVectorIcon(tab: TabPage, color: Color, bgColor: Color) {
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = 2.2.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

        when (tab) {
            TabPage.CONFIG -> {
                val roof = Path().apply {
                    moveTo(w * 0.12f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.46f)
                }
                drawPath(roof, color, style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.22f, h * 0.44f)
                    lineTo(w * 0.22f, h * 0.84f)
                    lineTo(w * 0.78f, h * 0.84f)
                    lineTo(w * 0.78f, h * 0.44f)
                }
                drawPath(body, color, style = stroke)
                val door = Path().apply {
                    moveTo(w * 0.42f, h * 0.84f)
                    lineTo(w * 0.42f, h * 0.60f)
                    lineTo(w * 0.58f, h * 0.60f)
                    lineTo(w * 0.58f, h * 0.84f)
                }
                drawPath(door, color, style = stroke)
            }

            TabPage.BACKUPS -> {
                listOf(0.26f, 0.50f, 0.74f).forEach { y ->
                    drawLine(
                        color = color,
                        start = Offset(w * 0.32f, h * y),
                        end = Offset(w * 0.84f, h * y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = color,
                        radius = w * 0.055f,
                        center = Offset(w * 0.18f, h * y)
                    )
                }
            }

            TabPage.SETTINGS -> {
                val ys = listOf(0.26f, 0.50f, 0.74f)
                val knobs = listOf(0.66f, 0.38f, 0.62f)
                for (i in 0..2) {
                    val y = h * ys[i]
                    drawLine(
                        color = color,
                        start = Offset(w * 0.14f, y),
                        end = Offset(w * 0.86f, y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = bgColor,
                        radius = w * 0.095f,
                        center = Offset(w * knobs[i], y)
                    )
                    drawCircle(
                        color = color,
                        radius = w * 0.095f,
                        center = Offset(w * knobs[i], y),
                        style = Stroke(width = strokeWidth)
                    )
                }
            }
        }
    }
}

@Composable
fun BackupScreen(
    isDark: Boolean,
    onToggleTheme: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(TabPage.CONFIG) }

    var repoUrl by remember { mutableStateOf(Prefs.repo(ctx)) }
    var branch by remember { mutableStateOf(Prefs.branch(ctx)) }
    var token by remember { mutableStateOf(Prefs.token(ctx)) }
    var stDir by remember { mutableStateOf(Prefs.stDir(ctx)) }
    var backupDir by remember { mutableStateOf(Prefs.backupDir(ctx)) }
    var mode by remember { mutableStateOf(Prefs.mode(ctx)) }
    var useGitPush by remember { mutableStateOf(Prefs.useGitPush(ctx)) }
    var keepRemoteStr by remember { mutableStateOf(Prefs.keepRemote(ctx).toString()) }
    var keepLocalStr by remember { mutableStateOf(Prefs.keepLocal(ctx).toString()) }
    var minutesStr by remember { mutableStateOf(Prefs.minutes(ctx).toString()) }

    var hasStoragePerm by remember { mutableStateOf(hasStoragePermission(ctx)) }
    var hasTermuxPerm by remember { mutableStateOf(hasTermuxPermission(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("就绪") }
    var uploadProgress by remember { mutableStateOf<Float?>(null) }
    var uploadProgressInfo by remember { mutableStateOf<UploadProgressInfo?>(null) }
    var activeUploadJob by remember { mutableStateOf<Job?>(null) }
    var activeUploadFile by remember { mutableStateOf<File?>(null) }
    var cancelRequestedByDelete by remember { mutableStateOf(false) }
    var termuxTestMsg by remember { mutableStateOf<String?>(null) }
    var termuxTesting by remember { mutableStateOf(false) }

    var logs by remember { mutableStateOf(LogStore.load(ctx)) }
    var remoteGroups by remember { mutableStateOf<List<BackupGroup>>(emptyList()) }
    var gitCommits by remember { mutableStateOf<List<GitBackupCommit>>(emptyList()) }
    var localFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    var showGithub by remember { mutableStateOf(true) }
    var showTutorial by remember { mutableStateOf(false) }

    var pendingDeleteLocal by remember { mutableStateOf<File?>(null) }
    var pendingDeleteRemote by remember { mutableStateOf<BackupGroup?>(null) }
    var pendingDeleteGitCommit by remember { mutableStateOf<GitBackupCommit?>(null) }
    var alertError by remember { mutableStateOf<String?>(null) }

    val githubConfigured = repoUrl.isNotBlank() && token.isNotBlank()

    fun appendLog(msg: String) {
        val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val line = "[$ts] $msg"
        logs = (listOf(line) + logs).take(100)
        LogStore.save(ctx, logs)
    }

    fun showFailure(action: String, e: Throwable) {
        val msg = friendlyErrorMessage(e, action)
        status = msg.lineSequence().first()
        appendLog(msg)
        alertError = msg
    }

    fun refreshPermissions() {
        hasStoragePerm = hasStoragePermission(ctx)
        hasTermuxPerm = hasTermuxPermission(ctx)
    }

    fun saveConfig(): String {
        val normDir = normalizeBackupDir(backupDir)
        backupDir = normDir
        Prefs.save(
            ctx = ctx,
            repo = repoUrl.trim(),
            branch = branch.trim().ifBlank { "main" },
            token = token.trim(),
            stDir = stDir.trim(),
            backupDir = normDir,
            mode = mode,
            useGitPush = useGitPush,
            keepRemote = keepRemoteStr.toIntOrNull() ?: 5,
            keepLocal = keepLocalStr.toIntOrNull() ?: 10,
            minutes = (minutesStr.toIntOrNull() ?: 1440).coerceAtLeast(15)
        )
        status = "配置已保存"
        return normDir
    }

    fun refreshLists() {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val normDir = saveConfig()
                status = "正在刷新列表..."
                val groups = withContext(Dispatchers.IO) {
                    if (repoUrl.isNotBlank() && token.isNotBlank()) {
                        try {
                            GitHubApi.listGroups(repoUrl, branch, token)
                        } catch (e: Exception) {
                            appendLog("云端列表读取失败: ${e.message}")
                            emptyList()
                        }
                    } else emptyList()
                }
                val commits = withContext(Dispatchers.IO) {
                    if (repoUrl.isNotBlank() && token.isNotBlank()) {
                        try {
                            GitHubApi.listGitCommits(repoUrl, branch, token)
                        } catch (e: Exception) {
                            appendLog("Git 记录读取失败: ${e.message}")
                            emptyList()
                        }
                    } else emptyList()
                }
                remoteGroups = groups
                gitCommits = commits
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
                status = "已刷新：Git ${commits.size} 条，ZIP ${groups.size} 组，本地 ${localFiles.size} 份"
            } finally {
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
    }

    fun doGitPush() {
        if (busy) return
        if (repoUrl.isBlank() || token.isBlank()) {
            alertError = "❌ 无法同步：还没有配置 GitHub 仓库地址或 Token。"
            return
        }
        GitHubApi.resetUploadAbort()
        cancelRequestedByDelete = false
        lateinit var job: Job
        job = scope.launch {
            refreshPermissions()
            if (!hasStoragePermission(ctx)) {
                alertError = "❌ 无法同步：未授予“所有文件访问权限”。"
                return@launch
            }
            val normDir = saveConfig()
            busy = true
            try {
                val outDir = File(normDir)
                if (!outDir.exists() && !outDir.mkdirs()) {
                    throw RuntimeException("无法创建本地目录：${outDir.absolutePath}")
                }
                val done = File(outDir, "git_done.txt")
                done.delete()
                val errFile = File(outDir, "git_error.txt")
                errFile.delete()
                val gitLog = File(outDir, "git_run.log")
                gitLog.delete()
                val gitProg = File(outDir, "git_progress.txt")
                gitProg.delete()

                withContext(Dispatchers.IO) {
                    ScriptGen.writeGitPushScript(
                        outDir = outDir,
                        stDir = stDir.trim(),
                        mode = mode,
                        repoUrl = repoUrl.trim(),
                        branch = branch.trim().ifBlank { "main" },
                        token = token.trim()
                    )
                }

                status = "正在执行 Termux Git 增量同步（仅上传变动文件）..."
                appendLog(status)
                uploadProgress = 0.05f
                UploadNotifier.showProgress(ctx, "ST Git 增量同步中", status, 5)
                TermuxRunner.runScript(ctx, File(outDir, "run_git_push.sh").absolutePath)

                val res = waitForPackResult(
                    latest = done,
                    errFile = errFile,
                    timeoutMs = 10 * 60 * 1000L,
                    progressFile = gitProg,
                    onProgressUpdate = { pct, msg ->
                        scope.launch(Dispatchers.Main) {
                            if (!GitHubApi.isUploadAborted()) {
                                status = msg
                                uploadProgress = (pct / 100f).coerceIn(0f, 1f)
                                UploadNotifier.showProgress(ctx, "ST Git 增量同步中", msg, pct)
                            }
                        }
                    }
                )
                if (res == "TIMEOUT") {
                    val tail = withContext(Dispatchers.IO) {
                        if (gitLog.exists()) gitLog.readText().takeLast(600) else ""
                    }
                    throw RuntimeException("等待 Termux Git 推送超时。\nTermux 日志：$tail")
                }
                if (res.startsWith("ERROR:")) {
                    val detail = res.removePrefix("ERROR:").trim()
                    throw RuntimeException(detail.ifBlank { "Termux Git 推送失败，请检查 Termux 是否已安装 git 与 rsync。" })
                }

                val msg = withContext(Dispatchers.IO) { done.readText().trim() }
                status = if (msg.contains("NO_CHANGES")) {
                    "✅ 云端已是最新（无变动）：$msg"
                } else {
                    "✅ Git 增量同步完成：$msg"
                }
                appendLog(status)
                UploadNotifier.showDone(ctx, "ST Git 增量同步完成", status, isError = false)
                gitCommits = withContext(Dispatchers.IO) {
                    runCatching { GitHubApi.listGitCommits(repoUrl, branch, token) }.getOrDefault(gitCommits)
                }
            } catch (e: CancellationException) {
                val cleanCmd = if (cancelRequestedByDelete) {
                    "pkill -f 'st_git_mirror|run_git_push.sh' >/dev/null 2>&1 || true; rm -rf \"${'$'}HOME/.st_git_mirror\""
                } else {
                    "pkill -f 'st_git_mirror|run_git_push.sh' >/dev/null 2>&1 || true"
                }
                runCatching { TermuxRunner.runBash(ctx, cleanCmd) }
                if (cancelRequestedByDelete) {
                    val outDir = File(normDir)
                    withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                        File(outDir, "git_done.txt").delete()
                        File(outDir, "git_error.txt").delete()
                        File(outDir, "git_run.log").delete()
                    }
                    status = "已取消 Git 同步并清理本地镜像缓存"
                    appendLog(status)
                    UploadNotifier.cancel(ctx)
                } else {
                    status = "⏸ 已暂停 Git 增量同步"
                    appendLog(status)
                    UploadNotifier.cancel(ctx)
                }
            } catch (e: Exception) {
                UploadNotifier.showDone(ctx, "ST Git 增量同步失败", e.message?.take(80) ?: "失败", isError = true)
                showFailure("Git 增量同步", e)
            } finally {
                if (activeUploadJob == job) activeUploadJob = null
                cancelRequestedByDelete = false
                uploadProgress = null
                busy = false
            }
        }
        activeUploadJob = job
    }

    fun rollbackGit(commitSha: String? = null) {
        if (busy) return
        if (repoUrl.isBlank() || token.isBlank()) {
            alertError = "❌ 无法回滚：还没有配置 GitHub 仓库地址或 Token。"
            return
        }
        scope.launch {
            refreshPermissions()
            if (!hasStoragePermission(ctx)) {
                alertError = "❌ 无法回滚：未授予“所有文件访问权限”。"
                return@launch
            }
            val normDir = saveConfig()
            busy = true
            try {
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val done = File(outDir, "git_restore_done.txt")
                done.delete()
                val errFile = File(outDir, "git_restore_error.txt")
                errFile.delete()
                val logFile = File(outDir, "git_restore.log")
                logFile.delete()

                withContext(Dispatchers.IO) {
                    ScriptGen.writeGitRestoreScript(
                        outDir = outDir,
                        stDir = stDir.trim(),
                        repoUrl = repoUrl.trim(),
                        branch = branch.trim().ifBlank { "main" },
                        token = token.trim(),
                        commitSha = commitSha
                    )
                }

                val targetLabel = if (commitSha.isNullOrBlank()) "最新提交" else "版本 ${commitSha.take(7)}"
                status = "正在从 Git $targetLabel 拉取并回滚（自动保留 secrets）..."
                appendLog(status)
                TermuxRunner.runScript(ctx, File(outDir, "run_git_restore.sh").absolutePath)

                val res = waitForPackResult(done, errFile, 10 * 60 * 1000L)
                if (res == "TIMEOUT") {
                    val tail = withContext(Dispatchers.IO) {
                        if (logFile.exists()) logFile.readText().takeLast(600) else ""
                    }
                    throw RuntimeException("等待 Git 回滚超时：$tail")
                }
                if (res.startsWith("ERROR:")) {
                    throw RuntimeException(res.removePrefix("ERROR:").trim())
                }
                status = "✅ Git 最新版本回滚完成，请重启 SillyTavern"
                appendLog(status)
            } catch (e: Exception) {
                showFailure("Git 回滚", e)
            } finally {
                busy = false
            }
        }
    }

    fun doBackup(forceLocalOnly: Boolean = false) {
        if (busy) return
        if (!forceLocalOnly && repoUrl.isNotBlank() && token.isNotBlank() && useGitPush) {
            doGitPush()
            return
        }
        GitHubApi.resetUploadAbort()
        cancelRequestedByDelete = false
        lateinit var job: Job
        job = scope.launch {
            refreshPermissions()
            if (!hasStoragePermission(ctx)) {
                alertError = "❌ 无法备份：未授予“所有文件访问权限”。\n请先到系统设置允许本 App 访问所有文件。"
                status = "缺少文件访问权限"
                return@launch
            }
            val normDir = saveConfig()
            val canUpload = !forceLocalOnly && repoUrl.isNotBlank() && token.isNotBlank()
            busy = true
            try {
                val outDir = File(normDir)
                if (!outDir.exists() && !outDir.mkdirs()) {
                    throw RuntimeException("无法创建本地存档目录：${outDir.absolutePath}\n请检查路径是否正确、存储卡是否可用。")
                }
                val freeBytes = outDir.usableSpace
                if (freeBytes > 0 && freeBytes < 20L * 1024 * 1024) {
                    throw RuntimeException("手机存储空间不足（剩余不足 20MB），无法生成备份。\n请清理空间或更换存档目录。")
                }

                val latest = File(outDir, "latest.txt")
                latest.delete()
                val packLog = File(outDir, "pack_run.log")
                packLog.delete()
                val packErr = File(outDir, "pack_error.txt")
                packErr.delete()
                val packProg = File(outDir, "pack_progress.txt")
                packProg.delete()

                val chunkMb = Prefs.chunkSizeMb(ctx)
                val splitBytes = chunkMb * 1024L * 1024L

                // 本地保存不分卷；只有上传 GitHub 时才可能分卷
                withContext(Dispatchers.IO) {
                    ScriptGen.writePackScript(
                        outDir = outDir,
                        stDir = stDir.trim(),
                        mode = mode,
                        needSplit = canUpload,
                        splitBytes = splitBytes
                    )
                }

                status = if (canUpload) "正在调用 Termux 打包（云端超${chunkMb}MB自动分卷）..." else "正在调用 Termux 本地打包（单文件不分卷）..."
                appendLog(status)
                uploadProgress = 0.05f
                UploadNotifier.showProgress(ctx, "Termux 本地打包中", status, 5)
                TermuxRunner.runScript(ctx, File(outDir, "run_pack.sh").absolutePath)

                val packRes = waitForPackResult(
                    latest = latest,
                    errFile = packErr,
                    timeoutMs = 180_000L,
                    progressFile = packProg,
                    onProgressUpdate = { pct, msg ->
                        scope.launch(Dispatchers.Main) {
                            if (!GitHubApi.isUploadAborted()) {
                                status = msg
                                uploadProgress = (pct / 100f).coerceIn(0f, 1f)
                                UploadNotifier.showProgress(ctx, "Termux 本地打包中", msg, pct)
                            }
                        }
                    }
                )
                if (packRes == "TIMEOUT") {
                    val tail = withContext(Dispatchers.IO) {
                        if (packLog.exists()) packLog.readText().takeLast(600) else ""
                    }
                    throw RuntimeException("等待 Termux 打包超时。\n可能原因：Termux 被后台杀死、缺少 rsync/zip、ST 目录不对。\nTermux 日志：$tail")
                }
                if (packRes.startsWith("ERROR:")) {
                    val detail = packRes.removePrefix("ERROR:").trim()
                    throw RuntimeException(detail.ifBlank { "Termux 打包失败，请检查存储空间、ST 路径或 Termux 权限。" })
                }

                val lines = withContext(Dispatchers.IO) { latest.readLines() }
                if (lines.size < 3) throw RuntimeException("打包结果文件 latest.txt 格式不正确，可能 Termux 权限不足或磁盘已满。")
                val zipName = lines[0].trim()
                val parts = lines[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (parts.isEmpty()) throw RuntimeException("打包成功但没有生成可用的 zip 文件。")

                val keepLocal = keepLocalStr.toIntOrNull() ?: 10

                if (canUpload) {
                    val keepRemote = keepRemoteStr.toIntOrNull() ?: 5
                    activeUploadFile = File(outDir, zipName)
                    status = "开始上传 ${parts.size} 个分卷（当前分卷 ${chunkMb}MB，单并发）..."
                    appendLog(status)
                    UploadNotifier.showProgress(ctx, "ST 云端备份上传中", status, 0)

                    val outcome = withContext(Dispatchers.IO) {
                        GitHubApi.uploadBackupGroup(
                            repoUrl = repoUrl,
                            branch = branch,
                            token = token,
                            outDir = outDir,
                            baseName = zipName,
                            partNames = parts,
                            keepRemote = keepRemote,
                            onProgress = { msg ->
                                scope.launch(Dispatchers.Main) {
                                    status = msg
                                }
                            },
                            onProgressFraction = { frac ->
                                scope.launch(Dispatchers.Main) {
                                    if (!GitHubApi.isUploadAborted()) {
                                        uploadProgress = frac
                                        val pct = ((frac ?: 0f) * 100).toInt().coerceIn(0, 100)
                                        UploadNotifier.showProgress(ctx, "ST 云端备份上传中", status, pct)
                                    }
                                }
                            },
                            onProgressDetail = { info ->
                                scope.launch(Dispatchers.Main) {
                                    if (!GitHubApi.isUploadAborted()) {
                                        uploadProgressInfo = info
                                    }
                                }
                            }
                        )
                    }

                    if (outcome.hadRetry) {
                        appendLog("本次上传发生过重试，已成功完成")
                    }

                    withContext(Dispatchers.IO) {
                        cleanupLocal(normDir, keepLocal)
                    }
                    status = "✅ 打包并上传成功：$zipName（${parts.size} 个分卷）"
                    appendLog("上传成功: ${parts.joinToString(", ").take(200)}")
                    UploadNotifier.showDone(ctx, "ST 云端备份完成", "$zipName（${parts.size} 分卷）", isError = false)
                    remoteGroups = withContext(Dispatchers.IO) {
                        GitHubApi.listGroups(repoUrl, branch, token)
                    }

                } else {
                    withContext(Dispatchers.IO) {
                        cleanupLocal(normDir, keepLocal)
                    }
                    status = "✅ 本地备份成功：$zipName（单文件，不分卷）"
                    appendLog("本地备份成功: $zipName")
                    UploadNotifier.showDone(ctx, "ST 本地备份完成", zipName, isError = false)
                }

                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
            } catch (e: CancellationException) {
                runCatching { TermuxRunner.runBash(ctx, "pkill -f 'run_pack.sh|st_app_pack_tmp' >/dev/null 2>&1 || true") }
                UploadNotifier.cancel(ctx)
                if (cancelRequestedByDelete) {
                    val target = activeUploadFile
                    if (target != null) {
                        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                            val dir = target.parentFile
                            target.delete()
                            dir?.listFiles { f -> f.name.startsWith(target.name + ".part") || f.name == "${target.name}.upload.json" }
                                ?.forEach { it.delete() }
                        }
                        localFiles = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { listLocalBackups(target.parentFile?.absolutePath ?: normDir) }
                    }
                    status = "已取消任务并清理本地备份"
                    appendLog(status)
                } else {
                    status = "⏸ 已暂停任务（断点已保存，可随时续传）"
                    appendLog(status)
                }
            } catch (e: Exception) {
                UploadNotifier.showDone(ctx, "ST 云端备份失败", e.message?.take(80) ?: "上传失败", isError = true)
                showFailure(if (canUpload) "打包上传" else "本地备份", e)
            } finally {
                if (activeUploadJob == job) activeUploadJob = null
                activeUploadFile = null
                cancelRequestedByDelete = false
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
        activeUploadJob = job
    }

    fun testTermux() {
        if (busy || termuxTesting) return
        scope.launch {
            termuxTesting = true
            termuxTestMsg = "正在测试 Termux 调用..."
            refreshPermissions()
            try {
                if (!hasStoragePermission(ctx)) {
                    throw RuntimeException("未授予“所有文件访问权限”，无法写入测试文件。")
                }
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val done = File(outDir, "termux_test.txt")
                done.delete()
                val cmd = "echo TERMUX_OK \$(date '+%Y-%m-%d %H:%M:%S') > ${shellQuote(done.absolutePath)}"
                TermuxRunner.runBash(ctx, cmd)
                status = "正在测试 Termux 调用..."
                val ok = waitForFile(done, 15000L)
                if (ok) {
                    val t = withContext(Dispatchers.IO) { done.readText().trim() }
                    appendLog("Termux 测试成功: $t")
                    status = "✅ Termux 正常：$t"
                    termuxTestMsg = "✅ Termux 正常：$t"
                } else {
                    appendLog("Termux 测试超时")
                    alertError = "❌ Termux 无响应。\n请确认：\n1. Termux 已开启 allow-external-apps=true；\n2. 已授予本 App Termux 调用权限；\n3. Termux 没有被系统后台清理。"
                    status = "❌ Termux 无响应"
                    termuxTestMsg = "❌ Termux 无响应（请检查 allow-external-apps=true 与权限）"
                }
            } catch (e: Exception) {
                termuxTestMsg = "❌ 测试失败：${e.message?.take(120)}"
                showFailure("Termux 测试", e)
            } finally {
                termuxTesting = false
            }
        }
    }

    fun rollbackRemote(group: BackupGroup) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val restoreZip = File(outDir, "restore.zip")
                status = "正在下载云端备份 ${group.baseName}（自动合并分卷）..."
                appendLog("开始云端回滚: ${group.baseName}")
                withContext(Dispatchers.IO) {
                    GitHubApi.downloadGroup(repoUrl, branch, token, group, restoreZip)
                }

                val done = File(outDir, "restore_done.txt")
                done.delete()
                val restoreLog = File(outDir, "restore_run.log")
                restoreLog.delete()

                withContext(Dispatchers.IO) {
                    ScriptGen.writeRestoreScript(outDir, stDir.trim())
                }

                status = "分卷已合并，正在调用 Termux 回滚..."
                TermuxRunner.runScript(ctx, File(outDir, "run_restore.sh").absolutePath)

                val ok = waitForFile(done, 10 * 60 * 1000L)
                val msg = if (ok) {
                    withContext(Dispatchers.IO) { done.readText().trim() }
                } else {
                    val tail = withContext(Dispatchers.IO) {
                        if (restoreLog.exists()) restoreLog.readText().takeLast(500) else ""
                    }
                    "等待回滚超时: $tail"
                }

                if (msg.startsWith("RESTORE_OK")) {
                    status = "✅ 云端回滚完成，请停 ST 后重启 SillyTavern"
                } else {
                    throw RuntimeException(msg)
                }
                appendLog(msg)
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
            } catch (e: Exception) {
                showFailure("云端回滚", e)
            } finally {
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
    }

    fun rollbackLocal(file: File) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val outDir = file.parentFile ?: File(saveConfig())
                if (!outDir.exists()) outDir.mkdirs()
                val restoreZip = File(outDir, "restore.zip")
                withContext(Dispatchers.IO) {
                    file.inputStream().use { input ->
                        restoreZip.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                val done = File(outDir, "restore_done.txt")
                done.delete()
                val restoreLog = File(outDir, "restore_run.log")
                restoreLog.delete()
                withContext(Dispatchers.IO) {
                    ScriptGen.writeRestoreScript(outDir, stDir.trim())
                }
                status = "正在调用 Termux 本地回滚..."
                appendLog("开始本地回滚: ${file.name}")
                TermuxRunner.runScript(ctx, File(outDir, "run_restore.sh").absolutePath)
                val ok = waitForFile(done, 10 * 60 * 1000L)
                val msg = if (ok) {
                    withContext(Dispatchers.IO) { done.readText().trim() }
                } else {
                    val tail = withContext(Dispatchers.IO) {
                        if (restoreLog.exists()) restoreLog.readText().takeLast(500) else ""
                    }
                    "等待回滚超时: $tail"
                }
                if (msg.startsWith("RESTORE_OK")) {
                    status = "✅ 本地回滚完成，请停 ST 后重启 SillyTavern"
                } else {
                    throw RuntimeException(msg)
                }
                appendLog(msg)
            } catch (e: Exception) {
                showFailure("本地回滚", e)
            } finally {
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
    }

    fun uploadLocal(file: File) {
        if (busy) return
        if (!repoUrl.isNotBlank() || !token.isNotBlank()) {
            status = "请先在“配置”填写 GitHub 仓库和 Token"
            currentTab = TabPage.CONFIG
            showGithub = true
            alertError = "❌ 无法上传：还没有配置 GitHub 仓库地址或 Token。\n请先在“配置”页填写并保存。"
            return
        }
        GitHubApi.resetUploadAbort()
        cancelRequestedByDelete = false
        activeUploadFile = file
        lateinit var job: Job
        job = scope.launch {
            busy = true
            try {
                val outDir = file.parentFile ?: File(saveConfig())
                val parts = outDir.listFiles { f ->
                    f.isFile && f.name.startsWith(file.name + ".part")
                }?.sortedBy { it.name } ?: emptyList()

                val uploadFiles = if (parts.isNotEmpty()) parts else listOf(file)
                val uploadNames = uploadFiles.map { it.name }

                if (uploadFiles.any { it.length() > 95L * 1024 * 1024 }) {
                    throw RuntimeException(
                        "单个文件超过 95MB，GitHub Blob 接口会拒绝。\n请开启 GitHub 后重新打包自动分卷，再上传。"
                    )
                }

                status = "准备上传/续传 ${uploadNames.size} 个分卷（单并发）..."
                UploadNotifier.showProgress(ctx, "ST 云端备份上传中", status, 0)
                val keepRemote = keepRemoteStr.toIntOrNull() ?: 5

                val outcome = withContext(Dispatchers.IO) {
                    GitHubApi.uploadBackupGroup(
                        repoUrl = repoUrl,
                        branch = branch,
                        token = token,
                        outDir = outDir,
                        baseName = file.name,
                        partNames = uploadNames,
                        keepRemote = keepRemote,
                        onProgress = { msg ->
                            scope.launch(Dispatchers.Main) {
                                status = msg
                            }
                        },
                        onProgressFraction = { frac ->
                            scope.launch(Dispatchers.Main) {
                                if (!GitHubApi.isUploadAborted()) {
                                    uploadProgress = frac
                                    val pct = ((frac ?: 0f) * 100).toInt().coerceIn(0, 100)
                                    UploadNotifier.showProgress(ctx, "ST 云端备份上传中", status, pct)
                                }
                            }
                        },
                        onProgressDetail = { info ->
                            scope.launch(Dispatchers.Main) {
                                if (!GitHubApi.isUploadAborted()) {
                                    uploadProgressInfo = info
                                }
                            }
                        }
                    )
                }

                if (outcome.hadRetry) {
                    appendLog("本次上传发生过重试，已成功完成")
                }

                status = "✅ 本地上传/续传完成：${file.name}"
                appendLog("上传本地备份成功: ${uploadNames.joinToString(", ").take(200)}")
                UploadNotifier.showDone(ctx, "ST 云端备份完成", "${file.name} 上传成功", isError = false)
                remoteGroups = withContext(Dispatchers.IO) {
                    GitHubApi.listGroups(repoUrl, branch, token)
                }
                localFiles = withContext(Dispatchers.IO) {
                    listLocalBackups(normalizeBackupDir(backupDir))
                }
            } catch (e: CancellationException) {
                if (cancelRequestedByDelete) {
                    withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                        val dir = file.parentFile
                        file.delete()
                        dir?.listFiles { f -> f.name.startsWith(file.name + ".part") || f.name == "${file.name}.upload.json" }
                            ?.forEach { it.delete() }
                    }
                    status = "已取消上传并删除本地备份：${file.name}"
                    appendLog(status)
                    UploadNotifier.cancel(ctx)
                    localFiles = withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { listLocalBackups(normalizeBackupDir(backupDir)) }
                } else {
                    status = "⏸ 已暂停上传（断点已保存，可随时续传）"
                    appendLog(status)
                    UploadNotifier.cancel(ctx)
                }
            } catch (e: Exception) {
                UploadNotifier.showDone(ctx, "ST 云端备份失败", e.message?.take(80) ?: "上传失败", isError = true)
                showFailure("上传本地备份", e)
            } finally {
                if (activeUploadJob == job) activeUploadJob = null
                activeUploadFile = null
                cancelRequestedByDelete = false
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
        activeUploadJob = job
    }

    fun performDeleteGitCommit(commit: GitBackupCommit) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val done = File(outDir, "git_del_done.txt")
                done.delete()
                val errFile = File(outDir, "git_del_error.txt")
                errFile.delete()
                val logFile = File(outDir, "git_del.log")
                logFile.delete()

                withContext(Dispatchers.IO) {
                    ScriptGen.writeGitDeleteCommitScript(
                        outDir = outDir,
                        repoUrl = repoUrl.trim(),
                        branch = branch.trim().ifBlank { "main" },
                        token = token.trim(),
                        commitSha = commit.sha
                    )
                }

                status = "正在删除 Git 提交 ${commit.shortSha}..."
                appendLog(status)
                TermuxRunner.runScript(ctx, File(outDir, "run_git_delete.sh").absolutePath)

                val res = waitForPackResult(done, errFile, 5 * 60 * 1000L)
                if (res == "TIMEOUT") {
                    val tail = withContext(Dispatchers.IO) {
                        if (logFile.exists()) logFile.readText().takeLast(500) else ""
                    }
                    throw RuntimeException("等待删除 Git 提交超时：$tail")
                }
                if (res.startsWith("ERROR:")) {
                    throw RuntimeException(res.removePrefix("ERROR:").trim())
                }
                status = "✅ 已删除 Git 提交 ${commit.shortSha}"
                appendLog(status)
                gitCommits = withContext(Dispatchers.IO) {
                    runCatching { GitHubApi.listGitCommits(repoUrl, branch, token) }.getOrDefault(emptyList())
                }
            } catch (e: Exception) {
                showFailure("删除 Git 备份", e)
            } finally {
                busy = false
            }
        }
    }

    fun performDeleteRemote(group: BackupGroup) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                status = "正在删除云端备份 ${group.baseName}..."
                withContext(Dispatchers.IO) {
                    GitHubApi.deleteFilesBatch(
                        repoUrl = repoUrl,
                        branch = branch,
                        token = token,
                        fileNames = group.files.map { it.name }
                    )
                }
                status = "✅ 已删除云端备份 ${group.baseName}"
                appendLog("已删除云端备份: ${group.baseName}")
                remoteGroups = withContext(Dispatchers.IO) {
                    GitHubApi.listGroups(repoUrl, branch, token)
                }
            } catch (e: Exception) {
                showFailure("删除云端备份", e)
            } finally {
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
    }

    fun performDeleteLocal(file: File) {
        scope.launch {
            try {
                val outDir = file.parentFile ?: File(saveConfig())
                withContext(Dispatchers.IO) {
                    val ok = file.delete()
                    if (!ok && file.exists()) {
                        throw RuntimeException("无法删除文件：${file.absolutePath}\n请检查文件是否被占用或存储卡只读。")
                    }
                    outDir.listFiles { f -> f.name.startsWith(file.name + ".part") }?.forEach { it.delete() }
                }
                status = "已删除本地备份 ${file.name}"
                appendLog("已删除本地备份: ${file.name}")
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(outDir.absolutePath) }
            } catch (e: Exception) {
                showFailure("删除本地备份", e)
            }
        }
    }

    fun setSchedule() {
        if (busy) return
        scope.launch {
            busy = true
            try {
                refreshPermissions()
                if (!hasStoragePermission(ctx)) {
                    throw RuntimeException("未授予“所有文件访问权限”，无法设置定时备份。")
                }
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val minutes = (minutesStr.toIntOrNull() ?: 1440).coerceAtLeast(15)
                val keepRemote = keepRemoteStr.toIntOrNull() ?: 5
                val keepLocal = keepLocalStr.toIntOrNull() ?: 10

                withContext(Dispatchers.IO) {
                    ScriptGen.writeAutoScripts(
                        outDir = outDir,
                        stDir = stDir.trim(),
                        mode = mode,
                        repoUrl = repoUrl.trim(),
                        branch = branch.trim().ifBlank { "main" },
                        token = token.trim(),
                        keepRemote = keepRemote,
                        keepLocal = keepLocal,
                        useGitPush = useGitPush
                    )
                }

                val done = File(outDir, "schedule_done.txt")
                done.delete()
                val ms = minutes * 60L * 1000L
                val autoSrc = File(outDir, "run_auto.sh").absolutePath
                val jsSrc = File(outDir, "upload_clean.js").absolutePath
                val outDone = done.absolutePath

                val cmd = """
                    cp ${shellQuote(autoSrc)} "${'$'}HOME/.st_auto.sh"
                    cp ${shellQuote(jsSrc)} "${'$'}HOME/.st_auto_upload.js"
                    chmod 700 "${'$'}HOME/.st_auto.sh" "${'$'}HOME/.st_auto_upload.js"
                    rm -f ${shellQuote(autoSrc)} ${shellQuote(jsSrc)}
                    termux-job-scheduler --cancel --job-id 1001 >/dev/null 2>&1 || true
                    termux-job-scheduler -s "${'$'}HOME/.st_auto.sh" --job-id 1001 --period-ms $ms --network unmetered --battery-not-low --persisted
                    echo SCHEDULE_OK > ${shellQuote(outDone)}
                """.trimIndent()

                TermuxRunner.runBash(ctx, cmd)
                status = "正在设置每 $minutes 分钟定时备份..."
                val ok = waitForFile(done, 20000L)
                if (!ok) throw RuntimeException("设置定时任务超时。\n请确认 Termux 允许外部调用且后台未被杀死。")
                status = "✅ 已开启每 $minutes 分钟自动备份"
                appendLog(status)
            } catch (e: Exception) {
                showFailure("设置定时备份", e)
            } finally {
                uploadProgress = null
                uploadProgressInfo = null
                busy = false
            }
        }
    }

    fun cancelSchedule() {
        scope.launch {
            try {
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val done = File(outDir, "schedule_done.txt")
                done.delete()
                val outDone = done.absolutePath
                val cmd = """
                    termux-job-scheduler --cancel --job-id 1001 >/dev/null 2>&1 || true
                    rm -f "${'$'}HOME/.st_auto.sh" "${'$'}HOME/.st_auto_upload.js"
                    echo UNSCHEDULE_OK > ${shellQuote(outDone)}
                """.trimIndent()
                TermuxRunner.runBash(ctx, cmd)
                status = "正在取消定时任务..."
                val ok = waitForFile(done, 15000L)
                if (!ok) throw RuntimeException("取消定时超时，请检查 Termux 是否正常。")
                status = "✅ 已取消定时备份"
                appendLog(status)
            } catch (e: Exception) {
                showFailure("取消定时备份", e)
            }
        }
    }

    LaunchedEffect(Unit) {
        val norm = normalizeBackupDir(backupDir)
        if (norm != backupDir) backupDir = norm
        localFiles = withContext(Dispatchers.IO) { listLocalBackups(norm) }
        if (repoUrl.isNotBlank() && token.isNotBlank()) {
            refreshLists()
        }
    }

    // 失败原因弹窗
    alertError?.let { msg ->
        AlertDialog(
            onDismissRequest = { alertError = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("操作失败", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) },
            text = { Text(msg, fontSize = 13.sp, lineHeight = 19.sp) },
            confirmButton = {
                TextButton(onClick = { alertError = null }) { Text("知道了") }
            }
        )
    }

    // 删除确认：本地
    pendingDeleteLocal?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLocal = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("确认删除本地备份？") },
            text = { Text("将永久删除本地文件：\n${target.name}\n\n此操作不可恢复，确定要继续吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteLocal = null
                        performDeleteLocal(target)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteLocal = null }) { Text("取消") }
            }
        )
    }

    // 删除确认：Git 提交
    pendingDeleteGitCommit?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGitCommit = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("确认删除此 Git 提交？") },
            text = { Text("将从 GitHub 仓库历史中移除：\n${target.message}\n（${target.shortSha} · ${target.date}）\n\n此操作会改写远端分支历史，确定要继续吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteGitCommit = null
                        performDeleteGitCommit(target)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGitCommit = null }) { Text("取消") }
            }
        )
    }

    // 删除确认：云端
    pendingDeleteRemote?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRemote = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("确认删除云端备份？") },
            text = { Text("将从 GitHub 删除：\n${target.baseName}\n（共 ${target.files.size} 个文件）\n\n此操作不可恢复，确定要继续吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteRemote = null
                        performDeleteRemote(target)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRemote = null }) { Text("取消") }
            }
        )
    }

    val navBg = if (isDark) Color(0xFF12151D) else Color(0xFFF2ECE0)
    val capsuleBg = if (isDark) BlueCapsuleDark else BlueCapsuleLight
    val unselectedColor = if (isDark) GrayUnselectedDark else GrayUnselectedLight

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = navBg,
                tonalElevation = 0.dp
            ) {
                TabPage.values().forEach { tab ->
                    val selected = currentTab == tab
                    val itemColor = if (selected) PrimaryBlue else unselectedColor
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = tab },
                        icon = {
                            TabVectorIcon(tab = tab, color = itemColor, bgColor = navBg)
                        },
                        label = {
                            Text(
                                text = tab.title,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PrimaryBlue,
                            selectedTextColor = PrimaryBlue,
                            indicatorColor = capsuleBg,
                            unselectedIconColor = unselectedColor,
                            unselectedTextColor = unselectedColor
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 顶部标题栏 + 日夜切换
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when (currentTab) {
                            TabPage.CONFIG -> "⚙️ 配置"
                            TabPage.BACKUPS -> "📦 备份"
                            TabPage.SETTINGS -> "🛠 设置"
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (githubConfigured) "本地 + GitHub 云端模式" else "仅本地模式（未配 GitHub）",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.clickable { onToggleTheme() }
                ) {
                    Text(
                        text = if (isDark) "☀️ 日间" else "🌙 夜间",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                BadgeChip(if (hasStoragePerm) "文件 ✓" else "文件 ✗", hasStoragePerm)
                Spacer(Modifier.width(4.dp))
                BadgeChip(if (hasTermuxPerm) "Termux ✓" else "Termux ✗", hasTermuxPerm)
            }

            // 内容区
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (currentTab) {
                    TabPage.CONFIG -> ConfigTab(
                        ctx = ctx,
                        stDir = stDir,
                        onStDirChange = { stDir = it },
                        backupDir = backupDir,
                        onBackupDirChange = { backupDir = it },
                        repoUrl = repoUrl,
                        onRepoUrlChange = { repoUrl = it },
                        branch = branch,
                        onBranchChange = { branch = it },
                        token = token,
                        onTokenChange = { token = it },
                        hasStoragePerm = hasStoragePerm,
                        hasTermuxPerm = hasTermuxPerm,
                        busy = busy,
                        showGithub = showGithub,
                        onToggleGithub = { showGithub = !showGithub },
                        showTutorial = showTutorial,
                        onToggleTutorial = { showTutorial = !showTutorial },
                        onSave = { saveConfig() },
                        onTestTermux = { testTermux() },
                        termuxTestMsg = termuxTestMsg,
                        termuxTesting = termuxTesting,
                        onRefreshPerm = { refreshPermissions() },
                        onRequestStorage = { requestStoragePermission(ctx) },
                        onRequestTermux = { requestTermuxPermission(ctx) }
                    )

                    TabPage.BACKUPS -> BackupsTab(
                        busy = busy,
                        canPauseUpload = activeUploadJob != null,
                        status = status,
                        uploadProgress = uploadProgress,
                        uploadProgressInfo = uploadProgressInfo,
                        githubConfigured = githubConfigured,
                        useGitPush = useGitPush,
                        backupDirLabel = normalizeBackupDir(backupDir),
                        localFiles = localFiles,
                        remoteGroups = remoteGroups,
                        gitCommits = gitCommits,
                        onBackup = { doBackup(forceLocalOnly = false) },
                        onLocalBackup = { doBackup(forceLocalOnly = true) },
                        onGitPush = { doGitPush() },
                        onGitRollback = { rollbackGit(null) },
                        onGitRollbackCommit = { rollbackGit(it) },
                        onPauseUpload = {
                            cancelRequestedByDelete = false
                            GitHubApi.cancelActiveUploads()
                            activeUploadJob?.cancel()
                            UploadNotifier.cancel(ctx)
                        },
                        onCancelDeleteUpload = {
                            cancelRequestedByDelete = true
                            GitHubApi.cancelActiveUploads()
                            activeUploadJob?.cancel()
                            UploadNotifier.cancel(ctx)
                        },
                        onRefresh = { refreshLists() },
                        onGoConfig = { currentTab = TabPage.CONFIG },
                        onRollbackLocal = { rollbackLocal(it) },
                        onUploadLocal = { uploadLocal(it) },
                        onDeleteLocal = { pendingDeleteLocal = it },
                        onRollbackRemote = { rollbackRemote(it) },
                        onDeleteRemote = { pendingDeleteRemote = it },
                        onDeleteGitCommit = { pendingDeleteGitCommit = it }
                    )

                    TabPage.SETTINGS -> SettingsTab(
                        mode = mode,
                        onModeChange = { mode = it },
                        useGitPush = useGitPush,
                        onUseGitPushChange = { useGitPush = it },
                        keepLocalStr = keepLocalStr,
                        onKeepLocalChange = { keepLocalStr = it },
                        keepRemoteStr = keepRemoteStr,
                        onKeepRemoteChange = { keepRemoteStr = it },
                        minutesStr = minutesStr,
                        onMinutesChange = { minutesStr = it.filter { ch -> ch.isDigit() } },
                        busy = busy,
                        logs = logs,
                        onSave = { saveConfig() },
                        onSetSchedule = { setSchedule() },
                        onCancelSchedule = { cancelSchedule() },
                        onClearLogs = {
                            logs = emptyList()
                            LogStore.save(ctx, emptyList())
                            status = "日志已清空"
                        }
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun ConfigTab(
    ctx: Context,
    stDir: String,
    onStDirChange: (String) -> Unit,
    backupDir: String,
    onBackupDirChange: (String) -> Unit,
    repoUrl: String,
    onRepoUrlChange: (String) -> Unit,
    branch: String,
    onBranchChange: (String) -> Unit,
    token: String,
    onTokenChange: (String) -> Unit,
    hasStoragePerm: Boolean,
    hasTermuxPerm: Boolean,
    busy: Boolean,
    showGithub: Boolean,
    onToggleGithub: () -> Unit,
    showTutorial: Boolean,
    onToggleTutorial: () -> Unit,
    onSave: () -> Unit,
    onTestTermux: () -> Unit,
    termuxTestMsg: String?,
    termuxTesting: Boolean,
    onRefreshPerm: () -> Unit,
    onRequestStorage: () -> Unit,
    onRequestTermux: () -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant

    if (!hasStoragePerm || !hasTermuxPerm) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f))
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("⚠️ 需要先完成权限设置", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                if (!hasStoragePerm) {
                    Text("未授予“所有文件访问权限”，无法读写本地备份目录。", fontSize = 13.sp, color = onSurface)
                    Button(onClick = onRequestStorage, shape = RoundedCornerShape(10.dp)) { Text("授予文件权限") }
                }
                if (!hasTermuxPerm) {
                    Text("未授予 Termux 调用权限，无法自动打包与回滚。", fontSize = 13.sp, color = onSurface)
                    OutlinedButton(onClick = onRequestTermux, shape = RoundedCornerShape(10.dp)) { Text("授予 Termux 调用权限") }
                }
                TextButton(onClick = onRefreshPerm) { Text("刷新权限状态") }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("📁 基础路径配置", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface)
            OutlinedTextField(
                value = stDir,
                onValueChange = onStDirChange,
                label = { Text("Termux 内 SillyTavern 根目录") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
            OutlinedTextField(
                value = backupDir,
                onValueChange = onBackupDirChange,
                label = { Text("自定义本地存档目录") },
                placeholder = { Text("/storage/emulated/0/Download/STBackup") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
            Text("支持 /storage/emulated/0/xxx 或 Download/xxx 等共享目录。", fontSize = 11.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSave,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("保存配置") }
                OutlinedButton(
                    onClick = onTestTermux,
                    enabled = !busy && !termuxTesting,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text(if (termuxTesting) "测试中..." else "测试 Termux") }
            }
            if (!termuxTestMsg.isNullOrBlank()) {
                Text(
                    termuxTestMsg,
                    fontSize = 12.sp,
                    color = if (termuxTestMsg.startsWith("✅")) PrimaryBlue else MaterialTheme.colorScheme.error
                )
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleGithub() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("☁️ GitHub 云备份配置", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                Text(if (showGithub) "收起 ▲" else "展开 ▼", fontSize = 12.sp, color = PrimaryBlue)
            }
            if (showGithub) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repoUrl,
                        onValueChange = onRepoUrlChange,
                        label = { Text("仓库地址（https://github.com/用户名/仓库名）") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = branch,
                        onValueChange = onBranchChange,
                        label = { Text("分支") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                    var showToken by remember { mutableStateOf(false) }
                    OutlinedTextField(
                        value = token,
                        onValueChange = onTokenChange,
                        label = { Text("GitHub Token（Contents 读写权限）") },
                        visualTransformation = if (showToken) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            TextButton(onClick = { showToken = !showToken }) {
                                Text(if (showToken) "隐藏" else "显示", fontSize = 12.sp)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                    var testMsg by remember { mutableStateOf<String?>(null) }
                    var testing by remember { mutableStateOf(false) }
                    val testScope = rememberCoroutineScope()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSave()
                                android.widget.Toast.makeText(ctx, "全部配置已保存", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            enabled = !busy && !testing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("保存全部配置") }
                        OutlinedButton(
                            onClick = {
                                onSave()
                                testing = true
                                testMsg = "正在验证 Token 与仓库..."
                                testScope.launch {
                                    testMsg = withContext(Dispatchers.IO) {
                                        runCatching {
                                            GitHubApi.testConnection(repoUrl, token)
                                        }.getOrElse { e ->
                                            "❌ 验证失败: ${e.message?.take(120)}"
                                        }
                                    }
                                    testing = false
                                }
                            },
                            enabled = !busy && !testing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text(if (testing) "验证中..." else "验证 Token") }
                    }
                    if (!testMsg.isNullOrBlank()) {
                        Text(
                            testMsg!!,
                            fontSize = 12.sp,
                            color = if (testMsg!!.startsWith("✅")) PrimaryBlue else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleTutorial() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📖 文字教程与备份内容说明", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                Text(if (showTutorial) "收起 ▲" else "展开 ▼", fontSize = 12.sp, color = PrimaryBlue)
            }
            if (showTutorial) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TutorialSectionCard(
                        title = "第 1 步：Termux 准备工作（首次使用必做）",
                        items = listOf(
                            "安装必要工具：打开 Termux，复制粘贴这一行命令并回车：\npkg update && pkg install -y zip unzip rsync git\n（中途若提示 [Y/n]，输入 y 回车即可）",
                            "开启外部调用：继续在 Termux 中运行这一行命令：\necho \"allow-external-apps=true\" >> ~/.termux/termux.properties && termux-reload-settings",
                            "授予手机权限：回到本页顶部，确保“文件 ✓”和“Termux ✓”都是蓝色已授权状态。",
                            "核对路径并测试：检查“SillyTavern 根目录”是否正确（默认在 Termux 的 ~/SillyTavern），然后点“测试 Termux”，按钮下方出现 ✅ Termux 正常 即代表打通。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 2 步：配置 GitHub 云端仓库与 Token（仅本地备份可跳过）",
                        items = listOf(
                            "新建私有仓库：登录 GitHub → 右上角 + 号 → New repository → 建议选择 Private（私有），防止聊天记录公开。创建后把仓库网址（https://github.com/用户名/仓库名）填入上方“仓库地址”，分支默认 main。",
                            "生成 Token（云端通行证）：GitHub 头像 → Settings → 最底部 Developer settings → Personal access tokens → Tokens (classic) → Generate new token (classic) → 勾选 repo 权限 → 生成后立刻完整复制（ghp_ 开头，离开页面就看不到了）。",
                            "填写并验证：把 Token 粘贴到上方输入框（可点“显示”核对），先点“保存全部配置”，再点“验证 Token”，看到 ✅ Token 有效且“写入权限: 有”即可。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 3 步：选择打包模式（在“设置”页调整并保存）",
                        items = listOf(
                            "核心聊天：只保留聊天记录、角色卡、世界书、预设与 config.yaml；跳过背景图、用户图片、插件和音视频，体积最小、同步最快。",
                            "精简（推荐）：保留聊天、角色卡、世界书、预设、美化主题与插件；仅跳过音视频、附件与向量缓存。",
                            "完整：包含所有媒体附件与数据。所有模式都会自动排除 secrets*.json（API 密钥）与临时缓存，保护隐私安全。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 4 步：开始备份、暂停/取消与云端方式说明",
                        items = listOf(
                            "Termux Git 增量（推荐）：首次推送后，以后每次只上传改动过的文件（通常几秒完成），记录会显示在“云端 Git 增量备份”列表里。",
                            "分卷 ZIP 上传：先打包成 .zip，超过 30MB 自动切分上传，实时显示当前分卷进度、总体进度与网速，支持断点续传。",
                            "随时控制与纯本地备份：同步/上传时可随时点“⏸ 暂停上传”保存断点，或“🗑 取消并删除”立刻中止并清理临时文件；若只想存手机本地不传云端，直接点“📦 仅本地打包备份（不上传）”。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 5 步：回滚恢复与定时自动备份",
                        items = listOf(
                            "安全回滚：先在Termux里Ctrl+C停掉酒馆，回到APP，在“备份”页展开对应列表，点“回滚”或“回滚到此版本”即可还原。还原前会自动备份一份 st_pre_restore_*.zip 防止出错，且会自动保留你现有的 secrets*.json 密钥；完成后重启 SillyTavern 即可生效。",
                            "定时备份准备工作（不用定时可跳过）：\n① 手机需要额外安装一个叫 Termux:API 的配套 App（注意：必须和你的 Termux 从同一个渠道下载，比如都在 F-Droid 或都在 GitHub 下载，否则签名不一致会调用失败）；\n② 在 Termux 里运行：pkg install -y termux-api\n③ 如果定时备份选择“分卷 ZIP 上传”（默认 Git 增量不用），还需要运行：pkg install -y nodejs",
                            "开启定时：在“设置”页设置间隔分钟数（最小 15 分钟）并点“开启定时”，后台会按你当前选的模式和云端方式自动执行。",
                            "防杀后台提醒：请在手机系统设置中，将 Termux、Termux:API 和本 App 的电池优化设为“无限制 / 允许后台运行”，否则手机锁屏久了可能无法触发定时任务。"
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun TutorialSectionCard(title: String, items: List<String>) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = PrimaryBlue)
            items.forEach { line ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("•", fontSize = 12.sp, color = PrimaryBlue)
                    Text(
                        text = line,
                        fontSize = 12.sp,
                        color = onSurface.copy(alpha = 0.92f),
                        lineHeight = 17.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (items.isEmpty()) {
                Text("暂无内容", fontSize = 12.sp, color = variant)
            }
        }
    }
}

@Composable
fun BackupsTab(
    busy: Boolean,
    canPauseUpload: Boolean,
    status: String,
    uploadProgress: Float?,
    uploadProgressInfo: UploadProgressInfo?,
    githubConfigured: Boolean,
    useGitPush: Boolean,
    backupDirLabel: String,
    localFiles: List<File>,
    remoteGroups: List<BackupGroup>,
    gitCommits: List<GitBackupCommit>,
    onBackup: () -> Unit,
    onLocalBackup: () -> Unit,
    onGitPush: () -> Unit,
    onGitRollback: () -> Unit,
    onGitRollbackCommit: (String) -> Unit,
    onPauseUpload: () -> Unit,
    onCancelDeleteUpload: () -> Unit,
    onRefresh: () -> Unit,
    onGoConfig: () -> Unit,
    onRollbackLocal: (File) -> Unit,
    onUploadLocal: (File) -> Unit,
    onDeleteLocal: (File) -> Unit,
    onRollbackRemote: (BackupGroup) -> Unit,
    onDeleteRemote: (BackupGroup) -> Unit,
    onDeleteGitCommit: (GitBackupCommit) -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(PrimaryBlueDeep, PrimaryBlue)
                        )
                    )
                    .clickable(enabled = !busy) { onBackup() }
                    .padding(vertical = 15.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = if (busy) "处理中..."
                        else if (githubConfigured && useGitPush) "⚡ 立即 Git 增量同步到云端"
                        else if (githubConfigured) "🚀 立即打包并上传"
                        else "🚀 立即本地备份",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            }

            if (githubConfigured) {
                OutlinedButton(
                    onClick = onLocalBackup,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("📦 仅本地打包备份（不上传）") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("刷新列表") }
                OutlinedButton(
                    onClick = onGoConfig,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("配置仓库") }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        "状态：$status",
                        fontSize = 13.sp,
                        color = onSurface
                    )
                    if (uploadProgressInfo != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${uploadProgressInfo.partLabel}${if (uploadProgressInfo.speedText.isNotEmpty()) " · ${uploadProgressInfo.speedText}" else ""}",
                            fontSize = 11.sp,
                            color = onSurface
                        )
                        Spacer(Modifier.height(3.dp))
                        LinearProgressIndicator(
                            progress = uploadProgressInfo.partFraction.coerceIn(0f, 1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = PrimaryBlue,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            uploadProgressInfo.totalLabel,
                            fontSize = 11.sp,
                            color = onSurface
                        )
                        Spacer(Modifier.height(3.dp))
                        LinearProgressIndicator(
                            progress = uploadProgressInfo.totalFraction.coerceIn(0f, 1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = PrimaryBlueDeep,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                    } else if (uploadProgress != null) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = uploadProgress.coerceIn(0f, 1f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = PrimaryBlue,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                    }
                    if (busy && canPauseUpload) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onPauseUpload,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 6.dp)
                            ) { Text("⏸ 暂停上传", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = onCancelDeleteUpload,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 6.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) { Text("🗑 取消并删除", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }

    var showLocal by remember { mutableStateOf(false) }
    var showGitRemote by remember { mutableStateOf(false) }
    var showZipRemote by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLocal = !showLocal },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📱 本地备份（${localFiles.size} 份）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                Text(if (showLocal) "收起 ▲" else "展开 ▼", fontSize = 12.sp, color = PrimaryBlue)
            }
            if (showLocal) {
                Text("目录：$backupDirLabel（本地保存不分卷）", fontSize = 11.sp, color = variant)
                if (localFiles.isEmpty()) {
                    Text("目录下暂无本地备份，点上方按钮立即备份。", fontSize = 13.sp, color = variant)
                } else {
                    localFiles.forEach { file ->
                        val progress = uploadProgressLabel(file)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(file.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(String.format(Locale.US, "%.2f MB", file.length() / 1024.0 / 1024.0), fontSize = 12.sp, color = variant)
                                if (progress != null) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        progress,
                                        fontSize = 11.sp,
                                        color = if (progress.startsWith("待")) PrimaryBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { onRollbackLocal(file) },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) { Text("回滚", fontSize = 12.sp) }
                                    OutlinedButton(
                                        onClick = { onUploadLocal(file) },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            if (progress?.startsWith("待") == true) "续传" else "上传",
                                            fontSize = 12.sp
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onDeleteLocal(file) },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                    ) { Text("删除", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showGitRemote = !showGitRemote },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⚡ 云端 Git 增量备份（${gitCommits.size} 条）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                Text(if (showGitRemote) "收起 ▲" else "展开 ▼", fontSize = 12.sp, color = PrimaryBlue)
            }
            if (showGitRemote) {
                if (!githubConfigured) {
                    Text("未配置 GitHub，到“配置”填写仓库和 Token 后即可使用 Git 增量备份。", fontSize = 13.sp, color = variant)
                } else {
                    if (useGitPush) {
                        Surface(
                            color = PrimaryBlue.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("⚡ Termux Git 增量同步（st_snapshot/）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = PrimaryBlue)
                                Text("首次推送后，每次仅上传改动文件（需 Termux 已安装 git）。", fontSize = 11.sp, color = variant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onGitPush,
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(vertical = 8.dp)
                                    ) { Text("⚡ Git 增量推送", fontSize = 12.sp) }
                                    OutlinedButton(
                                        onClick = onGitRollback,
                                        enabled = !busy,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(vertical = 8.dp)
                                    ) { Text("⏪ Git 回滚最新", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    if (gitCommits.isEmpty()) {
                        Text("暂无 Git 增量提交记录，或点“刷新列表”。", fontSize = 13.sp, color = variant)
                    } else {
                        gitCommits.forEach { c ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(c.message, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${c.shortSha} · ${c.date}", fontSize = 12.sp, color = variant)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            onClick = { onGitRollbackCommit(c.sha) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) { Text("回滚到此版本", fontSize = 12.sp) }
                                        OutlinedButton(
                                            onClick = { onDeleteGitCommit(c) },
                                            enabled = !busy,
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                        ) { Text("删除", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showZipRemote = !showZipRemote },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("☁️ 云端分卷 ZIP 备份（${remoteGroups.size} 组）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                Text(if (showZipRemote) "收起 ▲" else "展开 ▼", fontSize = 12.sp, color = PrimaryBlue)
            }
            if (showZipRemote) {
                Text("仅显示仓库 backups/*.zip；点“回滚”会自动下载所有分卷并合并还原。", fontSize = 11.sp, color = variant)
                if (!githubConfigured) {
                    Text("未配置 GitHub，当前为仅本地模式。到“配置”填写仓库和 Token 后即可查看。", fontSize = 13.sp, color = variant)
                } else if (remoteGroups.isEmpty()) {
                    Text("暂无分卷 ZIP 云端备份，或点“刷新列表”。", fontSize = 13.sp, color = variant)
                } else {
                    remoteGroups.forEach { group ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(group.baseName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    String.format(Locale.US, "%.2f MB", group.totalSize / 1024.0 / 1024.0) +
                                            " · ${group.files.size} 个文件" + if (group.isParts) "（分卷）" else "",
                                    fontSize = 12.sp, color = variant
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(
                                        onClick = { onRollbackRemote(group) },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) { Text("回滚", fontSize = 12.sp) }
                                    OutlinedButton(
                                        onClick = { onDeleteRemote(group) },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                    ) { Text("删除", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsTab(
    mode: String,
    onModeChange: (String) -> Unit,
    useGitPush: Boolean,
    onUseGitPushChange: (Boolean) -> Unit,
    keepLocalStr: String,
    onKeepLocalChange: (String) -> Unit,
    keepRemoteStr: String,
    onKeepRemoteChange: (String) -> Unit,
    minutesStr: String,
    onMinutesChange: (String) -> Unit,
    busy: Boolean,
    logs: List<String>,
    onSave: () -> Unit,
    onSetSchedule: () -> Unit,
    onCancelSchedule: () -> Unit,
    onClearLogs: () -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("⏰ 定时自动备份（精确到分钟）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface)
            OutlinedTextField(
                value = minutesStr,
                onValueChange = onMinutesChange,
                label = { Text("间隔分钟数（最小15分钟）") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PresetChip("15分") { onMinutesChange("15") }
                PresetChip("30分") { onMinutesChange("30") }
                PresetChip("1小时") { onMinutesChange("60") }
                PresetChip("6小时") { onMinutesChange("360") }
                PresetChip("24小时") { onMinutesChange("1440") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSetSchedule,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("开启定时") }
                OutlinedButton(
                    onClick = onCancelSchedule,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("取消定时") }
            }
            Text("未配 GitHub 时，定时只做本地单文件备份；配了 GitHub 会自动分卷上传。", fontSize = 11.sp, color = variant)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("🧩 打包与保留策略", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface)
            Text("打包模式", fontSize = 13.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ModeChip("核心聊天", mode == "core") { onModeChange("core") }
                ModeChip("精简（推荐）", mode == "slim") { onModeChange("slim") }
                ModeChip("完整", mode == "full") { onModeChange("full") }
            }
            Text(
                when (mode) {
                    "core" -> "仅保留聊天记录、角色卡、世界书、预设与 config.yaml；跳过大图/背景/插件/音视频，体积最小。"
                    "slim" -> "跳过音视频、附件、向量缓存；保留聊天、预设、世界书、美化、柏宝书摘要记忆。"
                    else -> "包含媒体附件；本地保存仍为单文件，云端上传时超30MB自动分卷。"
                },
                fontSize = 11.sp,
                color = variant
            )
            Text("云端上传方式", fontSize = 13.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("Termux Git 增量（推荐）", useGitPush) { onUseGitPushChange(true) }
                ModeChip("分卷 ZIP 上传", !useGitPush) { onUseGitPushChange(false) }
            }
            Text(
                if (useGitPush) "通过 Termux 执行 git commit & push，每次仅传变动文件，适合大体积仓库。"
                else "打包为 zip 后按 30MB 分卷通过 GitHub API 上传。",
                fontSize = 11.sp,
                color = variant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = keepLocalStr,
                    onValueChange = onKeepLocalChange,
                    label = { Text("本地保留份数") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = keepRemoteStr,
                    onValueChange = onKeepRemoteChange,
                    label = { Text("云端保留组数") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
            var settingsSavedMsg by remember { mutableStateOf<String?>(null) }
            val settingsCtx = LocalContext.current
            Button(
                onClick = {
                    onSave()
                    settingsSavedMsg = "✅ 设置已保存成功"
                    android.widget.Toast.makeText(settingsCtx, "设置已保存成功", android.widget.Toast.LENGTH_SHORT).show()
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("保存设置") }
            if (!settingsSavedMsg.isNullOrBlank()) {
                Text(settingsSavedMsg!!, fontSize = 12.sp, color = PrimaryBlue)
            }
        }
    }

    var showLogs by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLogs = !showLogs },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📋 运行日志（${logs.size}/100）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                Text(if (showLogs) "收起 ▲" else "展开 ▼", fontSize = 12.sp, color = PrimaryBlue)
            }
            if (showLogs) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("仅保留最近 100 条日志。", fontSize = 11.sp, color = variant, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClearLogs, contentPadding = PaddingValues(0.dp)) {
                        Text("清空", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (logs.isEmpty()) {
                        Text("暂无日志。", modifier = Modifier.padding(10.dp), fontSize = 12.sp, color = variant)
                    } else {
                        Text(
                            logs.joinToString("\n"),
                            modifier = Modifier.padding(10.dp),
                            fontSize = 11.sp,
                            color = onSurface,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BadgeChip(text: String, ok: Boolean) {
    val bg = if (ok) PrimaryBlue.copy(alpha = 0.18f) else MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
    val fg = if (ok) PrimaryBlue else MaterialTheme.colorScheme.error
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
    }
}

@Composable
fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) PrimaryBlue else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.clickable { onClick() }) {
        Text(text, color = fg, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

@Composable
fun PresetChip(text: String, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp), modifier = Modifier.clickable { onClick() }) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
    }
}

/* ---------------- 日志存储（最多100条） ---------------- */

object LogStore {
    private const val FILE_NAME = "st_app_logs.txt"
    private const val MAX_LOGS = 100

    fun load(ctx: Context): List<String> {
        return try {
            val f = File(ctx.filesDir, FILE_NAME)
            if (!f.exists()) emptyList()
            else f.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.take(MAX_LOGS)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, logs: List<String>) {
        try {
            val f = File(ctx.filesDir, FILE_NAME)
            f.writeText(logs.take(MAX_LOGS).joinToString("\n"), Charsets.UTF_8)
        } catch (_: Exception) {}
    }
}

/* ---------------- 错误原因分类 ---------------- */

fun friendlyErrorMessage(e: Throwable, action: String): String {
    val raw = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    val low = raw.lowercase(Locale.getDefault())

    return when {
        low.contains("no space left") || low.contains("enospc") || low.contains("disk full") || low.contains("存储空间不足") ->
            "❌ ${action}失败：手机存储空间不足或写入失败。\n请清理空间，或在“配置”里换一个可用目录。\n\n详情：$raw"

        e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.net.ConnectException ||
                low.contains("unable to resolve host") || low.contains("failed to connect") || low.contains("timeout") || low.contains("network") ->
            "❌ ${action}失败：网络连接失败或超时。\n" +
                    "请检查 Wi-Fi/流量、代理或 VPN 是否影响访问 GitHub。\n" +
                    "若本地已有分卷，可直接点该本地备份的“续传/上传”从失败分卷重试。\n\n详情：$raw"

        low.contains("401") || low.contains("bad credentials") || low.contains("requires authentication") ->
            "❌ ${action}失败：GitHub Token 无效或已过期。\n请重新生成 Token，确认复制完整且有 repo / Contents 读写权限。\n\n详情：$raw"

        low.contains("rule did not run because of a timeout") ->
            "❌ ${action}失败：GitHub 服务端处理超时（403 timeout）。\n" +
                    "这不是 Token 权限问题。请直接点该本地备份的“续传/上传”重试失败分卷；下次打包会自动调小分卷。\n\n详情：$raw"

        low.contains("503") || low.contains("upstream connect error") || low.contains("connection termination") ->
            "❌ ${action}失败：GitHub 上游连接中断（503）。\n" +
                    "通常是网络波动或单次请求耗时过长。本地分卷和进度已保存，可点“续传/上传”从失败分卷重试。\n\n详情：$raw"

        low.contains("403") || low.contains("forbidden") || low.contains("rate limit") ->
            "❌ ${action}失败：GitHub 拒绝访问（403）或触发限流。\n请确认 Token 权限、仓库是否为私有，以及稍后再试。\n\n详情：$raw"

        low.contains("404") || low.contains("not found") ->
            "❌ ${action}失败：GitHub 仓库或分支不存在（404）。\n请检查仓库地址、分支名，以及 Token 是否有权访问该私有仓库。\n\n详情：$raw"

        low.contains("413") || low.contains("too large") || low.contains("422") || low.contains("payload") ->
            "❌ ${action}失败：文件过大或内容被 GitHub 拒绝。\n请用精简模式，或开启 GitHub 重新打包自动分卷后再上传。\n\n详情：$raw"

        low.contains("无法调用 termux") ->
            "❌ ${action}失败：无法调用 Termux。\n请确认 Termux 已设置 allow-external-apps=true，并授予本 App Termux 调用权限。\n\n详情：$raw"

        low.contains("等待回滚超时") || low.contains("等待 termux") || low.contains("超时") ->
            "❌ ${action}失败：等待 Termux 执行超时。\n可能 Termux 被后台清理、脚本报错或存储卡无权限。\n\n详情：$raw"

        low.contains("压缩包校验失败") || low.contains("缺少 restore.zip") ->
            "❌ ${action}失败：备份压缩包不完整或损坏。\n如果云端分卷，请确认所有分卷都已完整下载。\n\n详情：$raw"

        low.contains("无法创建本地存档目录") || low.contains("无法删除文件") ->
            "❌ ${action}失败：本地目录/文件读写失败。\n请检查路径是否正确、所有文件访问权限是否已授予、存储卡是否可用。\n\n详情：$raw"

        else ->
            "❌ ${action}失败：\n$raw"
    }
}

/* ---------------- 内置教程文本 ---------------- */

val TUTORIAL_TEXT = """
【一、Termux 前置操作（只需做一次，重装 Termux 才重做）】
1. 打开 Termux，执行：
   termux-setup-storage
   弹窗点允许，让 Termux 读写手机共享存储。
2. 开启外部 App 调用：
   mkdir -p ~/.termux
   grep -q "allow-external-apps=true" ~/.termux/termux.properties 2>/dev/null || echo "allow-external-apps=true" >> ~/.termux/termux.properties
   termux-reload-settings
3. 安装打包依赖：
   pkg install -y rsync zip unzip
4. 系统设置里给 Termux 关闭电池优化、允许后台运行/自启动；可在通知栏点 Acquire wakelock。

【二、GitHub 私有仓库教程（可选，仅本地备份可跳过）】
1. 登录 GitHub → 右上角 + → New repository，仓库名如 st-backup，选 Private。
2. 复制 HTTPS 地址：https://github.com/你的用户名/st-backup
3. 头像 → Settings → Developer settings → Personal access tokens：
   - Classic Token：勾选 repo；
   - Fine-grained Token：选该仓库，Permissions → Contents 设为 Read and write。
4. 生成后立刻复制 ghp_... 或 github_pat_...，填到本 App 的 Token 栏。

【三、App 使用流程与日/夜切换】
1. 首次打开授予「所有文件访问权限」和「Termux 调用权限」。
2. 右上角可点「☀️ 日间 / 🌙 夜间」切换界面：日间米白，夜间深色，自动保存。
3. 在“配置”页填写 ST 根目录、自定义本地存档目录、GitHub 仓库/分支/Token，点保存，再点“测试 Termux”。
4. 到“备份”页点“立即打包”：
   - 未配 GitHub：只做本地单文件 zip 备份，不分卷；
   - 配了 GitHub：自动打包并上传，单包超过约30MB时会自动拆分分卷上传。
5. 如果备份/上传/回滚失败，会直接弹窗显示原因（如空间不足、断网、Token 无效、仓库 404、Termux 无响应等）。

【四、云端分卷与回滚原理（重点）】
1. 本地保存永不分卷：无论多大，都直接生成一个完整 st_backup_时间.zip。
2. 只有上传 GitHub 时才可能分卷：GitHub API 单文件有限制，所以超过约30MB的包会拆成：
   st_backup_时间.zip.partaa、.partab、.partac...
3. 云端回滚不需要你手动拼分卷：
   - 在“备份”页点该云端备份组的“回滚”；
   - App 会自动按顺序下载 .partaa/.partab/... 所有分卷，并追加合并成完整的 restore.zip；
   - 校验 zip 完整后，调用 Termux 执行回滚。
4. 回滚会先快照当前数据，再清空旧 data/ 并解压 restore.zip，最后保留 secrets*.json，避免旧备份里没有的新角色卡/世界书/聊天残留。

【五、回滚正确操作顺序（重要）】
① Termux 先停掉 SillyTavern（Ctrl+C）；
② App 点对应备份的“回滚”，等待完成；
③ 重新启动 SillyTavern，并强制刷新浏览器页面。
本地回滚直接选本地 .zip；云端回滚会自动合并分卷。

【六、备份的内容有哪些】
1. data/ 全部用户数据：聊天、角色卡、世界书、群组、预设、settings、扩展与柏宝书摘要/记忆等；
2. config.yaml 全局配置；
3. public/themes、public/css、public/scripts（含美化 CSS/JS 与第三方扩展如柏宝书）；
4. plugins/（如存在，排除 node_modules/.git）；
5. 默认排除：*.log、.git、node_modules、cache、tmp、旧 zip、secrets*.json；
6. 精简模式额外跳过：mp4/mkv/mov/webm/mp3/wav/ogg/flac/m4a、vectors/vector/embeddings、user/files/files 附件；
7. 完整模式包含媒体附件；本地仍是单 zip，云端上传超30MB自动分卷。
8. 运行日志仅保留最近 100 条。
""".trimIndent()

/* ---------------- 路径与权限 ---------------- */

fun normalizeBackupDir(input: String): String {
    var s = input.trim()
    if (s.isEmpty()) return "/storage/emulated/0/Download/STBackup"
    if (s.startsWith("file://")) s = s.removePrefix("file://")
    s = s.replace("\\", "/")
    if (s == "/sdcard") {
        s = "/storage/emulated/0"
    } else if (s.startsWith("/sdcard/")) {
        s = "/storage/emulated/0/" + s.removePrefix("/sdcard/")
    }
    if (s.startsWith("storage/")) s = "/$s"
    if (!s.startsWith("/")) s = "/storage/emulated/0/$s"
    while (s.length > 1 && s.endsWith("/")) s = s.dropLast(1)
    return s
}

fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

fun jsQuote(s: String): String =
    "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\""

fun hasStoragePermission(ctx: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

fun hasTermuxPermission(ctx: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        ctx,
        TERMUX_PERM
    ) == PackageManager.PERMISSION_GRANTED
}

fun requestStoragePermission(ctx: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${ctx.packageName}")
            )
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    } else {
        (ctx as? android.app.Activity)?.let {
            ActivityCompat.requestPermissions(
                it,
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                1001
            )
        }
    }
}

fun requestTermuxPermission(ctx: Context) {
    (ctx as? android.app.Activity)?.let {
        ActivityCompat.requestPermissions(it, arrayOf(TERMUX_PERM), 1002)
    }
}

/* ---------------- 配置 ---------------- */

object Prefs {
    private const val NAME = "st_backup_prefs"
    private const val DEFAULT_BACKUP_DIR = "/storage/emulated/0/Download/STBackup"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun save(
        ctx: Context,
        repo: String,
        branch: String,
        token: String,
        stDir: String,
        backupDir: String,
        mode: String,
        useGitPush: Boolean = true,
        keepRemote: Int,
        keepLocal: Int,
        minutes: Int
    ) {
        sp(ctx).edit()
            .putString("repo", repo)
            .putString("branch", branch)
            .putString("token", token)
            .putString("stDir", stDir)
            .putString("backupDir", backupDir)
            .putString("mode", mode)
            .putBoolean("useGitPush", useGitPush)
            .putInt("keepRemote", keepRemote)
            .putInt("keepLocal", keepLocal)
            .putInt("minutes", minutes)
            .apply()
    }

    fun repo(ctx: Context) = sp(ctx).getString("repo", "") ?: ""
    fun branch(ctx: Context) = sp(ctx).getString("branch", "main") ?: "main"
    fun token(ctx: Context) = sp(ctx).getString("token", "") ?: ""
    fun stDir(ctx: Context) =
        sp(ctx).getString("stDir", "/data/data/com.termux/files/home/SillyTavern")
            ?: "/data/data/com.termux/files/home/SillyTavern"

    fun backupDir(ctx: Context): String {
        val raw = sp(ctx).getString("backupDir", DEFAULT_BACKUP_DIR) ?: DEFAULT_BACKUP_DIR
        return normalizeBackupDir(raw)
    }

    fun mode(ctx: Context) = sp(ctx).getString("mode", "slim") ?: "slim"
    fun useGitPush(ctx: Context) = sp(ctx).getBoolean("useGitPush", true)
    fun keepRemote(ctx: Context) = sp(ctx).getInt("keepRemote", 5)
    fun keepLocal(ctx: Context) = sp(ctx).getInt("keepLocal", 10)

    fun minutes(ctx: Context): Int {
        val sp = sp(ctx)
        return if (sp.contains("minutes")) {
            sp.getInt("minutes", 1440)
        } else {
            (sp.getInt("hours", 24) * 60).coerceAtLeast(15)
        }
    }

    fun isDark(ctx: Context): Boolean = sp(ctx).getBoolean("isDark", true)
    fun setDark(ctx: Context, dark: Boolean) {
        sp(ctx).edit().putBoolean("isDark", dark).apply()
    }
    fun chunkSizeMb(ctx: Context): Int = 30

    fun setChunkSizeMb(ctx: Context, mb: Int) {
        sp(ctx).edit().putInt("chunkSizeMb", 30).apply()
    }
}

/* ---------------- Termux 桥接 ---------------- */

object TermuxRunner {
    private const val RUN_COMMAND = "com.termux.RUN_COMMAND"

    fun runArgs(ctx: Context, args: Array<String>) {
        val intent = Intent().apply {
            action = RUN_COMMAND
            component = ComponentName("com.termux", "com.termux.app.RunCommandService")
            putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args)
            putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
        }
        try {
            ctx.startService(intent)
        } catch (e: Exception) {
            throw RuntimeException(
                "无法调用 Termux：请确认已安装 Termux、已设置 allow-external-apps=true，并授予本应用 Termux 调用权限。(${e.message})"
            )
        }
    }

    fun runScript(ctx: Context, scriptPath: String) {
        runArgs(ctx, arrayOf(scriptPath))
    }

    fun runBash(ctx: Context, cmd: String) {
        runArgs(ctx, arrayOf("-c", cmd))
    }
}
data class PartUploadState(
    var name: String,
    var size: Long = 0L,
    var blobSha: String? = null,
    var uploaded: Boolean = false,
    var attempts: Int = 0,
    var lastError: String? = null
)

data class UploadManifest(
    var baseName: String,
    var parts: MutableList<PartUploadState> = mutableListOf(),
    var committed: Boolean = false
)

data class UploadOutcome(
    val uploadedParts: Int,
    val totalParts: Int,
    val hadRetry: Boolean,
    val committed: Boolean,
    val fastSuccessCount: Int = 0
)

private fun loadOrInitManifest(
    manifestFile: File,
    baseName: String,
    partFiles: List<File>
): UploadManifest {
    val existing = if (manifestFile.exists()) runCatching {
        val o = JSONObject(manifestFile.readText())
        val arr = o.optJSONArray("parts") ?: JSONArray()
        val list = mutableListOf<PartUploadState>()
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            list.add(
                PartUploadState(
                    name = p.optString("name"),
                    size = p.optLong("size", 0L),
                    blobSha = if (p.isNull("blobSha")) null
                    else p.optString("blobSha").takeIf { it.isNotBlank() },
                    uploaded = p.optBoolean("uploaded", false),
                    attempts = p.optInt("attempts", 0),
                    lastError = if (p.isNull("lastError")) null
                    else p.optString("lastError").takeIf { it.isNotBlank() }
                )
            )
        }
        UploadManifest(
            baseName = o.optString("baseName", baseName),
            parts = list,
            committed = o.optBoolean("committed", false)
        )
    }.getOrNull() else null

    val byName = existing?.parts?.associateBy { it.name }?.toMutableMap() ?: mutableMapOf()
    val synced = partFiles.map { f ->
        val prev = byName[f.name]
        if (prev != null) {
            prev.size = f.length()
            prev
        } else {
            PartUploadState(name = f.name, size = f.length())
        }
    }.toMutableList()

    return UploadManifest(
        baseName = baseName,
        parts = synced,
        committed = existing?.committed ?: false
    )
}

private fun saveManifest(manifestFile: File, manifest: UploadManifest) {
    val arr = JSONArray()
    manifest.parts.forEach { p ->
        arr.put(JSONObject().apply {
            put("name", p.name)
            put("size", p.size)
            if (p.blobSha != null) put("blobSha", p.blobSha) else put("blobSha", JSONObject.NULL)
            put("uploaded", p.uploaded)
            put("attempts", p.attempts)
            if (p.lastError != null) put("lastError", p.lastError) else put("lastError", JSONObject.NULL)
        })
    }
    val o = JSONObject().apply {
        put("baseName", manifest.baseName)
        put("committed", manifest.committed)
        put("parts", arr)
    }
    runCatching {
        val tmp = File(manifestFile.parentFile, manifestFile.name + ".tmp")
        tmp.writeText(o.toString())
        if (manifestFile.exists()) manifestFile.delete()
        tmp.renameTo(manifestFile)
    }
}

private fun uploadProgressLabel(zipFile: File): String? {
    val mf = File(zipFile.parentFile, "${zipFile.name}.upload.json")
    if (!mf.exists()) return null
    return runCatching {
        val o = JSONObject(mf.readText())
        val arr = o.optJSONArray("parts") ?: return null
        var done = 0
        for (i in 0 until arr.length()) {
            if (arr.getJSONObject(i).optBoolean("uploaded", false)) done++
        }
        val total = arr.length()
        val committed = o.optBoolean("committed", false)
        when {
            committed -> "已上传云端"
            done > 0 -> "待续传：已传 $done/$total 个分卷"
            total > 0 -> "待上传：共 $total 个分卷"
            else -> null
        }
    }.getOrNull()
}

private fun isAdaptiveChunkFailure(e: Throwable): Boolean {
    val raw = (e.message ?: "").lowercase(Locale.getDefault())
    return raw.contains("timeout") ||
            raw.contains("503") ||
            raw.contains("upstream") ||
            raw.contains("connection") ||
            raw.contains("reset") ||
            raw.contains("413") ||
            raw.contains("422") ||
            raw.contains("too large") ||
            raw.contains("socket") ||
            raw.contains("failed to connect") ||
            raw.contains("unexpected end")
}

private fun adjustChunkOnFailure(ctx: Context) {
    val tiers = listOf(8, 12, 16, 24, 30, 32, 48)
    val cur = Prefs.chunkSizeMb(ctx)
    val next = tiers.lastOrNull { it < cur } ?: 8
    if (next != cur) Prefs.setChunkSizeMb(ctx, next)
}

private fun adjustChunkOnSuccess(ctx: Context, hadRetry: Boolean, fastSuccessCount: Int = 0) {
    if (hadRetry || fastSuccessCount < 3) return
    val tiers = listOf(8, 12, 16, 24, 30, 32, 48)
    val cur = Prefs.chunkSizeMb(ctx)
    val next = tiers.firstOrNull { it > cur } ?: 48
    if (next != cur) Prefs.setChunkSizeMb(ctx, next)
}
/* ---------------- 通知栏进度 ---------------- */

object UploadNotifier {
    private const val CHANNEL_ID = "st_backup_upload"
    private const val NOTIFY_ID = 1001

    private fun ensureChannel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "云端备份上传进度",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示 GitHub 分卷上传实时进度"
            }
            nm.createNotificationChannel(ch)
        }
        return nm
    }

    fun showProgress(ctx: Context, title: String, content: String, percent: Int) {
        if (GitHubApi.isUploadAborted()) return
        runCatching {
            val nm = ensureChannel(ctx)
            val nb = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(title)
                .setContentText(content)
                .setOngoing(false)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60 * 1000L)
                .setOnlyAlertOnce(true)
                .setProgress(100, percent.coerceIn(0, 100), false)
            nm.notify(NOTIFY_ID, nb.build())
        }
    }

    fun cancel(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIFY_ID)
        }
    }

    fun showDone(ctx: Context, title: String, content: String, isError: Boolean) {
        runCatching {
            val nm = ensureChannel(ctx)
            val nb = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(if (isError) android.R.drawable.stat_notify_error else android.R.drawable.stat_sys_upload_done)
                .setContentTitle(title)
                .setContentText(content)
                .setOngoing(false)
                .setAutoCancel(true)
                .setProgress(0, 0, false)
            nm.notify(NOTIFY_ID, nb.build())
        }
    }
}

data class UploadProgressInfo(
    val partFraction: Float,
    val partLabel: String,
    val totalFraction: Float,
    val totalLabel: String,
    val speedText: String
)

/* ---------------- GitHub ---------------- */

object GitHubApi {
    private val activeUploadCalls = java.util.Collections.newSetFromMap(ConcurrentHashMap<okhttp3.Call, Boolean>())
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
        client.newCall(builder.build()).execute().use { resp ->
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
        val totalPendingBytes = pending.sumOf { p -> partFiles.first { it.name == p.name }.length() }.coerceAtLeast(1L)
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
            deletePaths = deletePaths,
            existingTree = remoteTree
        )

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
        val (headCommitSha, baseTreeSha) = getHeadCommitAndTree(owner, repo, br, token)
        val deletePaths = fileNames.map { "backups/$it" }
        createTreeCommitAndUpdateRef(
            owner = owner,
            repo = repo,
            branch = br,
            token = token,
            headCommitSha = headCommitSha,
            baseTreeSha = baseTreeSha,
            blobs = emptyMap(),
            deletePaths = deletePaths
        )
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
/* ---------------- 脚本生成 ---------------- */

object ScriptGen {
    private fun buildSyncBlock(targetDir: String): String = """
mkdir -p "$targetDir/data" "$targetDir/public"
EXCLUDES=(--exclude='*.log' --exclude='.git/' --exclude='node_modules/' --exclude='cache/' --exclude='tmp/' --exclude='*.tmp' --exclude='*.zip' --exclude='secrets.json' --exclude='secrets*.json')
if [ "${'$'}MODE" = "slim" ] || [ "${'$'}MODE" = "core" ]; then
  EXCLUDES+=(--exclude='*.mp4' --exclude='*.mkv' --exclude='*.mov' --exclude='*.webm' --exclude='*.mp3' --exclude='*.wav' --exclude='*.ogg' --exclude='*.flac' --exclude='*.m4a' --exclude='vectors/' --exclude='vector/' --exclude='embeddings/' --exclude='user/files/' --exclude='files/')
fi
if [ "${'$'}MODE" = "core" ]; then
  EXCLUDES+=(--exclude='backgrounds/' --exclude='user/images/' --exclude='assets/' --exclude='thumbnails/' --exclude='User Avatars/' --exclude='backups/')
fi
if command -v rsync >/dev/null 2>&1; then
  rsync -a --delete "${'$'}{EXCLUDES[@]}" "${'$'}ST_DIR/data/" "$targetDir/data/"
else
  rm -rf "$targetDir/data"
  mkdir -p "$targetDir/data"
  cp -a "${'$'}ST_DIR/data/." "$targetDir/data/"
fi
[ -f "${'$'}ST_DIR/config.yaml" ] && cp -f "${'$'}ST_DIR/config.yaml" "$targetDir/config.yaml" || true
if [ "${'$'}MODE" != "core" ]; then
  for sub in themes css scripts; do
    if [ -d "${'$'}ST_DIR/public/${'$'}sub" ]; then
      mkdir -p "$targetDir/public/${'$'}sub"
      if command -v rsync >/dev/null 2>&1; then
        rsync -a --delete "${'$'}{EXCLUDES[@]}" "${'$'}ST_DIR/public/${'$'}sub/" "$targetDir/public/${'$'}sub/"
      else
        cp -a "${'$'}ST_DIR/public/${'$'}sub/." "$targetDir/public/${'$'}sub/"
      fi
    fi
  done
  if [ -d "${'$'}ST_DIR/plugins" ]; then
    mkdir -p "$targetDir/plugins"
    if command -v rsync >/dev/null 2>&1; then
      rsync -a --delete --exclude='node_modules/' --exclude='.git/' "${'$'}ST_DIR/plugins/" "$targetDir/plugins/" || true
    else
      cp -a "${'$'}ST_DIR/plugins/." "$targetDir/plugins/" || true
    fi
  fi
  [ -f "${'$'}ST_DIR/public/index.html" ] && cp -f "${'$'}ST_DIR/public/index.html" "$targetDir/public/index.html" || true
else
  rm -rf "$targetDir/public" "$targetDir/plugins"
fi
""".trimIndent()

    fun writePackScript(
        outDir: File,
        stDir: String,
        mode: String,
        needSplit: Boolean,
        splitBytes: Long = 31457280L
    ) {
        outDir.mkdirs()
        val splitBlock = if (needSplit) {
            """
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
PARTS="${'$'}ZIP_NAME"
SPLIT_BYTES=$splitBytes
if [ "${'$'}SIZE" -gt "${'$'}SPLIT_BYTES" ]; then
  rm -f "${'$'}ZIP_PATH".part*
  split -b "${'$'}SPLIT_BYTES" -a 2 "${'$'}ZIP_PATH" "${'$'}ZIP_PATH.part"
  PARTS=""
  for p in "${'$'}ZIP_PATH".part??; do
    [ -f "${'$'}p" ] || continue
    bn=${'$'}(basename "${'$'}p")
    if [ -z "${'$'}PARTS" ]; then PARTS="${'$'}bn"; else PARTS="${'$'}PARTS,${'$'}bn"; fi
  done
fi
"""
        } else {
            """
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
PARTS="${'$'}ZIP_NAME"
"""
        }
        val script = """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
if ! mkdir -p "${'$'}OUT_DIR" 2>/dev/null; then
  exit 1
fi
exec > "${'$'}OUT_DIR/pack_run.log" 2>&1
ERR_FILE="${'$'}OUT_DIR/pack_error.txt"
PROG_FILE="${'$'}OUT_DIR/pack_progress.txt"
rm -f "${'$'}ERR_FILE" "${'$'}PROG_FILE"
set -euo pipefail
trap 'code=${'$'}?; tail_msg=${'$'}(tail -n 3 "${'$'}OUT_DIR/pack_run.log" 2>/dev/null | tr "\n" " "); echo "Termux 打包脚本失败(退出码 ${'$'}code): ${'$'}tail_msg" > "${'$'}ERR_FILE"' ERR
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
TMP="${'$'}HOME/.st_app_pack_tmp"
rm -rf "${'$'}TMP"
echo "15|正在整理文件与排除缓存..." > "${'$'}PROG_FILE"
${buildSyncBlock("${'$'}TMP")}
echo "55|文件同步完成，正在压缩生成 zip..." > "${'$'}PROG_FILE"
TS=${'$'}(date '+%Y%m%d_%H%M%S')
ZIP_NAME="st_backup_${'$'}{TS}.zip"
ZIP_PATH="${'$'}OUT_DIR/${'$'}ZIP_NAME"
(cd "${'$'}TMP" && zip -qr "${'$'}ZIP_PATH" .)
rm -rf "${'$'}TMP"
echo "88|压缩完成，正在校验与分卷..." > "${'$'}PROG_FILE"
$splitBlock
echo "100|打包完成" > "${'$'}PROG_FILE"
printf '%s\n%s\n%s\n%s\n' "${'$'}ZIP_NAME" "${'$'}ZIP_PATH" "${'$'}PARTS" "${'$'}SIZE" > "${'$'}OUT_DIR/latest.txt"
echo "PACK_OK ${'$'}ZIP_PATH"
"""
        File(outDir, "run_pack.sh").writeText(script)
    }

    fun writeRestoreScript(outDir: File, stDir: String) {
        outDir.mkdirs()
        val script = """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
IN_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}IN_DIR"
exec > "${'$'}IN_DIR/restore_run.log" 2>&1
set -euo pipefail
ST_DIR=${shellQuote(stDir)}
RESTORE_ZIP="${'$'}IN_DIR/restore.zip"
DONE="${'$'}IN_DIR/restore_done.txt"
rm -f "${'$'}DONE"
echo "开始回滚: ${'$'}(date '+%Y-%m-%d %H:%M:%S')"

if [ ! -f "${'$'}RESTORE_ZIP" ]; then echo "RESTORE_FAIL 缺少 restore.zip" > "${'$'}DONE"; exit 1; fi
if ! unzip -t "${'$'}RESTORE_ZIP" >/dev/null 2>&1; then echo "RESTORE_FAIL 压缩包校验失败（分卷合并可能不完整）" > "${'$'}DONE"; exit 1; fi

TMP="${'$'}HOME/.st_pre_restore_tmp"
rm -rf "${'$'}TMP"
mkdir -p "${'$'}TMP/data" "${'$'}TMP/public"
if [ -d "${'$'}ST_DIR/data" ]; then
  if command -v rsync >/dev/null 2>&1; then
    rsync -a --exclude='*.log' --exclude='.git/' --exclude='node_modules/' --exclude='cache/' --exclude='tmp/' --exclude='secrets*.json' "${'$'}ST_DIR/data/" "${'$'}TMP/data/" || true
  else
    cp -a "${'$'}ST_DIR/data/." "${'$'}TMP/data/" || true
  fi
fi
[ -f "${'$'}ST_DIR/config.yaml" ] && cp -f "${'$'}ST_DIR/config.yaml" "${'$'}TMP/config.yaml" || true
for sub in themes css scripts; do
  if [ -d "${'$'}ST_DIR/public/${'$'}sub" ]; then
    mkdir -p "${'$'}TMP/public/${'$'}sub"
    if command -v rsync >/dev/null 2>&1; then
      rsync -a --exclude='.git/' --exclude='node_modules/' "${'$'}ST_DIR/public/${'$'}sub/" "${'$'}TMP/public/${'$'}sub/" || true
    else
      cp -a "${'$'}ST_DIR/public/${'$'}sub/." "${'$'}TMP/public/${'$'}sub/" || true
    fi
  fi
done
TS=${'$'}(date '+%Y%m%d_%H%M%S')
PRE="${'$'}IN_DIR/st_pre_restore_${'$'}{TS}.zip"
(cd "${'$'}TMP" && zip -qr "${'$'}PRE" .) || true
rm -rf "${'$'}TMP"

SEC="${'$'}HOME/.st_secrets_backup"
rm -rf "${'$'}SEC"
mkdir -p "${'$'}SEC"
if [ -d "${'$'}ST_DIR/data" ]; then
  (cd "${'$'}ST_DIR" && find data -type f -name 'secrets*.json' -print0 | while IFS= read -r -d '' f; do
    mkdir -p "${'$'}SEC/$(dirname "${'$'}f")"
    cp -f "${'$'}f" "${'$'}SEC/${'$'}f"
  done) || true
fi

rm -rf "${'$'}ST_DIR/data"
unzip -o "${'$'}RESTORE_ZIP" -d "${'$'}ST_DIR"

if [ -d "${'$'}SEC" ]; then
  (cd "${'$'}SEC" && find data -type f -print0 | while IFS= read -r -d '' f; do
    mkdir -p "${'$'}ST_DIR/$(dirname "${'$'}f")"
    cp -f "${'$'}f" "${'$'}ST_DIR/${'$'}f"
  done) || true
fi
rm -rf "${'$'}SEC"

ls -t "${'$'}IN_DIR"/st_pre_restore_*.zip 2>/dev/null | tail -n +4 | xargs -r rm -f || true

echo "回滚完成: ${'$'}(date '+%Y-%m-%d %H:%M:%S')"
echo "RESTORE_OK ${'$'}(date '+%Y-%m-%d %H:%M:%S')" > "${'$'}DONE"
"""
        File(outDir, "run_restore.sh").writeText(script)
    }

    fun writeGitPushScript(
        outDir: File,
        stDir: String,
        mode: String,
        repoUrl: String,
        branch: String,
        token: String
    ) {
        outDir.mkdirs()
        val (owner, repo) = GitHubApi.parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val authUrl = "https://x-access-token:${token.trim()}@github.com/$owner/$repo.git"
        val script = """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec > "${'$'}OUT_DIR/git_run.log" 2>&1
ERR_FILE="${'$'}OUT_DIR/git_error.txt"
DONE_FILE="${'$'}OUT_DIR/git_done.txt"
PROG_FILE="${'$'}OUT_DIR/git_progress.txt"
rm -f "${'$'}ERR_FILE" "${'$'}DONE_FILE" "${'$'}PROG_FILE"
echo "15|正在准备本地 Git 镜像..." > "${'$'}PROG_FILE"
set -euo pipefail
trap 'code=${'$'}?; tail_msg=${'$'}(tail -n 3 "${'$'}OUT_DIR/git_run.log" 2>/dev/null | tr "\n" " " | sed "s/x-access-token:[^@]*/x-access-token:***/g"); echo "Termux Git 推送失败(退出码 ${'$'}code): ${'$'}tail_msg" > "${'$'}ERR_FILE"' ERR

if ! command -v git >/dev/null 2>&1; then
  echo "Termux 未安装 git，请先在 Termux 执行: pkg install -y git rsync" > "${'$'}ERR_FILE"
  exit 1
fi

ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
BR=${shellQuote(br)}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"
SNAP="${'$'}MIRROR/st_snapshot"

mkdir -p "${'$'}MIRROR"
if [ ! -d "${'$'}MIRROR/.git" ]; then
  git -C "${'$'}MIRROR" init
  git -C "${'$'}MIRROR" checkout -B "${'$'}BR"
  git -C "${'$'}MIRROR" config user.name "ST-Backup"
  git -C "${'$'}MIRROR" config user.email "st-backup@local"
  git -C "${'$'}MIRROR" config http.postBuffer 524288000
fi

if git -C "${'$'}MIRROR" remote get-url origin >/dev/null 2>&1; then
  git -C "${'$'}MIRROR" remote set-url origin "${'$'}REMOTE_URL"
else
  git -C "${'$'}MIRROR" remote add origin "${'$'}REMOTE_URL"
fi

echo "35|正在增量比对并同步文件 (rsync)..." > "${'$'}PROG_FILE"
${buildSyncBlock("${'$'}SNAP")}

SNAP_SIZE=${'$'}(du -sh "${'$'}SNAP" 2>/dev/null | cut -f1 || echo "?")
echo "SYNC_DONE MODE=${'$'}MODE SNAP_SIZE=${'$'}SNAP_SIZE"
echo "60|正在暂存变动文件 (git add)..." > "${'$'}PROG_FILE"

git -C "${'$'}MIRROR" add -A -f
if git -C "${'$'}MIRROR" diff --cached --quiet; then
  echo "100|云端已是最新，无文件变动" > "${'$'}PROG_FILE"
  echo "NO_CHANGES (模式=${'$'}MODE, 镜像=${'$'}SNAP_SIZE) ${'$'}(date '+%Y-%m-%d %H:%M:%S')" > "${'$'}DONE_FILE"
  exit 0
fi

echo "75|正在提交并推送到 GitHub (git push)..." > "${'$'}PROG_FILE"
TS=${'$'}(date '+%Y-%m-%d %H:%M:%S')
git -C "${'$'}MIRROR" commit -m "ST backup (${'$'}MODE) ${'$'}TS"
if ! git -C "${'$'}MIRROR" push -u origin "${'$'}BR"; then
  git -C "${'$'}MIRROR" pull --rebase --allow-unrelated-histories -X ours origin "${'$'}BR" || true
  git -C "${'$'}MIRROR" push -u origin "${'$'}BR"
fi

echo "100|Git 增量同步完成" > "${'$'}PROG_FILE"
echo "GIT_OK (模式=${'$'}MODE, 镜像=${'$'}SNAP_SIZE) ${'$'}TS" > "${'$'}DONE_FILE"
""".trimIndent()
        File(outDir, "run_git_push.sh").writeText(script)
    }

    fun writeGitRestoreScript(
        outDir: File,
        stDir: String,
        repoUrl: String,
        branch: String,
        token: String,
        commitSha: String? = null
    ) {
        outDir.mkdirs()
        val (owner, repo) = GitHubApi.parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val targetRef = commitSha?.trim().orEmpty()
        val authUrl = "https://x-access-token:${token.trim()}@github.com/$owner/$repo.git"
        val script = """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec > "${'$'}OUT_DIR/git_restore.log" 2>&1
ERR_FILE="${'$'}OUT_DIR/git_restore_error.txt"
DONE_FILE="${'$'}OUT_DIR/git_restore_done.txt"
rm -f "${'$'}ERR_FILE" "${'$'}DONE_FILE"
set -euo pipefail
trap 'code=${'$'}?; tail_msg=${'$'}(tail -n 3 "${'$'}OUT_DIR/git_restore.log" 2>/dev/null | tr "\n" " " | sed "s/x-access-token:[^@]*/x-access-token:***/g"); echo "Termux Git 回滚失败(退出码 ${'$'}code): ${'$'}tail_msg" > "${'$'}ERR_FILE"' ERR

if ! command -v git >/dev/null 2>&1; then
  echo "Termux 未安装 git，请先在 Termux 执行: pkg install -y git rsync" > "${'$'}ERR_FILE"
  exit 1
fi

ST_DIR=${shellQuote(stDir)}
BR=${shellQuote(br)}
TARGET_SHA=${shellQuote(targetRef)}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"
SNAP="${'$'}MIRROR/st_snapshot"

mkdir -p "${'$'}MIRROR"
if [ ! -d "${'$'}MIRROR/.git" ]; then
  git clone --branch "${'$'}BR" --depth 20 "${'$'}REMOTE_URL" "${'$'}MIRROR"
else
  git -C "${'$'}MIRROR" remote set-url origin "${'$'}REMOTE_URL"
  git -C "${'$'}MIRROR" fetch --depth 20 origin "${'$'}BR"
fi
if [ -n "${'$'}TARGET_SHA" ]; then
  git -C "${'$'}MIRROR" fetch origin "${'$'}TARGET_SHA" >/dev/null 2>&1 || true
  git -C "${'$'}MIRROR" checkout -B "${'$'}BR" "${'$'}TARGET_SHA"
else
  git -C "${'$'}MIRROR" checkout -B "${'$'}BR" "origin/${'$'}BR"
fi

if [ ! -d "${'$'}SNAP/data" ]; then
  echo "Git 仓库中未找到 st_snapshot/data 目录" > "${'$'}ERR_FILE"
  exit 1
fi

SEC="${'$'}HOME/.st_secrets_backup"
rm -rf "${'$'}SEC"
mkdir -p "${'$'}SEC"
if [ -d "${'$'}ST_DIR/data" ]; then
  (cd "${'$'}ST_DIR" && find data -type f -name 'secrets*.json' -print0 | while IFS= read -r -d '' f; do
    mkdir -p "${'$'}SEC/$(dirname "${'$'}f")"
    cp -f "${'$'}f" "${'$'}SEC/${'$'}f"
  done) || true
fi

if command -v rsync >/dev/null 2>&1; then
  rsync -a --delete --exclude='secrets*.json' "${'$'}SNAP/data/" "${'$'}ST_DIR/data/"
  [ -f "${'$'}SNAP/config.yaml" ] && cp -f "${'$'}SNAP/config.yaml" "${'$'}ST_DIR/config.yaml" || true
  [ -d "${'$'}SNAP/public" ] && rsync -a "${'$'}SNAP/public/" "${'$'}ST_DIR/public/" || true
  [ -d "${'$'}SNAP/plugins" ] && rsync -a "${'$'}SNAP/plugins/" "${'$'}ST_DIR/plugins/" || true
else
  rm -rf "${'$'}ST_DIR/data"
  cp -a "${'$'}SNAP/data" "${'$'}ST_DIR/data"
  [ -f "${'$'}SNAP/config.yaml" ] && cp -f "${'$'}SNAP/config.yaml" "${'$'}ST_DIR/config.yaml" || true
fi

if [ -d "${'$'}SEC" ]; then
  (cd "${'$'}SEC" && find data -type f -print0 | while IFS= read -r -d '' f; do
    mkdir -p "${'$'}ST_DIR/$(dirname "${'$'}f")"
    cp -f "${'$'}f" "${'$'}ST_DIR/${'$'}f"
  done) || true
fi
rm -rf "${'$'}SEC"

echo "GIT_RESTORE_OK ${'$'}(date '+%Y-%m-%d %H:%M:%S')" > "${'$'}DONE_FILE"
""".trimIndent()
        File(outDir, "run_git_restore.sh").writeText(script)
    }

    fun writeGitDeleteCommitScript(
        outDir: File,
        repoUrl: String,
        branch: String,
        token: String,
        commitSha: String
    ) {
        outDir.mkdirs()
        val (owner, repo) = GitHubApi.parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val authUrl = "https://x-access-token:${token.trim()}@github.com/$owner/$repo.git"
        val script = """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec > "${'$'}OUT_DIR/git_del.log" 2>&1
ERR_FILE="${'$'}OUT_DIR/git_del_error.txt"
DONE_FILE="${'$'}OUT_DIR/git_del_done.txt"
rm -f "${'$'}ERR_FILE" "${'$'}DONE_FILE"
set -euo pipefail
trap 'code=${'$'}?; tail_msg=${'$'}(tail -n 3 "${'$'}OUT_DIR/git_del.log" 2>/dev/null | tr "\n" " " | sed "s/x-access-token:[^@]*/x-access-token:***/g"); echo "删除 Git 提交失败(退出码 ${'$'}code): ${'$'}tail_msg" > "${'$'}ERR_FILE"' ERR

ST_DIR=""
BR=${shellQuote(br)}
SHA=${shellQuote(commitSha.trim())}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"

mkdir -p "${'$'}MIRROR"
if [ ! -d "${'$'}MIRROR/.git" ]; then
  git clone --branch "${'$'}BR" "${'$'}REMOTE_URL" "${'$'}MIRROR"
else
  git -C "${'$'}MIRROR" remote set-url origin "${'$'}REMOTE_URL"
  if [ -f "${'$'}MIRROR/.git/shallow" ]; then
    git -C "${'$'}MIRROR" fetch --unshallow origin "${'$'}BR" || git -C "${'$'}MIRROR" fetch origin "${'$'}BR"
  else
    git -C "${'$'}MIRROR" fetch origin "${'$'}BR"
  fi
  git -C "${'$'}MIRROR" checkout -B "${'$'}BR" "origin/${'$'}BR"
fi

HEAD_SHA=${'$'}(git -C "${'$'}MIRROR" rev-parse HEAD)
if ! git -C "${'$'}MIRROR" rev-parse "${'$'}{SHA}^" >/dev/null 2>&1; then
  git -C "${'$'}MIRROR" rm -rf --ignore-unmatch st_snapshot
  git -C "${'$'}MIRROR" commit --allow-empty -m "Clean ST snapshot"
elif [ "${'$'}HEAD_SHA" = "${'$'}SHA" ]; then
  git -C "${'$'}MIRROR" reset --hard "${'$'}{SHA}^"
else
  git -C "${'$'}MIRROR" rebase --onto "${'$'}{SHA}^" "${'$'}SHA" "${'$'}BR"
fi

git -C "${'$'}MIRROR" push --force origin "${'$'}BR"
echo "GIT_DEL_OK ${'$'}SHA" > "${'$'}DONE_FILE"
""".trimIndent()
        File(outDir, "run_git_delete.sh").writeText(script)
    }

    fun writeAutoScripts(
        outDir: File,
        stDir: String,
        mode: String,
        repoUrl: String,
        branch: String,
        token: String,
        keepRemote: Int,
        keepLocal: Int,
        splitBytes: Long = 31457280L,
        useGitPush: Boolean = true
    ) {
        outDir.mkdirs()
        val canCloud = repoUrl.isNotBlank() && token.isNotBlank()
        val (owner, repo) = if (canCloud) {
            try {
                GitHubApi.parseRepo(repoUrl)
            } catch (e: Exception) {
                "local" to "local"
            }
        } else "local" to "local"
        val br = branch.ifBlank { "main" }
        val autoSplitBytes = minOf(splitBytes, 24L * 1024 * 1024)

        val autoSplitBlock = if (canCloud) {
            """
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
PARTS="${'$'}ZIP_NAME"
SPLIT_BYTES=$autoSplitBytes
if [ "${'$'}SIZE" -gt "${'$'}SPLIT_BYTES" ]; then
  rm -f "${'$'}ZIP_PATH".part*
  split -b "${'$'}SPLIT_BYTES" -a 2 "${'$'}ZIP_PATH" "${'$'}ZIP_PATH.part"
  PARTS=""
  for p in "${'$'}ZIP_PATH".part??; do
    [ -f "${'$'}p" ] || continue
    bn=${'$'}(basename "${'$'}p")
    if [ -z "${'$'}PARTS" ]; then PARTS="${'$'}bn"; else PARTS="${'$'}PARTS,${'$'}bn"; fi
  done
fi
"""
        } else {
            """
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
PARTS="${'$'}ZIP_NAME"
"""
        }

        val authUrl = if (canCloud) "https://x-access-token:${token.trim()}@github.com/$owner/$repo.git" else ""

        val autoSh = if (canCloud && useGitPush) {
            """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec >> "${'$'}OUT_DIR/auto_run.log" 2>&1
set -euo pipefail
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
BR=${shellQuote(br)}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"
SNAP="${'$'}MIRROR/st_snapshot"
mkdir -p "${'$'}MIRROR"
if [ ! -d "${'$'}MIRROR/.git" ]; then
  git -C "${'$'}MIRROR" init
  git -C "${'$'}MIRROR" checkout -B "${'$'}BR"
  git -C "${'$'}MIRROR" config user.name "ST-Backup"
  git -C "${'$'}MIRROR" config user.email "st-backup@local"
  git -C "${'$'}MIRROR" config http.postBuffer 524288000
fi
if git -C "${'$'}MIRROR" remote get-url origin >/dev/null 2>&1; then
  git -C "${'$'}MIRROR" remote set-url origin "${'$'}REMOTE_URL"
else
  git -C "${'$'}MIRROR" remote add origin "${'$'}REMOTE_URL"
fi
${buildSyncBlock("${'$'}SNAP")}
git -C "${'$'}MIRROR" add -A
if ! git -C "${'$'}MIRROR" diff --cached --quiet; then
  git -C "${'$'}MIRROR" commit -m "ST auto backup ${'$'}(date '+%Y-%m-%d %H:%M:%S')"
  git -C "${'$'}MIRROR" push -u origin "${'$'}BR" || {
    git -C "${'$'}MIRROR" pull --rebase --allow-unrelated-histories -X ours origin "${'$'}BR" || true
    git -C "${'$'}MIRROR" push -u origin "${'$'}BR"
  }
fi
"""
        } else {
            """
#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec >> "${'$'}OUT_DIR/auto_run.log" 2>&1
set -euo pipefail
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
TMP="${'$'}HOME/.st_app_pack_tmp"
rm -rf "${'$'}TMP"
${buildSyncBlock("${'$'}TMP")}
TS=${'$'}(date '+%Y%m%d_%H%M%S')
ZIP_NAME="st_backup_${'$'}{TS}.zip"
ZIP_PATH="${'$'}OUT_DIR/${'$'}ZIP_NAME"
(cd "${'$'}TMP" && zip -qr "${'$'}ZIP_PATH" .)
rm -rf "${'$'}TMP"
$autoSplitBlock
printf '%s\n%s\n%s\n%s\n' "${'$'}ZIP_NAME" "${'$'}ZIP_PATH" "${'$'}PARTS" "${'$'}SIZE" > "${'$'}OUT_DIR/latest.txt"
node "${'$'}HOME/.st_auto_upload.js" || true
"""
        }

        val js = """
const fs = require('fs');
const path = require('path');
const OUT = ${jsQuote(outDir.absolutePath)};
const OWNER = ${jsQuote(owner)};
const REPO = ${jsQuote(repo)};
const BRANCH = ${jsQuote(br)};
const TOKEN = ${jsQuote(token)};
const KEEP_REMOTE = $keepRemote;
const KEEP_LOCAL = $keepLocal;

const headers = {
  'Authorization': 'Bearer ' + TOKEN,
  'Accept': 'application/vnd.github+json',
  'X-GitHub-Api-Version': '2022-11-28',
  'User-Agent': 'ST-Auto-Backup'
};

async function ghJson(url, opts) {
  const res = await fetch(url, opts);
  const text = await res.text();
  if (!res.ok) throw new Error('HTTP ' + res.status + ' ' + url + ': ' + text.slice(0, 300));
  return text ? JSON.parse(text) : null;
}

async function getHeadAndTree() {
  const ref = await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/ref/heads/' + encodeURIComponent(BRANCH), { headers });
  const headSha = ref.object.sha;
  const commit = await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/commits/' + headSha, { headers });
  return { headSha, treeSha: commit.tree.sha };
}

async function listTree(treeSha) {
  const obj = await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/trees/' + treeSha + '?recursive=1', { headers });
  const map = {};
  for (const item of (obj.tree || [])) {
    if (item.type === 'blob') map[item.path] = item.sha;
  }
  return map;
}

async function createBlob(filePath, fileName) {
  const buf = fs.readFileSync(filePath);
  const content = buf.toString('base64');
  const obj = await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/blobs', {
    method: 'POST',
    headers: Object.assign({}, headers, { 'Content-Type': 'application/json' }),
    body: JSON.stringify({ content, encoding: 'base64' })
  });
  return obj.sha;
}

async function uploadParts(parts) {
  const { headSha, treeSha } = await getHeadAndTree();
  const remoteTree = await listTree(treeSha);
  const blobs = {};
  const pending = [];

  for (const part of parts) {
    const remoteSha = remoteTree['backups/' + part];
    if (remoteSha) {
      blobs['backups/' + part] = remoteSha;
    } else {
      pending.push(part);
    }
  }

  const concurrency = 3;
  let idx = 0;
  async function worker() {
    while (idx < pending.length) {
      const part = pending[idx++];
      const fp = path.join(OUT, part);
      if (!fs.existsSync(fp)) throw new Error('缺少分卷 ' + fp);
      const sha = await createBlob(fp, part);
      blobs['backups/' + part] = sha;
      console.log('AUTO_BLOB_OK ' + part);
    }
  }
  await Promise.all(Array.from({ length: concurrency }, worker));

  const treeItems = Object.entries(blobs).map(([p, sha]) => ({
    path: p,
    mode: '100644',
    type: 'blob',
    sha
  }));

  const newTree = await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/trees', {
    method: 'POST',
    headers: Object.assign({}, headers, { 'Content-Type': 'application/json' }),
    body: JSON.stringify({ base_tree: treeSha, tree: treeItems })
  });

  const newCommit = await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/commits', {
    method: 'POST',
    headers: Object.assign({}, headers, { 'Content-Type': 'application/json' }),
    body: JSON.stringify({
      message: 'ST auto backup ' + parts[0],
      tree: newTree.sha,
      parents: [headSha]
    })
  });

  await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/git/refs/heads/' + encodeURIComponent(BRANCH), {
    method: 'PATCH',
    headers: Object.assign({}, headers, { 'Content-Type': 'application/json' }),
    body: JSON.stringify({ sha: newCommit.sha, force: false })
  });
}

async function listFiles() {
  const url = 'https://api.github.com/repos/' + OWNER + '/' + REPO + '/contents/backups?ref=' + encodeURIComponent(BRANCH);
  const res = await fetch(url, { headers });
  if (res.status === 404) return [];
  const text = await res.text();
  if (!res.ok) throw new Error('list failed ' + res.status + ': ' + text.slice(0, 300));
  const arr = JSON.parse(text);
  return arr.filter(x => x.type === 'file' && x.name.includes('.zip'));
}

async function cleanupRemote() {
  if (KEEP_REMOTE <= 0) return;
  const arr = await listFiles();
  const groups = new Map();
  for (const f of arr) {
    const idx = f.name.indexOf('.zip');
    const base = idx >= 0 ? f.name.slice(0, idx + 4) : f.name;
    if (!groups.has(base)) groups.set(base, []);
    groups.get(base).push(f);
  }
  const bases = Array.from(groups.keys()).sort().reverse();
  for (const base of bases.slice(KEEP_REMOTE)) {
    for (const f of groups.get(base)) {
      await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/contents/backups/' + encodeURIComponent(f.name), {
        method: 'DELETE',
        headers: Object.assign({}, headers, { 'Content-Type': 'application/json' }),
        body: JSON.stringify({ message: 'Cleanup old backup ' + f.name, sha: f.sha, branch: BRANCH })
      });
    }
  }
}

function cleanupLocal() {
  if (KEEP_LOCAL <= 0) return;
  const files = fs.readdirSync(OUT).filter(n => /^st_backup_\d+_\d+\.zip$/.test(n));
  const sorted = files.map(n => ({ name: n, t: fs.statSync(path.join(OUT, n)).mtimeMs })).sort((a, b) => b.t - a.t);
  for (const old of sorted.slice(KEEP_LOCAL)) {
    fs.rmSync(path.join(OUT, old.name), { force: true });
    for (const p of fs.readdirSync(OUT).filter(n => n.startsWith(old.name + '.part'))) {
      fs.rmSync(path.join(OUT, p), { force: true });
    }
  }
}

(async () => {
  const lines = fs.readFileSync(path.join(OUT, 'latest.txt'), 'utf8').split('\n');
  const parts = (lines[2] || '').split(',').map(s => s.trim()).filter(Boolean);

  if (!TOKEN || !OWNER || OWNER === 'local') {
    cleanupLocal();
    console.log('AUTO_LOCAL_ONLY_OK ' + parts.join(','));
    return;
  }

  await uploadParts(parts);
  await cleanupRemote();
  cleanupLocal();
  console.log('AUTO_UPLOAD_OK ' + parts.join(','));
})().catch(e => {
  console.error('AUTO_UPLOAD_FAIL', e);
  process.exit(1);
});
"""
        File(outDir, "run_auto.sh").writeText(autoSh)
        File(outDir, "upload_clean.js").writeText(js)
    }
}

/* ---------------- 工具 ---------------- */

suspend fun waitForFile(file: File, timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (file.exists() && file.length() > 0) return@withContext true
        delay(1000)
    }
    false
}

suspend fun waitForPackResult(
    latest: File,
    errFile: File,
    timeoutMs: Long,
    progressFile: File? = null,
    onProgressUpdate: ((Int, String) -> Unit)? = null
): String = withContext(Dispatchers.IO) {
    val deadline = System.currentTimeMillis() + timeoutMs
    var lastRaw = ""
    while (System.currentTimeMillis() < deadline) {
        if (errFile.exists() && errFile.length() > 0) {
            return@withContext "ERROR:" + runCatching { errFile.readText().trim() }.getOrDefault("Termux 打包失败")
        }
        if (latest.exists() && latest.length() > 0) return@withContext "OK"
        if (progressFile != null && progressFile.exists()) {
            val raw = runCatching { progressFile.readText().trim() }.getOrDefault("")
            if (raw.isNotEmpty() && raw != lastRaw) {
                lastRaw = raw
                val idx = raw.indexOf('|')
                if (idx > 0) {
                    val pct = raw.substring(0, idx).toIntOrNull()
                    val msg = raw.substring(idx + 1).trim()
                    if (pct != null && msg.isNotEmpty()) {
                        onProgressUpdate?.invoke(pct, msg)
                    }
                }
            }
        }
        delay(500)
    }
    "TIMEOUT"
}

fun listLocalBackups(dirPath: String): List<File> {
    val dir = File(normalizeBackupDir(dirPath))
    if (!dir.exists()) return emptyList()
    return dir.listFiles { f ->
        f.isFile && f.name.matches(Regex("""st_backup_\d+_\d+\.zip"""))
    }?.sortedByDescending { it.lastModified() } ?: emptyList()
}

fun cleanupLocal(dirPath: String, keep: Int) {
    if (keep <= 0) return
    val dir = File(normalizeBackupDir(dirPath))
    val zips = listLocalBackups(dirPath)
    var kept = 0
    zips.forEach { zip ->
        val mf = File(dir, "${zip.name}.upload.json")
        val pending = mf.exists() && runCatching {
            !JSONObject(mf.readText()).optBoolean("committed", false)
        }.getOrDefault(false)
        if (pending) return@forEach
        if (kept < keep) {
            kept++
        } else {
            zip.delete()
            dir.listFiles { f -> f.name.startsWith(zip.name + ".part") }?.forEach { it.delete() }
            mf.delete()
        }
    }
}