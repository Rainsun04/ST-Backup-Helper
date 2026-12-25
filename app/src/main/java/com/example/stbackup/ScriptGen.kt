package com.example.stbackup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.io.File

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

/* ---------------- 脚本生成 ---------------- */

object ScriptGen {
    private fun buildSyncBlock(targetDir: String, keepSecrets: Boolean = false): String {
        val secretExcludes = if (keepSecrets) "" else " --exclude='secrets.json' --exclude='secrets*.json'"
        val scrubBlock = if (keepSecrets) "" else """
# 脱敏备份副本中的插件/柏宝书副 API 密钥（仅处理备份副本，不影响原酒馆文件）
if [ -d "$targetDir/data" ]; then
  if command -v python3 >/dev/null 2>&1; then
    python3 - "$targetDir/data" <<'PYEOF' 2>/dev/null || true
import json, os, re, sys
root = sys.argv[1]
skip_dirs = {"chats", "worlds", "characters", "vectors", "vector", "embeddings", "node_modules"}
key_pat = re.compile(r"(apikey|api_key|api-key|secret|token|password|副api|密钥|^key$|^auth$|^bearer$)", re.I)
val_pat = re.compile(r"(sk-[A-Za-z0-9._-]{12,}|AIza[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})")
def scrub(obj):
    if isinstance(obj, dict):
        for k, v in list(obj.items()):
            if isinstance(v, str):
                vs = v.strip()
                if vs and not vs.lower().startswith("http") and (key_pat.search(str(k)) or val_pat.search(vs)):
                    obj[k] = ""
            elif isinstance(v, (dict, list)):
                scrub(v)
    elif isinstance(obj, list):
        for idx, item in enumerate(obj):
            if isinstance(item, str) and val_pat.search(item.strip()):
                obj[idx] = ""
            elif isinstance(item, (dict, list)):
                scrub(item)
for dirpath, dirnames, filenames in os.walk(root):
    dirnames[:] = [d for d in dirnames if d.lower() not in skip_dirs]
    for fn in filenames:
        if fn.lower().endswith(".json"):
            fp = os.path.join(dirpath, fn)
            try:
                with open(fp, "r", encoding="utf-8") as f:
                    data = json.load(f)
                scrub(data)
                with open(fp, "w", encoding="utf-8") as f:
                    json.dump(data, f, ensure_ascii=False, indent=2)
            except Exception:
                pass
PYEOF
  else
    find "$targetDir/data" -maxdepth 7 -type f -name "*.json" ! -path "*/chats/*" ! -path "*/worlds/*" ! -path "*/characters/*" 2>/dev/null | while IFS= read -r jf; do
      sed -i -E 's/("[A-Za-z0-9_-]*([Aa][Pp][Ii][_-]?[Kk][Ee][Yy]|[Ss][Ee][Cc][Rr][Ee][Tt]|[Tt][Oo][Kk][Ee][Nn]|[Pp][Aa][Ss][Ss][Ww][Oo][Rr][Dd])[A-Za-z0-9_-]*"[[:space:]]*:[[:space:]]*)"[^"]*"/\1""/g; s/("([Kk][Ee][Yy]|[Aa][Uu][Tt][Hh]|[Bb][Ee][Aa][Rr][Ee][Rr])"[[:space:]]*:[[:space:]]*)"[^hH"][^"]{7,}"/\1""/g; s/"sk-[A-Za-z0-9._-]{12,}"/""/g; s/"AIza[A-Za-z0-9_-]{16,}"/""/g; s/"ghp_[A-Za-z0-9]{20,}"/""/g' "${'$'}jf" 2>/dev/null || true
    done
  fi
fi
""".trimIndent()
        return """
mkdir -p "$targetDir/data" "$targetDir/public"
EXCLUDES=(--exclude='*.log' --exclude='.git/' --exclude='node_modules/' --exclude='cache/' --exclude='tmp/' --exclude='*.tmp' --exclude='*.zip'$secretExcludes)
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
$scrubBlock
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
    }

    fun writePackScript(
        outDir: File,
        stDir: String,
        mode: String,
        needSplit: Boolean,
        splitBytes: Long = 31457280L,
        keepSecrets: Boolean = false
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
${buildSyncBlock("${'$'}TMP", keepSecrets = keepSecrets && !needSplit)}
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
        token: String,
        note: String = ""
    ) {
        outDir.mkdirs()
        val (owner, repo) = GitHubApi.parseRepo(repoUrl)
        val br = branch.ifBlank { "main" }
        val authUrl = "https://x-access-token:${token.trim()}@github.com/$owner/$repo.git"
        val cleanNote = note.trim().replace("\n", " ").take(80)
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
NOTE=${shellQuote(cleanNote)}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"
SNAP="${'$'}MIRROR/st_snapshot"

mkdir -p "${'$'}MIRROR"
if [ -d "${'$'}MIRROR/.git" ]; then
  git -C "${'$'}MIRROR" rebase --abort >/dev/null 2>&1 || true
  rm -rf "${'$'}MIRROR/.git/rebase-merge" "${'$'}MIRROR/.git/rebase-apply"
  find "${'$'}MIRROR/.git" -name "*.lock" -delete 2>/dev/null || true
else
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
if [ -n "${'$'}NOTE" ]; then
  COMMIT_MSG="ST backup (${'$'}MODE) ${'$'}TS - ${'$'}NOTE"
else
  COMMIT_MSG="ST backup (${'$'}MODE) ${'$'}TS"
fi
git -C "${'$'}MIRROR" commit -m "${'$'}COMMIT_MSG"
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
  git -C "${'$'}MIRROR" rebase --abort >/dev/null 2>&1 || true
  rm -rf "${'$'}MIRROR/.git/rebase-merge" "${'$'}MIRROR/.git/rebase-apply"
  find "${'$'}MIRROR/.git" -name "*.lock" -delete 2>/dev/null || true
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

BR=${shellQuote(br)}
SHA=${shellQuote(commitSha.trim())}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"
BARE="${'$'}HOME/.st_git_bare_del"
rm -rf "${'$'}BARE"

if ! git clone --bare --filter=blob:none --branch "${'$'}BR" "${'$'}REMOTE_URL" "${'$'}BARE" 2>/dev/null; then
  rm -rf "${'$'}BARE"
  git clone --bare --branch "${'$'}BR" "${'$'}REMOTE_URL" "${'$'}BARE"
fi
git -C "${'$'}BARE" config user.name "ST-Backup"
git -C "${'$'}BARE" config user.email "st-backup@local"

HEAD_SHA=${'$'}(git -C "${'$'}BARE" rev-parse "refs/heads/${'$'}{BR}")
AFTER_LIST=${'$'}(git -C "${'$'}BARE" rev-list --reverse "${'$'}{SHA}..refs/heads/${'$'}{BR}")
if ! git -C "${'$'}BARE" rev-parse "${'$'}{SHA}^" >/dev/null 2>&1; then
  if [ -z "${'$'}AFTER_LIST" ]; then
    EMPTY_TREE=${'$'}(git -C "${'$'}BARE" hash-object -t tree /dev/null)
    NEW_HEAD=${'$'}(git -C "${'$'}BARE" commit-tree "${'$'}EMPTY_TREE" -m "Clean ST snapshot")
    git -C "${'$'}BARE" update-ref "refs/heads/${'$'}{BR}" "${'$'}NEW_HEAD"
  else
    NEW_PARENT=""
    for c in ${'$'}AFTER_LIST; do
      TREE=${'$'}(git -C "${'$'}BARE" rev-parse "${'$'}{c}^{tree}")
      MSG=${'$'}(git -C "${'$'}BARE" log -1 --format=%B "${'$'}c")
      if [ -z "${'$'}NEW_PARENT" ]; then
        NEW_PARENT=${'$'}(git -C "${'$'}BARE" commit-tree "${'$'}TREE" -m "${'$'}MSG")
      else
        NEW_PARENT=${'$'}(git -C "${'$'}BARE" commit-tree "${'$'}TREE" -p "${'$'}NEW_PARENT" -m "${'$'}MSG")
      fi
    done
    git -C "${'$'}BARE" update-ref "refs/heads/${'$'}{BR}" "${'$'}NEW_PARENT"
  fi
elif [ "${'$'}HEAD_SHA" = "${'$'}SHA" ]; then
  PREV_SHA=${'$'}(git -C "${'$'}BARE" rev-parse "${'$'}{SHA}^")
  git -C "${'$'}BARE" update-ref "refs/heads/${'$'}{BR}" "${'$'}PREV_SHA"
else
  NEW_PARENT=${'$'}(git -C "${'$'}BARE" rev-parse "${'$'}{SHA}^")
  for c in ${'$'}AFTER_LIST; do
    TREE=${'$'}(git -C "${'$'}BARE" rev-parse "${'$'}{c}^{tree}")
    MSG=${'$'}(git -C "${'$'}BARE" log -1 --format=%B "${'$'}c")
    NEW_PARENT=${'$'}(git -C "${'$'}BARE" commit-tree "${'$'}TREE" -p "${'$'}NEW_PARENT" -m "${'$'}MSG")
  done
  git -C "${'$'}BARE" update-ref "refs/heads/${'$'}{BR}" "${'$'}NEW_PARENT"
fi

git -C "${'$'}BARE" push --force origin "refs/heads/${'$'}{BR}:refs/heads/${'$'}{BR}" || git -C "${'$'}BARE" push --force origin "refs/heads/${'$'}{BR}:refs/heads/${'$'}{BR}"
rm -rf "${'$'}BARE"
if [ -d "${'$'}MIRROR/.git" ]; then
  find "${'$'}MIRROR/.git" -name "*.lock" -delete 2>/dev/null || true
fi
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
        useGitPush: Boolean = true,
        keepLocalSecrets: Boolean = false
    ) {
        outDir.mkdirs()
        val canCloud = repoUrl.isNotBlank() && token.isNotBlank()
        val (owner, repo) = if (canCloud) {
            try {
                GitHubApi.parseRepo(repoUrl)
            } catch (_: Exception) {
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
            """#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec >> "${'$'}OUT_DIR/auto_run.log" 2>&1
STATUS_FILE="${'$'}OUT_DIR/auto_status_cloud.txt"
set -euo pipefail
trap 'code=${'$'}?; msg="定时 Git 同步失败(退出码 ${'$'}code)"; echo "AUTO_FAIL ${'$'}(date "+%m-%d %H:%M:%S") ${'$'}msg" > "${'$'}STATUS_FILE"; command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时备份失败" --content "${'$'}msg" || true' ERR
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
BR=${shellQuote(br)}
REMOTE_URL=${shellQuote(authUrl)}
MIRROR="${'$'}HOME/.st_git_mirror"
SNAP="${'$'}MIRROR/st_snapshot"
mkdir -p "${'$'}MIRROR"
if [ -d "${'$'}MIRROR/.git" ]; then
  git -C "${'$'}MIRROR" rebase --abort >/dev/null 2>&1 || true
  rm -rf "${'$'}MIRROR/.git/rebase-merge" "${'$'}MIRROR/.git/rebase-apply"
  find "${'$'}MIRROR/.git" -name "*.lock" -delete 2>/dev/null || true
else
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
git -C "${'$'}MIRROR" add -A -f
if ! git -C "${'$'}MIRROR" diff --cached --quiet; then
  git -C "${'$'}MIRROR" commit -m "ST auto backup (${'$'}MODE) ${'$'}(date '+%Y-%m-%d %H:%M:%S')"
  git -C "${'$'}MIRROR" push -u origin "${'$'}BR" || {
    git -C "${'$'}MIRROR" pull --rebase --allow-unrelated-histories -X ours origin "${'$'}BR" || true
    git -C "${'$'}MIRROR" push -u origin "${'$'}BR"
  }
  echo "AUTO_OK ${'$'}(date '+%m-%d %H:%M:%S') 定时 Git 增量同步成功 (${'$'}MODE)" > "${'$'}STATUS_FILE"
  command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时备份成功" --content "Git 增量同步完成 (${'$'}MODE)" || true
else
  echo "AUTO_OK ${'$'}(date '+%m-%d %H:%M:%S') 定时检查：云端已是最新 (${'$'}MODE)" > "${'$'}STATUS_FILE"
fi
"""
        } else if (canCloud) {
            """#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec >> "${'$'}OUT_DIR/auto_run.log" 2>&1
STATUS_FILE="${'$'}OUT_DIR/auto_status_cloud.txt"
set -euo pipefail
trap 'code=${'$'}?; msg="定时打包上传失败(退出码 ${'$'}code)"; echo "AUTO_FAIL ${'$'}(date "+%m-%d %H:%M:%S") ${'$'}msg" > "${'$'}STATUS_FILE"; command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时备份失败" --content "${'$'}msg" || true' ERR
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
TMP="${'$'}HOME/.st_app_pack_tmp_cloud"
rm -rf "${'$'}TMP"
${buildSyncBlock("${'$'}TMP", keepSecrets = false)}
TS=${'$'}(date '+%Y%m%d_%H%M%S')
ZIP_NAME="st_backup_${'$'}{TS}.zip"
ZIP_PATH="${'$'}OUT_DIR/${'$'}ZIP_NAME"
(cd "${'$'}TMP" && zip -qr "${'$'}ZIP_PATH" .)
rm -rf "${'$'}TMP"
$autoSplitBlock
printf '%s\n%s\n%s\n%s\n' "${'$'}ZIP_NAME" "${'$'}ZIP_PATH" "${'$'}PARTS" "${'$'}SIZE" > "${'$'}OUT_DIR/latest.txt"
if node "${'$'}HOME/.st_auto_upload.js"; then
  echo "AUTO_OK ${'$'}(date '+%m-%d %H:%M:%S') 定时打包并上传成功: ${'$'}ZIP_NAME" > "${'$'}STATUS_FILE"
  command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时备份成功" --content "${'$'}ZIP_NAME 已上传云端" || true
else
  echo "AUTO_FAIL ${'$'}(date '+%m-%d %H:%M:%S') 定时 Node 上传失败，请查看 auto_run.log" > "${'$'}STATUS_FILE"
  command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时备份失败" --content "Node 上传失败，请查看 auto_run.log" || true
fi
"""
        } else {
            """#!/data/data/com.termux/files/usr/bin/bash
export PATH=/data/data/com.termux/files/usr/bin:${'$'}PATH
OUT_DIR=${shellQuote(outDir.absolutePath)}
mkdir -p "${'$'}OUT_DIR"
exec >> "${'$'}OUT_DIR/auto_run.log" 2>&1
STATUS_FILE="${'$'}OUT_DIR/auto_status_local.txt"
set -euo pipefail
trap 'code=${'$'}?; msg="定时本地打包失败(退出码 ${'$'}code)"; echo "AUTO_FAIL ${'$'}(date "+%m-%d %H:%M:%S") ${'$'}msg" > "${'$'}STATUS_FILE"; command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时备份失败" --content "${'$'}msg" || true' ERR
ST_DIR=${shellQuote(stDir)}
MODE=${shellQuote(mode)}
TMP="${'$'}HOME/.st_app_pack_tmp_local"
rm -rf "${'$'}TMP"
${buildSyncBlock("${'$'}TMP", keepSecrets = keepLocalSecrets)}
TS=${'$'}(date '+%Y%m%d_%H%M%S')
ZIP_NAME="st_backup_${'$'}{TS}.zip"
ZIP_PATH="${'$'}OUT_DIR/${'$'}ZIP_NAME"
(cd "${'$'}TMP" && zip -qr "${'$'}ZIP_PATH" .)
rm -rf "${'$'}TMP"
SIZE=${'$'}(wc -c < "${'$'}ZIP_PATH" | tr -d ' ')
printf '%s\n%s\n%s\n%s\n' "${'$'}ZIP_NAME" "${'$'}ZIP_PATH" "${'$'}ZIP_NAME" "${'$'}SIZE" > "${'$'}OUT_DIR/latest.txt"
if [ "$keepLocal" -gt 0 ]; then
  ls -t "${'$'}OUT_DIR"/st_backup_*.zip 2>/dev/null | tail -n +${keepLocal + 1} | xargs -r rm -f || true
fi
echo "AUTO_OK ${'$'}(date '+%m-%d %H:%M:%S') 定时本地备份成功: ${'$'}ZIP_NAME (${'$'}MODE)" > "${'$'}STATUS_FILE"
command -v termux-notification >/dev/null 2>&1 && termux-notification --title "ST 定时本地备份成功" --content "${'$'}ZIP_NAME" || true
echo "AUTO_LOCAL_OK ${'$'}ZIP_PATH"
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
