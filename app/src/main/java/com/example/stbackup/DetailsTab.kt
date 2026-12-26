package com.example.stbackup

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipFile

data class StDirItemStat(
    val key: String,
    val label: String,
    val pathHint: String,
    val desc: String,
    val bytes: Long = -1L,
    val fileCount: Int = -1
)

data class ZipEntryItem(
    val path: String,
    val size: Long,
    val time: Long
)

data class ZipFolderStat(
    val folder: String,
    val totalBytes: Long,
    val fileCount: Int
)

data class ZipCharacterCard(
    val name: String,
    val cardPath: String,
    val isPng: Boolean,
    val size: Long,
    val time: Long,
    val chatFiles: List<ZipEntryItem>
)

data class ZipUserPersona(
    val avatarFile: String,
    val avatarZipPath: String?,
    val name: String,
    val description: String,
    val isDefault: Boolean,
    val size: Long
)

data class ZipLatestChatMsg(
    val chatFileName: String,
    val sender: String,
    val sendDate: String,
    val content: String,
    val totalMessages: Int
)

data class ZipInspectResult(
    val fileName: String,
    val compressedBytes: Long,
    val totalUncompressedBytes: Long,
    val totalFiles: Int,
    val topFolders: List<ZipFolderStat>,
    val entries: List<ZipEntryItem>,
    val characters: List<ZipCharacterCard>,
    val presets: List<ZipEntryItem>,
    val worlds: List<ZipEntryItem>,
    val userPersonas: List<ZipUserPersona>
)

private enum class ZipCategoryTab(val title: String) {
    CHARACTERS("角色卡"),
    PRESETS("预设"),
    WORLDS("世界书"),
    USERS("User列表"),
    ALL("全部目录")
}

private suspend fun inspectZipFile(file: File): Result<ZipInspectResult> = withContext(Dispatchers.IO) {
    runCatching {
        val entries = mutableListOf<ZipEntryItem>()
        val folderBytes = linkedMapOf<String, Long>()
        val folderCounts = linkedMapOf<String, Int>()
        var totalUncompressed = 0L

        val rawCardEntries = mutableListOf<ZipEntryItem>()
        val chatsByFolder = linkedMapOf<String, MutableList<ZipEntryItem>>()
        val presets = mutableListOf<ZipEntryItem>()
        val worlds = mutableListOf<ZipEntryItem>()
        val userAvatarEntries = linkedMapOf<String, ZipEntryItem>()
        var settingsEntryPath: String? = null

        ZipFile(file).use { zip ->
            val enumEntries = zip.entries()
            while (enumEntries.hasMoreElements()) {
                val entry = enumEntries.nextElement()
                if (entry.isDirectory) continue
                val cleanPath = entry.name.trimStart('/')
                if (cleanPath.isBlank()) continue
                val sz = entry.size.coerceAtLeast(0L)
                totalUncompressed += sz
                val item = ZipEntryItem(path = cleanPath, size = sz, time = entry.time)
                entries.add(item)

                val parts = cleanPath.split('/')
                val groupKey = when {
                    parts.size >= 3 && parts[0] == "data" -> "${parts[0]}/${parts[1]}/${parts[2]}"
                    parts.size >= 2 -> "${parts[0]}/${parts[1]}"
                    else -> parts[0]
                }
                folderBytes[groupKey] = (folderBytes[groupKey] ?: 0L) + sz
                folderCounts[groupKey] = (folderCounts[groupKey] ?: 0) + 1

                val lower = cleanPath.lowercase()
                val fileName = parts.lastOrNull() ?: ""
                val fileLower = fileName.lowercase()

                when {
                    // 角色卡：只匹配 data/<user>/characters/<name>.png 或 .json（排除表情立绘子目录）
                    parts.size == 4 && parts[0].equals("data", true) && parts[2].equals("characters", true) &&
                        (fileLower.endsWith(".png") || fileLower.endsWith(".json")) -> {
                        rawCardEntries.add(item)
                    }
                    // 聊天记录：data/<user>/chats/<charName>/<chat>.jsonl
                    parts.size >= 5 && parts[0].equals("data", true) && parts[2].equals("chats", true) &&
                        fileLower.endsWith(".jsonl") -> {
                        val charFolder = parts[3]
                        chatsByFolder.getOrPut(charFolder) { mutableListOf() }.add(item)
                    }
                    // 世界书：data/<user>/worlds/
                    parts.size >= 4 && parts[0].equals("data", true) && parts[2].equals("worlds", true) -> {
                        worlds.add(item)
                    }
                    // 预设：presets / OpenAI Settings / TextGen Settings / KoboldAI Settings / NovelAI Settings / Context Settings / Instruct Settings / sysprompt
                    lower.contains("/presets/") ||
                        lower.contains("/openai settings/") ||
                        lower.contains("/textgen settings/") ||
                        lower.contains("/koboldai settings/") ||
                        lower.contains("/novelai settings/") ||
                        lower.contains("/context settings/") ||
                        lower.contains("/instruct settings/") ||
                        lower.contains("/sysprompt/") -> {
                        presets.add(item)
                    }
                    // User 头像：data/<user>/User Avatars/<file>
                    parts.size == 4 && parts[0].equals("data", true) && parts[2].equals("User Avatars", true) &&
                        (fileLower.endsWith(".png") || fileLower.endsWith(".jpg") || fileLower.endsWith(".jpeg") || fileLower.endsWith(".webp")) -> {
                        userAvatarEntries[fileName] = item
                    }
                    // 主 settings.json：data/<user>/settings.json
                    parts.size == 3 && parts[0].equals("data", true) && fileLower == "settings.json" -> {
                        if (settingsEntryPath == null || parts[1].equals("default-user", true)) {
                            settingsEntryPath = cleanPath
                        }
                    }
                }
            }

            // 解析 settings.json 里的 power_user.personas 与 persona_descriptions
            val personaNames = linkedMapOf<String, String>()
            val personaDescs = linkedMapOf<String, String>()
            var defaultPersona = ""
            settingsEntryPath?.let { sPath ->
                runCatching {
                    val sEntry = zip.getEntry(sPath) ?: return@runCatching
                    val text = zip.getInputStream(sEntry).bufferedReader(Charsets.UTF_8).readText()
                    val root = JSONObject(text)
                    val powerUser = root.optJSONObject("power_user")
                    if (powerUser != null) {
                        defaultPersona = powerUser.optString("default_persona")
                        val personasObj = powerUser.optJSONObject("personas")
                        if (personasObj != null) {
                            val keys = personasObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val v = personasObj.optString(k)
                                if (v.isNotBlank()) personaNames[k] = v
                            }
                        }
                        val descObj = powerUser.optJSONObject("persona_descriptions")
                        if (descObj != null) {
                            val keys = descObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val rawVal = descObj.opt(k)
                                val d = when (rawVal) {
                                    is JSONObject -> rawVal.optString("description")
                                    is String -> rawVal
                                    else -> ""
                                }
                                if (d.isNotBlank()) personaDescs[k] = d.trim()
                            }
                        }
                    }
                }
            }

            val allAvatarKeys = linkedSetOf<String>().apply {
                addAll(personaNames.keys)
                addAll(personaDescs.keys)
                addAll(userAvatarEntries.keys)
            }
            val userPersonas = allAvatarKeys.map { avatarKey ->
                val avItem = userAvatarEntries[avatarKey]
                val displayName = personaNames[avatarKey]?.takeIf { it.isNotBlank() }
                    ?: avatarKey.substringBeforeLast('.')
                val desc = personaDescs[avatarKey] ?: ""
                ZipUserPersona(
                    avatarFile = avatarKey,
                    avatarZipPath = avItem?.path,
                    name = displayName,
                    description = desc,
                    isDefault = defaultPersona == avatarKey,
                    size = avItem?.size ?: 0L
                )
            }.sortedWith(compareByDescending<ZipUserPersona> { it.isDefault }.thenBy { it.name.lowercase() })

            // 合并同名角色卡（优先保留 .png），并关联聊天记录
            val cardMap = linkedMapOf<String, ZipCharacterCard>()
            rawCardEntries.sortedBy { it.path }.forEach { entry ->
                val fn = entry.path.substringAfterLast('/')
                val baseName = fn.substringBeforeLast('.')
                val isPng = fn.lowercase().endsWith(".png")
                val existing = cardMap[baseName]
                if (existing == null || (!existing.isPng && isPng)) {
                    val chats = (chatsByFolder[baseName]
                        ?: chatsByFolder.entries.firstOrNull { it.key.equals(baseName, ignoreCase = true) }?.value
                        ?: emptyList())
                        .sortedByDescending { it.time }
                    cardMap[baseName] = ZipCharacterCard(
                        name = baseName,
                        cardPath = entry.path,
                        isPng = isPng,
                        size = entry.size,
                        time = entry.time,
                        chatFiles = chats
                    )
                }
            }

            val topFolders = folderBytes.entries
                .sortedByDescending { it.value }
                .take(8)
                .map { (k, v) -> ZipFolderStat(k, v, folderCounts[k] ?: 0) }

            return@runCatching ZipInspectResult(
                fileName = file.name,
                compressedBytes = file.length(),
                totalUncompressedBytes = totalUncompressed,
                totalFiles = entries.size,
                topFolders = topFolders,
                entries = entries.sortedBy { it.path },
                characters = cardMap.values.sortedBy { it.name.lowercase() },
                presets = presets.sortedBy { it.path.lowercase() },
                worlds = worlds.sortedBy { it.path.lowercase() },
                userPersonas = userPersonas
            )
        }
    }
}

private suspend fun loadZipImageThumbnail(zipFile: File, entryPath: String, maxSizePx: Int = 180): ImageBitmap? =
    withContext(Dispatchers.IO) {
        runCatching {
            ZipFile(zipFile).use { zip ->
                val entry = zip.getEntry(entryPath) ?: return@use null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                if (maxDim > maxSizePx) {
                    while (maxDim / (sample * 2) >= maxSizePx) {
                        sample *= 2
                    }
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap() }
            }
        }.getOrNull()
    }

private suspend fun loadLatestChatMessage(zipFile: File, chatEntryPath: String, fallbackCharName: String): ZipLatestChatMsg? =
    withContext(Dispatchers.IO) {
        runCatching {
            ZipFile(zipFile).use { zip ->
                val entry = zip.getEntry(chatEntryPath) ?: return@use null
                var count = 0
                var lastJsonLine: String? = null
                zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).useLines { seq ->
                    seq.forEach { raw ->
                        val t = raw.trim()
                        if (t.startsWith("{")) {
                            count++
                            lastJsonLine = t
                        }
                    }
                }
                val line = lastJsonLine ?: return@use null
                val obj = JSONObject(line)
                val sender = obj.optString("name").ifBlank {
                    if (obj.optBoolean("is_user", false)) "User" else fallbackCharName
                }
                val sendDate = obj.optString("send_date")
                val content = obj.optString("mes").ifBlank { obj.optString("swipe_info") }.trim()
                ZipLatestChatMsg(
                    chatFileName = chatEntryPath.substringAfterLast('/'),
                    sender = sender,
                    sendDate = sendDate,
                    content = content.ifBlank { "（该条消息内容为空）" },
                    totalMessages = (count - 1).coerceAtLeast(0)
                )
            }
        }.getOrNull()
    }

private data class ModeRuleItem(
    val key: String,
    val title: String,
    val path: String,
    val desc: String,
    val includedInCore: Boolean,
    val includedInSlim: Boolean,
    val includedInFull: Boolean,
    val tag: String
)

private val ST_MODE_RULES = listOf(
    ModeRuleItem("chats", "聊天记录", "data/*/chats/", "所有角色与群组的对话历史 JSONL", true, true, true, "核心"),
    ModeRuleItem("characters", "角色卡", "data/*/characters/", "所有角色卡 PNG/JSON 文件", true, true, true, "核心"),
    ModeRuleItem("worlds", "世界书", "data/*/worlds/", "Lorebook 世界设定条目", true, true, true, "核心"),
    ModeRuleItem("settings", "设置与预设", "data/*/settings.json、presets/、groups/", "酒馆面板设置、对话预设、正则与群组配置", true, true, true, "核心"),
    ModeRuleItem("config", "酒馆主配置", "config.yaml", "端口、白名单、基础运行配置", true, true, true, "核心"),
    ModeRuleItem("images", "背景与图片资产", "backgrounds/、user/images/、assets/、User Avatars/", "聊天背景图、用户头像、插图与缩略图", false, true, true, "精简+"),
    ModeRuleItem("public", "前端主题与脚本", "public/themes/、public/css/、public/scripts/", "自定义 UI 主题、CSS 美化与前端扩展脚本", false, true, true, "精简+"),
    ModeRuleItem("vectors", "向量库与附件", "vectors/、vector/、embeddings/、user/files/", "RAG 记忆向量索引与上传文档附件", false, false, true, "仅完整"),
    ModeRuleItem("media", "音视频大文件", "*.mp4 / mkv / mov / webm / mp3 / wav / flac", "聊天内嵌音频、语音与视频文件", false, false, true, "仅完整")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsTab(
    defaultMode: String,
    defaultKeepLocalSecrets: Boolean,
    localFiles: List<File>,
    scanStats: Map<String, StDirItemStat>,
    scanningSt: Boolean,
    onScanStDir: () -> Unit,
    onRefreshLocalFiles: () -> Unit
) {
    var modeSectionExpanded by remember { mutableStateOf(false) }
    var localSectionExpanded by remember { mutableStateOf(false) }

    var selectedMode by remember(defaultMode) { mutableStateOf(defaultMode) }
    var previewSecrets by remember(defaultKeepLocalSecrets) { mutableStateOf(defaultKeepLocalSecrets) }

    val cardColor = MaterialTheme.colorScheme.surface
    val subtleBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    val accentColors = listOf(
        PrimaryBlue,
        Color(0xFF10B981),
        Color(0xFFF59E0B),
        Color(0xFF8B5CF6),
        Color(0xFFEC4899),
        Color(0xFF06B6D4),
        Color(0xFFEF4444),
        Color(0xFF6366F1)
    )

    // ==================== 第一大块：酒馆备份模式文件可视化（默认折叠） ====================
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { modeSectionExpanded = !modeSectionExpanded }
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${if (modeSectionExpanded) "▾" else "▸"} 📂 酒馆模式文件可视化",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        if (modeSectionExpanded) "直观查看不同备份模式下包含与排除的酒馆文件"
                        else "点击展开查看各模式包含的文件与体积扫描",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    if (modeSectionExpanded) "收起" else "展开",
                    fontSize = 12.sp,
                    color = PrimaryBlue,
                    fontWeight = FontWeight.Medium
                )
            }

            if (modeSectionExpanded) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("core" to "核心聊天", "slim" to "精简", "full" to "完整").forEach { (m, label) ->
                        FilterChip(
                            selected = selectedMode == m,
                            onClick = { selectedMode = m },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(subtleBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("本地保留密钥视角", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (previewSecrets) "仅本地备份勾选“保留密钥”时：保留 secrets.json 与插件副 API 密钥"
                            else "默认/云端备份：排除 secrets.json 并自动脱敏 JSON 内 API 密钥",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = previewSecrets, onCheckedChange = { previewSecrets = it })
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onScanStDir,
                        enabled = !scanningSt,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (scanningSt) "正在扫描酒馆目录..." else "📊 扫描手机酒馆实际体积", fontSize = 12.sp)
                    }
                    if (scanStats.isNotEmpty()) {
                        val includedBytes = ST_MODE_RULES.sumOf { rule ->
                            val inc = when (selectedMode) {
                                "core" -> rule.includedInCore
                                "slim" -> rule.includedInSlim
                                else -> rule.includedInFull
                            }
                            if (inc) (scanStats[rule.key]?.bytes?.coerceAtLeast(0L) ?: 0L) else 0L
                        }
                        Text(
                            "预估约 ${formatBytes(includedBytes)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PrimaryBlue
                        )
                    }
                }

                val includedRules = ST_MODE_RULES.filter {
                    when (selectedMode) {
                        "core" -> it.includedInCore
                        "slim" -> it.includedInSlim
                        else -> it.includedInFull
                    }
                }
                val excludedRules = ST_MODE_RULES.filterNot { it in includedRules }

                val totalScannedIncludedBytes = includedRules.sumOf {
                    scanStats[it.key]?.bytes?.coerceAtLeast(0L) ?: 0L
                }.coerceAtLeast(1L)

                Text("✅ 本模式会备份的内容（${includedRules.size} 类）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Color(0xFF10B981))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    includedRules.forEach { rule ->
                        val stat = scanStats[rule.key]
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(subtleBg)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(rule.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                if (stat != null && stat.bytes >= 0L) {
                                    Text(
                                        "${formatBytes(stat.bytes)} · ${stat.fileCount} 文件",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = PrimaryBlue
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                BadgeChip(rule.tag, true)
                            }
                            Text(rule.path, fontSize = 11.sp, color = PrimaryBlue)
                            Text(rule.desc, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (stat != null && stat.bytes > 0L && totalScannedIncludedBytes > 1L) {
                                val ratio = (stat.bytes.toFloat() / totalScannedIncludedBytes.toFloat()).coerceIn(0.02f, 1f)
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                    color = PrimaryBlue,
                                    trackColor = MaterialTheme.colorScheme.surface
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(subtleBg)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (previewSecrets) "API 密钥与 secrets.json" else "API 密钥脱敏保护",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f)
                            )
                            BadgeChip(if (previewSecrets) "原样保留" else "自动脱敏", true)
                        }
                        Text(
                            if (previewSecrets) "data/*/secrets.json 及插件/柏宝书副 API 密钥将完整打包（仅限本地备份开启保留密钥时）"
                            else "自动跳过 secrets*.json，并清空其他 JSON 中的 apiKey / token / 副 API 密钥字段",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text("🚫 本模式会跳过/排除的内容", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    excludedRules.forEach { rule ->
                        val stat = scanStats[rule.key]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(subtleBg.copy(alpha = 0.35f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(rule.title, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Text(rule.path, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (stat != null && stat.bytes >= 0L) {
                                Text("省下 ${formatBytes(stat.bytes)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Text("已跳过", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(subtleBg.copy(alpha = 0.35f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("日志、缓存与依赖", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("*.log、.git/、node_modules/、cache/、tmp/、*.tmp、*.zip", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("始终跳过", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    // ==================== 第二大块：本地备份内容查看（默认折叠 + 分类可视化） ====================
    var selectedZipPath by remember(localFiles) {
        mutableStateOf(localFiles.firstOrNull()?.absolutePath ?: "")
    }
    val selectedZipFile = remember(selectedZipPath, localFiles) {
        localFiles.firstOrNull { it.absolutePath == selectedZipPath } ?: localFiles.firstOrNull()
    }
    var zipResult by remember { mutableStateOf<ZipInspectResult?>(null) }
    var zipError by remember { mutableStateOf<String?>(null) }
    var zipLoading by remember { mutableStateOf(false) }

    var activeCategory by remember(selectedZipFile) { mutableStateOf(ZipCategoryTab.CHARACTERS) }
    var charGridMode by remember { mutableStateOf(true) }
    var userGridMode by remember { mutableStateOf(true) }

    var selectedCard by remember(selectedZipFile) { mutableStateOf<ZipCharacterCard?>(null) }
    var selectedUserPersona by remember(selectedZipFile) { mutableStateOf<ZipUserPersona?>(null) }
    var selectedChatEntryPath by remember(selectedCard) { mutableStateOf(selectedCard?.chatFiles?.firstOrNull()?.path ?: "") }
    var latestChatMsg by remember { mutableStateOf<ZipLatestChatMsg?>(null) }
    var loadingChatMsg by remember { mutableStateOf(false) }

    var currentDir by remember(selectedZipFile) { mutableStateOf("") }
    var searchQuery by remember(selectedZipFile, activeCategory) { mutableStateOf("") }
    var pageIndex by remember(selectedZipFile, activeCategory, currentDir, searchQuery) { mutableIntStateOf(0) }

    LaunchedEffect(localSectionExpanded, selectedZipFile?.absolutePath, selectedZipFile?.lastModified()) {
        if (!localSectionExpanded) return@LaunchedEffect
        if (selectedZipFile == null) {
            zipResult = null
            zipError = null
            return@LaunchedEffect
        }
        zipLoading = true
        zipError = null
        val res = inspectZipFile(selectedZipFile)
        res.onSuccess { zipResult = it }.onFailure { zipError = it.message ?: "读取压缩包失败" }
        zipLoading = false
    }

    LaunchedEffect(selectedZipFile?.absolutePath, selectedCard?.name, selectedChatEntryPath) {
        val zf = selectedZipFile
        val card = selectedCard
        if (zf == null || card == null || selectedChatEntryPath.isBlank()) {
            latestChatMsg = null
            return@LaunchedEffect
        }
        loadingChatMsg = true
        latestChatMsg = loadLatestChatMessage(zf, selectedChatEntryPath, card.name)
        loadingChatMsg = false
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { localSectionExpanded = !localSectionExpanded }
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${if (localSectionExpanded) "▾" else "▸"} 🗜️ 本地备份内容查看",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        if (localSectionExpanded) "按角色卡 / 预设 / 世界书 / User 分类浏览本地备份"
                        else "点击展开查看本地备份中的角色卡、预设、世界书与最新聊天",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    if (localSectionExpanded) "收起" else "展开",
                    fontSize = 12.sp,
                    color = PrimaryBlue,
                    fontWeight = FontWeight.Medium
                )
            }

            if (localSectionExpanded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("选择本地备份（共 ${localFiles.size} 个）：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onRefreshLocalFiles) {
                        Text("刷新列表", fontSize = 12.sp)
                    }
                }

                if (localFiles.isEmpty()) {
                    Text(
                        "暂无本地备份文件。请先前往「备份」页点击“仅本地备份”或“立即备份”。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        localFiles.forEach { f ->
                            val isSel = selectedZipFile?.absolutePath == f.absolutePath
                            FilterChip(
                                selected = isSel,
                                onClick = {
                                    selectedZipPath = f.absolutePath
                                    selectedCard = null
                                    selectedUserPersona = null
                                    currentDir = ""
                                    searchQuery = ""
                                },
                                label = {
                                    Text(
                                        "${f.name.removePrefix("st_backup_").removeSuffix(".zip")} (${formatBytes(f.length())})",
                                        fontSize = 11.sp
                                    )
                                }
                            )
                        }
                    }

                    if (zipLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("正在读取压缩包内容...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (zipError != null) {
                        Text("❌ $zipError", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    } else if (selectedZipFile != null && zipResult != null) {
                        val info = zipResult!!

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(subtleBg)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(info.fileName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(
                                "角色卡 ${info.characters.size} · 预设 ${info.presets.size} · 世界书 ${info.worlds.size} · User设定 ${info.userPersonas.size} · 总文件 ${info.totalFiles}",
                                fontSize = 11.sp,
                                color = PrimaryBlue,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "解压后 ${formatBytes(info.totalUncompressedBytes)} / 压缩包 ${formatBytes(info.compressedBytes)}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ZipCategoryTab.values().forEach { tab ->
                                val cntLabel = when (tab) {
                                    ZipCategoryTab.CHARACTERS -> "${tab.title} (${info.characters.size})"
                                    ZipCategoryTab.PRESETS -> "${tab.title} (${info.presets.size})"
                                    ZipCategoryTab.WORLDS -> "${tab.title} (${info.worlds.size})"
                                    ZipCategoryTab.USERS -> "${tab.title} (${info.userPersonas.size})"
                                    ZipCategoryTab.ALL -> tab.title
                                }
                                FilterChip(
                                    selected = activeCategory == tab,
                                    onClick = {
                                        activeCategory = tab
                                        selectedCard = null
                                        selectedUserPersona = null
                                        searchQuery = ""
                                    },
                                    label = { Text(cntLabel, fontSize = 11.sp) }
                                )
                            }
                        }

                        when (activeCategory) {
                            ZipCategoryTab.CHARACTERS -> {
                                val cardDetail = selectedCard
                                if (cardDetail != null) {
                                    TextButton(onClick = { selectedCard = null }) {
                                        Text("← 返回角色卡列表", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(subtleBg)
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ZipAvatarThumb(
                                            zipFile = selectedZipFile,
                                            entryPath = if (cardDetail.isPng) cardDetail.cardPath else null,
                                            fallbackText = cardDetail.name,
                                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(cardDetail.name, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                            Text(
                                                "卡片大小 ${formatBytes(cardDetail.size)} · 聊天记录 ${cardDetail.chatFiles.size} 个",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    if (cardDetail.chatFiles.isEmpty()) {
                                        Text("该角色卡在此备份中暂无聊天记录。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        Text("💬 聊天记录（共 ${cardDetail.chatFiles.size} 个，点击切换查看最新一条）：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            cardDetail.chatFiles.forEachIndexed { idx, chatFile ->
                                                val isChatSel = selectedChatEntryPath == chatFile.path
                                                val chatName = chatFile.path.substringAfterLast('/')
                                                val timeStr = if (chatFile.time > 0L) {
                                                    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(chatFile.time))
                                                } else ""
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(if (isChatSel) PrimaryBlue.copy(alpha = 0.16f) else subtleBg.copy(alpha = 0.5f))
                                                        .clickable { selectedChatEntryPath = chatFile.path }
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(
                                                            "${if (idx == 0) "🕒 [最新] " else ""}$chatName",
                                                            fontSize = 12.sp,
                                                            fontWeight = if (isChatSel) FontWeight.Bold else FontWeight.Medium,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (timeStr.isNotBlank()) {
                                                            Text("$timeStr · ${formatBytes(chatFile.size)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        HorizontalDivider()
                                        Text("📝 最新一条聊天消息预览：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        if (loadingChatMsg) {
                                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                        } else {
                                            latestChatMsg?.let { msg ->
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(subtleBg)
                                                        .padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(msg.sender, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = PrimaryBlue, modifier = Modifier.weight(1f))
                                                        Text("共 ${msg.totalMessages} 条消息", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    if (msg.sendDate.isNotBlank()) {
                                                        Text(msg.sendDate, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                    Text(msg.content, fontSize = 12.sp, lineHeight = 18.sp)
                                                }
                                            } ?: Text("未能解析出该聊天记录中的消息内容。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                } else {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            label = { Text("搜索角色卡名称") },
                                            singleLine = true,
                                            trailingIcon = {
                                                if (searchQuery.isNotBlank()) {
                                                    TextButton(onClick = { searchQuery = "" }) { Text("清空", fontSize = 11.sp) }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilterChip(
                                            selected = charGridMode,
                                            onClick = { charGridMode = !charGridMode },
                                            label = { Text(if (charGridMode) "缩略图" else "列表", fontSize = 11.sp) }
                                        )
                                    }

                                    val filteredCards = remember(info.characters, searchQuery) {
                                        val q = searchQuery.trim().lowercase()
                                        if (q.isEmpty()) info.characters
                                        else info.characters.filter { it.name.lowercase().contains(q) }
                                    }

                                    val pageSize = if (charGridMode) 24 else 20
                                    val totalPages = ((filteredCards.size + pageSize - 1) / pageSize).coerceAtLeast(1)
                                    val safePage = pageIndex.coerceIn(0, totalPages - 1)
                                    val pageItems = filteredCards.drop(safePage * pageSize).take(pageSize)

                                    PaginationBar(
                                        totalItems = filteredCards.size,
                                        pageSize = pageSize,
                                        currentPage = safePage,
                                        totalPages = totalPages,
                                        unit = "张",
                                        onPageChange = { pageIndex = it }
                                    )

                                    if (pageItems.isEmpty()) {
                                        Text("没有找到匹配的角色卡", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else if (charGridMode) {
                                        pageItems.chunked(3).forEach { rowCards ->
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                rowCards.forEach { card ->
                                                    Column(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .clickable {
                                                                selectedCard = card
                                                                selectedChatEntryPath = card.chatFiles.firstOrNull()?.path ?: ""
                                                            }
                                                            .padding(4.dp),
                                                        horizontalAlignment = Alignment.CenterHorizontally
                                                    ) {
                                                        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                                                            ZipAvatarThumb(
                                                                zipFile = selectedZipFile,
                                                                entryPath = if (card.isPng) card.cardPath else null,
                                                                fallbackText = card.name,
                                                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                                            )
                                                            if (card.chatFiles.isNotEmpty()) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .align(Alignment.BottomEnd)
                                                                        .padding(4.dp)
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .background(Color.Black.copy(alpha = 0.65f))
                                                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                                                ) {
                                                                    Text("💬${card.chatFiles.size}", fontSize = 9.sp, color = Color.White)
                                                                }
                                                            }
                                                        }
                                                        Spacer(Modifier.height(5.dp))
                                                        Text(card.name, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                                    }
                                                }
                                                repeat(3 - rowCards.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            pageItems.forEach { card ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(subtleBg.copy(alpha = 0.45f))
                                                        .clickable {
                                                            selectedCard = card
                                                            selectedChatEntryPath = card.chatFiles.firstOrNull()?.path ?: ""
                                                        }
                                                        .padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    ZipAvatarThumb(
                                                        zipFile = selectedZipFile,
                                                        entryPath = if (card.isPng) card.cardPath else null,
                                                        fallbackText = card.name,
                                                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Column(Modifier.weight(1f)) {
                                                        Text(card.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(
                                                            "聊天 ${card.chatFiles.size} 个 · ${formatBytes(card.size)}",
                                                            fontSize = 11.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    Text("查看 ›", fontSize = 12.sp, color = PrimaryBlue)
                                                }
                                            }
                                        }
                                    }

                                    PaginationBar(
                                        totalItems = filteredCards.size,
                                        pageSize = pageSize,
                                        currentPage = safePage,
                                        totalPages = totalPages,
                                        unit = "张",
                                        onPageChange = { pageIndex = it }
                                    )
                                }
                            }

                            ZipCategoryTab.USERS -> {
                                val uDetail = selectedUserPersona
                                if (uDetail != null) {
                                    TextButton(onClick = { selectedUserPersona = null }) {
                                        Text("← 返回 User 列表", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(subtleBg)
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ZipAvatarThumb(
                                            zipFile = selectedZipFile,
                                            entryPath = uDetail.avatarZipPath,
                                            fallbackText = uDetail.name,
                                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(uDetail.name, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                                if (uDetail.isDefault) {
                                                    Spacer(Modifier.width(6.dp))
                                                    BadgeChip("默认", true)
                                                }
                                            }
                                            Text(uDetail.avatarFile, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Text("📝 User 设定内容：", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(subtleBg)
                                            .padding(12.dp)
                                    ) {
                                        Text(
                                            uDetail.description.ifBlank { "（该 User 暂未填写设定描述）" },
                                            fontSize = 12.sp,
                                            lineHeight = 18.sp
                                        )
                                    }
                                } else {
                                    if (info.userPersonas.isEmpty()) {
                                        Text("该备份中未发现 User 设定或头像。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = searchQuery,
                                                onValueChange = { searchQuery = it },
                                                label = { Text("搜索 User 名字或设定") },
                                                singleLine = true,
                                                trailingIcon = {
                                                    if (searchQuery.isNotBlank()) {
                                                        TextButton(onClick = { searchQuery = "" }) { Text("清空", fontSize = 11.sp) }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                            FilterChip(
                                                selected = userGridMode,
                                                onClick = { userGridMode = !userGridMode },
                                                label = { Text(if (userGridMode) "缩略图" else "列表", fontSize = 11.sp) }
                                            )
                                        }

                                        val filteredUsers = remember(info.userPersonas, searchQuery) {
                                            val q = searchQuery.trim().lowercase()
                                            if (q.isEmpty()) info.userPersonas
                                            else info.userPersonas.filter {
                                                it.name.lowercase().contains(q) || it.description.lowercase().contains(q)
                                            }
                                        }
                                        val pageSize = if (userGridMode) 24 else 20
                                        val totalPages = ((filteredUsers.size + pageSize - 1) / pageSize).coerceAtLeast(1)
                                        val safePage = pageIndex.coerceIn(0, totalPages - 1)
                                        val pageItems = filteredUsers.drop(safePage * pageSize).take(pageSize)

                                        PaginationBar(
                                            totalItems = filteredUsers.size,
                                            pageSize = pageSize,
                                            currentPage = safePage,
                                            totalPages = totalPages,
                                            unit = "个",
                                            onPageChange = { pageIndex = it }
                                        )

                                        if (pageItems.isEmpty()) {
                                            Text("没有找到匹配的 User 设定", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        } else if (userGridMode) {
                                            pageItems.chunked(3).forEach { rowUsers ->
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    rowUsers.forEach { u ->
                                                        Column(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .clickable { selectedUserPersona = u }
                                                                .padding(4.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                                                                ZipAvatarThumb(
                                                                    zipFile = selectedZipFile,
                                                                    entryPath = u.avatarZipPath,
                                                                    fallbackText = u.name,
                                                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                                                )
                                                                if (u.isDefault) {
                                                                    Box(
                                                                        modifier = Modifier
                                                                            .align(Alignment.TopStart)
                                                                            .padding(4.dp)
                                                                            .clip(RoundedCornerShape(6.dp))
                                                                            .background(PrimaryBlue.copy(alpha = 0.85f))
                                                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                                                    ) {
                                                                        Text("默认", fontSize = 9.sp, color = Color.White)
                                                                    }
                                                                }
                                                            }
                                                            Spacer(Modifier.height(4.dp))
                                                            Text(u.name, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                                            Text(
                                                                u.description.ifBlank { "无设定" },
                                                                fontSize = 10.sp,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                                textAlign = TextAlign.Center
                                                            )
                                                        }
                                                    }
                                                    repeat(3 - rowUsers.size) { Spacer(Modifier.weight(1f)) }
                                                }
                                            }
                                        } else {
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                pageItems.forEach { u ->
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(subtleBg.copy(alpha = 0.45f))
                                                            .clickable { selectedUserPersona = u }
                                                            .padding(10.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        ZipAvatarThumb(
                                                            zipFile = selectedZipFile,
                                                            entryPath = u.avatarZipPath,
                                                            fallbackText = u.name,
                                                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                                                        )
                                                        Spacer(Modifier.width(10.dp))
                                                        Column(Modifier.weight(1f)) {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                Text(u.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                                if (u.isDefault) {
                                                                    Spacer(Modifier.width(6.dp))
                                                                    BadgeChip("默认", true)
                                                                }
                                                            }
                                                            Text(
                                                                u.description.ifBlank { "（无设定描述）" },
                                                                fontSize = 11.sp,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        PaginationBar(
                                            totalItems = filteredUsers.size,
                                            pageSize = pageSize,
                                            currentPage = safePage,
                                            totalPages = totalPages,
                                            unit = "个",
                                            onPageChange = { pageIndex = it }
                                        )
                                    }
                                }
                            }

                            ZipCategoryTab.PRESETS -> PagedCategoryFileListView(
                                title = "预设",
                                items = info.presets,
                                emptyMsg = "该备份中未发现预设文件（presets / Settings）",
                                searchQuery = searchQuery,
                                onSearchChange = { searchQuery = it },
                                currentPage = pageIndex,
                                onPageChange = { pageIndex = it }
                            )

                            ZipCategoryTab.WORLDS -> PagedCategoryFileListView(
                                title = "世界书",
                                items = info.worlds,
                                emptyMsg = "该备份中未发现世界书（worlds/）",
                                searchQuery = searchQuery,
                                onSearchChange = { searchQuery = it },
                                currentPage = pageIndex,
                                onPageChange = { pageIndex = it }
                            )

                            ZipCategoryTab.ALL -> {
                                if (info.topFolders.isNotEmpty() && info.totalUncompressedBytes > 0L) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(subtleBg)
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text("空间占用 Top 目录：", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        info.topFolders.forEachIndexed { idx, folder ->
                                            val barColor = accentColors[idx % accentColors.size]
                                            val frac = (folder.totalBytes.toFloat() / info.totalUncompressedBytes.toFloat()).coerceIn(0f, 1f)
                                            val pct = (frac * 100f).toInt()
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Box(Modifier.size(8.dp).clip(CircleShape).background(barColor))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(folder.folder, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                    Text("${formatBytes(folder.totalBytes)} ($pct%)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                LinearProgressIndicator(
                                                    progress = { frac.coerceAtLeast(0.02f) },
                                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                                    color = barColor,
                                                    trackColor = MaterialTheme.colorScheme.surface
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    label = { Text("搜索压缩包内的文件或路径") },
                                    singleLine = true,
                                    trailingIcon = {
                                        if (searchQuery.isNotBlank()) {
                                            TextButton(onClick = { searchQuery = "" }) { Text("清空", fontSize = 11.sp) }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (searchQuery.isNotBlank()) {
                                    val matched = remember(info.entries, searchQuery) {
                                        val q = searchQuery.trim().lowercase()
                                        info.entries.filter { it.path.lowercase().contains(q) }
                                    }
                                    val pageSize = 25
                                    val totalPages = ((matched.size + pageSize - 1) / pageSize).coerceAtLeast(1)
                                    val safePage = pageIndex.coerceIn(0, totalPages - 1)
                                    val pageItems = matched.drop(safePage * pageSize).take(pageSize)
                                    PaginationBar(matched.size, pageSize, safePage, totalPages, "项") { pageIndex = it }
                                    pageItems.forEach { ZipFileRow(item = it, showFullPath = true) }
                                    PaginationBar(matched.size, pageSize, safePage, totalPages, "项") { pageIndex = it }
                                } else {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        TextButton(onClick = { currentDir = "" }) {
                                            Text("📁 根目录", fontSize = 12.sp, fontWeight = if (currentDir.isEmpty()) FontWeight.Bold else FontWeight.Normal)
                                        }
                                        if (currentDir.isNotEmpty()) {
                                            val parts = currentDir.split('/')
                                            parts.forEachIndexed { idx, seg ->
                                                val target = parts.take(idx + 1).joinToString("/")
                                                TextButton(onClick = { currentDir = target }) {
                                                    Text("/ $seg", fontSize = 12.sp, fontWeight = if (idx == parts.lastIndex) FontWeight.Bold else FontWeight.Normal)
                                                }
                                            }
                                        }
                                    }

                                    val prefix = if (currentDir.isEmpty()) "" else "$currentDir/"
                                    val subFolders = remember(info.entries, prefix) {
                                        val mapBytes = linkedMapOf<String, Long>()
                                        val mapCounts = linkedMapOf<String, Int>()
                                        info.entries.forEach { entry ->
                                            if (entry.path.startsWith(prefix)) {
                                                val rest = entry.path.removePrefix(prefix)
                                                val slashIdx = rest.indexOf('/')
                                                if (slashIdx > 0) {
                                                    val folderName = rest.substring(0, slashIdx)
                                                    mapBytes[folderName] = (mapBytes[folderName] ?: 0L) + entry.size
                                                    mapCounts[folderName] = (mapCounts[folderName] ?: 0) + 1
                                                }
                                            }
                                        }
                                        mapBytes.entries.sortedByDescending { it.value }.map { (n, s) -> Triple(n, s, mapCounts[n] ?: 0) }
                                    }
                                    val directFiles = remember(info.entries, prefix) {
                                        info.entries.filter { it.path.startsWith(prefix) && !it.path.removePrefix(prefix).contains('/') }
                                    }

                                    if (currentDir.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(subtleBg)
                                                .clickable {
                                                    val idx = currentDir.lastIndexOf('/')
                                                    currentDir = if (idx > 0) currentDir.substring(0, idx) else ""
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Text("⬆️ .. 返回上一级", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = PrimaryBlue)
                                        }
                                    }

                                    subFolders.forEach { (folderName, totalSz, cnt) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(subtleBg.copy(alpha = 0.45f))
                                                .clickable { currentDir = if (currentDir.isEmpty()) folderName else "$currentDir/$folderName" }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("📁 $folderName/", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                            Text("${formatBytes(totalSz)} · $cnt 项", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }

                                    if (directFiles.isNotEmpty()) {
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                        val pageSize = 25
                                        val totalPages = ((directFiles.size + pageSize - 1) / pageSize).coerceAtLeast(1)
                                        val safePage = pageIndex.coerceIn(0, totalPages - 1)
                                        val pageItems = directFiles.drop(safePage * pageSize).take(pageSize)
                                        PaginationBar(directFiles.size, pageSize, safePage, totalPages, "个") { pageIndex = it }
                                        pageItems.forEach { ZipFileRow(item = it, showFullPath = false) }
                                        PaginationBar(directFiles.size, pageSize, safePage, totalPages, "个") { pageIndex = it }
                                    }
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
private fun PaginationBar(
    totalItems: Int,
    pageSize: Int,
    currentPage: Int,
    totalPages: Int,
    unit: String,
    onPageChange: (Int) -> Unit
) {
    if (totalItems <= 0) return
    val startIdx = currentPage * pageSize + 1
    val endIdx = ((currentPage + 1) * pageSize).coerceAtMost(totalItems)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            "$startIdx-$endIdx / 共 $totalItems $unit",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (totalPages > 1) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(
                    onClick = { onPageChange((currentPage - 1).coerceAtLeast(0)) },
                    enabled = currentPage > 0
                ) { Text("‹ 上一页", fontSize = 11.sp) }
                Text("${currentPage + 1}/$totalPages", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                TextButton(
                    onClick = { onPageChange((currentPage + 1).coerceAtMost(totalPages - 1)) },
                    enabled = currentPage < totalPages - 1
                ) { Text("下一页 ›", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun ZipAvatarThumb(
    zipFile: File,
    entryPath: String?,
    fallbackText: String,
    modifier: Modifier = Modifier
) {
    var bmp by remember(zipFile.absolutePath, entryPath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(zipFile.absolutePath, entryPath) {
        bmp = if (entryPath != null) loadZipImageThumbnail(zipFile, entryPath) else null
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!,
            contentDescription = fallbackText,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                fallbackText.take(1).ifBlank { "?" },
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PagedCategoryFileListView(
    title: String,
    items: List<ZipEntryItem>,
    emptyMsg: String,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    currentPage: Int,
    onPageChange: (Int) -> Unit
) {
    if (items.isEmpty()) {
        Text(emptyMsg, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchChange,
        label = { Text("搜索$title") },
        singleLine = true,
        trailingIcon = {
            if (searchQuery.isNotBlank()) {
                TextButton(onClick = { onSearchChange("") }) { Text("清空", fontSize = 11.sp) }
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
    val filtered = remember(items, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) items else items.filter { it.path.lowercase().contains(q) }
    }
    val pageSize = 25
    val totalPages = ((filtered.size + pageSize - 1) / pageSize).coerceAtLeast(1)
    val safePage = currentPage.coerceIn(0, totalPages - 1)
    val pageItems = filtered.drop(safePage * pageSize).take(pageSize)

    PaginationBar(filtered.size, pageSize, safePage, totalPages, "个", onPageChange)
    pageItems.forEach { item ->
        ZipFileRow(item = item, showFullPath = false, subPath = item.path.substringBeforeLast('/', ""))
    }
    PaginationBar(filtered.size, pageSize, safePage, totalPages, "个", onPageChange)
}

@Composable
private fun ZipFileRow(item: ZipEntryItem, showFullPath: Boolean, subPath: String = "") {
    val name = if (showFullPath) item.path else item.path.substringAfterLast('/')
    val timeText = remember(item.time) {
        if (item.time > 0L) SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(item.time)) else ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "📄 $name",
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subPath.isNotBlank()) {
                Text(
                    subPath,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(formatBytes(item.size), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            if (timeText.isNotBlank()) {
                Text(timeText, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
