#!/usr/bin/env bash
# Builds android/app/libs/libv2ray.aar: the official Xray-core release plus the patches in
# core/patches, wrapped by core/libv2ray, and the hotspot datapath (core/libv2ray/datapath). Both
# live in one library, because an app can load only one gomobile library.
#
# Needs: git, Go, JDK, ANDROID_HOME with an NDK (ANDROID_NDK_HOME to pick one).
# Options (environment): XRAY_SRC  use this official checkout instead of cloning
#                        TARGETS   gomobile targets, default all four ABIs
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
. "$root/core/versions.env"
work="$root/build/core"
targets="${TARGETS:-android/arm64,android/arm,android/amd64,android/386}"

rm -rf "$work"
mkdir -p "$work" "$root/android/app/libs"

echo "== Xray-core $XRAY_TAG"
git -c advice.detachedHead=false clone --quiet --depth 1 --branch "$XRAY_TAG" "${XRAY_SRC:-https://github.com/XTLS/Xray-core}" "$work/xray-core"
have="$(git -C "$work/xray-core" rev-parse HEAD)"
if [[ "$have" != "$XRAY_COMMIT" ]]; then
  echo "Xray-core $XRAY_TAG is $have, expected $XRAY_COMMIT" >&2
  exit 1
fi
for patch in "$root"/core/patches/*.patch; do
  echo "   $(basename "$patch")"
  git -C "$work/xray-core" apply --whitespace=nowarn "$patch"
done

echo "== libv2ray"
cp -r "$root/core/libv2ray" "$work/libv2ray"
cd "$work/libv2ray"
mkdir -p assets
curl -fsSL --retry 3 "$GEOIP_URL" -o assets/geoip.dat
curl -fsSL --retry 3 "$GEOSITE_URL" -o assets/geosite.dat
printf '%s  %s\n' "$GEOIP_SHA256" assets/geoip.dat "$GEOSITE_SHA256" assets/geosite.dat | sha256sum -c -
go mod edit -replace "github.com/xtls/xray-core=$work/xray-core"
go mod tidy
mobile="$(go list -m -f '{{.Version}}' golang.org/x/mobile)"
GOBIN="$work/bin" go install "golang.org/x/mobile/cmd/gomobile@$mobile" "golang.org/x/mobile/cmd/gobind@$mobile"
export PATH="$work/bin:$PATH"
gomobile bind -v -target "$targets" -androidapi 24 -trimpath \
  -ldflags='-s -w -buildid= -checklinkname=0' \
  -o "$root/android/app/libs/libv2ray.aar" ./ ./datapath
rm -f "$root/android/app/libs/libv2ray-sources.jar"
ls -l "$root/android/app/libs/libv2ray.aar"
