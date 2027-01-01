# 🛡️ IkroGuard — Rootless Local DNS Firewall & Content Blocker

<p align="center">
  <img src="app/src/main/res/mipmap-xxhdpi/ic_launcher.webp" alt="IkroGuard Logo" width="120" height="120" />
</p>

<p align="center">
  <b>A modern, high-performance, privacy-focused Android DNS firewall and ad-blocker.</b><br>
  Blocks adult content, intrusive ads, malware, trackers, and proxy/VPN bypasses 100% locally on your device — no root required, zero external servers, zero telemetry.
</p>

<p align="center">
  <a href="https://kotlinlang.org/"><img src="https://img.shields.io/badge/Language-Kotlin_1.9-7F52FF.svg?style=flat&logo=kotlin" alt="Kotlin"></a>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/Min_SDK-24_(Android_7.0)-3DDC84.svg?style=flat&logo=android" alt="Min SDK"></a>
  <a href="https://developer.android.com/about/versions/16"><img src="https://img.shields.io/badge/Target_SDK-37-34A853.svg?style=flat&logo=android" alt="Target SDK"></a>
  <a href="https://m3.material.io/"><img src="https://img.shields.io/badge/UI-Material_Design_3-6750A4.svg?style=flat" alt="Material 3"></a>
  <a href="https://github.com/iamsaiam/IkroGuard/blob/main/LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg?style=flat" alt="License"></a>
</p>

---

## 📖 Table of Contents

- [Overview](#-overview)
- [✨ Key Features](#-key-features)
- [🏗️ System Architecture](#️-system-architecture)
- [📱 User Interface & Design ("Aegis")](#-user-interface--design-aegis)
- [📡 Filter Lists & Upstream Resolvers](#-filter-lists--upstream-resolvers)
- [🔒 Security, Privacy & Compliance](#-security-privacy--compliance)
- [📂 Project Structure](#-project-structure)
- [🚀 Getting Started & Building](#-getting-started--building)
- [🧪 Testing & Quality Assurance](#-testing--quality-assurance)
- [📜 Licensing & Attribution](#-licensing--attribution)

---

## 🧐 Overview

**IkroGuard** uses Android's local `VpnService` framework to create a local loopback DNS sinkhole on `10.0.0.2:53`. Instead of routing your internet traffic through a remote server or VPN provider, **IkroGuard intercepts DNS packets locally on the device**, inspects domain names against multi-tiered blocklists, and blocks unwanted domains directly at the socket level.

By keeping all packet processing local, IkroGuard provides:
- **Zero latency overhead** (no remote server routing).
- **Complete privacy** (your browsing queries never leave your device).
- **Reduced memory & battery consumption** (lightweight binary DNS packet parsing).
- **Rootless operation** (works seamlessly on standard, non-rooted Android devices).

---

## ✨ Key Features

### 🛡️ Local DNS-Level Protection
* **Ad & Tracker Blocking:** Filters aggressive advertising networks, pop-up domains, tracking scripts, and telemetry endpoints.
* **Adult & NSFW Filtering:** Blocks explicit, pornographic, and unsafe domain categories using offline baselines and updated remote feeds.
* **Bypass & Proxy Shield:** Best-effort blocking of known DoH, DoT, VPN, Tor, and proxy bypass endpoints to prevent workaround attempts.
* **Custom Rules Engine:** Define your own allowlists and blocklists with full wildcard (`*.example.com`) support.

### 🔍 Enforced SafeSearch
* Dynamically resolves and enforces SafeSearch VIP addresses for major search engines (**Google, Bing, DuckDuckGo, Yahoo, YouTube**) across both IPv4 and IPv6 protocols.

### 🔐 Hardware-Backed Biometric Security
* Integrated app lock using `androidx.biometric` with PIN fallback.
* Configurable auto-lock timeouts (*Immediate, 1 min, 5 min, 15 min*) and automatic security locking on screen off or background switching.

### 📊 Real-Time Analytics & Bandwidth Insights
* **Memory-Buffered Statistics:** High-performance stats engine tracks total queries, ad blocks, adult blocks, and estimated bandwidth saved without disk write bottlenecks.
* **7-Day Visual Charts:** Built-in custom `WeeklyChartView` displaying daily protection stats and recent block history log.

### 🌐 Flexible Upstream DNS Provider Management
* Select from popular secure DNS providers or configure custom upstream endpoints:
  - **Standard Resolvers:** Cloudflare (`1.1.1.1`), Google (`8.8.8.8`), Quad9 (`9.9.9.9`), AdGuard (`94.140.14.14`).
  - **Family Resolvers:** CleanBrowsing Family (`185.228.168.168`), Cloudflare Family (`1.1.1.3`), AdGuard Family (`94.140.14.15`).
  - **Custom Upstream:** Enter custom primary and secondary DNS server IP addresses.

---

## 🏗️ System Architecture

IkroGuard follows a clean, layered Android architecture emphasizing performance, thread safety, and modularity.

```
+-----------------------------------------------------------------------+
|                          PRESENTATION LAYER                           |
|  Single-Activity (MainActivity) + Fragments (Home/Activity/Rules/Set) |
|  Custom Views (ShieldPowerView, WeeklyChartView) | Material 3 Theme   |
+-----------------------------------------------------------------------+
                                   |
                                   v
+-----------------------------------------------------------------------+
|                            DOMAIN / REPO                              |
|  BlocklistRepository  |  BlocklistUpdater  |  SettingsRepository      |
|  StatsRepository      |  SecurityLockManager                          |
+-----------------------------------------------------------------------+
                                   |
                                   v
+-----------------------------------------------------------------------+
|                         LOCAL NETWORK / ENGINE                        |
|  LocalVpnService (10.0.0.2:53 UDP Loopback)                           |
|  ├── DnsPacketParser (Binary DNS Packet Validation & Creation)        |
|  ├── DomainFilterEngine (Fast Suffix & Exact Domain Matcher)          |
|  └── SafeSearchResolver (Dynamic SafeSearch VIP Mapping)             |
+-----------------------------------------------------------------------+
```

### High-Throughput Packet Flow
1. **Packet Capture:** `LocalVpnService` captures outgoing UDP DNS packets on port 53.
2. **Binary Parsing:** `DnsPacketParser` validates the DNS header, transaction ID, questions, and length bounds.
3. **Filtering:** `DomainFilterEngine` evaluates the target hostname against exact system exceptions, user allow/block rules, and merged blocklists.
4. **Resolution:**
   - **If Blocked:** Responds instantly with `0.0.0.0` or `NXDOMAIN` to the local client.
   - **If Allowed:** Forwards the raw query to the configured upstream DNS provider over a protected socket (`VpnService.protect()`) and relays the validated reply back to the application.

---

## 📱 User Interface & Design ("Aegis")

IkroGuard features the **Aegis** design language, crafted with Material Design 3 guidelines:

- **Emerald on Ink Theme:** Sleek dark-mode aesthetic paired with a clean light theme and system auto-switch.
- **Single Activity Navigation:** Smooth fragment navigation between **Home**, **Activity Logs**, **Custom Rules**, and **Settings**.
- **Interactive Controls:** Custom-rendered `ShieldPowerView` button with animated power rings and status feedback.
- **Multilingual Support:** Full native support for **English** and **Bengali (বাংলা)** (`values-bn`).

---

## 📡 Filter Lists & Upstream Resolvers

IkroGuard combines bundled offline baseline files with automated background feed syncs:

| Category | Primary Sources & Feeds | Baseline Count |
| :--- | :--- | :--- |
| **Adult & NSFW** | HaGeZi NSFW + StevenBlack Porn-Only | ~402,000 domains |
| **Ads & Trackers** | HaGeZi Multi ULTIMATE + HaGeZi Pop-Up Ads + StevenBlack Hosts | ~472,000 domains |
| **Bypass & Proxy** | HaGeZi DoH / VPN / Tor / Proxy Bypass domains | ~15,400 domains |

### 🔄 Auto-Update Mechanism
- **Background Check:** Periodically checks every 6 hours while the protection service is running.
- **Refresh Frequency:** Downloads replacement files only when existing data is older than 24 hours.
- **Atomic Commit:** Uses strict HTTPS downloads with entry limit bounds. If validation fails, the existing validated blocklist is retained seamlessly.

---

## 🔒 Security, Privacy & Compliance

- **No Remote Telemetry:** All DNS processing, rule evaluations, and statistical logging happen strictly inside local device storage.
- **Play Store VpnService Policy Compliant:** Features an explicit Onboarding Disclosure flow informing users of `VpnService` usage prior to requesting permission.
- **Protected Sockets:** Upstream network requests use `VpnService.protect()` to prevent routing loops.
- **System Safety:** Essential system domains (e.g. Android system services) are protected with exact-host exception rules.

---

## 📂 Project Structure

```
IkroGuard/
├── app/
│   ├── src/main/
│   │   ├── java/com/aroet/ikroguard/
│   │   │   ├── data/
│   │   │   │   ├── model/       # Data classes (BlockedDomainEntry, DnsProvider, FilterRule, etc.)
│   │   │   │   ├── repository/  # Repositories (BlocklistRepository, BlocklistUpdater, SettingsRepository, StatsRepository)
│   │   │   │   └── vpn/         # Engine (LocalVpnService, DnsPacketParser, DomainFilterEngine, SafeSearchResolver)
│   │   │   ├── receiver/        # BootReceiver for auto-start
│   │   │   ├── ui/              # Fragments, Activities & Custom Views (Home, Activity, Rules, Settings, Aegis Views)
│   │   │   └── util/            # Security, Biometrics, AdMob, Theme & Notification Helpers
│   │   ├── res/                 # Layouts, Drawable vectors, Animations, Strings (EN/BN), Themes
│   │   └── assets/              # Offline baseline domain lists
│   └── build.gradle.kts         # App-level build config (compileSdk 37, minSdk 24, R8 enabled)
├── build.gradle.kts             # Project-level Gradle build script
└── settings.gradle.kts          # Module settings & repository definitions
```

---

## 🚀 Getting Started & Building

### Prerequisites
* **Android Studio:** Studio Ladybug (2024.2.1) or newer recommended.
* **JDK:** Version 11 or higher (JDK 17 recommended).
* **Android SDK:** `compileSdk 37`, `minSdk 24` (Android 7.0+).

### Building from Source

1. **Clone the repository:**
   ```bash
   git clone https://github.com/iamsaiam/IkroGuard.git
   cd IkroGuard
   ```

2. **Build Debug APK:**
   ```bash
   ./gradlew assembleDebug
   ```

3. **Install on connected device:**
   ```bash
   ./gradlew installDebug
   ```

### Release Signing (Optional)
To sign release builds, create a `keystore.properties` file in the root directory:
```properties
storeFile=path/to/your-release-key.jks
storePassword=yourStorePassword
keyAlias=yourKeyAlias
keyPassword=yourKeyPassword
```
If `keystore.properties` is absent, release builds fall back to the debug key for local testing.

---

## 🧪 Testing & Quality Assurance

IkroGuard includes unit tests covering packet parsing, domain matching, and repository operations:

```bash
# Run unit tests
./gradlew test

# Run Android instrumented tests
./gradlew connectedAndroidTest
```

---

## 📜 Licensing & Attribution

- **IkroGuard Source Code:** Distributed under the **GNU General Public License v3.0 (GPL-3.0)**.
- **Filter List Attributions:**
  - **HaGeZi DNS Blocklists:** Published under [GPL-3.0](https://github.com/hagezi/dns-blocklists/blob/main/LICENSE).
  - **StevenBlack Hosts:** Published under the [MIT License](https://github.com/StevenBlack/hosts).

---

<p align="center">
  Developed with ❤️ by <a href="https://github.com/iamsaiam"><b>iamsaiam</b></a>
</p>
