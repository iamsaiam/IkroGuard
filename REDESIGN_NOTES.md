# IkroGuard 5.0 – redesign notes

## What changed
- New "Aegis" design system (emerald on ink, light + dark + system theme), Material 3, new launcher icon.
- Single-activity app: Home / Activity / Rules / Settings with bottom navigation.
- Home: animated shield power button, quick toggles (Adult / Ads / SafeSearch), live stats, 7-day chart, recent blocks.
- Onboarding with the VPN prominent disclosure (Google Play requirement for VpnService apps).
- App lock overlay (androidx.biometric), auto-lock delay, sensitive actions re-verify.
- DNS provider choice (Cloudflare, Google, Quad9, Cloudflare Family), Private DNS warning.
- English + Bengali (values-bn).

## Bugs / crash risks fixed
- UI state now comes from the real service state (ProtectionState), not a stale preference.
- Foreground-service crash paths (startForeground on every command, safe boot start, idempotent stop).
- Stats were written to disk on every DNS query; now batched in memory.
- Adult blocks were counted twice; fixed. User "block" rules now beat the built-in whitelist.
- Short keywords ("fuq", "cams", "ouo"...) no longer block unrelated sites (e.g. fuqua.duke.edu).
- SafeSearch IPs are resolved dynamically (hard-coded IPs are only a fallback); IPv6 bypass closed.
- App lock no longer re-prompts after ads/dialogs/rotation and no longer fails open on errors.
- AdView leak / reload on every resume fixed; adaptive banner; interstitials follow Play policy.
- Race conditions in rules/history storage fixed (shared lock, single stats store).

## Before you publish
1. versionCode/versionName were 4 / 4.0 -> now 5 / 5.0. Raise versionCode above your highest Play upload if needed.
2. Optional: create `keystore.properties` (see app/build.gradle.kts) for release signing.
3. Optional: fill `url_privacy_policy` in strings.xml to show a Privacy policy row in Settings.
4. Release build now uses R8 (minify + shrink). Test the release APK once on a real device.
5. Replace the Play Store icon with `app/src/main/ic_launcher-playstore.png` (512x512).
