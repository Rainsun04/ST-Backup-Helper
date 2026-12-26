package com.example.stbackup

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UploadNotifier.cancel(this)
        if (Build.VERSION.SDK_INT >= 33) {
            val perm = "android.permission.POST_NOTIFICATIONS"
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(perm), 1003)
            }
        }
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
fun BackupScreen(
    isDark: Boolean,
    onToggleTheme: () -> Unit
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(TabPage.CONFIG) }

    var repoUrl by remember { mutableStateOf(Prefs.repo(ctx)) }
    var branch by remember { mutableStateOf(Prefs.branch(ctx)) }
    var token by remember { mutableStateOf(Prefs.token(ctx)) }
    var stDir by remember { mutableStateOf(Prefs.stDir(ctx)) }
    var backupDir by remember { mutableStateOf(Prefs.backupDir(ctx)) }
    var mode by remember { mutableStateOf(Prefs.mode(ctx)) }
    var localMode by remember { mutableStateOf(Prefs.localMode(ctx)) }
    var useGitPush by remember { mutableStateOf(Prefs.useGitPush(ctx)) }
    var scheduleLocalOnly by remember { mutableStateOf(Prefs.scheduleLocalOnly(ctx)) }
    var scheduleMode by remember { mutableStateOf(Prefs.scheduleMode(ctx)) }
    var keepLocalSecrets by remember { mutableStateOf(Prefs.keepLocalSecrets(ctx)) }
    var cloudScheduleMsg by remember { mutableStateOf<String?>(null) }
    var localScheduleMsg by remember { mutableStateOf<String?>(null) }
    var keepRemoteStr by remember { mutableStateOf(Prefs.keepRemote(ctx).toString()) }
    var keepGitStr by remember { mutableStateOf(Prefs.keepGitCommits(ctx).toString()) }
    var keepLocalStr by remember { mutableStateOf(Prefs.keepLocal(ctx).toString()) }
    var minutesStr by remember { mutableStateOf(Prefs.minutes(ctx).toString()) }
    var localMinutesStr by remember { mutableStateOf(Prefs.localMinutes(ctx).toString()) }

    var hasStoragePerm by remember { mutableStateOf(hasStoragePermission(ctx)) }
    var hasTermuxPerm by remember { mutableStateOf(hasTermuxPermission(ctx)) }
    var hasNotifyPerm by remember { mutableStateOf(hasNotificationPermission(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("就绪") }
    var uploadProgress by remember { mutableStateOf<Float?>(null) }
    var uploadProgressInfo by remember { mutableStateOf<UploadProgressInfo?>(null) }
    var activeUploadJob by remember { mutableStateOf<Job?>(null) }
    var activeUploadFile by remember { mutableStateOf<File?>(null) }
    var cancelRequestedByDelete by remember { mutableStateOf(false) }
    var termuxTestMsg by remember { mutableStateOf<String?>(null) }
    var termuxTesting by remember { mutableStateOf(false) }

    var backupNote by remember { mutableStateOf("") }
    var lastBackupTime by remember { mutableStateOf(Prefs.lastBackupTime(ctx)) }
    var lastBackupDesc by remember { mutableStateOf(Prefs.lastBackupDesc(ctx)) }

    var logs by remember { mutableStateOf(LogStore.load(ctx)) }
    var remoteGroups by remember { mutableStateOf<List<BackupGroup>>(emptyList()) }
    var gitCommits by remember { mutableStateOf<List<GitBackupCommit>>(emptyList()) }
    var localFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    var showGithub by remember { mutableStateOf(true) }
    var showTutorial by remember { mutableStateOf(false) }

    var pendingDeleteLocal by remember { mutableStateOf<File?>(null) }
    var pendingDeleteRemote by remember { mutableStateOf<BackupGroup?>(null) }
    var pendingDeleteGitCommit by remember { mutableStateOf<GitBackupCommit?>(null) }
    var pendingStRunningAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var alertError by remember { mutableStateOf<String?>(null) }
    var alertSuccess by remember { mutableStateOf<String?>(null) }

    val currentVersion = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0.0" }.getOrDefault("1.0.0")
    }
    var latestRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    var stScanStats by remember { mutableStateOf<Map<String, StDirItemStat>>(emptyMap()) }
    var scanningSt by remember { mutableStateOf(false) }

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
        hasNotifyPerm = hasNotificationPermission(ctx)
    }

    fun recordSuccess(desc: String) {
        Prefs.recordBackup(ctx, desc)
        lastBackupTime = Prefs.lastBackupTime(ctx)
        lastBackupDesc = desc
    }

    suspend fun checkAutoStatus(dirPath: String) {
        val normDir = normalizeBackupDir(dirPath)
        val statusFiles = listOf("auto_status_cloud.txt", "auto_status_local.txt", "auto_status.txt")
        for (fileName in statusFiles) {
            val autoStatusFile = File(normDir, fileName)
            if (!autoStatusFile.exists()) continue
            val autoMsg = withContext(Dispatchers.IO) { runCatching { autoStatusFile.readText().trim() }.getOrDefault("") }
            autoStatusFile.delete()
            if (autoMsg.isNotBlank()) {
                val tag = when (fileName) {
                    "auto_status_cloud.txt" -> "云端定时"
                    "auto_status_local.txt" -> "本地定时"
                    else -> "定时任务"
                }
                appendLog("${tag}结果: $autoMsg")
                if (autoMsg.startsWith("AUTO_FAIL")) {
                    val errTxt = autoMsg.removePrefix("AUTO_FAIL").trim()
                    alertError = "❌ 后台${tag}备份失败\n$errTxt"
                    UploadNotifier.showDone(ctx, "ST ${tag}备份失败", errTxt.take(80), isError = true)
                } else {
                    val okTxt = autoMsg.removePrefix("AUTO_OK").trim()
                    recordSuccess("${tag}备份")
                    alertSuccess = "✅ 后台${tag}备份已完成\n$okTxt"
                    UploadNotifier.showDone(ctx, "ST ${tag}备份成功", okTxt.take(80), isError = false)
                }
            }
        }
    }

    fun scanStDir() {
        if (scanningSt) return
        scope.launch {
            scanningSt = true
            try {
                refreshPermissions()
                if (!hasStoragePermission(ctx)) {
                    throw RuntimeException("未授予“所有文件访问权限”，无法读取扫描结果。")
                }
                val normDir = normalizeBackupDir(backupDir)
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val scanFile = File(outDir, "st_scan.txt")
                scanFile.delete()
                val stPath = stDir.trim()
                val pyScript = """
                    import os, sys
                    st_dir, out_file = sys.argv[1], sys.argv[2]
                    stats = {k: [0, 0] for k in ["chats", "characters", "worlds", "settings", "config", "images", "public", "vectors", "media"]}
                    media_exts = {".mp4", ".mkv", ".mov", ".webm", ".mp3", ".wav", ".ogg", ".flac", ".m4a"}
                    skip_dirs = {".git", "node_modules", "cache", "tmp"}
                    cfg = os.path.join(st_dir, "config.yaml")
                    if os.path.isfile(cfg):
                        stats["config"][0] += os.path.getsize(cfg)
                        stats["config"][1] += 1
                    data_dir = os.path.join(st_dir, "data")
                    if os.path.isdir(data_dir):
                        for root, dirs, files in os.walk(data_dir):
                            dirs[:] = [d for d in dirs if d not in skip_dirs]
                            rel = os.path.relpath(root, data_dir).replace("\\", "/").lower()
                            parts = rel.split("/")
                            for fn in files:
                                fp = os.path.join(root, fn)
                                try:
                                    sz = os.path.getsize(fp)
                                except Exception:
                                    sz = 0
                                ext = os.path.splitext(fn)[1].lower()
                                if fn.lower().endswith(".log") or fn.lower().endswith(".tmp") or fn.lower().endswith(".zip"):
                                    continue
                                if ext in media_exts:
                                    k = "media"
                                elif any(p in ("vectors", "vector", "embeddings") for p in parts) or "/user/files" in ("/" + rel) or "files" in parts:
                                    k = "vectors"
                                elif any(p in ("backgrounds", "assets", "thumbnails", "user avatars", "backups") for p in parts) or "/user/images" in ("/" + rel):
                                    k = "images"
                                elif "chats" in parts:
                                    k = "chats"
                                elif "characters" in parts:
                                    k = "characters"
                                elif "worlds" in parts:
                                    k = "worlds"
                                else:
                                    k = "settings"
                                stats[k][0] += sz
                                stats[k][1] += 1
                    for sub in ("themes", "css", "scripts"):
                        pdir = os.path.join(st_dir, "public", sub)
                        if os.path.isdir(pdir):
                            for root, dirs, files in os.walk(pdir):
                                dirs[:] = [d for d in dirs if d not in skip_dirs]
                                for fn in files:
                                    fp = os.path.join(root, fn)
                                    try:
                                        sz = os.path.getsize(fp)
                                    except Exception:
                                        sz = 0
                                    ext = os.path.splitext(fn)[1].lower()
                                    k = "media" if ext in media_exts else "public"
                                    stats[k][0] += sz
                                    stats[k][1] += 1
                    with open(out_file, "w", encoding="utf-8") as f:
                        for k, (b, c) in stats.items():
                            f.write(f"{k}|{b}|{c}\n")
                """.trimIndent()
                val cmd = """
                    ST_DIR=${shellQuote(stPath)}
                    OUT_FILE=${shellQuote(scanFile.absolutePath)}
                    if command -v python3 >/dev/null 2>&1; then
                      python3 - "${'$'}ST_DIR" "${'$'}OUT_FILE" <<'PYEOF'
$pyScript
PYEOF
                    else
                      echo "NO_PYTHON" > "${'$'}OUT_FILE"
                    fi
                """.trimIndent()
                TermuxRunner.runBash(ctx, cmd)
                val ok = waitForFile(scanFile, 20000L)
                if (!ok) throw RuntimeException("扫描酒馆目录超时，请确认 Termux 后台未被清理。")
                val lines = withContext(Dispatchers.IO) { scanFile.readLines() }
                if (lines.any { it.contains("NO_PYTHON") }) {
                    throw RuntimeException("Termux 未安装 python3，无法扫描。\n请先在 Termux 运行：pkg install -y python")
                }
                val parsed = mutableMapOf<String, StDirItemStat>()
                lines.forEach { line ->
                    val segs = line.trim().split("|")
                    if (segs.size == 3) {
                        val k = segs[0]
                        val bytes = segs[1].toLongOrNull() ?: 0L
                        val cnt = segs[2].toIntOrNull() ?: 0
                        parsed[k] = StDirItemStat(key = k, label = k, pathHint = "", desc = "", bytes = bytes, fileCount = cnt)
                    }
                }
                stScanStats = parsed
                appendLog("已扫描酒馆目录实际体积")
            } catch (e: Exception) {
                showFailure("扫描酒馆目录", e)
            } finally {
                scanningSt = false
            }
        }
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
            localMode = localMode,
            useGitPush = useGitPush,
            scheduleLocalOnly = scheduleLocalOnly,
            scheduleMode = scheduleMode,
            keepLocalSecrets = keepLocalSecrets,
            keepRemote = keepRemoteStr.toIntOrNull() ?: 5,
            keepGitCommits = (keepGitStr.toIntOrNull() ?: 10).coerceIn(1, 50),
            keepLocal = keepLocalStr.toIntOrNull() ?: 10,
            minutes = (minutesStr.toIntOrNull() ?: 1440).coerceAtLeast(15),
            localMinutes = (localMinutesStr.toIntOrNull() ?: 60).coerceAtLeast(15)
        )
        status = "配置已保存"
        return normDir
    }

    suspend fun isSillyTavernRunning(outDir: File): Boolean {
        val checkFile = File(outDir, "st_check.txt")
        checkFile.delete()
        val cmd = "if pgrep -f 'server\\.js' >/dev/null 2>&1; then echo RUNNING; else echo STOPPED; fi > ${shellQuote(checkFile.absolutePath)}"
        TermuxRunner.runBash(ctx, cmd)
        val ok = waitForFile(checkFile, 6000L)
        if (!ok) return false
        return withContext(Dispatchers.IO) { checkFile.readText().contains("RUNNING") }
    }

    fun runWithStCheck(actionAfterConfirm: () -> Unit) {
        if (busy) return
        scope.launch {
            val outDir = File(saveConfig())
            if (!outDir.exists()) outDir.mkdirs()
            val running = runCatching { isSillyTavernRunning(outDir) }.getOrDefault(false)
            if (running) {
                pendingStRunningAction = actionAfterConfirm
            } else {
                actionAfterConfirm()
            }
        }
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
                            GitHubApi.listGitCommits(repoUrl, branch, token, (keepGitStr.toIntOrNull() ?: 10).coerceIn(1, 50))
                        } catch (e: Exception) {
                            appendLog("Git 记录读取失败: ${e.message}")
                            emptyList()
                        }
                    } else emptyList()
                }
                remoteGroups = groups
                gitCommits = commits
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
                checkAutoStatus(normDir)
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
                        token = token.trim(),
                        note = backupNote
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
                    timeoutMs = 15 * 60 * 1000L,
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
                    backupNote = ""
                    "✅ Git 增量同步完成：$msg"
                }
                recordSuccess("Git 增量 ($mode)")
                appendLog(status)
                alertSuccess = status
                UploadNotifier.showDone(ctx, "ST Git 增量同步完成", status, isError = false)
                gitCommits = withContext(Dispatchers.IO) {
                    runCatching { GitHubApi.listGitCommits(repoUrl, branch, token) }.getOrDefault(gitCommits)
                }
            } catch (_: CancellationException) {
                val cleanCmd = if (cancelRequestedByDelete) {
                    "pkill -f 'st_git_mirror|run_git_push.sh' >/dev/null 2>&1 || true; rm -rf \"${'$'}HOME/.st_git_mirror\""
                } else {
                    "pkill -f 'st_git_mirror|run_git_push.sh' >/dev/null 2>&1 || true"
                }
                runCatching { TermuxRunner.runBash(ctx, cleanCmd) }
                if (cancelRequestedByDelete) {
                    val outDir = File(normDir)
                    withContext(Dispatchers.IO + NonCancellable) {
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

    fun executeRollbackGit(commitSha: String? = null) {
        if (busy) return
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
                val effectiveMode = if (canUpload) mode else localMode
                val localKeepSec = !canUpload && keepLocalSecrets

                withContext(Dispatchers.IO) {
                    ScriptGen.writePackScript(
                        outDir = outDir,
                        stDir = stDir.trim(),
                        mode = effectiveMode,
                        needSplit = canUpload,
                        splitBytes = splitBytes,
                        keepSecrets = localKeepSec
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
                    timeoutMs = 15 * 60 * 1000L,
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
                                scope.launch(Dispatchers.Main) { status = msg }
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
                                    if (!GitHubApi.isUploadAborted()) uploadProgressInfo = info
                                }
                            }
                        )
                    }

                    if (outcome.hadRetry) appendLog("本次上传发生过重试，已成功完成")

                    withContext(Dispatchers.IO) { cleanupLocal(normDir, keepLocal) }
                    status = "✅ 打包并上传成功：$zipName（${parts.size} 个分卷）"
                    recordSuccess("分卷上传 ($mode)")
                    appendLog("上传成功: ${parts.joinToString(", ").take(200)}")
                    alertSuccess = status
                    UploadNotifier.showDone(ctx, "ST 云端备份完成", "$zipName（${parts.size} 分卷）", isError = false)
                    remoteGroups = withContext(Dispatchers.IO) { GitHubApi.listGroups(repoUrl, branch, token) }
                } else {
                    withContext(Dispatchers.IO) { cleanupLocal(normDir, keepLocal) }
                    status = "✅ 本地备份成功：$zipName（单文件，不分卷）"
                    recordSuccess("本地备份 ($mode)")
                    appendLog("本地备份成功: $zipName")
                    alertSuccess = status
                    UploadNotifier.showDone(ctx, "ST 本地备份完成", zipName, isError = false)
                }

                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
            } catch (_: CancellationException) {
                runCatching { TermuxRunner.runBash(ctx, "pkill -f 'run_pack.sh|st_app_pack_tmp' >/dev/null 2>&1 || true") }
                UploadNotifier.cancel(ctx)
                if (cancelRequestedByDelete) {
                    val target = activeUploadFile
                    if (target != null) {
                        withContext(Dispatchers.IO + NonCancellable) {
                            val dir = target.parentFile
                            target.delete()
                            dir?.listFiles { f -> f.name.startsWith(target.name + ".part") || f.name == "${target.name}.upload.json" }
                                ?.forEach { it.delete() }
                        }
                        localFiles = withContext(Dispatchers.IO + NonCancellable) { listLocalBackups(target.parentFile?.absolutePath ?: normDir) }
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

    fun executeRollbackRemote(group: BackupGroup) {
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
                    status = "✅ 云端回滚完成，请重启 SillyTavern"
                } else {
                    throw RuntimeException(msg)
                }
                appendLog(msg)
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
            } catch (e: Exception) {
                showFailure("云端回滚", e)
            } finally {
                busy = false
            }
        }
    }

    fun executeRollbackLocal(file: File) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val restoreZip = File(outDir, "restore.zip")
                status = "正在准备本地回滚 ${file.name}..."
                appendLog("开始本地回滚: ${file.name}")
                withContext(Dispatchers.IO) {
                    file.copyTo(restoreZip, overwrite = true)
                    ScriptGen.writeRestoreScript(outDir, stDir.trim())
                }

                val done = File(outDir, "restore_done.txt")
                done.delete()
                val restoreLog = File(outDir, "restore_run.log")
                restoreLog.delete()

                status = "正在调用 Termux 回滚..."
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
                    status = "✅ 本地回滚完成，请重启 SillyTavern"
                } else {
                    throw RuntimeException(msg)
                }
                appendLog(msg)
            } catch (e: Exception) {
                showFailure("本地回滚", e)
            } finally {
                uploadProgress = null
                busy = false
            }
        }
    }

    fun uploadLocal(file: File) {
        if (busy) return
        if (repoUrl.isBlank() || token.isBlank()) {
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
                            scope.launch(Dispatchers.Main) { status = msg }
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
                                if (!GitHubApi.isUploadAborted()) uploadProgressInfo = info
                            }
                        }
                    )
                }

                if (outcome.hadRetry) appendLog("本次上传发生过重试，已成功完成")

                status = "✅ 本地上传/续传完成：${file.name}"
                recordSuccess("本地续传上传")
                appendLog("上传本地备份成功: ${uploadNames.joinToString(", ").take(200)}")
                alertSuccess = status
                UploadNotifier.showDone(ctx, "ST 云端备份完成", "${file.name} 上传成功", isError = false)
                remoteGroups = withContext(Dispatchers.IO) { GitHubApi.listGroups(repoUrl, branch, token) }
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normalizeBackupDir(backupDir)) }
            } catch (_: CancellationException) {
                if (cancelRequestedByDelete) {
                    withContext(Dispatchers.IO + NonCancellable) {
                        val dir = file.parentFile
                        file.delete()
                        dir?.listFiles { f -> f.name.startsWith(file.name + ".part") || f.name == "${file.name}.upload.json" }
                            ?.forEach { it.delete() }
                    }
                    status = "已取消上传并删除本地备份：${file.name}"
                    appendLog(status)
                    UploadNotifier.cancel(ctx)
                    localFiles = withContext(Dispatchers.IO + NonCancellable) { listLocalBackups(normalizeBackupDir(backupDir)) }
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
                remoteGroups = withContext(Dispatchers.IO) { GitHubApi.listGroups(repoUrl, branch, token) }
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
                    outDir.listFiles { f -> f.name.startsWith(file.name + ".part") || f.name == "${file.name}.upload.json" }
                        ?.forEach { it.delete() }
                }
                status = "已删除本地备份 ${file.name}"
                appendLog("已删除本地备份: ${file.name}")
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(outDir.absolutePath) }
            } catch (e: Exception) {
                showFailure("删除本地备份", e)
            }
        }
    }

    fun setSchedule(localOnly: Boolean) {
        if (busy) return
        val targetMode = if (localOnly) localMode else mode
        val typeLabel = if (localOnly) "本地" else "云端"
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
                val minutes = if (localOnly) {
                    (localMinutesStr.toIntOrNull() ?: 60).coerceAtLeast(15)
                } else {
                    (minutesStr.toIntOrNull() ?: 1440).coerceAtLeast(15)
                }
                val keepRemote = keepRemoteStr.toIntOrNull() ?: 5
                val keepLocal = keepLocalStr.toIntOrNull() ?: 10

                withContext(Dispatchers.IO) {
                    ScriptGen.writeAutoScripts(
                        outDir = outDir,
                        stDir = stDir.trim(),
                        mode = targetMode,
                        repoUrl = if (localOnly) "" else repoUrl.trim(),
                        branch = branch.trim().ifBlank { "main" },
                        token = if (localOnly) "" else token.trim(),
                        keepRemote = keepRemote,
                        keepLocal = keepLocal,
                        useGitPush = useGitPush,
                        keepLocalSecrets = localOnly && keepLocalSecrets
                    )
                }

                val jobId = if (localOnly) 1002 else 1001
                val scriptName = if (localOnly) ".st_auto_local.sh" else ".st_auto_cloud.sh"
                val done = File(outDir, if (localOnly) "schedule_done_local.txt" else "schedule_done_cloud.txt")
                done.delete()
                val ms = minutes * 60L * 1000L
                val autoSrc = File(outDir, "run_auto.sh").absolutePath
                val jsSrc = File(outDir, "upload_clean.js").absolutePath
                val outDone = done.absolutePath

                val schedLog = File(outDir, if (localOnly) "schedule_run_local.log" else "schedule_run_cloud.log")
                schedLog.delete()
                val copyJsBlock = if (localOnly) {
                    "rm -f ${shellQuote(jsSrc)}"
                } else {
                    """
                    cp ${shellQuote(jsSrc)} "${'$'}HOME/.st_auto_upload.js"
                    chmod 700 "${'$'}HOME/.st_auto_upload.js"
                    rm -f ${shellQuote(jsSrc)}
                    """.trimIndent()
                }
                val cmd = """
                    exec > ${shellQuote(schedLog.absolutePath)} 2>&1
                    if ! command -v termux-job-scheduler >/dev/null 2>&1; then
                      echo "MISSING_TERMUX_API" > ${shellQuote(outDone)}
                      exit 0
                    fi
                    cp ${shellQuote(autoSrc)} "${'$'}HOME/$scriptName"
                    chmod 700 "${'$'}HOME/$scriptName"
                    rm -f ${shellQuote(autoSrc)}
                    $copyJsBlock
                    timeout 10 termux-job-scheduler --cancel --job-id $jobId >/dev/null 2>&1 || true
                    if ! timeout 12 termux-job-scheduler -s "${'$'}HOME/$scriptName" --job-id $jobId --period-ms $ms --network any --battery-not-low false --persisted true; then
                      echo "SCHED_FAIL" > ${shellQuote(outDone)}
                      exit 0
                    fi
                    echo SCHEDULE_OK > ${shellQuote(outDone)}
                """.trimIndent()

                val settingTxt = "正在设置每 $minutes 分钟${typeLabel}定时备份..."
                if (localOnly) localScheduleMsg = settingTxt else cloudScheduleMsg = settingTxt
                TermuxRunner.runBash(ctx, cmd)
                status = settingTxt
                val ok = waitForFile(done, 30000L)
                if (!ok) {
                    val tail = withContext(Dispatchers.IO) { if (schedLog.exists()) schedLog.readText().takeLast(300) else "" }
                    throw RuntimeException("设置${typeLabel}定时任务超时。\n请先在 Termux 里运行 termux-job-scheduler -p 测试是否卡住。\n日志：$tail")
                }
                val doneText = withContext(Dispatchers.IO) { done.readText().trim() }
                if (doneText.contains("MISSING_TERMUX_API")) {
                    throw RuntimeException("Termux 未安装 termux-api。\n请先在 Termux 执行：pkg install -y termux-api")
                }
                if (doneText.contains("SCHED_FAIL")) {
                    val tail = withContext(Dispatchers.IO) { if (schedLog.exists()) schedLog.readText().takeLast(400) else "" }
                    throw RuntimeException("termux-job-scheduler 执行失败或卡住。\n请确认：\n1. Termux 与 Termux:API 来自同一安装渠道（同为 GitHub 或同为 F-Droid）；\n2. 已给 Termux:API 开启自启动和无限制后台权限。\n详情：$tail")
                }
                val modeName = when (targetMode) { "core" -> "核心聊天"; "slim" -> "精简"; else -> "完整" }
                status = "✅ 已开启每 $minutes 分钟${typeLabel}自动备份（$modeName）"
                if (localOnly) localScheduleMsg = status else cloudScheduleMsg = status
                Toast.makeText(ctx, status, Toast.LENGTH_SHORT).show()
                UploadNotifier.showDone(ctx, "ST ${typeLabel}定时备份已开启", "每 $minutes 分钟（$modeName）", isError = false)
                appendLog(status)
            } catch (e: Exception) {
                val errMsg = "❌ ${e.message?.lineSequence()?.firstOrNull() ?: "设置失败"}"
                if (localOnly) localScheduleMsg = errMsg else cloudScheduleMsg = errMsg
                UploadNotifier.showDone(ctx, "ST ${typeLabel}定时设置失败", e.message?.take(80) ?: "失败", isError = true)
                showFailure("设置${typeLabel}定时备份", e)
            } finally {
                uploadProgress = null
                busy = false
            }
        }
    }

    fun cancelSchedule(localOnly: Boolean) {
        val typeLabel = if (localOnly) "本地" else "云端"
        scope.launch {
            try {
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val jobId = if (localOnly) 1002 else 1001
                val scriptName = if (localOnly) ".st_auto_local.sh" else ".st_auto_cloud.sh"
                val done = File(outDir, if (localOnly) "schedule_done_local.txt" else "schedule_done_cloud.txt")
                done.delete()
                val outDone = done.absolutePath
                val extraRm = if (localOnly) "" else " \"${'$'}HOME/.st_auto_upload.js\""
                val cmd = """
                    termux-job-scheduler --cancel --job-id $jobId >/dev/null 2>&1 || true
                    rm -f "${'$'}HOME/$scriptName"$extraRm
                    echo UNSCHEDULE_OK > ${shellQuote(outDone)}
                """.trimIndent()
                TermuxRunner.runBash(ctx, cmd)
                status = "正在取消${typeLabel}定时任务..."
                val ok = waitForFile(done, 15000L)
                if (!ok) throw RuntimeException("取消${typeLabel}定时超时，请检查 Termux 是否正常。")
                status = "✅ 已取消${typeLabel}定时备份"
                if (localOnly) localScheduleMsg = status else cloudScheduleMsg = status
                Toast.makeText(ctx, status, Toast.LENGTH_SHORT).show()
                appendLog(status)
            } catch (e: Exception) {
                val errMsg = "❌ ${e.message?.lineSequence()?.firstOrNull() ?: "取消失败"}"
                if (localOnly) localScheduleMsg = errMsg else cloudScheduleMsg = errMsg
                showFailure("取消${typeLabel}定时备份", e)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    refreshPermissions()
                    val norm = normalizeBackupDir(backupDir)
                    localFiles = withContext(Dispatchers.IO) { listLocalBackups(norm) }
                    checkAutoStatus(norm)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val norm = normalizeBackupDir(backupDir)
        if (norm != backupDir) backupDir = norm
        localFiles = withContext(Dispatchers.IO) { listLocalBackups(norm) }
        checkAutoStatus(norm)
        if (repoUrl.isNotBlank() && token.isNotBlank()) {
            refreshLists()
        }
        val (rel, err) = withContext(Dispatchers.IO) {
            GitHubApi.fetchLatestRelease(APP_UPDATE_REPO, token)
        }
        if (rel != null && isNewerVersion(rel.tagName, currentVersion)) {
            latestRelease = rel
            updateMsg = "🆕 发现新版本 ${rel.tagName}"
        } else if (err != null) {
            updateMsg = err
        }
    }

    // 前台每 5 秒自动检测后台定时任务是否完成，自动刷新日志、本地列表与弹窗
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(5000L)
            if (!busy) {
                val norm = normalizeBackupDir(backupDir)
                val hasStatus = listOf("auto_status_cloud.txt", "auto_status_local.txt", "auto_status.txt")
                    .any { File(norm, it).exists() }
                if (hasStatus) {
                    checkAutoStatus(norm)
                    localFiles = withContext(Dispatchers.IO) { listLocalBackups(norm) }
                }
            }
        }
    }

    // 检测到酒馆正在运行时的回滚确认弹窗
    pendingStRunningAction?.let { proceed ->
        AlertDialog(
            onDismissRequest = { pendingStRunningAction = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("⚠️ 检测到 SillyTavern 正在运行") },
            text = { Text("酒馆运行时直接覆盖 data 目录可能导致数据冲突或被内存缓存覆盖。\n\n建议先停止酒馆，再继续回滚。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingStRunningAction = null
                        scope.launch {
                            runCatching { TermuxRunner.runBash(ctx, "pkill -f 'server\\.js' >/dev/null 2>&1 || true") }
                            kotlinx.coroutines.delay(800)
                            proceed()
                        }
                    }
                ) { Text("停止酒馆并回滚") }
            },
            dismissButton = {
                TextButton(onClick = { pendingStRunningAction = null }) { Text("取消") }
            }
        )
    }

    // 成功弹窗
    alertSuccess?.let { msg ->
        AlertDialog(
            onDismissRequest = { alertSuccess = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("操作成功", color = PrimaryBlue, fontWeight = FontWeight.Bold) },
            text = { Text(msg, fontSize = 13.sp, lineHeight = 19.sp) },
            confirmButton = {
                TextButton(onClick = { alertSuccess = null }) { Text("好的") }
            }
        )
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

    // 删除确认：云端 ZIP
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
                            Box {
                                TabVectorIcon(tab = tab, color = itemColor, bgColor = navBg)
                                if (tab == TabPage.SETTINGS && latestRelease != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFF3B30))
                                    )
                                }
                            }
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
                            TabPage.DETAILS -> "📊 详情"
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
                Spacer(Modifier.width(5.dp))
                BadgeChip(if (hasStoragePerm) "文件✓" else "文件✗", hasStoragePerm)
                Spacer(Modifier.width(4.dp))
                BadgeChip(if (hasTermuxPerm) "Termux✓" else "Termux✗", hasTermuxPerm)
                Spacer(Modifier.width(4.dp))
                BadgeChip(if (hasNotifyPerm) "通知✓" else "通知✗", hasNotifyPerm)
            }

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
                        hasNotifyPerm = hasNotifyPerm,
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
                        onRequestTermux = { requestTermuxPermission(ctx) },
                        onExportConfig = {
                            val json = Prefs.exportConfigJson(
                                repo = repoUrl,
                                branch = branch,
                                stDir = stDir,
                                backupDir = backupDir,
                                mode = mode,
                                useGitPush = useGitPush,
                                keepRemote = keepRemoteStr.toIntOrNull() ?: 5,
                                keepLocal = keepLocalStr.toIntOrNull() ?: 10,
                                minutes = (minutesStr.toIntOrNull() ?: 1440).coerceAtLeast(15)
                            )
                            clipboard.setText(AnnotatedString(json))
                            Toast.makeText(ctx, "配置已导出到剪贴板（不含 Token）", Toast.LENGTH_SHORT).show()
                        },
                        onImportConfig = { raw ->
                            runCatching {
                                val o = JSONObject(raw.trim())
                                if (o.has("repo")) repoUrl = o.optString("repo")
                                if (o.has("branch")) branch = o.optString("branch", "main")
                                if (o.has("stDir")) stDir = o.optString("stDir")
                                if (o.has("backupDir")) backupDir = o.optString("backupDir")
                                if (o.has("mode")) mode = o.optString("mode", "slim")
                                if (o.has("useGitPush")) useGitPush = o.optBoolean("useGitPush", true)
                                if (o.has("keepRemote")) keepRemoteStr = o.optInt("keepRemote", 5).toString()
                                if (o.has("keepLocal")) keepLocalStr = o.optInt("keepLocal", 10).toString()
                                if (o.has("minutes")) minutesStr = o.optInt("minutes", 1440).toString()
                                saveConfig()
                                Toast.makeText(ctx, "配置已导入并保存", Toast.LENGTH_SHORT).show()
                            }.onFailure { e ->
                                alertError = "导入失败：JSON 格式不正确（${e.message}）"
                            }
                        }
                    )

                    TabPage.BACKUPS -> {
                        val lastSummary = if (lastBackupTime > 0L) {
                            "${formatTimeAgo(lastBackupTime)}${if (lastBackupDesc.isNotBlank()) " · $lastBackupDesc" else ""}"
                        } else ""
                        BackupsTab(
                            busy = busy,
                            canPauseUpload = activeUploadJob != null,
                            status = status,
                            lastBackupSummary = lastSummary,
                            backupNote = backupNote,
                            onBackupNoteChange = { backupNote = it },
                            uploadProgress = uploadProgress,
                            uploadProgressInfo = uploadProgressInfo,
                            githubConfigured = githubConfigured,
                            useGitPush = useGitPush,
                            keepLocalSecrets = keepLocalSecrets,
                            backupDirLabel = normalizeBackupDir(backupDir),
                            localFiles = localFiles,
                            remoteGroups = remoteGroups,
                            gitCommits = gitCommits,
                            onBackup = { doBackup(forceLocalOnly = false) },
                            onLocalBackup = { doBackup(forceLocalOnly = true) },
                            onGitPush = { doGitPush() },
                            onGitRollback = { runWithStCheck { executeRollbackGit(null) } },
                            onGitRollbackCommit = { sha -> runWithStCheck { executeRollbackGit(sha) } },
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
                            onRollbackLocal = { f -> runWithStCheck { executeRollbackLocal(f) } },
                            onUploadLocal = { uploadLocal(it) },
                            onDeleteLocal = { pendingDeleteLocal = it },
                            onRollbackRemote = { g -> runWithStCheck { executeRollbackRemote(g) } },
                            onDeleteRemote = { pendingDeleteRemote = it },
                            onDeleteGitCommit = { pendingDeleteGitCommit = it }
                        )
                    }

                    TabPage.DETAILS -> DetailsTab(
                        defaultMode = mode,
                        defaultKeepLocalSecrets = keepLocalSecrets,
                        localFiles = localFiles,
                        scanStats = stScanStats,
                        scanningSt = scanningSt,
                        onScanStDir = { scanStDir() },
                        onRefreshLocalFiles = {
                            scope.launch {
                                val norm = normalizeBackupDir(backupDir)
                                localFiles = withContext(Dispatchers.IO) { listLocalBackups(norm) }
                            }
                        }
                    )

                    TabPage.SETTINGS -> SettingsTab(
                        mode = mode,
                        onModeChange = { mode = it },
                        localMode = localMode,
                        onLocalModeChange = { localMode = it },
                        useGitPush = useGitPush,
                        onUseGitPushChange = { useGitPush = it },
                        keepLocalSecrets = keepLocalSecrets,
                        onKeepLocalSecretsChange = { keepLocalSecrets = it },
                        keepLocalStr = keepLocalStr,
                        onKeepLocalChange = { keepLocalStr = it },
                        keepRemoteStr = keepRemoteStr,
                        onKeepRemoteChange = { keepRemoteStr = it },
                        keepGitStr = keepGitStr,
                        onKeepGitChange = { keepGitStr = it.filter { ch -> ch.isDigit() } },
                        minutesStr = minutesStr,
                        onMinutesChange = { minutesStr = it.filter { ch -> ch.isDigit() } },
                        localMinutesStr = localMinutesStr,
                        onLocalMinutesChange = { localMinutesStr = it.filter { ch -> ch.isDigit() } },
                        cloudScheduleMsg = cloudScheduleMsg,
                        localScheduleMsg = localScheduleMsg,
                        termuxChannelStatus = remember(currentTab) { checkTermuxApiChannel(ctx) },
                        busy = busy,
                        logs = logs,
                        onSave = { saveConfig() },
                        onSetCloudSchedule = { setSchedule(localOnly = false) },
                        onCancelCloudSchedule = { cancelSchedule(localOnly = false) },
                        onSetLocalSchedule = { setSchedule(localOnly = true) },
                        onCancelLocalSchedule = { cancelSchedule(localOnly = true) },
                        onClearLogs = {
                            logs = emptyList()
                            LogStore.save(ctx, emptyList())
                            status = "日志已清空"
                        },
                        currentVersion = currentVersion,
                        latestRelease = latestRelease,
                        checkingUpdate = checkingUpdate,
                        updateMsg = updateMsg,
                        onCheckUpdate = {
                            if (!checkingUpdate) {
                                scope.launch {
                                    checkingUpdate = true
                                    updateMsg = "正在检查 GitHub 最新版本..."
                                    val (rel, err) = withContext(Dispatchers.IO) {
                                        GitHubApi.fetchLatestRelease(APP_UPDATE_REPO, token)
                                    }
                                    if (rel == null) {
                                        updateMsg = err ?: "未获取到 Release"
                                    } else if (isNewerVersion(rel.tagName, currentVersion)) {
                                        latestRelease = rel
                                        updateMsg = "🆕 发现新版本 ${rel.tagName}，点击下方前往下载"
                                    } else {
                                        latestRelease = null
                                        updateMsg = "✅ 当前已是最新版本 (v$currentVersion)"
                                    }
                                    checkingUpdate = false
                                }
                            }
                        },
                        onOpenRelease = { url ->
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    )
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
