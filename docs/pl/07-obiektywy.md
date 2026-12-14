# 07 — Sterowanie obiektywem

Dwa pytania: co firmware robi z obiektywem oraz dlaczego obiektyw manualny bez
elektroniki nie dostaje autofokusa — a więc i potwierdzenia ostrości.

## 1. Trzy warstwy w firmware

### Logika — `Camera::Lens`

Symbole w `av-cam.bin` (`/system`):

| Symbol / string | Znaczenie |
|---|---|
| `Camera::Lens::Initialize(UPM_BOOT_FACTOR*)` | inicjalizacja podsystemu przy starcie |
| `ConnectLens`, `LENS_MOUNT`, `LENS_BARRIER` | wykrycie / stan gniazda / bariera spustu |
| `LensPowerState` | maszyna stanów zasilania obiektywu |
| `LensTempAD` | temperatura obiektywu przez ADC |
| `"Wait E-MountLens ReduceVoltage Wait(%d ms)"` | **negocjacja napięcia z obiektywem** |
| `[LENS_PDR]: BonoboDSP_Send/Recv [ch0/ch1] paritycheck_error` | transport danych |
| `"this lens is not permitted"` | gating obiektywów |
| `"Scanless NG because of CenterOnlyLens"` | obiektyw ogranicza tryb odczytu matrycy |

`LENS_PDR` to warstwa pakietów odpowiadająca ramkom przewodowym (patrz §3). Ruch jest
przekazywany przez kanały 0/1 `BonoboDSP` z kontrolą parzystości. Bonobo to układ
stabilizacji `R2J30503LG` — **A6000 nie dostarcza `bonobo.bin`** (A6300 tak), więc ten
kod może być wspólny, ale nieaktywny na tym korpusie. Niesprawdzone.

### Dane optyczne — `Camera::Lens::ODL`

```
ODL::Alloc / Free / Load
ODL::AllocLensAberrationData / LoadLensAberrationData / FreeLensAberrationData
```

ODL to biblioteka danych optycznych: aparat ładuje dane aberracji dla podłączonego
obiektywu i podaje je do potoku obrazu:

```
[CAMERA_MAIN_YC]: DCV::job_YC_CalcParam: FocusPos/IrisPos/ZoomPos (Private/Public)
[CAMERA_MAIN_YC]: SHD::CalcLensShdGain, JudgeShdOn (LensShdOn, PzShdOn)
```

Czyli pozycje obiektywu nie tylko napędzają mechanikę — zasilają korekcję vignetowania
i aberracji w DSP.

### Pliki danych

| Gdzie | Co | Rozmiar |
|---|---|---|
| `0800_appli/lens/VX9101..VX9130_lensfile.bin` | 18 plików per-obiektyw | 2–13 KB każdy |
| `nflasha3/lensbin_lensproperty/LensAberrationData.bin` | baza aberracji | 161 766 B |
| partycja `nflasha18` = `/lens` | 20 MiB vfat | dane obiektywów w runtime |

Numery `VX91xx` to identyfikatory obiektywów; mapowanie na nazwy handlowe nie jest
zapisane w plikach.

## 2. Narzędzie serwisowe, które jest już w aparacie

`/usr/bin/adjstctl.elf` to CLI adjustacyjne:

```
<options> [adjust_block] [adjust_code] [size]:[data] ...
```

**~290 komend**, grupowanych prefiksami: `A_` (138), `C_` (55), `S_` (102).
Z obiektywem związane:

| Komenda | Efekt |
|---|---|
| `S_LENS_INI`, `S_LENS_END`, `S_LENS_BARRIER` | start/stop podsystemu obiektywu |
| `S_LC_GET_ALENS_INFO` | **odczyt informacji z obiektywu** |
| `S_LC_GET_ALENS_PINT_ADJ`, `S_LC_SET_ALENS_PINT_ADJ` | odczyt/zapis punktów adjustacji |
| `S_LC_SET_MOUNT_AORI` | orientacja gniazda |
| `S_IRIS_INIT`, `S_IRIS_OPEN`, `S_IRIS_CLOSE_STDG`, `S_IRIS_CLOSE_MAXG`, `S_IRIS_MANU`, `S_IRIS_MANU_CMP` | **bezpośrednie sterowanie przysłoną** |
| `S_ZOOM_MOVIEREC`, `S_HYB_ZOOM_ONOFF` | zoom, zoom hybrydowy |
| `C_LENS_BARREL_STATUS`, `C_LM_LENS_TYPE` | stan tubusu, typ obiektywu |
| `A_TB_SET_LENS_INFO`, `A_TB_WRITE_LENS_QR_INFO`, `A_TB_LENS_POS_2E`, `A_LENS_TB`, `A_LENS_MR_RING_FC/ZM` | zapis danych serwisowych, pierścienie MR |
| `A_SET_ZPD_LENS` | kalibracja ZPD (AF) z obiektywem |
| `C_AF_ILUMI_ON/OFF`, `S_AF_ACT` | iluminator AF, aktywacja AF |

Komunikacja przez `libosal_uipc.so` + `libtestcmd.so`, więc jest używalne z root shella
(demon telnet, który potrafi uruchomić OpenMemories-Tweak).

⚠️ To narzędzie **serwisowe/fabryczne**. Komendy `A_*` zapisują dane kalibracyjne
(`WRITE_LENS_QR_INFO`, `SET_ALENS_PINT_ADJ`) i mogą rozjechać kalibrację. `S_*` i `C_*`
wyglądają operacyjnie.

`/usr/scenario/CAMERA_SCN_SET_ZOOM_DRV.so` daje drugie wejście do zoomu.

### 2.1 Czego nie robi w normalnej pracy (14.12.2026) [HW]

Osiągalne z root shella OpenMemories-Tweaka `adjstctl` uczy najpierw, że **jego kod
wyjścia nic nie znaczy**: każde wywołanie zwraca `rc=0` i ten sam cichy nagłówek
(`mode 0x08 res 0x01 step 0x01 datasz 0x00`), niezależnie od tego, czy odbiorca cokolwiek
zrobi. Zmierzone na A6000 w normalnej pracy — tryb film i zdjęciowy, założony kit
16-50 mm PZ, kamera obudzona:

| Wywołanie | Wynik |
|---|---|
| `--abid` | 1065 pozycji w 89 blokach; `0x0404` = serwis kamery/obiektywu (OSAL `0x000301d7`), `0x0420` = scenariusze |
| `C_LM_LENS_TYPE` (`0x0404 0x00a7`) | `0x04` przy założonym kicie |
| `S_LENS_END` (`0x0019`), potem `S_LENS_INI` (`0x0018`) | typ zostaje `0x04` — podsystem obiektywu nie jest ani wyłączany, ani inicjalizowany |
| `S_ZOOM_MOVIEREC` (`0x0077`) z `1:1`, `1:0x64`, `1:0xff`, `2:0x0101`, `4:0x00000001` | tubus nie drgnął |
| `S_LC_GET_ALENS_INFO` (`0x00ca`), `S_LC_GET_ALENS_PINT_ADJ` (`0x00cb`) | `ff ff ff ff …` przy założonym i obudzonym obiektywie |
| Blok `0x0420`, dowolny kod i payload | zawsze `Usage:` — scenariusze są w `--abid`, ale nie da się ich wywołać |
| `S_IRIS_CLOSE_STDG` (`0x0080`) | ekran przygasł, ale to był **wygaszacz**, nie przysłona; raportowana przysłona została na f/3,5 |

Skok `0x00 → 0x04` w `C_LM_LENS_TYPE`, który wyglądał na działające `S_LENS_INI`, był
inicjalizacją mountu po przełożeniu obiektywu. Nic z powyższej tabeli nie powstało od
komendy z shella.

Dlaczego nie da się tym sterować:

- **Brak kanału zwrotnego.** Ani CLI, ani serwis nie udostępnia gettera pozycji przysłony
  czy zoomu, więc nie ma czym potwierdzić ruchu.
- **Formaty struktur są w serwisie, nie w narzędziu.** `adjstctl` przekazuje
  `[size]:[data]` przez `libtestcmd.so` → `libosal_uipc.so` i nie zna struktur — dlatego
  każdy zgadnięty kształt jest przyjmowany i ignorowany.
- **Scenariusze to osobny mechanizm.** `libtestcmd_scn.so` zrobiłby
  `dlopen("/usr/scenario/<nazwa>.so")` i wywołał `scenario_run`, ale to CLI nigdy tam nie
  dochodzi.

Biblioteki: ARM EABI5, stripped, GCC Sony CE Linux 4.5.1 — `libtestcmd.so` (dyspozytor,
parser argumentów, `--ifile` / `--ibfile` / `--obfile`), `libtestcmd_scn.so` (loader
scenariuszy), `libosal_uipc.so` (transport).

Wniosek: poza sesją serwisową `adjstctl` nie jest drogą do sterowania zoomem ani
przysłoną. Dojście do tego z root shella zaczyna się od przechwycenia UIPC tego, co wysyła
UI kamery — nie od kolejnych prób zgadywania komend.

## 3. Protokół przewodowy E-mount (z dumpów analizatora logicznego)

Źródło: `github.com/Entropy512/sigrok-dumps`, `lens_mounts/sony_emount/README`.
Dumpy zrobione **na Sony ILCE-A6000** — tym samym modelu.

### Styki (widok od tyłu obiektywu, 1 → 10)

| Pin | Sygnał | Funkcja |
|---|---|---|
| 1 | `LENS_GND` | masa silnika |
| 2 | `LENS_POWER` | zasilanie silnika: **5,0 V albo nieuregulowane Vbat (7,4 V)**, negocjowane |
| 3 | `LOGIC_GND` | masa logiki |
| 4 | `BODY_VD_LENS` | nieznane; zwykle high, impulsy low ~60 Hz |
| 5 | `LOGIC_VCC` | **3,15 V** logika |
| 6 | `LENS_CS_BODY` | handshake, high podczas transmisji RXD |
| 7 | `RXD` | dane obiektyw → body |
| 8 | `TXD` | dane body → obiektyw |
| 9 | `BODY_CS_LENS` | handshake, high podczas TXD |
| 10 | `LENS_XDETECT` | obecność obiektywu; zwierany do masy. Body podaje zasilanie tylko wtedy |

### Ramki

```
0xF0 | ID komendy | payload | CRC16 (LSB first) | 0x55
```

- 8N1, LSB first, **750 kbaud, negocjowane do 1,5 Mbaud** przy inicie.
- Jedna ramka na impuls CS; długość ramki stała dla danego ID.
- `0x55` w payloadzie **nie jest escapowane**.
- W idle impuls low na `BODY_VD_LENS` wywołuje dwie ramki statusu z obiektywu, potem
  dwie z body.

### Odwzorowanie na firmware

| Protokół | Odpowiednik w firmware |
|---|---|
| negocjacja 5 V vs Vbat | `LensPowerState`, `"Wait E-MountLens ReduceVoltage"` |
| `LENS_XDETECT` | `ConnectLens`, `LENS_MOUNT` |
| ramki `0xF0…0x55` | `[LENS_PDR]` przez `BonoboDSP` |
| raportowanie zdolności | `NID_LENS_INFORMATION` (patrz §4) |
| dane optyczne | `ODL::LoadLensAberrationData` |

**ID komend nie da się odzyskać ze stringów.** Sony nie zostawił nazw, a publiczna
dokumentacja dumpów podaje tylko format ramki. Odzyskanie wymaga disassembly warstwy
`LENS_PDR` albo nowych dumpów z własnym dekoderem.

### Layout ramki z parsera referencyjnego (dopisek 2026)

Model obiektywu w emulatorze A6000 dekoduje ramki parserem udokumentowanym na
**ILCE-5000, firmware 1.10** (`436B61D8`). Model portowano do maszyny A6000, ale
obiektywu nie sprawdzono ponownie na A6000, a adresu nie odnaleziono w 3.21.

```
0xF0 | u16 length LE | type | b4 | blocks | u16 sum LE | 0x55
```

- `length` liczy całą ramkę razem z footerem; `sum` to zwykła 16-bitowa suma bajtów
  `[1 .. length-4]`, **nie** CRC16 (README z dumpów analizatora nazywa końcowe pole
  CRC16).
- `type & 7 == 2` to żądanie z body; odpowiedź to jedna ramka type-2 z jednym blokiem
  na każde zamówione id, po kolei, każdy dopełniony do stałej długości bloku.
- Id bloków mają stałe długości żądania/odpowiedzi z tabeli pod `0x43ED86E0` w buildzie
  referencyjnym; na **a5000** body akceptuje obiektyw po blokach startowych
  `01 07 08 09 0a 0b 0d 10`.
- Handshake na P5.4 (body „H1”) i P2.11 („H2”), echo na P0.5 / P2.10; faza danych to
  UART1 750 kbaud, przenoszony przez memory DMA pod `0xF0102000`.

To drugie odczytanie tego samego formatu — z disassembly, nie z dumpów
(`[E/S]` w [17](17-emulator-i-isp.md)). Jest wewnętrznie spójne, ale nie sprawdzone
względem przechwytu, a jego adresy są z 1.10, nie z 3.21; przed budową emulatora
obiektywu zweryfikować jedną ramkę bajt po bajcie. Ten sam model tłumaczy, czemu
emulator nigdy nie widzi periodycznych bloków type-1 5/6: zadanie AE control/apply
w av-cam nie jest tam planowane, więc aperture i ogniskowa nie są nigdy zamawiane.

Referencja elektryczna (styki, punkty sondowania, UART serwisowy) i procedura
zrzutu są w [e_mount_re.md](e_mount_re.md).

## 4. Obiektyw manualny (bez elektroniki): co jest wymagane, co możliwe

Punkt decyzyjny jest w `lib/libObj.so` (`CamUser`/`CamMgr`). Aparat dostaje strukturę
zdolności `NID_LENS_INFORMATION` i na jej polach opiera dostępność AF:

```
uc_AF_POSSIBLE / uc_AF_Impossible
uc_AF_A_Support, uc_AF_C_Support
uc_ContrastAF_Support
uc_DMF_Support, uc_Lens_DMF_sw_Support
uc_AFMF_sw_Support, uc_AFMF_sw_State
uc_PreAF_Support
uc_AF_AreaCenterOnly
uc_Lens_AFMFDMF_sw_Priority
```

Diagnostyka potwierdza, że to żywa ścieżka:

```
[CAMUSER]: CamMgr) ##### NID_LENS_AF_POSSIBLE uc_AF_Impossible error[%d] #####
[CAMUSER]: CamMgr) ##### NID_LENS_INFORMATION uc_ContrastAF_Support error[%d] #####
```

Struktura ma **123 pola `uc_*`** i tylko `libObj.so` ją konsumuje. **Brak obiektywu →
brak komunikatu → `uc_AF_Impossible`.**

### Tabela warunków

| # | Warunek | Spełnialne bez elektroniki? |
|---|---|---|
| 1 | obiektyw wykryty (`LENS_XDETECT` → `ConnectLens`) | częściowo — adapter zwiera pin 10 |
| 2 | odebrany `NID_LENS_INFORMATION` | ❌ nie ma kto go wysłać |
| 3 | `uc_AF_POSSIBLE` + `uc_ContrastAF_Support` | ❌ |
| 4 | możliwość napędzania silnika ogniskowania | ❌ |
| 5 | **`Release w/o Lens` = Enable** | ✅ jedyne ustawienie po stronie użytkownika |

### Co działa

Te funkcje są w warstwie widoku (`viewUnified2.so`), nie w logice obiektywu:

- **Focus Peaking** (`ACT_Peaking`, `…CustomPeakingLevel/Color`)
- **Focus Magnifier** (`…CustomFocusMagnifier`)
- **MF Assist**
- zdjęcia — po włączeniu `Release w/o Lens`

Stringi UI mówią wprost o ograniczeniach:

```
"Release w/o Lens" → Enable / Disable
"Makes shooting unavailable when the lens is not attached."
"Check that a lens is mounted."
"For an unsupported lens, set \"Release w/o Lens\" in the menu to \"Enable\"."
"Invalid because lens not attached."
"Focus Check Live View unavailable without lens attached."
```

### Dlaczego zwarcie XDETECT nie wystarczy

Pin 10 tylko odblokowuje zasilanie. Po włączeniu zasilania body wysyła ramki
`0xF0…0x55` po `TXD` i czeka na odpowiedzi po `RXD`. Bez odpowiedzi nie ma
`NID_LENS_INFORMATION`.

Adaptery z „chipem" emulują obiektyw i raportują stały zestaw zdolności; to odblokowuje
ekspozycję, metadane, czasem stabilizację — ale AF nadal nie zadziała, bo nie ma czym
poruszyć grupą ogniskującą (chyba że sam adapter napędza silnik, jak adaptery EF→E).

**Wniosek: pasywny obiektyw manualny nie dostanie potwierdzenia ostrości żadnym
ustawieniem.** Wymaga zamkniętej pętli AF. Sama emulacja w firmware przez flagi
zdolności obiektywu nie wystarcza: 2026-12-04 patch `libObj.so` (wymuszone AF possible,
AF-C, contrast-AF i phase-shift) został uruchomiony w maszynie QEMU 3.21 z `lens=ekit`;
md5 `libObj.so` w gościu zgadzał się z patchowanym plikiem, ale kafelek Focus Mode
pozostał **MF** i nie otworzył AF-S/AF-C. Pozostała bramka jest w `av-cam` (stan
obiektywu / start AF) albo w warstwie widoku, nie w flagach `libObj`. Praktyczny
zamiennik bez silnika to nadal Focus Peaking plus lupa.

Druga próba w emulatorze tego samego dnia wymusiła też `WrapperFocusMode::isInhOn`
w `wrapperFocusMode.so` i `viewUnified2.so` na 1 oraz uruchomiła
`adjstctl.elf 0x0404 0x0013` (`S_AF_ACT`). Ta wartość okazała się odwrotną polaryzacją
(1 = *zablokowane*; patrz §6), więc przebieg zostaje tylko jako zapis.

Eksperyment leży w `tools/patch_focus_confirm.py`; to wynik negatywny, nie działający
mod.

## 5. Bramka AF wewnątrz `av-cam` (2026-12-04)

Praca statyczna na `av-cam.bin` 3.21 (`ORIL`, baza linkowania `0x43541000`) znalazła
bramkę, której nie ma w `libObj`: skan kontrastowego AF odmawia obiektywowi, którego
nie rozpoznaje.

| Adres (link / runtime) | Rola | Dowód |
|---|---|---|
| `0x435454b2` / `0x835454b2` | funkcja z `lc_AF_Scan.cpp`, liczy okno skanu i odrzuca niedozwolony obiektyw (`"this lens is not permitted"`) | `[S]` |
| `0x435459a4` | `bl 0x43ae72da`: przyjmuje obiektyw, gdy pole `u16` pod `lensInfo+43` równa się `0x8019` (offset z RE a5000 1.10, nie sprawdzony ponownie na 3.21) | `[S]` `[?]` |
| `0x435459aa` | `bl 0x43adaaac`: w przeciwnym razie typ obiektywu musi być **4** | `[S]` |
| `0x43adaaac` | `is-lens-type-4`, zwraca 1 tylko gdy `0x436e948c() == 4`; 12 miejsc wywołania, wszystkie w obszarze LC/AF | `[S]` |
| `0x436e948c` | getter typu obiektywu; ścieżka E-mount zwraca `lens_obj[0x4e] & 0xf` | `[S]` |

Z `lens=ekit` aparat raportuje **typ obiektywu 0**:
`adjstctl.elf 0x0404 0x00a7` (`C_LM_LENS_TYPE`) zwraca `0x00`, a
`0x0404 0x00ca` (`S_LC_GET_ALENS_INFO`) zwraca `ff ff ff ff 00 00 00 00`.
Obiekt za getterem (osiągany przez `0x44020e94` → `0x43e8110c`) ma `+0x4e = 0`,
co zgadza się z wyzerowanym deskryptorem obiektywu.

Patche runtime zostały nałożone przez gdbstub QEMU (obraz jest zmirrorowany, więc ten
sam kod jest zapisywalny pod `0x8…`):

- `0x43adaaac` → `movs r0,#1; bx lr`,
- `0x436e948c` → `movs r0,#4; bx lr`,
- bajt obiektu obiektywu `+0x4e` → `4`.

Żaden nie odblokował kafelka **Focus Mode** w menu Fn: nadal pokazywał `MF`, a
przycisk centralny wywołał dialog UI **„Invalid because lens not attached. Attach the
lens correctly.”** Zapis bajtu obiektu nie zmienił też `C_LM_LENS_TYPE`, więc komenda
i widok czytają inną kopię stanu obiektywu.

`S_LENS_END` (`0x0404 0x0019`) zwraca `res 0x01`; `S_LENS_INI`
(`0x0404 0x0018`) zwraca `res 0x88` (błąd), więc w emulatorze nie da się
reinicializować podsystemu obiektywu w locie, żeby powtórzyć klasyfikację.

**Interpretacja.** Bramka silnika AF jest realna i zlokalizowana, ale nie jest pierwszą
bramką dla UI. `av-cam` raportuje stan mocowania/obiektywu do `libObj`, a ten nadal
mówi „brak użytecznego obiektywu”, bo deskryptor w emulatorze jest wyzerowany: moduł
mocowania klasyfikuje obiektyw dopiero po odebraniu bloków informacyjnych (7, 8, 9, …),
a typ jest z nich wyprowadzany. Wymuszenie predykatu AF nic nie zmienia, dopóki
deskryptor nie sprawi, że aparat zaraportuje obiektyw. Następny eksperyment jest więc
po stronie deskryptora: zmusić model obiektywu w emulatorze do zwrócenia niezerowego
bloku 7/8 dającego typ 4 albo zebrać bloki z prawdziwego obiektywu. Jeżeli deskryptor
typu 4 sprawi, że UI zaproponuje AF-S/AF-C, patch firmware musi zsyntetyzować ten
deskryptor (albo jego pole typu) po zamontowaniu — a nie łatać `libObj`.

**Niezależna kontrola (2026-12).** Ich audyt tego repozytorium
(`e26-r94-repos-estrella-delta.md` §2.5) dochodzi do tego samego wniosku ze swojej strony:
patchowanie tych samych trzech adresów nie odblokowuje trybu ostrości, bo UI czyta inną
kopię stanu obiektywu. Żadne twierdzenie z tej sekcji nie zostało obalone.

## 6. Inhibicja w warstwie widoku nie jest bramką (2026-12-04, druga próba)

`WrapperFocusMode::isInhOn` (`wrapperFocusMode.so` `0x14b2`, duplikat w
`viewUnified2.so` `0x1a84be`) jest wołane przez `setFocusMode`; niezerowy wynik
powoduje, że `setFocusMode` zwraca `0xFF` i nic nie wysyła. Wcześniejsza sesja
zapatchowała obie kopie na `01 20 70 47` (zwrot 1), co **blokuje każdą wartość** —
odwrotnie niż zakładano.

Po poprawieniu na `00 20 70 47` (zwrot 0), przebudowaniu `nflasha15` i boocie z
nowego syntetycznego NAND (md5 `libObj.so`, `wrapperFocusMode.so` i
`viewUnified2.so` w gościu sprawdzone):

- ciche „nic” na kafelku **Focus Mode** w menu Fn zamienia się w jawny komunikat
  aparatu **„Invalid because lens not attached. Attach the lens correctly.”**;
- kafelek nadal nie pokazuje listy AF-S/AF-C;
- z **Release w/o Lens = Enable** ten sam komunikat pojawia się po naciśnięciu;
  z Disable żądanie jest filtrowane wcześniej.

Czyli inhibicja w widoku decyduje tylko o tym, czy żądanie zostanie *wysłane*.
Odrzucenie pochodzi od stanu obiektywu w aparacie: patche `libObj`/widoku nie
tworzą trybów AF bez deskryptora obiektywu. To zamyka wątek „łataj `libObj`/widok”;
pozostaje droga przez deskryptor (sekcja 5).

## 7. Test wstrzykiwania bloków obiektywu (2026-12-04)

Aby ustalić, które pole deskryptora niesie typ obiektywu, model obiektywu w
emulatorze dostał tymczasowy hook: bloki 7 i 8 można było nadpisać z plików
(`/tmp/opencode/lens7.bin`, `lens8.bin`; blok 8 = 202 bajty, blok 7 = 35). Po
teście hook usunięto i QEMU przebudowano.

Test: blok 8 = 202 × `0x04`, blok 7 bez zmian (klasa zasilania 1), świeży boot z
zapatchowanego NAND.

Wynik:

- `C_LM_LENS_TYPE` (`0x0404 0x00a7`) nadal zwraca `0x00`;
- lista **Focus Mode** w menu Fn nadal się nie otwiera;
- mocowanie nadal osiąga stan komunikacji.

Zatem typ czytany przez `0x436e948c` to nie ten pojedynczy bajt bloku 8, który
wcześniej zapisaliśmy w RAM (`+0x4e`), a klasa zasilania z bloku 7 już w stockowym
emulowanym obiektywie wynosi 1 i też daje typ 0. Wartość jest ustawiana gdzie
indziej — w maszynie stanów mocowania / klasyfikacji po ID obiektywu. Do
zsyntetyzowania potrzebny jest prawdziwy układ bloków 7/8 z obiektywu E-mount
(zrzut z analizatora logiki albo dump sesji z żywym obiektywem); sam emulator nie
ma skąd tej wartości wziąć.
