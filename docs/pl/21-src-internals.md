# 21 — Wnętrze Smart Remote Control Sony'ego

`com.sony.imaging.app.srctrl`, wersja 4.31, wyciągnięta z kamery i zdekompilowana jadxem:
1 794 klas, 223 965 linii, z czego większość to wspólny framework aplikacji Sony. Ten
dokument to mapa, która umożliwiła [20](20-lan-control-app.md): czym aplikacja jest, skąd
bierze klawisze, jak rysuje i czego naprawdę używa, żeby ruszać kamerą.

## 1. Kształt

| Część | Czym jest |
|---|---|
| aktywność `SRCtrl` | `Theme.Transparent`, pełnoekranowy `FrameLayout`, UI zdjęciowe |
| `OrbAndroidServiceEx` | własna usługa, hosting serwera HTTP (`ServerBuilder(port)`, port 10000) |
| `webapi/` (57 plików, 18 295 linii) | Camera Remote API: `SRCtrlServlet`, `Name`, dostępność, callbacki |
| `shooting/` (55 plików, 4 109 linii) | maszyna stanów: EE, capture, S1-on, AF, samowyzwalacz, interwał |
| `base/shooting/` (306 plików, 54 103 linii) | wspólny framework zdjęciowy Sony, używany też przez inne aplikacje |
| `HDMIInfoWrapper`, `DisplayModeObserver` | tor wyświetlania: OSD per urządzenie, informacje HDMI |

To nie jest cienki pilot: to **UI kamery** o tym samym kształcie co własne UI aparatu, z
doklejonym API. Dlatego na ekranie widać tylko jego ikonę (własny element OSD), a obraz
i parametry też są jego.

## 2. Klawisze

Framework dostarcza **zwykłe `KeyEvent`**; fizyczny klawisz to `event.getScanCode()`. Na
sprzęcie dyspozytor przepuszcza zdarzenia nietknięte (`KeyDispatchForSyskaku` →
`superDispatchKeyEvent`); wariant `QEMU` tylko przepisuje kody emulatora na te same scan
cody.

Autorytatywna tablica to `AppRoot.USER_KEYCODE` (74 stałe). Te, które mają znaczenie:

| Kod | Nazwa | Kod | Nazwa |
|---|---|---|---|
| 514 | MENU | 522 / 523 | SHUTTLE prawo / lewo (pokrętło tylne) |
| 515 | MOVIE_REC | 525 / 526 | DIAL1 prawo / lewo (pokrętło górne) |
| 516 / 518 | S1_ON / S2_ON (połowa / pełne wciśnięcie) | 528 / 529 | DIAL2 prawo / lewo |
| 520 | FN | 620 | EV_DIAL_CHANGED |
| 608 | DISP | 621 | IRIS_DIAL_CHANGED |
| 513 / 229 | SK1 / SK2 | 610 / 611 | ZOOM_LEVER tele / szeroko |
| 232 | CENTER | 595 | DELETE (kosz) |

`ScalarInput.getKeyStatus(code)` podaje stan wciśnięcia dla tych, które są przełącznikami,
a nie zdarzeniami (kliki i obroty).


### Co robi to body naprawdę [HW]

Zmierzone na A6000 ze zwykłą aplikacją (wgraną po ADB) trzymającą kamerę:

- Klawisze **dochodzą** jako zwykłe `KeyEvent`, a fizyczny klawisz jest w
  `event.getScanCode()`. Logger pokazuje tarczę górną jako 525/526, a pokrętło z tyłu jako
  528/529.
- **Tarczę górną obsługuje też firmware**: kręcenie nią zmienia przysłonę nawet wtedy, gdy
  to aplikacja ma kamerę. Aplikacja mapująca 525/526 dodatkowo ruszyłaby przysłoną dwa razy.
- **Pokrętła z tyłu nie obsługuje nikt**: 528/529 przychodzą i nic się nie dzieje, więc
  mapuje je aplikacja (migawka, przez `CameraEx.incrementShutterSpeed`/`decrementShutterSpeed`).
- `MENU` też dociera jako `KeyEvent`, ale aplikacja czyta je jako poziom przez
  `ScalarInput.getKeyStatus(ISV_KEY_MENU)` i przełącza OSD na zboczu.
- **Liczniki obrotów się nie ruszają**: `ISV_DIAL_KURU_CLOCKWISE`, `ISV_DIAL_1_CLOCKWISE`
  i ich odpowiedniki przeciwne stoją na 0, mimo kręcenia. Polling ich — tak, jak sugeruje
  tablica statusów w `AppRoot` — nic nie daje na tym body; źródłem są zdarzenia.

## 3. Co naprawdę rusza kamerą

Settery API nie sięgają do firmware'u. Idą przez rodzinę proxy:

```
SRCtrlServlet.setIsoSpeedRate(iso)
  -> CameraProxyIsoNumber.set(iso)
     -> new OperationRequester().request(26, HandoffOperationInfo.CameraSettings.ISO_NUMBER, iso)
        -> StateController.getReceiver().mHandler.sendMessage(...)   // własny proces
```

`OperationRequester` wysyła komunikat do **własnej** maszyny stanów i czeka na wynik,
czyli to aplikacja aplikuje zmianę — przez `CameraEx`, dokładnie jak aplikacja z
[20](20-lan-control-app.md). Różnica jest tylko w tym, że aplikacja Sony jest
jednocześnie właścicielem stanu zdjęciowego i UI.

## 4. Wyświetlanie

`HDMIInfoWrapper` decyduje, co niesie HDMI:

```java
if (Settings.getHDMIOSDOutput() == 0) {                  // menu: HDMI Info. Display = OFF
    mDisplayManager.setOSDOutput("DEVICE_ID_HDMI", "OSD_OUTPUT_OFF");
    mDisplayManager.switchDisplayOutputTo("DEVICE_ID_PANEL");
}
```

OSD jest **wyjściem per urządzenie**, nie globalną warstwą — dlatego nakładka aplikacji
zostaje na panelu i nie trafia do streamu. `controlGraphicsOutputAll(false)` — drugi
kandydat — jest globalne i widoków Androida nie rusza; pomiar w
[20 §3](20-lan-control-app.md).

## 5. Co odtworzono, a czego nie

| SRC | To repozytorium |
|---|---|
| podgląd przez `CameraEx` | tak, `SurfaceView` + `SURFACE_TYPE_PUSH_BUFFERS` + ponawianie |
| OSD z ISO / migawką / przysłoną / zoomem | tak, jedna linia, własne wartości |
| sterowanie HTTP na `:10000` | tak, `/params`, `/set`, `/zoom`, `/disp` |
| OSD na panelu, czyste HDMI | tak, `setOSDOutput("DEVICE_ID_HDMI", "OSD_OUTPUT_OFF")` |
| klawisze: pokrętło i tarcza | tak, po scan code: 522/523 migawka, 525/526 przysłona |
| klawisze: MENU / DISP | tak, przełącza OSD |
| klawisze: S1/S2, AF, samowyzwalacz, interwał | nie — niepotrzebne do streamu |
| własne menu kamery i tryby scen | nie — to UI aparatu, nie pilot |

## 6. OSD

Nakładka na ekranie to trzy strefy, składane z `res/layout/shooting_parts_sid_*` i 133
klas widgetów w `base/shooting/widget`:

| Strefa | Widgety |
|---|---|
| stopka | `AFIndicator`, `ShutterSpeedView`, `ApertureView`, `ExposureAndMeteredManualView`, `ISOSensitivityView`, `AELView`, `NDFilterFeedbackIcon` |
| pasek informacyjny | `MediaInformationView`, `StillImageAspectratioIcon`, `StillImageSizeIcon`, `StillImageQualityIcon`, `MovieFramerateIcon`, `MovieBitrateIcon`, `MovieFormatIcon` |
| nakładka | `GridLine`, `MeteringModeCircleView`, `MovieRecStateIcon`, `MovieRecTimeIcon`, `DigitalLevelView`, `ZoomBar`, `RemoteControlIcon`, … |

`RemoteControlIcon` to ten znaczek „aparat z pilotem", który pojawia się na czas sesji —
ikona, przez którą aplikacja wyglądała, jakby jej w ogóle nie było na ekranie.

Co rysuje to repozytorium: jedną linię stopki — ISO, migawkę, przysłonę, kompensację
ekspozycji, literę trybu i pozycję zoomu — wszystko z parametrów, które da się odczytać.
Widgety mediów, jakości, formatu filmu, siatki i poziomicy nie są odtworzone: karmi je API
mediów i sprzętu Sony, nie `Camera.Parameters`.

## 7. Gdzie te aplikacje nie mogą się spotkać

Aplikacja trzymająca `CameraEx` zabiera kamerę firmware'owemu UI: ekran czernieje,
przyciski przestają działać, a PLAY potrafi zrestartować body. Aplikacja Sony tego nie
unika — ona **jest** UI, więc nie ma kamerze czego zabierać. Zmierzone, szczegóły w
[20 §6](20-lan-control-app.md).

## 8. Źródła

- `com.sony.imaging.app.srctrl` 4.31, dekompilacja jadx 1.5.1 (APK wyciągnięte po ADB). [HW]
- `AppRoot.USER_KEYCODE`, `AppRoot.KeyDispatchForSyskaku/ForQEMU`, `OperationRequester`,
  `CameraProxy*`, `HDMIInfoWrapper`, `DisplayModeObserver` — odczytane z tej dekompilacji.
- Zrzuty refleksji `CameraEx`, `DisplayManager`, `ZoomInfo` z kamery. [HW]
