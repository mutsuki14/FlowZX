#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../app"
mkdir -p libs
sha=7d428665a2c56f6f9beefe3b18e785af1100cc0dc1da39fbfc0691bff7526859
verify() { printf '%s  %s\n' "$sha" "$1" | sha256sum -c -; }
if [[ -f libs/libv2ray.aar ]] && verify libs/libv2ray.aar; then exit 0; fi
tmp=$(mktemp libs/.native.XXXXXXXX)
trap 'rm -f "$tmp"' EXIT
curl -fsSL --retry 3 --max-time 180 -o "$tmp" https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.11.26/libv2ray.aar
verify "$tmp"
mv "$tmp" libs/libv2ray.aar
