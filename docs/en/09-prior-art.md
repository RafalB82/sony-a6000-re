# 09 — Prior art

Who already walked this path, how far they got, and where the last mile was never
walked.

## 1. nex-hack (2012–2014) — the enabling work

Documentation lives on `personal-view.com/faqs/sony-hack/*` (a DokuWiki, still readable
through the Wayback Machine). Authors: oz_paulb, kenan, Vitaliy Kiselev.

| Achievement | Detail |
|---|---|
| Firmware decryption | generation 1 = SHA1, generation 2 = AES |
| **Repack + re-encrypt** | `fwtool -c` re-encrypts `FDAT.dec` → `FDAT.reenc` and rebuilds `FirmwareData_NexHack.dat`: "*This is a valid firmware update file and running FirmwareUpdater.exe will update the device*" |
| v06final | "Complete Repack from level3 to loadable firmware update file" |
| **Never finished** | `-m Modify firmware (not implemented yet)`; v0.8 (cramfs/fatfs) never shipped |
| `av-cam.bin` | NEX-6: identified as **ARM code on T-Kernel RTOS**, mostly JPEG/video; IDA script plus a note about switching between ARM32 and Thumb16; rebased to `0xC3421000` for NEX-5N |
| Code | `erik-smit/nex-hack` (C: `fwt_util.c`, `fdat_cipher_aes.c`, `fdat_cipher_sha1.c`), `steelcnn/nex-hack` (IDA `.idc`) |

**This is the key point:** the concept "modified Sony firmware flashed by the official
updater" was demonstrated as feasible a decade ago. There is no trace of anyone
actually putting a modified image onto a camera.

## 2. ma1co (2015–2024) — the living project

| Repository | What it gives | Relevance |
|---|---|---|
| **fwtool.py** | unpack **and pack**, CXD90014 supported | the tool that makes repacking possible |
| **Sony-PMCA-RE** | USB: app install, `updatershell`, `serviceshell` | camera access |
| **OpenMemories-Tweak** | edits `Backup.bin` | settings layer |
| **OpenMemories-Platform** | native C/C++ on the camera (backup, tweaks, usbcmd) | base for custom payloads |
| **OpenMemories-Framework** | SDK for PMCA apps (322 `com.sony.*` classes) | app layer |
| **SA-DSP** | **Ghidra processor spec that decompiles `sabin`** (2021) | key to the DSP programs |
| **qemu** | QEMU fork for BIONZ | emulation |
| **OpenMemories-CI** | emulates cameras in QEMU on GitHub Actions (NEX-3, RX100M5, HX99, QX10, W90) | testing without hardware |
| **OpenMemories-Symbols** | `bin2elf.py` + symbol database for 11 **old** models | method, but no A6000 |

## 3. Community — settings and single-property hacks

- **A5000 clean HDMI**: `bk.elf w 0x01070a47 00` (LinuxGameCast / Hackaday, 2022-11).
  Verified here against the A6000 defaults: the property exists, `attr=0x40`, default
  `01` — so the trick should apply to the A6000 too.
- **OpenMemories-Tweak**: recording limit, languages, NTSC nag.
- **`voxivoid/recipe-lab-sony-pmca`** — actively maintained app for A6000/A6300/A6500/
  A5100/A7 II/A7S II. Its `docs/DEVELOPMENT.md` publishes the **first verified map of
  A6000 setting IDs**, obtained by "disassembling the camera app's parameter
  registration in `libObj.so`" — the same file that contains 786 `BKID_*` names.
- **PlayMemories Camera Apps** died on 2025-08-31; APKs are preserved on the Internet
  Archive and can still be installed with `pmca-console install`.

## 4. Analogues from other brands

- **Canon — Magic Lantern**: large-scale firmware augmentation; a proven model.
- **Panasonic — PTool** (by the same Vitaliy Kiselev): patches **bitrate and encoding
  parameters** in compact-camera firmware — exactly the class of change contemplated
  here for the ZIMA encoders.

So "change encoder parameters in camera firmware" has been done elsewhere. For Sony,
it has not.

## 5. What nobody has done publicly

| Topic | Status |
|---|---|
| **Flashing a modified partition image onto a real camera** | **done once, September–November 2026, not by us** — see §6 |
| Which AVC encoder variant the A6000 uses | unknown |
| Any analysis of `sabin` programs beyond the Ghidra spec | none |
| `/usr/scenario` plug-ins (35 `.so` + `scenario.elf`) | zero published work |
| `BKID_*` name → numeric ID table (1058 names exist in the binaries) | no public mapping |
| `dfe.bin` analysis | none before this work |
| Emulating the A6000 in QEMU | **done in 2026, not by us** — see §8 |

## 6. nicolvus/a6000-fw-decomp (2026) — the last mile, walked once

[`nicolvus/a6000-fw-decomp`](https://github.com/nicolvus/a6000-fw-decomp) is the only
public project known to have put a modified image on an A6000 and reported the result.
Hundreds of Spanish-language reports (labelled `MEDIDO`/`INFERENCIA`/`NO VERIFICADO`),
a bilingual wiki, and firmware `.dat` packages in GitHub releases.

| Achievement | Detail | Our assessment |
|---|---|---|
| **Modified `darwin_core.bin` works** | 2 bytes at `0x1fe6a` (`28 46` → `0a e0`) make the mechanism gate always return 0, so the mechanical shutter is never driven. Confirmed on a real camera: silent shot, no error | consistent with our [03](03-integrity-and-flashing.md) — no signatures, only CRC32 |
| **`nflasha3` recompressed** | Their 3.25 bricked the camera; cause found offline (TPZL sector residue + wrong record geometry) and fixed in 3.25c | the single most useful thing in the repo: the decompressor's format constraints |
| **SWD recovery** | Bricked camera recovered by forcing one CPU register during boot; the factory updater then installed official 3.26 | see [11-swd-recovery.md](11-swd-recovery.md) |
| **Electronic shutter** | Works since **3.30** (inline `pkt[0x0e]` + Darwin gate); the exposure was calibrated in firmware **3.77** | **works**, on one camera; calibration supersedes the earlier r5 fit — see [18](18-cfw-wbi-film-video.md) |
| **CFW series and WBI** | 3.93 (one build per feature) through **4.35**; 4.11/4.12 carry a sealed warm-boot image and resume from it; a downgrade needs `--reflash` or a `dat4` write | new territory: nothing comparable exists for this body |
| **Video under CFW** | FILM-PB-1 explained: not the patch but the **cold boot of stock 3.21** plus a wrong **DMM map**; it plays with the corrected map (owner-confirmed). 6000×4000 open gate is ruled out (sensor 14.98 Hz); a 1440×960 "og" build exists | **closed**; see [18](18-cfw-wbi-film-video.md) §6/§11 |
| **Their audit of this repository** | 2026-12-07 audit reads us at `f6df727`, lists the `av-cam` AF gate and the A5000 1.10 lens frame, confirms the negative focus result and notes the frame was not re-checked on 3.21 | useful third-party check of [07](07-lens.md); no claim of ours was overturned |
| **Legal** | They publish Sony `.dat` (213 MB each) with an explicit note that they hold no licence | redistribution risk is theirs, not ours |

Also worth knowing: their E25-10 measured row-by-row exposure without the rear curtain
(`T + ~7 ms + 15.2 µs × row`, readout ≈ 61 ms), which bounds what "silent shutter"
actually buys on this sensor. The production calibration in 3.77 refits the `r5` constant
to `E = 17.135 µs · n + 564 µs` — see [15](15-exposure-and-uniformity.md) and
[18](18-cfw-wbi-film-video.md).

## 7. Claims that turned out to be wrong

- `CliffVale/sony-a6000-firmware-research` — real dump methodology and correct
  partition start offsets, but its "byte-identical verification" table is computed from
  rounded megabyte figures rather than measured, its region map conflates image size
  with partition size, its "trailing 187.47 MB" is wrong, and it calls CXD90014 a
  Qualcomm part. Useful as a checklist, not as a source of facts.
- "A6300 has no DFE firmware" — incomplete: it has one, embedded in `av-cam.bin`.

## 8. voxivoid / Kagander (2026) — emulator and camera-verified ISP work

An external receipt inside [`ivica00/bionz-x-research`](https://github.com/ivica00/bionz-x-research):
[`voxivoid/a6000-qemu`](https://github.com/voxivoid/a6000-qemu) (a fork of Oein's
a5000 emulator) and [`Kagander/a6k-emulator`](https://github.com/Kagander/a6k-emulator)
produce a public `sony-a6000` QEMU machine — the first we know of — and a map of the
A6000 ISP measured on a real camera. It is a mirror of their work, not a6400 (CXD90045) research, and it
makes no CXD90045 claim. Details and addresses: [17](17-emulator-and-isp.md).

| Achievement | Detail | Our assessment |
|---|---|---|
| **`sony-a6000` QEMU machine** | boots official 3.21 unchanged, two-stage with Sony's own NAND stack, from a dump **or** from a NAND built from the updater alone; UI, MENU, dial and wheel, SD, HDMI, Wi-Fi, NFC, USB, speaker, simulated still capture + Playback | the first public stock-3.21 A6000 emulation we know of; closes our open question 8. No sensor/ISP model, so capture is simulated and the ARW holds no picture |
| **ISP map** | CamCore CC at `0xF3200000`; gamma `0xF3215300`, Q10 matrix `0xF321550C`, saturation gains, sharpness and WB gains verified on the camera; DRO found as a separate block `0xF3040000` | genuine new hardware facts for this body; see [17](17-emulator-and-isp.md) |
| **Mods, RAM-only** | rows inside Sony's own MENU (Setup page 6), Look (LogC3 / S-Log2 / B&W / Classic Chrome), PhotonBin 6MP RAW binning | first native-looking mods on an A6000; firmware 3.21 only, nothing written to flash, power cycle restores stock |
| **Mods survey** | each a6400 mod checked against the A6000 | confirms that 4K, touch menu and Silent Shutter are hardware limits, not missing firmware |

Their boundary is worth stating plainly: 3.21 only, no `dfe.bin` analysis, no `sabin`
execution, no flashing, and a NAND dump is never published (it holds personal data).
