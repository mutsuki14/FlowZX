# FlowZX for Android

Native **Kotlin + Jetpack Compose** Android client following FlowZX's **Conduit** design system (Light & Dark themes, `#22828A` / `#40B6BF` teal accent, `--dn` cyan / `--up` purple traffic telemetry).

## Features
- **Conduit UI**: 5-tab navigation (Home, Nodes & Subscriptions, Rules, Logs, Settings) with automatic system/light/dark theme switching.
- **Dual-Core Subscription Support**: Choose preferred core (`sing-box` or `Xray`) when adding subscriptions; incompatible protocols automatically fall back to `sing-box`.
- **Protocol Parser**: Supports Base64 subscriptions and `vless://`, `vmess://`, `trojan://`, `ss://`, `hysteria2://` / `hy2://`, `tuic://` share URIs.
- **Android Native**: `VpnService` TUN lifecycle, foreground status notification, Quick Settings Tile (`FlowzxTileService`), TCP latency testing, and DataStore persistence.

## Build
Open the `android/` directory in **Android Studio (Ladybug+)** with JDK 17, or run:
```bash
bash android/ci/fetch-native.sh
gradle -p android assembleRelease
```
Run from the repository root with Gradle 8.11.1 and SDK 35. Release builds are unsigned; `assembleDebug` creates a separate installable test app. Android verification checks the three unsigned APK variants on Android changes and manual runs.

For automatic publication, configure `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` as Actions secrets, then set the repository variable `ANDROID_RELEASE_ENABLED=true`. Only the Release workflow signs and publishes. Its verifier pins the v4.11.1 certificate for in-place upgrades. Do not generate a new key for this package: plan and test a supported signing lineage or a separate application ID before rotating. Without opt-in, desktop publishing is unchanged and Android remains a separate manual release step.
