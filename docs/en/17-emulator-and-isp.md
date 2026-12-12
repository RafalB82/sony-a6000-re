# 17 — Emulator and ISP (external work, 2026)

This document records what the **`emulators/a6000/`**, **`docs/a6000/`** and
**`mods/a6000/`** trees of [`ivica00/bionz-x-research`](https://github.com/ivica00/bionz-x-research)
add to the ILCE-6000 picture. That work is an **external receipt**: the machine and
the ISP research come from [`voxivoid/a6000-qemu`](https://github.com/voxivoid/a6000-qemu)
(a fork of [`Oein/a5000-emulator`](https://github.com/Oein/a5000-emulator)), with later
contributions from [`Kagander/a6k-emulator`](https://github.com/Kagander/a6k-emulator);
ivica00's repository mirrors and curates them. It is not the a6400 (CXD90045)
research and makes no CXD90045 claim.

Nothing here was re-run by the author of this repository. Labels:

| Label | Meaning |
|---|---|
| **[C]** | reported as observed on a **real ILCE-6000, firmware 3.21**, by the external contributor (receipt with SHA-256 of the inputs) |
| **[E]** | observed in the `sony-a6000` QEMU machine |
| **[S]** | static analysis of the 3.21 files; reproducible offline |
| **[H]** | host-side test of the shipped code |
| **[?]** | hypothesis in the source, not yet tested |

Our own documents are still "verified from files" only; a **[C]** here is *their*
hardware evidence, not ours.

## 1. The `sony-a6000` QEMU machine

A separate QEMU machine for the CXD90014, built on QEMU 11.1.3. It reuses the
`cxd90014_*`, `cxd4115_timer` and `dmp_*` models from `emulators/qemu-a6400/` and adds
the a6000 board plus ~20 a6000-only device models (NAND, DFE, DMAC/MDMA/AIF, HDMI,
jog/TPU, audio, ZIMA JPEG, AR6003 SDIO, NFC, USB host, …). Shared-model changes are
opt-in properties whose defaults keep the a6400 behaviour.

**Two repositories, two roles.** [`voxivoid/a6000-qemu`](https://github.com/voxivoid/a6000-qemu)
is the research repository: a QEMU **10.1.0** machine, the ISP map with its raw data, the
look kit, and `docs/reference/` — notes taken on the **ILCE-5000 (same SoC, firmware
1.10)** and explicitly not A6000-verified. ivica00's tree **ports that machine to QEMU
11.1.3** and adds later work from Kagander (dial, eye sensor, pin interrupts, DFE model,
GPU sub-list length, simulated still capture, speaker) plus the Mods-menu and PhotonBin
mods. So the port is the more capable machine; upstream is the evidence source — and
upstream's `docs/reference/` **addresses belong to 1.10 and must not be used for 3.21**.

Boot is **two-stage**, as on the camera: a stage-1 loader performs the
NAND-dependent duties of the Sony bootloader with Sony's own NAND stack (MUMIN
hand-off to PA `0x80000000`, `Backup.bin` to the PA in its header, boot mode
`0x51000F`, the `\sabin\` rows of the load table `0xFA0080`, `av-cam.bin` →
`0x83541000`), then resets into the stock kernel and initrd from NAND. **[E]**

| Area | Status |
|---|---|
| Boot to the shooting screen and MENU from a NAND dump | **[E]** byte-identical screens between the QEMU 10.1.0 source build and the 11.1.3 port |
| Boot from a NAND built from the updater alone (`tools/mknand_synth.py`) | **[E]** no dump on disk; kernel log free of oopses |
| Buttons, rear wheel, top dial | **[E]** TPU `0xF2404000`: channel 0 = `+0x14` (wheel), channel 1 = `+0x114` (dial) |
| SD card | **[E]** `mmca10: p1` |
| HDMI 1080p, CEC | **[E]** console 1 |
| NFC → Smart Remote Embedded | **[E]** virtual phone; a second `tap` in one session times out |
| Wi-Fi | **[E]** stock `ath6kl_sdio` on an AR6003 model. Whether the A6000 carries an AR6003 is **not** established |
| USB | **[E]** Sony-PMCA-RE `info` reports firmware 3.21 |
| Speaker | **[E]** AudioIp `0xF3420000`, system-sound player at `+0x1C00`; 16 kHz mono, sample-exact |
| Still capture (`-M still-capture=on`) | **[E]** the firmware runs its own capture/file/Playback code; payloads are zero, the JPEG is a test picture and the ARW holds no image |
| Playback | **[E]** single view, next/previous, index — for pictures the emulator itself took |
| EVF, eye sensor | **[E]** eye sensor is GPIO P1.6, active low; the EVF is not modelled |
| Power off then wake | hot resume runs, panel stays black; restart the emulator |

Guest time needs `-icount shift=0,sleep=on` (16/16 runs reached the UI with it, 1/6
without).

### A second A6000 emulator lane (2026-12)

A separate project in `nicolvus/a6000-fw-decomp` is built **on the same `a6k-emulator`
lineage** and is not a stock-3.21 machine:

- **GUI harness** — QEMU boots `im.elf` 3.21 and draws the real UI (`libObj.so` 17.4 MB,
  `viewUnified2..8.so`, `.uxc/.uxb/.xdb`, WindowServer/ViewSystem → `/dev/fb0`) with the
  A6000 keypad. It has no sensor/ISP model; it is the bench where the Picture Profile,
  Film, Extra Fine and ISO builds were developed.
- **Full machine** (`scripts/emu/completa.py`) — adds the BIS ladder, WBI sealing and
  resume, the `ssboot` compressor, USB `.dat` install with PMCA, Darwin FM3 and
  `mknand_synth`; it runs CFW 4.x images and reproduces the CAM-418 shutdown chain.

So "first public A6000 emulation" ([09](09-prior-art.md) §8) holds for the **stock 3.21**
machine; the 4.x/WBI lane is later, maintained by nicolvus, and its evidence and limits
are in [18](18-cfw-wbi-film-video.md) §7.

**Update 2026-12-11.** The 4.x lane is no longer experimental plumbing: it installs a
`.dat` over a virtual USB cable (5 % → 100 %, `Done`), lets the BIS ladder seal its own
`WBI1`, boots the CFW to the shooting screen and shoots (test JPEG 6000×4000), and it
carries a per-subsystem fidelity audit — 20 rows, 0 `DIFIERE`, 2 `NO_VERIFICADO`
(`docs/reports/emu-fidelidad.md`) — plus a divergence register
(`docs/emu/DIVERGENCIAS.md`). The audit is blunt about the limits: of eleven subsystems
**none is complete**, eight are partial, and **sensor/ISP and video are host stubs** — in
the emulator a "photo" is a JPEG produced by the host and a clip is recorded by `ffmpeg`.
So emulator PASS predicts the camera for boot, WBI sealing, `Backup`/NVRAM, the lens-bus
frame and the NAND layout, and does **not** predict anything about Film, grain, NR,
OpenGate or video. Their own rule follows: emulator PASS is necessary, not sufficient.

### What a synthetic NAND lacks

The updater carries no per-unit data: protected `Backup.bin` calibration props
(attribute `0x02`: image adjustment, USB serial `0x00e70031`, Wi-Fi Direct
credentials `0x013e0016`–`0x013e0018`, WLAN channel range `0x0147*`),
`/setting/psd.bin` (phase-detect AF calibration, written only by the factory
`A_PSD_DATA_WRITE`), the updater core (`nflasha1`) and owner data are absent.
`psd.bin`'s code-`0x63` handler is av-cam `0x4378947C` (PF magic, XOR of words = 0),
which hands the image to `CameraOnDemandSaver.so`; av-cam reads it at lens attach.
**[S]**

One correction to upstream: its README says the 3.21 updater has no generic
`Backup.bin`. That holds for a *per-unit* settings store, but the updater does ship 11
complete factory-default `Backup.bin` files, one per region ([04](04-settings-store.md)),
and ivica00's `mknand_synth.py` uses that template — which is why the machine boots with
no dump at all.

## 2. The ISP map (CamCore CC block)

The CamCore CC register block is physical **`0xF3200000`**; av-cam (VA = PA −
`0x40000000`, loaded at PA `0x83541000`) reaches it through accessor leaves of the
form `add.w r0,r0,#0x15xxx; ldr/str`. From Linux, `/dev/mem` + `mmap` reads and
writes it; `read()` on MMIO fails cleanly. Every write is RAM/SRAM only.

| Resource | Address | Status | Notes |
|---|---|---|---|
| Gamma, 96 × u32 | `0xF3215300` | **[C]** | writing it changes live view and the saved JPEG; the camera re-programs it on events (video start, mode/style change), not continuously |
| Colour matrix, 9 × s16 Q10 | `0xF321550C` | **[C]** | stock Standard `[[1292,-180,-88],[-44,1340,-272],[-24,-108,1156]]`; rows sum to 1024; R↔B swap proves live |
| Saturation (four chroma gains) | `0x156ac/b0/bc/c0` (+ `0x15600`) | **[C]** | 0 = mono, ~64 weak colour, ~95 neutral, ~200 strong |
| Sharpness | `0x15c14`, `0x15c18` (4-bit) | **[C]** | 12 = Standard 0; 0 = visibly softer |
| White-balance gains | `0x11900` = R, `0x11908` = B | **[C]** | WB is applied **before** the matrix; presets move both |
| DRO (BDRO) | block `0xF3040000`, DDR gain/histogram buffers at `0xF3040128…` | **[C]** that it is there | separate stage, not in the CC block; keep DRO Off for custom looks |
| 3D LUT | banks `0x17000…0x17800`, bracket `0x15d40` | **[S]** | writer known, never written; in the tested styles it is identity/flag-like |
| 2D/hue LUT candidate | `0x16200…0x16dff` | **[?]** | changes with scene/AE state, not with style |

The writers to freeze (RAM patch `bx lr`, restored on revert), with the original
bytes for 3.21:

| Part | PA (VA − `0x40000000`) | Original | Patch |
|---|---|---|---|
| gamma writer | `0x83b67414` | `00 f5 a8 30` | `70 47 a8 30` |
| matrix setter | `0x83b675e0` | `70 b5 0c 46` | `70 47 0c 46` |
| saturation setter `43b69312` | `0x83b69312` | `70 b5 0d 46` | `70 47 0d 46` |
| sharpness setter `43b68c88` | `0x83b68c88` | `70 b5 0d 46` | `70 47 0d 46` |
| WB setter `43b665b6` | `0x83b665b6` | `70 b5 0c 46` | `70 47 0c 46` |

Method worth copying: take a **control snapshot** (same state, twice) before
diffing two camera states. In the published snapshots, 870 words of
`0x16000…0x16dff` and the `0x15700` and `0x15b00` blocks change with nothing
touched (AE/AWB/scene state); the real style parameters were the gamma table, the
matrix and 3D-LUT bank #3. Without the control, those tables look like style data.

The numbers above are reproducible from upstream's raw data: `docs/data/isp_regs_static_live.tsv`
(415 accessors), `isp_live_dump.txt`, and the control/diff snapshots under
`docs/data/snaps/` (in `voxivoid/a6000-qemu`, commit `62cf3bc`).

Not found in the scanned pages: high-ISO NR strength (likely software `KKNR`/`CCNR`/
`LFNR` or a DDR table), black level, the 3D-LUT grid format, the matrix/gamma order.

## 3. Mods verified on a real A6000 (3.21)

RAM-only: nothing is written to flash, and a power cycle is stock.

| Mod | What it does | Evidence |
|---|---|---|
| **Mods menu** (`mods/a6000/mods_menu`) | adds rows to Sony's own MENU, Setup page 6, by appending `CmnViewSettingNode`s and pointing five `CmnViewProcessDataMgr` vtable slots at handlers | **[C]** all three rows appeared; revert restores every byte |
| **Look** (`mods/a6000/look`) | LogC3/AWG3, S-Log2, Black & White, Classic Chrome — gamma and/or colour matrix in the ISP | **[C]** LogC3: `applied=LogC3 err=0 froze_gamma=1 froze_mtx=1`; S-Log2, B&W and Chrome checked in the emulator only, not in camera JPEGs |
| **PhotonBin 6MP** (`mods/a6000/photon_bin_6mp`) | hooks `dcf_Lib::WriteRawFile` (libmpr `+0x381a18`), 6048×4024 cRAW → 3008×2008 14-bit | **[C]** 3 frames; ARW 12,484,608 B; binned RAW vs the camera's JPEG r = 0.988 |

Transport findings that cost time and are worth keeping: busybox `telnetd` keeps the
shell of a closed connection (one command per connection without `exit` left ~470
shells and the camera could not fork); raw telnet mangles NUL/`0xFF` bytes, so
binaries go over `adb`; `adb shell` is uid 2000 and cannot read im.elf memory, so
root commands stay on telnet; `/android` is tmpfs with only 4–35 MB free.

`docs/a6000/MODS_SURVEY.md` checks every a6400 mod against the A6000: touch menu and
Silent Shutter are impossible (no hardware), PerfFix hooks run but make no visible
difference, WiFiSync's capture hook is reproduced byte for byte while the 5 GHz AP
path is unverified, and 60 fps LCD / S-Log3 / UVC / open gate have no A6000
equivalent.

## 4. Hardware contracts useful outside the emulator

Most of these came out of fitting the emulator to the firmware; none are in the service
manual:

| Contract | Value | Evidence |
|---|---|---|
| DFE interrupt | GIC 136; ISR av-cam `436CF279`; pending source read/written at `0xFC01FF00` | **[S]** |
| DFE P2S units | sources 0/1 = `0xFC088000` / `0xFC089000`; sources 2–13 not driven | **[S]** |
| DFE sync generators | poll bit 0 of `+0x10` at `0xFC0A1100…`, `0xFC099100`; "Last frame is not started" while set | **[S]** |
| Control wheel / top dial | TPU `0xF2404000`, JogTpu counters at `+0x14` / `+0x114`; wheel = 4 counts per press | **[E]** |
| Eye sensor | GPIO P1.6, active low → key `0x708B` = 1 | **[S]** |
| Speaker | AudioIp `0xF3420000`: ring base/size `+0x1C00/+0x1C04`, start/end `+0x1C0C/+0x1C18`, command `0xF1`, kick bit `+0x1C60`; files are 32-byte blocks, mono 16 kHz | **[S]** |
| SA DSP cores | `0xF34A0000` / `0xF34B0000` / `0xF34C0000` / `0xF35C0000`, IRQ 51–66, ZIMA JPEG ops `0x11/0x13/0x16/0x18/0x19/0x1A` | **[S/E]** bases and IDs come from the shared CXD90014 model; on the A6000 the emulator exercises only the JPEG fill/encode/decode path |
| E-mount lens HLE | handshake P5.4 / P2.11 / P0.5 / P2.10, UART1 750 kbaud over MDMA, frame `F0 \| u16 len \| type \| b4 \| blocks \| u16 sum \| 55`, block lengths from a table at av-cam `0x43ED86E0` | **[S] reference build (a5000 1.10)** — ported into the A6000 machine, but the lens was **not re-checked on an A6000**; the addresses are 1.10 and were not re-found in 3.21 |

The lens model answers only the startup blocks `01 07 08 09 0a 0b 0d 10`, which is
enough for the body to accept the lens **on the reference body (a5000 1.10)**; the
periodic type-1 frames (blocks 5/6) that carry focus/zoom/aperture are never requested
there, because av-cam's AE control/apply job is not scheduled. So aperture and F-number
stay unreported. Whether the same block lengths hold on the A6000 was not checked.

## 5. Boundaries

- **This lane is 3.21 only.** Every address here is for that build; 3.25/3.30 (our docs
  12–14) are not covered, and the mods survive only until power-off (no SD auto-boot for
  the A6000). The separate 4.x/WBI machine is another project — scope, builds and limits in
  [18](18-cfw-wbi-film-video.md) §11; it does not extend any claim in this document.
- **No sensor, ISP or capture hardware model.** The ISP map is measured on the camera,
  not emulated; still capture is a simulation and its ARW holds no picture.
- **No `sabin` execution.** The SA cores are HLE models with a ZIMA command hook.
- **No `dfe.bin` analysis** — that stays this repository's doc [05](05-dfe.md); the
  emulator only models the SoC side of the DFE link.
- **Reference notes are ILCE-5000 1.10.** Upstream `docs/reference/` (40+ documents,
  ~1.4 MB: boot, NAND protocol, sub-micro link, sensor/ISP, LIVEVIEW, USB, Wi-Fi, GPU,
  still capture) was written on the sibling body and is explicitly not A6000-verified;
  its firmware addresses are wrong for 3.21. Use the hardware facts as a starting
  point, never the addresses.
- **No flashing, no NAND writes** on a camera; the emulator's NAND is a read-only
  snapshot, and a NAND dump holds personal data.
- Licence: the machine code is **GPL-2.0-or-later**; upstream documentation is
  **CC BY 4.0** (the mirrored look-kit README says MIT, and ivica00's repository is
  MIT). Cite with attribution; GPL code must not be pulled into this MIT repository.

## 6. What this changes in our documents

| Document | Change |
|---|---|
| [09](09-prior-art.md) §5/§8 | "Emulating the A6000 in QEMU — not done" is no longer true |
| [10](10-open-questions.md) | item 7 (E-mount command IDs) is partly answered; item 8 (QEMU) is closed; item 4 (DFE log) is not |
| [07](07-lens.md) §3 | a second reading of the frame layout (length + checksum, not CRC16) — verify before relying on either |
| [05](05-dfe.md) | SoC-side DFE interrupt/P2S/sync-generator addresses |

## 7. Input cross-check

The receipt lists SHA-256 hashes for the same 3.21 release we used. The `.dat` hash
matches ours exactly (`29aef21a…892f`), although they cut it from the `.exe` wrapper
and we used the `.dmg`; the `.exe` itself is `0c3e61b0…5d57`. Their booted
`vmlinux.bin` (`nflasha3`) is `1ad249a2…5053`, and the guest reports kernel
`3.0.27_nl-rt106`. So the emulator and this repository are looking at the same
firmware, which is what makes the [C] addresses above usable here.

## 8. Sources

- `ivica00/bionz-x-research`: `emulators/a6000/`, `docs/a6000/`, `mods/a6000/`,
  `docs/evidence/external-a6000-{emulator,mods}/`, `src/a6400/targets/bodies/ilce_6000.py`.
- `voxivoid/a6000-qemu` commit `62cf3bc` (QEMU 10.1.0) — the machine source, the ISP map
  **and its raw data** (`docs/data/isp_regs_static_live.tsv`, `docs/data/snaps/`), the
  look kit, `A6000_ROADMAP.md`, `AI_WORKFLOW.md`, and the ILCE-5000 `docs/reference/`
  notes (1.10, not A6000-verified).
- `Kagander/a6k-emulator` — dial, eye sensor, pin interrupts, DFE model, GPU sub-list
  length, simulated still capture, speaker.
- `Oein/a5000-emulator` base commit `6ad36bd` — the device models the machine grew from.
- `ma1co/OpenMemories-Tweak` and `ma1co/Sony-PMCA-RE` — root shell on the camera and
  the USB backend used by the emulator.
- `nicolvus/a6000-fw-decomp` — the second lane: GUI harness and the full 4.x/WBI machine
  ([18](18-cfw-wbi-film-video.md)).
