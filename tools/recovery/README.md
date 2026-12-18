# Recovery — A6000 po incydencie WBI (scenariusz sprawdzony 2026-12-16)

Kontekst: [`docs/pl/22-usb-power.md`](../../docs/pl/22-usb-power.md) §4.5 („Wczesny hook, WBI
i incydent 2026-12-15”). Podczas próby obejścia starej migawki `/setting` wyzerowano pierwsze
512 B `/dev/nflasha5` (WBI); aparat przestał bootować Linuksa — czarny ekran, brak sieci i
brak enumeracji USB. `nflasha3/7/15/16` nie były ruszane.

**Ten scenariusz został wykonany na aparacie 2026-12-16 i przywrócił normalny boot.**
Efekt: przywrócone pierwsze 4 KB WBI (md5 `8af74a6069f8f87d773cc6281a709be2`), usunięte
`/setting/mode/dmode` i `/setting/env.txt`, aparat startuje normalnie i enumeruje się jako
`054c:08b7 Sony Corp. ILCE-6000 (aka Alpha-6000) in MTP mode`. Nie flashowano pełnego
firmware — zapisano wyłącznie pierwsze 4096 B `/dev/nflasha5` przez `dd`.

## Materiały

| Plik | Opis |
|---|---|
| `wbi_head4k_stock.bin` | pierwsze 4096 B stockowego WBI 3.21 (`nflasha5`), md5 `8af74a6069f8f87d773cc6281a709be2` |
| `r48_updater_swd.cfg` | skrypt OpenOCD (CMSIS-DAP) wymuszający BootMode 3; pochodzi z `nicolvus/a6000-fw-decomp` (`analysis/e26-recovery/r48_updater_swd.cfg`) i **nie zapisuje NAND ani pamięci** — tylko `r0=0` przy `chk updater` |
| `swd_soldering_points.svg` / `.png` | fragment schematu SWD z punktami lutowania `A1/A2` (pady R4911/R4912 od strony BIONZ), `C1/C2` (CN4906 11/12) i `G` (REG_GND); wg arkuszy 6-26 (s. 38) i 6-14 (s. 26) |
| `STAGE0_CHECKLIST.md` | checklista Etapu 0: odczyt pięciu miejsc jądra przez SWD, test zapisu/odczytu/przywrócenia jednego słowa RAM, read-only backup partycji przez `updatershell` |
| `swd_kernel_sites.cfg` | read-only odczyt pięciu adresów jądra 3.21 przez AP0, bez zatrzymywania CPU (`LOGF=/tmp/swd_kernel_sites.log openocd -f ...`) |
| `swd_ram_probe.cfg` | bezpieczny test zapisu RAM przez AP0 na działającym jądrze (zatrzymuje tylko CPU0 na ~50–100 ms; zapis/odczyt/przywrócenie słowa `0x801dac88`, log `FIN RAM RW OK (restored)`) |
| `swd_usbpatch.cfg` | live patch 5 słów USB-screen w RAM przez SWD (`MODE=patch|restore|status`; zatrzymuje tylko CPU0, ICIALLUIS; **tylko normalny UI bez kabla USB**) |
| `STAGE1A_USB_PATCH.md` | procedura i wynik testu Stage 1a (hot-plug po patchu RAM; negatywny wynik przy aktywnym MTP; limit watchdoga) |
| `STAGE1B_CFW_323.md` | wdrożone CFW 3.23: `.dat`, oba hooki (cold PATH + warm `enter_state`), weryfikacja SWD i test USB bez akumulatora |
| `STAGE2B_CFW_335.md` | wdrożone CFW 3.35: trwałe **USB Power Active (On/Off)**, brama flagi w jądrze, hook inita, `usbsync.sh`, weryfikacja On/Off i wydanie GitHub `fw-3.35` |
| `swd_usb335_state.cfg` | odczyt flagi `0x80333ff0`, bram i jaskiń 3.35 przez SWD (AP0, bez zatrzymywania CPU) |
| `check_kernel_sites.py` | offline’owa weryfikacja pięciu miejsc w `vmlinux.bin` (SHA-256 `1ad249a2…5053`) i opcjonalne porównanie z logiem SWD (`--swd-log`) |

Na hoście kopia nagłówka leży też w `/tmp/opencode/wbi_head4k_stock.bin` (md5 jak wyżej).
Stan przed odzyskiem na aparacie: `/setting/mode/dmode` = `2`, `/setting/env.txt` = `PATH=/tmp:...`
+ `TWEAKBOOT=1`/`TESTHOOK=1`/`EARLYHOOK=1`, `/tmp/im.elf` = earlypatch (ulotne, znika po
power cycle). Po odzysku te pliki są usunięte / nieistotne.

## Sprzęt i lutowanie SWD

- **Probe:** RP2040-Zero (Pico-compatible) z firmware **`debugprobe_on_pico.uf2` v2.3.1**
  (`raspberrypi/debugprobe`, SHA-256 `6649ebba11df46cfa6cfa1faec9706bd21303893cf3f1e40067284bd4e3792d4`).
  Flash: BOOTSEL + USB → dysk `RPI-RP2` → skopiować UF2 → po restarcie `lsusb` pokazuje
  `2e8a:000c Raspberry Pi Debugprobe on Pico (CMSIS-DAP)`.
- **Host:** zimaboard, OpenOCD 0.12.0 (`sudo apt-get install openocd`).
- **Piny debugprobe_on_pico** (domyślne z firmware): `GP2` = SWCLK, `GP3` = SWDIO, `GND`.
  Nie podłączać `3V3`, `VBUS/5V`, `GP1` ani UART.

| RP2040-Zero | A6000 |
|---|---|
| `GP2` | `R4911` — pad od strony BIONZ (`A1`, SWCLK / W25) |
| `GP3` | `R4912` — pad od strony BIONZ (`A2`, SWDIO / W26) |
| `GND` | `CN4906` piny 16/17/18 (albo pin 1 / inny `REG_GND`, `G`) |

Schemat: [`swd_soldering_points.png`](swd_soldering_points.png) ([SVG](swd_soldering_points.svg)).
Dwie opcje połączenia:

- **5a (użyta, preferowana, bez rezystorów):** drut Cu 0,1–0,2 mm do `A1` = pad `R4911`
  od strony BIONZ (SWCLK/W25), `A2` = pad `R4912` od strony BIONZ (SWDIO/W26) i `G`.
- **5b (przez CN4906):** wlutować `R4911`/`R4912` = 0 Ω (gdy brak: 22 Ω, max 47 Ω;
  0402/0603 — zmierzyć pad), potem lutować do `C1` = `CN4906` pin 11, `C2` = pin 12 i `G`.
  **`R4915`/`R4916` zostawić puste** (inaczej wspólny węzeł z `TCK/TMS` Darwina).
  `CN4001` (micro/Multi-USB) **nie ma SWD**.

Logika 3,15 V (zmierzone na padach 3,09 V); lutować przy wyłączonym aparacie i wyjętej
baterii; przed podłączeniem sondy sprawdzić ciągłość do W25/W26 i pinów 11/12.

## Procedura odzysku (krok po kroku)

### 1. SWD: wymuszenie BootMode 3

Aparat ma być **OFF** (bateria w środku, przełącznik OFF). Na zimaboardzie:

```bash
cd /home/rafal/sony-a6000-re
rm -f /tmp/r48.log
LOGF=/tmp/r48.log openocd -f tools/recovery/r48_updater_swd.cfg
```

Skrypt czeka na wyłączenie aparatu, potem na jego włączenie. Jeśli log pokazuje
`esperando apagado` i powtarzające się `SWD DPIDR 0x3ba02477`, aparat jest jeszcze włączony —
przełącz go **OFF**, odczekaj ~3 s i **ON** (jeden raz). Po uzbrojeniu log pokaże
`camara apagada, esperando arranque (interruptor, un solo arranque)`.

Po włączeniu oczekiwany log (kluczowe linie):

```
BP_HIT k=1 ... pc=0xc01f15c0 r0=0xfffffed2 lr=0xc01f3f51
  chk updater: r0 real=0xfffffed2 -> 0
BP_HIT k=2 ... pc=0xc01f1e16 r0=0x00000001 lr=0xc01f3f51
  BootMode 3 elegido
BP_HIT k=4 ... pc=0xc01f1378 r0=0xc01ebff0 lr=0xc01f1339
  entrada al actualizador (c01f1378), forzados=2
FIN: actualizador en marcha; sonda en reposo
```

OpenOCD kończy pracę, sonda jest w spoczynku, aparat działa w fabrycznym updaterze z
`nflasha1` (zmieniony tylko `r0` w RAM, **nic nie zapisano do NAND**). Jeśli nie ma `FIN` —
nie kontynuuj; wyłącz/włącz aparat i powtórz od kroku 1 po sprawdzeniu logu.

### 2. Podłączenie USB aparatu (updater `054c:03e2`)

Podłącz **kabel USB danych** aparatu bezpośrednio do zimaboardu. Jeśli masz tylko jeden port,
możesz po `FIN` odłączyć RP2040 od USB i wpiąć kabel aparatu — sonda jest już w spoczynku,
a aparat pozostaje w updaterze w RAM. Po chwili:

```bash
lsusb | grep 054c
# Bus 001 Device ...: ID 054c:03e2 Sony Corp. Sony USB Device
```

Jeśli aparat nie enumeruje: sprawdź kabel danych/port; w razie potrzeby wyłącz/włącz aparat
i powtórz całość od kroku 1 (przy wyzerowanym WBI zwykły boot nie wstanie). **Nie wyłączaj
aparatu** między krokiem 2 a 8.

### 3. `updatershell` i wgranie nagłówka do `/tmp_updater`

Na zimaboardzie (u nas USB był root-owned, więc `sudo`):

```bash
sudo -n /home/rafal/pmca-venv/bin/python /home/rafal/Sony-PMCA-RE/pmca-console.py \
    updatershell -m ILCE-6000
```

Oczekiwane: `Sony DSC is a camera in updater mode`, `Initializing firmware update`,
`Writing firmware 100%`, `Starting updater shell...` i prompt `>`. Komunikat
`Reset device OK` na ekranie dotyczy wejścia w tryb aktualizacji z normalnego MTP — tutaj
jesteśmy już w updaterze przez SWD, więc nie powinien się pojawić.

W outer shell (`>`):

```
push /home/rafal/sony-a6000-re/tools/recovery/wbi_head4k_stock.bin /tmp_updater/wbi_head4k.bin
```

Po `Writing to /tmp_updater/wbi_head4k.bin... 100%` przejdź do remote shella:

```
shell
```

Pojawi się BusyBox ash z promptem `/ # `.

### 4. Zapis pierwszych 4 KB WBI i weryfikacja

W remote shell (`/ # `):

```sh
md5sum /tmp_updater/wbi_head4k.bin
# oczekiwane: 8af74a6069f8f87d773cc6281a709be2  /tmp_updater/wbi_head4k.bin

dd if=/tmp_updater/wbi_head4k.bin of=/dev/nflasha5 bs=4096 count=1
# oczekiwane: 1+0 records in / 1+0 records out
sync

dd if=/dev/nflasha5 bs=4096 count=1 | md5sum
# oczekiwane: 8af74a6069f8f87d773cc6281a709be2  -

rm -f /setting/mode/dmode /setting/env.txt
sync
ls -l /setting/mode/dmode /setting/env.txt
# oczekiwane dla obu: No such file or directory

exit
```

Po `exit` host pokaże `Please press enter` — naciśnij Enter; wrocisz do promptu `>` outer
shella. Wpisz `exit`; powinno pojawić się `Done` i proces się zakończy. Nie używaj
`Ctrl+C`/`kill -9` w trakcie sesji i nie resetuj portu USB przez sysfs — w pierwszej,
nieudanej próbie zabicie host-side shella zostawiło USB w dziwnym stanie i wymagało
powtórzenia procedury od nowa.

### 5. Power cycle i weryfikacja

1. Wyłącz aparat przełącznikiem **OFF**, odczekaj ~5 s, odłącz kabel USB aparatu.
2. Włącz **ON**. Po ~10–15 s sprawdź:

```bash
lsusb | grep -i 054c
# oczekiwane: 054c:08b7 Sony Corp. ILCE-6000 (aka Alpha-6000) in MTP mode
```

`054c:03e2` (updater) musi zniknąć; pojawia się normalny boot (u nas MTP mode, bo kabel był
podłączony; przy odłączonym kablu zadziała normalna ścieżka aparatu/helpera).

`pmca-console info` (read-only) potwierdził po odzysku **firmware 3.21**, product code
`0032826830` i wykryty obiektyw. Aparat wrócił do normalnej pracy — WBI ma przywrócone
pierwsze 4 KB, a `/setting/mode/dmode` i `/setting/env.txt` są usunięte.

## Co pozostaje nierozwiązane

- Pierwotny problem nie zniknął: WBI 3.21 nadal zawiera **starą stronę FAT `/setting`**, przez
  co hook `dmode`/`env.txt` nie był widoczny dla `init`/`bootin` przy ~1,3 s. Po odzysku
  `earlypatch` nie był jeszcze uruchamiany na aparacie — najpierw trzeba go przetestować.
- Nie używać ponownie dropu WBI (`dd if=/dev/zero of=/dev/nflasha5 bs=512 count=1`) bez
  gotowego SWD i punktów do lutowania.
- Gdyby nagłówek WBI był niedostępny, alternatywą jest instalacja oficjalnego firmware przez
  PMCA (`pmca-console firmware -f ...`) — nadpisze `nflasha5`; uwaga na guard wersji: `dat4`
  to 3.21, więc w trybie USER trzeba pakietu > 3.21 albo trybu VERSKIP. W tym odzysku to
  nie było potrzebne.
