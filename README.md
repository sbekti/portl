# Portl

Portl is a private Android VPN that carries TCP traffic through a DNS tunnel on a
domain you control. It wraps [dnstt](https://www.bamsoftware.com/software/dnstt/) in a
native Kotlin `VpnService` and runs
[hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) as the SOCKS5 client.

It is built for personal use: one owner, one server, and a sideloaded APK. There are no
accounts, analytics, ads, or cloud services.

## Install

Requirements:

- Android 12 or later (API 31).
- An arm64 phone or tablet. This build ships `arm64-v8a` only.
- A server set up as described in [`docs/server.md`](docs/server.md).

Download the APK from GitHub Releases and install it:

```sh
adb install -r portl-0.1.0.apk
```

Android will warn that the app is from an unknown source. Allow installs from your file
manager or browser when prompted.

The APK is signed with the Portl key. Check the signing certificate before installing
an update:

```sh
apksigner verify --print-certs portl-0.1.0.apk
```

SHA-256: `94:3e:ed:3f:99:e0:8f:2e:58:5b:a3:73:7f:35:e3:f5:35:41:ef:0e:2e:f4:39:ff:7f:e5:73:cf:1e:f5:79:0c`

Updates must be signed with the same key. If the fingerprint changes, do not install the
update.

To check that an APK was built from this repository by its release workflow, run
`gh attestation verify portl-0.1.0.apk -R sbekti/portl`.

## Use

1. Create the DNS records, dnstt-server, and Dante proxy from
   [`docs/server.md`](docs/server.md).
2. Open **Settings > Server** and enter a name, the tunnel domain, and the 64-character
   public key.
3. Pick a transport and the DNS server Portl sends its queries to:
   - **UDP** is the fastest and the easiest to block. Turn on **Use this network's DNS
     server** to use whatever DNS server the current Wi-Fi or mobile network hands out;
     on planes and hotel Wi-Fi it is often the only route that works.
   - **DoT** and **DoH** are encrypted and harder to block, but slower.
4. Open **Settings > Apps**. Choose **All apps** for device-wide TCP routing,
   **Only selected apps** for a limited set, or **All except selected apps** for
   exceptions. Portl itself always stays outside its VPN.
5. Turn on the Home switch. Grant the VPN permission the first time.
   Turn the switch off to stop. After editing the server or routing, tap
   **Reconnect** to apply changes to a running tunnel.
6. On a new network, open **Settings > Diagnostics** and tap **Run checks**. It shows
   whether the network allows normal internet, which routes reach your server, and, while
   connected, whether pages load through the tunnel. Tap **Use** on a route that works to
   switch to it.

Home shows 60 seconds of upload and download activity. Switch between byte and packet rates.
Totals include traffic at the VPN interface, even if a remote site never answers. The health
check measures whether the SOCKS5 server answered through the tunnel. Automatic recovery
keeps the same totals. The last session stays in memory until the next connection or process exit.

The tunnel carries TCP only. Apps that require UDP, such as some games and VoIP calls,
will not work. Browsers usually fall back to TCP.

## Security and privacy

- dnstt authenticates the server to the client. It does **not** authenticate the client
  to the server. Anyone who learns the tunnel domain and public key can use the tunnel
  while the server runs. Keep both private.
- A network observer sees DNS queries unless you use DoH or DoT, plus timing and volume.
  They can infer that a tunnel is present. DoH/DoT hide the destination from the local
  network, not from the DNS server they use.
- The app makes no network calls other than the tunnel and the links you tap. It sends no
  telemetry.
- Logs redact the public key, domain, and DNS server. Copied report details omit them
  too, and Settings > Diagnostics never shows the domain or key. The notification shows
  the server name, not the tunnel domain.
- The server's SOCKS5 proxy must listen on localhost and block access to private
  networks. The `dnstt-server` image in `docs/server.md` does this.
- While connected, the tunnel's local port on `127.0.0.1` accepts any app on the device,
  including apps excluded from the VPN. dnstt does not authenticate clients, so closing
  this would need proxy authentication on the server.

## Limitations

- TCP over DNS only. No UDP, QUIC, ICMP, or VoIP.
- Throughput is roughly 0.25 to 1.5 Mbps, and latency is high.
- Reconnects automatically after network changes and failed tunnel health checks. Routed traffic stays blocked during recovery until you disconnect. Android lockdown is required for protection through process death or VPN revocation.
- IPv4 only. Routed apps cannot reach IPv6 addresses; Android rejects those connections
  at once so they never leave the tunnel's protection.
- One tunnel at a time.
- No client authentication to dnstt in v1.
- A whole-device VPN can interrupt adb, casting, and local-network access. Use USB or a
  second device while testing.
- English only for v1. Strings are externalized for later translations.

## Build

The build needs Docker. The host needs no Java.

```sh
# Debug APK.
scripts/build-apk debug

# Native libraries, formatting, tests, lint, and a release APK.
scripts/build-apk release

# Build the release APK and install it on the connected device.
scripts/deploy
```

CI builds the release APK with a throwaway key on every push to `main` and every pull
request, and keeps it as a build artifact. Pushing a tag such as `v0.1.0` that matches
`versionName` publishes a release signed with the Portl key. CI reads the key from the
`SIGNING_KEY` (the base64 `signing.p12`) and `SIGNING_PASSWORD` secrets of the `release`
environment, which only `v*` tags can use. It checks the APK's certificate against the
fingerprint above and attests where the APK was built. Releases are immutable: raise
`versionName` and `versionCode` to fix one.

`scripts/build-apk` runs `scripts/build-native`, which clones the pinned dnstt and hev
sources into `.cache/native-src` and compiles them inside the build image. The native
libraries land in `app/src/main/jniLibs/arm64-v8a/` and are build outputs, not source.

The APK is at `app/build/outputs/apk/debug/app-debug.apk` or
`app/build/outputs/apk/release/app-release.apk`. It is signed with the Portl key in
`~/.local/share/portl`. Android only installs updates signed with the same key, so keep
a private backup of that folder; the key is not in this repository. A build stops when the
key is missing. `CREATE_SIGNING_KEY=1` creates a new key instead; an APK signed with it
cannot update an installed release.

## Project layout

| Path | What it is |
|---|---|
| `app/` | The Android app. |
| `native/` | dnstt and hev build notes. |
| `scripts/` | Build and deploy scripts. |
| `.github/workflows/ci.yml` | CI: native libraries, the release APK, unit tests, and lint on every push and pull request, signed with a throwaway key. |
| `.github/workflows/release.yml` | Release: on a `v*` tag, the release APK signed with the Portl key, published as a GitHub Release. |
| `docs/` | Server setup and manual test checklist. |
| `.cache/` | Gradle, Android, Go, and native source caches. Never committed. |
| `build/` | Build outputs only. |

Screenshot previews cover compact, medium, and expanded windows, large text, and dark
mode. They render locally and are not committed. Real-device tunnel tests are still
required; see [`docs/testing.md`](docs/testing.md).

## License

Portl is licensed under the Apache License 2.0. See `LICENSE` and `NOTICE` for the
bundled dnstt (CC0) and hev-socks5-tunnel (MIT) notices.
