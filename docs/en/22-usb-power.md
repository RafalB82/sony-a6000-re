# 22 — USB Power Supply: the A6300/A6500 feature that does not port

[20](20-lan-control-app.md) leaves the camera on a USB charger while it runs. The A6000
refuses to use that power: the port enumerates (Mass Storage, MTP, or *Check the connected
device*) and the body keeps draining the battery. The A6300 and A6500 have a menu item that
solves it — **Setup → USB Power Supply** — and this document records what it takes, what was
tried, and why the sibling modules do not simply port.

Measured on an A6000 3.21, an A6300 2.01 and an A6500 1.06, plus the `sony-a6000` QEMU
machine. `[HW]` = physical camera, `[E]` = emulator, `[S]` = files.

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

## 6. Why it does not port

- The missing state is in **UPM**: the A6000 UPM has only the charger-capability values
  (`PS_USB_POWER_SUPPLY_*`), not the `PS_BATT_SUPPLY_*` / `k_upm_is_usb_power_supply` state
  machine that says “the system is running from USB”.
- The A6300/A6500 UPMs are tied to their own DMM/Darwin and power topology. Even after the
  PCIe calls are stubbed they power the A6000 off; they are not a drop-in.
- The A6000 Darwin 0.78 already has the BC/Apple/Sony charger detection, so a Darwin patch
  is not the first thing to try.
- A6400/A6600 are CXD90045 (signed/different), not a source for these modules.
- A real fix means porting the USB-supply state machine into the A6000 UPM (or equivalent
  Darwin-level work), not `insmod`, not a vermagic patch, not a PCIe stub. It is a
  firmware project with a high risk of hangs; it is **not implemented**.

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

Use a **dummy NP-FW50** (Sony AC-PW20 or a USB-C PD dummy). It is the only reliable way to
run the camera while streaming, and it avoids the USB stack, the enumeration and the
additional Wi-Fi latency seen when a charger is connected (15 → 137 ms average ping in one
measurement).

If the software route is pursued, the next useful step is a read-only port study of the
A6500/A6300 UPM USB-supply state machine into the A6000 UPM, tested in the emulator first.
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
