# 20 — A6000 as a LAN client: HTTP control from an app on the camera

[19](19-sony-remote-lan.md) keeps the camera as an access point and puts a router in
front of it. This document does the opposite: the camera joins the ordinary Wi-Fi network
as a **client**, and a small app running on the camera serves HTTP to the LAN. No second
radio, no NAT, no per-camera gateway.

Measured on an A6000 on 2026-12-14 from the OpenMemories-Tweak root shell and over ADB.
The app is in [`tools/sonyhttpd/`](../../tools/sonyhttpd/).

## 1. Why

Smart Remote Control is the only thing that serves `:10000`, and starting it takes the
radio for its own Wi-Fi Direct group — the station link dies and does not come back
(19 §8). So the camera cannot be both a LAN client and answer the API.

But the API is not the only way to control the camera. A PMCA app can drive the camera
through Sony's own `CameraEx`, and if that app **never touches Wi-Fi**, the station link
stays up. That is the whole trick:

| | SRC | this app |
|---|---|---|
| Wi-Fi | creates a P2P group | untouched |
| Address | camera is `192.168.122.1`, one client | camera gets a DHCP lease from your LAN |
| Cameras per AP | one, because each is an AP | any number, they are all clients |
| Control path | HTTP API on `:10000` | own HTTP on `:10000` |

## 2. What works [HW]

The app opens the camera, renders its live view, shows an OSD and answers HTTP on
`0.0.0.0:10000` to the LAN:

| Element | Result |
|---|---|
| `CameraEx.open(0, null)` → `getNormalCamera()` | opens, `268` parameters visible |
| Live view on a `SurfaceView` | works, after `SURFACE_TYPE_PUSH_BUFFERS` + retries (§3) |
| Read parameters | `iso-sensitivity`, `shutter-speed-nume/deno`, `aperture`, `scene-mode`, … |
| `scene-mode=manual-exposure` | applies and **stays**, because the session is held |
| ISO | `iso-sensitivity=400` holds |
| Shutter | `1/125` holds in M (applied a moment after the call) |
| Aperture | `f/5.6` reached by stepping `incrementAperture`/`decrementAperture` |
| Zoom | `startZoom(0, speed)` in, `startZoom(1, speed)` out, `stopZoom()` to end; `ZoomInfo` reports the position |
| Clean HDMI output | no title bar, `FLAG_FULLSCREEN`, `/osd?v=0` |
| Exit | `GET /exit` |

## 3. The five things this body insists on [HW]

1. **`SurfaceHolder.setType(SURFACE_TYPE_PUSH_BUFFERS)`** before adding the callback.
   Without it the preview never starts.
2. **The first `startPreview()` is refused** — `RuntimeException: startPreview failed` —
   and the screen stays dark. Ask again every 250 ms; ours takes it after a few tries.
3. **Open through `CameraEx`, not `Camera.open()`.** With `Camera.open()` the preview is
   refused as well; through `CameraEx` it works.
4. **`aperture` cannot be written through `Camera.Parameters`.** It is accepted, ignored,
   and read back unchanged. The only way that moves the iris is
   `CameraEx.incrementAperture()` / `decrementAperture()`, stepped until the reported
   value matches.
5. **`zoom` is not in `Camera.Parameters` either** — it reports `zoom-supported=false`.
   `CameraEx.startZoom(direction, speed)` drives it: **0 towards tele, 1 towards wide**,
   `2` throws; `stopZoom()` ends the move. `setZoomChangeListener` hands back a
   `ZoomInfo` whose public fields carry `opticalPosition`, `opticalMagnification` and,
   past the optical end, the digital stage (`digitalZoomType=super-resolution`). Measured
   on the 16-50 PZ: `0` at 1.0× out to `100` at 3.1×.
6. **`scene-mode` only survives while the session lives.** Written and read back as
   `manual-exposure`, it reverts to `program-auto` the moment the camera is closed. A
   server that opens the camera per request can never hold M; this one holds it.

## 4. Procedure

```bash
cd tools/sonyhttpd && ./build.sh                     # aapt, javac, d8, zipalign, apksigner (v1)
adb install SonyHttpd.apk                            # plain adb works; PMCA-RE is not needed
adb shell am start -n com.rafal.sonyhttpd/.MainActivity
```

The camera's Wi-Fi client is set up once, in the camera: OpenMemories-Tweak →
*Developer → Wifi settings* → SSID and password, then *Enable Wifi*.

Then, from any host on the LAN:

```bash
curl http://<camera>:10000/
curl "http://<camera>:10000/set?scene-mode=manual-exposure&iso=400&shutter=1/125"
curl "http://<camera>:10000/set?aperture=5.6"
curl "http://<camera>:10000/zoom?dir=in&speed=4&ms=400"
curl "http://<camera>:10000/osd?v=0"        # clean picture on the LCD and in HDMI
curl http://<camera>:10000/exit
```

## 5. Pitfalls, and how they look [HW]

| Symptom | Cause | Fix |
|---|---|---|
| `camera not open (no preview surface)` | the display is off, so no surface is created | wake the camera; the wake lock keeps it on, it cannot turn it on |
| grey, backlit screen, buttons dead | the process was killed while its activity was resumed — `mResumedActivity: null` | reboot; never kill the process, use `/exit` |
| `am start` answers *"Activity not started…"* and no process appears | `adb install -r` left the old task behind | `adb uninstall` first, then install |
| the router's 2.4 GHz APs disappear from every client | the router's STA is still trying to reach a camera AP that is switched off, and the radio wedges | disable that STA (or the `cam` interface), then `wifi reload` |
| `MENU` does nothing | on this body the key arrives as a Sony `ScalarInput` code (514), not as an Android `KeyEvent` | exit over HTTP |
| the app's bar shows up in the HDMI stream | HDMI mirrors the panel, so the window title and the overlay are part of the picture | `FEATURE_NO_TITLE` + `FLAG_FULLSCREEN` in the app, then `/osd?v=0` |
| the overlay is still in HDMI after all of that | an app's views are mirrored to both outputs. `DisplayManager.controlGraphicsOutputAll(false)` does not touch them, and installing through PMCA-RE instead of `adb` changes nothing | only `/osd?v=0`; see §6 |
| `pmca-console info` reports a different model | the body may carry a model-name patch | trust the hardware, not the string |

## 6. Limits

- **No authentication.** The endpoint answers anyone on the LAN. Close it with `/exit`,
  and keep the camera on a network you trust.
- **The app owns the camera while it runs**, so the camera's own UI cannot be used at the
  same time. Control and live view are in the app.
- **Recording start/stop was not implemented.** `CameraEx` exposes
  `burstableTakePicture`, `cancelTakePicture`, interval recording and more through its
  listener interfaces; that is the obvious next step, not a measured result.
- **HDMI mirrors the panel, and an app cannot split the two.** Everything the app draws
  lands in the stream, so the status bar has to be switched off with `/osd?v=0`.

  Measured, so that it is not tried again: `DisplayManager.controlGraphicsOutputAll(false)`
  — the call Sony's own app uses — leaves the app's views untouched (they stay on both
  outputs), and installing through PMCA-RE instead of `adb`, then launching from Sony's
  Application List, changes nothing either. SRC's OSD stays off HDMI because it is drawn
  through the camera's own display pipeline (`avio`), the one behind *HDMI Info. Display*,
  not through Android views.
- **One app instance per body**, but this is exactly what makes several cameras cheap:
  each one gets its own DHCP address, so nothing collides and no gateway is needed.

## 7. Sources

- `ma1co/Sony-PMCA-RE` — install channel, `updatershell`, `serviceshell`. [DOC]
- `ma1co/OpenMemories-Tweak` — root shell and the hidden Wi-Fi settings screen. [DOC]
- `voxivoid/recipe-lab-sony-pmca` — the working preview setup
  (`SURFACE_TYPE_PUSH_BUFFERS`, the 250 ms retry loop) and the proof that a self-signed
  v1 APK installs and runs on this body. [DOC]
- Camera decompilation of `com.sony.imaging.app.srctrl` 4.31 — `CameraEx` usage,
  `createEmptyParameters` / `createParametersModifier`, and the exposure-mode flow. [DOC]
- Direct calls over `adb` and `curl` to the camera, 2026-12-14. [HW]
