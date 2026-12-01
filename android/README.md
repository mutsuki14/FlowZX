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
cd android
gradle assembleRelease
```
APKs are also built automatically by `.github/workflows/android-release.yml` on tag pushes or manual `workflow_dispatch`.
