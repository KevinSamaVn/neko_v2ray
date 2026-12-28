#!/usr/bin/env bash
# Builds windows/dist: the installer and a zip of Neko v2ray for 64-bit Windows. Runs on Linux and in
# Git Bash; needs git, Go, unzip, zip and makensis (NSIS).
# Options (environment): VERSION, XRAY_SRC (where to clone Xray-core from), PREPARE=1 (stop before building)
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
. "$root/core/versions.env"
. "$root/windows/drivers.env"
VERSION="${VERSION:-1.0.10}"
work="$root/build/windows"
dist="$root/windows/dist"

fetch() { # url, file inside the archive, sha256, destination
  local archive; archive="$(mktemp)"
  curl -fsSL --retry 3 -o "$archive" "$1"
  mkdir -p "$(dirname "$4")"
  unzip -p "$archive" "$2" > "$4"
  rm "$archive"
  echo "$3 *$4" | sha256sum -c - >/dev/null || { echo "$2 is not the expected file" >&2; rm "$4"; exit 1; }
}

xray="$work/xray-core"
if [[ ! -f "$xray/.neko-ready" ]]; then
  rm -rf "$xray"
  mkdir -p "$work"
  git -c advice.detachedHead=false -c core.autocrlf=false clone --quiet --depth 1 --branch "$XRAY_TAG" "${XRAY_SRC:-https://github.com/XTLS/Xray-core}" "$xray"
  have="$(git -C "$xray" rev-parse HEAD)"
  [[ "$have" == "$XRAY_COMMIT" ]] || { echo "Xray-core $XRAY_TAG is $have, expected $XRAY_COMMIT" >&2; exit 1; }
  for patch in "$root"/core/patches/*.patch; do git -C "$xray" -c core.autocrlf=false apply --whitespace=nowarn "$patch"; done
  fetch "$WINDIVERT_URL" "$WINDIVERT_FILE" "$WINDIVERT_SHA256" "$work/WinDivert64.sys"
  for assets in "$xray"/transport/internet/{decoy,tls/tlsspoof,finalmask/rawpacket}/windivert/assets; do cp "$work/WinDivert64.sys" "$assets/"; done
  fetch "$WINTUN_URL" "$WINTUN_FILE" "$WINTUN_SHA256" "$work/wintun.dll"
  touch "$xray/.neko-ready"
fi

cd "$root/windows"
[[ -z "${PREPARE:-}" ]] || exit 0
rm -rf "$dist"
mkdir -p "$dist/files"
mkdir -p "$work/ui"
cp ui/icon.ico "$work/ui/" # looked for next to the JSON file
sed "s/@VERSION@/$VERSION/g" winres.json > "$work/winres.json"
go run github.com/tc-hib/go-winres@v0.3.3 make --in "$work/winres.json" --arch amd64
CGO_ENABLED=0 GOOS=windows GOARCH=amd64 go build -trimpath -buildvcs=false -ldflags="-s -w -H=windowsgui -checklinkname=0 -X main.version=$VERSION" -o "$dist/files/Neko.exe" .
cp "$work/wintun.dll" "$dist/files/"
mkdir "$dist/files/licenses"
cp LICENSE "$dist/files/licenses/Neko-v2ray-MPL-2.0.txt"
cp "$xray/LICENSE" "$dist/files/licenses/Xray-core-MPL-2.0.txt"
cp "$xray/transport/internet/decoy/windivert/assets/LICENSE.txt" "$dist/files/licenses/WinDivert.txt"
cp licenses/* "$root/licenses/VT323-OFL.txt" "$dist/files/licenses/"
makensis -V2 -DVERSION="$VERSION" -DSOURCE="$dist/files" -DOUT="$dist/Neko_v2ray_${VERSION}_setup.exe" installer/neko.nsi
(cd "$dist/files" && zip -qr "../Neko_v2ray_${VERSION}_portable.zip" .)
rm -r "$dist/files"
(cd "$dist" && sha256sum ./*.exe ./*.zip | tee SHA256SUMS.txt)
