# Sony A6000 (ILCE-6000) — reverse-engineering notes

**Bilingual repository: [English](README.md) · [Polski](README.pl.md)**

Reverse-engineering notes on a 2014 Sony A6000: what is inside the firmware, what can
be changed, and what the hardware does not allow. Everything here was derived from
**files** — Sony firmware update packages, Sony service manuals, and the open-source
tooling from the *nex-hack* and *OpenMemories* projects — and from runs of the
open-source A6000 QEMU machine — plus hardware runs where a document says so.

> **Scope and disclaimer.** The repository tree contains documentation and tools only.
> No Sony binaries, no NAND dumps and no personal data are committed. Modified custom
> firmware builds are published only as GitHub Release assets, not in git history.
> Most statements are either *verified from files*, *observed in the open-source QEMU
> emulator* (`[E]` in the documents), or clearly flagged as hypotheses; where something
> was checked on a physical camera the document says so (`[HW]`, as in
> [19](docs/en/19-sony-remote-lan.md)). Following anything here can damage your camera.
> **You break it, you keep both pieces.**

---

## Custom firmware release — fw-3.35

**[fw-3.35](https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.35)** is the complete
custom firmware release for the ILCE-6000 (base 3.21, model remains `ILCE-6000`):

- **Setup → USB Power Active (On/Off)** — persistent menu item backed by Backup
  `0x010701d0` (`0` = On, `1` = Off). Wait ~2–5 s after changing it for the background
  `usbsync.sh` helper to save `/setting/Backup.bin`.
- **On:** a conditional kernel gate (flag `0x40333ff0`) suppresses USB/MTP-screen events
  and the early hook sends `USB_CHG_IC_SET` (`0xd20 0xa0 0x02 0x0a 0x00`) with retries —
  the camera runs from USB power with normal UI and no USB screen.
- **Off:** the kernel gate is `0`, stock USB paths run again, no `USB_CHG_IC_SET` is sent;
  the USB/MTP screen, MTP `054c:08b7 ILCE-6000` and Mass Storage work normally.
- **Verified on hardware (2026-12-18):** both On and Off; SWD flag/branches checked;
  `pmca-console info` reports Model `ILCE-6000`, firmware `3.35`. Full details:
  [22](docs/en/22-usb-power.md) §12 and [STAGE2B_CFW_335.md](tools/recovery/STAGE2B_CFW_335.md).
- **Release assets:** `A6000-CFW-3.35-full.zip` (complete bundle: `firmware_packed.dat` +
  `nflasha10-3.35.img` + README + checksums, SHA-256
  `785de34e5760b0d1c1e26d9be9b7dad5657b9f442260de864d9e2204f775a09c`),
  `firmware_packed.dat` (`07f87acc153ae9a30822c782dbbc976644f87068e515587c31ccc16f00b56981`),
  `nflasha10-3.35.img` (`059ec0a19ae4b6bf1ec276ae58eaf8ebc22e828b715e07bb00fd132623deb914`),
  and `SHA256SUMS-3.35.txt`.
- **Installation:** write `nflasha10-3.35.img` to `/dev/nflasha10` (SWD BootMode3 +
  `updatershell`), unbind host `usb-storage` before PMCA flashing, disable any legacy
  `com.rafal.tweakboot` helper (`tweakboot_enabled = 0`), and flash `firmware_packed.dat`
  (`3.34 → 3.35`). The earlier `fw-3.23` release remains available as history.
- **Naming note:** this local `fw-3.35` release (based on 3.21) is separate from the
  external `nicolvus` CFW series numbered 3.93–4.35 described in [18](docs/en/18-cfw-wbi-film-video.md).

---

## What this is

A structured knowledge base about the ILCE-6000 platform:

| # | Document | What it answers |
|---|---|---|
| 01 | [Hardware](docs/en/01-hardware.md) | Which chips are on the board (confirmed by Sony service manuals) |
| 02 | [Firmware layout](docs/en/02-firmware-layout.md) | Real partition table, NAND map, what each partition holds |
| 03 | [Integrity and flashing](docs/en/03-integrity-and-flashing.md) | CRC32 manifests, no signatures, what can be rebuilt and flashed |
| 04 | [Settings store](docs/en/04-settings-store.md) | `Backup.bin`, known property IDs, the 11 per-region defaults |
| 05 | [DFE](docs/en/05-dfe.md) | The front-end MCU: firmware, register map, phase-detect AF, log channel |
| 06 | [AV DSP and scenarios](docs/en/06-av-dsp-scenario.md) | `sabin` programs, encoder variants, plug-in scenarios |
| 07 | [Lens](docs/en/07-lens.md) | Lens control layers, E-mount wire protocol, the `av-cam` AF gate, why manual lenses get no AF |
| 08 | [Sibling models](docs/en/08-sibling-models.md) | The 66 CXD90014 models, A6000 vs A6300, why 4K is impossible |
| 09 | [Prior art](docs/en/09-prior-art.md) | Who already walked this path, and where they stopped |
| 10 | [Open questions](docs/en/10-open-questions.md) | What is still unknown and how to attack it |
| 11 | [SWD and recovery](docs/en/11-swd-recovery.md) | The debug port, the one-register injection that boots the factory updater, how a bricked camera was recovered |
| 12 | [Partition images (TPZL)](docs/en/12-partition-format.md) | The undocumented compression format, and the constraints that make a modified image boot |
| 13 | [Darwin shutter patch](docs/en/13-darwin-shutter-patch.md) | Two bytes in the power/shutter MCU: what they disable, what stays alive |
| 14 | [EFCS/Electronic selector](docs/en/14-efcs-selector.md) | The added shutter-mode function, from the bricking to the working electronic shutter (3.30) and the NVRAM EFCS tables |
| 15 | [Exposure and uniformity](docs/en/15-exposure-and-uniformity.md) | What the silent shutter really gives: 7 ms, 15.2 µs/row, 61 ms readout, and the RAM fix |
| 16 | [Service manual](docs/en/16-service-manual.md) | Sheet map, debug balls and connectors, and how the shutter is actually wired |
| 17 | [Emulator and ISP](docs/en/17-emulator-and-isp.md) | What the a6000 QEMU machine and the camera-verified ISP map add, and where they stop |
| 18 | [CFW 3.93–4.35, WBI, film, video](docs/en/18-cfw-wbi-film-video.md) | What the CFW series, warm-boot image, 38 film looks and the second emulator lane add, and where they stop |
| 19 | [a6100 remote control over LAN](docs/en/19-sony-remote-lan.md) | Zero-cost OpenWrt STA + NAT gateway to the camera's `DIRECT-xxxx` AP; full API inventory, exposure/zoom control, verified on hardware; §8 records the A6000 negative result for letting the camera join the LAN instead |
| 20 | [A6000 as a LAN client: HTTP control from an app](docs/en/20-lan-control-app.md) | A PMCA app that never touches Wi-Fi: live view, HTTP on `:10000`, ISO/shutter/exposure mode and aperture through `CameraEx`, and the five things this body refuses |
| 21 | [Inside Sony's Smart Remote Control](docs/en/21-src-internals.md) | The decompiled app: module map, the 74 scan codes and where they come from, how its setters reach the camera, and the per-device OSD that keeps HDMI clean |
| 22 | [USB power on the A6000: no-flash power, screen bypass and the A6300/A6500 feature](docs/en/22-usb-power.md) | Why the sibling modules do not transfer; the verified no-flash `USB_CHG_IC_SET` route through the OZ8072 power path; the `tweakboot` helper and RAM patch that hide the USB mode screen on hot-plug; current draw and the boot-with-cable limit; **firmware 3.35 Setup → USB Power Active On/Off** (§12) and recovery notes |
| — | [E-mount electrical reference](docs/en/e_mount_re.md) | Contacts, probe points, service UART, and how to capture the lens bus |
| — | [Sources](docs/en/99-sources.md) | References with a credibility grade per source |

Polish originals (working notes, longer and messier) live in
[`docs/pl/raw/`](docs/pl/raw/) and are the source material for both language sets.

### Why there is an a6100 section here (zero-cost LAN control)

Sony's "Ctrl with Smartphone" turns the camera into a one-client Wi-Fi AP, so ordinary
LAN hosts cannot reach it at all. The existing OpenWrt router joins that AP as a client
and NATs it to LAN — no USB adapter, no extra box, no cloud relay, no phone kept alive
as a bridge, and no change to LAN addressing. The a6100 then answers the legacy Camera
Remote API at `192.168.122.1:10000`: ISO, shutter, aperture, white balance and power
zoom are readable and writable in movie/manual mode **without touching the mode dial**.
This is the first part of the repository verified on physical hardware — see [19](docs/en/19-sony-remote-lan.md).
Letting the camera join the LAN instead was tested and fails: Smart Remote Control takes
the radio for its own AP and the station link dies (§8).

## Key findings in one screen

| Finding | Evidence class |
|---|---|
| **No cryptographic signatures on CXD90014 firmware.** Integrity is CRC32 in `*.sum` manifests, recomputable by anyone | verified — recomputed all manifests |
| **A modified firmware can be repacked byte-identically.** `fwtool.py unpack` → `pack` reproduces Sony's file with the same SHA-256 | verified — `29aef21a…892f` |
| The real partition table is shipped **inside** the firmware (`0300_partconf/partinf.conf`); NAND is 463.75 MiB, 15 partitions, no gaps | verified |
| Only `nflasha3/5/7/15/16` are ever rewritten by an update. User data (`nflasha17`) and settings (`nflasha2`) survive | verified |
| The updater checks **only** CRC32 + main/sub LSI type + NAND capacity. No authorship, no version check | verified from update scripts |
| The firmware ships **11 complete `Backup.bin` files, one per region** → all 16 102 properties are available offline | verified |
| **Shutter counter = `Backup.bin` `0x01850005 + 0x20`** (`uint32` LE, 256 B block): mechanical curtain events (+2/frame EFCS Off, +1/frame EFCS On); equals Sony EXIF `ShutterCount`/`ShutterCount2` before capture. `0x3c032d`/`0x3c0339` are media counters, not shutter | reported `[HW]` by an external contributor, one 3.21 body — see [04](docs/en/04-settings-store.md) §3 |
| **DFE (`CXD90027GF`) is a real ARM MCU** with 83 procedures doing phase-detect AF (ZPD), defect correction (DFECAM0–5) and sensor timing (SSG) | verified — Ghidra 12.1.4 |
| DFE log output goes to a **RAM buffer at `0x0102D000`**, not a UART | verified |
| **4K is impossible on A6000** — the Beaune codec (`CXD4236`) is only on A6300's board | verified — service manuals + firmware |
| A6000 and A6300 share the **same DFE part** (`IC6200 = CXD90027GF`); only the firmware generation differs (2014 vs 2015) | verified — service manuals |
| Focus confirmation with a dumb manual lens is unreachable: the body gates AF on a capability message (`NID_LENS_INFORMATION`) sent by the lens, and `av-cam` refuses the contrast-AF scan unless the lens reports **type 4** or the `0x8019` id. Forcing those flags, the view inhibit and a zero-filled lens descriptor in the QEMU emulator did not unlock AF-S/AF-C | verified — strings in `libObj.so`, `av-cam` static analysis, emulator runs — see [07](docs/en/07-lens.md) |
| **A6000 boots in QEMU** from the official updater alone; ISP gamma, colour matrix, saturation, sharpness and WB gains were measured on a real 3.21 body, with RAM-only menu, Look and 6 MP-RAW mods | reported by an external contributor, not by the author — see [17](docs/en/17-emulator-and-isp.md) |
| The **electronic shutter works** on the external CFW since 3.30, calibrated in firmware 3.77; the CFW series is now at 4.35, and video playback — once "FILM-PB-1" — was traced to the cold boot of stock 3.21 plus a wrong DMM map, not to a patch; it plays with the corrected map | reported by an external contributor, one camera — see [18](docs/en/18-cfw-wbi-film-video.md) §6/§11 |
| **a6100 reachable from LAN with zero new hardware** — the existing OpenWrt router joins the camera's `DIRECT-xxxx` AP as a client and NATs it to LAN; `actZoom` and ISO/shutter/aperture are writable in movie/manual mode | verified on physical hardware — see [19](docs/en/19-sony-remote-lan.md) |
| **A6000 runs from USB without flashing**, and custom firmware **[3.35](https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.35)** adds a persistent **Setup → USB Power Active (On/Off)** item: On suppresses USB-screen events and sends `USB_CHG_IC_SET`; Off runs stock USB/MTP/Mass Storage without `USB_CHG_IC_SET`. Darwin's `USB_CHG_IC_SET` order switches the OZ8072 power path on; a RAM-patch helper re-applies it at boot, hides the USB mode screen on hot-plug and autostarts Wi-Fi/telnet/ADB. Working no-flash recipe: boot without USB, wait for the helper, then plug USB; running draw is 550–790 mA | verified on physical hardware — see [22](docs/en/22-usb-power.md) §4.4–§4.5, §12 and [fw-3.35](https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.35) |

## Repository contents

```
docs/en/            English documents (01–22, 99) + e_mount_re.md
docs/pl/            Polish translations of the same set
docs/pl/raw/        original Polish working notes (source material)
tools/backup.py     CLI for Backup.bin: info / list / get / known / diff
tools/apply-dfe-names.py   Ghidra script that reproduces the DFE symbol names
tools/patch_focus_confirm.py   experimental libObj patcher for lens-free AF (negative result)
tools/sony_remote.py CLI for the a6100 Camera Remote API: info / apis / get / set / zoom / events
tools/recovery/     SWD recovery configs, RAM USB patch, and 3.23/3.35 CFW deployment notes
data/dfe-names.txt  83 named procedures of dfe.bin
references/         machine-readable source list
```

## What is deliberately **not** here

- Sony firmware images (official or decrypted) and NAND dumps (device-specific/personal data) in git history
- Service manual PDFs (third-party distribution; links are given instead)
- Extracted `dfe.bin`, `av-cam.bin`, `sabin` programs

Modified firmware artifacts (`firmware_packed.dat`, the sanitized `nflasha10` helper image,
and the complete CFW zip) are published only as GitHub Release assets, not in the
repository tree — see [fw-3.35](https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.35).

All of those are reproducible from Sony's public update files with the tools listed
in [`99-sources.md`](docs/en/99-sources.md).

## Reproducing from scratch

```bash
# 1. Get an official updater (link in 99-sources.md), then:
pip install pycryptodomex pyyaml
git clone https://github.com/ma1co/fwtool.py
python fwtool.py/fwtool.py unpack -f FirmwareData_ILCE6000V321.dat -o fw

# 2. Settings store
python tools/backup.py info fw/firmware.tar_unpacked/0110_backup/SYSMUSASHI-DSLR/DM_UUD3/CX77500_ALLLANG.bin
python tools/backup.py known fw/firmware.tar_unpacked/0110_backup/SYSMUSASHI-DSLR/DM_UUD3/CX77500_ALLLANG.bin

# 3. DFE firmware (Ghidra): raw binary, ARM LE v7, base 0x01000000
#    then run tools/apply-dfe-names.py
```

## License

Documentation and scripts: MIT (see [LICENSE](LICENSE)).
Firmware, service manuals, and third-party tools remain the property of their
respective owners and are not redistributed here.
