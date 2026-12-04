# 18 — CFW 3.93–4.23: WBI, film, wideo i drugi emulator (2026-11/12)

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

**FILM-PB-1 (otwarte).** Na CFW 3.93/4.0x klipy nagrywają się i grają na PC, ale kamera
odpowiada „Cannot display”. Patchowany kod wykluczono bisekcją; najbardziej prawdopodobna
przyczyna to **selektor PAL/NTSC** niepasujący do klatkażu klipu, a tego ustawienia nie ma
w menu tego modelu. Widoczna awaria to `DMM Memory shortage` → `PB_DATA_ERROR`.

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
| [09](09-prior-art.md) §6 | „migawka elektroniczna nie działa” jest nieaktualne: działa od 3.30, skalibrowana w 3.77, CFW do 4.23 |
| [11](11-odzysk-swd.md) §10 | timeline przedłużony poza 3.92 |
| [14](14-selektor-efcs.md) §5a | podłoga Silent i stałe z 3.77 |
| [15](15-ekspozycja-i-jednorodnosc.md) | prawo r5 tam jest wcześniejszym dopasowaniem; 3.77 zastępuje stałą |
| [17](17-emulator-i-isp.md) | istnieje drugi tor emulacji (GUI harness + pełna maszyna 4.x/WBI) |

## 9. Granice

- **Jedna kamera, jedna matryca**, i autor sam to powtarza. EFCS czarny od 1/1000 jest
  fizyczny; dopasowanie 3.77 zostawia ±10 % resztkowego błędu ekspozycji (wcześniejsza skala po
  stronie PC niosła ±20–25 %).
- **Brak niezależnego odzysku Darwina.** BIONZ odzyskuje się po SWD; Darwin — nie.
- **Wideo pod CFW jest zepsute** (FILM-PB-1); `iso` nie bootuje; `film` zawiesza przyciski.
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
