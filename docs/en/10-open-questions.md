# 10 — Open questions and method

## 1. Open questions, ordered by value

1. **`BKID_*` name → numeric ID.** The firmware contains 1058 distinct `BKID_*` names
   (786 in `libmprctrl.so`), but nobody has published the mapping. Decoding it would
   name thousands of the 16 102 `Backup.bin` properties. Method: disassemble
   `libmprctrl.so` around `Backup_read` and the descriptor tables. A first attempt by
   pointer-scanning produced 1430 candidates but **none of the known IDs**, i.e. noise —
   the table layout is different.
2. **Which DFE image the SoC uploads** — `/usr/dfe/dfe.bin` or the copy embedded in
   `av-cam.bin` at `0xA67F00`. Decidable by an A/B test, and it gates the whole
   "swap in A6300's newer DFE firmware" experiment.
3. **Which AVC encoder variant the A6000 uses** (`performance` / `quality` /
   `performance_plus`), and whether the others improve image quality.
4. **How to read the DFE log buffer** (`0x0102D000`) from the SoC side — would give live
   visibility into sensor initialisation. Still open: the a6000 emulator's kernel-log
   tool reads Sony's own klog ring, not this buffer ([17](17-emulator-and-isp.md)).
   Lead: the DFE mailbox in newer bodies (`0xFC0300F4..FC`, doorbell
   `0xFC01E018 BIT(27)`) described in `zv-e10-re`/`prism-research` — see the reference
   points in [99](99-sources.md).
5. **What the remaining ~16 000 properties do.** One more is now identified:
   `0x01850005 + 0x20` is the shutter-curtain counter ([04](04-settings-store.md),
   closed in §1a).
6. **Whether the DFE's `SSG`/`DFECAM` blocks expose unused sensor readout modes**
   (binning, line-skipping, alternative windows). This is the one place such modes
   could live. Method: mode tables and `DrvSGC0`/`SyncSeq`/`P2S`/`RdcW0` interpretation
   in `zv-e10-re`/`prism-research`, and window tests in open-gate projects — see
   [99](99-sources.md), "Reference points — sensor readout and DFE".
7. **Command IDs of the E-mount lens protocol** — needed to build a lens emulator.
   **Partly answered from a reference body:** a note for the **ILCE-5000 (same SoC,
   firmware 1.10)** documents the frame layout
   (`F0 | u16 len | type | b4 | blocks | u16 sum | 55`), the block-length table
   (`0x43ED86E0`, 1.10), the handshake pins and the 750 kbaud UART path; its lens model
   was ported into the A6000 machine but not re-checked there. The addresses were not
   re-found in 3.21. Still missing: the request/response meanings beyond the startup
   blocks `01 07 08 09 0a 0b 0d 10`, the periodic type-1 blocks 5/6 that carry
   aperture and focal length, and the 1.5 Mbaud switch ([17](17-emulator-and-isp.md)).
8. **Emulating the A6000 in QEMU** so that firmware experiments need no hardware.
   **Closed in 2026, not by us:** the `sony-a6000` machine boots official 3.21 from a
   dump or from a NAND built from the updater alone, with UI, MENU, dial, SD, HDMI,
   Wi-Fi, NFC, USB and speaker. No sensor/ISP model, so capture is simulated; see
   [17](17-emulator-and-isp.md) and [09](09-prior-art.md) §8.

### 1a. Closed, corrected or re-opened since 2026-11-28

| Question | State | Where |
|---|---|---|
| Why does video playback fail? | **closed**: cold boot of stock 3.21 without `nflasha5` + wrong DMM map; plays once the WBI carries the corrected map | [18](18-cfw-wbi-film-video.md) §6 |
| Is EFCS blackness a patch bug? | **closed**: no — physical, also on stock Sony; ≈1.0–1.25 ms loss and a vertical gradient | [13](13-darwin-shutter-patch.md) §9, [14](14-efcs-selector.md) §5a |
| Can a manual lens get focus confirmation? | **closed (negative)**, and independently re-checked by their audit: the UI reads another copy of the lens state | [07](07-lens.md) |
| Who consumes `(0x3100, 0x750a)`? | **open** — the Focus Bracket tick re-arm waits for a reply that is not in the image | [18](18-cfw-wbi-film-video.md) §11.3 |
| Does the camera call `pvt_ActionExeCaptureStart` on a physical S2? | **open** — physical measurement pending | idem |
| A fixed ISO 25 600 for the AE model | **open** — there is no Backup id for ISO | idem |
| Does the lens frame from the A5000 1.10 hold on 3.21? | **open** — not re-checked; the emulator uses it anyway | [17](17-emulator-and-isp.md) §4 |
| Where is the shutter counter in `Backup.bin`? | **closed** — `0x01850005 + 0x20` (`uint32` LE, 256 B block, `attr=0x0a`): mechanical curtain events, +2/frame EFCS Off, +1/frame EFCS On; equals EXIF `ShutterCount`/`ShutterCount2` before capture. `0x3c032d`/`0x3c0339` are media/content counters, not shutter. Reported `[HW]` by an external contributor on one 3.21 body; not re-run here | [04](04-settings-store.md) §3, [99](99-sources.md) |

## 2. Method used

Everything here came from static analysis of files:

| Source | What was done with it |
|---|---|
| Official Sony updater (`Update_ILCE6000V321.dmg`) | unpacked with `fwtool.py` (crypter CXD90014) |
| A6300 updater (`Update_ILCE6300V201.exe`) | unpacked for comparison |
| Sony service manuals (LEVEL 3, both models) | chip identification from schematics |
| `Backup.bin` defaults (11 files) | parsed with Sony-PMCA-RE's parser |
| `dfe.bin` | Ghidra 12.1.4 via REA, ARM LE v7 @ `0x01000000` |
| `av-cam.bin`, libs, `.so` | string analysis, RTTI, literal-pool scanning, `capstone` |
| Public repositories | read, not copied (licences respected) |

Verification style used throughout: recompute a checksum rather than trust a number;
compare two models rather than trust a table; mark each claim as verified, inferred or
hypothesis.

## 3. What was **not** done

- No experiment on physical hardware. Every "works" in these documents means
  "implemented and publicly reported", not "verified by the author".
- No modified firmware was flashed.
- No lens protocol was captured or replayed.
- No emulation was attempted here. A working A6000 machine exists since 2026
  ([17](17-emulator-and-isp.md)); it was written by others and models no sensor or ISP.

## 4. Claims corrected during the work

Recorded so that future readers can calibrate:

1. "Qualcomm CXD90014" — wrong; it is Sony's own BIONZ X, 4× Cortex-A5.
2. "A6300 has no DFE firmware" — incomplete; it is embedded in `av-cam.bin`.
3. "A6000 and A6300 share the same sensor" — overstated; the PSF tables are identical
   but the sensors are different parts, so the tables are processing tables.
4. "A6000 uses only the `performance` encoder variant, the others are dead" — based on
   a byte-pattern match that straddled two adjacent 32-bit table entries. Not
   established at all.

## 5. If you want to continue

Suggested order, cheapest first, all requiring the camera plus a fully charged battery.
Anything the emulator can answer, answer there first — offline, free and reversible
([17](17-emulator-and-isp.md)):

1. Install OpenMemories-Tweak, enable Wi-Fi + telnet, confirm root shell.
2. `bk.elf w 0x01070a47 00` (or the Tweak equivalent) for clean HDMI — reversible.
3. Run `scenario.elf` with `MPR_SCN_GET_TOTAL_LOG.so` — read-only, proves the harness.
4. A/B test on `/usr/dfe/dfe.bin` to learn whether the file is used at all.
5. Only then consider swapping in the A6300 DFE firmware, and only with a recovery plan.
