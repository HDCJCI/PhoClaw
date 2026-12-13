#!/usr/bin/env bash
#
# 备份包读写（BundleIo）的逻辑自检。
#
# 为什么需要它：这段代码失败起来是**静默的**。包少写了目录、把 `../../`
# 当成正常路径、磁盘写满留下半截文件 —— 导出时全都「成功」，
# 用户要到换手机、卸载重装之后才发现数据打不开，那时现场已经没了。
#
# 所以这里专门构造三类坏包（截断、路径穿越、压缩炸弹），确认它们都被拒绝。
# BundleIo 本身不依赖 Android，只吃 InputStream / OutputStream / File，
# 因此可以直接在 JVM 上跑，不需要模拟器。
#
# 用法：
#   ./tools/verify-bundle.sh

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${TMPDIR:-/tmp}/phoclaw-bundle-verify"
LIBS="$WORK/libs"

echo "==> 准备工作目录 $WORK"
mkdir -p "$WORK" "$LIBS"

# ------------------------------------------------------------------ 依赖
if ! ls "$LIBS"/*.jar >/dev/null 2>&1; then
  echo "==> 首次运行，拉取 Kotlin 编译器（约 60MB，之后会复用缓存）"
  mkdir -p "$WORK/fetch"
  cat > "$WORK/fetch/settings.gradle.kts" <<'EOF'
rootProject.name = "phoclaw-bundle-verify"
EOF
  cat > "$WORK/fetch/build.gradle.kts" <<'EOF'
repositories { maven("https://maven.aliyun.com/repository/public") }
configurations { create("kc") }
dependencies { add("kc", "org.jetbrains.kotlin:kotlin-compiler:2.0.20") }
tasks.register("copyDeps") {
    val c = configurations.getByName("kc")
    doLast { copy { from(c); into(System.getenv("PHOCLAW_LIBS")) } }
}
EOF
  PHOCLAW_LIBS="$LIBS" gradle -p "$WORK/fetch" copyDeps --no-daemon -q
fi

CP="$(find "$LIBS" -name '*.jar' | tr '\n' ':')"
if [ -z "$CP" ]; then
  echo "!! 依赖下载失败" >&2
  exit 1
fi

# ------------------------------------------------------------------ 编译
echo "==> 编译"
rm -rf "$WORK/out"
java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -cp "$CP" \
  -nowarn \
  -d "$WORK/out" \
  "$ROOT/app/src/main/java/com/phoclaw/chat/data/BundleIo.kt" \
  "$ROOT/tools/BundleIoTest.kt"

# ------------------------------------------------------------------ 运行
echo "==> 运行自检"
echo
java -cp "$WORK/out:$CP" com.phoclaw.chat.data.BundleIoTest
