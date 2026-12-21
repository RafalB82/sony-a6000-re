# 10 — Pytania otwarte i metodyka

## 1. Pytania otwarte, uszeregowane po wartości

1. **Nazwa `BKID_*` → numeryczne ID.** Firmware zawiera 1058 różnych nazw `BKID_*`
   (786 w `libmprctrl.so`), ale nikt nie opublikował mapowania. Rozszyfrowanie dałoby
   nazwy tysiącom z 16 102 właściwości `Backup.bin`. Metoda: disassembly `libmprctrl.so`
   wokół `Backup_read` i tabel deskryptorów. Pierwsza próba (skan wskaźników) dała
   1430 kandydatów, ale **żadnego ze znanych ID** — czyli szum; layout tabeli jest inny.
2. **Który obraz DFE SoC wgrywa** — `/usr/dfe/dfe.bin` czy kopię w `av-cam.bin` pod
   `0xA67F00`. Rozstrzygalne testem A/B; warunkuje cały eksperyment „nowszy DFE z A6300".
3. **Którego wariantu enkodera AVC używa A6000** (`performance` / `quality` /
   `performance_plus`) i czy pozostałe poprawiają jakość obrazu.
4. **Jak odczytać bufor logów DFE** (`0x0102D000`) od strony SoC — dałoby wgląd w
   inicjalizację matrycy na żywo. Nadal otwarte: narzędzie logu jądra w emulatorze
   a6000 czyta własny klog ring Sony, nie ten bufor ([17](17-emulator-i-isp.md)).
   Trop: mailbox DFE w nowszych korpusach (`0xFC0300F4..FC`, doorbell
   `0xFC01E018 BIT(27)`) opisany w `zv-e10-re`/`prism-research` — patrz punkty
   odniesienia w [99](99-zrodla.md).
5. **Co robi pozostałe ~16 000 właściwości.** Jedna kolejna jest już zidentyfikowana:
   `0x01850005 + 0x20` to licznik kurtyn migawki ([04](04-ustawienia.md), zamknięte w §1a).
6. **Czy bloki `SSG`/`DFECAM` DFE nie odsłaniają nieużywanych trybów odczytu matrycy**
   (binning, line-skipping, inne okna). To jedyne miejsce, gdzie takie tryby mogłyby być.
   Metodyka: tabele trybów i interpretacja `DrvSGC0`/`SyncSeq`/`P2S`/`RdcW0` w
   `zv-e10-re`/`prism-research`, testy okien w projektach open-gate — patrz
   [99](99-zrodla.md), „Punkty odniesienia — odczyt matrycy i DFE”.
7. **ID komend protokołu E-mount** — potrzebne do zbudowania emulatora obiektywu.
   **Częściowo odpowiedziane z ciała referencyjnego:** notatka dla **ILCE-5000 (ten sam
   SoC, firmware 1.10)** dokumentuje layout ramki
   (`F0 | u16 len | type | b4 | blocks | u16 sum | 55`), tabelę długości bloków
   (`0x43ED86E0`, 1.10), piny handshake'u i ścieżkę UART 750 kbaud; jej model obiektywu
   portowano do maszyny A6000, ale nie sprawdzono go tam ponownie. Adresów nie
   odnaleziono w 3.21. Brakuje nadal: znaczeń żądań/odpowiedzi poza blokami startowymi
   `01 07 08 09 0a 0b 0d 10`, periodycznych bloków type-1 5/6 niosących aperture i
   ogniskową oraz przełączenia na 1,5 Mbaud ([17](17-emulator-i-isp.md)).
8. **Emulacja A6000 w QEMU**, żeby eksperymenty z firmware nie wymagały sprzętu.
   **Zamknięte w 2026, nie przez nas:** maszyna `sony-a6000` bootuje oficjalne 3.21 ze
   zrzutu albo z NAND zbudowanego z samego updatera, z UI, MENU, tarczą, SD, HDMI,
   Wi-Fi, NFC, USB i głośnikiem. Brak modelu sensora/ISP, więc capture jest symulowany;
   patrz [17](17-emulator-i-isp.md) i [09](09-prior-art.md) §8.

### 1a. Zamknięte, skorygowane lub otwarte na nowo od 28-11-2026

| Pytanie | Stan | Gdzie |
|---|---|---|
| Dlaczego odtwarzanie wideo zawodzi? | **zamknięte**: zimny start stock 3.21 bez `nflasha5` + zła mapa DMM; gra, gdy WBI niesie poprawioną mapę | [18](18-cfw-wbi-film-wideo.md) §6 |
| Czy czarny EFCS to błąd patcha? | **zamknięte**: nie — fizyczny, także na czystym Sony; strata ≈1,0–1,25 ms i pionowy gradient | [13](13-patch-darwina.md) §9, [14](14-selektor-efcs.md) §5a |
| Czy manualny obiektyw dostanie potwierdzenie ostrości? | **zamknięte (negatywnie)**, i niezależnie sprawdzone przez ich audyt: UI czyta inną kopię stanu obiektywu | [07](07-obiektywy.md) |
| Kto konsumuje `(0x3100, 0x750a)`? | **otwarte** — rearm ticku Focus Bracket czeka na odpowiedź, której nie ma w obrazie | [18](18-cfw-wbi-film-wideo.md) §11.3 |
| Czy kamera woła `pvt_ActionExeCaptureStart` przy fizycznym S2? | **otwarte** — brak pomiaru fizycznego | tamże |
| Stałe ISO 25 600 dla modelu AE | **otwarte** — nie ma id Backup dla ISO | tamże |
| Czy ramka obiektywu z A5000 1.10 obowiązuje na 3.21? | **otwarte** — nie sprawdzone ponownie; emulator i tak jej używa | [17](17-emulator-i-isp.md) §4 |
| Gdzie w `Backup.bin` jest licznik migawki? | **zamknięte** — `0x01850005 + 0x20` (`uint32` LE, blok 256 B, `attr=0x0a`): zdarzenia mechanicznych kurtyn, +2/klatkę EFCS Off, +1/klatkę EFCS On; równa się EXIF `ShutterCount`/`ShutterCount2` przed zdjęciem. `0x3c032d`/`0x3c0339` to liczniki mediów/zawartości, nie migawki. Zgłoszone `[HW]` przez zewnętrznego kontrybutora na jednym 3.21; niepowtórzone tutaj | [04](04-ustawienia.md) §3, [99](99-zrodla.md) |

## 2. Zastosowana metodyka

Wszystko pochodzi z analizy statycznej plików:

| Źródło | Co z nim zrobiono |
|---|---|
| Oficjalny updater Sony (`Update_ILCE6000V321.dmg`) | rozpakowany `fwtool.py` (crypter CXD90014) |
| Updater A6300 (`Update_ILCE6300V201.exe`) | rozpakowany do porównania |
| Service manuale Sony (LEVEL 3, oba modele) | identyfikacja układów ze schematów |
| Domyślne `Backup.bin` (11 plików) | sparsowane parserem Sony-PMCA-RE |
| `dfe.bin` | Ghidra 12.1.4 przez REA, ARM LE v7 @ `0x01000000` |
| `av-cam.bin`, biblioteki, `.so` | analiza stringów, RTTI, skan literal pools, `capstone` |
| Publiczne repozytoria | czytane, nie kopiowane (licencje uszanowane) |

Styl weryfikacji: przeliczać sumę kontrolną zamiast ufać liczbie; porównywać dwa modele
zamiast ufać tabeli; każdą tezę oznaczać jako zweryfikowaną, wywnioskowaną lub hipotezę.

## 3. Czego **nie** zrobiono

- Żadnego eksperymentu na fizycznym sprzęcie. Każde „działa" w tych dokumentach znaczy
  „zaimplementowane i publicznie opisane", a nie „sprawdzone przez autora".
- Nie wgrano zmodyfikowanego firmware.
- Nie przechwycono ani nie odtworzono protokołu obiektywu.
- Nie próbowano tu emulacji. Działająca maszyna A6000 istnieje od 2026
  ([17](17-emulator-i-isp.md)); napisali ją inni i nie modeluje sensora ani ISP.

## 4. Twierdzenia korygowane w trakcie pracy

Zapisane, żeby czytelnik mógł skalibrować zaufanie:

1. „Qualcomm CXD90014" — błędne; to własny BIONZ X Sony, 4× Cortex-A5.
2. „A6300 nie ma firmware DFE" — niepełne; jest wbudowany w `av-cam.bin`.
3. „A6000 i A6300 mają tę samą matrycę" — przesadzone; tabele PSF są identyczne, ale
   matryce to różne układy, więc tabele są tabelami przetwarzania.
4. „A6000 używa tylko wariantu `performance`, pozostałe są martwe" — oparte na wzorcu
   bajtów, który przecinał dwa sąsiednie wpisy tablicy 32-bitowej. W ogóle nieustalone.

## 5. Jeśli chcesz kontynuować

Sugerowana kolejność, od najtańszego, wszystko wymaga aparatu i naładowanego
akumulatora. Na co tylko emulator potrafi odpowiedzieć, odpowiedz tam najpierw —
offline, darmowo i odwracalnie ([17](17-emulator-i-isp.md)):

1. Zainstalować OpenMemories-Tweak, włączyć Wi-Fi + telnet, potwierdzić root shell.
2. `bk.elf w 0x01070a47 00` (lub odpowiednik w Tweak) dla clean HDMI — odwracalne.
3. Uruchomić `scenario.elf` z `MPR_SCN_GET_TOTAL_LOG.so` — read-only, dowodzi działania
   harnessu.
4. Test A/B na `/usr/dfe/dfe.bin`, żeby poznać, czy plik jest w ogóle używany.
5. Dopiero potem rozważać podmianę DFE z A6300 — i tylko z planem odzyskania aparatu.
