# Etap 0 — checklista operacyjna (SWD: odczyt jądra, test zapisu RAM, backup)

Stan wyjściowy: A6000 z 3.21 po odzysku z 2026-12-16, SWD wyprowadzone
(`R4911` SWCLK / `R4912` SWDIO / GND, RP2040-Zero `debugprobe_on_pico` v2.3.1),
OpenOCD 0.12.0 na zimaboardzie. **Nic tutaj nie zapisuje NAND.**

Zasady w trakcie całego etapu:

- Bateria naładowana, aparat nie może się wyłączyć w trakcie odczytu.
- Nie ruszamy: `loader_sum`, `darwin_sum`, `partconf`, `nflasha1`, nagłówka WBI.
- Nie używamy `push`, `dd` ani żadnego zapisu w `updatershell` — tylko odczyt.
- Jeśli skrypt OpenOCD nie dojdzie do `FIN`, wyłącz/włącz aparat (OFF ~5 s, ON);
  nie zostawiaj zatrzymanego CPU na stałe.
- Nie zabijaj `pmca-console` / nie rób `unbind` USB w trakcie sesji.

## 0.1 — kontrola offline (bez aparatu)

```bash
cd /home/rafal/sony-a6000-re

VMLINUX=/home/rafal/sony/fw-3.21/fw/firmware.tar_unpacked/0700_part_image/dev/nflasha3_unpacked_unpacked/vmlinux.bin
sha256sum "$VMLINUX"
# oczekiwane:
# 1ad249a2f231785e8d036fb8be2bbb90ca7bcbb00fd24f4a87647a92acd55053

python3 tools/recovery/check_kernel_sites.py --vmlinux "$VMLINUX"
```

Oczekiwane słowa **stockowe** w pięciu miejscach (jądro ładowane pod
PA `0x80038000`, VA `0x40038000`; `PA = VA + 0x40000000`,
`offset = VA - 0x40038000`):

| VA | PA | stock | patch (Stage 1) | rola |
|---|---|---|---|---|
| `0x401dac88` | `0x801dac88` | `0xebfffe04` | `0xe1a00000` | `bl usb_event_add_queue` w `event_vbus_exec` |
| `0x401dac04` | `0x801dac04` | `0xe12fff33` | `0xe1a00000` | `blx r3` callbacku w `event_vbus_exec` |
| `0x401daa40` | `0x801daa40` | `0xe12fff33` | `0xe1a00000` | `blx r3` callbacku w `event_cid_exec` |
| `0x401da4a0` | `0x801da4a0` | `0xe1a0c00d` | `0xe3a00000` | prolog `usb_event_add_queue` (`mov ip,sp`) |
| `0x401da4a4` | `0x801da4a4` | `0xe92dd830` | `0xe12fff1e` | prolog `usb_event_add_queue` (`push`) |

Skrypt musi zakończyć się kodem 0 i wypisać `file word ... [STOCK]` dla
wszystkich pięciu pozycji.

## 0.2 — odczyt żywego jądra przez SWD (tylko odczyt, bez halt)

Aparat: ON, wystartowany do UI (~15 s), może być bez kabla USB. Skrypt tylko
czyta pamięć przez AP0 i **nie zatrzymuje CPU**.

```bash
cd /home/rafal/sony-a6000-re
rm -f /tmp/swd_kernel_sites.log
LOGF=/tmp/swd_kernel_sites.log openocd -f tools/recovery/swd_kernel_sites.cfg
cat /tmp/swd_kernel_sites.log

python3 tools/recovery/check_kernel_sites.py \
  --vmlinux /home/rafal/sony/fw-3.21/fw/firmware.tar_unpacked/0700_part_image/dev/nflasha3_unpacked_unpacked/vmlinux.bin \
  --swd-log /tmp/swd_kernel_sites.log
```

Oczekiwane:

- w logu pięć linii `SWD_SITE 0x801... 0x...` i `FIN OK (read-only, CPU not halted)`;
- checker: wszystkie pięć pozycji `live word ... [STOCK]` i kod wyjścia 0;
- jeśli `live word` = `[PATCHED]` lub `[OTHER]` — **stop**, aparat nie jest
  w czystym stocku 3.21, nie przechodzić do Etapu 1.

## 0.3 — test zapisu RAM przez SWD (jeden słowo, z przywróceniem)

**Stan 2026-12-17 (zweryfikowane):** wariant zatrzymujący Loader3 na `chk updater`
(`0xc01f15c0`) **nie zadziałał na normalnie bootującym aparacie**: przy ważnym
WBI snapshot aparat dochodzi do Linuksa, zanim port SWD odpowie, więc
`bp 0xc01f0000` kończy się `PARADA: BP_TIMEOUT Loader3` (PC w jądrze). Skrypt
`swd_ram_probe.cfg` został zmieniony na wersję działającą na już uruchomionym
jądrze: zatrzymuje **tylko CPU0** (kilkadziesiąt ms), testuje zapis/odczyt/
przywrócenie jednego słowa `0x801dac88` (znane słowo tekstu jądra, stock
`0xebfffe04`) przez AP0 i wznawia CPU0. Nie dotyka NAND ani nie zostawia zmian.

Nie używaj `0x8ff00000` jako `SCRATCH`: ten adres leży w obszarze
`memrsv=0x1980000@0x8E680000` (czyli do `0x90000000`). Ograniczenia watchdog:
zatrzymanie **wszystkich czterech rdzeni** na zbyt długo (np. wolne operacje
OpenOCD/DPM) wyłącza aparat w tryb ładowania `054c:0994`; samo halt+resume
4 rdzeni to ~220 ms, a patch CPU0 z inwalidacją I-cache ~230–430 ms.
W `swd_ram_probe.cfg` zatrzymywany jest tylko CPU0 (~50–100 ms).

Instrukcja (aparat ON, wystartowany do UI, SWD podpięte):

```bash
cd /home/rafal/sony-a6000-re
rm -f /tmp/swd_ram_probe.log
LOGF=/tmp/swd_ram_probe.log openocd -f tools/recovery/swd_ram_probe.cfg
cat /tmp/swd_ram_probe.log
```

Oczekiwane w logu:

```text
scratch=0x801dac88 orig=0xebfffe04
write=0xa5c35a3c readback=0xa5c35a3c
restore=0xebfffe04 readback=0xebfffe04
resume dscr=0x02000002
FIN RAM RW OK (restored)
```

Po `FIN` aparat ma dalej działać normalnie (sprawdź UI / `lsusb`). Kontrola
końcowa: `swd_kernel_sites.cfg` + `check_kernel_sites.py --swd-log` → 5/5
`[STOCK]`. Jeśli log nie zawiera `FIN`: power cycle OFF→ON. Jeśli aparat nie
wstaje, wróć do procedury `tools/recovery/README.md` (SWD → updater).

**Nie** podawaj jako `SCRATCH` adresów z `memrsv` (`0x80000000`, `0x82d90000`,
`0x8e680000`, `0x8f708000`), `klog` (`0x834e0000`), `tmonitor` (`0x82000000`)
ani regionów `secgrp` (`0x90000000`+).

## 0.4 — backup read-only przez `updatershell` (osobna sesja)

Wykonaj dopiero po 0.2–0.3. To wejście w fabryczny updater przez SWD (jak w
`tools/recovery/README.md`), ale **bez żadnego zapisu NAND**. Updatershell
wgrywa tylko swoje body do RAM.

1. Aparat OFF. Wymuś BootMode 3:

```bash
cd /home/rafal/sony-a6000-re
rm -f /tmp/r48.log
LOGF=/tmp/r48.log openocd -f tools/recovery/r48_updater_swd.cfg
# poczekaj na: FIN: actualizador en marcha; sonda en reposo
```

2. Podłącz kabel USB aparatu do hosta (lub odłącz RP2040, jeśli jeden port):

```bash
lsusb | grep 054c
# oczekiwane: 054c:03e2 Sony Corp. Sony USB Device
```

3. Utwórz katalog backupu i uruchom updatershell:

```bash
mkdir -p /home/rafal/sony-backup/2026-12-17
sudo -n /home/rafal/pmca-venv/bin/python /home/rafal/Sony-PMCA-RE/pmca-console.py \
    updatershell -m ILCE-6000
```

4. W outer shell (`>`) zrób **tylko** odczyty (każda komenda zapisuje plik na
   hoście; jeśli plik istnieje, PMCA doda `-1`):

```text
pull /dev/nflasha0 /home/rafal/sony-backup/2026-12-17/nflasha0.img
pull /dev/nflasha1 /home/rafal/sony-backup/2026-12-17/nflasha1.img
pull /dev/nflasha2 /home/rafal/sony-backup/2026-12-17/nflasha2.img
pull /dev/nflasha3 /home/rafal/sony-backup/2026-12-17/nflasha3.img
pull /dev/nflasha5 /home/rafal/sony-backup/2026-12-17/nflasha5.img
pull /dev/nflasha7 /home/rafal/sony-backup/2026-12-17/nflasha7.img
pull /dev/nflasha15 /home/rafal/sony-backup/2026-12-17/nflasha15.img
pull /dev/nflasha16 /home/rafal/sony-backup/2026-12-17/nflasha16.img
```

Rozmiary do sprawdzenia (z `partinf.conf`):

| plik | rozmiar |
|---|---|
| `nflasha0.img` (bootloader) | 256 KiB |
| `nflasha1.img` (updater) | 6 MiB |
| `nflasha2.img` (`/setting`, Backup.bin) | 13 MiB |
| `nflasha3.img` (`/system`, zawiera `vmlinux.bin`, `initrd.img`, `av-cam.bin`) | 30 MiB |
| `nflasha5.img` (WBI) | 60 MiB |
| `nflasha7.img` (`/rootfs`) | 4 MiB |
| `nflasha15.img` (`/usr`, cramfs) | 100 MiB |
| `nflasha16.img` (`/android/system`) | 82,75 MiB |

Jeśli `pull /dev/nflashaX` zwróci błąd/rozmiar 0, nie próbuj obejść tego
zapisem przez `updatershell`; zamiast tego użyj root shella (OpenMemories-Tweak
telnet/adb) i `dd if=/dev/nflashaX` na hosta — albo odłóż pełny backup na
później i zrób tylko backup pierwszych 4 KiB `nflasha5` (already w repo:
`wbi_head4k_stock.bin`).

5. Wyjście i weryfikacja:

```text
exit
```

Po `Please press enter` naciśnij Enter; w outer shell wpisz `exit`, poczekaj na
`Done`. Potem OFF (~5 s), odłącz kabel USB, ON i sprawdź normalny boot:

```bash
lsusb | grep -i 054c
# oczekiwane: 054c:08b7 (MTP) lub normalny Mass Storage po podłączeniu;
# 054c:03e2 (updater) musi zniknąć
```

6. Na hoście policz sumy i porównaj pierwsze 4 KiB `nflasha5`:

```bash
cd /home/rafal/sony-backup/2026-12-17
ls -l
sha256sum *.img | tee SHA256SUMS
md5sum <(head -c 4096 nflasha5.img)
# oczekiwane: 8af74a6069f8f87d773cc6281a709be2
```

## 0.5 — definicja ukończenia Etapu 0

Stan na 2026-12-17: wszystkie punkty wykonane (0.4 backup przez `updatershell`,
pełny raw + wszystkie partycje + dane użytkownika; 0.3 zapis RAM przez SWD
zweryfikowany na `0x801dac88`).

- [x] `check_kernel_sites.py` na `vmlinux.bin`: SHA-256 = `1ad249a2…5053`, 5/5 `[STOCK]`.
- [x] `swd_kernel_sites.cfg`: 5/5 `SWD_SITE`, `FIN OK`, checker z `--swd-log` → 5/5 `[STOCK]`.
- [x] `swd_ram_probe.cfg`: `FIN RAM RW OK (restored)`, aparat wstaje normalnie.
- [x] Backup w `/home/rafal/sony-backup/2026-12-17/` z rozmiarami i SHA-256;
      pierwsze 4 KiB `nflasha5` = md5 `8af74a6069f8f87d773cc6281a709be2`.
- [x] Po wyjściu z updatera aparat normalnie bootuje (`054c:03e2` zniknął).

Dopiero po wszystkich punktach przechodzić do Etapu 1 (patch RAM przez SWD,
potem custom `.dat`).
