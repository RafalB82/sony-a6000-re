# Stage 1b/1c — custom firmware 3.23 (USB power + brak ekranu USB) 2026-12-17

Cel: trwały firmware A6000 (CXD90014) 3.21 → **3.23**, który przy starcie z podłączonym
kablem USB nie pokazuje ekranu USB/MTP i włącza zasilanie z USB (`USB_CHG_IC_SET`).
Wszystkie artefakty i logi leżą poza repozytorium (brak zrzutów NAND w repo):
`/home/rafal/sony-cfw/3.23-usb-screen/`, pełny backup
`/home/rafal/sony-backup/2026-12-17/`.

## Co jest w 3.23

- `.dat`: `3.23-usb-screen/out/firmware_packed.dat`, 212 984 984 B,
  SHA-256 `ca0c6747aa219497388c9842bbc257b338d4def5e8feb68623e98fbb039e2057`
  (`config.yaml`: wersja `3.23`; zmienione tylko `nflasha3`, `nflasha5`,
  `part_image.sum`).
- `nflasha3` (TPZL/FAT): 5 słów jądra wyciszających USB (`event_vbus_exec` /
  `event_cid_exec` / `usb_event_add_queue`), `PATH=/tmp:/bin:...` w
  `/sbin/init` (hook cold-boot), gałąź `enter_state` (warm-resume) i kod
  hooka w martwym ciele `usb_event_add_queue` pod `0x401da4a8`.
- `nflasha5` (WBI1): podmienione strony tekstu jądra (strona 5 słów
  `0x1a2000` i strona `enter_state` `0x5a000`) oraz wszystkie 6 wystąpień
  `PATH=/tmp:...`; przebudowany `dataSize`, meta i sekcje
  `0, 1, 9, 809, 887, 1032, 1062, 1067`.
- `nflasha10` (`3.23-usb-screen/nflasha10.img`, 5 MiB, SHA-256
  `4ecc54c0c2c1151730c99f3cb8a3535c33587cd95270f83dffb071c7f1c06e40`):
  `im.elf` = statyczny wrapper `/tmp/im.elf` (`early_usb_hook.elf`),
  `usbpower.elf` = statyczny helper do warm-bootu (`2780 B`,
  SHA-256 `bba8a57fc974a94b2e03803a2bdf2d21d6a339b28c58a51b928fa1c9f3eb32ea`),
  zachowany `adjseq.elf` i pozostałe pliki `/tmp`.

## Dwie ścieżki uruchomienia hooka

- **Cold boot** (`nflasha3`): `init` ma `PATH=/tmp:...`, więc `bootin.elf`
  `execvp("im.elf")` uruchamia `/tmp/im.elf` (wrapper), który wykonuje
  `adjseq.elf` i `adjstctl.elf` z `USB_CHG_IC_SET` (`0xd20 0xa0
  b:0x02 b:0x0a b:0x00 ...`) i dopiero potem `execve("/usr/bin/im.elf")`.
- **Warm boot z WBI** (`nflasha5`): procesy z migawki nie są inicjalizowane
  od nowa, więc hook `init/PATH` się nie wykonuje. Hook jest w `enter_state`
  (`0x40092b60`: `bl pm_notifier_call_chain` → `bl 0x401da4a8`) **po**
  `thaw_processes()` i `usermodehelper_enable()`; wywołuje
  `call_usermodehelper_setup/exec("/tmp/usbpower.elf", ...)` (`GFP_KERNEL`,
  `UMH_WAIT_EXEC`). `usbpower.elf` wysyła oba polecenia i kończy się (nie
  execuje `im.elf`). Umieszczenie hooka w `thaw_processes` byłoby błędne:
  tam `usermodehelper_disabled=1` i exec zwraca `-EBUSY`.

## Wgranie i walidacja

1. Zbudowano i offline zweryfikowano `.dat` (fwtool unpack, TPZL, WBI,
   `part_image.sum`; QEMU: cold-boot hook działa).
2. Na aparacie (3.21 MTP) przez SWD przywrócono stockowe słowa USB w RAM,
   przełożono kabel USB (MTP), uruchomiono `pmca-console firmware -f` 3.23:
   `Updating from version 3.22 to version 3.23`, `100%`, `Done`.
3. Po restarcie (WBI 3.23) odczyt SWD potwierdził 5/5 załatanych słów jądra,
   gałąź `enter_state` `0x80092b60 = 0xeb051e50` i bajt w bajt kod hooka w
   `0x801da4a8`.
4. **Test sprzętowy (użytkownik):** ekran normalny, bez ekranu USB/MTP;
   wyjęcie akumulatora przy włączonym aparacie z kablem USB **nie wyłącza
   aparatu** — zasilanie idzie z USB, czyli `USB_CHG_IC_SET` zadziałał.
5. Po patchu aparat nie enumeruje MTP (zgodnie z wyciszeniem zdarzeń USB);
   powrót do MTP wymaga przywrócenia stockowych słów w RAM przez SWD i
   przełożenia kabla (lub cold-boot/restore), a pełny backup NAND i SWD
   pozostają dostępne.

Skrypty pomocnicze (poza repo): `/home/rafal/sony-cfw/flash_323.sh`,
`finish_323.py`, `resume_finish_323.sh`, `build_cfw_323.py`, `warm_hook.S`,
`usbpower.c`, logi w `/home/rafal/sony-cfw/logs/`.

## Wydanie `fw-3.23`

Wydanie GitHub: <https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.23>.

| Asset | SHA-256 | Uwaga |
|---|---|---|
| `firmware_packed.dat` | `ca0c6747aa219497388c9842bbc257b338d4def5e8feb68623e98fbb039e2057` | pełny pakiet 3.23 (`nflasha3` + `nflasha5`) |
| `nflasha10-3.23.img` | `f186903dd0eae152728f1bca77d94332df76be01677a67a3f560829c3c9da5ca` | oczyszczony 5 MiB obraz `/tmp`: tylko `im.elf` (wrapper), `usbpower.elf`, `adjseq.elf` |

Obraz wgrany na tym aparacie podczas wdrożenia (`nflasha10.img`, SHA-256
`4ecc54c0…c06e40`) był kopią `/tmp` z backupu z dodatkowymi plikami roboczymi; do wydania
przygotowano oczyszczony `nflasha10-3.23.img` z tymi samymi trzema plikami hooka (bez
danych użytkownika). Zapis `nflasha10-3.23.img` nadpisuje całą partycję `/tmp` (5 MiB).

**Kolejność instalacji (ważna):** `.dat` 3.23 celowo wycisza USB/MTP, więc `nflasha10`
trzeba zapisać **przed** wgraniem `.dat` (na stockowym 3.21/3.22 w MTP przez
`pmca-console updatershell -m ILCE-6000`, `push` obrazu do `/tmp_updater/` i `dd` na
`/dev/nflasha10`), albo po flashu najpierw odzyskać MTP przez SWD (`MODE=restore`
stockowych słów USB + przełożenie kabla). Następnie `pmca-console firmware -f
firmware_packed.dat`. Skrypty na hoście: `flash_323.sh`, `finish_323.py`,
`resume_finish_323.sh` (poza repo).
