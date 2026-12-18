# Stage 2b — firmware 3.35: trwałe USB Power Active (On/Off) — 2026-12-18

Cel: dodać w Setup pozycję **USB Power Active** (On/Off), zachować model
`ILCE-6000`, przy On: wyciszyć ekran USB + `USB_CHG_IC_SET`, przy Off: przywrócić
stockowe USB/MTP/ekran USB, bez zapisu WBI. Szczegóły mechanizmu i wyniki:
[`docs/pl/22-usb-power.md` §12](../../docs/pl/22-usb-power.md#12-wdrożone-trwała-pozycja-usb-power-active-w-firmware-335-2026-12-18).

## Co jest w 3.35

- **`.dat`**: `/home/rafal/sony-cfw/3.35-menu/out/firmware_packed.dat`
  (171 165 848 B, SHA-256 `07f87acc153ae9a30822c782dbbc976644f87068e515587c31ccc16f00b56981`),
  wersja `3.35` w `config-335.yaml`. Zmienione: `nflasha3`, `nflasha7`,
  `part_image.sum`; `nflasha15` = 3.24 (menu, `811bad41…`); `nflasha5` pominięte
  (brak WBI, cold-boot).
- **`nflasha3`**: jądro stock + brama flagą `VA 0x40333ff0` / `PA 0x80333ff0`
  (`1`=On wycisza, `0`=Off stock; domyślnie `0`), jaskinie `0x40333100/200/300`,
  skoki z `0x401da4a8`, `0x401dac04`, `0x401daa40`; `/sbin/init` w initrd ma
  `PATH=/tmp`, a `check_oreore2` (`0x9408` → jaskinia `0x9dac`) uruchamia
  `system("/tmp/usbflag.elf")` przed modułami USB.
- **`nflasha7`**: `/sbin/init` z tym samym `PATH=/tmp` i hookiem `usbflag`.
- **`nflasha10`**: `/tmp/im.elf` (wrapper: ustawia flagę, uruchamia
  `usbsync.sh` i przy On `usbpower.elf`), `usbflag.elf`, `usbsync.sh`
  (`bk.elf r 0x010701d0` → przy zmianie `bk.elf s`), `adjseq.elf`.

## Instalacja

1. Zapisz obraz `/tmp` (5 MiB) w BootMode3 (`tools/recovery`/lokalny
   `r48_direct3.cfg` + `updatershell`), `dd` na `/dev/nflasha10`, sprawdź md5.
2. Na hoście przed `pmca-console firmware -f` odepnij kernel `usb-storage`:
   `echo 1-2:1.0 > /sys/bus/usb/drivers/usb-storage/unbind` (inaczej sonda `sd`
   koliduje z PMCA MSC i jest `USB disconnect` ~15% albo zawieszone `CMD_INIT`).
3. Flash `.dat` z 3.34 → 3.35 (`pmca-console firmware -f`), poczekaj `Done`.
4. Jeśli w Androidzie jest zainstalowany stary `com.rafal.tweakboot`, wyłącz go:
   `/data/local/tmp/tweakboot_enabled` = `0` (na NAND nflasha17:
   `/local/tmp/tweakboot_enabled`). Inaczej przy starcie łata stare 5 słów jądra
   i wysyła `USB_CHG_IC_SET`, blokując tryb Off.

Obrazy lokalne (poza repo): `/home/rafal/sony-cfw/3.35-menu/`:
`firmware_packed.dat` (SHA-256 `07f87acc…`), `nflasha10.335.clean.img`
(SHA-256 `059ec0a1…`, 5 plików helperów), `nflasha10.335.img` (pełny obraz
roboczy `39acc77c…`). Skrypt: `build_335.py`, źródła: `early_usb_hook.c`,
`usbpower.c`, `usbflag.c`, `usbsync.sh`.

## Walidacja [HW]

- SWD: [`swd_usb335_state.cfg`](swd_usb335_state.cfg) czyta flagę i bramy.
  - On: flaga `1`, `0x801da4a8=ea056314`, `0x801dac04=ea05617d`,
    `0x801daa40=ea05622e`, `0x801dac88=ebfffe04`, `0x801da4a0=e1a0c00d`,
    `0x801da4a4=e92dd830`; normalny UI bez ekranu USB; wyjęcie dummy NP-FW50
    nie wyłącza aparatu; `/tmp/usbpower_335.log`: próba 1 `65280`, próba 2
    `adjseq=0 adjst=0`.
  - Off: menu Off po restarcie; flaga `0`, bramy aktywne; ekran USB/MTP;
    `lsusb`: `054c:08b7 ILCE-6000`, `pmca-console info`:
    Model `ILCE-6000`, firmware `3.35`; brak `USB_CHG_IC_SET`.
- Uwaga: menu zapisuje tylko Backup RAM; `usbsync.sh` robi `bk.elf s` w ~1 s po
  zmianie — przed restartem odczekać ~5 s.
