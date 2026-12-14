# Manual test checklist

Run this before a release. Use a test server from `docs/server.md`, and do not route adb
over the VPN you are testing: a whole-device VPN can cut the adb connection. Use USB for device-wide tests. With wireless ADB, select only a dedicated test app.

Record the result in the table at the end and attach the log or a screenshot to the
release notes when a step fails.

## 1. Build and install

- [ ] `scripts/deploy` builds the release APK, installs it, and opens Portl.
- [ ] The launcher shows the Portl icon and label.
- [ ] The app opens without a crash.
- [ ] The app version in Settings > About matches the release.

## 2. Server

- [ ] Add a server. Save validates every field and focuses the first invalid field.
- [ ] An invalid domain, key, DNS server, and empty name each show an error after editing.
- [ ] Changing the transport fills the matching default DNS server only when the field
      was empty or still the previous default.
- [ ] Each transport shows its own one-line explanation.
- [ ] With UDP, **Use this network's DNS server** hides the DNS server field; DoT and DoH
      hide the switch.
- [ ] Cancel leaves no server behind; changed drafts ask before discarding.
- [ ] Edit the server in Settings. Home shows the saved name and Reconnect applies the change.
- [ ] Delete asks for confirmation and returns Home to Add server.
- [ ] Deleting the connected server disconnects first.
- [ ] Restart the app; the server and routing survive.

## 3. Connect

- [ ] With **Only selected apps** routing and a test app, turn on the Home switch and grant the VPN permission.
- [ ] The switch turns on and Home shows Connected.
- [ ] The notification shows the server name and connected state, but not the tunnel
      domain; Disconnect in the notification works.
- [ ] Logs contain `socks handshake ok`.
- [ ] A selected browser loads `https://example.com` and the public IP is the server.
- [ ] Disconnect from Home or the notification returns to the disconnected state.
- [ ] Edit the active server or routing. A pending-changes message offers Reconnect. Saving alone does not change the running connection.
- [ ] Turn on the Home switch and deny the VPN permission; the app explains and does not crash.

### Dashboard and adaptive Settings

- [ ] Generate traffic in a routed browser. Check both chart modes and the session totals.
- [ ] Switch between narrow and wide windows. Keep the chart selection and server draft.
- [ ] Visit another category with unsaved changes. Return to Server and verify the draft.
- [ ] Leaving Settings with unsaved edits offers a single discard prompt.
- [ ] Verify that automatic recovery increments retries and preserves totals.
- [ ] Disconnect and confirm that the last session stops updating.

## 4. Native path

- [ ] `adb shell ls -l /data/app/*/com.bekti.portl-*/lib/arm64/libdnstt.so` shows the
      executable bit, and `execve` succeeds (the tunnel connects).
- [ ] `adb shell ps -A | grep libdnstt.so` shows one child while connected and none
      after disconnect.
- [ ] `adb shell ip link show tun0` shows the interface while connected and not after
      disconnect.
- [ ] No `hev-socks5-tunnel` error appears in Logs.
- [ ] A second connect after disconnect works.
- [ ] Force-stop the app while connected; relaunch and confirm no orphan child or TUN.

## 5. Per-app routing

- [ ] **Only** with one browser: only that browser uses the tunnel; another browser
      reaches the network directly.
- [ ] **Except** with one browser: that browser is direct; another browser uses the
      tunnel.
- [ ] **Only** with no apps selected: Connect is refused with a message, and a direct
      connection is not established.
- [ ] Uninstall a selected app, then connect: the stale package is skipped and the
      tunnel still starts.
- [ ] Portl itself always reaches the network directly in all three modes.
- [ ] On a network with IPv6, a routed browser opening `http://[2606:4700:4700::1111]/`
      fails at once with "Unable to connect"; nothing goes out over the Wi-Fi's IPv6.
- [ ] Settings > Apps hides Portl and lists launchable apps with icons.
- [ ] Search matches both label and package name.
- [ ] A wide window or tablet shows the Settings list and detail side by side.

## 6. Logs

- [ ] Logs open from Settings.
- [ ] New lines follow at the bottom.
- [ ] Scrolling up stops the follow; scrolling back to the bottom resumes it.
- [ ] Copy puts the whole buffer on the clipboard.
- [ ] Clear empties the screen and `filesDir/logs/portl.log`.
- [ ] Log lines contain no domain, public key, or DNS server.
- [ ] The log file rotates instead of growing without bound.

## 7. About and Diagnostics

- [ ] Settings > About shows the version, license, and both links.
- [ ] Both links open in a browser.
- [ ] Copy report details copies the version, device, tunnel state, counts, routing, and
      recent log lines, and contains no domain, public key, DNS server, or traffic.
- [ ] Disconnected, Settings > Diagnostics > Run checks passes the network rows and every
      route that reaches the server, with times; the tunnel rows say to connect first.
- [ ] Connected, the two tunnel rows pass.
- [ ] **Use** on a working route saves it, the row shows **In use**, and the snackbar's
      **Reconnect** applies it.
- [ ] The network DNS row names the same server the tunnel uses (IPv4 first).
- [ ] Results survive rotation and a window resize; **Run again** replaces them.

## 8. Lifecycle and network changes

- [ ] Rotate the screen on Home, the form, Apps, Logs, and About; no state is lost.
- [ ] Press Back from every screen; navigation matches the layout (two-pane or one-pane).
- [ ] Turn the screen off for 5 minutes; the foreground service stays connected.
- [ ] Enable airplane mode; Home shows waiting for network and selected traffic remains blocked.
- [ ] Disable airplane mode; the tunnel reconnects automatically.
- [ ] Switch Wi-Fi networks or Wi-Fi/mobile data; the tunnel recovers without direct traffic bypass.
- [ ] Stop the server while connected; failed health checks trigger recovery.
- [ ] Disconnect during a pending handshake or retry; cleanup completes without orphan processes.
- [ ] Revoke the VPN in Android settings; the app cleans up and reports it.
- [ ] Test with always-on VPN and "Block connections without VPN" if available.

## 9. Transports and DNS servers

- [ ] UDP: connect and load a page.
- [ ] UDP with **Use this network's DNS server**: the dnstt process uses the network's DNS
      server, and a page loads.
- [ ] DoT: connect and load a page.
- [ ] DoH by hostname: connect and load a page; confirm the child process does not loop.
- [ ] A wrong public key fails with a clear message and no leaked key in Logs.
- [ ] A resolvable but broken tunnel domain fails with a clear message.

## 10. Font scale and accessibility

- [ ] Set font size to the largest setting (at least 2.0x).
- [ ] Home, the profile form, Apps, Logs, and About show no clipped or
      overlapping text.
- [ ] TalkBack reads every icon button, checkbox, radio button, and list row.
- [ ] The tunnel status is readable without relying on color alone.
- [ ] Tap targets are at least 48 dp.

## 11. Release

- [ ] `versionName` and `versionCode` in `app/build.gradle.kts` are raised, committed,
      and pushed, and CI passed for that commit.
- [ ] Install the release APK over the debug APK; the signature matches and data
      survives.
- [ ] Pushing the `v<versionName>` tag publishes the GitHub Release with
      `portl-<versionName>.apk`; the notes show the signing certificate, and
      `gh attestation verify` passes for the downloaded APK.

## Automated UI checks

Run local unit tests and build the device test APK:

```sh
scripts/gradle-docker --max-workers=1 :app:testDebugUnitTest :app:assembleDebugAndroidTest
```

Run Compose behavior tests with a connected device:

```sh
scripts/gradle-docker --max-workers=1 :app:connectedDebugAndroidTest
```

The screenshot suite uses AGP test suites. Render and compare previews with:

```sh
scripts/gradle-docker --max-workers=1 :app:testDebugScreenshotTestDefaultTestSuite
```

Reference images live in `app/src/screenshotTestDefaultDebug/` and are not committed.
Render them with `:app:updateDebugScreenshotTestDefaultTestSuite`, inspect them, and
compare later changes against them. Do not accept changed images merely to make tests
pass. Preview coverage does not prove system insets, keyboard behavior,
TalkBack, native operation, or real-network recovery; test those on a device.

## Results

| Date | Device / Android | Server | Build | Result | Notes |
|---|---|---|---|---|---|
