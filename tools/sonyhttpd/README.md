# SonyHttpd — HTTP control endpoint for the A6000

A minimal PMCA app that serves HTTP on the camera's own LAN address while the camera
stays a Wi-Fi **client**. It exists so the camera can be controlled without Smart Remote
Control, which is the only thing that serves the Camera Remote API and which takes the
radio for its own access point.

Documentation, measurements and pitfalls: [`docs/en/20-lan-control-app.md`](../../docs/en/20-lan-control-app.md).

## Build

Needs an Android SDK (platform + build-tools) and JDK 8+. Nothing else.

```bash
./build.sh                       # -> SonyHttpd.apk
BUILD_TOOLS=34.0.0 PLATFORM=android-33 ./build.sh
```

Signing is v1 only — the camera does not understand v2 or v3 — and any self-signed key is
accepted, as long as it is not a different key over an already installed package.

## Install

```bash
adb install SonyHttpd.apk
adb shell am start -n com.rafal.sonyhttpd/.MainActivity
```

Reinstall with `adb uninstall` first: `adb install -r` leaves the old task behind and
`am start` then answers *"Activity not started, its current task has been brought to the
front"* without starting a process.

## Endpoints

| Request | Effect |
|---|---|
| `/` | fixed JSON, a liveness check |
| `/params` | every parameter `CameraEx` exposes, one `key=value` per line |
| `/set?scene-mode=manual-exposure&shutter=1/125&iso=400&aperture=5.6` | write, then read back |
| `/zoom?dir=in&speed=4&ms=400` | drive the zoom: `in` / `out`, `speed` 1–8, `ms` how long |
| `/osd?v=0` / `?v=1` | hide or show the status bar — HDMI mirrors the LCD, so the bar is in the stream |
| `/disp?osd=hdmi:off` / `?osd=hdmi:on` | keep the OSD on the panel and out of the HDMI output, like Sony's own app |
| `/disp?out=panel\|hdmi\|finder` | route the display output |
| `/disp?g=0\|1[&ms=N]` | the graphics plane, global — hides every UI including the camera's; restores itself after `ms` |
| `/cls?name=com.sony.scalar.hardware.CameraEx` | reflection dump of a Sony class |
| `/exit` | close the app: the camera, the display and the listening socket are released |

## Keys

The camera's keys arrive as ordinary `KeyEvent`s with the physical key in
`event.getScanCode()`. Two of them are worth knowing:

- **525 / 526** — the top dial. The firmware applies it as well (it moves the aperture on
  its own), so the app must not map it, or the iris moves twice.
- **528 / 529** — the rear dial. Nothing handles it, so the app drives the shutter with
  `CameraEx.incrementShutterSpeed` / `decrementShutterSpeed`.

`MENU` is read as a level through `ScalarInput.getKeyStatus(ISV_KEY_MENU)` and toggles the
OSD. The dial *counters* (`ISV_DIAL_*_CLOCKWISE`) stay at zero on this body; the events are
the source of truth.

## Notes

- The camera is opened once through `CameraEx` and held: the exposure mode only survives
  while the session lives, so `scene-mode` would otherwise fall back to P after every
  request.
- The first `startPreview` is refused on this body and is retried every 250 ms.
- The app keeps one `DisplayManager` for its lifetime and finishes it on the way out, with
  the OSD switched back on for HDMI: exiting never leaves the camera with its OSD hidden
  from the stream or its UI invisible.
- Every camera call runs on a worker with a six-second deadline, so a frozen session (the
  mode dial does that) is reported instead of hanging the endpoint. The body still needs a
  restart to recover.
- There is **no authentication**. Run it on a network you trust, and close it with `/exit`
  when the session ends.
