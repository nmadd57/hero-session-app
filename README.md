<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/header-dark.png">
    <img src="docs/header-light.png" alt="SessionCam, for the HERO4 Session" width="760">
  </picture>
</h1>

Control a GoPro HERO4 Session from an Android phone, without GoPro Quik. Connect over Bluetooth and Wi-Fi, watch the live preview, change settings, and play or download what's on the card. Android 10 or newer. No Google services, no account.

**Website and docs: [session.cam](https://session.cam)**

> [!CAUTION]
> **Adding a camera over Bluetooth replaces its Wi-Fi password with a random one.** The app keeps it, and **Edit** on the Cameras screen shows it. If you're ever locked out, reset the camera's wireless settings.

## 1. Install

Download the APK from the [latest release](../../releases/latest) and open it on your phone.

Releases are signed with a fixed key, so from v0.5.2 a newer one installs over the old and keeps your saved cameras. Anything older has to be uninstalled once.

## 2. Add your camera

1. Start app pairing on the camera.
2. In the app, open **Cameras** and tap **Add camera**, then **Search for camera**.
3. When Android asks for the PIN, type `00` followed by the camera's four digits.
4. Approve the system dialog to join the camera's Wi-Fi.

The app turns the camera's Wi-Fi on, reads its name and password, and joins. A camera that answers is saved. Several cameras can be saved and renamed, and the last one used reconnects when the app opens (there's a switch for that).

## 3. Pair for the live preview

The camera only streams to a phone it has been paired with over Wi-Fi. This is needed once.

1. With the phone connected to the camera, start app pairing on the camera again.
2. On the **Connect** tab, open **Manual connection and pairing**.
3. Enter the four-digit PIN the camera shows and tap **Pair**.

## What's in the app

| Tab | What you can do |
|---|---|
| **Cameras** | Connect to a saved camera, add one, rename or remove it, see its Wi-Fi password |
| **Connect** | See Wi-Fi, Bluetooth, battery and recording status; disconnect, wake or sleep the camera; connect by hand; copy the log |
| **Live** | Watch the preview, record or shoot, switch between video, looping, photo, burst and time lapse, and change each mode's settings |
| **Media** | Browse files with thumbnails and dates, play a video straight from the camera, download to `Movies/SessionCam` or `Pictures/SessionCam` |
| **Settings** | Orientation, default mode, LED, beeps, video format, preview stream, clock (also set on each connect), locate, power off, the camera's Wi-Fi name and password (or a new random one), and an experimental option to join the camera to another network |

An ⓘ button next to a setting explains what it does.

## Help

<details>
<summary><b>Connecting without Bluetooth</b> · join the camera's network by hand</summary>
<br>

1. On the camera, turn the wireless on and choose app mode.
2. On the **Connect** tab, open **Manual connection and pairing**, enter the network name and password, and tap **Connect**. The factory password is `goprohero`. If you've forgotten yours, reset the camera's Wi-Fi.
3. The log should show `Camera: HERO4 Session, firmware …`.

The camera's password is only replaced automatically when Bluetooth is connected to it.

</details>

<details>
<summary><b>The camera doesn't answer</b> · wake packets and the log</summary>
<br>

The camera can have its Wi-Fi up while ignoring requests until it receives a wake packet. The app sends one using the camera's MAC address, which it reads from the camera once it has answered. After a fresh install it can be entered under **Camera MAC** in the manual connection group. **Wake** only works while the phone is still on the camera's network.

The log is kept when the app closes. To share it, tap **Copy log** on the **Connect** tab, or long-press to select part of it.

</details>

<details>
<summary><b>Known issues</b></summary>
<br>

- Changing the live preview stream settings (bit rate and window size) doesn't appear to work yet.
- The preview is low resolution and lags by about a second. That comes from the camera.
- Joining another Wi-Fi network doesn't work on firmware HX1.01.02.00: it's a one-byte firmware bug, not something the app can work around. Details: [Wi-Fi networking](https://session.cam/docs/wifi.html), [Firmware](https://session.cam/docs/firmware.html).
- Only the HERO4 Session has been used with this app. Other HERO4-era cameras may behave differently.

</details>

## Development

<details>
<summary><b>Build and test</b> · Android Studio or the command line</summary>
<br>

Open this folder in an Android Studio version that supports Android Gradle plugin 9.5 and press **Run**, or use a terminal:

```sh
./gradlew installDebug        # build and install on a connected phone
./gradlew testDebugUnitTest   # unit tests, no phone or camera needed
```

A local build is signed with your own debug key, so it can't install over a release.

</details>

<details>
<summary><b>Releases</b> · what GitHub Actions does</summary>
<br>

Pushes to `main` and pull requests run the tests and build an unsigned APK. Pushing a `v*` tag also signs a release APK and publishes it ([`build.yml`](.github/workflows/build.yml)). A failing test blocks the release.

The website at [session.cam](https://session.cam) is the static files in `site/`, published by [`pages.yml`](.github/workflows/pages.yml) when they change on `main`.

The signing key lives in the repository's Actions secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_PASSWORD`), and only the release job can read it. Keep a backup: without it, a new key means uninstalling the app again.

</details>

<details>
<summary><b>Code map</b></summary>
<br>

Paths are under `app/src/main/java/space/galaxyone/sessioncam/`.

| File | What it does |
|---|---|
| `CameraViewModel.kt` | Connecting, settings, preview and downloads |
| `CameraStore.kt`, `CameraPasswords.kt` | Saved cameras, and generating and tracking their Wi-Fi passwords |
| `ble/GoProBle.kt` | Scan, pair, read the Wi-Fi name, password and battery, turn Wi-Fi on and off |
| `wifi/CameraWifi.kt` | `WifiNetworkSpecifier` + `bindProcessToNetwork`, so traffic doesn't leak onto mobile data |
| `wifi/WakeOnLan.kt` | The wake packet |
| `api/GoProApi.kt` | The gpControl HTTP API: shutter, modes, settings, status, media, pairing |
| `api/CameraSchema.kt` | The settings and options the camera reports |
| `api/CameraTls.java` | TLS for pairing, which the camera only offers in an old version |
| `stream/PreviewRelay.kt` | Receives the preview on UDP 8554, forwards it to libVLC and keeps the stream alive |
| `ui/*.kt` | Compose screens |

</details>

## References

- Wi-Fi API: [KonradIT/goprowifihack](https://github.com/KonradIT/goprowifihack) (HERO4 section)
- Bluetooth: [Open GoPro](https://gopro.github.io/OpenGoPro/docs/ble/protocol/ble_setup) and [KonradIT/gopro-ble-py](https://github.com/KonradIT/gopro-ble-py)
