#!/usr/bin/env python3
"""Verify the five A6000 3.21 kernel USB-screen patch sites offline.

The unpacked Sony 3.21 vmlinux.bin is loaded at physical 0x80038000 and linked
at virtual 0x40038000:

    physical = virtual + 0x40000000
    file_offset = virtual - 0x40038000

(Do not confuse this with the Loader/RAM virtual-to-physical rule
physical = virtual + 0x40000000, which is the same; the file offset is not
``physical - 0x80000000`` because the kernel image starts at 0x80038000.)

The script checks the stock instruction words at the five documented patch
sites and, optionally, compares them with live values read over SWD by
``swd_kernel_sites.cfg``.
"""
import argparse
import hashlib
import re
import sys
from pathlib import Path

STOCK_SHA256 = "1ad249a2f231785e8d036fb8be2bbb90ca7bcbb00fd24f4a87647a92acd55053"
KERNEL_LOAD_VA = 0x40038000
PHYS_DELTA = 0x40000000

# (virtual, stock_word, patch_word, description)
SITES = [
    (0x401DAC88, 0xEBFFFE04, 0xE1A00000, "event_vbus_exec: bl usb_event_add_queue -> nop"),
    (0x401DAC04, 0xE12FFF33, 0xE1A00000, "event_vbus_exec: blx r3 callback -> nop"),
    (0x401DAA40, 0xE12FFF33, 0xE1A00000, "event_cid_exec: blx r3 callback -> nop"),
    (0x401DA4A0, 0xE1A0C00D, 0xE3A00000, "usb_event_add_queue: mov ip,sp -> mov r0,#0"),
    (0x401DA4A4, 0xE92DD830, 0xE12FFF1E, "usb_event_add_queue: push {..} -> bx lr"),
]


def read_word(data: bytes, offset: int) -> int:
    return int.from_bytes(data[offset:offset + 4], "little")


def parse_swd_log(path: Path):
    found = {}
    pat = re.compile(r"SWD_SITE\s+0x([0-9a-fA-F]+)\s+0x([0-9a-fA-F]+)")
    for line in path.read_text(errors="replace").splitlines():
        m = pat.search(line)
        if m:
            found[int(m.group(1), 16)] = int(m.group(2), 16)
    return found


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--vmlinux", required=True, type=Path,
                    help="unpacked firmware .../nflasha3_unpacked_unpacked/vmlinux.bin")
    ap.add_argument("--swd-log", type=Path, default=None,
                    help="optional log from tools/recovery/swd_kernel_sites.cfg")
    args = ap.parse_args()

    data = args.vmlinux.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    print(f"vmlinux: {args.vmlinux}")
    print(f"size:    {len(data)} bytes (0x{len(data):x})")
    print(f"sha256:  {digest}")
    if digest != STOCK_SHA256:
        print(f"WARNING: sha256 differs from known 3.21 ({STOCK_SHA256})", file=sys.stderr)
    else:
        print("sha256 matches known A6000 3.21 vmlinux.bin")

    live = parse_swd_log(args.swd_log) if args.swd_log else {}
    if args.swd_log:
        print(f"swd log: {args.swd_log} ({len(live)}/5 sites read)")

    bad = 0
    for va, stock, patch, desc in SITES:
        phys = va + PHYS_DELTA
        off = va - KERNEL_LOAD_VA
        if off < 0 or off + 4 > len(data):
            print(f"\n0x{va:08x}: OFFSET OUT OF RANGE (off=0x{off:x})")
            bad += 1
            continue
        word = read_word(data, off)
        file_status = "STOCK" if word == stock else "UNEXPECTED"
        if word != stock:
            bad += 1
        print(f"\nVA 0x{va:08x}  PA 0x{phys:08x}  file 0x{off:x}")
        print(f"  {desc}")
        print(f"  file word:  0x{word:08x} [{file_status}]  stock=0x{stock:08x} patch=0x{patch:08x}")
        if args.swd_log:
            if phys in live:
                lw = live[phys]
                if lw == stock:
                    st = "STOCK"
                elif lw == patch:
                    st = "PATCHED"
                else:
                    st = "OTHER"
                    bad += 1
                print(f"  live word:  0x{lw:08x} [{st}]")
            else:
                print("  live word:  (missing in SWD log)")
                bad += 1

    if args.swd_log:
        missing = [va + PHYS_DELTA for va, *_ in SITES if va + PHYS_DELTA not in live]
        if missing:
            print("\nMissing SWD sites: " + ", ".join(f"0x{x:08x}" for x in missing))
    return 0 if bad == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
