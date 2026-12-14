# Sony A6000 (ILCE-6000) — notatki z reverse engineeringu

**Repozytorium dwujęzyczne: [English](README.md) · [Polski](README.pl.md)**

Notatki z reverse engineeringu Sony A6000 z 2014 r.: co jest w firmware, co da się
zmienić i czego nie pozwala sprzęt. Wszystko wyprowadzone z **plików** — pakietów
aktualizacji Sony, service manuali Sony oraz otwartych narzędzi projektów
*nex-hack* i *OpenMemories* — albo z przebiegów w otwartym emulatorze QEMU — a tam,
gdzie dokument tak mówi, również z pracy na fizycznym aparacie.

> **Zakres i zastrzeżenie.** Wyłącznie dokumentacja. Żadnych binariów Sony, zrzutów
> firmware ani danych osobowych. Twierdzenia są albo *zweryfikowane z plików*, albo
> *zaobserwowane w otwartym emulatorze QEMU* (`[E]` w dokumentach), albo wprost
> oznaczone jako hipotezy; tam, gdzie coś sprawdzono na fizycznym aparacie, dokument
> to mówi (`[HW]`, np. [19](docs/pl/19-sony-remote-lan.md)). Postępowanie według tych
> notatek może uszkodzić aparat. **Zepsujesz — zatrzymujesz obie połówki.**

---

## Co to jest

Uporządkowana baza wiedzy o platformie ILCE-6000:

| # | Dokument | Na jakie pytanie odpowiada |
|---|---|---|
| 01 | [Sprzęt](docs/pl/01-sprzet.md) | Jakie układy są na płycie (potwierdzone service manualami Sony) |
| 02 | [Struktura firmware](docs/pl/02-struktura-firmware.md) | Prawdziwa tablica partycji, mapa NAND, co gdzie leży |
| 03 | [Integralność i flashowanie](docs/pl/03-integralnosc.md) | Manifesty CRC32, brak podpisów, co da się złożyć i wgrać |
| 04 | [Magazyn ustawień](docs/pl/04-ustawienia.md) | `Backup.bin`, znane ID, 11 plików domyślnych per region |
| 05 | [DFE](docs/pl/05-dfe.md) | Front-end: firmware, mapa rejestrów, AF fazowy, kanał logów |
| 06 | [DSP AV i scenariusze](docs/pl/06-dsp-scenariusze.md) | Programy `sabin`, warianty enkoderów, wtyczki |
| 07 | [Obiektywy](docs/pl/07-obiektywy.md) | Warstwy sterowania, protokół E-mount, bramka AF w `av-cam`, czemu manualny nie ma AF |
| 08 | [Modele bliźniacze](docs/pl/08-modele-blizniacze.md) | 66 modeli CXD90014, A6000 vs A6300, czemu 4K jest niemożliwe |
| 09 | [Prior art](docs/pl/09-prior-art.md) | Kto już tą drogą szedł i gdzie się zatrzymał |
| 10 | [Pytania otwarte](docs/pl/10-pytania-otwarte.md) | Co jeszcze nie wiadomo i jak to ugryźć |
| 11 | [SWD i odzysk](docs/pl/11-odzysk-swd.md) | Port debugowania, iniekcja jednego rejestru uruchamiająca fabryczny updater, odzysk uceglonego aparatu |
| 12 | [Obrazy partycji (TPZL)](docs/pl/12-format-partycji.md) | Nieudokumentowany format kompresji i ograniczenia, które decydują o tym, czy zmodyfikowany obraz wystartuje |
| 13 | [Patch Darwina](docs/pl/13-patch-darwina.md) | Dwa bajty w MCU zasilania/migawki: co wyłączają i co zostaje żywe |
| 14 | [Selektor EFCS/Electronic](docs/pl/14-selektor-efcs.md) | Dodana funkcja trybu migawki: od uceglenia do działającej migawki elektronicznej (3.30) i tablic EFCS w NVRAM |
| 15 | [Ekspozycja i jednorodność](docs/pl/15-ekspozycja-i-jednorodnosc.md) | Co cicha migawka daje naprawdę: 7 ms, 15,2 µs/wiersz, odczyt 61 ms i poprawka w RAM |
| 16 | [Serwisówka](docs/pl/16-serwisowka.md) | Mapa arkuszy, kule i złącza debugowania oraz jak realnie okablowana jest migawka |
| 17 | [Emulator i ISP](docs/pl/17-emulator-i-isp.md) | Co dodają maszyna QEMU a6000 i mapa ISP zweryfikowana na aparacie, i gdzie się kończą |
| 18 | [CFW 3.93–4.35, WBI, film, wideo](docs/pl/18-cfw-wbi-film-wideo.md) | Co dodają seria CFW, warm-boot image, 38 looków filmowych i drugi tor emulacji, i gdzie się kończą |
| 19 | [Sterowanie a6100 przez LAN](docs/pl/19-sony-remote-lan.md) | Darmowa bramka OpenWrt STA + NAT do AP `DIRECT-xxxx` kamery; pełna inwentaryzacja API, sterowanie ekspozycją i zoomem, sprawdzone na sprzęcie; §8 zapisuje negatywny wynik na A6000 dla wariantu „kamera wchodzi do LAN" |
| 20 | [A6000 jako klient LAN: sterowanie po HTTP z aplikacji](docs/pl/20-lan-control-app.md) | Aplikacja PMCA, która nie dotyka Wi-Fi: podgląd, HTTP na `:10000`, ISO/migawka/tryb ekspozycji i przysłona przez `CameraEx`, oraz pięć rzeczy, które to body odrzuca |
| 21 | [Wnętrze Smart Remote Control Sony'ego](docs/pl/21-src-internals.md) | Zdekompilowana aplikacja: mapa modułów, 74 scan cody i skąd się biorą, jak jej settery docierają do kamery oraz OSD per urządzenie, które trzyma HDMI czyste |
| 22 | [Zasilanie USB w A6000: bezflashowe zasilanie, pomijanie ekranu i funkcja A6300/A6500](docs/pl/22-usb-power.md) | Dlaczego moduły bliźniaka się nie przenoszą; sprawdzona bezflashowa droga `USB_CHG_IC_SET` przez ścieżkę OZ8072; helper `tweakboot` i patch RAM pomijający ekran trybu USB przy hot-plugu; pobór prądu i ograniczenie bootu z podłączonym kablem |
| — | [Referencja E-mount](docs/pl/e_mount_re.md) | Styki, punkty sondowania, UART serwisowy i jak zrzucić magistralę obiektywu |
| — | [Źródła](docs/pl/99-zrodla.md) | Odnośniki z oceną wiarygodności |

Surowsze, dłuższe notatki robocze (z których powstały oba zestawy) leżą w
[`docs/pl/raw/`](docs/pl/raw/).

### Dlaczego w tym repo jest rozdział o a6100 (sterowanie za darmo przez LAN)

Tryb „Steruj smartf." zamienia aparat w jednoosobowy punkt dostępu Wi-Fi, więc zwykłe
hosty w LAN nie mają do niego dostępu. Istniejący router OpenWrt dołącza się do tego AP
jako klient i zNAT-owuje go do LAN — bez karty USB, bez dodatkowego urządzenia, bez
przekaźnika w chmurze, bez telefonu trzymanego jako most i bez zmiany adresacji LAN.
A6100 odpowiada wtedy na starszy Camera Remote API pod `192.168.122.1:10000`: ISO,
migawkę, przysłonę, balans bieli i zoom napędu można czytać i zmieniać w trybie
film/manual **bez ruszania pokrętła**. To pierwsza część repozytorium zweryfikowana na
fizycznym sprzęcie — patrz [19](docs/pl/19-sony-remote-lan.md).
Wariant „kamera wchodzi do LAN" został sprawdzony i nie działa: Smart Remote Control
zabiera radio na własny AP, a link STA gaśnie (§8).

## Najważniejsze ustalenia na jednym ekranie

| Ustalenie | Klasa dowodu |
|---|---|
| **Brak podpisów kryptograficznych** w firmware CXD90014. Integralność to CRC32 w manifestach `*.sum`, do przeliczenia przez każdego | zweryfikowane — przeliczone wszystkie manifesty |
| **Zmodyfikowany firmware da się przepakować bit w bit.** `fwtool.py unpack` → `pack` odtwarza plik Sony z tym samym SHA-256 | zweryfikowane — `29aef21a…892f` |
| Prawdziwa tablica partycji jest **w firmware** (`0300_partconf/partinf.conf`); NAND to 463,75 MiB, 15 partycji, bez dziur | zweryfikowane |
| Update nadpisuje tylko `nflasha3/5/7/15/16`. Dane użytkownika (`nflasha17`) i ustawienia (`nflasha2`) przeżywają | zweryfikowane |
| Updater sprawdza **tylko** CRC32 + typ LSI (main/sub) + pojemność NAND. Zero weryfikacji autorstwa i wersji | zweryfikowane ze skryptów update |
| Firmware zawiera **11 gotowych `Backup.bin`, po jednym na region** → wszystkie 16 102 właściwości dostępne offline | zweryfikowane |
| **DFE (`CXD90027GF`) to prawdziwy MCU ARM** — 83 procedury: AF fazowy (ZPD), korekcja defektów (DFECAM0–5), timing matrycy (SSG) | zweryfikowane — Ghidra 12.1.4 |
| Logi DFE idą do **bufora RAM pod `0x0102D000`**, nie na UART | zweryfikowane |
| **4K na A6000 jest niemożliwe** — kodek Beaune (`CXD4236`) jest tylko na płycie A6300 | zweryfikowane — service manuale + firmware |
| A6000 i A6300 mają **ten sam DFE** (`IC6200 = CXD90027GF`); różni się tylko generacja firmware (2014 vs 2015) | zweryfikowane — service manuale |
| Potwierdzenie ostrości z manualnym obiektywem jest nieosiągalne: aparat uzależnia AF od komunikatu o zdolnościach (`NID_LENS_INFORMATION`) przysłanego przez obiektyw, a `av-cam` odmawia skanu kontrastowego AF, dopóki obiektyw nie zaraportuje **typu 4** albo id `0x8019`. Wymuszenie tych flag, inhibicji w widoku i wyzerowanego deskryptora w emulatorze QEMU nie odblokowało AF-S/AF-C | zweryfikowane — stringi w `libObj.so`, analiza statyczna `av-cam`, przebiegi w emulatorze — patrz [07](docs/pl/07-obiektywy.md) |
| **A6000 startuje w QEMU** z samego oficjalnego updatera; gamma ISP, matryca kolorów, saturacja, ostrość i gainy WB zmierzone na prawdziwym egzemplarzu 3.21, plus mody RAM-only: menu, Look i RAW 6 MP | raportowane przez zewnętrznego kontrybutora, nie przez autora — patrz [17](docs/pl/17-emulator-i-isp.md) |
| **Migawka elektroniczna działa** na zewnętrznym CFW od 3.30, skalibrowana w firmware 3.77; seria CFW doszła do 4.35, a odtwarzanie wideo („FILM-PB-1”) okazało się skutkiem zimnego startu stock 3.21 i złej mapy DMM, nie patcha — działa z poprawioną mapą | raportowane przez zewnętrznego kontrybutora, jedna kamera — patrz [18](docs/pl/18-cfw-wbi-film-wideo.md) §6/§11 |
| **a6100 osiągalna z LAN bez nowego sprzętu** — istniejący router OpenWrt jako klient AP `DIRECT-xxxx` kamery + NAT; `actZoom` oraz ISO/migawka/przysłona zapisywalne w trybie movie/manual | zweryfikowane na fizycznym aparacie — patrz [19](docs/pl/19-sony-remote-lan.md) |
| **A6000 jedzie z USB bez flashowania.** Rozkaz Darwina `USB_CHG_IC_SET` włącza ścieżkę zasilania OZ8072; helper z patchem RAM ponawia go przy starcie, pomija ekran trybu USB przy hot-plugu i autostartuje Wi-Fi/telnet/ADB. Działający sposób: boot bez USB, poczekać na helper, potem podłączyć USB; pobór 550–790 mA | zweryfikowane na fizycznym aparacie — patrz [22](docs/pl/22-usb-power.md) §4.4–§4.5 |

## Zawartość repozytorium

```
docs/en/            dokumenty angielskie (01–22, 99) + e_mount_re.md
docs/pl/            polskie tłumaczenia tego samego zestawu
docs/pl/raw/        oryginalne polskie notatki robocze (materiał źródłowy)
tools/backup.py     CLI do Backup.bin: info / list / get / known / diff
tools/apply-dfe-names.py   skrypt Ghidry odtwarzający nazwy symboli DFE
tools/patch_focus_confirm.py   eksperymentalny patcher libObj (AF bez obiektywu; wynik negatywny)
tools/sony_remote.py CLI do Camera Remote API a6100: info / apis / get / set / zoom / events
data/dfe-names.txt  83 nazwane procedury dfe.bin
references/         lista źródeł w formie maszynowej
```

## Czego tu **celowo** nie ma

- obrazów firmware Sony, także odszyfrowanych
- zrzutów NAND (zawierają dane konkretnego egzemplarza i dane osobowe)
- PDF-ów service manuali (dystrybucja — podane są odnośniki)
- wyciągniętych `dfe.bin`, `av-cam.bin`, programów `sabin`

Wszystko to odtwarza się z publicznych plików aktualizacji Sony narzędziami
wymienionymi w [`99-zrodla.md`](docs/pl/99-zrodla.md).

## Odtworzenie od zera

```bash
# 1. Oficjalny updater (link w 99-zrodla.md), potem:
pip install pycryptodomex pyyaml
git clone https://github.com/ma1co/fwtool.py
python fwtool.py/fwtool.py unpack -f FirmwareData_ILCE6000V321.dat -o fw

# 2. Magazyn ustawień
python tools/backup.py info fw/firmware.tar_unpacked/0110_backup/SYSMUSASHI-DSLR/DM_UUD3/CX77500_ALLLANG.bin
python tools/backup.py known fw/firmware.tar_unpacked/0110_backup/SYSMUSASHI-DSLR/DM_UUD3/CX77500_ALLLANG.bin

# 3. Firmware DFE (Ghidra): raw binary, ARM LE v7, baza 0x01000000
#    następnie uruchom tools/apply-dfe-names.py
```

## Licencja

Dokumentacja i skrypty: MIT (patrz [LICENSE](LICENSE)).
Firmware, service manuale i narzędzia firm trzecich pozostają własnością ich
właścicieli i nie są tu redystrybuowane.
