# 22 — USB power on the A6000: no-flash power, screen bypass and the A6300/A6500 feature

[20](20-lan-control-app.md) leaves the camera on a USB charger while it runs. The A6000
refuses to use that power: the port enumerates (Mass Storage, MTP, or *Check the connected
device*) and the body keeps draining the battery. The A6300 and A6500 have a menu item that
solves it — **Setup → USB Power Supply** — and this document records what it takes, what was
tried, and why the sibling modules do not simply port.

Measured on an A6000 3.21, an A6300 2.01 and an A6500 1.06, plus the `sony-a6000` QEMU
machine. `[HW]` = physical camera, `[E]` = emulator, `[S]` = files.

> **Result.** The sibling kernel/UPM modules do not port (§4.2–§4.3), but the A6000 does
> not need them to **run from USB**: the stock Darwin accepts the `USB_CHG_IC_SET` order
> and switches the OZ8072 power path on without flashing (§4.4) `[HW]`. A RAM-patch helper
> re-applies it after boot and suppresses the USB mode screen on hot-plug (§4.5) `[HW]`;
> booting with the cable already connected still needs an early-boot hook — the attempt
> to bypass the WBI snapshot lost boot; it was recovered on 2026-12-16 via SWD and the
> WBI header restore (§4.5, `tools/recovery/README.md`).

## 1. What the feature does

On the A6300/A6500: `MENU → Setup → USB Power Supply → On`. The body disconnects the USB
data connection and uses the port for power only. The battery must stay inserted, and it is
not charged while the camera is on.

A6300 reference, charger + Apple 2.4 A cable, camera on `[HW]`:

```
USB Darwin IF Driver: Adapter Type : 8 Apple 2000mA
USB Darwin IF Driver: Current limit : 4 900mA
draw: ~303 mA
USB mode: does not switch
```

A6000: no such item. `USB Connection` is only Auto / Mass Storage / MTP / PC Remote. With a
charger connected the SoC still enumerates and shows *Check the connected device*; the meter
read **0.0001 A** and the battery drained 62 → 60 → 59 → 57 % across the tests `[HW]`.
Charging works only with the camera **off** (1.5 A measured with the same cable).

## 2. Hardware

The A6000/A6300 service manuals show the same power path (doc [16](16-service-manual.md)):

| Part | Role |
|---|---|
| `IC5651` OZ8072PN-C5-0-TR | USB power management; `VBUS1/2` ← `USB_VBUS`, `SYS1/SYS2` → the system rail, `BATT/BATTG` ↔ battery |
| `IC5600` BD11600NUX-E2 | USB select: `D+/D−` between Darwin and BIONZ, controlled by `DWN_USB_SEL` |
| `Q0600` | B+ switch |
| Darwin `IC5700` | MB9AF004BGL, owns the charger over `USB_CHG_SDA/SCL` |

The power path is physically present on the A6000. The A6500 is also CXD90014 and has the
feature, but its service manual was not re-read for this note; the A6400/A6600 are
**CXD90045** (signed, different platform) and are not a source for these modules.

The stock A6000 `usb_portMonitor` already knows the selector:

```
/proc/udm/usb_portMonitor
  1 : Switch USB Selector to Me
  2 : Switch USB Selector to BusPowerIC
```

`echo 2` returns 0, but on its own it does not power the body (§4).

## 3. The layers

| Layer | A6000 3.21 | A6300 2.01 | A6500 1.06 |
|---|---|---|---|
| UI | no `CmnViewModelWrpUsbPowerSupplyType`; only `model/USB_POWER` and `DefRootView::CheckerUSBCharge` | has the setting class and menu | has the setting |
| kernel | **no** `usb_darwin.ko`, `usb_buspwr.ko` | `usb_darwin` 0.9.0.0, `usb_buspwr` 1.0.3 | same versions, different builds |
| userland | no `libUsbChargingApp.so` | present | present |
| UPM | **no** `PS_BATT_SUPPLY_*`, no `k_upm_is_usb_power_supply`; only `PS_USB_POWER_SUPPLY_HIGH/LOW/NONE` | has the USB-supply state machine | has it (`k_upm_is_included_usb_power_for_battlevel`) |
| Darwin | **0.78** (157 276 B), already contains USB BC / Apple / Sony charger strings | 0.71 (181 040 B) | 0.83 (185 892 B) |

The Darwin difference is therefore **not** the obvious gap: the A6000 power MCU already
knows the charger types. The missing piece is the kernel/UPM state machine.

## 4. Tests on the camera [HW]

### 4.1 The A6300 is the reference

With the charger and `USB Power Supply = On`, the driver answers the two queries:

```
echo 3 > /proc/udm/usb_darwin     # adapter type
echo 4 > /proc/udm/usb_darwin     # current limit
```

and logs `Adapter Type : 8 Apple 2000mA`, `Current limit : 4 900mA`. The camera does not
enter Mass Storage/MTP; it draws ~303 mA.

`echo d > /proc/udm/usb_buspwr` (**Get Current Port Type**) **hangs on the A6300 too**, with
or without the charger. It is not a useful diagnostic; use the `usb_darwin` queries.

### 4.2 A6000 with the A6300 modules

Both modules load (`rc=0`), `/dev/usb/buspwric` opens, and `/proc/devices` gains
`usb/buspwric` and `usb/buspwr`. Then:

```
echo 2 > /proc/udm/usb_portMonitor   → rc=0, selector to BusPowerIC
meter                               → 0.0001 A
echo 3 > /proc/udm/usb_darwin       → rc=0, dmesg:
  Fail to get adapter type from Darwin.
echo 4 > /proc/udm/usb_darwin       → rc=0, dmesg:
  Fail to get current limit from Darwin.
```

`echo 3 > /proc/udm/usb_buspwr` (**Enable Charging**) and `echo d` block; the driver waits
for a response that does not come, and the body needs a restart. The A6500 drivers (their
`vermagic` carries a `+`; patched to `3.0.27_nl-rt106`) fail in exactly the same way.

### 4.3 A6500 UPM is not a drop-in

The A6500 `upm.ko` (131 968 B) has the USB-supply state machine, but it needs three symbols
that the A6000 kernel does not export:

```
upm: Unknown symbol pcie_slot_ctrl
upm: Unknown symbol pcie_root_ctrl
upm: Unknown symbol __bug_noarg
```

Replacing the stock UPM, then failing to load the A6500 one, leaves the body without power
management; loading the stock `/usr/kmod/upm.ko` back hung, and the camera had to be power
cycled. The modules live in RAM only, so the body returns to stock after that.

### 4.4 A6000 without flashing: `USB_CHG_IC_SET` [HW]

The missing kernel/UPM modules are not needed for the power path itself. Darwin already
implements the BIONZ order `USB_CHG_IC_SET` (block `0x0d20`, code `0xa0`, handled at
`0xc8bc` → `0xc660`: reg4/reg5/reg6 of the OZ8072), and the stock `/usr/bin/adjstctl.elf`
can send it from the Tweak root shell.

`adjstctl.elf` 3.21 always puts sequence `1` in the packet, and Darwin discards an order
whose sequence repeats the previous one (`res 0x88`). A copy in `/tmp` patched at file
offset `0xd20` from `63 80` (`strh r3,[r4,#2]`) to `66 80` (`strh r6,[r4,#2]`; sequence
becomes the block `0x0d20`) avoids the repeat when alternated with the original. The
patched md5 is `29f0962ddd598124f09dd9c97194a57c`, the original
`5cf81ede715d2f05c69875dca28e7ee7`.

```
# both commands must answer res: 0x01
/tmp/adjseq.elf 0xd20 0xa0 b:0x02 b:0x0a b:0x00 b:0x00 b:0x00 b:0x00 b:0x00 b:0x00
/usr/bin/adjstctl.elf 0xd20 0xa0 b:0x02 b:0x0a b:0x00 b:0x00 b:0x00 b:0x00 b:0x00 b:0x00
```

The first three bytes are the data Darwin copies to its buffer (`0xc660`):

| Byte | Field | Value |
|---|---|---|
| `0x02` | reg4[2:0] input limit | `0`=100, `1`=500, `2`=1500, `3`=900, `4`=2000 mA |
| `0x0a` | reg5 = `(reg5 & 0x30) \| byte` | Off-exit value (`2`) + bit 3 (`8`): USB powers the system |
| `0x00` | reg6[2:0] wakeup charge | charging bits off |

`carga` instead uses `b:0x02 b:0xc9 b:0x04` (reg5 `0xc0` + bit 3 + bit 0, reg6 `4`),
copied from the off-mode charging call `0xc4e8(1,0xc0,4)`.

Measured on an A6000 3.21 with the camera on and a 5 V wall/service supply `[HW]`:

| State | USB draw | Battery |
|---|---|---|
| stock, before the order | ~90 mA | drains |
| after `0x02 0x0a 0x00` (USB PWR, no charge bits) | 255–300 mA (≈288 mA steady; ~300 mA spikes are camera activity) | 100% stays 100%, `BATT_V` `0xd2–0xd4` |
| after `0x02 0xc9 0x04` (`carga`) | no sustained jump above 300 mA | 100% stays; with a 39% pack it stayed 39% for ~3 min, `BATT_V` `0xc5` stable |
| battery swapped/removed while the camera was on, after the order | camera stays on | **proof**: the body runs from USB, not the cell |
| camera restarted/off | — | off-mode charging raised the 39% pack to 42% |

A later measurement on the running camera with the helper/Wi-Fi setup active (Wi-Fi,
telnet and ADB up) read **550–790 mA** on the external USB meter (2.75–3.95 W at 5 V)
`[HW]`. The conditions differ from the earlier 5 V service-supply measurement
(255–300 mA), so both ranges apply: a 500 mA USB 2.0 port does not cover the running
camera, and the 1500 mA input limit (`0x02`) leaves only 0.7–0.95 A of headroom for
charging.

**Camera-side current telemetry.** The camera itself does not expose USB input current:
Linux has no `/sys/class/power_supply` or hwmon and the A6000 does not register
`usb/buspwr`; `ACV_V` reads 0, `GeneralAD`/`SystemAD` do not answer, and UPM `IB_CURRENT`
(`0xd03 0x4005 b:0x01`) reads 0 while `BATT_V` (`0xd01 0x10`) is only a one-byte
battery-voltage ADC. The configured input limit (`0x02` = 1500 mA) is known from the
command, but actual USB current needs an external meter `[HW]`.

So the OZ8072 power-path bit plus a current limit is enough to run the A6000 from USB
without the UPM state machine. It does **not** give battery charging while the camera is
on (the same is true of A6300/A6500 USB Power Supply) and it is unsupervised (no
temperature/full-charge logic); use the non-charging `0x02 0x0a 0x00` for streaming.

The order lives in Darwin RAM and does not survive a power cycle: after a reboot the body
is back to stock and the command has to be applied again. Without the helper of §4.5 the
USB mode screen is unchanged: a service supply provides VBUS without a USB host, so the
A6000 shows its MTP / *Could not find the connected device* screen.
`echo 2 > /proc/udm/usb_portMonitor` (`rc=0`) and `rmmod usb_portMonitor` (`rc=0`) did not
change the screen; unloading the gadget function
modules (`usbg_stillimage`, `usbg_storage`, `usbg_sen`) took the Linux side/network down
and needed a power cycle — do not do it. A6300 avoids that screen because `libBusPower.so`
stops the gadget (`UsbCtrl_StopGadgetBusPower`) and notifies UPM; A6000 has neither
`libBusPower.so` nor `libUsbChargingApp.so` nor `k_upm_is_usb_power_supply`. For a clean
stream use the LAN app / HDMI OSD off ([20](20-lan-control-app.md)) and the runtime screen
bypass in §4.5.

### 4.5 Runtime bypass of the USB mode screen (hot-plug) [HW]

The USB screen can be suppressed at runtime without flashing, at least when the cable is
plugged after Android/helper startup. It is a RAM patch to kernel text, applied by an
invisible helper APK (`com.rafal.tweakboot`) that is started on the Sony boot broadcast
`com.android.server.DAConnectionManagerService.BootCompleted` (standard `BOOT_COMPLETED`
was not delivered to Tweak on this body). Everything lives in RAM and is reloaded by the
helper after every boot; nothing is written to the compressed `/usr` or `/system`
partitions.

**How the screen is triggered.** On VBUS/CID changes the kernel runs `event_vbus_exec`
(`0x401dab30`) and `event_cid_exec` (`0x401da984`). Besides calling
`usb_event_add_queue` (`0x401da4a0`), both run the registered OTG driver callback through
`blx r3` (`0x401dac04` in `event_vbus_exec`, `0x401daa40` in `event_cid_exec`). The
registered `usb_portMonitor` module posts an OSAL message (queue id `0x00e942cd`, also
present in `libUsbControl.so`) to userland `UsbControl`; its FSM then opens
`/usr/share/app/viewUsbMTP.uxc` in `im.elf`. `/dev/usb/event` is a second, parallel path.

**Tested kernel patch set.** Kernel virtual `0x40000000` maps to physical `0x80000000`
(`physical = virtual + 0x40000000`), so the A6000 3.21 kernel text words are written via
`/dev/mem` at:

| Virtual | Physical | Word | Effect |
|---|---|---|---|
| `0x401dac88` | `0x801dac88` | `0xe1a00000` | NOP `bl usb_event_add_queue` in `event_vbus_exec` |
| `0x401dac04` | `0x801dac04` | `0xe1a00000` | NOP `blx r3` driver callback in `event_vbus_exec` |
| `0x401daa40` | `0x801daa40` | `0xe1a00000` | NOP `blx r3` driver callback in `event_cid_exec` |
| `0x401da4a0` | `0x801da4a0` | `0xe3a00000` | `mov r0, #0` — `usb_event_add_queue` no-op |
| `0x401da4a4` | `0x801da4a4` | `0xe12fff1e` | `bx lr` (return 0) |

The offsets are specific to the A6000 3.21 kernel; re-derive them from `/proc/kallsyms`
and the live text before using this on another firmware. The write is effective
immediately (verified by a temporary `sys_getpid` patch; it was restored). After the full
patch set, `viewUsbMTP.uxc` is absent from `/proc/148/maps` on hot-plug and the camera
keeps the normal UI. Earlier partial patches (`event_vbus_exec` callback/queue only) still
let the screen through via the `event_cid_exec` callback, so all four sites are needed.

**Helper behaviour.** The helper keeps its autoboot flag in the persistent vfat file
`/data/local/tmp/tweakboot_enabled` (`/data/data` is on `ram8`; a forced reboot restored
an older snapshot there and lost Tweak/helper preferences). On the boot broadcast it reads
that flag, applies the four kernel patches with a bundled static `mempatch` asset, starts
Wi-Fi, `telnetd`, and `adbd`, and applies `USB_CHG_IC_SET` with the bundled `adjseq.elf`
plus the stock `/usr/bin/adjstctl.elf` (same order as §4.4). Logs: `/tmp/usbpatch.log`,
`/tmp/usbchg.log`. Tweak's ADB switch was taught to also look for the helper's
`libadbd.so` path (`/data/lib/com.rafal.tweakboot/lib/libadbd.so`), otherwise it showed
ADB off while port 5555 was alive.

**Verified procedure [HW].** Power the camera on **without** USB, wait until Wi-Fi/helper
are up (BootCompleted is about 11 s after Android boots; Wi-Fi association can take longer),
then plug the USB cable: the MTP / *Check the connected device* screen does not appear and
USB power stays on. If the cable is already connected at power-on, the first VBUS/CID
events reach `im.elf` (~1.4 s) before the helper runs (~11 s), the USB screen appears, and
the keypad does not dismiss it (power cycle required). So the current working recipe is
**boot unplugged, then plug in after the helper has started**. The battery must have
enough charge for the boot; with the camera off, USB charging works (~1.5 A).

**Early hook, WBI and the 2026-12-15 incident.** To cover boot with the cable already
connected, the kernel must be patched before `im.elf` starts. The planned init hook via
`/setting/mode/dmode` + `/setting/env.txt` worked in QEMU but not on the camera:
`/proc/1/environ` and `/proc/134/environ` show the default `PATH`, no `TWEAKBOOT`, and
no `LD_PRELOAD` after `dmode=3k`. The investigation found the cause: **the A6000 boots
from the WBI snapshot (`nflasha5`, `WBI1`), and that snapshot contains a stale FAT
directory page for `/setting`** (entries `BACKUP.BAK`, `SEN`, `UPDATER`, `HASP~1`,
`BACKUP.BIN`, `DMMCON~1.BIN`, `APPFW~1`, `FACEDMY.BIN`, `ETOOLS~1`, `KEMCO.TXT`,
`PSD.BIN`, `ULOGIO.BIN`, `GPS`, `INIT_BK.BAK`, `INIOK`; no `MODE` or `ENV.TXT`).
`dmode=2`/`3k`/`3w` and `env.txt` were therefore invisible to `init`/`bootin` at ~1.3 s,
even though `cat /setting/...` sees the files later; `statfs` `/setting` also reported
the stale free-cluster count from WBI (365), so filling `/setting` to trigger the
`dosfsck -Y` branch did not help. Adding `/bin/im.elf` on rootfs failed:
`dnflasha7`/`dnflasha15` are effectively read-only (`echo > /bin/...` → `EINVAL`), while
`nflasha*` (`/setting`, `/tmp`) are writable.

The WBI is the static stock 3.21 snapshot (6 sampled 4 KB blocks of `nflasha5` match the
local firmware; `/system/initrd.img` md5 `9d2567ea…`, `/sbin/init` md5 `95d4544e…`).
Trying to force a fresh NAND read by zeroing the first WBI sector (what the factory
`ud_wbi_drop.elf` does: `dd if=/dev/zero of=/dev/nflasha5 bs=512 count=1`) **bricked
this body's boot**: after `OFF/ON` the screen stays black, there is no network and no USB
enumeration (even after swapping cables), and the switch only responds after removing
the battery; nothing happened after 2–3 min (the full 15 min was not awaited). **Do not
repeat the WBI drop without a ready SWD/recovery path.**

**State on the incident day (2026-12-15).** The first 512 B of `nflasha5` are zero; the
rest of the WBI is untouched. Copy of the first 4 KB of the stock header:
`/tmp/wbi_head4k.bin` on the camera (if `/tmp` survived) and
`/tmp/opencode/wbi_head4k_stock.bin` on the host, md5
`8af74a6069f8f87d773cc6281a709be2` (identical to the local firmware `nflasha5`).
On `/setting`: `mode/dmode` = `2`, `env.txt` = `PATH=/tmp:...` + `TWEAKBOOT=1`/
`TESTHOOK=1`/`EARLYHOOK=1`, no `fill.bin`; on `/tmp`: `im.elf` = earlypatch (md5
`b07ae5c6334ceaca14987e69312d8fe5`), no `earlypatch.log`. Nothing was flashed to
`nflasha3/7/15/16`; `initrd.img` and `/sbin/init` are stock.

**Recovery completed (2026-12-16).** With no working Linux, the only path is **SWD** on
pads `R4911` (SWCLK) / `R4912` (SWDIO) + ground on the BIONZ side. An RP2040-Zero with
`debugprobe_on_pico.uf2` v2.3.1 (`2e8a:000c`, CMSIS-DAP) and OpenOCD 0.12.0 on the
zimaboard were used; `tools/recovery/r48_updater_swd.cfg` halted Loader3 and set `r0=0` at
`chk updater` (`0xc01f15c0`, equivalent to `\updater\mode` existing), selecting BootMode 3
(`0xc01f1e16`) and entering the factory updater from `nflasha1` (`0xc01f1378`) — the log
ended with `FIN: actualizador en marcha; sonda en reposo` (no NAND write). After connecting
USB the camera enumerated as `054c:03e2`. In `pmca-console updatershell -m ILCE-6000` (via
`sudo`) `wbi_head4k_stock.bin` was pushed to `/tmp_updater/wbi_head4k.bin`, and in the
remote ash `dd if=/tmp_updater/wbi_head4k.bin of=/dev/nflasha5 bs=4096 count=1` + `sync`
was run; reading the first 4 KB of NAND gave md5 `8af74a6069f8f87d773cc6281a709be2`.
`/setting/mode/dmode` and `/setting/env.txt` were removed, the shell was exited and after a
power cycle the camera booted normally: `lsusb` shows `054c:08b7 Sony Corp. ILCE-6000 (aka
Alpha-6000) in MTP mode`, and `pmca-console info` responds (firmware 3.21, product code
`0032826830`, lens detected). Only the first 4096 B of `nflasha5` were written;
`nflasha3/7/15/16` stayed untouched. Full step-by-step procedure, logs and pitfalls:
`tools/recovery/README.md`; materials: `r48_updater_swd.cfg`, `wbi_head4k_stock.bin`,
`swd_soldering_points.svg`/`.png`. Plan and script: `nicolvus/a6000-fw-decomp` —
`analysis/e26-recovery/r48_updater_swd.cfg`,
`docs/capture/e26-r48-plan-recuperacion-actualizador-swd.md`,
`docs/capture/e26-r49-cierre-recuperacion-326.md`.

**Resolved on the camera — custom firmware 3.23 (2026-12-17).** Instead of relying on
`/setting` (whose early view is stale in WBI), firmware 3.23 patches five kernel text words
to suppress the USB-screen events and the `usb_event_add_queue` path in both the cold-boot
kernel (`nflasha3`) and the WBI snapshot (`nflasha5`), and adds `/tmp` to init's `PATH` for
cold boot. Warm WBI resume does not rerun `init`/`bootin`, so a second hook in `enter_state`
(after `thaw_processes` and `usermodehelper_enable`) launches `/tmp/usbpower.elf` via
`call_usermodehelper_setup/exec`; that helper sends `USB_CHG_IC_SET`. The `.dat` was flashed
with PMCA (`3.22 → 3.23`, `Done`); SWD confirmed the live patched words and hook bytes, and
the camera passed the hardware test (normal UI, no USB screen; removing the battery while ON
left it running from USB). Because the patch silences USB events by design, the camera no
longer enumerates MTP until the stock RAM words are restored via SWD and the cable is
replugged. Build, hashes, install notes and the sanitized `/tmp` image
(`nflasha10-3.23.img`) are in `tools/recovery/STAGE1B_CFW_323.md` and release `fw-3.23`; a
clean permanent USB Power Supply mode (data disconnected like A6300) remains the separate
porting work in §6.

## 5. Emulator [E]

The `sony-a6000` QEMU machine (external `a6000-qemu` lineage, doc [17](17-emulator-and-isp.md))
boots the stock 3.21 NAND to a root shell on UART2. It reproduces the module behaviour
without touching the camera:

| Test | Result |
|---|---|
| A6300/A6500 drivers on the stock A6000 UPM | load, `echo 3/4` → the same `Fail to get … from Darwin` |
| A6500 UPM with PCIe calls stubbed (`R_ARM_NONE`, `SHN_ABS`, `mov r0,#0`) | module loads, then the guest executes a **cold power-off** (`sub-micro off … cold`) |
| A6300 UPM with the same PCIe stubs | module loads, then the guest **powers off** the same way |

The emulator does not model the OZ8072/charger or the Darwin USB-power protocol, so it cannot
show a positive power-path result. It is still a faithful, safe bench for the module/ABI
question: the negative results match the body, and no camera is put at risk.

## 6. Why the modules do not port

- The missing state is in **UPM**: the A6000 UPM has only the charger-capability values
  (`PS_USB_POWER_SUPPLY_*`), not the `PS_BATT_SUPPLY_*` / `k_upm_is_usb_power_supply` state
  machine that says “the system is running from USB”.
- The A6300/A6500 UPMs are tied to their own DMM/Darwin and power topology. Even after the
  PCIe calls are stubbed they power the A6000 off; they are not a drop-in.
- The A6000 Darwin 0.78 already has the BC/Apple/Sony charger detection, so a Darwin patch
  is not the first thing to try.
- A6400/A6600 are CXD90045 (signed/different), not a source for these modules.
- This is why `insmod`, a vermagic patch and a PCIe stub do not work. The runtime order in
  §4.4 sidesteps the missing layers without flashing; porting the UPM/Darwin state machine
  would still be needed for an automatic, permanent mode or to disconnect USB data like
  A6300. That port is **not implemented**.

## 7. Reproducing the tests

### On the camera

```
# root shell (OpenMemories-Tweak telnet), modules already in /android/data
insmod /android/data/usb_darwin_a6500.ko      # vermagic patched for the A6000
insmod /android/data/usb_buspwr_a6500.ko
echo 2 > /proc/udm/usb_portMonitor
echo 3 > /proc/udm/usb_darwin
echo 4 > /proc/udm/usb_darwin
dmesg
```

Expected on the A6000: the two `Fail to get … from Darwin` lines. Do **not** run
`echo d`/`echo 3` on `usb_buspwr` unless you are ready to power-cycle the body.

### Emulator

`run.sh`, `provision/` and `tools/a6kshell.py` come from the external `a6000-qemu` tree.
The machine needs the unpacked 3.21 updater, a provisioned NAND and a stage-1 loader:

```bash
A6K_FW=<unpacked-3.21> \
A6K_NAND=<a6000.nand> \
A6K_SHELL=46310 \
./run.sh -display none
python3 tools/a6kshell.py --port 46310 run 'uname -a'
python3 tools/a6kshell.py --port 46310 push upm_a6500_stub.ko
```

The NAND is opened with `nand-snapshot=on`; guest writes are discarded.

## 8. What to do instead

For streaming the camera can run from USB **without flashing** with the order in §4.4
(`0x02 0x0a 0x00`, non-charging, limit 1500 mA); the helper in §4.5 re-applies it at boot
and suppresses the A6000 USB mode screen on hot-plug. The current tested recipe is: boot
without USB, wait for Wi-Fi/helper, then plug USB (§4.5); boot with USB already connected
still needs an early-boot hook (the body is awaiting SWD recovery after the WBI incident,
§4.5). A **dummy NP-FW50** (Sony AC-PW20 or a USB-C PD
dummy) avoids the USB stack and the mode screen entirely. A charger also adds Wi-Fi
latency (15 → 137 ms average ping in one measurement).

For a permanent USB Power Supply mode or a data-disconnected screen like A6300, the next
useful step is a port study of `libBusPower.so` / `libUsbChargingApp.so` and the
A6500/A6300 UPM USB-supply state machine into the A6000, tested in the emulator first.
Do not flash a Darwin image or replace `upm.ko` on a working body without a recovery plan.

## 9. Versions and files

| Item | A6000 3.21 | A6300 2.01 | A6500 1.06 |
|---|---|---|---|
| Darwin | `DWN_VER0.78`, 157 276 B | `DWN_VER0.71`, 181 040 B | `DWN_VER0.83`, 185 892 B |
| `upm.ko` | 125 096 B | 154 288 B | 131 968 B |
| `usb_darwin.ko` | absent | 28 568 B, 0.9.0.0 | 28 568 B, different build |
| `usb_buspwr.ko` | absent | 13 584 B, 1.0.3 | 13 584 B, different build |
| `libUsbChargingApp.so` | absent | 37 572 B | 37 572 B |

The A6300 and A6500 driver files have the same sizes but different hashes; the A6500
`vermagic` is `3.0.27_nl-rt106+`, the A6000/A6300 are `3.0.27_nl-rt106` `[S]`.

## 10. Sources

- Service manual sheet map and USB power/selector wiring: [16](16-service-manual.md).
- A6000 QEMU machine and its limits: [17](17-emulator-and-isp.md).
- The LAN app that exposed the problem: [20](20-lan-control-app.md).
- Firmware: Sony ILCE-6000 3.21, ILCE-6300 2.01, ILCE-6500 1.06; unpacked with
  `fwtool.py`; A6500 installer extracted with Wine and the `.dat` decrypted as CXD90014.

## 11. Deferred: "USB Power Supply" menu item on the A6000 (2026-12-17)

**Status: DEFERRED; no firmware changes.** Findings and decisions recorded so the
analysis does not have to be repeated.

**User decisions:**
- a **separate "USB Power Supply" (On/Off) row on the Setup page, next to "USB
  Connection"** (A6300-style), not an option inside the "USB Connection" submenu;
- **Off = ordinary USB mode**: do not force USB power and restore normal USB behaviour
  (MTP / Mass Storage screen/function);
- switching may require **turning the camera off and on again**.

**Static findings (A6000 3.21):**
- **Menu config selection:** `viewUnified2.so` around `0x1641b4` reads Backup
  `0x01070316`, subtracts 1 and picks one of the roots; for `0x1d` (from the available
  `Backup.bin`) the root is `0x4c5f60`. Its Setup section is `0x4c5074`, the USB page is
  object `0x4c4990`, children array `0x4a34f8` (5 entries: `SetupUSBConnection`,
  `SetupUSBLunSetting`, `SetupLanguage`, `ClockDateTimeSetup`, `ClockAreaSetting`) —
  **no `USBSupply`**.
- **Node already present in `CautionConfig.so`:** `cmnViewSettingNodeRootUSBSupply` with
  `USBSupplyOn` / `USBSupplyOff` children (order On, Off), ProcessId **`0x8c`**; strings
  `0xef8c` "USB Power Supply", `0xefff`, `0xe153`/`0xe109` On/Off, `0xef43`/`0xf00c`
  already exist in **all 33 `string_*.uxc` languages** (excluding `_guide`) — no string
  edits needed.
- **ProcessId `0x8c` descriptor:** table `D` @ `0x4457d4` → `0x4b5df0`; model `@M084`,
  write event `2`, key `0x100`, option values On=1 / Off=0; read id `0`, key `0x100`.
- **Missing on the A6000:** UI has no `CmnViewModelWrpUsbPowerSupplyType` or
  `PROCDATA_VALUE_USBSUPPLY`; no UPM `PS_BATT_SUPPLY_*` / `k_upm_is_usb_power_supply`
  and no `usb_darwin.ko` / `usb_buspwr.ko` / `libBusPower.so`. Stock `ModelUsbPower` in
  `libObj.so` exists, but there is no evidence that choosing On/Off sends
  `USB_CHG_IC_SET`; the menu node alone is not enough.
- **Current 3.23:** 5 kernel words suppress USB events (in `nflasha3` and WBI
  `nflasha5`), cold/warm hooks launch a helper sending `USB_CHG_IC_SET`
  (`0x02 0x0a 0x00`).
- **Considered "Off while keeping USB power":** it does not remove the main problem
  (the 5 stock kernel words still have to be restored conditionally across boot/WBI)
  and risks exceeding a PC USB port limit (forced 1500 mA limit with MTP/Mass Storage).
  Therefore Off must **not send `USB_CHG_IC_SET`** and leave USB stock.

**Plan for later:**
1. `viewUnified2.so`: insert `cmnViewSettingNodeRootUSBSupply` into the active page
   array `0x4a34f8` (5→6) using `add_menu_entry.py` (new RW `PT_LOAD`, extended
   `.rel.dyn` + `R_ARM_ABS32`, repoint constructor literal/count for page `0x4c4990`);
   no `.uxc` or `CautionConfig.so` changes.
2. Persist the On/Off state (file on `nflasha10`/`/tmp` or Backup/NVRAM field) and read
   it in both the cold-boot hook and WBI warm-resume path; handle showing the selected
   value in the menu (stock `@M084` read may not work on the A6000).
3. Boot logic:
   - **On:** current 5 patched kernel words + `USB_CHG_IC_SET` (`0x02 0x0a 0x00`);
   - **Off:** do not send `USB_CHG_IC_SET` and conditionally restore the 5 stock kernel
     words (e.g. via `/dev/mem` in the helper, as in the method verified in §4.5, or
     another early mechanism) so VBUS/CID events and MTP/Mass Storage return. Must test
     a cable already connected at boot (whether restoring the words generates an event
     or detection must be forced).
4. After approval: rebuild `/usr` (`nflasha15`) + affected WBI pages (`nflasha5`),
   `part_image.sum`, bump the version (e.g. 3.24); offline tests first, then camera tests
   with a USB meter, MTP and SWD recovery ready.
