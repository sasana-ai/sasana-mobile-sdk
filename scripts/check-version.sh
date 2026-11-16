#!/usr/bin/env bash
# Checks that both SDKs carry the one version in VERSION, that RELEASES.md records it with the
# bridge protocol both SDKs speak, and (optionally) that a release tag matches: check-version.sh v0.1.0
set -euo pipefail
cd "$(dirname "$0")/.."

version=$(tr -d '[:space:]' < VERSION)
fail() { echo "check-version: $*" >&2; exit 1; }

ios_version=$(sed -n 's/.*static let sdkVersion = "\(.*\)".*/\1/p' ios/Sources/SasanaChat/SasanaVersion.swift)
ios_protocol=$(sed -n 's/.*static let bridgeProtocol = \([0-9]*\).*/\1/p' ios/Sources/SasanaChat/SasanaVersion.swift)
android_protocol=$(sed -n 's/.*const val BRIDGE_PROTOCOL: Int = \([0-9]*\).*/\1/p' android/chat-sdk/src/main/java/ai/sasana/chat/SasanaVersion.kt)

[ "$ios_version" = "$version" ] || fail "iOS sdkVersion '$ios_version' != VERSION '$version'"
[ -n "$ios_protocol" ] || fail "iOS bridgeProtocol not found"
[ "$ios_protocol" = "$android_protocol" ] || fail "bridge protocol differs: iOS $ios_protocol, Android $android_protocol"
# Android reads VERSION at build time (android/chat-sdk/build.gradle.kts), so it cannot drift.

row=$(grep -E "^\| *${version//./\\.} *\|" RELEASES.md || true)
[ -n "$row" ] || fail "RELEASES.md has no row for $version"
row_protocol=$(echo "$row" | awk -F'|' '{gsub(/ /,"",$3); print $3}')
[ "$row_protocol" = "$ios_protocol" ] || fail "RELEASES.md says protocol $row_protocol for $version, SDKs speak $ios_protocol"

if [ $# -gt 0 ]; then
  [ "$1" = "v$version" ] || fail "tag '$1' != v$version"
fi
echo "version $version, bridge protocol $ios_protocol: ok"
