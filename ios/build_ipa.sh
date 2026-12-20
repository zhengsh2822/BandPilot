#!/usr/bin/env bash
# 在 macOS 上产出未签名 IPA（供超级签名/重签工具使用），以及可选的重签名 IPA。
#
# 用法:
#   ./build_ipa.sh                  # 产出 build/BandPilot-1.3.2-unsigned.ipa
#   ./build_ipa.sh resign "iPhone Distribution: XXX (TEAMID)"   # 额外产出重签名 IPA
set -euo pipefail

cd "$(dirname "$0")"
OUT="build"
IPA_UNSIGNED="$OUT/BandPilot-1.3.2-unsigned.ipa"

command -v xcodebuild >/dev/null || { echo "需要 macOS + Xcode"; exit 1; }
command -v xcodegen >/dev/null || { echo "安装 XcodeGen: brew install xcodegen"; exit 1; }

echo "==> 生成 Xcode 工程"
xcodegen generate

echo "==> 归档（不签名）"
rm -rf "$OUT"
mkdir -p "$OUT"
xcodebuild \
  -project BandPilot.xcodeproj \
  -scheme BandPilot \
  -configuration Release \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  -archivePath "$OUT/BandPilot.xcarchive" \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" \
  archive

APP="$OUT/BandPilot.xcarchive/Products/Applications/BandPilot.app"
[ -d "$APP" ] || { echo "归档产物缺失: $APP"; exit 1; }

echo "==> 打包未签名 IPA"
mkdir -p "$OUT/Payload"
cp -R "$APP" "$OUT/Payload/"
( cd "$OUT" && zip -qr "$(basename "$IPA_UNSIGNED")" Payload )
echo "产出: $IPA_UNSIGNED"

# 可选：本地重签名（需要有效证书与描述文件）
if [ "${1:-}" = "resign" ]; then
  IDENTITY="${2:?请提供签名证书名称}"
  PROFILE="${3:-}"   # 可选: embedded.mobileprovision 路径
  echo "==> 重签名 with $IDENTITY"
  WORK="$OUT/resign"
  rm -rf "$WORK"; mkdir -p "$WORK"
  cp -R "$APP" "$WORK/BandPilot.app"

  if [ -n "$PROFILE" ]; then
    cp "$PROFILE" "$WORK/BandPilot.app/embedded.mobileprovision"
    /usr/libexec/PlistBuddy -c "Print :Entitlements" /dev/stdin <<< \
      "$(security cms -D -i "$PROFILE")" > "$WORK/entitlements.plist" 2>/dev/null || true
  fi

  codesign -f -s "$IDENTITY" --timestamp=none \
    ${PROFILE:+--entitlements "$WORK/entitlements.plist"} \
    "$WORK/BandPilot.app/Frameworks"/* 2>/dev/null || true
  codesign -f -s "$IDENTITY" --timestamp=none \
    ${PROFILE:+--entitlements "$WORK/entitlements.plist"} \
    "$WORK/BandPilot.app"

  mkdir -p "$WORK/Payload"
  cp -R "$WORK/BandPilot.app" "$WORK/Payload/"
  ( cd "$WORK" && zip -qr "$OUT/BandPilot-resigned.ipa" Payload )
  echo "产出: $OUT/BandPilot-resigned.ipa"
fi
