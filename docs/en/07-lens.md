# 07 — Lens control

Two questions are covered here: what the firmware does with a lens, and why a manual
lens with no electronics gets no autofocus — and therefore no focus confirmation.

## 1. Three layers in the firmware

### Logic — `Camera::Lens`

Symbols in `av-cam.bin` (`/system`):

| Symbol / string | Meaning |
|---|---|
| `Camera::Lens::Initialize(UPM_BOOT_FACTOR*)` | lens subsystem init at boot |
| `ConnectLens`, `LENS_MOUNT`, `LENS_BARRIER` | detection / mount state / shutter barrier |
| `LensPowerState` | lens power state machine |
| `LensTempAD` | lens temperature via ADC |
| `"Wait E-MountLens ReduceVoltage Wait(%d ms)"` | **voltage negotiation with the lens** |
| `[LENS_PDR]: BonoboDSP_Send/Recv [ch0/ch1] paritycheck_error` | data transport |
| `"this lens is not permitted"` | lens gating |
| `"Scanless NG because of CenterOnlyLens"` | lens constrains sensor readout mode |

`LENS_PDR` is the packet layer that corresponds to the wire frames (see §3). Traffic
is relayed through `BonoboDSP` channels 0/1 with a parity check. Bonobo is the
stabiliser chip `R2J30503LG` — **A6000 does not ship `bonobo.bin`** (A6300 does), so
this code may be shared-but-inactive on this body. Unverified.

### Optical data — `Camera::Lens::ODL`

```
ODL::Alloc / Free / Load
ODL::AllocLensAberrationData / LoadLensAberrationData / FreeLensAberrationData
```

ODL is the optical data library: the body loads aberration data for the attached lens
and feeds it into the image pipeline:

```
[CAMERA_MAIN_YC]: DCV::job_YC_CalcParam: FocusPos/IrisPos/ZoomPos (Private/Public)
[CAMERA_MAIN_YC]: SHD::CalcLensShdGain, JudgeShdOn (LensShdOn, PzShdOn)
```

So lens positions are not only used to drive mechanics — they feed shading and
aberration correction in the DSP.

### Data files

| Where | What | Size |
|---|---|---|
| `0800_appli/lens/VX9101..VX9130_lensfile.bin` | 18 per-lens data files | 2–13 KB each |
| `nflasha3/lensbin_lensproperty/LensAberrationData.bin` | aberration database | 161 766 B |
| partition `nflasha18` = `/lens` | 20 MiB vfat | runtime lens data |

The `VX91xx` numbers are lens identifiers; the mapping to commercial model names is
not stored in the files.

## 2. A service tool that is already on the camera

`/usr/bin/adjstctl.elf` is an adjustment CLI:

```
<options> [adjust_block] [adjust_code] [size]:[data] ...
```

**~290 commands**, grouped by prefix: `A_` (138), `C_` (55), `S_` (102). Lens-related:

| Command | Effect |
|---|---|
| `S_LENS_INI`, `S_LENS_END`, `S_LENS_BARRIER` | start/stop lens subsystem |
| `S_LC_GET_ALENS_INFO` | **read lens information** |
| `S_LC_GET_ALENS_PINT_ADJ`, `S_LC_SET_ALENS_PINT_ADJ` | read/write lens adjustment points |
| `S_LC_SET_MOUNT_AORI` | mount orientation |
| `S_IRIS_INIT`, `S_IRIS_OPEN`, `S_IRIS_CLOSE_STDG`, `S_IRIS_CLOSE_MAXG`, `S_IRIS_MANU`, `S_IRIS_MANU_CMP` | **direct iris control** |
| `S_ZOOM_MOVIEREC`, `S_HYB_ZOOM_ONOFF` | zoom, hybrid zoom |
| `C_LENS_BARREL_STATUS`, `C_LM_LENS_TYPE` | barrel status, lens type |
| `A_TB_SET_LENS_INFO`, `A_TB_WRITE_LENS_QR_INFO`, `A_TB_LENS_POS_2E`, `A_LENS_TB`, `A_LENS_MR_RING_FC/ZM` | service data writes, MR rings |
| `A_SET_ZPD_LENS` | ZPD (AF) calibration with lens |
| `C_AF_ILUMI_ON/OFF`, `S_AF_ACT` | AF illuminator, AF activation |

It talks over `libosal_uipc.so` + `libtestcmd.so`, so it is usable from a root shell
(the telnet daemon that OpenMemories-Tweak can start).

⚠️ This is a **service/factory** tool. `A_*` commands write calibration data
(`WRITE_LENS_QR_INFO`, `SET_ALENS_PINT_ADJ`) and can ruin a calibration. `S_*` and
`C_*` look operational.

`/usr/scenario/CAMERA_SCN_SET_ZOOM_DRV.so` provides a second entry point to zoom.

### 2.1 What it does not do in normal operation (2026-12-14) [HW]

Reachable from the OpenMemories-Tweak root shell, `adjstctl` teaches first that **its exit
status means nothing**: every invocation returns `rc=0` and the same silent header
(`mode 0x08 res 0x01 step 0x01 datasz 0x00`), whether or not the receiving side does
anything. Measured on an A6000 in normal operation — movie and still, 16-50 mm PZ kit lens
mounted, camera awake:

| Call | Result |
|---|---|
| `--abid` | 1065 entries in 89 blocks; `0x0404` = camera/lens service (OSAL `0x000301d7`), `0x0420` = scenarios |
| `C_LM_LENS_TYPE` (`0x0404 0x00a7`) | `0x04` with the kit lens mounted |
| `S_LENS_END` (`0x0019`), then `S_LENS_INI` (`0x0018`) | type stays `0x04` — the lens subsystem is neither shut down nor re-initialised |
| `S_ZOOM_MOVIEREC` (`0x0077`) with `1:1`, `1:0x64`, `1:0xff`, `2:0x0101`, `4:0x00000001` | barrel never moved |
| `S_LC_GET_ALENS_INFO` (`0x00ca`), `S_LC_GET_ALENS_PINT_ADJ` (`0x00cb`) | `ff ff ff ff …` with the lens mounted and awake |
| Block `0x0420`, any code, any payload | always `Usage:` — scenarios are listed by `--abid` but cannot be invoked |
| `S_IRIS_CLOSE_STDG` (`0x0080`) | the screen dimmed, but that was the **display power save**, not the iris; the reported aperture stayed at f/3.5 |

The `0x00 → 0x04` jump in `C_LM_LENS_TYPE` that first looked like a working `S_LENS_INI`
was the body's own mount initialisation after the lens was swapped in. Nothing in the
table above was caused by a command from the shell.

Why it cannot be driven this way:

- **No feedback channel.** Neither the CLI nor the service exposes a getter for iris or
  zoom position, so nothing can be confirmed from the shell.
- **The payload layouts live in the service, not in the tool.** `adjstctl` forwards
  `[size]:[data]` through `libtestcmd.so` → `libosal_uipc.so` and knows nothing about the
  structures, which is why every guessed shape is accepted and ignored.
- **Scenarios are a separate mechanism.** `libtestcmd_scn.so` would
  `dlopen("/usr/scenario/<name>.so")` and call `scenario_run`, but this CLI never reaches
  that path.

The libraries are ARM EABI5, stripped, GCC Sony CE Linux 4.5.1: `libtestcmd.so` (dispatch,
argument parsing, `--ifile` / `--ibfile` / `--obfile`), `libtestcmd_scn.so` (scenario
loader), `libosal_uipc.so` (transport).

Conclusion: outside an adjustment/service session `adjstctl` is not a control path for
zoom or aperture. Getting there from a root shell would start with a UIPC capture of what
the camera UI sends — not with more command guessing.

## 3. The E-mount wire protocol (from logic-analyser dumps)

Source: `github.com/Entropy512/sigrok-dumps`, `lens_mounts/sony_emount/README`.
The captures were taken **on a Sony ILCE-A6000** — the same model.

### Contacts (viewed from the rear of a lens, 1 → 10)

| Pin | Signal | Function |
|---|---|---|
| 1 | `LENS_GND` | motor ground |
| 2 | `LENS_POWER` | motor power: **5.0 V or unregulated Vbat (7.4 V)**, negotiated |
| 3 | `LOGIC_GND` | logic ground |
| 4 | `BODY_VD_LENS` | unknown body→lens signalling; normally high, low pulses at ~60 Hz |
| 5 | `LOGIC_VCC` | **3.15 V** logic supply |
| 6 | `LENS_CS_BODY` | handshake; high while RXD transfers |
| 7 | `RXD` | data lens → body |
| 8 | `TXD` | data body → lens |
| 9 | `BODY_CS_LENS` | handshake; high while TXD transfers |
| 10 | `LENS_XDETECT` | lens presence; grounded by the lens. Body supplies power only when grounded |

### Frames

```
0xF0 | command ID | payload | CRC16 (LSB first) | 0x55
```

- 8N1, LSB first, **750 kbaud, negotiated up to 1.5 Mbaud** during init.
- One frame per CS-high period; frame length is fixed for a given command ID.
- `0x55` inside a frame is **not** escaped.
- At idle, a low pulse on `BODY_VD_LENS` triggers two status frames from the lens,
  then two from the body.

### Mapping to firmware

| Wire protocol | Firmware counterpart |
|---|---|
| 5 V vs Vbat negotiation | `LensPowerState`, `"Wait E-MountLens ReduceVoltage"` |
| `LENS_XDETECT` | `ConnectLens`, `LENS_MOUNT` |
| `0xF0…0x55` frames | `[LENS_PDR]` via `BonoboDSP` |
| lens capability reporting | `NID_LENS_INFORMATION` (see §4) |
| optical data | `ODL::LoadLensAberrationData` |

**Command IDs are not recoverable from strings.** Sony kept no names, and the public
dump documentation gives only the frame format. Recovering them requires disassembling
the `LENS_PDR` layer or making new captures with a custom decoder.

### Frame layout from a reference parser (2026 addendum)

The lens model of the A6000 emulator decodes frames with the parser documented on the
**ILCE-5000, firmware 1.10** (`436B61D8`). That model was ported into the A6000 machine,
but a lens was not re-checked on an A6000 and the address was not re-found in 3.21.

```
0xF0 | u16 length LE | type | b4 | blocks | u16 sum LE | 0x55
```

- `length` counts the whole frame including the footer; `sum` is the plain 16-bit sum
  of bytes `[1 .. length-4]`, **not** a CRC16 (the logic-analyser README calls the
  trailing field CRC16).
- `type & 7 == 2` is a body request; it is answered with one type-2 frame carrying one
  block per requested id, in order, each padded to that block's fixed length.
- Block ids have fixed request/reply lengths from a table at `0x43ED86E0` in the
  reference build; on the **a5000** the body accepts a lens after the startup blocks
  `01 07 08 09 0a 0b 0d 10`.
- The handshake is on P5.4 (body "H1") and P2.11 ("H2"), echoed on P0.5 / P2.10; the
  data phase is UART1 at 750 kbaud, moved by the memory DMA at `0xF0102000`.

This is a second reading of the same wire format — from disassembly, not from captures
(`[E/S]` in [17](17-emulator-and-isp.md)). It is internally consistent, but it has not
been checked against a capture and its addresses are 1.10, not 3.21; verify one frame
byte by byte before building a lens emulator. The same model explains why the emulator
never sees the periodic type-1 blocks 5/6: av-cam's AE control/apply job is not scheduled
there, so aperture and focal length are never requested.

The electrical reference (contacts, probe points, service UART) and a capture
procedure are in [e_mount_re.md](e_mount_re.md).

## 4. Manual lens (no electronics): what is required, what is possible

The decision point is in `lib/libObj.so` (`CamUser`/`CamMgr`). The body receives a
capability structure `NID_LENS_INFORMATION` from the lens and gates AF on its fields:

```
uc_AF_POSSIBLE / uc_AF_Impossible
uc_AF_A_Support, uc_AF_C_Support
uc_ContrastAF_Support
uc_DMF_Support, uc_Lens_DMF_sw_Support
uc_AFMF_sw_Support, uc_AFMF_sw_State
uc_PreAF_Support
uc_AF_AreaCenterOnly
uc_Lens_AFMFDMF_sw_Priority
```

Diagnostics confirm this is a live path:

```
[CAMUSER]: CamMgr) ##### NID_LENS_AF_POSSIBLE uc_AF_Impossible error[%d] #####
[CAMUSER]: CamMgr) ##### NID_LENS_INFORMATION uc_ContrastAF_Support error[%d] #####
```

The structure has **123 `uc_*` fields** and only `libObj.so` consumes it. **No lens →
no message → `uc_AF_Impossible`.**

### Conditions table

| # | Condition | Satisfiable without electronics? |
|---|---|---|
| 1 | lens detected (`LENS_XDETECT` → `ConnectLens`) | partially — the adapter grounds pin 10 |
| 2 | `NID_LENS_INFORMATION` received | ❌ nothing to send it |
| 3 | `uc_AF_POSSIBLE` + `uc_ContrastAF_Support` | ❌ |
| 4 | ability to drive the focus motor | ❌ |
| 5 | **`Release w/o Lens` = Enable** | ✅ the only user setting involved |

### What does work

These live in the view layer (`viewUnified2.so`), not in lens logic:

- **Focus Peaking** (`ACT_Peaking`, `…CustomPeakingLevel/Color`)
- **Focus Magnifier** (`…CustomFocusMagnifier`)
- **MF Assist**
- shooting — after `Release w/o Lens` is enabled

UI strings spell out the limits:

```
"Release w/o Lens" → Enable / Disable
"Makes shooting unavailable when the lens is not attached."
"Check that a lens is mounted."
"For an unsupported lens, set \"Release w/o Lens\" in the menu to \"Enable\"."
"Invalid because lens not attached."
"Focus Check Live View unavailable without lens attached."
```

### Why grounding XDETECT is not enough

Pin 10 only gates power. After power-up the body sends `0xF0…0x55` frames on `TXD` and
waits for answers on `RXD`. Without answers there is no `NID_LENS_INFORMATION`.

Adapters with a "chip" emulate a lens and report a fixed set of capabilities; that
unlocks exposure, metadata and sometimes stabilisation — but AF still cannot work,
because nothing can move the focus group (unless the adapter itself drives a motor, as
EF→E adapters do).

**Conclusion: a passive manual lens cannot get focus confirmation from any setting.**
It requires a closed AF loop. A firmware-only emulation is not achieved by the lens
capability flags alone: on 2026-12-04 a patched `libObj.so` (AF possible, AF-C,
contrast-AF and phase-shift support forced to "supported") was booted in the 3.21
QEMU machine with `lens=ekit`; the guest `libObj.so` md5 matched the patched file, but
the Focus Mode tile stayed **MF** and did not open AF-S/AF-C. The remaining gate is in
`av-cam` (lens state / AF start) or the view layer, not in `libObj`'s capability flags.
The practical substitute without a motor is still Focus Peaking plus the magnifier.

A second emulator attempt on the same day also forced `WrapperFocusMode::isInhOn` in
both `wrapperFocusMode.so` and `viewUnified2.so` to return 1 and ran
`adjstctl.elf 0x0404 0x0013` (`S_AF_ACT`). That value turned out to be the wrong
polarity (1 means *inhibited*; see §6), so the run is kept only as a record.

The experiment is kept as `tools/patch_focus_confirm.py`; it is a negative result, not
a working mod.

## 5. The AF gate inside `av-cam` (2026-12-04)

Static work on `av-cam.bin` 3.21 (`ORIL`, link base `0x43541000`) found the gate
that `libObj` does not contain: the contrast-AF scan refuses a lens it does not
recognise.

| Address (link / runtime) | Role | Evidence |
|---|---|---|
| `0x435454b2` / `0x835454b2` | function from `lc_AF_Scan.cpp` that computes the scan window and rejects an unpermitted lens (`"this lens is not permitted"`) | `[S]` |
| `0x435459a4` | `bl 0x43ae72da`: accepts the lens when a `u16` field at `lensInfo+43` equals `0x8019` (offset from the a5000 1.10 RE, not re-verified on 3.21) | `[S]` `[?]` |
| `0x435459aa` | `bl 0x43adaaac`: otherwise the lens type must be **4** | `[S]` |
| `0x43adaaac` | `is-lens-type-4`, returns 1 only when `0x436e948c() == 4`; 12 call sites, all in the LC/AF range | `[S]` |
| `0x436e948c` | lens-type getter; the E-mount path returns `lens_obj[0x4e] & 0xf` | `[S]` |

With `lens=ekit` the camera reports **lens type 0**:
`adjstctl.elf 0x0404 0x00a7` (`C_LM_LENS_TYPE`) returns `0x00`, and
`0x0404 0x00ca` (`S_LC_GET_ALENS_INFO`) returns `ff ff ff ff 00 00 00 00`.
The object behind the getter (reached through `0x44020e94` → `0x43e8110c`) has
`+0x4e = 0`, consistent with the zero-filled lens descriptor.

Runtime patches were applied through the QEMU gdbstub (the image is mirrored, so
the same code is writable at `0x8…`):

- `0x43adaaac` → `movs r0,#1; bx lr`,
- `0x436e948c` → `movs r0,#4; bx lr`,
- the lens-object byte `+0x4e` → `4`.

None unlocked the Fn-menu **Focus Mode** tile: it still showed `MF`, and the centre
button produced the UI dialog **"Invalid because lens not attached. Attach the lens
correctly."** Writing the object byte did not change `C_LM_LENS_TYPE` either, so the
command and the view read another copy of the lens state.

`S_LENS_END` (`0x0404 0x0019`) returns `res 0x01`; `S_LENS_INI`
(`0x0404 0x0018`) returns `res 0x88` (failure), so the lens subsystem cannot be
re-initialised on the fly in the emulator to re-run classification.

**Interpretation.** The AF-engine gate is real and located, but it is not the first
gate for the UI. `av-cam` reports the mount/lens state to `libObj`, and that state
still says "no usable lens" because the emulated descriptor is zero-filled: the
mount module classifies a lens only after its information blocks (7, 8, 9, …)
arrive, and the type nibble is derived from that data. Forcing the AF predicate
changes nothing visible until a descriptor makes the camera report a lens. The next
experiment is therefore on the descriptor side: make the emulator's lens model
return a non-zero block 7/8 that yields type 4, or capture a real lens's blocks. If
a type-4 descriptor makes the UI offer AF-S/AF-C, the firmware patch has to
synthesise that descriptor (or its type field) after mount — not patch `libObj`.

**Independent check (2026-12).** Their audit of this repository
(`e26-r94-repos-estrella-delta.md` §2.5) reaches the same conclusion from their own side:
patching the same three addresses does not unlock focus mode because the UI reads another
copy of the lens state. No claim in this section was overturned.

## 6. The view-layer inhibit is not the gate (2026-12-04, second pass)

`WrapperFocusMode::isInhOn` (`wrapperFocusMode.so` `0x14b2`, duplicated in
`viewUnified2.so` `0x1a84be`) is called by `setFocusMode`; a non-zero return makes
`setFocusMode` return `0xFF` without sending anything. The earlier session patched
both copies to `01 20 70 47` (return 1), which **inhibits every value** — the
opposite of the intent.

Corrected to `00 20 70 47` (return 0), rebuilt into `nflasha15` and booted from a
fresh synthetic NAND (guest md5 of `libObj.so`, `wrapperFocusMode.so` and
`viewUnified2.so` verified):

- the silent no-op on the Fn **Focus Mode** tile becomes the camera's explicit
  caution **"Invalid because lens not attached. Attach the lens correctly."**;
- the tile still never lists AF-S/AF-C;
- with **Release w/o Lens = Enable** the same caution appears on the press; with
  Disable the request is filtered earlier.

So the view-layer inhibit only decides whether a request is *attempted*. The
rejection is the camera's lens state: `libObj`/view patches cannot create AF modes
without a lens descriptor. This closes the "patch `libObj`/view" lane; the
descriptor (section 5) is the remaining path.

## 7. Lens-block injection test (2026-12-04)

To find which descriptor field carries the lens type, the emulator's lens model was
given a temporary test hook: blocks 7 and 8 could be overridden from files
(`/tmp/opencode/lens7.bin`, `lens8.bin`; block 8 is 202 bytes, block 7 is 35). The
hook was removed and QEMU rebuilt after the run.

Test: block 8 = 202 × `0x04`, block 7 unchanged (power class 1), fresh boot from the
patched NAND.

Result:

- `C_LM_LENS_TYPE` (`0x0404 0x00a7`) still returns `0x00`;
- the Fn **Focus Mode** list still does not open;
- the mount still reaches its communicating state.

The type nibble read by `0x436e948c` is therefore not the single block-8 byte that
the earlier runtime write targeted (`+0x4e`), and the block-7 power class is already
1 in the stock emulated lens yet also yields type 0. The value is set elsewhere in
the mount state machine / lens-id classification. Synthesising it needs the real
layout of blocks 7/8 from an E-mount lens (logic-analyser capture or a dump of a
live lens session); the emulator alone has no value to copy.


