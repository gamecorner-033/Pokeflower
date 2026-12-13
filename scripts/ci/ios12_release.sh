#!/bin/bash
# Builds the unsigned iOS 12.0+ legacy IPA (PokeFlower-*-iOS12.ipa) with DSperate + melonDS + mGBA.
# Usage: scripts/ci/ios12_release.sh <version> <build_num> <out_dir> [ipa_name]
set -euxo pipefail
version="$1"; build="$2"; out="$3"
ipa_name="${4:-PokeFlower-${version}-iOS12.ipa}"

derived="$(mktemp -d)"
xcodebuild -project iosApp12/PokeFlower12.xcodeproj -scheme PokeFlower12 \
    -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' \
    -derivedDataPath "$derived" ARCHS=arm64 CODE_SIGNING_ALLOWED=NO \
    IPHONEOS_DEPLOYMENT_TARGET=12.0 \
    MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$build" build

app="$derived/Build/Products/Release-iphoneos/PokeFlower12.app"
test "$(plutil -extract CFBundleShortVersionString raw "$app/Info.plist")" = "$version"
test "$(plutil -extract CFBundleVersion raw "$app/Info.plist")" = "$build"

# Verify minos 12.0 and zero iOS 13+ frameworks linked
xcrun vtool -show-build "$app/PokeFlower12" | grep -E 'minos[[:space:]]+12\.0'
xcrun vtool -show-build "$app/PokeFlower12" | grep -E 'platform[[:space:]]+IOS$'
otool -L "$app/PokeFlower12"
if otool -L "$app/PokeFlower12" | grep -v 'weak)' | grep -E 'SwiftUI|CryptoKit|UniformTypeIdentifiers|PhotosUI|libEGL|libGLESv2'; then
    echo "ERROR: non-weak iOS 13+ framework unexpectedly linked into PokeFlower12!" >&2
    exit 1
fi

pkg="$(mktemp -d)"
mkdir -p "$pkg/Payload" "$out"
ditto "$app" "$pkg/Payload/PokeFlower12.app"
(cd "$pkg" && ditto -c -k --keepParent Payload "$OLDPWD/$out/$ipa_name")
ls -lh "$out/$ipa_name"
