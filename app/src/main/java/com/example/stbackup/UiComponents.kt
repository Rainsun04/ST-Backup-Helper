package com.example.stbackup

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun TabVectorIcon(tab: TabPage, color: Color, bgColor: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val strokeWidth = w * 0.10f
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
                    moveTo(w * 0.22f, h * 0.42f)
                    lineTo(w * 0.22f, h * 0.84f)
                    lineTo(w * 0.78f, h * 0.84f)
                    lineTo(w * 0.78f, h * 0.42f)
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

            TabPage.DETAILS -> {
                val doc = Path().apply {
                    moveTo(w * 0.22f, h * 0.16f)
                    lineTo(w * 0.78f, h * 0.16f)
                    lineTo(w * 0.78f, h * 0.84f)
                    lineTo(w * 0.22f, h * 0.84f)
                    close()
                }
                drawPath(doc, color, style = stroke)
                listOf(0.36f to 0.64f, 0.52f to 0.54f, 0.68f to 0.68f).forEach { (y, endX) ->
                    drawLine(
                        color = color,
                        start = Offset(w * 0.34f, h * y),
                        end = Offset(w * endX, h * y),
                        strokeWidth = strokeWidth * 0.9f,
                        cap = StrokeCap.Round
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
    hasNotifyPerm: Boolean,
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
    onRequestTermux: () -> Unit,
    onExportConfig: () -> Unit,
    onImportConfig: (String) -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val clipboard = LocalClipboardManager.current
    var showImportDialog by remember { mutableStateOf(false) }
    var importInput by remember { mutableStateOf("") }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = surface,
            title = { Text("导入配置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("请粘贴之前导出的配置 JSON（不含 Token）：", fontSize = 12.sp, color = variant)
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = { importInput = it },
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        shape = RoundedCornerShape(10.dp)
                    )
                    TextButton(
                        onClick = { importInput = clipboard.getText()?.text ?: "" },
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("从剪贴板粘贴") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onImportConfig(importInput)
                    showImportDialog = false
                }) { Text("导入并保存") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("取消") }
            }
        )
    }

    if (!hasStoragePerm || !hasTermuxPerm || !hasNotifyPerm) {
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
                if (!hasNotifyPerm) {
                    Text("未开启通知权限，通知栏进度条无法显示（小米/澎湃OS 请在应用通知管理打开允许通知）。", fontSize = 13.sp, color = onSurface)
                    OutlinedButton(onClick = { requestNotificationPermission(ctx) }, shape = RoundedCornerShape(10.dp)) { Text("开启通知权限") }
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
            var baseSavedMsg by remember { mutableStateOf<String?>(null) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        onSave()
                        baseSavedMsg = "✅ 基础配置已保存"
                        Toast.makeText(ctx, "基础配置已保存", Toast.LENGTH_SHORT).show()
                    },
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
            if (!baseSavedMsg.isNullOrBlank()) {
                Text(baseSavedMsg!!, fontSize = 12.sp, color = PrimaryBlue)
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
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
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
                                Toast.makeText(ctx, "全部配置已保存", Toast.LENGTH_SHORT).show()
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
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = variant.copy(alpha = 0.2f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onExportConfig,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("📤 导出配置", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                importInput = clipboard.getText()?.text ?: ""
                                showImportDialog = true
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("📥 导入配置", fontSize = 12.sp) }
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
                        title = "第 1 步：Termux 准备工作（首次使用必做，做完以后不用再做）",
                        items = listOf(
                            "换源（若安装报错 404 时执行）：打开 Termux，点下方“复制”运行 termux-change-repo，按回车选主仓库，再用方向键选国内清华源（tuna）或官方源，空格选中后回车确认。",
                            "安装打包与同步工具：在 Termux 运行第二条命令，中途若提示 [Y/n] 输入 y 回车即可。",
                            "开启外部调用权限：继续在 Termux 运行第三条命令，让本 App 能自动指挥 Termux 干活。",
                            "授予三大手机权限：回到本页顶部，把“文件 ✓”“Termux ✓”“通知 ✓”都点亮成蓝色（小米/澎湃 OS 若跳到应用通知页，请打开允许通知）。",
                            "测试连通：核对“SillyTavern 根目录”（默认 ~/SillyTavern），点一下“测试 Termux”，按钮下方出现 ✅ Termux 正常 就大功告成。"
                        ),
                        commands = listOf(
                            "切换镜像源（可选）" to "termux-change-repo",
                            "安装必备工具" to "pkg update && pkg install -y zip unzip rsync git",
                            "开启外部调用" to "echo \"allow-external-apps=true\" >> ~/.termux/termux.properties && termux-reload-settings"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 2 步：GitHub 云端配置与配置导出/导入（只做本地备份可跳过）",
                        items = listOf(
                            "新建私有仓库：登录 GitHub → 右上角 + 号 → New repository → 强烈建议选 Private（私有），防止聊天记录被别人看到。创建后把仓库网址（https://github.com/用户名/仓库名）填进上方“仓库地址”，分支默认 main。",
                            "生成 Token（云端密码）：GitHub 头像 → Settings → 最底部 Developer settings → Personal access tokens → Tokens (classic) → Generate new token (classic) → 勾选 repo 权限 → 生成后立刻完整复制（ghp_ 开头，离开页面就看不到了）。",
                            "保存并验证：把 Token 粘进输入框（点右边“显示”可核对有没有粘错），点“保存全部配置”，再点“验证 Token”，看到 ✅ Token 有效且写入权限: 有 即可。",
                            "换机/重装不重填：点“📤 导出配置”会把路径、模式等设置复制为文本（已自动剔除 Token 保密），新手机点“📥 导入配置”粘贴即可恢复。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 3 步：三种打包模式与隐私保护（如何选择）",
                        items = listOf(
                            "核心聊天：只备份聊天记录、角色卡、世界书、预设和 config.yaml；跳过背景图、用户图片、插件和音视频，体积最小、速度最快。",
                            "精简（推荐）：保留聊天、角色卡、世界书、预设、美化主题和插件；仅跳过音视频、附件与向量缓存，日常最均衡。",
                            "完整：把媒体附件也一起打包，最全但体积最大。",
                            "隐私自动脱敏：所有模式都会自动排除 secrets*.json 主密钥文件，并自动清空备份副本里柏宝书等插件配置文件中的副 API 密钥（绝对不会改动你手机里正在用的原酒馆文件）。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 4 步：开始备份、备注、双进度条与随时暂停/删除",
                        items = listOf(
                            "Termux Git 增量同步（推荐）：第一次同步后，以后每次只上传改动过的文件（通常几秒完成）；同步前可在主按钮上方填一句“备份备注”（如：更新酒馆前），方便以后区分版本。",
                            "30MB 分卷 ZIP 上传：打包成 .zip 后每 30MB 自动切分上传，支持断点续传；上传时有“当前分卷 + 总体进度 + 网速”双进度条，并同步显示在手机通知栏。",
                            "纯本地备份 & 随时中断：只想存手机本地不传云端，直接点“📦 仅本地打包备份”；上传/同步过程中随时可点“⏸ 暂停上传”（保留进度）或“🗑 取消并删除”（立即停止并清理临时文件与通知栏）。",
                            "查看历史列表：主按钮下方会显示“上次备份时间与模式”；“本地备份 / 云端 Git 增量 / 云端分卷 ZIP”三大列表默认收起，点标题即可展开操作。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 5 步：安全回滚恢复与删除备份",
                        items = listOf(
                            "防覆盖保护：点任何“回滚”按钮时，App 会自动检测 SillyTavern 是否还在运行；若在运行会弹窗提醒，点“停止酒馆并回滚”即可安全继续，回滚完成后重新启动酒馆即可。",
                            "双重兜底：每次回滚前都会先在本地生成一份 st_pre_restore_*.zip 备份当前数据，且会自动保留你手机现有的 secrets*.json 密钥不丢失。",
                            "自由清理：本地备份、云端分卷 ZIP、以及云端 Git 历史提交都支持单独删除（删除历史 Git 提交也不会影响后续版本）。"
                        )
                    )
                    TutorialSectionCard(
                        title = "第 6 步：定时自动备份与检查更新",
                        items = listOf(
                            "定时准备工作（不用定时可跳过）：\n① 手机安装配套 App「Termux:API」（注意必须和 Termux 来自同一安装渠道，如都在 GitHub 或都在 F-Droid 下载，可在设置页直接看红/绿签名检测结果）；\n② 在 Termux 运行下方命令安装 termux-api（若定时选分卷 ZIP 上传才需额外装 nodejs）。",
                            "灵活定制定时：在“设置”页可单独选择定时任务用“核心聊天 / 精简 / 完整”哪种模式，以及选择“定时同步云端”还是“仅定时备份到本地”（最小间隔 15 分钟）。",
                            "防杀后台提醒：请在手机系统设置中，将 Termux、Termux:API 和本 App 的电池优化设为“无限制”，并开启自启动与后台弹出界面，避免锁屏后系统杀后台。",
                            "检查更新：打开 App 会自动联网检查 GitHub Release；有新版时底部“设置”图标会亮小红点，点“前往 Release 下载”即可直达新版发布页。"
                        ),
                        commands = listOf(
                            "安装定时依赖" to "pkg install -y termux-api",
                            "分卷定时可选" to "pkg install -y nodejs"
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun TutorialSectionCard(
    title: String,
    items: List<String>,
    commands: List<Pair<String, String>> = emptyList()
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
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
            commands.forEach { (label, cmd) ->
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(label, fontSize = 10.sp, color = variant)
                            Text(cmd, fontSize = 11.sp, color = onSurface)
                        }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(cmd))
                                Toast.makeText(ctx, "已复制：$label", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("📋 复制", fontSize = 11.sp) }
                    }
                }
            }
        }
    }
}

@Composable
fun BackupsTab(
    busy: Boolean,
    canPauseUpload: Boolean,
    status: String,
    lastBackupSummary: String,
    backupNote: String,
    onBackupNoteChange: (String) -> Unit,
    uploadProgress: Float?,
    uploadProgressInfo: UploadProgressInfo?,
    githubConfigured: Boolean,
    useGitPush: Boolean,
    keepLocalSecrets: Boolean,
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
            if (githubConfigured && useGitPush) {
                OutlinedTextField(
                    value = backupNote,
                    onValueChange = onBackupNoteChange,
                    label = { Text("本次备份备注（可选，如：更新酒馆前）") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    enabled = !busy
                )
            }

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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                    if (lastBackupSummary.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "上次备份：$lastBackupSummary",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (githubConfigured) {
                OutlinedButton(
                    onClick = onLocalBackup,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) { Text(if (keepLocalSecrets) "📦 仅本地打包备份（保留密钥）" else "📦 仅本地打包备份（不上传）") }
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
                    Text("状态：$status", fontSize = 13.sp, color = onSurface)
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
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = PrimaryBlue,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(uploadProgressInfo.totalLabel, fontSize = 11.sp, color = onSurface)
                        Spacer(Modifier.height(3.dp))
                        LinearProgressIndicator(
                            progress = uploadProgressInfo.totalFraction.coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = PrimaryBlueDeep,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                    } else if (uploadProgress != null) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = uploadProgress.coerceIn(0f, 1f),
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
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
                modifier = Modifier.fillMaxWidth().clickable { showLocal = !showLocal },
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
                                        Text(if (progress?.startsWith("待") == true) "续传" else "上传", fontSize = 12.sp)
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
                modifier = Modifier.fillMaxWidth().clickable { showGitRemote = !showGitRemote },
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
                                    Text(c.message, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                modifier = Modifier.fillMaxWidth().clickable { showZipRemote = !showZipRemote },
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
    localMode: String,
    onLocalModeChange: (String) -> Unit,
    useGitPush: Boolean,
    onUseGitPushChange: (Boolean) -> Unit,
    keepLocalSecrets: Boolean,
    onKeepLocalSecretsChange: (Boolean) -> Unit,
    keepLocalStr: String,
    onKeepLocalChange: (String) -> Unit,
    keepRemoteStr: String,
    onKeepRemoteChange: (String) -> Unit,
    keepGitStr: String,
    onKeepGitChange: (String) -> Unit,
    minutesStr: String,
    onMinutesChange: (String) -> Unit,
    localMinutesStr: String,
    onLocalMinutesChange: (String) -> Unit,
    cloudScheduleMsg: String?,
    localScheduleMsg: String?,
    termuxChannelStatus: String,
    busy: Boolean,
    logs: List<String>,
    onSave: () -> Unit,
    onSetCloudSchedule: () -> Unit,
    onCancelCloudSchedule: () -> Unit,
    onSetLocalSchedule: () -> Unit,
    onCancelLocalSchedule: () -> Unit,
    onClearLogs: () -> Unit,
    currentVersion: String,
    latestRelease: AppReleaseInfo?,
    checkingUpdate: Boolean,
    updateMsg: String?,
    onCheckUpdate: () -> Unit,
    onOpenRelease: (String) -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    var settingsSavedMsg by remember { mutableStateOf<String?>(null) }
    val settingsCtx = LocalContext.current

    // 1. 云端备份设置
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("☁️ 云端备份设置", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = onSurface)
            Text("云端打包模式（自动排除并脱敏密钥）", fontSize = 12.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ModeChip("核心聊天", mode == "core") { onModeChange("core") }
                ModeChip("精简（推荐）", mode == "slim") { onModeChange("slim") }
                ModeChip("完整", mode == "full") { onModeChange("full") }
            }
            Text(
                when (mode) {
                    "core" -> "仅保留聊天记录、角色卡、世界书、预设与 config.yaml；跳过大图/背景/插件/音视频。"
                    "slim" -> "跳过音视频、附件、向量缓存；保留聊天、预设、世界书、美化与插件。"
                    else -> "包含媒体附件；体积较大，建议配合 Git 增量使用。"
                },
                fontSize = 11.sp,
                color = variant
            )
            Text("云端上传方式", fontSize = 12.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("Termux Git 增量（推荐）", useGitPush) { onUseGitPushChange(true) }
                ModeChip("分卷 ZIP 上传", !useGitPush) { onUseGitPushChange(false) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = keepGitStr,
                    onValueChange = onKeepGitChange,
                    label = { Text("Git 提交显示条数") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = keepRemoteStr,
                    onValueChange = onKeepRemoteChange,
                    label = { Text("ZIP 保留组数") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
            HorizontalDivider(color = variant.copy(alpha = 0.2f))
            Text("⏰ 云端定时自动备份", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = onSurface)
            Text(
                termuxChannelStatus,
                fontSize = 11.sp,
                color = if (termuxChannelStatus.startsWith("✅")) PrimaryBlue else if (termuxChannelStatus.startsWith("❌")) MaterialTheme.colorScheme.error else variant
            )
            OutlinedTextField(
                value = minutesStr,
                onValueChange = onMinutesChange,
                label = { Text("定时间隔（分钟，最小15）") },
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
                    onClick = onSetCloudSchedule,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("开启云端定时") }
                OutlinedButton(
                    onClick = onCancelCloudSchedule,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("取消云端定时") }
            }
            if (!cloudScheduleMsg.isNullOrBlank()) {
                Text(
                    cloudScheduleMsg,
                    fontSize = 12.sp,
                    color = if (cloudScheduleMsg.startsWith("✅")) PrimaryBlue else MaterialTheme.colorScheme.error
                )
            }
        }
    }

    // 2. 本地备份设置
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("📱 本地备份设置", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = onSurface)
            Text("本地打包模式", fontSize = 12.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ModeChip("核心聊天", localMode == "core") { onLocalModeChange("core") }
                ModeChip("精简（推荐）", localMode == "slim") { onLocalModeChange("slim") }
                ModeChip("完整", localMode == "full") { onLocalModeChange("full") }
            }
            Text("本地备份密钥策略", fontSize = 12.sp, color = variant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeChip("排除密钥（安全）", !keepLocalSecrets) { onKeepLocalSecretsChange(false) }
                ModeChip("本地保留密钥", keepLocalSecrets) { onKeepLocalSecretsChange(true) }
            }
            Text(
                if (keepLocalSecrets) "本地打包与本地定时会保留 secrets*.json 与插件密钥，方便换机。"
                else "本地备份也会自动排除 secrets*.json 与插件副 API 密钥。",
                fontSize = 11.sp,
                color = variant
            )
            OutlinedTextField(
                value = keepLocalStr,
                onValueChange = onKeepLocalChange,
                label = { Text("本地保留份数") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
            HorizontalDivider(color = variant.copy(alpha = 0.2f))
            Text("⏰ 本地定时自动备份（不上传）", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = onSurface)
            Text(
                termuxChannelStatus,
                fontSize = 11.sp,
                color = if (termuxChannelStatus.startsWith("✅")) PrimaryBlue else if (termuxChannelStatus.startsWith("❌")) MaterialTheme.colorScheme.error else variant
            )
            OutlinedTextField(
                value = localMinutesStr,
                onValueChange = onLocalMinutesChange,
                label = { Text("本地定时间隔（分钟，最小15）") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PresetChip("15分") { onLocalMinutesChange("15") }
                PresetChip("30分") { onLocalMinutesChange("30") }
                PresetChip("1小时") { onLocalMinutesChange("60") }
                PresetChip("6小时") { onLocalMinutesChange("360") }
                PresetChip("24小时") { onLocalMinutesChange("1440") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSetLocalSchedule,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("开启本地定时") }
                OutlinedButton(
                    onClick = onCancelLocalSchedule,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("取消本地定时") }
            }
            if (!localScheduleMsg.isNullOrBlank()) {
                Text(
                    localScheduleMsg,
                    fontSize = 12.sp,
                    color = if (localScheduleMsg.startsWith("✅")) PrimaryBlue else MaterialTheme.colorScheme.error
                )
            }
            Button(
                onClick = {
                    onSave()
                    settingsSavedMsg = "✅ 设置已保存成功"
                    Toast.makeText(settingsCtx, "设置已保存成功", Toast.LENGTH_SHORT).show()
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) { Text("保存全部设置") }
            if (!settingsSavedMsg.isNullOrBlank()) {
                Text(settingsSavedMsg!!, fontSize = 12.sp, color = PrimaryBlue)
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = surface)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔄 检查更新", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onSurface)
                if (latestRelease != null) {
                    Spacer(Modifier.width(6.dp))
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFFF3B30)))
                }
                Spacer(Modifier.weight(1f))
                Text("当前 v$currentVersion", fontSize = 12.sp, color = variant)
            }
            if (!updateMsg.isNullOrBlank()) {
                Text(
                    updateMsg,
                    fontSize = 12.sp,
                    color = if (latestRelease != null) Color(0xFFFF3B30) else PrimaryBlue
                )
            }
            if (latestRelease != null && latestRelease.body.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        latestRelease.body.take(300),
                        modifier = Modifier.padding(8.dp),
                        fontSize = 11.sp,
                        color = variant,
                        lineHeight = 16.sp
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCheckUpdate,
                    enabled = !checkingUpdate,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) { Text(if (checkingUpdate) "检查中..." else "检查更新") }
                if (latestRelease != null) {
                    Button(
                        onClick = { onOpenRelease(latestRelease.htmlUrl) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("前往 Release 下载") }
                }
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
                modifier = Modifier.fillMaxWidth().clickable { showLogs = !showLogs },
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
