package com.example.stbackup

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val TERMUX_PERM = "com.termux.permission.RUN_COMMAND"
// 如需更换检查更新的 GitHub 仓库，修改此处 "用户名/仓库名"
const val APP_UPDATE_REPO = "Rainsun04/ST-Backup-Helper"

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

data class AppReleaseInfo(
    val tagName: String,
    val htmlUrl: String,
    val body: String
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
    DETAILS("详情"),
    SETTINGS("设置")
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

data class UploadProgressInfo(
    val partFraction: Float,
    val partLabel: String,
    val totalFraction: Float,
    val totalLabel: String,
    val speedText: String
)

// 主色：道奇蓝 #1E90FF
val PrimaryBlue = Color(0xFF1E90FF)
val PrimaryBlueDeep = Color(0xFF1565C0)
val BlueCapsuleDark = Color(0xFF172B47)
val BlueCapsuleLight = Color(0xFFD6EAF8)
val GrayUnselectedDark = Color(0xFF8B93A7)
val GrayUnselectedLight = Color(0xFF7A8294)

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

/* ---------------- 配置存储 ---------------- */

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
        localMode: String = mode,
        useGitPush: Boolean = true,
        scheduleLocalOnly: Boolean = false,
        scheduleMode: String = mode,
        keepLocalSecrets: Boolean = false,
        keepRemote: Int,
        keepGitCommits: Int = 10,
        keepLocal: Int,
        minutes: Int,
        localMinutes: Int = 60
    ) {
        sp(ctx).edit()
            .putString("repo", repo)
            .putString("branch", branch)
            .putString("token", token)
            .putString("stDir", stDir)
            .putString("backupDir", backupDir)
            .putString("mode", mode)
            .putString("localMode", localMode)
            .putBoolean("useGitPush", useGitPush)
            .putBoolean("scheduleLocalOnly", scheduleLocalOnly)
            .putString("scheduleMode", scheduleMode)
            .putBoolean("keepLocalSecrets", keepLocalSecrets)
            .putInt("keepRemote", keepRemote)
            .putInt("keepGitCommits", keepGitCommits)
            .putInt("keepLocal", keepLocal)
            .putInt("minutes", minutes)
            .putInt("localMinutes", localMinutes)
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
    fun localMode(ctx: Context) = sp(ctx).getString("localMode", mode(ctx)) ?: "slim"
    fun useGitPush(ctx: Context) = sp(ctx).getBoolean("useGitPush", true)
    fun scheduleLocalOnly(ctx: Context) = sp(ctx).getBoolean("scheduleLocalOnly", false)
    fun scheduleMode(ctx: Context) = sp(ctx).getString("scheduleMode", mode(ctx)) ?: "slim"
    fun keepLocalSecrets(ctx: Context) = sp(ctx).getBoolean("keepLocalSecrets", false)
    fun keepRemote(ctx: Context) = sp(ctx).getInt("keepRemote", 5)
    fun keepGitCommits(ctx: Context) = sp(ctx).getInt("keepGitCommits", 10)
    fun keepLocal(ctx: Context) = sp(ctx).getInt("keepLocal", 10)

    fun minutes(ctx: Context): Int {
        val sp = sp(ctx)
        return if (sp.contains("minutes")) {
            sp.getInt("minutes", 1440)
        } else {
            (sp.getInt("hours", 24) * 60).coerceAtLeast(15)
        }
    }

    fun localMinutes(ctx: Context): Int = sp(ctx).getInt("localMinutes", 60).coerceAtLeast(15)

    fun isDark(ctx: Context): Boolean = sp(ctx).getBoolean("isDark", true)
    fun setDark(ctx: Context, dark: Boolean) {
        sp(ctx).edit().putBoolean("isDark", dark).apply()
    }

    fun chunkSizeMb(ctx: Context): Int = 30
    fun setChunkSizeMb(ctx: Context, mb: Int) {
        sp(ctx).edit().putInt("chunkSizeMb", 30).apply()
    }

    fun lastBackupTime(ctx: Context): Long = sp(ctx).getLong("lastBackupTime", 0L)
    fun lastBackupDesc(ctx: Context): String = sp(ctx).getString("lastBackupDesc", "") ?: ""
    fun recordBackup(ctx: Context, desc: String) {
        sp(ctx).edit()
            .putLong("lastBackupTime", System.currentTimeMillis())
            .putString("lastBackupDesc", desc)
            .apply()
    }

    fun exportConfigJson(
        repo: String,
        branch: String,
        stDir: String,
        backupDir: String,
        mode: String,
        useGitPush: Boolean,
        keepRemote: Int,
        keepLocal: Int,
        minutes: Int
    ): String {
        return JSONObject().apply {
            put("repo", repo.trim())
            put("branch", branch.trim().ifBlank { "main" })
            put("stDir", stDir.trim())
            put("backupDir", normalizeBackupDir(backupDir))
            put("mode", mode)
            put("useGitPush", useGitPush)
            put("keepRemote", keepRemote)
            put("keepLocal", keepLocal)
            put("minutes", minutes.coerceAtLeast(15))
        }.toString(2)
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
        } catch (_: Exception) {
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

/* ---------------- 通知栏进度 ---------------- */

object UploadNotifier {
    private const val CHANNEL_ID = "st_backup_upload_v2"
    private const val NOTIFY_ID = 1001

    private fun ensureChannel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "备份与上传进度",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "显示本地打包与云端上传实时进度"
                setSound(null, null)
                enableVibration(false)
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

fun hasNotificationPermission(ctx: Context): Boolean {
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val enabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) nm.areNotificationsEnabled() else true
    if (!enabled) return false
    return if (Build.VERSION.SDK_INT >= 33) {
        ContextCompat.checkSelfPermission(ctx, "android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
    } else true
}

fun requestNotificationPermission(ctx: Context) {
    val opened = runCatching {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            putExtra("app_package", ctx.packageName)
            putExtra("app_uid", ctx.applicationInfo.uid)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!opened) {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }
    }
}

fun requestStoragePermission(ctx: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${ctx.packageName}")
            )
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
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

fun checkTermuxApiChannel(ctx: Context): String {
    val pm = ctx.packageManager
    val termuxInstalled = runCatching { pm.getPackageInfo("com.termux", 0); true }.getOrDefault(false)
    val apiInstalled = runCatching { pm.getPackageInfo("com.termux.api", 0); true }.getOrDefault(false)
    if (!termuxInstalled) return "⚠️ 未检测到 Termux（请确认 AndroidManifest 已加 <queries>）"
    if (!apiInstalled) return "⚠️ 未检测到 Termux:API App（不用定时可忽略）"
    val match = runCatching { pm.checkSignatures("com.termux", "com.termux.api") }.getOrDefault(-99)
    return when (match) {
        PackageManager.SIGNATURE_MATCH -> "✅ Termux 与 Termux:API 签名一致（同渠道）"
        PackageManager.SIGNATURE_NO_MATCH -> "❌ Termux 与 Termux:API 安装渠道不一致（签名不匹配，请从同一渠道重装 Termux:API）"
        else -> "⚠️ 无法校验签名（错误码 $match）"
    }
}

/* ---------------- 错误分类与通用工具 ---------------- */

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

fun formatTimeAgo(timeMs: Long): String {
    if (timeMs <= 0L) return "暂无备份记录"
    val diffSec = ((System.currentTimeMillis() - timeMs) / 1000L).coerceAtLeast(0L)
    val ago = when {
        diffSec < 60L -> "刚刚"
        diffSec < 3600L -> "${diffSec / 60L} 分钟前"
        diffSec < 86400L -> "${diffSec / 3600L} 小时前"
        else -> "${diffSec / 86400L} 天前"
    }
    val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timeMs))
    return "$fmt（$ago）"
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.getDefault(), "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.getDefault(), "%.2f GB", gb)
}

fun isNewerVersion(remoteTag: String, localVersion: String): Boolean {
    val rParts = remoteTag.trim().removePrefix("v").removePrefix("V").split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    val lParts = localVersion.trim().removePrefix("v").removePrefix("V").split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    val maxLen = maxOf(rParts.size, lParts.size)
    for (i in 0 until maxLen) {
        val r = rParts.getOrElse(i) { 0 }
        val l = lParts.getOrElse(i) { 0 }
        if (r != l) return r > l
    }
    return false
}

suspend fun waitForFile(file: File, timeoutMs: Long): Boolean = withContext(Dispatchers.IO) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (file.exists() && file.length() > 0) return@withContext true
        delay(500)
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

fun loadOrInitManifest(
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

fun saveManifest(manifestFile: File, manifest: UploadManifest) {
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

fun uploadProgressLabel(zipFile: File): String? {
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
