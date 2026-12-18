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
> WBI header restore (§4.5, `tools/recovery/README.md`). **2026-12-18:** the A6000 now has
> a persistent **Setup → USB Power Active (On/Off)** item in custom firmware **3.35**
> (conditional kernel gate + early init hook + synced Backup state; §12) `[HW]`.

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

**Conflict with firmware 3.35 Off [HW].** If `com.rafal.tweakboot` remains enabled it
re-applies the old 5 kernel words and sends `USB_CHG_IC_SET` after boot even when the
3.35 menu says **USB Power Active = Off** (verified: old words appeared in live RAM and
`/tmp/usbpatch.log` kept growing). Disable it for 3.35 by writing `0` to
`/data/local/tmp/tweakboot_enabled` (NAND nflasha17 `/local/tmp/tweakboot_enabled`);
after that SWD showed the old patch words absent and Off/MTP worked.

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
and suppresses the A6000 USB mode screen on hot-plug. The no-flash recipe is: boot
without USB, wait for Wi-Fi/helper, then plug USB (§4.5). For boot with the cable already
connected — and a persistent On/Off choice — use custom firmware **3.35** (§12), which
sets a conditional kernel gate before the USB modules load and sends `USB_CHG_IC_SET`
from an early hook. A **dummy NP-FW50** (Sony AC-PW20 or a USB-C PD dummy) avoids the USB
stack and the mode screen entirely. A charger also adds Wi-Fi latency (15 → 137 ms
average ping in one measurement).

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

## 11. Deferred design notes: "USB Power Supply" menu item (2026-12-17)

**Status: SUPERSEDED by §12 — implemented and verified in firmware 3.35 (2026-12-18).**
This section is kept as the design/findings record from 2026-12-17; the implementation
uses the name “USB Power Active”, Backup property `0x010701d0` and a conditional kernel
gate instead of runtime word restore.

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

## 12. Implemented: persistent “USB Power Active” menu item in firmware 3.35 (2026-12-18)

**Status: implemented and verified on the camera (ILCE-6000, 3.21 → 3.35).**

The Setup item **USB Power Active** (On/Off) is wired to Backup property `0x010701d0`
(raw values `[0, 1]` = `[On, Off]`, default `0` = On, attr `0x00`). The strings in all
33 `string_*.uxc` languages were patched to “USB Power Active” and the
`viewUnified2.so` descriptor `D[0x8c]` is a backup-only two-option descriptor. Model
name stays `ILCE-6000`.

### 12.1 Firmware pieces (3.35)

- **No WBI snapshot**: the package omits `nflasha5` and its `part_image.sum` line so the
  updater invalidates WBI and cold-boots `nflasha3`/`nflasha7`. `nflasha15` is the fixed
  menu image (`811bad41…`). `nflasha10` (`/tmp`) is written separately.
- **`nflasha3` kernel**: instead of 5 runtime-restored text words, USB suppression is
  gated by one RAM byte at VA `0x40333ff0` / PA `0x80333ff0` (flash default `0`):
  - `1` (On): suppress USB-screen events;
  - `0` (Off): execute the original stock paths.
  Three small code caves live in the unused zero gap between `_etext` and `_sinittext`
  (`0x40333100`, `0x40333200`, `0x40333300`). Branches from:
  - `0x401da4a8` — `usb_event_add_queue` prologue (`sub fp, ip, #4`); flag=1 returns 0
    immediately, flag=0 jumps back to stock `0x401da4ac`;
  - `0x401dac04` — `event_vbus_exec` callback (`blx r3`); gate checks flag then calls
    callback and resumes at `0x401dac08`;
  - `0x401daa40` — `event_cid_exec` callback; same gate returning at `0x401daa44`.
  `0x401dac88` (`bl usb_event_add_queue`) stays stock. This avoids runtime `/dev/mem`
  kernel-text restore: in the earlier 3.34 Off test the stock words were not observed in
  live RAM, but that test was confounded by the Tweak helper re-patching the same old
  words (and cross-core instruction-cache coherency is an additional risk). A data flag
  avoids both; `/dev/mem` writes to the flag page were observed immediately via SWD.
- **Init pre-driver hook**: both the initrd `nflasha3` `/sbin/init` and `nflasha7`
  `/sbin/init` have `PATH=/tmp:/…` and a patched `check_oreore2` (`0x9408` → Thumb cave
  `0x9dac`) that runs `system("/tmp/usbflag.elf")` after `/setting`, `/tmp` and `/usr`
  are mounted and **before** the USB modules (`usb_portMonitor`, `usbg_sen`, …) load.
  `/tmp/usbflag.elf` parses `/setting/Backup.bin` property `0x010701d0` and writes the
  flag byte via `/dev/mem`; log: `/tmp/usbflag.log`.
- **`/tmp` (`nflasha10`) helpers**:
  - `/tmp/im.elf` — static early wrapper (runs via `bootin` PATH before real
    `/usr/bin/im.elf`): reads the property, sets the flag (fallback), forks the sync
    daemon, forks `/tmp/usbpower.elf` only when On, then `execve("/usr/bin/im.elf")`;
  - `/tmp/usbpower.elf` — On only: runs `/tmp/adjseq.elf` + `/usr/bin/adjstctl.elf`
    (`USB_CHG_IC_SET 0xd20 0xa0 b:0x02 b:0x0a b:0x00 …`) in up to 60 attempts, 2 s apart.
    At this early stage attempt 1 exits 255 (`wait4` raw 65280), attempt 2 returns 0;
    log `/tmp/usbpower_335.log`;
  - `/tmp/usbsync.sh` — always running background shell daemon: polls
    `/usr/bin/bk.elf r 0x010701d0` once per second and on change calls
    `/usr/bin/bk.elf s` (`Backup_sync_all` → `/setting/Backup.bin`). Needed because the
    menu writes only Backup RAM; without sync a power cycle reverted to On
    (`/tmp/usbsync.log`).
  - `/tmp/usbflag.elf` — pre-driver flag setter.
- **Legacy Tweak Boot helper**: if `com.rafal.tweakboot` is installed in Android data,
  its `BootReceiver` patches the old 5 kernel words and sends `USB_CHG_IC_SET` at boot,
  which cancels Off mode. It must be disabled by writing `0` to
  `/local/tmp/tweakboot_enabled` on nflasha17 (Android `/data/local/tmp/tweakboot_enabled`).
  On this camera it was set to `0` and verified (`usbpatch.log` stopped growing; SWD no
  longer showed the old 5 words).

### 12.2 Verified on hardware

**On:** menu On persisted after restart (sync helper). SWD read flag `0x80333ff0=1`;
runtime words at `0x801da4a8=ea056314`, `0x801dac04=ea05617d`, `0x801daa40=ea05622e`,
`0x801dac88=ebfffe04`, `0x801da4a0=e1a0c00d`, `0x801da4a4=e92dd830` (old 5-word patches
absent with Tweak disabled). Screen remains normal UI with USB connected (no USB/MTP
screen); removing the NP-FW50 dummy battery while ON kept the camera running from USB.
`/tmp/usbpower_335.log`: `attempt=1 adjseq=65280 adjst=65280`, `attempt=2 adjseq=0 adjst=0`.

**Off:** changed in menu, waited 5 s for sync, clean restart. Menu reads **Off** after
restart; SWD flag `0x80333ff0=0`, branches/caves intact (stock paths active). Camera
shows USB/MTP screen; `lsusb` enumerates `054c:08b7 ILCE-6000 (MTP mode)` (also survived
hotplug/replug); `pmca-console info` returned Model `ILCE-6000`, product code
`0032826830`, firmware version `3.35`, lens detected. No `usbpower.elf` is forked in
Off (no `USB_CHG_IC_SET`), and SWD confirmed the conditional flag `0` with the old 5-word
patch absent once Tweak Boot was disabled.

### 12.3 Flashing/recovery notes from the 3.35 bring-up

- `nflasha10` updated first via SWD BootMode3 (`r48_direct3.cfg`) + updater shell; write
  `dd` 5 MiB image and verify md5. BootMode3 needs USB disconnected during the battery
  cycle and then connected; the camera can wait in BootMode3 (USB disconnected prevented
  the CPU from powering down when the dummy battery was pulled).
- On the host, unbind kernel `usb-storage` (`echo 1-2:1.0 > /sys/bus/usb/drivers/usb-storage/unbind`)
  before `pmca-console firmware -f`; otherwise the `sd` probe collides with PMCA MSC
  traffic (symptom: `USB disconnect` at ~15% or hung `CMD_INIT`). The successful flash log
  reached `Updating from version 3.34 to 3.35` → `100% Done`.
- After flashing, let the camera boot cold (no WBI); first boot with the Tweak helper
  still enabled showed old words via Tweak; after disabling it, On/Off were verified as
  above. A clean camera shutdown takes a few seconds; wait for the screen to go dark
  before re-powering.

### 12.4 Artifacts (outside repo)

All under `/home/rafal/sony-cfw/3.35-menu/`:

| File | Size | SHA-256 |
|---|---:|---|
| `A6000-CFW-3.35-full.zip` (complete release bundle) | 159 160 302 | `785de34e5760b0d1c1e26d9be9b7dad5657b9f442260de864d9e2204f775a09c` |
| `out/firmware_packed.dat` | 171 165 848 | `07f87acc153ae9a30822c782dbbc976644f87068e515587c31ccc16f00b56981` |
| `nflasha3.new` | 11 489 280 | `9feaafe6104de16424f746ecd6438621e2ff2948757d1f1db9ec9bb41d34c24e` |
| `nflasha7.new` | 3 324 928 | `8af6648ac2516feea411c5ff0c868786951318de6646d5bda2785ca60f35a40e` |
| `nflasha15` (in tar) | 84 677 120 | `811bad41dbbdbdb95a3c9befb3fe6097ac71419c1a8ec8abbb40ad916bb43754` |
| `nflasha10-3.35.img` / `.clean` (release image: `im.elf`, `usbpower.elf`, `usbflag.elf`, `usbsync.sh`, `adjseq.elf`) | 5 242 880 | `059ec0a19ae4b6bf1ec276ae58eaf8ebc22e828b715e07bb00fd132623deb914` |
| `nflasha10.335.img` (full working image written on camera) | 5 242 880 | `39acc77c3744e81fde6c84dd83966b47b3d6d8998bb2c46e97348c266224a3c0` |

GitHub release: <https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.35>
(`A6000-CFW-3.35-full.zip`, `firmware_packed.dat`, `nflasha10-3.35.img`,
`SHA256SUMS-3.35.txt`; the zip contains the `.dat`, the helper image, README and
checksums).

Helper hashes: `early_usb_hook.elf` `ee08a1aa925b6c65d72599aec355d453bb4239b24f0c28c1f3beccac2820d6ff`;
`usbpower.elf` `9b4ba13a599bbb6d89e849abd797e028697e4553d88c9fb84c031c1a71e7eb9f`;
`usbflag.elf` `7d82fb6041515a95e84aac46d814287265437aa7a788f3b5d6cd83cbcc447e9b`;
`usbsync.sh` `194c86bc1df0c44da741100f2613f6c686f0f725ccc37d3b76112f110f23cab0`.
Build script and sources (local, not in repo): `/home/rafal/sony-cfw/3.35-menu/`
(`build_335.py`, `early_usb_hook.c`, `usbpower.c`, `usbflag.c`, `usbsync.sh`).
