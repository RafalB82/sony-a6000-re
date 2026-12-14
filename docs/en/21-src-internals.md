# 21 — Inside Sony's Smart Remote Control

`com.sony.imaging.app.srctrl`, version 4.31, pulled from the camera and decompiled with
jadx: 1,794 classes, 223,965 lines, most of it Sony's shared app framework. This document
is the map that made [20](20-lan-control-app.md) possible: what the app is, how it gets
keys, how it draws, and what it actually uses to move the camera.

## 1. Shape

| Part | What it is |
|---|---|
| `SRCtrl` activity | `Theme.Transparent`, full-screen `FrameLayout`, the shooting UI |
| `OrbAndroidServiceEx` | its own service, hosts the HTTP server (`ServerBuilder(port)`, port 10000) |
| `webapi/` (57 files, 18 295 lines) | the Camera Remote API: `SRCtrlServlet`, `Name`, availability, callbacks |
| `shooting/` (55 files, 4 109 lines) | the state machine: EE, capture, S1-on, AF, self-timer, interval |
| `base/shooting/` (306 files, 54 103 lines) | Sony's shared shooting framework, also used by the other camera apps |
| `HDMIInfoWrapper`, `DisplayModeObserver` | the display pipeline: per-device OSD, HDMI info |

It is not a thin remote: it is a **camera UI**, the same shape as the camera's own, with
the API bolted on. That is why it shows only an icon on the screen (its own OSD element)
while the picture and the parameters are its own too.

## 2. Keys

The framework delivers **ordinary `KeyEvent`s**; the physical key is
`event.getScanCode()`. On hardware the dispatcher passes events through untouched
(`KeyDispatchForSyskaku` → `superDispatchKeyEvent`); the `QEMU` variant only rewrites
emulator key codes into the same scan codes.

The authoritative table is `AppRoot.USER_KEYCODE` (74 constants). The ones that matter
here:

| Code | Name | Code | Name |
|---|---|---|---|
| 514 | MENU | 522 / 523 | SHUTTLE right / left (rear wheel) |
| 515 | MOVIE_REC | 525 / 526 | DIAL1 right / left (top dial) |
| 516 / 518 | S1_ON / S2_ON (half / full press) | 528 / 529 | DIAL2 right / left |
| 520 | FN | 620 | EV_DIAL_CHANGED |
| 608 | DISP | 621 | IRIS_DIAL_CHANGED |
| 513 / 229 | SK1 / SK2 | 610 / 611 | ZOOM_LEVER tele / wide |
| 232 | CENTER | 595 | DELETE (trash) |

`ScalarInput.getKeyStatus(code)` gives the held state for the ones that are switches
rather than events (clicks and turns).


### What this body actually does [HW]

Measured on an A6000 with a plain app (installed over ADB) holding the camera:

- The keys **do** arrive as ordinary `KeyEvent`s, with the physical key in
  `event.getScanCode()`. A logger shows the top dial as 525/526 and the rear dial as
  528/529.
- The **top dial is also handled by the firmware**: turning it changes the aperture even
  while the app owns the camera. An app that maps 525/526 on top of that would move the
  iris twice.
- The **rear dial is not handled by anyone**: 528/529 arrive and nothing happens, so the
  app maps them (shutter, through `CameraEx.incrementShutterSpeed`/`decrementShutterSpeed`).
- `MENU` reaches the app as a `KeyEvent` too, but the app reads it as a level with
  `ScalarInput.getKeyStatus(ISV_KEY_MENU)` and toggles its OSD on the rising edge.
- The **dial counters do not move**: `ISV_DIAL_KURU_CLOCKWISE`, `ISV_DIAL_1_CLOCKWISE` and
  their counter-clockwise twins stay at 0 while the dials turn. Polling them, the way
  `AppRoot`'s status table suggests, yields nothing on this body — the events are the
  source.

## 3. What actually moves the camera

The API setters do not reach into the firmware. They go through a family of proxies:

```
SRCtrlServlet.setIsoSpeedRate(iso)
  -> CameraProxyIsoNumber.set(iso)
     -> new OperationRequester().request(26, HandoffOperationInfo.CameraSettings.ISO_NUMBER, iso)
        -> StateController.getReceiver().mHandler.sendMessage(...)   // its own process
```

`OperationRequester` posts a message to the app's own state machine and waits for the
result, so the application is the one applying the change — through `CameraEx`, exactly
like the app in [20](20-lan-control-app.md). The difference is only that Sony's app owns
the shooting state and the UI as well.

## 4. Display

`HDMIInfoWrapper` decides what the HDMI output carries:

```java
if (Settings.getHDMIOSDOutput() == 0) {                  // menu: HDMI Info. Display = OFF
    mDisplayManager.setOSDOutput("DEVICE_ID_HDMI", "OSD_OUTPUT_OFF");
    mDisplayManager.switchDisplayOutputTo("DEVICE_ID_PANEL");
}
```

The OSD is a **per-device output**, not a global plane, which is why the app's overlay
stays on the panel and out of the stream. `controlGraphicsOutputAll(false)` — the other
candidate — is global and leaves Android views alone; the measurement is in
[20 §3](20-lan-control-app.md).

## 5. What was reproduced, and what was not

| SRC | This repository |
|---|---|
| live view through `CameraEx` | yes, `SurfaceView` + `SURFACE_TYPE_PUSH_BUFFERS` + retries |
| OSD with ISO / shutter / aperture / zoom | yes, one line, own values |
| HTTP control on `:10000` | yes, `/params`, `/set`, `/zoom`, `/disp` |
| OSD on the panel, clean HDMI | yes, `setOSDOutput("DEVICE_ID_HDMI", "OSD_OUTPUT_OFF")` |
| keys: wheel and dial | yes, by scan code: 522/523 shutter, 525/526 aperture |
| keys: MENU / DISP | yes, toggles the OSD |
| keys: S1/S2, AF, self-timer, interval | no — not needed for streaming |
| the camera's own menus and scene modes | no — that is a camera UI, not a remote |

## 6. The OSD

The on-screen overlay is three zones, assembled from `res/layout/shooting_parts_sid_*`
and 133 widget classes in `base/shooting/widget`:

| Zone | Widgets |
|---|---|
| footer | `AFIndicator`, `ShutterSpeedView`, `ApertureView`, `ExposureAndMeteredManualView`, `ISOSensitivityView`, `AELView`, `NDFilterFeedbackIcon` |
| info bar | `MediaInformationView`, `StillImageAspectratioIcon`, `StillImageSizeIcon`, `StillImageQualityIcon`, `MovieFramerateIcon`, `MovieBitrateIcon`, `MovieFormatIcon` |
| overlay | `GridLine`, `MeteringModeCircleView`, `MovieRecStateIcon`, `MovieRecTimeIcon`, `DigitalLevelView`, `ZoomBar`, `RemoteControlIcon`, … |

`RemoteControlIcon` is the "camera with a remote" mark that appears while a remote session
runs — the icon that made the app look like it was not on screen at all.

What this repository draws: one footer line — ISO, shutter, aperture, exposure
compensation, the mode letter and the zoom position — all of it from parameters that are
readable. The media, quality, movie-format, grid and level widgets are not reproduced: they
are fed by Sony's media and equipment callbacks, not by `Camera.Parameters`.

## 7. Where the two apps cannot meet

An app that holds `CameraEx` takes the camera away from the firmware UI: the screen goes
black, the buttons stop and PLAY can restart the body. Sony's app does not avoid this — it
*is* the UI, so there is nothing to take the camera from. Measured, with the details in
[20 §6](20-lan-control-app.md).

## 8. Sources

- `com.sony.imaging.app.srctrl` 4.31, decompiled with jadx 1.5.1 (APK pulled over ADB). [HW]
- `AppRoot.USER_KEYCODE`, `AppRoot.KeyDispatchForSaku/ForQEMU`, `OperationRequester`,
  `CameraProxy*`, `HDMIInfoWrapper`, `DisplayModeObserver` — read from that decompilation.
- Reflection dumps of `CameraEx`, `DisplayManager`, `ZoomInfo` taken on the camera. [HW]
