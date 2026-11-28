# SessionCam

A small Android app for controlling a GoPro HERO4 Session (and other HERO4-era cameras) without GoPro Quik.

- **Bluetooth (optional):** scan, pair, turn the camera's Wi-Fi on, record/stop, sleep
- **Wi-Fi:** join the camera's access point from inside the app and send all traffic there
- **Live:** low-latency preview (UDP 8554 relayed to libVLC, with the keep-alive the camera needs), record button, video/looping/photo/burst/time lapse modes with each mode's settings
- **Settings:** orientation, default mode, LED, beeps, video format, preview stream quality, clock, locate, power off, and the camera's Wi-Fi name and password
- **Help:** an ⓘ button next to each setting explains what it does
- **Media:** list files with thumbnails, tap a video to play it from the camera without downloading, download to `Movies/SessionCam` or `Pictures/SessionCam`
- **Wake (Wi-Fi):** Wake-on-LAN to the camera, using the MAC address saved from the first connection

Requires Android 10 or newer. No Google services, no account.

## Build

1. Open this folder in an Android Studio version that supports Android Gradle plugin 9.5.
2. Let Gradle sync. It downloads the plugin, Compose, libVLC and the Android 37.2 SDK.
3. Plug in your phone with USB debugging on, then press Run.

From a terminal: `./gradlew installDebug`. A local build is signed with your own debug key, so it can't install over a release.

### Tests

`./gradlew testDebugUnitTest` runs the unit tests (no phone or camera needed). GitHub Actions runs them before every build, so a failing test blocks a release.

### Prebuilt APK

Download the APK from the latest release and install it. Pushing a `v*` tag builds a release (non-debuggable) APK and publishes it (`.github/workflows/build.yml`). Pushes to `main` and pull requests only build an unsigned APK to check that it compiles.

Releases are signed with a fixed key, so from v0.5.2 a newer one installs over the old and keeps your saved cameras. Anything older has to be uninstalled once.

The key lives in the repository's Actions secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_PASSWORD`), and only the release job can read it. Keep a backup: without it, a new key means uninstalling again.

## Cameras

Saved cameras are on the **Cameras** screen. To add one, tap **Add camera** there, start app pairing on the camera, tap **Search for camera**, and when Android asks for the PIN type `00` followed by the camera's four digits. The app turns the camera's Wi-Fi on, reads its name and password, and joins.

A camera that answers is saved. If it was reached over Bluetooth, its Wi-Fi password is then replaced with a random one, which the app checks by reading it back from the camera. **Edit** on the Cameras screen shows the password, renames the camera or removes it. If you're ever locked out, reset the camera's wireless settings.

Several cameras can be saved. The last one used reconnects when the app opens (there's a switch for that).

## First run

1. On the camera, open the Wi-Fi menu and choose app mode. The camera's SSID and password are whatever you set when it was first paired. The factory password is `goprohero`. If you've forgotten them, reset the camera's Wi-Fi.
2. **Connect** tab: enter the SSID and password, then tap Connect. Approve the system dialog. Android remembers this approval.
3. If the camera is showing a 4-digit PIN, enter it under **Pairing PIN** and tap **Pair**. This is separate from the Wi-Fi password. Bluetooth isn't needed for this.
4. The log should show `Camera: HERO4 Session, firmware …`. If it says the camera isn't answering, the phone joined the network but 10.5.5.9 didn't respond. Make sure the camera's Wi-Fi is set to app mode.
5. **Live** and **Media** tabs work from here.

The camera may ignore requests until it receives a wake packet. After a fresh install, enter its MAC address under **Camera MAC** so the app can send one. The app fills it in itself once the camera has answered.

To share the log, tap **Copy log**, or long-press to select part of it.

Bluetooth is optional. Tap Scan with the camera in pairing mode, then tap the camera. If the log says **"no BLE control service"**, this camera doesn't accept BLE commands, so use Wi-Fi only.

## Code map

| File | What it does |
|---|---|
| `ble/GoProBle.kt` | Scan, bond, GATT, command writes (service `FEA6`, characteristics `…0072` and `…0073`) |
| `wifi/CameraWifi.kt` | `WifiNetworkSpecifier` + `bindProcessToNetwork` (avoids traffic leaking onto mobile data) |
| `wifi/WakeOnLan.kt` | Magic packet to 10.5.5.9:9 |
| `api/GoProApi.kt` | gpControl HTTP API: shutter, mode, status, info, media list, thumbnails, downloads |
| `stream/PreviewRelay.kt` | Receives the preview on UDP 8554, forwards it to the player, and sends `_GPHD_:0:0:2:0.000000` every 2.5 s so it doesn't stop |
| `CameraViewModel.kt` | Wires it all together; saves SSID, password, MAC, and last BLE address |
| `ui/*.kt` | Compose screens |

## Untested / likely to need tweaking

- **BLE on the HERO4 Session:** the command bytes come from the HERO5–HERO7 protocol. The Session may not advertise service `FEA6`, or may need pairing from the camera menu first.
- **Status fields:** the app reads `8` (recording), `2` (battery 0–3, 4 = charging), and `35` (seconds of video left), based on the community HERO4 documentation. Check the raw JSON from `/gp/gpControl/status` if a value looks wrong.
- **Wake-on-LAN:** this only works while the phone is still on the camera's network, i.e. shortly after the camera goes to sleep.
- **libVLC version:** it's pinned to 3.5.1. Bump it to the latest 3.x on Maven Central if you need 16 KB-page device support (Android 15+ on some phones).

## References

- Wi-Fi API: https://github.com/KonradIT/goprowifihack (HERO4 section)
- BLE format: https://gopro.github.io/OpenGoPro/ble and https://github.com/KonradIT/gopro-ble-py
