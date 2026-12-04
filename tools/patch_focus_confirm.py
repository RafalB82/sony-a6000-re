#!/usr/bin/env python3
"""Patch the A6000 3.21 ``libObj.so`` to report a lens as AF-capable.

This is an experiment, not a supported firmware mod.  It only changes the
camera application's view of the lens; it does not add a focus motor.  The
intended effect is to let the existing contrast-AF path run with a manual lens
and confirm focus when the user turns the focusing ring.

The patched sites were found in the 3.21 ``libObj.so``:

* ``0xae15b2`` - ``CamMgr`` reads the ``uc_AF_Impossible`` field of the
  ``NID_LENS_AF_POSSIBLE`` notification.  Force it to 1 ("possible").
* ``0x9afbee`` - ``uc_AF_C_Support`` in ``NID_LENS_INFORMATION``.
* ``0x9afcee`` - ``uc_ContrastAF_Support`` in ``NID_LENS_INFORMATION``.
* ``0x9afd5c`` - ``uc_PhaseShiftSupport`` in ``NID_LENS_INFORMATION``.

The default ``full`` set patches all four.  ``minimal`` patches only
``uc_AF_Impossible`` and ``uc_ContrastAF_Support`` (the smallest change that
can plausibly enable contrast-AF confirmation).

The tool never writes the input file.  By default it only verifies the known
3.21 image and the original bytes; use ``--out`` to write a patched copy.

Example::

    python3 tools/patch_focus_confirm.py /path/to/libObj.so --check
    python3 tools/patch_focus_confirm.py /path/to/libObj.so \\
        --out /tmp/libObj.patched.so

The patched file is still Sony firmware.  It is not part of this repository;
keep it out of Git and do not redistribute it.
"""

from __future__ import annotations

import argparse
import hashlib
import shutil
import struct
import sys
from dataclasses import dataclass
from pathlib import Path


# Sony ILCE-6000 firmware 3.21, nflasha15, lib/libObj.so
EXPECTED_SHA256 = "8e8a937aed23c2783e7bbee8a4afa2fb4bcd897606f190b17dccadd207d05b6a"
EXPECTED_SIZE = 17_436_172


@dataclass(frozen=True)
class Patch:
    key: str
    vaddr: int
    original: bytes
    replacement: bytes
    description: str


# The virtual addresses are file offsets in this ELF: .text has sh_addr ==
# sh_offset == 0xe2b70.  The script resolves them through the section table
# instead of relying on that coincidence.
PATCHES: tuple[Patch, ...] = (
    Patch(
        "af_possible",
        0xAE15B2,
        b"\x6b\x7a",  # ldrb r3, [r5, #9]
        b"\x01\x23",  # movs r3, #1
        "NID_LENS_AF_POSSIBLE: uc_AF_Impossible -> possible",
    ),
    Patch(
        "lens_info",
        0x9AFB5A,
        b"\x03\x7a",  # ldrb r3, [r4, #8]
        b"\x01\x23",  # movs r3, #1
        "NID_LENS_INFORMATION: uc_LensInfo -> 1",
    ),
    Patch(
        "af_c",
        0x9AFBEE,
        b"\x63\x7a",  # ldrb r3, [r4, #9]
        b"\x01\x23",  # movs r3, #1
        "NID_LENS_INFORMATION: uc_AF_C_Support -> supported",
    ),
    Patch(
        "contrast",
        0x9AFCEE,
        b"\xe3\x7a",  # ldrb r3, [r4, #11]
        b"\x01\x23",  # movs r3, #1
        "NID_LENS_INFORMATION: uc_ContrastAF_Support -> supported",
    ),
    Patch(
        "phase",
        0x9AFD5C,
        b"\x23\x7b",  # ldrb r3, [r4, #12]
        b"\x01\x23",  # movs r3, #1
        "NID_LENS_INFORMATION: uc_PhaseShiftSupport -> supported",
    ),
)

SETS = {
    "minimal": ("af_possible", "contrast"),
    "full": tuple(p.key for p in PATCHES),
}


class PatchError(RuntimeError):
    pass


def elf_section_for_vaddr(blob: bytes, vaddr: int) -> tuple[int, str]:
    """Return (file_offset, section_name) for an ELF32 little-endian address."""
    if blob[:4] != b"\x7fELF":
        raise PatchError("not an ELF file")
    if blob[4] != 1 or blob[5] != 1:
        raise PatchError("expected a 32-bit little-endian ELF")
    if struct.unpack_from("<H", blob, 18)[0] != 40:
        raise PatchError("expected an ARM ELF (e_machine != 40)")

    e_shoff = struct.unpack_from("<I", blob, 0x20)[0]
    e_shentsize = struct.unpack_from("<H", blob, 0x2E)[0]
    e_shnum = struct.unpack_from("<H", blob, 0x30)[0]
    e_shstrndx = struct.unpack_from("<H", blob, 0x32)[0]
    if e_shentsize != 40 or e_shnum == 0:
        raise PatchError("unexpected section table")

    def header(index: int) -> tuple[int, int, int, int, int, int]:
        off = e_shoff + index * e_shentsize
        if off + 40 > len(blob):
            raise PatchError("section table is truncated")
        return struct.unpack_from("<IIIIII", blob, off)

    _, _, _, shstr_addr, shstr_off, shstr_size = header(e_shstrndx)
    del shstr_addr
    shstr = blob[shstr_off:shstr_off + shstr_size]

    for i in range(e_shnum):
        name_off, sh_type, _, sh_addr, sh_offset, sh_size = header(i)
        if sh_type == 8:  # SHT_NOBITS
            continue
        if not (sh_addr <= vaddr < sh_addr + sh_size):
            continue
        end = shstr.find(b"\0", name_off)
        name = shstr[name_off:end].decode("ascii", "replace")
        return sh_offset + (vaddr - sh_addr), name

    raise PatchError(f"0x{vaddr:08x} is not in a loadable section")


def sha256(blob: bytes) -> str:
    return hashlib.sha256(blob).hexdigest()


def select_patches(name: str) -> list[Patch]:
    keys = SETS[name]
    return [p for p in PATCHES if p.key in keys]


def check(
    blob: bytes,
    patches: list[Patch],
    *,
    allow_other_sha: bool,
) -> list[tuple[Patch, int, str]]:
    actual_sha = sha256(blob)
    if not allow_other_sha and actual_sha != EXPECTED_SHA256:
        raise PatchError(
            "unexpected libObj.so SHA-256:\n"
            f"  expected {EXPECTED_SHA256}\n"
            f"  actual   {actual_sha}\n"
            "Use --allow-other-sha only for a known different 3.21 extraction."
        )
    if len(blob) != EXPECTED_SIZE:
        print(
            f"warning: size is {len(blob)} bytes, expected {EXPECTED_SIZE}",
            file=sys.stderr,
        )

    resolved: list[tuple[Patch, int, str]] = []
    for patch in patches:
        file_offset, section = elf_section_for_vaddr(blob, patch.vaddr)
        have = blob[file_offset:file_offset + len(patch.original)]
        if have != patch.original:
            raise PatchError(
                f"{patch.key}: bytes at 0x{patch.vaddr:08x} ({section}) are "
                f"{have.hex(' ')}, expected {patch.original.hex(' ')}"
            )
        resolved.append((patch, file_offset, section))
    return resolved


def apply(blob: bytearray, resolved: list[tuple[Patch, int, str]]) -> None:
    for patch, file_offset, _ in resolved:
        blob[file_offset:file_offset + len(patch.replacement)] = patch.replacement


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Patch A6000 3.21 libObj.so for lens-free focus confirmation."
    )
    parser.add_argument("libobj", type=Path, help="path to the 3.21 lib/libObj.so")
    parser.add_argument(
        "--set",
        choices=sorted(SETS),
        default="full",
        help="patch set (default: full)",
    )
    parser.add_argument(
        "--out",
        type=Path,
        help="write the patched image here; without it the tool only checks",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="only verify the image and the original bytes (default)",
    )
    parser.add_argument(
        "--allow-other-sha",
        action="store_true",
        help="skip the known 3.21 SHA-256 check (original bytes are still checked)",
    )
    parser.add_argument(
        "--force",
        action="store_true",
        help="overwrite --out if it exists",
    )
    args = parser.parse_args(argv)
    if args.check and args.out is not None:
        parser.error("--check and --out are mutually exclusive")

    try:
        blob = args.libobj.read_bytes()
    except OSError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2

    try:
        patches = select_patches(args.set)
        resolved = check(blob, patches, allow_other_sha=args.allow_other_sha)
    except PatchError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    print(f"input:  {args.libobj}")
    print(f"sha256: {sha256(blob)}")
    print(f"set:    {args.set} ({len(patches)} patch(es))")
    for patch, file_offset, section in resolved:
        print(
            f"  0x{patch.vaddr:08x} -> file 0x{file_offset:08x} "
            f"({section}): {patch.original.hex(' ')} -> "
            f"{patch.replacement.hex(' ')}  {patch.description}"
        )

    if args.out is None:
        print("check only; pass --out to write a patched copy")
        return 0

    if args.out.resolve() == args.libobj.resolve():
        print("error: --out must not be the input file", file=sys.stderr)
        return 1
    if args.out.exists() and not args.force:
        print(f"error: {args.out} exists; use --force", file=sys.stderr)
        return 1

    patched = bytearray(blob)
    apply(patched, resolved)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_bytes(patched)
    shutil.copymode(args.libobj, args.out)
    print(f"wrote:  {args.out}")
    print(f"sha256: {sha256(patched)}")
    print(
        "note: this only forces the camera application's AF-capability state; "
        "it does not add a lens motor. Test in the emulator first."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
