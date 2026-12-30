# FlowZX for Android

Native **Kotlin + Jetpack Compose** Android client following FlowZX's **Conduit** design system (Light & Dark themes, `#22828A` / `#40B6BF` teal accent, `--dn` cyan / `--up` purple traffic telemetry).

## Features
- **Conduit UI**: 5-tab navigation (Home, Nodes & Subscriptions, Rules, Logs, Settings) with automatic system/light/dark theme switching.
- **Xray core**: VLESS, VMess, Trojan, Shadowsocks and Hysteria2 (salamander obfuscation, port hopping, bandwidth). TUIC and other nodes the bundled core cannot run are listed as unsupported and refuse to connect; they never fall back to a direct connection.
- **Subscriptions**: Clash YAML and Base64, scheduled updates, and node identity (selection, pins, custom names, rule targets) preserved across refreshes.
- **Node filter**: keep or exclude subscription nodes by keywords in their names.
- Edits to the URL, User-Agent or filters are checked before saving. If the download fails or no nodes match, the editor stays open and the previous settings and nodes are preserved.
- **Transfer**: show a node or subscription as a QR code for another device to scan.
- **Backup**: Android cloud backup leaves out nodes and subscriptions; direct device-to-device transfer still includes them.
- **Import**: QR scan, QR from an image, text or image shared from other apps, and `clash://` / `sing-box://` / `sub://` / node links. Nothing is imported without confirmation in the app.
- **Logs**: filter, search, copy and export; subscription tokens and node links are redacted on export.
- **Automatic failover** (off by default): while connected with the screen on, checks the current node every minute and switches to a working node after three failures in a row, pinned nodes first.
- **Languages**: Simplified and Traditional Chinese, English, Russian and Persian. Follows the system or can be set in Settings; other system languages show English.
- **Per-app proxy**: allow or bypass lists. Package-name rules that proxy or reject need Android 10+ and disable FakeIP for that connection.
- **Protocol Parser**: Supports `vless://`, `vmess://`, `trojan://`, `ss://`, `hysteria2://` / `hy2://`, `tuic://` share URIs.
- **Android Native**: `VpnService` TUN lifecycle, foreground status notification, Quick Settings Tile (`FlowzxTileService`), URL latency testing through each node (isolated `:probe` process), and DataStore persistence.

## Build
Open the `android/` directory in **Android Studio (Ladybug+)** with JDK 17, or run:
```bash
bash android/ci/fetch-native.sh
gradle -p android assembleRelease
```
Run from the repository root with Gradle 8.11.1 and SDK 35. Release builds are unsigned; `assembleDebug` creates a separate installable test app. Android verification checks the three unsigned APK variants on Android changes and manual runs.

For automatic publication, configure `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` as Actions secrets, then set the repository variable `ANDROID_RELEASE_ENABLED=true`. Only the Release workflow signs and publishes. Its verifier pins the v4.11.1 certificate for in-place upgrades. Do not generate a new key for this package: plan and test a supported signing lineage or a separate application ID before rotating. Without opt-in, desktop publishing is unchanged and Android remains a separate manual release step.
