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

Na aparacie (jeśli `/tmp` przetrwał) leży też kopia `/tmp/wbi_head4k.bin` o tym samym
md5. Stan `/setting`: `mode/dmode` = `2`, `env.txt` = `PATH=/tmp:...` + `TWEAKBOOT=1`/
`TESTHOOK=1`/`EARLYHOOK=1`; w `/tmp` `im.elf` = earlypatch (`b07ae5c6…`), bez logu.

## Odzysk (SWD → updater → przywrócenie nagłówka)

1. **SWD**: pady `R4911` = SWCLK, `R4912` = SWDIO (strona BIONZ) + GND; probe
   CMSIS-DAP (Pico/Free-DAP) do hosta. Na zimaboardzie: `sudo apt-get install openocd`.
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
