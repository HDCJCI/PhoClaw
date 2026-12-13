#!/usr/bin/env bash
#
# 代理配置（ProxyConfig）的逻辑自检。
#
# 为什么需要它：代理填错的后果不是「某个功能不好用」，而是**所有网络请求
# 一起失效**，用户看到的是「软件坏了」。而错误本身很难查 —— 手动指定了一个
# 失效的代理，表现和网络不通完全一样。
#
# 地址解析的边界（缺端口、端口越界、IPv6、大小写、未知协议）全靠约定，
# 这里把每一条约定钉死。ProxyConfig 只吃 java.net，不依赖 Android，
# 因此可以直接在 JVM 上跑，不需要模拟器。
#
# 用法：
#   ./tools/verify-proxy.sh
#
# 想复用备份包测试已经拉过的依赖：
#   PHOCLAW_LIBS=/tmp/phoclaw-bundle-verify/libs ./tools/verify-proxy.sh

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${TMPDIR:-/tmp}/phoclaw-proxy-verify"
LIBS="$WORK/libs"

echo "==> 准备工作目录 $WORK"
mkdir -p "$WORK" "$LIBS"

# ------------------------------------------------------------------ 依赖
if ! ls "$LIBS"/*.jar >/dev/null 2>&1; then
  echo "==> 首次运行，拉取 Kotlin 编译器（约 60MB，之后会复用缓存）"
  mkdir -p "$WORK/fetch"
  cat > "$WORK/fetch/settings.gradle.kts" <<'EOF'
rootProject.name = "phoclaw-proxy-verify"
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
  "$ROOT/app/src/main/java/com/phoclaw/chat/data/ProxyConfig.kt" \
  "$ROOT/tools/ProxyConfigTest.kt"

# ------------------------------------------------------------------ 运行
echo "==> 运行自检"
echo
java -cp "$WORK/out:$CP" com.phoclaw.chat.data.ProxyConfigTest
