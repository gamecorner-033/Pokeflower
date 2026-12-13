#!/bin/sh
# Builds libpkcore.a for iOS 12.0+ arm64 (iPad Air 1 / iPad mini 2 & 3 on iOS 12.5.1):
#   mGBA (GB/GBC/GBA) + DSperate (default fast DS core) + melonDS (software DS core) + pk_api/pk_nds.
# Zero ANGLE / zero SwiftUI / zero Compose Multiplatform dependency.
# GPL-3.0 (see NOTICE).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
out=${1:-"$root/shared/build/pkcore-ios12"}
mkdir -p "$out"
out=$(cd "$out" && pwd)
jobs=$(sysctl -n hw.ncpu 2>/dev/null || echo 4)

for sub in "third_party/mgba/CMakeLists.txt" "third_party/rcheevos/include/rc_client.h" "third_party/melonds/src/NDS.h" "third_party/dsperate/src/core/nds.h"; do
    if [ ! -f "$root/$sub" ]; then
        echo "Submodule file missing: $sub" >&2
        exit 1
    fi
done

build="$out/cmake-ios12-arm64"
cmake -S "$here" -B "$build" -G "Unix Makefiles" \
    -DCMAKE_SYSTEM_NAME=iOS \
    -DCMAKE_OSX_SYSROOT=iphoneos \
    -DCMAKE_OSX_ARCHITECTURES=arm64 \
    -DCMAKE_OSX_DEPLOYMENT_TARGET=12.0 \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DPK_NDS_GL=OFF \
    -DPK_NDS_MULTI_CORE=ON

cmake --build "$build" --target pk_api mgba pk_ra_client core pk_nds slirp dsperate_core -j "$jobs"

mkdir -p "$out/ios-arm64" "$out/include"
libtool -static -o "$out/ios-arm64/libpkcore.a" \
    "$build/libpk_api.a" \
    "$build/mgba/libmgba.a" \
    "$build/libpk_ra_client.a" \
    "$build/libpk_ra_requests.a" \
    "$build/librcheevos.a" \
    "$build/libpk_nds.a" \
    "$build/slirp/libslirp.a" \
    "$build/melonds/src/libcore.a" \
    "$build/melonds/src/teakra/src/libteakra.a" \
    "$build/dsperate/libdsperate_core.a"

cp "$root/shared/src/commonMain/cpp/pk_api.h" \
    "$root/shared/src/commonMain/cpp/pk_link_api.h" \
    "$root/shared/src/commonMain/cpp/pk_ra_client.h" \
    "$root/shared/src/commonMain/cpp/pk_coop_api.h" \
    "$root/shared/src/commonMain/cpp/nds/pk_nds.h" \
    "$out/include/"

echo "pk_api (iOS 12.0 arm64, DSperate + melonDS + mGBA) ready at $out"
