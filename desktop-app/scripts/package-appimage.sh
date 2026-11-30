#!/usr/bin/env bash
# 从 Compose 的 app-image 目录组装 AppDir，并用 appimagetool 产出 type-2 AppImage。
#
# 前置：已运行 `./gradlew :desktop-app:createDistributable`（或由 Gradle 任务自动依赖）。
# 工具：首次运行下载 appimagetool 到 desktop-app/build/tools/，不安装系统包，不提交二进制。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
REPO_ROOT="$(cd "$APP_DIR_ROOT/.." && pwd)"

APP_IMAGE_DIR="${APP_IMAGE_DIR:-$APP_DIR_ROOT/build/compose/binaries/main/app/ohmyhita-desktop}"
APPIMAGE_VERSION="${APPIMAGE_VERSION:-0.1.0}"
ICON_SRC="${APPIMAGE_ICON:-$REPO_ROOT/app/src/main/ic_launcher-playstore.png}"
OUT_DIR="${APPIMAGE_OUT_DIR:-$APP_DIR_ROOT/build/appimage}"
TOOLS_DIR="$APP_DIR_ROOT/build/tools"
TOOL="$TOOLS_DIR/appimagetool-x86_64.AppImage"
TOOL_URL="${APPIMAGETOOL_URL:-https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage}"

APP_ID="ohmyhita-desktop"
APP_DIR="$OUT_DIR/AppDir"
OUTPUT="$OUT_DIR/${APP_ID}-${APPIMAGE_VERSION}-x86_64.AppImage"

fail() {
  echo "ERROR: $*" >&2
  exit 1
}

require_file() {
  [[ -f "$1" ]] || fail "$2（$1）"
}

[[ -x "$APP_IMAGE_DIR/bin/$APP_ID" ]] \
  || fail "app-image 不存在或不可执行：$APP_IMAGE_DIR/bin/$APP_ID。先运行 ./gradlew :desktop-app:createDistributable"
require_file "$ICON_SRC" "AppImage 图标缺失"

mkdir -p "$TOOLS_DIR" "$OUT_DIR"

if [[ ! -x "$TOOL" ]]; then
  echo "downloading appimagetool: $TOOL_URL" >&2
  partial="$TOOL.part"
  rm -f "$partial"
  if ! curl -fL --retry 3 --connect-timeout 20 -o "$partial" "$TOOL_URL"; then
    rm -f "$partial"
    fail "下载 appimagetool 失败：$TOOL_URL。可设置 APPIMAGETOOL_URL 指向可访问的镜像"
  fi
  chmod +x "$partial"
  mv "$partial" "$TOOL"
fi
[[ -x "$TOOL" ]] || fail "appimagetool 不可执行：$TOOL"

TOOL_VERSION="$(APPIMAGE_EXTRACT_AND_RUN=1 "$TOOL" --version 2>&1 | head -n 1 || true)"
[[ -n "$TOOL_VERSION" ]] || fail "无法读取 appimagetool 版本：$TOOL"
echo "APPIMAGETOOL_VERSION $TOOL_VERSION"

rm -rf "$APP_DIR"
mkdir -p "$APP_DIR/usr/share/applications" "$APP_DIR/usr/share/icons/hicolor/512x512/apps"
cp -a "$APP_IMAGE_DIR/." "$APP_DIR/usr/"

cat > "$APP_DIR/AppRun" <<'EOF'
#!/bin/sh
HERE=$(dirname "$(readlink -f "$0")")
exec "$HERE/usr/bin/ohmyhita-desktop" "$@"
EOF
chmod 0755 "$APP_DIR/AppRun"

install -m 0644 "$ICON_SRC" "$APP_DIR/$APP_ID.png"
install -m 0644 "$ICON_SRC" "$APP_DIR/usr/share/icons/hicolor/512x512/apps/$APP_ID.png"

cat > "$APP_DIR/$APP_ID.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=OH-MY-HITA Desktop
Comment=OH-MY-HITA desktop shell
Exec=$APP_ID
Icon=$APP_ID
Terminal=false
Categories=Development;Utility;
X-AppImage-Version=$APPIMAGE_VERSION
EOF
install -m 0644 "$APP_DIR/$APP_ID.desktop" "$APP_DIR/usr/share/applications/$APP_ID.desktop"

rm -f "$OUTPUT"
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$TOOL" --no-appstream "$APP_DIR" "$OUTPUT" \
  || fail "appimagetool 打包失败（AppDir=$APP_DIR）"

[[ -s "$OUTPUT" ]] || fail "AppImage 未生成或为空：$OUTPUT"
chmod +x "$OUTPUT"

echo "APPIMAGE_PATH $OUTPUT"
echo "APPIMAGE_SIZE $(stat -c '%s' "$OUTPUT")"
echo "APPIMAGE_SHA256 $(sha256sum "$OUTPUT" | awk '{print $1}')"
