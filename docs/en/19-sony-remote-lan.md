# 19 — Sony ILCE-6100: zero-cost LAN control through an existing OpenWrt router (2026-12)

This document is different from 01–18. It is about a **sibling body, the a6100**, and it
is the first section in this repository whose central claims were **checked on physical
hardware**, on 2026-12-14. Evidence labels: **[HW]** = executed on the camera and the
router that day; **[DOC]** = from Sony's published help/API material; **[INFER]** =
reasoned from those two. No firmware dumps, no disassembly, no camera modification.

The practical result: an a6100 sitting in its own `DIRECT-xxxx` Wi-Fi network is
reachable from ordinary LAN hosts, and its exposure settings and power zoom can be
read and changed over HTTP. Nothing was bought or installed for this.

> **Why this exists.** Sony's "Ctrl with Smartphone" mode turns the camera into a
> Wi-Fi access point with **one client** — normally a phone. A desktop, a NAS, a timer
> or a script on the LAN cannot talk to it at all. The usual answers cost something:
> a USB Wi-Fi adapter for the computer, a second dedicated device, a cloud relay, or
> a phone kept alive as a bridge. The router that already runs the network can do the
> job instead: join the camera's AP as a client and NAT it to LAN. **Hardware cost: 0.**
> No new port, no new box, no dependency on a phone, no internet-facing service.

---

## 1. Topology

```
   LAN 192.168.100.0/24                 camera's own Wi-Fi
   ┌──────────────────┐                 ┌────────────────────────┐
   │ zimaboard .117   │                 │ ILCE-6100              │
   │ NAS, etc.        │                 │ AP DIRECT-xxxx, ch 6   │
   └────────┬─────────┘                 │ IP 192.168.122.1       │
            │  Ethernet                │ HTTP API on :10000     │
   ┌────────▼──────────────────┐        └────────▲───────────────┘
   │ OpenWrt router .4        │   STA (wlan)    │
   │ zone lan ──forward──▶ zone cam             │
   │ NAT/masquerade on cam     ├────────────────┘
   └───────────────────────────┘
```

The camera is **not** joined to the LAN as a client; the router joins the camera.
No bridge, no VLAN, no change to LAN addressing. LAN keeps `192.168.100.0/24`, the
camera side is a separate routed/NATed network.

## 2. OpenWrt side — what was configured

Tested on **Banana Pi BPI-R4**, OpenWrt `25.12-SNAPSHOT r33508-abeb37aa3b`,
LuCI `26.304.26398` (ArgonTheme). [HW]

The router has three MT7996E radios. `radio0` is 2.4 GHz and already hosted two APs
(`iFixThis` on channel 1, `iFixThis-IoT`). A scan from `radio0` found the camera:

| Field | Value |
|---|---|
| SSID | `DIRECT-jCE1:ILCE-6100` (pattern `DIRECT-xx:ILCE-6100`) [HW] |
| BSSID | `D6:4D:A4:AA:BC:E7` (P2P GO address, locally administered) [HW] |
| Channel | 6 (2.437 GHz) [HW] |
| Security | WPA2 PSK / CCMP [HW] |
| Signal | −46 … −48 dBm [HW] |

Steps performed in LuCI (Network → Wireless → *Scan* → *Join Network*):

1. **Wireless interface (STA):** device `radio0`, mode Client, SSID as displayed by the
   camera, WPA passphrase as displayed by the camera, **Lock to BSSID** enabled,
   attached to a new network named `cam`. "Replace wireless configuration" left off.
2. **Network `cam`:** protocol **DHCP client**. The camera's DHCP server gave the
   router `192.168.0.2/16`. Two options were changed from their defaults:
   **Use default gateway = off** (`defaultroute 0`) and **Use DNS servers advertised by
   peer = off** (`peerdns 0`). Without this the camera could inject a second default
   route and break the router's PPPoE internet. [HW]
3. **Firewall zone `cam`:** input `REJECT`, output `ACCEPT`, intra-zone forward
   `REJECT`, **IPv4 masquerading on**, **MSS clamping on**, forwarding **from `lan` to
   `cam`**, no forwarding from `cam` to `lan`. [HW]

Equivalent UCI (passwords deliberately placeholders — the real values live only in
`/etc/config/wireless` on the router):

```sh
uci add wireless wifi-iface
uci set wireless.@wifi-iface[-1].device='radio0'
uci set wireless.@wifi-iface[-1].mode='sta'
uci set wireless.@wifi-iface[-1].ssid='DIRECT-xxxx:ILCE-6100'
uci set wireless.@wifi-iface[-1].key='<hasło z ekranu kamery>'
uci set wireless.@wifi-iface[-1].encryption='psk2'
uci set wireless.@wifi-iface[-1].bssid='D6:4D:A4:AA:BC:E7'
uci set wireless.@wifi-iface[-1].network='cam'

uci set network.cam=interface
uci set network.cam.proto='dhcp'
uci set network.cam.defaultroute='0'
uci set network.cam.peerdns='0'

uci add firewall zone
uci set firewall.@zone[-1].name='cam'
uci set firewall.@zone[-1].network='cam'
uci set firewall.@zone[-1].input='REJECT'
uci set firewall.@zone[-1].output='ACCEPT'
uci set firewall.@zone[-1].forward='REJECT'
uci set firewall.@zone[-1].masq='1'
uci set firewall.@zone[-1].mtu_fix='1'

uci add firewall forwarding
uci set firewall.@forwarding[-1].src='lan'
uci set firewall.@forwarding[-1].dest='cam'

uci commit && /etc/init.d/network restart && wifi restart
```

Masquerading is required: the camera has no route back to `192.168.100.0/24`, so LAN
hosts must appear to it as the router's `cam` address. [INFER, confirmed by working
two-way traffic — HW]

**Channel side effect.** `radio0` moved from channel 1 to channel 6, because a single
radio follows its STA's AP. The two 2.4 GHz APs moved with it and their clients
reassociated. [HW] If that is unacceptable, put the STA on a separate USB Wi-Fi dongle
(`radio1`/`radio2`) — this is the one thing that would cost hardware, and it is optional.

**Verification.** `ping 192.168.122.1` from a LAN host: 0% loss, TTL 63. LuCI showed
`Client "DIRECT-…" (phy0.0-sta0)` associated to the camera BSSID at 65 Mbit/s. The
router's default route and internet were unchanged. [HW]

## 3. Camera API reference

### 3.1 Transport and services

`POST http://192.168.122.1:10000/sony/<service>` with
`Content-Type: application/json`, body:

```json
{"method":"getAvailableApiList","params":[],"id":1,"version":"1.0"}
```

This is the **legacy Camera Remote API** used by Imaging Edge Mobile — *not* the newer
Camera Remote SDK (`:8080/sony/`, which does not list the a6100). [DOC + HW]

| Service | Versions | Notes |
|---|---|---|
| `camera` | 1.0–1.8 | everything useful |
| `system` | 1.0–1.2 | only `getVersions` / `getMethodTypes` |
| `accessControl` | 1.0 | only `actEnableMethods` (needs a developer signature) |
| `avContent` | 1.0–1.3 | only meta methods — no file browsing |

`getApplicationInfo` → `Smart Remote Control __SAK__`, API version `2.1.7`. [HW]

### 3.2 Discovery — how to avoid guessing

| Call | Gives |
|---|---|
| `getVersions` | service versions |
| `getAvailableApiList` | **methods enabled right now** — the authoritative list |
| `getMethodTypes` with `params:[""]` | exact parameter/return types for every method and version |
| `getSupportedX` / `getAvailableX` | what the model supports vs what is allowed in the current mode |
| `getEvent` with `params:[false]`, v1.8 | full live state on the first call after connecting, then only changes |
| `getTemporarilyUnavailableApiList` | temporary blocks |

`actZoom(string, string) → int`, `setWhiteBalance(string, bool, int) → int`,
`setExposureCompensation(int) → int` are examples of signatures straight from
`getMethodTypes`. [HW]

### 3.3 Available methods (53, captured 2026-12-14 in movie mode)

- **Actions:** `actZoom`, `actHalfPressShutter`, `cancelHalfPressShutter`,
  `startLiveview`, `stopLiveview`, `startMovieRec`, `stopMovieRec`
- **Setters:** `setExposureCompensation`, `setExposureMode`, `setFNumber`,
  `setIsoSpeedRate`, `setMovieFileFormat`, `setMovieQuality`, `setShutterSpeed`,
  `setWhiteBalance`
- **Getters (current + supported + available):** exposure mode/compensation, F-number,
  ISO, shutter speed, white balance, movie quality, movie file format, shoot mode,
  plus `getSupportedFlashMode`, `getSupportedSelfTimer`, `getSupportedProgramShift`,
  `getSupportedContShootingMode`, `getSupportedViewAngleMode`,
  `getSupportedNearModeInPF`, `getSupportedWirelessFlashSetting`
- **Meta:** `getApplicationInfo`, `getAvailableApiList`, `getEvent`, `getMethodTypes`,
  `getTemporarilyUnavailableApiList`, `getVersions`

The full literal list is in §6 and reproducible with `sony_remote.py apis`.

### 3.4 Readable live state (`getEvent` v1.8)

Schema includes `cameraStatus`, `zoomInformation` (`zoomPosition`, `zoomNumberBox`,
`zoomPositionCurrentBox`), `liveviewStatus`, `liveviewOrientation`, `takePictureUrl`,
`continuousError`, `triggeredError`, storage and recording counters, beep/camera/movie
settings, exposure block (mode, compensation, F-number, ISO, shutter, WB, flash, focus,
creative style, picture effect, program shift), `zoomScale`, `batteryInfo`,
`recordingTime`, `numberOfShots`, `autoPowerOff`, `lampMode`, `gpsStatus`,
`bluetoothRemotePowerMode`, `temporarilyUnavailableApiList`. [HW/DOC via `getMethodTypes`]

`getEvent` is edge-triggered: the first call returns the whole snapshot, later calls
only what changed, and publication lags by a few hundred milliseconds. Read a getter
(`getIsoSpeedRate`, `getFNumber`, …) when you need a guaranteed current value. [HW]

### 3.5 What is NOT available on this body/firmware

| Method | Response | Meaning |
|---|---|---|
| `setShootMode("still")` | `error 1` | `getAvailableShootMode` returns only `movie`; the mode dial cannot be overridden by API [HW] |
| `getZoomSetting` / `setZoomSetting` | `40401` | only `actZoom` exists — no zoom-mode switching [HW] |
| `getFlashMode`, `getSelfTimer`, `getViewAngleMode`, `getContShootingMode` | `error 1` | disabled in the current mode |
| `getFocusMode`, `getStillSize`, `getSceneSelection` | `40401` | not implemented |
| `actTakePicture`, `awaitTakePicture`, `startBulbShooting`, `startContShooting` | absent from `getAvailableApiList` | no still capture through this API |

Error codes observed: `1` = method not available in the current state, `40401` =
not implemented on this model, `12` = no such method on that service, `14` = bad
argument. `[0]` in `result` means success. [HW]

### 3.6 Exposure and zoom calls that were exercised

```sh
API=http://192.168.122.1:10000/sony/camera

# exposure — movie mode, exposure mode Manual, dial untouched
curl -s -X POST $API -d '{"method":"setIsoSpeedRate","params":["400"],"id":2,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"setShutterSpeed","params":["1/125"],"id":3,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"setFNumber","params":["5.6"],"id":4,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"getIsoSpeedRate","params":[],"id":5,"version":"1.0"}'

# zoom, continuous and single step
curl -s -X POST $API -d '{"method":"actZoom","params":["in","start"],"id":6,"version":"1.0"}'
sleep 2
curl -s -X POST $API -d '{"method":"actZoom","params":["out","stop"],"id":7,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"actZoom","params":["in","1shot"],"id":8,"version":"1.0"}'
```

Values must come from `getAvailable*` (not `getSupported*`): in movie mode the shutter
candidates are `1/4 … 1/4000` even though `getSupportedShutterSpeed` also lists `BULB`
and long exposures. Pass them as exact strings (`"1/125"`, not `125`). [HW]

Zoom position is an integer step counter, not millimetres; the observed rate was
about 1–1.5 steps/s. [HW]

## 4. `tools/sony_remote.py`

Small standard-library CLI written for this setup. Defaults `--host 192.168.122.1
--port 10000`. It validates `set` values against `getAvailable*` and reads the value
back after writing; `zoom` reads `zoomPosition` before and after and always sends
`stop` in a `finally` block.

```sh
python3 tools/sony_remote.py info
python3 tools/sony_remote.py apis
python3 tools/sony_remote.py set iso 400
python3 tools/sony_remote.py set shutter 1/125
python3 tools/sony_remote.py set aperture 5.6
python3 tools/sony_remote.py zoom in --seconds 2
python3 tools/sony_remote.py zoom out --seconds 2
python3 tools/sony_remote.py zoom in --step
python3 tools/sony_remote.py get getAvailableIsoSpeedRate
python3 tools/sony_remote.py events
```

## 5. Verification log — 2026-12-14 [HW]

| Test | Result |
|---|---|
| Camera on old LAN address `192.168.100.154` | no ARP, no ICMP, no TCP — unreachable |
| OpenWrt scan from `radio0` | found camera AP, ch 6, WPA2 PSK |
| STA association | `phy0.0-sta0` ↔ `D6:4D:A4:AA:BC:E7`, 65 Mbit/s |
| LAN → camera | `ping 192.168.122.1`, 0% loss, TTL 63 |
| Internet after config | unchanged, default route still via `192.168.100.4` |
| `getAvailableApiList` | 53 methods, including `actZoom` |
| ISO `AUTO → 400` | `result [0]`, readback `400`, restored to `AUTO` |
| Shutter `1/60 → 1/125` | `result [0]`, readback `1/125`, restored to `1/60` |
| Aperture `4.5 → 5.6` | `result [0]`, readback `5.6`, restored to `4.5` |
| Mode during all writes | `movie` + `Manual` throughout |
| Zoom `in` 2 s | `zoomPosition 0 → 3` |
| Zoom `out` 2 s | `zoomPosition 3 → 0` |

All changed values were restored after testing.

## 6. Literal `getAvailableApiList` (2026-12-14, movie mode)

```
actHalfPressShutter, actZoom, cancelHalfPressShutter,
getApplicationInfo, getAvailableApiList,
getAvailableExposureCompensation, getAvailableExposureMode, getAvailableFNumber,
getAvailableIsoSpeedRate, getAvailableMovieFileFormat, getAvailableMovieQuality,
getAvailableShootMode, getAvailableShutterSpeed, getAvailableWhiteBalance,
getEvent, getExposureCompensation, getExposureMode, getFNumber, getIsoSpeedRate,
getMovieFileFormat, getMovieQuality, getShootMode, getShutterSpeed,
getSupportedContShootingMode, getSupportedExposureCompensation,
getSupportedExposureMode, getSupportedFNumber, getSupportedFlashMode,
getSupportedIsoSpeedRate, getSupportedMovieFileFormat, getSupportedMovieQuality,
getSupportedNearModeInPF, getSupportedProgramShift, getSupportedSelfTimer,
getSupportedShootMode, getSupportedShutterSpeed, getSupportedViewAngleMode,
getSupportedWhiteBalance, getSupportedWirelessFlashSetting,
getTemporarilyUnavailableApiList, getWhiteBalance,
setExposureCompensation, setExposureMode, setFNumber, setIsoSpeedRate,
setMovieFileFormat, setMovieQuality, setShutterSpeed, setWhiteBalance,
startLiveview, startMovieRec, stopLiveview, stopMovieRec
```

## 7. Limits and security

- **One Wi-Fi client at a time.** The router occupies the slot; a phone running
  Imaging Edge Mobile cannot connect simultaneously. [DOC/HW]
- **No discovery across the router.** SSDP `239.255.255.250:1900` and mDNS are
  link-local. Apps that auto-discover the camera will not find it from LAN; call the
  API by IP. [INFER]
- **Camera AP is 2.4 GHz only**, and here on channel 6; the shared radio followed it.
- **Camera sleep/power-off drops the link.** "Always Connected" in the camera menu
  reduces this, at the cost of power. [DOC]
- **No credentials in this repository.** The password exists only in the router's
  `/etc/config/wireless` and in the camera; the UCI examples here use `<hasło …>`
  placeholders. The SSID is recorded in §2 purely as observed hardware evidence,
  not as a secret. The user reports the password is rotatable, so exposure is not
  considered a security issue.
- **Scope:** remote control of an a6100. It does not unlock still capture, AF control,
  menu items or any firmware modification on the a6000 described in 01–18.

## 8. Can the camera join the LAN and still serve the API? (A6000: no)

The gateway in §1 exists because the camera is not an ordinary LAN host. The obvious
alternative — let the camera join the Wi-Fi network and serve the API there — was tested
on the **A6000** (the a6100 stays behind the router). It does not work by configuration,
and this section records why, so the idea is not attempted again.

**Test setup.** OpenMemories:Tweak, installed through Sony-PMCA-RE over USB, exposes the
switch Sony hides: *Developer → Wifi settings* starts the camera's own activity
`com.sony.scalar.app.wifisettings.WifiSettings`, where SSID and password are entered.
*Enable Wifi* is a single `WifiManager.setWifiEnabled(true)`. *Enable Telnet* runs
`busybox telnetd -l sh`, which is an unauthenticated root shell on port 23. [HW]

The camera did join the LAN: `192.168.100.221/24`, default route via `192.168.100.4`,
signal −39 dBm. From its root shell:

| Item | Value |
|---|---|
| Kernel | `3.0.27_nl-rt106` armv7l, PREEMPT RT, Sony CE Linux |
| Driver | `ath6kl_sdio` + `cfg80211` |
| `ath0` | STA, MAC `00:AE:FA:75:5D:1D`, address from DHCP |
| `ath1` | second, virtual interface, MAC `02:AE:FA:75:DD:1D`, up, no address |
| Userspace | busybox only — no `iptables`, `socat`, `nc`, `curl` |

Then Smart Remote Control was started — the only process that serves `:10000`:

| Observation after SRC start | Result |
|---|---|
| `ping 192.168.100.221` | 0 of 3, then 0 of 12 across 60 s |
| ARP entry | `INCOMPLETE`, later `FAILED` |
| ports 23 and 10000 on the camera | closed |
| after exiting SRC | still unreachable; `/24` re-scanned, no `:10000` anywhere |
| recovery | re-enabling *Enable Wifi* in Tweak, by hand |

So **SRC takes the radio for its own AP and the station link dies**, and leaving the app
does not bring it back. The station state is not durable either: the switch is a runtime
call only, and a `DisableWiFiOnSuspend` receiver turns Wi-Fi off as soon as the app is
suspended, so the setting is lost when the camera sleeps. [HW]

**Consequence.** On this body the API and a LAN association are mutually exclusive:
`:10000` exists only inside SRC, and SRC runs only with the radio in AP mode. "Camera as a
normal LAN client with the API" is therefore not a configuration problem that a hidden
setting could solve. What remains is an own PlayMemories app serving control over the
station link — with a protocol of its own, see 09 — or the gateway of §1, which already
works at zero hardware cost. [HW/INFER]

Not established, and worth measuring if this is ever revisited:

- whether SRC binds `:10000` to `0.0.0.0` or only to the AP interface,
- whether the second interface (`ath1`) would survive a station association if SRC did
  not reconfigure the radio.

**Side finding:** the legacy API cannot identify the body. `system/getSystemInformation`
does not exist (`error 12`, and `5` at version 1.2), `getVersions` returns service
versions only (`["1.0","1.1","1.2"]`), and `getApplicationInfo` returns the application
name and version (`Smart Remote Control __SAK__ 2.1.7`), identical across models. Every
body in AP mode answers at `192.168.122.1`, so a controller has to map addresses to bodies
out of band.

**Security note:** while *Enable Telnet* is on, the camera offers an unauthenticated root
shell to the whole subnet. Acceptable for a body that is powered only for a session on a
trusted LAN; not acceptable as a permanent state.

## 9. Sources

- Sony ILCE-6100 Help Guide: *Ctrl w/ Smartphone*, *Imaging Edge*, *Operating the
  camera remotely* (SSID `DIRECT-xxxx`, one-client behaviour, "Always
  Connected"). [DOC]
- Sony Camera Remote API / Camera Remote Toolkit: supported-device list includes
  `ILCE-6100` (the newer Camera Remote SDK does not). [DOC]
- OpenWrt documentation: connecting a client Wi-Fi network, firewall zones and
  masquerading. [DOC]
- OpenMemories:Tweak (`ma1co/OpenMemories-Tweak`) and Sony-PMCA-RE
  (`ma1co/Sony-PMCA-RE`): the Developer tab, the hidden
  `com.sony.scalar.app.wifisettings.WifiSettings` activity, `telnetd -l sh`, and the
  `DisableWiFiOnSuspend` receiver — read from source. [DOC]
- Direct calls to `192.168.122.1:10000` and LuCI on `192.168.100.4`, 2026-12-14. [HW]
