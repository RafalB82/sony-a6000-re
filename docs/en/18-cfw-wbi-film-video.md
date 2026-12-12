# 18 — CFW 3.93–4.35: WBI, film, video, and a second emulator (2026-11/12)

This document records what happened in [`nicolvus/a6000-fw-decomp`](https://github.com/nicolvus/a6000-fw-decomp)
after the 3.92 build that our [11](11-swd-recovery.md) §10 timeline ends on. It is their
work, on one camera; nothing here was re-run by us. Labels are theirs: **MEDIDO** (on the
camera), **VERIFICADO** (bytes/emulation), **INFERENCIA**, **HIPÓTESIS**.

The `.dat` build numbers below are **internal builds from stock 3.21**, not Sony
versions. They are installed with `pmca-console firmware --flash`; a flash can brick the
camera, and only the BIONZ side has a proven recovery (SWD, [11](11-swd-recovery.md)).

## 1. The series after 3.92

| Build | Adds | State |
|---|---|---|
| 3.93 | one build per feature on the Silent base: `base`, `film`, `pp`, `exfine`, `iso` | installed and tested one by one; `iso` boot-loops, `film` sticks the buttons (cause not isolated), `exfine` claims the card is full |
| 4.01–4.02 | Film recipe driven from the GUI, Fn icons; video bisection | installed; FILM-PB-1 appears here |
| 4.03–4.04 | 4.02 core with Sony's `/usr` / stock 3.21 minus `nflasha5` (control) | built and audited, **not installed** |
| 4.11 | Sony `invl` + `im.elf`; runs the factory BIS ladder and **seals its own WBI1** | in the camera: after a battery pull it resumes the WBI with live image, menu and Silent; power-off does not hang |
| 4.12 | 4.11 + WBI adapted with `--lista` (one pass, no NAND dump) | **in the camera**: boots straight into `MODE#11` from the packaged WBI, and the dumped `nflasha5` is byte-identical to the package |
| 4.13–4.15 | BIS experiments, icon builds | 4.13 seals but dies in the first view (`wdt.c:182`) because of the rewritten `image_cmn_169.uxc`; 4.15 = 4.13 without icons |
| 4.16 | — | **defective**: the PC-sealed image had `ACTLR = 0` (no SMP); fixed in the harness |
| 4.18 | same CPU context as the camera; USB install, WBI resume, hot OFF→ON | installed |
| 4.19 / 4.20 | 4.19 resumes, then shuts down after ~20 s (`SUS_ERROR`); 4.20 fixes a fabricated battery in `upm.data` | 4.19 in camera; 4.20 **not tested in camera** (CAM-418) |
| 4.21–4.23 | C8 icon fixes, PP/Film overlap fix | 4.22/4.23 tested **only in the emulator** (boot, menu, photo `DSC03046.JPG`); not in camera, and the icon-change sequence was not recorded |
| 4.25–4.27 | one integrated package: Silent + Film/PP + Extra Fine + High ISO NR + Focus Bracket (stock AF motor) + Min.SS + icons | built; the 4.27 tar is byte-identical to the 4.25 build; accepted in the full machine |
| 4.28–4.30 | `/usr`-only changes (PP ids as a list, N-of-M bracket series, grain table, icons replaced in place); a cut series no longer blocks Focus Bracket until power-off | `.dat` `aa29f7e9…`, verifier `todo_ok`; not installed in the camera |
| 4.32–4.35 | Min.SS with ISO AUTO; the five 4.34 failures (E1–E5), fixed in 4.35 (among them the `0x67DC7E` gate and the cave base) | 4.35 `.dat` `1aafcfbf…`, verifier 40/40, installed and sealed over virtual USB in QEMU (1361 s) |
| 4.35 + regression | the "humo" run (their `humo436` artefacts) is green 3/3: Min.SS, A→P with no `P`, Focus Bracket one pulse = one shot, the BIS ladder, Film/PP | QEMU only |

## 2. WBI: the warm-boot image is now part of the CFW

On power-off the camera writes a **warm-boot image** (`nflasha5`). A CFW that ignores it
boots through the whole ladder; a CFW that carries a matching WBI resumes from it.

- **4.11** lets the camera run its own BIS ladder once; the resulting WBI1 is the base for
  later builds.
- **`build_package_wbi_propio.py --lista TAR|- OUT VERSION`** adapts a sealed WBI1 to a
  derived tar: pages are replaced by content, the delta is applied per word on mapped
  pages, the TPZL TOC is rebuilt and only touched sections are recompressed. It refuses
  size changes in kernel, modules or files, and audits against the base.
- **4.12 = 4.11 + WBI**: 0 failures, installed over USB, starts in `MODE#11` without the
  ladder.
- **`ssboot.bin` compressor**: the ladder packs whole blocks; 970 exact lengths were
  recovered (EMU-WBI topic 15).

## 3. Version numbers and downgrades (R92)

Both guards read the installed version from `/setting/updater/dat4` (2 B) and accept only
a **strictly higher** package:

| Route | What it needs | Evidence |
|---|---|---|
| `pmca-console firmware --reflash` (1.12.0) | raises the declared version, flashes, restores the genuine one in `dat4` via service mode | measured 3.93↔3.94 |
| write `dat4` first | root on the camera; Sony's `up.sh modver 0320` (`ud_datcnv.elf`) rewrites it, then a normal USER install leaves the lower number | static + tests |
| FDAT `modeType='O'` (VERSKIP) | no root, no keys, but it rewrites the partition table and formats (`uc_mkfs -m full`, `nflasha24`) | **not tested** |

So a downgrade is possible, but not by simply installing an older `.dat`; the "version is
lower than installed" wall is real.

## 4. Silent calibration in the firmware (3.77)

3.77 moves the exposure law from the PC-side RAM patch into `av-cam` (hook
`0x438c82fe`, `ShutMode 0` + `r5` from Tv). After re-fitting the constant, the effective
exposure against the requested lines is:

```
E = 17.135 µs · n + 564 µs          r5 = 4252 − T / 17.135
```

Validated in RAM at ISO 800, Silent/mechanical ratio: 1/1250 → 1.10, 1/500 → 1.00,
1/250 → 0.93, 1/100 → 1.09, 1/50 → 1.00. This **supersedes the earlier r5 law**
(`E = (4219 − r5) × 15.2 µs`, [15](15-exposure-and-uniformity.md) §2) as the production
constant; the 15.2 µs/row figure remains the physical readout slope measured in E25-10.

Floor and ceiling: the minimum electronic exposure is ≈ **0.58 ms** (one line), so
1/2000 and 1/4000 cannot go below it (+0.5…+1.3 EV). Above ≈1/1600 the frame overexposes.
EFCS is leveled by the NVRAM table from R85–R87 (loss ≈ 1.0 ms, ±190 µs up to 1/200,
ramp to 0 at 1/125); the vertical gradient itself is physical and from ~1/1000 the frame
is black — also on stock Sony firmware ([14](14-efcs-selector.md) §5a).

## 5. Film Simulation: 38 looks, first real-camera comparison

The Film build carries 38 looks (Kodak 15, Fujifilm 14, Fujifilm Sim 9) applied through
the ISP/LUT path and a per-look recipe (`RECIPELAB`: DRO, A-B, G-M, saturation, contrast,
Kelvin). FILM-11 (2026-12-02) compares real camera shots (2026-12-01, one frame per look)
with a reference render of the film over the same RAW:

| Metric | Result |
|---|---|
| ΔE2000, real photo vs reference | **6–16** (mean over the common mask) |
| ΔE2000, simulated LUT vs reference | **4.3–7.3** — the LUT has headroom; the recipe adds the error |
| DRO 3 (13 looks) vs DRO 6 (24 looks) | **+2.7 L\*** vs **−1.2 L\***; a regression with the recipe parameters explains 88 % of ΔL |
| Colour | on average **−4.0 b\***, **−3.0 chroma**; the Portra family comes out almost grey (C\* 0.5–1.5 vs 7–9) |
| Recipe model | well approximated by a 3×3 linear + per-channel 9-knot curves (ΔE 1.1–2.5; Velvia 4.0) |
| Precompensating the LUT | **failed**: inverting the recipe pushes the LUT out of gamut (ΔE 14–48); the LUT was left unchanged |

Conclusion: the LUT is not the problem — the recipe is. Fixing `RECIPELAB` and re-shooting
needs the camera; the 4.23 icon test was emulator-only.

## 6. Video: FILM-PB-1, and why open gate is impossible

**FILM-PB-1 (corrected and fixed, 2026-11-28…12-02).** Clips recorded and played on a PC
while the camera answered "Cannot display". Two measurements overturned the first two
explanations:

- The A/B bisection isolates **one tar member**: the factory 3.21 tar **without
  `nflasha5`** does not play video; the same tar with it does, and the other 71 members are
  byte-identical. So the breakage is the **cold-boot path of stock 3.21** (Loader3 loads six
  RAMCFG instead of two and restores no snapshot), not a patched byte. The PAL/NTSC
  hypothesis was wrong twice: the camera logs `TvSystem is NTSC`, and a clip recorded by the
  camera itself fails the same way.
- The material cause is the **DMM map**: `DMM Memory shortage` → `PB_DATA_ERROR`. With the
  nine corrected sizes written into live RAM the failing clip plays; the owner confirmed
  playback on 4.12. From 4.16 = 4.15 + a sealed WBI1 the corrected map travels inside the
  package, so playback survives reboots.

Clips under the current CFW therefore play, provided the WBI carries the corrected map.

**Open gate.** 6000×4000 movie is **ruled out** — the sensor delivers 14.98 Hz at full
frame; the only firmware path would be 1440×960 (G112). This is consistent with
[15](15-exposure-and-uniformity.md): the readout is ~61 ms.

## 7. Two more emulator lanes

Both are separate from the stock-3.21 machine in [17](17-emulator-and-isp.md):

1. **GUI harness.** QEMU boots `im.elf` 3.21 and draws the real UI (`libObj.so` 17.4 MB,
   `viewUnified2..8.so`, `.uxc/.uxb/.xdb` resources, WindowServer/ViewSystem → `/dev/fb0`)
   with the A6000 keypad, without the camera. It is the development bench for the
   Picture Profile, Film, Extra Fine and ISO builds; the menu/icon path is verified,
   *running the feature on a camera is not*.
2. **Full machine** (`scripts/emu/completa.py`). Built **on `a6k-emulator`** (the
   voxivoid/Kagander lineage), and adds: BIS ladder, WBI sealing/resume, `ssboot`
   compressor, USB `.dat` install with PMCA and Darwin FM3, `mknand_synth`. A PC-sealed
   4.11 WBI equals the camera's (`audita_wbi`, 0 differences). It reproduces the CAM-418
   shutdown chain (4.20 sealed on the PC: `add_off_factor 0x13` → `check 0x1` → `0x1d` →
   `SUS_ERROR`) and models the LDEC IRQ, PL310 MMIO, boottime and stack; the RAM diff
   against the camera is tracked page by page.

## 8. What this changes in our documents

| Document | Change |
|---|---|
| [09](09-prior-art.md) §6 | "electronic shutter not working" is obsolete: works since 3.30, calibrated 3.77, CFW up to 4.35 |
| [11](11-swd-recovery.md) §10 | timeline extended past 3.92 |
| [14](14-efcs-selector.md) §5a | Silent floor and constants from 3.77 |
| [15](15-exposure-and-uniformity.md) | the r5 law there is the earlier fit; 3.77 supersedes the constant |
| [17](17-emulator-and-isp.md) | a second emulator lane exists (GUI harness + full 4.x/WBI machine) |

## 9. Limits

- **One camera, one sensor unit**, and the author says so repeatedly. EFCS black from
  1/1000 is physical; the 3.77 fit leaves a ±10 % exposure residual (the earlier PC-side
  scale carried ±20–25 %).
- **No independent Darwin recovery.** BIONZ is recoverable over SWD; Darwin is not.
- **Video: was broken, root cause identified** (cold boot of stock 3.21 + DMM map, §6);
  plays once the WBI carries the corrected map. `iso` does not boot; `film` sticks buttons.
- **Generated indexes are not evidence.** `docs/OPEN-QUESTIONS.md` (805 relations) and
  `docs/CORRECTIONS.md` (957) are auto-exported with status `NO_VERIFICADO`; the
  dashboard counts documentation, not camera behaviour.
- Their **mitigation**: the GUI lane and the full-machine emulator exist precisely to
  avoid flashing for every test. Treat emulator PASS as a necessary, not sufficient,
  condition.

## 10. Sources

- `nicolvus/a6000-fw-decomp` — `README.en.md` (state 2026-11-25), `docs/STATE.md` and
  `knowledge/CURRENT.md` (through 2026-12-03), `reports/film-tomas-vs-referencia-20261202.md`
  (FILM-11), `reports/film-iconos-423-emulador-20261203.md`, `reports/emu-wbi-100/`,
  `docs/capture/e26-r87-…` (3.77 calibration), `docs/capture/e26-r92-…` (downgrades),
  `docs/gui/README.md`.
- Reports behind [13](13-darwin-shutter-patch.md)–[15](15-exposure-and-uniformity.md):
  E25-10, E25-17, R54–R57, R82–R87.
- `nicolvus/a6000-fw-decomp` (2026-12): `docs/STATE.md`, `knowledge/CURRENT.md` (10-12),
  `docs/PENDIENTES.md`, `reports/film-pb-1-busqueda-decodificador-frio-20261128.md`,
  `reports/film-pb-1-video-dmm-20261128.md`, `reports/correccion-matriz-fidelidad-20261210.md`,
  `reports/auditoria-434-fallos-final-20261212.md`, `reports/humo-435-final-20261212.md`,
  `docs/reports/emu-fidelidad.md`, `docs/emu/DIVERGENCIAS.md`,
  `docs/capture/e26-r94-repos-estrella-delta.md`.

## 11. Update: the series after 4.23 (2026-12)

Between 2026-11-30 and 2026-12-11 the same project took the CFW series to **4.35** and moved
most verification into the full-machine emulator. This section is the delta; §1–§9 describe
the state as of 4.23.

### 11.1 Builds 4.28–4.35

| Build | Adds | State |
|---|---|---|
| 4.28 | the 4.27 package with six `/usr` files changed: PP ids as a list, the N-of-M bracket series (cave `0x264ED8…0x2650D8` of `libObj`), the grain table 0/20/50/100, icons replaced inside `image_cmn_169.uxc` | `.dat` `aa29f7e9…`, verifier `todo_ok` |
| 4.29 / 4.30 | package audit; a cut bracket series no longer blocks Focus Bracket until power-off | QEMU and Unicorn only |
| 4.32–4.34 | Min.SS with ISO AUTO; the AF gate `0x67DC7E` and the cave base under measurement; five failures accumulate (E1–E5) | QEMU only |
| 4.35 | the five fixes: E1 ladder loop, E2 Min.SS with ISO AUTO, E3 A→P, E4 Focus Bracket, E5 Film looks; regression run (`humo436`) green 3/3 | `.dat` `1aafcfbf…`, 40/40, installs and seals in QEMU |

**The camera itself** still runs build 3.93 `pp` in their `knowledge/CURRENT.md`
(2026-12-10): every 4.2x/4.3x result above is emulator-only, and installing it awaits the
owner's authorisation. This is their claim, not something we re-checked.

### 11.2 Second correction: FILM-PB-1 is not a CFW bug

See §6 (rewritten). The bisection, the NTSC log and the DMM fix are theirs; the playback on
4.12 was confirmed by the camera's owner.

### 11.3 New feature work behind the same series

- **Focus Bracket** — stock AF motor, one pulse = one shot; an N-shot series exists since
  4.28; the series of 3 is `NO_VERIFICADO` because the consumer of `(0x3100, 0x750a)` is not
  in the image, and the CMP that re-arms the tick waits for a `0x9502 = 0xF000` reply.
- **Self-timer chain** (`pvt_ActionSelfTimer`) — `[+0x19c] = 2` is written by the object
  constructor, not by the key press.
- **Eye AF** — byte patch `av-cam 0x437b723c` (`bne` → `nop`), inside a CFW, not installed.
- **ISO expansion** (the 51200 chain), **Min.SS**, **High ISO NR off**, **OpenGate 1440×960**
  (build `og` 3.96) and a **de-squeeze** userland tool that rewrites `pasp` to 27:32 in the
  MP4 without re-encoding.
- **Film in video** gets the same look; the neutral recipe travels in the package
  (`viewUnified2.so+0x7D7FA0`, `i16[41][9]`, 0 differences).
- **NR is greyed while Silent is ON** and comes back when Silent is turned off (`e26-r94`) —
  a menu-exclusion layer, not a hardware limit.

### 11.4 The emulator is now the main bench — and it says what it cannot predict

The full machine has a per-subsystem fidelity audit (their `docs/reports/emu-fidelidad.md`:
20 rows, 0 `DIFIERE`, 2 `NO_VERIFICADO`) and a divergence register
(`docs/emu/DIVERGENCIAS.md`). Of eleven subsystems **none is complete**, eight are partial,
and **sensor/ISP and video are host stubs**: a QEMU "photo" is a host JPEG, so Film, grain,
NR, OpenGate and video tests do not predict the camera. What does predict it: boot, WBI
sealing, `Backup`/NVRAM, the lens-bus frame and the NAND layout.

### 11.5 What they say about this repository

Their audit of 2026-12-07 (`docs/capture/e26-r94-repos-estrella-delta.md` §2.5) reads this
repository at `f6df727` and lists the `av-cam` AF gate (`0x435454b2`, `0x43adaaac`,
`0x436e948c`) and the A5000 1.10 lens frame. It confirms that patching the gate does not
unlock focus mode — the UI reads another copy of the lens state — and notes that the frame
was **not re-checked on 3.21**. It also states that documents 17 and 18 summarise their work
and add no new data.
