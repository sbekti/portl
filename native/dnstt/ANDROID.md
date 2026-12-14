# dnstt on Android

Portl uses the canonical dnstt client, unpatched.

| Item | Value |
|---|---|
| Source | `https://www.bamsoftware.com/git/dnstt.git` |
| Pin | `0c5c52a57d899c05428c116898941761a2ed83c2` (v1.20260501.0) |
| License | CC0 1.0 |
| Build | `scripts/build-native` |

## Why no patch

The Mygod fork adds a Unix-socket `protect()` path for Android. Portl does not use it.
The whole app UID is excluded from its own VPN (`Builder.addDisallowedApplication`), and
the child process inherits that UID. Its DNS and DoH/DoT sockets therefore use the
underlying network, not the TUN. Keeping the upstream client avoids carrying a Go patch
and a `SCM_RIGHTS` server.

If a device ever ignores the exclusion for the child process, the fork's protect socket
is the documented fallback. It is not part of v1.

## Build

The client is cross-compiled as a PIE executable named `libdnstt.so`, so Android extracts
it to `nativeLibraryDir` with execute permission:

```sh
CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android31-clang \
CGO_ENABLED=1 GOOS=android GOARCH=arm64 GOTOOLCHAIN=local \
go build -buildmode=pie -trimpath \
  -ldflags='-s -w -extldflags=-Wl,-z,max-page-size=16384' \
  -o app/src/main/jniLibs/arm64-v8a/libdnstt.so ./dnstt-client
```

The binary is ELF `DYN`, AArch64, with 16 KB LOAD alignment. Verify with `readelf -h` and
`readelf -l`. Android's installer extracts native entries with mode 0755
(`NativeLibraryHelper` sets `S_IRWXU | S_IRGRP | S_IXGRP | S_IROTH | S_IXOTH`), so
`ProcessBuilder` can execute the copy in `nativeLibraryDir`. That is why the APK needs
`packaging.jniLibs.useLegacyPackaging = true` (`extractNativeLibs="true"`).

## Argument semantics

```sh
dnstt-client -udp RESOLVER:PORT -pubkey HEX DOMAIN 127.0.0.1:LOCAL_PORT
dnstt-client -dot RESOLVER:PORT -pubkey HEX DOMAIN 127.0.0.1:LOCAL_PORT
dnstt-client -doh HTTPS_URL -pubkey HEX DOMAIN 127.0.0.1:LOCAL_PORT
```

- The last argument is the local TCP listener. It is **not** the remote proxy.
- The server side dials a fixed upstream target, which is Dante at `127.0.0.1:1080`.
- hev speaks SOCKS5 to the local listener; the handshake travels end-to-end to Dante.
- The client multiplexes every TCP stream over one KCP/Noise session.
- Plain UDP is the default but is unencrypted and easy to identify. DoH/DoT are the
  private options.
