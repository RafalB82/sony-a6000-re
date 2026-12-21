# 99 — Źródła i wiarygodność

Skala: **A** = źródło pierwotne (kod, oficjalna dokumentacja, plik przez nas
zweryfikowany), **B** = wtórne, ale staranne, **C** = opis społeczności,
**D** = pojedyncze niezweryfikowane źródło — traktować jako hipotezę.

## A — pierwotne

| Źródło | Do czego użyte |
|---|---|
| Firmware Sony `Update_ILCE6000V321` / `ILCE6300V201` | wszystko o partycjach, ustawieniach, DFE, DSP |
| Sony **SERVICE MANUAL LEVEL 3** — `ILCE-6000/6000L/6000Y`, `ILCE-6300/6300L/6300M` | identyfikacja układów (`IC6200 = CXD90027GF`, `IC9012 = CXD4236-1GG`, `IC5700 = MB9AF004BGL`) |
| `ma1co/fwtool.py` | unpack/pack, definicje crypterów, baza modeli `devices.yml` |
| `ma1co/Sony-PMCA-RE` | parser `Backup.bin`, updatershell, `usbshell.cpp`, `updaterbody.cpp` |
| `ma1co/OpenMemories-Platform` | `api/backup.cpp` (ID właściwości), `api/tweaks.cpp` (wartości) |
| `ma1co/OpenMemories-Docs/hardware.rst` | rodziny SoC/DFE/kodek/power IC, uwaga o µITRON |
| `ma1co/SA-DSP` | specyfikacja procesora do Ghidry dla `sabin` |
| `ma1co/qemu`, `ma1co/OpenMemories-CI` | infrastruktura emulacji firmware |
| `erik-smit/nex-hack` | implementacja C repack/encrypt firmware |

## B — wtórne, staranne

- **wiki nex-hack** (`personal-view.com/faqs/sony-hack/*`, przez Wayback):
  `fwtool`, `fwencryption`, `nex6-av-cam.bin-reversing`.
  Pierwszorzędne od autorów narzędzi, ale niekompletne.
- **Wikipedia „Bionz"** — parowanie układów per model; artykuł ma zastrzeżenia o braku
  źródeł i miesza konwencje nazewnicze („CXD90027GF SoC" vs CXD90014 u OpenMemories).
- **iFixit, teardown a7R II** — identyfikacja `CXD4236-1GG`.
- **`voxivoid/recipe-lab-sony-pmca`** — zweryfikowana mapa ID ustawień A6000, z opisaną
  metodą; jeden autor, ale metodyka przejrzysta.
- **`CHIZI11/sony-a6000-shutter-count-re`** (sprawdzone 2026-12-21) — oczyszczone notatki
  o liczniku migawki ILCE-6000 3.21: właściwość Backupu `0x01850005` (256 B, `attr=0x0a`),
  `+0x20` `uint32` LE = zdarzenia mechanicznych kurtyn (EFCS Off +2/klatkę, EFCS On
  +1/klatkę), zgodne z EXIF `ShutterCount`/`ShutterCount2` przed zdjęciem; `+0x24` rośnie
  o +1/klatkę; `0x003c032d`/`0x003c0339` wykluczone jako liczniki mediów. Zawiera
  odwracalny test zapisu i protokół bezpieczeństwa. Zewnętrzny wynik `[HW]` z **jednego**
  egzemplarza 3.21, niepowtórzony tutaj niezależnie; offline'owy korpus domyślnych 3.21
  potwierdza istnienie właściwości (256 B, `attr=0x0a`, wyzerowana). Patrz
  [04](04-ustawienia.md) §3.
- **`ivica00/bionz-x-research`** — clean-room emulacja i mody BIONZ X/XR. Materiał A6000
  (`emulators/a6000/`, `docs/a6000/`, `mods/a6000/`) to **receipt zewnętrzny** od
  `voxivoid` i `Kagander`, z etykietami dowodu per twierdzenie i SHA-256 wejść.
  Kod maszyny GPL-2.0-or-later; dokumentacja upstreamu CC BY 4.0 (README look kitu
  w mirrorze mówi MIT); zero twierdzeń o CXD90045. Patrz [17](17-emulator-i-isp.md).
- **`voxivoid/a6000-qemu`** (commit `62cf3bc`) — maszyna QEMU ILCE-6000, mapa rejestrów
  ISP **z surowymi zrzutami i tabelami accessorów** oraz look kit `/dev/mem`; fork
  emulatora a5000 Oeina. Jego `docs/reference/` to notatki **ILCE-5000 1.10**, wprost
  niezweryfikowane na A6000, z adresami firmware dla 1.10.
- **`Kagander/a6k-emulator`** — tarcza sterująca, czujnik oka, przerwania pinów, model
  DFE, długość sub-listy GPU, symulowany still capture i głośnik; fork voxivoida.
- **`Oein/a5000-emulator`** — bazowe modele urządzeń (SMAPH/P3D, pre-routing przerwań,
  bring-up `im.elf`), z których maszyna A6000 wyrosła.
- **`nicolvus/a6000-fw-decomp`** — linia CFW 3.93–4.35 (WBI, film, wideo) i drugi tor
  emulacji: GUI harness dla `im.elf` 3.21 oraz pełna maszyna 4.x/WBI zbudowana na
  `a6k-emulator`. Jedna kamera, raporty po hiszpańsku z etykietami
  `MEDIDO`/`VERIFICADO`/`INFERENCIA`; własny kod i dokumentacja MIT, firmware Sony poza
  repo. Patrz [18](18-cfw-wbi-film-wideo.md).

## C — społeczność

- LinuxGameCast / Hackaday (2022-11-25) — clean HDMI na A5000 przez
  `bk.elf w 0x01070a47 00`. Zweryfikowane lokalnie na domyślnych A6000.
- Wątki dpreview / EOSHD / DVXuser — kontekst XAVC S, przegrzewanie przy 4K, historia firmware.

## D — pojedyncze źródło, niezweryfikowane

- `CliffVale/sony-a6000-firmware-research` — metodologia zrzutu poprawna i poprawne
  offsety *startów* partycji, ale: tabela „byte-identical" policzona z zaokrąglonych
  megabajtów, mapa regionów myli rozmiar obrazu z rozmiarem partycji, „trailing
  187,47 MB" błędne, CXD90014 nazwany Qualcommem. Używać wyłącznie jako listy kontrolnej.
- `docodethatmatters.com` „research" (2026-08) — sam opisuje się jako „mostly automated
  researched reviewed"; miesza A6000 z A6400.

## Artefakty przywoływane, ale nie redystrybuowane tutaj

| Artefakt | Skąd |
|---|---|
| `Update_ILCE6000V321.dmg` | wsparcie Sony (ILCE-6000, v3.21) |
| `Update_ILCE6300V201.exe` | wsparcie Sony (ILCE-6300, v2.01) |
| Service manuale (LEVEL 2 / LEVEL 3) | archiwum iFixit, photo-parts.com.ua |
| APKi PlayMemories | `archive.org/download/sony-playmemories-camera-apps` |
| Dumpy E-mount z analizatora | `github.com/Entropy512/sigrok-dumps`, `lens_mounts/sony_emount/` |
| Wejścia emulatora ILCE-6000 (updater, opcjonalny zrzut NAND) | updater ze wsparcia Sony; emulator buduje NAND z niego samego (`mknand_synth.py`); zrzut jest osobisty i nigdy nie trafia do repo |
| Strona projektu OpenMemories | `openmemories.github.io`, `openmemories.readthedocs.io` |

## Skróty plików, na których pracowaliśmy

```
Update_ILCE6000V321.dmg
  844349ff7edddc294c0fddd90a454848eeda8987b6bf043c9757982b3a42ba3e

FirmwareData_ILCE6000V321.dat
  29aef21ab9b5c2e98388974ac9749c2cbfb1815273b444e62f2e41398aa8892f

dfe/dfe.bin (z rozpakowanego drzewa)
  fc4e314db24a72d584bd8795bd8f1144b003c97c390cb143d09b840b38bf9fcd

Update_ILCE6300V201.exe
  8c850f7d5cf6b6717f2e99ca6c7ff38ecbc59745ec0ebdea1833b63f9b76d1d1

Update_ILCE6000V321.exe (to samo wydanie 3.21, wrapper .exe — niezależna kontrola)
  0c3e61b03daafa469f4dfcb04decf0983088e609d7c32a29f356dab57ce45d57
  → FirmwareData_ILCE6000V321.dat to 29aef21a…892f, jak wyżej
```

Te skróty pozwalają potwierdzić, że patrzy się na te same dane wejściowe.
