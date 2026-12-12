# 17 — Emulator i ISP (praca zewnętrzna, 2026)

Ten dokument zapisuje, co drzewa **`emulators/a6000/`**, **`docs/a6000/`** i
**`mods/a6000/`** z [`ivica00/bionz-x-research`](https://github.com/ivica00/bionz-x-research)
dodają do obrazu ILCE-6000. To **receipt zewnętrzny**: maszyna i badania ISP pochodzą z
[`voxivoid/a6000-qemu`](https://github.com/voxivoid/a6000-qemu) (fork
[`Oein/a5000-emulator`](https://github.com/Oein/a5000-emulator)), z późniejszymi
wkładami [`Kagander/a6k-emulator`](https://github.com/Kagander/a6k-emulator); repo
ivica00 je mirroruje i kuratoruje. To **nie** jest badanie a6400 (CXD90045) i nie
zgłasza żadnego twierdzenia o CXD90045.

Nic tutaj nie zostało ponownie uruchomione przez autora tego repozytorium. Etykiety:

| Etykieta | Znaczenie |
|---|---|
| **[C]** | raportowane jako zaobserwowane na **prawdziwym ILCE-6000, firmware 3.21**, przez zewnętrznego kontrybutora (receipt z SHA-256 wejść) |
| **[E]** | zaobserwowane w maszynie QEMU `sony-a6000` |
| **[S]** | analiza statyczna plików 3.21; odtwarzalna offline |
| **[H]** | test hostowy dostarczonego kodu |
| **[?]** | hipoteza w źródle, jeszcze nietestowana |

Nasze dokumenty nadal są „zweryfikowane z plików”; **[C]** tutaj to *ich* dowód
sprzętowy, nie nasz.

## 1. Maszyna QEMU `sony-a6000`

Osobna maszyna QEMU dla CXD90014, zbudowana na QEMU 11.1.3. Używa modeli
`cxd90014_*`, `cxd4115_timer` i `dmp_*` z `emulators/qemu-a6400/` i dokłada płytę
a6000 oraz ~20 modeli tylko dla a6000 (NAND, DFE, DMAC/MDMA/AIF, HDMI, jog/TPU,
audio, ZIMA JPEG, AR6003 SDIO, NFC, USB host, …). Zmiany w modelach współdzielonych
są opcjonalnymi właściwościami, których domyślne wartości zachowują zachowanie a6400.

**Dwa repozytoria, dwie role.** [`voxivoid/a6000-qemu`](https://github.com/voxivoid/a6000-qemu)
to repozytorium badawcze: maszyna na QEMU **10.1.0**, mapa ISP z surowymi danymi, look
kit oraz `docs/reference/` — notatki zrobione na **ILCE-5000 (ten sam SoC, firmware
1.10)**, wprost niezweryfikowane na A6000. Drzewo ivica00 **portuje tę maszynę na QEMU
11.1.3** i dokłada późniejszą pracę Kagandera (tarcza, czujnik oka, przerwania pinów,
model DFE, długość sub-listy GPU, symulowany still capture, głośnik) oraz mody Mods menu
i PhotonBin. Czyli port jest maszyną bardziej zaawansowaną, a upstream jest źródłem
dowodów — i **adresy z jego `docs/reference/` należą do 1.10 i nie wolno ich używać dla
3.21**.

Boot jest **dwustopniowy**, jak w aparacie: loader stage-1 wykonuje zależne od NAND
obowiązki bootloadera Sony własnym stosem NAND (przekazanie MUMIN do PA `0x80000000`,
`Backup.bin` do PA z jego nagłówka, boot mode `0x51000F`, wiersze `\sabin\` z load
table `0xFA0080`, `av-cam.bin` → `0x83541000`), po czym resetuje do stockowego kernela
i initrd z NAND. **[E]**

| Obszar | Stan |
|---|---|
| Boot do ekranu zdjęciowego i MENU ze zrzutu NAND | **[E]** ekrany bit w bit między źródłowym buildem QEMU 10.1.0 a portem 11.1.3 |
| Boot z NAND zbudowanego z samego updatera (`tools/mknand_synth.py`) | **[E]** bez zrzutu na dysku; log kernela bez oopsów |
| Przyciski, tylne kółko, górna tarcza | **[E]** TPU `0xF2404000`: kanał 0 = `+0x14` (kółko), kanał 1 = `+0x114` (tarcza) |
| Karta SD | **[E]** `mmca10: p1` |
| HDMI 1080p, CEC | **[E]** konsola 1 |
| NFC → Smart Remote Embedded | **[E]** wirtualny telefon; drugi `tap` w jednej sesji kończy się timeoutem |
| Wi-Fi | **[E]** stockowy `ath6kl_sdio` na modelu AR6003. Czy A6000 ma AR6003 — **nieustalone** |
| USB | **[E]** Sony-PMCA-RE `info` raportuje firmware 3.21 |
| Głośnik | **[E]** AudioIp `0xF3420000`, odtwarzacz system-sound pod `+0x1C00`; 16 kHz mono, próbka w próbkę |
| Still capture (`-M still-capture=on`) | **[E]** firmware wykonuje własny kod capture/zapisu/Playback; payloady są zerowe, JPEG to obraz testowy, a ARW nie zawiera obrazu |
| Playback | **[E]** pojedynczy widok, następne/poprzednie, widok indeksu — dla zdjęć zrobionych przez sam emulator |
| EVF, czujnik oka | **[E]** czujnik oka to GPIO P1.6, active low; EVF nie jest modelowany |
| Power off i wybudzenie | hot resume działa, panel zostaje czarny; restart emulatora |

Czas gościa wymaga `-icount shift=0,sleep=on` (16/16 przebiegów doszło do UI z nim,
1/6 bez niego).

### Drugi tor emulacji A6000 (2026-12)

Osobny projekt w `nicolvus/a6000-fw-decomp` jest zbudowany **na tej samej linii
`a6k-emulator`** i nie jest maszyną stock 3.21:

- **GUI harness** — QEMU uruchamia `im.elf` 3.21 i rysuje prawdziwe UI (`libObj.so`
  17,4 MB, `viewUnified2..8.so`, `.uxc/.uxb/.xdb`, WindowServer/ViewSystem → `/dev/fb0`)
  z klawiaturą A6000. Nie ma modelu sensora/ISP; to warsztat, na którym powstały buildy
  Picture Profile, Film, Extra Fine i ISO.
- **Pełna maszyna** (`scripts/emu/completa.py`) — dodaje drabinkę BIS, pieczętowanie
  i reanudację WBI, kompresor `ssboot`, instalację `.dat` po USB z PMCA, Darwin FM3 oraz
  `mknand_synth`; uruchamia obrazy CFW 4.x i reprodukuje łańcuch wyłączenia CAM-418.

Czyli „pierwsza publiczna emulacja A6000” ([09](09-prior-art.md) §8) dotyczy maszyny
**stock 3.21**; tor 4.x/WBI jest późniejszy, utrzymywany przez nicolvusa, a jego dowody
i granice są w [18](18-cfw-wbi-film-wideo.md) §7.

**Update 2026-12-11.** Tor 4.x nie jest już tylko eksperymentem: wgrywa `.dat`
po wirtualnym kablu USB (5 % → 100 %, `Done`), pozwala drabince BIS zapieczętować własne
`WBI1`, uruchamia CFW do ekranu zdjęciowego i robi zdjęcie (testowy JPEG 6000×4000), a do
tego niesie audyt wierności per podsystem — 20 wierszy, 0 `DIFIERE`, 2 `NO_VERIFICADO`
(`docs/reports/emu-fidelidad.md`) — i rejestr rozbieżności (`docs/emu/DIVERGENCIAS.md`).
Audyt mówi wprost o granicach: z jedenastu podsystemów **żaden nie jest kompletny**,
osiem jest częściowych, a **sensor/ISP i wideo to zaślepki po stronie hosta** — w
emulatorze „zdjęcie” to JPEG hosta, a klip nagrywa `ffmpeg`. Czyli PASS w emulatorze
przewiduje kamerę dla rozruchu, pieczętowania WBI, `Backup`/NVRAM, ramki magistrali
obiektywu i układu NAND, a **nie** przewiduje niczego o Film, ziarno, NR, OpenGate i
wideo. Stąd ich zasada: PASS w emulatorze jest konieczny, ale niewystarczający.

### Czego brakuje syntetycznemu NAND

Updater nie niesie danych konkretnego egzemplarza: chronionych właściwości
kalibracyjnych `Backup.bin` (atrybut `0x02`: tablice korekcji obrazu, serial USB
`0x00e70031`, dane Wi-Fi Direct `0x013e0016`–`0x013e0018`, zakres kanałów WLAN
`0x0147*`), `/setting/psd.bin` (kalibracja AF fazowego, zapisywana tylko przez
fabryczne `A_PSD_DATA_WRITE`), rdzenia updatera (`nflasha1`) i danych właściciela.
Handler `psd.bin` dla kodu `0x63` to av-cam `0x4378947C` (magic `PF`, XOR słów = 0),
który przekazuje obraz do `CameraOnDemandSaver.so`; av-cam czyta go przy podłączeniu
obiektywu. **[S]**

Jedna korekta do upstreamu: jego README twierdzi, że updater 3.21 nie ma żadnego
ogólnego `Backup.bin`. To prawda dla *per-unit* magazynu ustawień, ale updater niesie 11
kompletnych fabrycznych plików `Backup.bin`, po jednym na region
([04](04-ustawienia.md)), a `mknand_synth.py` z ivica00 używa tego szablonu — dlatego
maszyna startuje bez żadnego zrzutu.

## 2. Mapa ISP (blok CamCore CC)

Blok rejestrów CamCore CC to fizyczne **`0xF3200000`**; av-cam (VA = PA −
`0x40000000`, ładowany pod PA `0x83541000`) sięga do niego przez liście dostępowe
postaci `add.w r0,r0,#0x15xxx; ldr/str`. Z Linuksa `/dev/mem` + `mmap` czyta i pisze;
`read()` na MMIO zawodzi czysto. Każdy zapis to tylko RAM/SRAM.

| Zasób | Adres | Stan | Uwagi |
|---|---|---|---|
| Gamma, 96 × u32 | `0xF3215300` | **[C]** | zapis zmienia live view i zapisany JPEG; aparat przepisuje ją na zdarzenia (start wideo, zmiana trybu/stylu), a nie ciągle |
| Matryca kolorów, 9 × s16 Q10 | `0xF321550C` | **[C]** | stock Standard `[[1292,-180,-88],[-44,1340,-272],[-24,-108,1156]]`; wiersze sumują się do 1024; zamiana R↔B dowodzi, że działa na żywo |
| Saturacja (cztery gainy chromy) | `0x156ac/b0/bc/c0` (+ `0x15600`) | **[C]** | 0 = mono, ~64 słaby kolor, ~95 neutralnie, ~200 mocno |
| Ostrość | `0x15c14`, `0x15c18` (4 bity) | **[C]** | 12 = Standard 0; 0 = wyraźnie miękko |
| Gainy balansu bieli | `0x11900` = R, `0x11908` = B | **[C]** | WB jest stosowany **przed** matrycą; presety ruszają oba |
| DRO (BDRO) | blok `0xF3040000`, bufory DDR pod `0xF3040128…` | **[C]** że tam jest | osobny stopień, nie w bloku CC; przy własnych lookach trzymać DRO Off |
| 3D LUT | banki `0x17000…0x17800`, bracket `0x15d40` | **[S]** | writer znany, nigdy nie zapisany; w testowanych stylach to identity/flagi |
| Kandydat 2D/hue LUT | `0x16200…0x16dff` | **[?]** | zmienia się ze sceną/AE, nie ze stylem |

Writery do zamrożenia (patch RAM `bx lr`, przywracane na revert), z oryginalnymi
bajtami dla 3.21:

| Część | PA (VA − `0x40000000`) | Oryginał | Patch |
|---|---|---|---|
| writer gammy | `0x83b67414` | `00 f5 a8 30` | `70 47 a8 30` |
| setter matrycy | `0x83b675e0` | `70 b5 0c 46` | `70 47 0c 46` |
| setter saturacji `43b69312` | `0x83b69312` | `70 b5 0d 46` | `70 47 0d 46` |
| setter ostrości `43b68c88` | `0x83b68c88` | `70 b5 0d 46` | `70 47 0d 46` |
| setter WB `43b665b6` | `0x83b665b6` | `70 b5 0c 46` | `70 47 0c 46` |

Metoda warta skopiowania: przed diffem dwóch stanów aparatu zrobić **kontrolny
snapshot** (ten sam stan, dwa razy). W opublikowanych zrzutach 870 słów z
`0x16000…0x16dff` oraz bloki `0x15700` i `0x15b00` zmieniają się bez dotknięcia
czegokolwiek (stan AE/AWB/sceny); prawdziwymi parametrami stylu były tabela gammy,
matryca i bank 3D LUT #3. Bez kontroli te tabele wyglądają jak dane stylu.

Liczby powyżej odtwarza się z surowych danych upstreamu:
`docs/data/isp_regs_static_live.tsv` (415 accessorów), `isp_live_dump.txt` oraz zrzuty
kontrolne/diffy w `docs/data/snaps/` (w `voxivoid/a6000-qemu`, commit `62cf3bc`).

Nie znaleziono w skanowanych stronach: siły odszumiania high-ISO (prawdopodobnie
software `KKNR`/`CCNR`/`LFNR` albo tabela w DDR), poziomu czerni, formatu siatki
3D LUT, kolejności matryca/gamma.

## 3. Mody potwierdzone na prawdziwym A6000 (3.21)

Tylko RAM: nic nie trafia do flasha, a cykl zasilania przywraca stock.

| Mod | Co robi | Dowód |
|---|---|---|
| **Mods menu** (`mods/a6000/mods_menu`) | dodaje wiersze do własnego MENU Sony, Setup strona 6, dopisując `CmnViewSettingNode` i kierując pięć slotów vtable `CmnViewProcessDataMgr` na handlery | **[C]** wszystkie trzy wiersze się pokazały; revert przywraca każdy bajt |
| **Look** (`mods/a6000/look`) | LogC3/AWG3, S-Log2, Black & White, Classic Chrome — gamma i/lub matryca kolorów w ISP | **[C]** LogC3: `applied=LogC3 err=0 froze_gamma=1 froze_mtx=1`; S-Log2, B&W i Chrome sprawdzone tylko w emulatorze, nie w JPEG-ach z aparatu |
| **PhotonBin 6MP** (`mods/a6000/photon_bin_6mp`) | hook na `dcf_Lib::WriteRawFile` (libmpr `+0x381a18`), 6048×4024 cRAW → 3008×2008 14-bit | **[C]** 3 klatki; ARW 12 484 608 B; RAW po binningu vs JPEG aparatu r = 0,988 |

Ustalenia transportowe, które kosztowały czas i warto je zachować: busybox
`telnetd` trzyma shell zamkniętego połączenia (jedna komenda na połączenie bez
`exit` zostawiła ~470 shelli i aparat nie mógł forknąć); surowy telnet psuje bajty
NUL/`0xFF`, więc binaria idą przez `adb`; `adb shell` to uid 2000 i nie czyta
pamięci im.elf, więc komendy root zostają na telnecie; `/android` to tmpfs z tylko
4–35 MB wolnego.

`docs/a6000/MODS_SURVEY.md` sprawdza każdy mod a6400 względem A6000: dotykowe menu i
Silent Shutter są niemożliwe (brak sprzętu), hooki PerfFix działają, ale nie dają
widocznego efektu, hook capture WiFiSync jest odtworzony bit w bit, a ścieżka AP
5 GHz niezweryfikowana; 60 fps LCD / S-Log3 / UVC / open gate nie mają odpowiednika
na A6000.

## 4. Kontrakty sprzętowe przydatne poza emulatorem

Większość z nich wyszła z dopasowania emulatora do firmware; żadnego nie ma w service
manualu:

| Kontrakt | Wartość | Dowód |
|---|---|---|
| Przerwanie DFE | GIC 136; ISR av-cam `436CF279`; źródło pending czytane/pisane pod `0xFC01FF00` | **[S]** |
| Jednostki P2S DFE | źródła 0/1 = `0xFC088000` / `0xFC089000`; źródła 2–13 nie są napędzane | **[S]** |
| Generatory synchronizacji DFE | poll bitu 0 `+0x10` pod `0xFC0A1100…`, `0xFC099100`; „Last frame is not started", gdy ustawiony | **[S]** |
| Kółko / górna tarcza | TPU `0xF2404000`, liczniki JogTpu pod `+0x14` / `+0x114`; kółko = 4 zliczenia na press | **[E]** |
| Czujnik oka | GPIO P1.6, active low → klawisz `0x708B` = 1 | **[S]** |
| Głośnik | AudioIp `0xF3420000`: ring base/size `+0x1C00/+0x1C04`, start/end `+0x1C0C/+0x1C18`, komenda `0xF1`, kick bit `+0x1C60`; pliki to bloki 32-bajtowe, mono 16 kHz | **[S]** |
| Rdzenie SA DSP | `0xF34A0000` / `0xF34B0000` / `0xF34C0000` / `0xF35C0000`, IRQ 51–66, komendy JPEG ZIMA `0x11/0x13/0x16/0x18/0x19/0x1A` | **[S/E]** bazy i ID pochodzą ze współdzielonego modelu CXD90014; na A6000 emulator ćwiczy tylko ścieżkę JPEG fill/encode/decode |
| HLE obiektywu E-mount | handshake P5.4 / P2.11 / P0.5 / P2.10, UART1 750 kbaud przez MDMA, ramka `F0 \| u16 len \| type \| b4 \| blocks \| u16 sum \| 55`, długości bloków z tabeli av-cam `0x43ED86E0` | **[S] build referencyjny (a5000 1.10)** — port do maszyny A6000, ale obiektyw **nie był ponownie sprawdzany na A6000**; adresy są z 1.10 i nie zostały odnalezione w 3.21 |

Model obiektywu odpowiada tylko na bloki startowe `01 07 08 09 0a 0b 0d 10`, co
wystarcza, by aparat przyjął obiektyw **na ciele referencyjnym (a5000 1.10)**;
periodyczne ramki type-1 (bloki 5/6), które niosą focus/zoom/aperture, nie są tam
nigdy zamawiane, bo zadanie AE control/apply w av-cam nie jest planowane. Dlatego
aperture i F-number zostają nieraportowane. Czy te same długości bloków obowiązują na
A6000 — nie sprawdzono.

## 5. Granice

- **Ten tor to tylko 3.21.** Każdy adres dotyczy tego builda; 3.25/3.30 (nasze dokumenty
  12–14) nie są pokryte, a mody żyją tylko do wyłączenia zasilania (brak SD auto-boot dla
  A6000). Osobna maszyna 4.x/WBI to inny projekt — zakres, buildy i granice w
  [18](18-cfw-wbi-film-wideo.md) §11; nie rozszerza żadnego twierdzenia z tego dokumentu.
- **Brak modelu sensora, ISP i capture.** Mapa ISP jest zmierzona na aparacie, nie
  emulowana; still capture jest symulacją, a jego ARW nie zawiera obrazu.
- **Brak wykonania `sabin`.** Rdzenie SA to modele HLE z hookiem komend ZIMA.
- **Brak analizy `dfe.bin`** — to zostaje dokumentem [05](05-dfe.md) tego repo;
  emulator modeluje tylko stronę SoC łącza DFE.
- **Notatki referencyjne to ILCE-5000 1.10.** `docs/reference/` upstreamu (40+ dokumentów,
  ~1,4 MB: boot, protokół NAND, łącze sub-micro, sensor/ISP, LIVEVIEW, USB, Wi-Fi, GPU,
  still capture) powstało na bliźniaczym modelu i jest wprost niezweryfikowane na A6000;
  jego adresy firmware są błędne dla 3.21. Fakty sprzętowe traktować jako punkt wyjścia,
  nigdy adresy.
- **Brak flashowania i zapisów NAND** w aparacie; NAND emulatora to snapshot
  read-only, a zrzut NAND zawiera dane osobowe.
- Licencje: kod maszyny to **GPL-2.0-or-later**; dokumentacja upstreamu to
  **CC BY 4.0** (README look kitu w mirrorze mówi MIT, a repo ivica00 jest MIT).
  Cytować z atrybucją; kodu GPL nie wciągamy do tego repo (MIT).

## 6. Co to zmienia w naszych dokumentach

| Dokument | Zmiana |
|---|---|
| [09](09-prior-art.md) §5/§8 | „Emulacja A6000 w QEMU — nie zrobiona" przestaje być prawdą |
| [10](10-pytania-otwarte.md) | punkt 7 (ID komend E-mount) częściowo rozwiązany; punkt 8 (QEMU) zamknięty; punkt 4 (log DFE) nie |
| [07](07-obiektywy.md) §3 | drugie odczytanie layoutu ramki (długość + suma, nie CRC16) — zweryfikować, zanim zaufa się jednemu z nich |
| [05](05-dfe.md) | adresy DFE po stronie SoC: przerwanie, P2S, generatory synchronizacji |

## 7. Kontrola wejść

Receipt podaje SHA-256 tego samego wydania 3.21, którego my użyliśmy. Hash `.dat`
zgadza się z naszym dokładnie (`29aef21a…892f`), choć oni wycięli go z wrappera
`.exe`, a my użyliśmy `.dmg`; sam `.exe` to `0c3e61b0…5d57`. Ich zabootowany
`vmlinux.bin` (`nflasha3`) to `1ad249a2…5053`, a gość raportuje kernel
`3.0.27_nl-rt106`. Emulator i to repozytorium patrzą więc na ten sam firmware —
i to czyni adresy [C] powyżej użytecznymi tutaj.

## 8. Źródła

- `ivica00/bionz-x-research`: `emulators/a6000/`, `docs/a6000/`, `mods/a6000/`,
  `docs/evidence/external-a6000-{emulator,mods}/`, `src/a6400/targets/bodies/ilce_6000.py`.
- `voxivoid/a6000-qemu` commit `62cf3bc` (QEMU 10.1.0) — źródło maszyny, mapa ISP
  **i jej surowe dane** (`docs/data/isp_regs_static_live.tsv`, `docs/data/snaps/`),
  look kit, `A6000_ROADMAP.md`, `AI_WORKFLOW.md` oraz notatki ILCE-5000
  `docs/reference/` (1.10, niezweryfikowane na A6000).
- `Kagander/a6k-emulator` — tarcza, czujnik oka, przerwania pinów, model DFE, długość
  sub-listy GPU, symulowany still capture, głośnik.
- `Oein/a5000-emulator` base commit `6ad36bd` — modele urządzeń, z których maszyna wyrosła.
- `ma1co/OpenMemories-Tweak` i `ma1co/Sony-PMCA-RE` — root shell na aparacie i backend
  USB używany przez emulator.
- `nicolvus/a6000-fw-decomp` — drugi tor: GUI harness i pełna maszyna 4.x/WBI
  ([18](18-cfw-wbi-film-wideo.md)).
