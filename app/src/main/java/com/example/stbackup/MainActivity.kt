package com.example.stbackup

import android.Manifest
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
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
    var keepRemoteStr by remember { mutableStateOf(Prefs.keepRemote(ctx).toString()) }
    var keepLocalStr by remember { mutableStateOf(Prefs.keepLocal(ctx).toString()) }
    var minutesStr by remember { mutableStateOf(Prefs.minutes(ctx).toString()) }

    var hasStoragePerm by remember { mutableStateOf(hasStoragePermission(ctx)) }
    var hasTermuxPerm by remember { mutableStateOf(hasTermuxPermission(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("就绪") }

    var logs by remember { mutableStateOf(LogStore.load(ctx)) }
    var remoteGroups by remember { mutableStateOf<List<BackupGroup>>(emptyList()) }
    var localFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    var showGithub by remember { mutableStateOf(true) }
    var showTutorial by remember { mutableStateOf(false) }

    var pendingDeleteLocal by remember { mutableStateOf<File?>(null) }
    var pendingDeleteRemote by remember { mutableStateOf<BackupGroup?>(null) }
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
                remoteGroups = groups
                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
                status = "已刷新：云端 ${groups.size} 组，本地 ${localFiles.size} 份"
            } finally {
                busy = false
            }
        }
    }

    fun doBackup() {
        if (busy) return
        scope.launch {
            refreshPermissions()
            if (!hasStoragePermission(ctx)) {
                alertError = "❌ 无法备份：未授予“所有文件访问权限”。\n请先到系统设置允许本 App 访问所有文件。"
                status = "缺少文件访问权限"
                return@launch
            }
            val normDir = saveConfig()
            val canUpload = repoUrl.isNotBlank() && token.isNotBlank()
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

                // 本地保存不分卷；只有上传 GitHub 时才可能分卷
                withContext(Dispatchers.IO) {
                    ScriptGen.writePackScript(outDir, stDir.trim(), mode, needSplit = canUpload)
                }

                status = if (canUpload) "正在调用 Termux 打包（云端超30MB自动分卷）..." else "正在调用 Termux 本地打包（单文件不分卷）..."
                appendLog(status)
                TermuxRunner.runScript(ctx, File(outDir, "run_pack.sh").absolutePath)

                val packRes = waitForPackResult(latest, packErr, 10 * 60 * 1000L)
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
                    for ((i, part) in parts.withIndex()) {
                        status = "上传分卷 ${i + 1}/${parts.size}: $part"
                        val f = File(outDir, part)
                        if (!f.exists()) throw RuntimeException("找不到待上传的分卷文件：$part")
                        withContext(Dispatchers.IO) {
                            GitHubApi.uploadFile(repoUrl, branch, token, part, f)
                        }
                    }

                    status = "上传完成，清理旧云端备份..."
                    val keepRemote = keepRemoteStr.toIntOrNull() ?: 5
                    withContext(Dispatchers.IO) {
                        if (keepRemote > 0) {
                            val groups = GitHubApi.listGroups(repoUrl, branch, token)
                            groups.drop(keepRemote).forEach { g ->
                                g.files.forEach { rf ->
                                    GitHubApi.deleteFile(repoUrl, branch, token, rf)
                                }
                            }
                        }
                        cleanupLocal(normDir, keepLocal)
                    }
                    status = "✅ 打包并上传成功：$zipName"
                    appendLog("上传成功: ${parts.joinToString(", ")}")
                    remoteGroups = withContext(Dispatchers.IO) {
                        GitHubApi.listGroups(repoUrl, branch, token)
                    }
                } else {
                    withContext(Dispatchers.IO) {
                        cleanupLocal(normDir, keepLocal)
                    }
                    status = "✅ 本地备份成功：$zipName（单文件，不分卷）"
                    appendLog("本地备份成功: $zipName")
                }

                localFiles = withContext(Dispatchers.IO) { listLocalBackups(normDir) }
            } catch (e: Exception) {
                showFailure(if (canUpload) "打包上传" else "本地备份", e)
            } finally {
                busy = false
            }
        }
    }

    fun testTermux() {
        scope.launch {
            refreshPermissions()
            try {
                val normDir = saveConfig()
                val outDir = File(normDir)
                if (!outDir.exists()) outDir.mkdirs()
                val done = File(outDir, "termux_test.txt")
                done.delete()
                val cmd = "echo TERMUX_OK \$(date '+%Y-%m-%d %H:%M:%S') > ${shellQuote(done.absolutePath)}"
                TermuxRunner.runBash(ctx, cmd)
                status = "正在测试 Termux 调用..."
                val ok = waitForFile(done, 15000L)
                status = if (ok) {
                    val t = withContext(Dispatchers.IO) { done.readText().trim() }
                    appendLog("Termux 测试成功: $t")
                    "✅ Termux 正常：$t"
                } else {
                    appendLog("Termux 测试超时")
                    alertError = "❌ Termux 无响应。\n请确认：\n1. Termux 已开启 allow-external-apps=true；\n2. 已授予本 App Termux 调用权限；\n3. Termux 没有被系统后台清理。"
                    "❌ Termux 无响应"
                }
            } catch (e: Exception) {
                showFailure("Termux 测试", e)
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
        scope.launch {
            busy = true
            try {
                val outDir = file.parentFile ?: File(saveConfig())
                val parts = outDir.listFiles { f ->
                    f.isFile && f.name.startsWith(file.name + ".part")
                }?.sortedBy { it.name } ?: emptyList()

                val uploadList = if (parts.isNotEmpty()) parts else listOf(file)
                if (uploadList.any { it.length() > 35L * 1024 * 1024 }) {
                    throw RuntimeException("该本地备份超过 35MB 且没有分卷，无法直接通过 GitHub API 上传。\n请开启 GitHub 后重新打包（会自动分卷）。")
                }

                for ((i, f) in uploadList.withIndex()) {
                    status = "上传本地备份 ${i + 1}/${uploadList.size}: ${f.name}"
                    withContext(Dispatchers.IO) {
                        GitHubApi.uploadFile(repoUrl, branch, token, f.name, f)
                    }
                }
                status = "✅ 本地上传完成"
                appendLog("上传本地备份成功: ${uploadList.joinToString(", ") { it.name }}")
                remoteGroups = withContext(Dispatchers.IO) {
                    GitHubApi.listGroups(repoUrl, branch, token)
                }
            } catch (e: Exception) {
                showFailure("上传本地备份", e)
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
                    group.files.forEach { rf ->
                        GitHubApi.deleteFile(repoUrl, branch, token, rf)
                    }
                }
                status = "✅ 已删除云端备份 ${group.baseName}"
                appendLog("已删除云端备份: ${group.baseName}")
                remoteGroups = withContext(Dispatchers.IO) {
                    GitHubApi.listGroups(repoUrl, branch, token)
                }
            } catch (e: Exception) {
                showFailure("删除云端备份", e)
            } finally {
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
                        keepLocal = keepLocal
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
                        onRefreshPerm = { refreshPermissions() },
                        onRequestStorage = { requestStoragePermission(ctx) },
                        onRequestTermux = { requestTermuxPermission(ctx) }
                    )

                    TabPage.BACKUPS -> BackupsTab(
                        busy = busy,
                        status = status,
                        githubConfigured = githubConfigured,
                        backupDirLabel = normalizeBackupDir(backupDir),
                        localFiles = localFiles,
                        remoteGroups = remoteGroups,
                        onBackup = { doBackup() },
                        onRefresh = { refreshLists() },
                        onGoConfig = { currentTab = TabPage.CONFIG },
                        onRollbackLocal = { rollbackLocal(it) },
                        onUploadLocal = { uploadLocal(it) },
                        onDeleteLocal = { pendingDeleteLocal = it },
                        onRollbackRemote = { rollbackRemote(it) },
                        onDeleteRemote = { pendingDeleteRemote = it }
                    )

                    TabPage.SETTINGS -> SettingsTab(
                        mode = mode,
                        onModeChange = { mode = it },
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
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("测试 Termux") }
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
                    OutlinedTextField(
                        value = token,
                        onValueChange = onTokenChange,
                        label = { Text("GitHub Token（Contents 读写权限）") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                    Button(
                        onClick = onSave,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("保存全部配置") }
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
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = TUTORIAL_TEXT,
                        modifier = Modifier.padding(12.dp),
                        fontSize = 12.sp,
                        color = onSurface,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
fun BackupsTab(
    busy: Boolean,
    status: String,
    githubConfigured: Boolean,
    backupDirLabel: String,
    localFiles: List<File>,
    remoteGroups: List<BackupGroup>,
    onBackup: () -> Unit,
    onRefresh: () -> Unit,
    onGoConfig: () -> Unit,
    onRollbackLocal: (File) -> Unit,
    onUploadLocal: (File) -> Unit,
    onDeleteLocal: (File) -> Unit,
    onRollbackRemote: (BackupGroup) -> Unit,
    onDeleteRemote: (BackupGroup) -> Unit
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
                        text = if (busy) "处理中..." else if (githubConfigured) "🚀 立即打包并上传" else "🚀 立即本地备份",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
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
                Text(
                    "状态：$status",
                    modifier = Modifier.padding(10.dp),
                    fontSize = 13.sp,
                    color = onSurface
                )
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("📱 本地备份（${localFiles.size} 份）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface)
            Text("目录：$backupDirLabel（本地保存不分卷）", fontSize = 11.sp, color = variant)
            if (localFiles.isEmpty()) {
                Text("目录下暂无本地备份，点上方按钮立即备份。", fontSize = 13.sp, color = variant)
            } else {
                localFiles.forEach { file ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(file.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(String.format(Locale.US, "%.2f MB", file.length() / 1024.0 / 1024.0), fontSize = 12.sp, color = variant)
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
                                ) { Text("上传", fontSize = 12.sp) }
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("☁️ 云端备份（${remoteGroups.size} 组）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface)
            Text("云端超 30MB 自动分卷；点“回滚”会自动下载所有分卷并合并还原。", fontSize = 11.sp, color = variant)
            if (!githubConfigured) {
                Text("未配置 GitHub，当前为仅本地模式。到“配置”填写仓库和 Token 后即可查看云端备份。", fontSize = 13.sp, color = variant)
            } else if (remoteGroups.isEmpty()) {
                Text("暂无云端备份，或点“刷新列表”。", fontSize = 13.sp, color = variant)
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

@Composable
fun SettingsTab(
    mode: String,
    onModeChange: (String) -> Unit,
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("精简（推荐）", mode == "slim") { onModeChange("slim") }
                ModeChip("完整（含媒体）", mode == "full") { onModeChange("full") }
            }
            Text(
                if (mode == "slim") "跳过音视频、附件、向量缓存；保留聊天、预设、世界书、美化、柏宝书摘要记忆。"
                else "包含媒体附件；本地保存仍为单文件，云端上传时超30MB自动分卷。",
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
            Button(
                onClick = onSave,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("保存设置") }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📋 运行日志（${logs.size}/100）", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface, modifier = Modifier.weight(1f))
                TextButton(onClick = onClearLogs, contentPadding = PaddingValues(0.dp)) {
                    Text("清空", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            Text("仅保留最近 100 条日志。", fontSize = 11.sp, color = variant)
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
            "❌ ${action}失败：网络连接失败或超时。\n请检查 Wi-Fi/流量、代理或 VPN 是否影响访问 GitHub。\n\n详情：$raw"

        low.contains("401") || low.contains("bad credentials") || low.contains("requires authentication") ->
            "❌ ${action}失败：GitHub Token 无效或已过期。\n请重新生成 Token，确认复制完整且有 repo / Contents 读写权限。\n\n详情：$raw"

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

/* ---------------- GitHub ---------------- */

object GitHubApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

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

    fun uploadFile(repoUrl: String, branch: String, token: String, fileName: String, file: File) {
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val bytes = file.readBytes()
        if (bytes.size > 35 * 1024 * 1024) {
            throw RuntimeException("单文件 ${bytes.size / 1024 / 1024}MB 过大，应不超过 30MB 分卷")
        }
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val json = JSONObject().apply {
            put("message", "ST backup $fileName")
            put("content", b64)
            put("branch", br)
        }.toString()
        val url = "https://api.github.com/repos/$owner/$repo/contents/backups/$fileName"
        val builder = Request.Builder().url(url)
            .put(json.toRequestBody("application/json".toMediaType()))
        headers(token).forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw RuntimeException("上传失败 ${resp.code}: ${body.take(300)}")
        }
    }

    fun deleteFile(repoUrl: String, branch: String, token: String, rf: RemoteFile) {
        val (owner, repo) = parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val url = "https://api.github.com/repos/$owner/$repo/contents/backups/${rf.name}"
        val json = JSONObject().apply {
            put("message", "Delete ST backup ${rf.name}")
            put("sha", rf.sha)
            put("branch", br)
        }.toString()
        val builder = Request.Builder().url(url)
            .delete(json.toRequestBody("application/json".toMediaType()))
        headers(token).forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw RuntimeException("删除失败 ${resp.code}: ${body.take(300)}")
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

/* ---------------- 脚本生成 ---------------- */

object ScriptGen {
    fun writePackScript(outDir: File, stDir: String, mode: String, needSplit: Boolean) {
        outDir.mkdirs()
        val splitBlock = if (needSplit) {
            """
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
PARTS="${'$'}ZIP_NAME"
SPLIT_BYTES=31457280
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
rm -f "${'$'}ERR_FILE"
set -euo pipefail
trap 'code=${'$'}?; tail_msg=${'$'}(tail -n 3 "${'$'}OUT_DIR/pack_run.log" 2>/dev/null | tr "\n" " "); echo "Termux 打包脚本失败(退出码 ${'$'}code): ${'$'}tail_msg" > "${'$'}ERR_FILE"' ERR
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
TMP="${'$'}HOME/.st_app_pack_tmp"
rm -rf "${'$'}TMP"
mkdir -p "${'$'}TMP/data" "${'$'}TMP/public"
EXCLUDES=(--exclude='*.log' --exclude='.git/' --exclude='node_modules/' --exclude='cache/' --exclude='tmp/' --exclude='*.tmp' --exclude='*.zip' --exclude='secrets.json' --exclude='secrets*.json')
if [ "${'$'}MODE" = "slim" ]; then
  EXCLUDES+=(--exclude='*.mp4' --exclude='*.mkv' --exclude='*.mov' --exclude='*.webm' --exclude='*.mp3' --exclude='*.wav' --exclude='*.ogg' --exclude='*.flac' --exclude='*.m4a' --exclude='vectors/' --exclude='vector/' --exclude='embeddings/' --exclude='user/files/' --exclude='files/')
fi
if command -v rsync >/dev/null 2>&1; then
  rsync -a --delete "${'$'}{EXCLUDES[@]}" "${'$'}ST_DIR/data/" "${'$'}TMP/data/"
else
  cp -a "${'$'}ST_DIR/data/." "${'$'}TMP/data/"
fi
[ -f "${'$'}ST_DIR/config.yaml" ] && cp -f "${'$'}ST_DIR/config.yaml" "${'$'}TMP/config.yaml"
for sub in themes css scripts; do
  if [ -d "${'$'}ST_DIR/public/${'$'}sub" ]; then
    mkdir -p "${'$'}TMP/public/${'$'}sub"
    if command -v rsync >/dev/null 2>&1; then
      rsync -a --delete "${'$'}{EXCLUDES[@]}" "${'$'}ST_DIR/public/${'$'}sub/" "${'$'}TMP/public/${'$'}sub/"
    else
      cp -a "${'$'}ST_DIR/public/${'$'}sub/." "${'$'}TMP/public/${'$'}sub/"
    fi
  fi
done
if [ -d "${'$'}ST_DIR/plugins" ]; then
  mkdir -p "${'$'}TMP/plugins"
  if command -v rsync >/dev/null 2>&1; then
    rsync -a --delete --exclude='node_modules/' --exclude='.git/' "${'$'}ST_DIR/plugins/" "${'$'}TMP/plugins/" || true
  else
    cp -a "${'$'}ST_DIR/plugins/." "${'$'}TMP/plugins/" || true
  fi
fi
[ -f "${'$'}ST_DIR/public/index.html" ] && cp -f "${'$'}ST_DIR/public/index.html" "${'$'}TMP/public/index.html"
TS=${'$'}(date '+%Y%m%d_%H%M%S')
ZIP_NAME="st_backup_${'$'}{TS}.zip"
ZIP_PATH="${'$'}OUT_DIR/${'$'}ZIP_NAME"
(cd "${'$'}TMP" && zip -qr "${'$'}ZIP_PATH" .)
rm -rf "${'$'}TMP"
$splitBlock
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

    fun writeAutoScripts(
        outDir: File,
        stDir: String,
        mode: String,
        repoUrl: String,
        branch: String,
        token: String,
        keepRemote: Int,
        keepLocal: Int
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

        val autoSplitBlock = if (canCloud) {
            """
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
PARTS="${'$'}ZIP_NAME"
SPLIT_BYTES=31457280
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

        val autoSh = """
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
mkdir -p "${'$'}TMP/data" "${'$'}TMP/public"
EXCLUDES=(--exclude='*.log' --exclude='.git/' --exclude='node_modules/' --exclude='cache/' --exclude='tmp/' --exclude='*.tmp' --exclude='*.zip' --exclude='secrets.json' --exclude='secrets*.json')
if [ "${'$'}MODE" = "slim" ]; then
  EXCLUDES+=(--exclude='*.mp4' --exclude='*.mkv' --exclude='*.mov' --exclude='*.webm' --exclude='*.mp3' --exclude='*.wav' --exclude='*.ogg' --exclude='*.flac' --exclude='*.m4a' --exclude='vectors/' --exclude='vector/' --exclude='embeddings/' --exclude='user/files/' --exclude='files/')
fi
if command -v rsync >/dev/null 2>&1; then
  rsync -a --delete "${'$'}{EXCLUDES[@]}" "${'$'}ST_DIR/data/" "${'$'}TMP/data/"
else
  cp -a "${'$'}ST_DIR/data/." "${'$'}TMP/data/"
fi
[ -f "${'$'}ST_DIR/config.yaml" ] && cp -f "${'$'}ST_DIR/config.yaml" "${'$'}TMP/config.yaml"
for sub in themes css scripts; do
  if [ -d "${'$'}ST_DIR/public/${'$'}sub" ]; then
    mkdir -p "${'$'}TMP/public/${'$'}sub"
    if command -v rsync >/dev/null 2>&1; then
      rsync -a --delete "${'$'}{EXCLUDES[@]}" "${'$'}ST_DIR/public/${'$'}sub/" "${'$'}TMP/public/${'$'}sub/"
    else
      cp -a "${'$'}ST_DIR/public/${'$'}sub/." "${'$'}TMP/public/${'$'}sub/"
    fi
  fi
done
if [ -d "${'$'}ST_DIR/plugins" ]; then
  mkdir -p "${'$'}TMP/plugins"
  if command -v rsync >/dev/null 2>&1; then
    rsync -a --delete --exclude='node_modules/' --exclude='.git/' "${'$'}ST_DIR/plugins/" "${'$'}TMP/plugins/" || true
  else
    cp -a "${'$'}ST_DIR/plugins/." "${'$'}TMP/plugins/" || true
  fi
fi
[ -f "${'$'}ST_DIR/public/index.html" ] && cp -f "${'$'}ST_DIR/public/index.html" "${'$'}TMP/public/index.html"
TS=${'$'}(date '+%Y%m%d_%H%M%S')
ZIP_NAME="st_backup_${'$'}{TS}.zip"
ZIP_PATH="${'$'}OUT_DIR/${'$'}ZIP_NAME"
(cd "${'$'}TMP" && zip -qr "${'$'}ZIP_PATH" .)
rm -rf "${'$'}TMP"
$autoSplitBlock
printf '%s\n%s\n%s\n%s\n' "${'$'}ZIP_NAME" "${'$'}ZIP_PATH" "${'$'}PARTS" "${'$'}SIZE" > "${'$'}OUT_DIR/latest.txt"
node "${'$'}HOME/.st_auto_upload.js" || true
"""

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

async function uploadFile(filePath, fileName) {
  const buf = fs.readFileSync(filePath);
  const content = buf.toString('base64');
  await ghJson('https://api.github.com/repos/' + OWNER + '/' + REPO + '/contents/backups/' + encodeURIComponent(fileName), {
    method: 'PUT',
    headers: Object.assign({}, headers, { 'Content-Type': 'application/json' }),
    body: JSON.stringify({ message: 'ST auto backup ' + fileName, content, branch: BRANCH })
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

  for (const part of parts) {
    const fp = path.join(OUT, part);
    if (!fs.existsSync(fp)) throw new Error('缺少分卷 ' + fp);
    await uploadFile(fp, part);
  }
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
        Thread.sleep(1000)
    }
    false
}

suspend fun waitForPackResult(latest: File, errFile: File, timeoutMs: Long): String = withContext(Dispatchers.IO) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (errFile.exists() && errFile.length() > 0) {
            return@withContext "ERROR:" + runCatching { errFile.readText().trim() }.getOrDefault("Termux 打包失败")
        }
        if (latest.exists() && latest.length() > 0) return@withContext "OK"
        Thread.sleep(800)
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
    zips.drop(keep).forEach { old ->
        old.delete()
        dir.listFiles { f -> f.name.startsWith(old.name + ".part") }?.forEach { it.delete() }
    }
}