# Recovery — A6000 po incydencie WBI (2026-12-15)

Kontekst i pełny opis zmian: [`docs/pl/22-usb-power.md`](../../docs/pl/22-usb-power.md) §4.5
(„Wczesny hook, WBI i incydent 2026-12-15”). Krótko: pierwsze 512 B `/dev/nflasha5`
(WBI) zostało wyzerowane podczas próby obejścia starej migawki `/setting`; aparat nie
bootuje Linuksa, nie ma sieci ani enumeracji USB. To **nie** jest uszkodzenie
`nflasha3/7/15/16` — nic tam nie zapisano.

## Materiały

| Plik | Opis |
|---|---|
| `wbi_head4k_stock.bin` | pierwsze 4096 B stockowego WBI 3.21 (`nflasha5`), md5 `8af74a6069f8f87d773cc6281a709be2` |
| `r48_updater_swd.cfg` | skrypt OpenOCD (CMSIS-DAP) wymuszający BootMode 3; pochodzi z `nicolvus/a6000-fw-decomp` (`analysis/e26-recovery/r48_updater_swd.cfg`) i **nie zapisuje NAND ani pamięci** — tylko `r0=0` przy `chk updater` |
| `swd_soldering_points.svg` / `.png` | fragment schematu SWD z zaznaczonymi punktami lutowania `A1/A2` (pady R4911/R4912 od strony BIONZ), `C1/C2` (CN4906 11/12) i `G` (REG_GND); wg arkuszy 6-26 (s. 38) i 6-14 (s. 26) |

Na aparacie (jeśli `/tmp` przetrwał) leży też kopia `/tmp/wbi_head4k.bin` o tym samym
md5. Stan `/setting`: `mode/dmode` = `2`, `env.txt` = `PATH=/tmp:...` + `TWEAKBOOT=1`/
`TESTHOOK=1`/`EARLYHOOK=1`; w `/tmp` `im.elf` = earlypatch (`b07ae5c6…`), bez logu.

## Odzysk (SWD → updater → przywrócenie nagłówka)

1. **SWD**: pady `R4911` = SWCLK, `R4912` = SWDIO (strona BIONZ) + GND; probe
   CMSIS-DAP (Pico/Free-DAP) do hosta. Na zimaboardzie: `sudo apt-get install openocd`.
   Schemat z punktami: [`swd_soldering_points.png`](swd_soldering_points.png)
   ([SVG](swd_soldering_points.svg)). Dwie opcje:
   - **5a (preferowana, bez rezystorów):** drut Cu 0,1–0,2 mm do `A1` = pad `R4911`
     od strony BIONZ (SWCLK/W25), `A2` = pad `R4912` od strony BIONZ (SWDIO/W26)
     i `G` = `CN4906` piny 16/17/18 (lub 1, REG_GND).
   - **5b (przez CN4906):** wlutować `R4911`/`R4912` = 0 Ω (gdy brak: 22 Ω, max
     47 Ω; 0402/0603 — zmierzyć pad), potem lutować do `C1` = `CN4906` pin 11,
     `C2` = pin 12 i `G`. **`R4915`/`R4916` zostawić puste** (inaczej wspólny węzeł
     z `TCK/TMS` Darwina). `CN4001` (micro/Multi-USB) **nie ma SWD**.
   - Logika 3,15 V (zmierzone 3,09 V); lutować przy wyłączonym aparacie i wyjętej
     baterii; przed podłączeniem sondy sprawdzić ciągłość do W25/W26 i pinów 11/12.
2. Uruchom OpenOCD z `LOGF=/tmp/r48.log openocd -f tools/recovery/r48_updater_swd.cfg`
   przy aparacie **wyłączonym** (bateria włożona, przełącznik OFF), potem przełącznik ON.
   Log powinien zakończyć się `FIN: actualizador en marcha`, a `lsusb` pokazać
   `054c:03e2 Sony Corp.`
3. Wejdź przez PMCA-RE:
   ```bash
   /home/rafal/pmca-venv/bin/python /home/rafal/Sony-PMCA-RE/pmca-console.py \
       updatershell -m ILCE-6000
   ```
   (wymaga zatwierdzenia `Reset device OK` na ekranie aparatu, jeśli się pojawi).
4. W `updatershell` wgraj kopię nagłówka do `/tmp_updater/wbi_head4k.bin` (np. `push`
   z hosta) i wpisz ją z powrotem na początek WBI:
   ```sh
   dd if=/tmp_updater/wbi_head4k.bin of=/dev/nflasha5 bs=4096 count=1
   sync
   dd if=/dev/nflasha5 bs=4096 count=1 | md5sum
   # oczekiwane: 8af74a6069f8f87d773cc6281a709be2
   ```
   Następnie usuń ślady próby hooka:
   ```sh
   rm -f /setting/mode/dmode /setting/env.txt
   sync
   ```
   (Nie twórz `/setting/updater/mode` na stałe — chyba że chcesz ponownie wejść w
   updater bez SWD; `CompleteUpdate` i tak go usuwa.)
5. `quit` / wyłącz i włącz aparat. Po przywróceniu nagłówka WBI aparat wróci do
   normalnego bootu (nadal ze starą migawką `/setting` — to był pierwotny problem,
   nierozwiązany; hook wymaga świeżego WBI albo innej drogi).

## Gdyby przywracanie nagłówka przez updatershell nie działało

Alternatywa: zainstalować oficjalny firmware przez PMCA (`pmca-console firmware -f ...`)
— to nadpisze `nflasha5` stockowym WBI. Uwaga na guard wersji: `dat4` w aparacie to
3.21, więc w trybie USER potrzebny jest pakiet > 3.21 albo użycie trybu VERSKIP.
