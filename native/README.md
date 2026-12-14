# Native components

Built by `scripts/build-native` inside the pinned build image.

- `dnstt`: canonical upstream, unpatched. See `dnstt/ANDROID.md`. The client is packaged
  as `libdnstt.so` (a PIE executable) so Android extracts it with execute permission.
- `hev-socks5-tunnel`: built with
  `PKGNAME=com/bekti/portl/vpn CLSNAME=HevTunnel` so its JNI methods bind to the
  Kotlin `HevTunnel` object. The build applies `hev/atomic-stats.patch` so the JNI
  sampler can read each counter while the forwarding thread updates it.

Pinned source checkouts live in `.cache/native-src`. Generated `.so` files go to
`app/src/main/jniLibs/<abi>/` and are not committed.
