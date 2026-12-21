# 99 — Sources and credibility

Grades: **A** = primary source (code, official documentation, file we verified),
**B** = secondary but careful, **C** = community write-up, **D** = single unverified
source — treat as hypothesis.

## A — primary

| Source | Use |
|---|---|
| Sony firmware update `Update_ILCE6000V321` / `ILCE6300V201` | everything about partitions, settings defaults, DFE, DSP |
| Sony **SERVICE MANUAL LEVEL 3** — `ILCE-6000/6000L/6000Y`, `ILCE-6300/6300L/6300M` | chip identification (`IC6200 = CXD90027GF`, `IC9012 = CXD4236-1GG`, `IC5700 = MB9AF004BGL`) |
| `ma1co/fwtool.py` | unpack/pack, crypter definitions, `devices.yml` model database |
| `ma1co/Sony-PMCA-RE` | `Backup.bin` parser, updatershell, `usbshell.cpp`, `updaterbody.cpp` |
| `ma1co/OpenMemories-Platform` | `api/backup.cpp` (property IDs), `api/tweaks.cpp` (values) |
| `ma1co/OpenMemories-Docs/hardware.rst` | SoC/DFE/codec/power-IC families, µITRON note |
| `ma1co/SA-DSP` | Ghidra processor spec for `sabin` |
| `ma1co/qemu`, `ma1co/OpenMemories-CI` | firmware emulation infrastructure |
| `erik-smit/nex-hack` | C implementation of firmware repack/encrypt |

## B — secondary, careful

- **nex-hack wiki** (`personal-view.com/faqs/sony-hack/*`, read via Wayback):
  `fwtool`, `fwencryption`, `nex6-av-cam.bin-reversing`.
  First-hand by the tool authors, but incomplete.
- **Wikipedia "Bionz"** — chip pairings per model; the article carries maintenance
  warnings and mixes naming conventions ("CXD90027GF SoC" vs OpenMemories' CXD90014).
- **iFixit teardown, Sony a7R II** — `CXD4236-1GG` identification.
- **`voxivoid/recipe-lab-sony-pmca`** — verified A6000 setting-ID map, with the
  disassembly method documented; single author but methodologically transparent.
- **`CHIZI11/sony-a6000-shutter-count-re`** (checked 2026-12-21) — sanitized notes on
  the ILCE-6000 3.21 shutter counter: Backup property `0x01850005` (256 B, `attr=0x0a`),
  `+0x20` `uint32` LE = mechanical shutter-curtain events (EFCS Off +2/frame, EFCS On
  +1/frame), matching EXIF `ShutterCount`/`ShutterCount2` before capture; `+0x24`
  advances +1/frame; `0x003c032d`/`0x003c0339` ruled out as media counters. Includes a
  reversible write test and safety protocol. External `[HW]` result on **one** 3.21 body,
  not independently re-run here; the offline 3.21 default corpus confirms the property
  exists (256 B, `attr=0x0a`, zero-filled). See [04](04-settings-store.md) §3.
- **`ivica00/bionz-x-research`** — BIONZ X/XR clean-room emulation and mods. Its A6000
  material (`emulators/a6000/`, `docs/a6000/`, `mods/a6000/`) is an **external receipt**
  from `voxivoid` and `Kagander`, with per-claim evidence labels and SHA-256 of the
  inputs. Machine code GPL-2.0-or-later; upstream documentation CC BY 4.0 (the mirrored
  look-kit README says MIT); no CXD90045 claim. See [17](17-emulator-and-isp.md).
- **`voxivoid/a6000-qemu`** (commit `62cf3bc`) — the ILCE-6000 QEMU machine, the ISP
  register map **with its raw snapshots and accessor tables**, and the `/dev/mem` look
  kit; a fork of Oein's a5000 emulator. Its `docs/reference/` is a set of **ILCE-5000
  1.10** notes, explicitly not A6000-verified, with 1.10 firmware addresses.
- **`Kagander/a6k-emulator`** — control dial, eye sensor, pin interrupts, DFE model,
  GPU sub-list length, simulated still capture and speaker; fork of voxivoid's.
- **`Oein/a5000-emulator`** — the base device models (SMAPH/P3D, interrupt
  pre-routing, `im.elf` bring-up) the A6000 machine grew from.
- **`nicolvus/a6000-fw-decomp`** — the CFW line 3.93–4.35 (WBI, film, video) and the
  second emulator lane: a GUI harness for `im.elf` 3.21 and a full 4.x/WBI machine built
  on `a6k-emulator`. One camera, Spanish reports with `MEDIDO`/`VERIFICADO`/`INFERENCIA`
  labels; its own code and docs are MIT, Sony firmware is not included. See
  [18](18-cfw-wbi-film-video.md).

## C — community

- LinuxGameCast / Hackaday (2022-11-25) — A5000 clean HDMI via `bk.elf w 0x01070a47 00`.
  Verified locally against A6000 defaults.
- dpreview / EOSHD / DVXuser threads — context for XAVC S, 4K overheating, firmware history.

## D — single source, unverified

- `CliffVale/sony-a6000-firmware-research` — correct dump methodology and correct
  partition *start* offsets, but: the "byte-identical" table is computed from rounded
  MB figures, the region map confuses image size with partition size, "trailing
  187.47 MB" is wrong, and CXD90014 is called Qualcomm. Use as a checklist only.
- `docodethatmatters.com` "research" post (2026-08) — self-described as "mostly
  automated researched reviewed"; mixes A6000 and A6400.

## Artefacts referenced but not redistributed here

| Artefact | Where to get it |
|---|---|
| `Update_ILCE6000V321.dmg` | Sony support (ILCE-6000 downloads, v3.21) |
| `Update_ILCE6300V201.exe` | Sony support (ILCE-6300 downloads, v2.01) |
| Service manuals (LEVEL 2 / LEVEL 3) | iFixit document archive, photo-parts.com.ua |
| PlayMemories APKs | `archive.org/download/sony-playmemories-camera-apps` |
| E-mount logic-analyser dumps | `github.com/Entropy512/sigrok-dumps`, `lens_mounts/sony_emount/` |
| ILCE-6000 emulator inputs (updater, optional NAND dump) | updater from Sony support; the emulator builds a NAND from it alone (`mknand_synth.py`); a dump is personal and is never committed |
| OpenMemories project site | `openmemories.github.io`, `openmemories.readthedocs.io` |

## Hashes of the files this work was based on

```
Update_ILCE6000V321.dmg
  844349ff7edddc294c0fddd90a454848eeda8987b6bf043c9757982b3a42ba3e

FirmwareData_ILCE6000V321.dat
  29aef21ab9b5c2e98388974ac9749c2cbfb1815273b444e62f2e41398aa8892f

dfe/dfe.bin (from the unpacked tree)
  fc4e314db24a72d584bd8795bd8f1144b003c97c390cb143d09b840b38bf9fcd

Update_ILCE6300V201.exe
  8c850f7d5cf6b6717f2e99ca6c7ff38ecbc59745ec0ebdea1833b63f9b76d1d1

Update_ILCE6000V321.exe (same 3.21 release, .exe wrapper — independent cross-check)
  0c3e61b03daafa469f4dfcb04decf0983088e609d7c32a29f356dab57ce45d57
  → FirmwareData_ILCE6000V321.dat is 29aef21a…892f, as above
```

These hashes let anyone confirm they are looking at the same inputs.
