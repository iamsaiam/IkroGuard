# IkroGuard filter list sources and licensing

IkroGuard uses DNS hostname lists. The bundled asset files are the offline baseline. When the Android VPN service starts, it attempts to download the configured remote feeds. The running service checks for due updates every six hours; after a successful update, each merged file is downloaded again only when at least 24 hours old. The app keeps the previous validated file if any configured source fails validation. The merged adult feed set is roughly 402,000 published entries before overlap/deduplication; the ad set is roughly 472,000 before overlap/deduplication. Upstream counts change over time.

## Adult and bypass protection feeds

- HaGeZi NSFW (adult domains, plain-hostname format; upstream lists 309,545 entries at the time of this revision):
  `https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/nsfw-onlydomains.txt`
- StevenBlack porn-only hosts list:
  `https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts`
- HaGeZi encrypted DNS / VPN / Tor / proxy bypass domains (upstream lists about 15,419 entries at the time of this revision):
  `https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/doh-vpn-proxy-bypass-onlydomains.txt`

The bypass feed is included in the Adult Protection block set. This is deliberately restrictive: it can block domain-based access to known VPN, proxy, Tor and encrypted-DNS services. It does not block clients connecting directly to hard-coded IP addresses and does not inspect or block encrypted traffic by port.

## Advertising, tracking and threat-domain feeds

- HaGeZi Multi ULTIMATE (aggressive ad/tracker/telemetry/malware and unwanted-domain list, plain-hostname format; upstream lists 311,289 entries at the time of this revision):
  `https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/ultimate-onlydomains.txt`
- HaGeZi Pop-Up Ads (upstream lists 74,674 entries at the time of this revision):
  `https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/popupads-onlydomains.txt`
- StevenBlack general hosts list:
  `https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts`

Multi ULTIMATE is intentionally the aggressive tier. HaGeZi warns that it can block some legitimate domains and may affect Meta/Facebook/Messenger/WhatsApp functionality. Custom allow rules are available for false positives. The list version and counts change upstream; counts are not a promise of unique domains in IkroGuard because feeds overlap and entries are deduplicated.

## Upstream family DNS option

The DNS provider menu also includes CleanBrowsing Family (`185.228.168.168`, `185.228.169.168`) as an optional upstream. Its Family filter is documented by CleanBrowsing as blocking adult/pornographic and explicit sites, proxy/VPN domains, and enforcing SafeSearch on supported search/video services. The app keeps its local blocklists active whichever upstream is selected. Family resolver fallback chains never fall back to an unfiltered resolver. Provider-side classification is external and cannot guarantee detection of every site.

## Licensing and attribution

HaGeZi publishes its lists under GPL-3.0 and states that a copy of the license must accompany redistribution of the lists. This project downloads those lists at runtime rather than bundling their data files in the source archive. Before redistributing the app or bundling any HaGeZi-derived data, review the current license and third-party source terms:
`https://github.com/hagezi/dns-blocklists/blob/main/LICENSE`

StevenBlack's hosts repository is MIT-licensed. Keep the applicable attribution and license notice if its list data is repackaged:
`https://github.com/StevenBlack/hosts`

The app source archive itself does not include copies of the live HaGeZi feed files.

## Refresh and safety limits

- Refresh due-check: every six hours while the VPN service is running; a successful feed file is only downloaded again after 24 hours.
- HTTPS only; bounded download size, line length and domain count.
- Hostname-only parsing. URL paths and unsupported rule syntax are rejected; this avoids turning `example.com/path` into a block of all `example.com`.
- All sources for a merged list must validate before the replacement is committed. The old list is retained on failure.
- Bundled assets remain usable offline.

## Important limitations

IkroGuard is a DNS filter, not a full traffic proxy or browser content filter. It can block a listed domain only when the app receives that domain's DNS lookup. It cannot guarantee blocking:

- DoH, DoT or DoQ requests that bypass Android's system DNS path;
- VPN/proxy clients using hard-coded IPs, unlisted domains or cached connections;
- direct-IP access;
- adult content hosted on an otherwise allowed platform or on the same hostname as benign content;
- first-party advertisements served from the same hostname as the page/video;
- URL paths or page elements/cosmetic ad slots.

HaGeZi's own bypass-list documentation says DNS enforcement also requires redirecting/blocking standard TCP/UDP 53 and blocking DoT/DoQ on TCP/UDP 853. This app does not yet implement a full-tunnel packet forwarder or port-based firewall, so its bypass list is best-effort domain blocking, not enforcement of those network controls.
