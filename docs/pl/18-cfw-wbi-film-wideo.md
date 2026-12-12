# 18 — CFW 3.93–4.35: WBI, film, wideo i drugi emulator (2026-11/12)

Ten dokument zapisuje, co wydarzyło się w [`nicolvus/a6000-fw-decomp`](https://github.com/nicolvus/a6000-fw-decomp)
po buildzie 3.92, na którym kończy się timeline w naszym [11](11-odzysk-swd.md) §10.
To ich praca, na jednej kamerze; nic tutaj nie zostało przez nas powtórzone. Etykiety są
ich: **MEDIDO** (na kamerze), **VERIFICADO** (bajty/emulacja), **INFERENCIA**,
**HIPÓTESIS**.

Numery buildów `.dat` to **wewnętrzne buildy z oficjalnego 3.21**, nie wersje Sony.
Instaluje się je przez `pmca-console firmware --flash`; flashowanie może uceglić aparat,
a udowodniony odzysk istnieje tylko po stronie BIONZ (SWD, [11](11-odzysk-swd.md)).

## 1. Seria po 3.92

| Build | Co dodaje | Stan |
|---|---|---|
| 3.93 | jedna build na funkcję na bazie Silent: `base`, `film`, `pp`, `exfine`, `iso` | instalowane i testowane po kolei; `iso` wpada w bootloop, `film` zawiesza przyciski (przyczyna niezidentyfikowana), `exfine` zgłasza brak miejsca na karcie |
| 4.01–4.02 | recepta Film z GUI, ikony Fn; bisection wideo | zainstalowane; tu pojawia się FILM-PB-1 |
| 4.03–4.04 | rdzeń 4.02 z `/usr` Sony / stock 3.21 bez `nflasha5` (kontrola) | zbudowane i zaudytowane, **nieinstalowane** |
| 4.11 | Sony `invl` + `im.elf`; przechodzi fabryczną drabinkę BIS i **pieczętuje własne WBI1** | w kamerze: po wyjęciu baterii wznawia WBI z obrazem, menu i Silent; wyłączanie się nie wiesza |
| 4.12 | 4.11 + WBI zaadaptowane przez `--lista` (jedna passa, bez zrzutu NAND) | **w kamerze**: startuje prosto w `MODE#11` z WBI z pakietu, a zrzucone `nflasha5` jest bajt w bajt jak w pakiecie |
| 4.13–4.15 | eksperymenty BIS, buildy z ikonami | 4.13 pieczętuje, ale umiera w pierwszym widoku (`wdt.c:182`) przez przepisany `image_cmn_169.uxc`; 4.15 = 4.13 bez ikon |
| 4.16 | — | **wadliwy**: obraz pieczętowany na PC miał `ACTLR = 0` (bez SMP); poprawione w arnésie |
| 4.18 | ten sam kontekst CPU co kamera; instalacja USB, wznowienie WBI, gorący OFF→ON | zainstalowany |
| 4.19 / 4.20 | 4.19 wznawia, potem wyłącza się po ~20 s (`SUS_ERROR`); 4.20 poprawia wymyśloną baterię w `upm.data` | 4.19 w kamerze; 4.20 **bez testu w kamerze** (CAM-418) |
| 4.21–4.23 | poprawki ikon C8, nakładanie PP/Film | 4.22/4.23 testowane **tylko w emulatorze** (boot, menu, foto `DSC03046.JPG`); nie w kamerze, a sekwencja zmiany ikon nie została zapisana |
| 4.25–4.27 | jeden zintegrowany pakiet: Silent + Film/PP + Extra Fine + High ISO NR + Focus Bracket (silnik AF z serii) + Min.SS + ikony | zbudowany; tar 4.27 jest bajt w bajt jak build 4.25; przyjęty w pełnej maszynie |
| 4.28–4.30 | zmiany tylko w `/usr` (lista pidów PP, seria N-of-M, tablica ziarna, ikony podmienione w miejscu); przerwana seria nie blokuje już Focus Bracket do wyłączenia | `.dat` `aa29f7e9…`, weryfikator `todo_ok`; nieinstalowany w aparacie |
| 4.32–4.35 | Min.SS z ISO AUTO; pięć błędów 4.34 (E1–E5) naprawione w 4.35 (m.in. brama `0x67DC7E` i baza cave) | 4.35 `.dat` `1aafcfbf…`, weryfikator 40/40, instaluje się i pieczętuje po wirtualnym USB w QEMU (1361 s) |
| 4.35 + regresja | przebieg „humo” (ich artefakty `humo436`) zielony 3/3: Min.SS, A→P bez `P`, Focus Bracket jeden impuls = jedna fotka, drabinka BIS, Film/PP | tylko QEMU |

## 2. WBI: obraz warm-boot jest teraz częścią CFW

Przy wyłączaniu kamera zapisuje **warm-boot image** (`nflasha5`). CFW, który go ignoruje,
przechodzi całą drabinkę; CFW z pasującym WBI wznawia z niego.

- **4.11** pozwala kamerze raz przejść własną drabinkę BIS; powstałe WBI1 jest bazą dla
  kolejnych buildów.
- **`build_package_wbi_propio.py --lista TAR|- OUT VERSION`** adaptuje zapieczętowane WBI1
  do pochodnego tara: strony podmieniane po treści, delta per słowo na zmapowanych
  stronach, TOC TPZL przebudowany, rekompresja tylko ruszanych sekcji. Odmawia przy
  zmianach rozmiaru kernela, modułów lub plików i audytuje względem bazy.
- **4.12 = 4.11 + WBI**: 0 błędów, instalacja po USB, start w `MODE#11` bez drabinki.
- **Kompresor `ssboot.bin`**: drabinka pakuje całe bloki; odzyskano 970 dokładnych
  długości (EMU-WBI temat 15).

## 3. Numery wersji i downgrade (R92)

Obie guardy czytają zainstalowaną wersję z `/setting/updater/dat4` (2 B) i akceptują tylko
pakiet **ściśle wyższy**:

| Droga | Czego wymaga | Dowód |
|---|---|---|
| `pmca-console firmware --reflash` (1.12.0) | podnosi wersję deklarowaną, flashuje, przywraca prawdziwą w `dat4` trybem serwisowym | zmierzone 3.93↔3.94 |
| najpierw zapis `dat4` | roota na kamerze; Sony'ego `up.sh modver 0320` (`ud_datcnv.elf`) przepisuje je, a normalna instalacja USER zostawia niższy numer | statyka + testy |
| FDAT `modeType='O'` (VERSKIP) | bez roota i kluczy, ale przepisuje tablicę partycji i formatuje (`uc_mkfs -m full`, `nflasha24`) | **nietestowane** |

Czyli downgrade jest możliwy, ale nie przez samo wgranie starszego `.dat`; ściana
„wersja niższa niż zainstalowana” jest prawdziwa.

## 4. Kalibracja Silent w firmware (3.77)

3.77 przenosi prawo ekspozycji z patchy RAM po stronie PC do `av-cam` (hook
`0x438c82fe`, `ShutMode 0` + `r5` z Tv). Po dopasowaniu stałej ekspozycja efektywna względem
zamówionych linii to:

```
E = 17,135 µs · n + 564 µs          r5 = 4252 − T / 17,135
```

Walidacja w RAM, ISO 800, stosunek Silent/mechaniczny: 1/1250 → 1,10; 1/500 → 1,00;
1/250 → 0,93; 1/100 → 1,09; 1/50 → 1,00. To **zastępuje wcześniejsze prawo r5**
(`E = (4219 − r5) × 15,2 µs`, [15](15-ekspozycja-i-jednorodnosc.md) §2) jako stałą
produkcyjną; 15,2 µs/wiersz pozostaje fizycznym nachyleniem odczytu zmierzonym w E25-10.

Podłoga i sufit: minimalna ekspozycja elektroniczna to ≈ **0,58 ms** (jedna linia), więc
1/2000 i 1/4000 nie zejdą niżej (+0,5…+1,3 EV). Od ≈1/1600 kadr się prześwietla. EFCS jest
poziomowany tablicą NVRAM z R85–R87 (strata ≈ 1,0 ms, ±190 µs do 1/200, rampa do 0 przy
1/125); sam gradient pionowy jest fizyczny i od ~1/1000 kadr jest czarny — także na
oficjalnym firmware Sony ([14](14-selektor-efcs.md) §5a).

## 5. Film Simulation: 38 looków, pierwsze porównanie z prawdziwych zdjęć

Build Film niesie 38 looków (Kodak 15, Fujifilm 14, Fujifilm Sim 9) nakładanych przez
ścieżkę ISP/LUT i receptę per look (`RECIPELAB`: DRO, A-B, G-M, saturacja, kontrast,
Kelvin). FILM-11 (2026-12-02) porównuje prawdziwe zdjęcia (2026-12-01, jedna klatka na
look) z referencją filmu nałożoną na to samo RAW:

| Miara | Wynik |
|---|---|
| ΔE2000, zdjęcie realne vs referencja | **6–16** (średnia po wspólnej masce) |
| ΔE2000, symulowana LUT vs referencja | **4,3–7,3** — LUT ma zapas; błąd dokłada recepta |
| DRO 3 (13 looków) vs DRO 6 (24 looki) | **+2,7 L\*** vs **−1,2 L\***; regresja z parametrami recepty wyjaśnia 88 % ΔL |
| Kolor | średnio **−4,0 b\***, **−3,0 chromy**; rodzina Portra wychodzi prawie szara (C\* 0,5–1,5 vs 7–9) |
| Model recepty | dobrze przybliżony przez 3×3 liniowo + krzywe 9-węzłowe na kanał (ΔE 1,1–2,5; Velvia 4,0) |
| Prekompensacja LUT | **nieudana**: odwrócenie recepty wypycha LUT poza gamę (ΔE 14–48); LUT pozostawiono bez zmian |

Wniosek: problemem nie jest LUT, tylko recepta. Poprawa `RECIPELAB` i ponowne zdjęcia
wymagają kamery; test ikon 4.23 był tylko w emulatorze.

## 6. Wideo: FILM-PB-1 i dlaczego open gate jest niemożliwy

**FILM-PB-1 (skorygowane i naprawione, 28-11…02-12-2026).** Klipy nagrywały się i grały
na PC, a kamera odpowiadała „Cannot display”. Dwa pomiary obaliły pierwsze dwa
wyjaśnienia:

- Bisekcja A/B izoluje **jeden element tara**: fabryczny tar 3.21 **bez `nflasha5`** nie
  odtwarza wideo, ten sam tar z nim — tak, a pozostałe 71 elementów jest bajt w bajt
  identyczne. Czyli psuje **ścieżka zimnego startu samego 3.21** (Loader3 ładuje sześć
  RAMCFG zamiast dwóch i nie odtwarza snapshotu), nie patchowany bajt. Hipoteza PAL/NTSC
  była błędna dwukrotnie: kamera loguje `TvSystem is NTSC`, a klip nagrany przez nią samą
  zawodzi tak samo.
- Przyczyną materialną jest **mapa DMM**: `DMM Memory shortage` → `PB_DATA_ERROR`. Po
  wpisaniu dziewięciu poprawnych rozmiarów w żywy RAM zawodzący klip się odtwarza;
  właściciel potwierdził odtwarzanie na 4.12. Od 4.16 = 4.15 + zapieczętowane WBI1
  poprawiona mapa jedzie w pakiecie, więc odtwarzanie przeżywa restarty.

Klipy pod bieżącym CFW więc grają — pod warunkiem, że WBI niesie poprawioną mapę.

**Open gate.** Film 6000×4000 jest **wykluczony** — sensor przy pełnej klatce daje
14,98 Hz; jedyna ścieżka firmware to 1440×960 (G112). To spójne z
[15](15-ekspozycja-i-jednorodnosc.md): odczyt to ~61 ms.

## 7. Dwa kolejne tory emulacji

Oba są osobne względem maszyny stock 3.21 z [17](17-emulator-i-isp.md):

1. **GUI harness.** QEMU uruchamia `im.elf` 3.21 i rysuje prawdziwe UI (`libObj.so` 17,4 MB,
   `viewUnified2..8.so`, zasoby `.uxc/.uxb/.xdb`, WindowServer/ViewSystem → `/dev/fb0`)
   z klawiaturą A6000, bez kamery. To warsztat dla buildów Picture Profile, Film, Extra
   Fine i ISO; ścieżka menu/ikon jest zweryfikowana, **uruchomienie funkcji na kamerze —
   nie**.
2. **Pełna maszyna** (`scripts/emu/completa.py`). Zbudowana **na `a6k-emulator`** (linia
   voxivoid/Kagander) i dodaje: drabinkę BIS, pieczętowanie/wznowienie WBI, kompresor
   `ssboot`, instalację `.dat` po USB z PMCA i Darwin FM3, `mknand_synth`. WBI 4.11
   zapieczętowane na PC jest równe kamerowemu (`audita_wbi`, 0 różnic). Reprodukuje
   łańcuch wyłączenia CAM-418 (4.20 pieczętowane na PC: `add_off_factor 0x13` →
   `check 0x1` → `0x1d` → `SUS_ERROR`) i modeluje IRQ LDEC, MMIO PL310, boottime i stos;
   różnice RAM względem kamery są śledzone strona po stronie.

## 8. Co to zmienia w naszych dokumentach

| Dokument | Zmiana |
|---|---|
| [09](09-prior-art.md) §6 | „migawka elektroniczna nie działa” jest nieaktualne: działa od 3.30, skalibrowana w 3.77, CFW do 4.35 |
| [11](11-odzysk-swd.md) §10 | timeline przedłużony poza 3.92 |
| [14](14-selektor-efcs.md) §5a | podłoga Silent i stałe z 3.77 |
| [15](15-ekspozycja-i-jednorodnosc.md) | prawo r5 tam jest wcześniejszym dopasowaniem; 3.77 zastępuje stałą |
| [17](17-emulator-i-isp.md) | istnieje drugi tor emulacji (GUI harness + pełna maszyna 4.x/WBI) |

## 9. Granice

- **Jedna kamera, jedna matryca**, i autor sam to powtarza. EFCS czarny od 1/1000 jest
  fizyczny; dopasowanie 3.77 zostawia ±10 % resztkowego błędu ekspozycji (wcześniejsza skala po
  stronie PC niosła ±20–25 %).
- **Brak niezależnego odzysku Darwina.** BIONZ odzyskuje się po SWD; Darwin — nie.
- **Wideo: było zepsute, przyczyna ustalona** (zimny start stock 3.21 + mapa DMM, §6);
  gra, gdy WBI niesie poprawioną mapę. `iso` nie bootuje; `film` zawiesza przyciski.
- **Generowane indeksy to nie dowód.** `docs/OPEN-QUESTIONS.md` (805 relacji) i
  `docs/CORRECTIONS.md` (957) są eksportowane automatycznie ze statusem `NO_VERIFICADO`;
  dashboard liczy dokumentację, nie zachowanie kamery.
- Ich **środek ostrożności**: GUI harness i pełna maszyna istnieją właśnie po to, żeby nie
  flashować do każdego testu. PASS w emulatorze traktować jako warunek konieczny, nie
  wystarczający.

## 10. Źródła

- `nicolvus/a6000-fw-decomp` — `README.en.md` (stan 2026-11-25), `docs/STATE.md` i
  `knowledge/CURRENT.md` (do 2026-12-03), `reports/film-tomas-vs-referencia-20261202.md`
  (FILM-11), `reports/film-iconos-423-emulador-20261203.md`, `reports/emu-wbi-100/`,
  `docs/capture/e26-r87-…` (kalibracja 3.77), `docs/capture/e26-r92-…` (downgrade),
  `docs/gui/README.md`.
- Raporty za [13](13-patch-darwina.md)–[15](15-ekspozycja-i-jednorodnosc.md):
  E25-10, E25-17, R54–R57, R82–R87.
- `nicolvus/a6000-fw-decomp` (2026-12): `docs/STATE.md`, `knowledge/CURRENT.md` (10-12),
  `docs/PENDIENTES.md`, `reports/film-pb-1-busqueda-decodificador-frio-20261128.md`,
  `reports/film-pb-1-video-dmm-20261128.md`, `reports/correccion-matriz-fidelidad-20261210.md`,
  `reports/auditoria-434-fallos-final-20261212.md`, `reports/humo-435-final-20261212.md`,
  `docs/reports/emu-fidelidad.md`, `docs/emu/DIVERGENCIAS.md`,
  `docs/capture/e26-r94-repos-estrella-delta.md`.

## 11. Update: seria po 4.23 (2026-12)

Między 30-11 a 11-12-2026 ten sam projekt doprowadził serię CFW do **4.35** i przeniósł
większość weryfikacji do pełnej maszyny emulatora. Ta sekcja to delta; §1–§9 opisują stan
z 4.23.

### 11.1 Buildy 4.28–4.35

| Build | Co dodaje | Stan |
|---|---|---|
| 4.28 | pakiet 4.27 z sześcioma zmienionymi plikami `/usr`: lista pidów PP, seria N-of-M (cave `0x264ED8…0x2650D8` w `libObj`), tablica ziarna 0/20/50/100, ikony podmienione w `image_cmn_169.uxc` | `.dat` `aa29f7e9…`, weryfikator `todo_ok` |
| 4.29 / 4.30 | audyt pakietu; przerwana seria nie blokuje już Focus Bracket do wyłączenia | tylko QEMU i Unicorn |
| 4.32–4.34 | Min.SS z ISO AUTO; brama AF `0x67DC7E` i baza cave w trakcie pomiarów; narastają pięć błędów (E1–E5) | tylko QEMU |
| 4.35 | pięć poprawek: E1 pętla drabinki, E2 Min.SS z ISO AUTO, E3 A→P, E4 Focus Bracket, E5 looki Film; regresja (`humo436`) zielona 3/3 | `.dat` `1aafcfbf…`, 40/40, instaluje się i pieczętuje w QEMU |

**Sama kamera** nadal ma build 3.93 `pp` wg ich `knowledge/CURRENT.md` (10-12): wszystkie
wyniki 4.2x/4.3x powyżej są tylko z emulatora, a instalacja czeka na zgodę właściciela. To
ich twierdzenie, nie nasze.

### 11.2 Druga korekta: FILM-PB-1 nie jest błędem CFW

Patrz §6 (przepisane). Bisekcja, log NTSC i poprawka DMM są ich; odtwarzanie na 4.12
potwierdził właściciel kamery.

### 11.3 Nowa praca nad funkcjami w tej samej serii

- **Focus Bracket** — silnik AF z serii, jeden impuls = jedna fotka; seria N od 4.28; seria
  trzech jest `NO_VERIFICADO`, bo konsumenta `(0x3100, 0x750a)` nie ma w obrazie, a CMP
  uzbrajający tick czeka na odpowiedź `0x9502 = 0xF000`.
- **Łańcuch autodisparatora** (`pvt_ActionSelfTimer`) — `[+0x19c] = 2` pisze konstruktor
  obiektu, nie naciśnięcie klawisza.
- **Eye AF** — patch bajtowy `av-cam 0x437b723c` (`bne` → `nop`) w CFW, nieinstalowany.
- **Rozszerzenie ISO** (łańcuch 51200), **Min.SS**, **High ISO NR off**, **OpenGate
  1440×960** (build `og` 3.96) i narzędzie **de-squeeze** w userlandzie, które przepisuje
  `pasp` na 27:32 w MP4 bez rekompresji.
- **Film w wideo** dostaje ten sam look; neutralna recepta jedzie w pakiecie
  (`viewUnified2.so+0x7D7FA0`, `i16[41][9]`, 0 różnic).
- **NR jest wyszarzony przy włączonym Silent** i wraca po wyłączeniu (`e26-r94`) — to
  warstwa wykluczeń menu, nie ograniczenie sprzętu.

### 11.4 Emulator jest teraz głównym stanowiskiem — i mówi, czego nie przewidzi

Pełna maszyna ma audyt wierności per podsystem (ich `docs/reports/emu-fidelidad.md`:
20 wierszy, 0 `DIFIERE`, 2 `NO_VERIFICADO`) i rejestr rozbieżności
(`docs/emu/DIVERGENCIAS.md`). Z jedenastu podsystemów **żaden nie jest kompletny**,
osiem jest częściowych, a **sensor/ISP i wideo to zaślepki po stronie hosta**: „zdjęcie”
w QEMU to JPEG hosta, więc testy Film, ziarna, NR, OpenGate i wideo nie przewidują kamery.
Przewidują: rozruch, pieczętowanie WBI, `Backup`/NVRAM, ramkę magistrali obiektywu i układ
NAND.

### 11.5 Co mówią o naszym repozytorium

Ich audyt z 07-12-2026 (`docs/capture/e26-r94-repos-estrella-delta.md` §2.5) czyta to repo
na `f6df727` i wymienia bramę AF w `av-cam` (`0x435454b2`, `0x43adaaac`, `0x436e948c`) oraz
ramkę obiektywu z A5000 1.10. Potwierdza, że patchowanie bramy nie odblokowuje trybu
ostrości — UI czyta inną kopię stanu obiektywu — i zaznacza, że ramki **nie
re-weryfikowano na 3.21**. Stwierdza też, że dokumenty 17 i 18 podsumowują ich pracę
i nie wnoszą nowych danych.
