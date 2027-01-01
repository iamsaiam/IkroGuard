# IkroGuard — security and filtering improvements

## Implemented in this revision

### Filtering data

- Adult filtering now merges the bundled adult baseline with HaGeZi NSFW, StevenBlack porn-only, and HaGeZi encrypted-DNS/VPN/Tor/proxy bypass domain feeds.
- Ad filtering now uses HaGeZi Multi ULTIMATE (aggressive), HaGeZi Pop-Up Ads, and the StevenBlack general hosts feed, in addition to the bundled baseline.
- The updater uses versioned v4 filenames so existing v3 cache files do not prevent the new feeds from being fetched.
- Remote feeds are checked for refresh every six hours while the VPN service is running; each successfully saved file has a 24-hour minimum refresh interval. Each source is HTTPS-only, bounded by byte/line/entry limits, parsed as hostnames, merged into one memory-efficient set, deduplicated, and committed atomically. Existing validated data is retained if a feed fails.
- CleanBrowsing Family was added as an optional upstream resolver. Cloudflare Family and AdGuard Family remain available. A selected family resolver can fail over only to other family resolvers, never to an unfiltered resolver.

### DNS engine and safety

- DNS packet parser validates packet lengths and structure, handles IPv4 options and supported IPv6 extension headers, and rejects fragmented packets because IP reassembly is not implemented.
- Upstream replies are checked against the original transaction ID and question and expected resolver endpoint.
- Blocklist parser accepts plain hostnames and hosts-file rows, supports `*.example.com`, and rejects URL paths, schemes, malformed hostnames and unsupported adblock syntax.
- System exceptions are now exact-host matches, not suffix matches. An exception for `amazon.com` no longer automatically allows `mads.amazon.com` or every other subdomain.
- VPN route scope is limited to the synthetic DNS endpoints. Public DNS resolver addresses are not routed wholesale into a DNS-only tunnel, avoiding accidental capture/drop of unrelated HTTPS traffic.
- Google Play and Download Manager are no longer excluded from the VPN; only IkroGuard itself is excluded. Upstream sockets use `VpnService.protect()`.
- Privacy copy clarifies that allowed DNS queries are forwarded to the selected resolver; page content, passwords and messages are not inspected.

## Aggressiveness trade-offs

HaGeZi Multi ULTIMATE is intentionally more aggressive than PRO/PRO++. Its publisher warns that some legitimate domains and Meta/Facebook/Messenger/WhatsApp functions may be affected. The HaGeZi bypass list can also block domain-based access to VPN, Tor, proxy and encrypted-DNS services. Use custom allow rules for required false positives, and test banking, payment, sign-in, messaging and work apps.

## What is not guaranteed

This remains a DNS-only VpnService, not a full-tunnel firewall, TLS interceptor or browser content blocker. DoH/DoT/DoQ, hard-coded resolver IPs, direct-IP connections, cached answers, proxy/VPN clients that use IPs or unlisted endpoints, first-party ads, and adult content on shared/allowed platforms can bypass it. TCP DNS fallback and port-based enforcement of TCP/UDP 53 and 853 are not implemented. Cosmetic ad removal and URL-path blocking are also outside the current architecture.

## Test/build status

- Source-level JVM tests cover hostname normalization, wildcard suffix matching, false-positive checks, exact system exceptions, DNS packet parsing and response validation.
- The Android Gradle build and on-device tests must be run in Android Studio/a connected Android device. The available execution environment could not download the Gradle wrapper distribution, so a signed or build-verified APK is not included.
