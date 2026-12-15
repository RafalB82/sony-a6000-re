# 20 — A6000 jako klient LAN: sterowanie po HTTP z aplikacji na kamerze

[19](19-sony-remote-lan.md) zostawia kamerę jako punkt dostępowy i stawia przed nią
router. Ten dokument robi odwrotnie: kamera dołącza do zwykłej sieci Wi-Fi jako
**klient**, a mała aplikacja działająca na kamerze udostępnia HTTP w LAN-ie. Bez drugiego
radia, bez NAT-u, bez bramki na kamerę.

Zmierzone na A6000, 14.12.2026, z root shella OpenMemories-Tweak oraz po ADB.
Aplikacja: [`tools/sonyhttpd/`](../../tools/sonyhttpd/).

Zasilanie aparatu z USB zamiast baterii i pomijanie ekranu trybu USB opisuje
[22](22-usb-power.md).

## 1. Po co

Smart Remote Control to jedyna rzecz, która udostępnia `:10000`, a jej uruchomienie
zabiera radio na własną grupę Wi-Fi Direct — link STA gaśnie i nie wraca (19 §8). Czyli
kamera nie może być jednocześnie klientem LAN i odpowiadać API.

Ale API to nie jedyny sposób sterowania kamerą. Aplikacja PMCA może sterować kamerą przez
Sony `CameraEx`, a jeśli ta aplikacja **nie dotyka Wi-Fi**, link STA przeżywa. W tym jest
cały trik:

| | SRC | ta aplikacja |
|---|---|---|
| Wi-Fi | tworzy grupę P2P | nietknięte |
| Adres | kamera to `192.168.122.1`, jeden klient | kamera dostaje dzierżawę DHCP z twojego LAN-u |
| Kamer na AP | jedna, bo każda jest AP-em | dowolnie wiele, wszystkie są klientami |
| Droga sterowania | HTTP API na `:10000` | własne HTTP na `:10000` |

## 2. Co działa [HW]

Aplikacja otwiera kamerę, rysuje podgląd, pokazuje OSD i odpowiada po HTTP na
`0.0.0.0:10000` z LAN-u:

| Element | Wynik |
|---|---|
| `CameraEx.open(0, null)` → `getNormalCamera()` | otwiera, widocznych `268` parametrów |
| Podgląd na `SurfaceView` | działa, po `SURFACE_TYPE_PUSH_BUFFERS` + ponawianiu (§3) |
| Odczyt parametrów | `iso-sensitivity`, `shutter-speed-nume/deno`, `aperture`, `scene-mode`, … |
| `scene-mode=manual-exposure` | zapisuje się i **trzyma**, bo sesja jest otwarta |
| ISO | `iso-sensitivity=400` trzyma się |
| Migawka | `1/125` trzyma się w M (aplikuje się chwilę po wywołaniu) |
| Przysłona | `f/5.6` osiągnięta krokami `incrementAperture`/`decrementAperture` |
| Zoom | `startZoom(0, speed)` do tele, `startZoom(1, speed)` do szerokiego, `stopZoom()` kończy; `ZoomInfo` podaje pozycję |
| Czyste HDMI | OSD zostaje na panelu: `setOSDOutput("DEVICE_ID_HDMI", "OSD_OUTPUT_OFF")` (§3) |
| Wyjście | `GET /exit` |

## 3. HDMI: OSD na panelu, czysty stream

Własna aplikacja Sony trzyma OSD poza wyjściem HDMI i nie jest to cecha jej okna: OSD jest
**osobnym wyjściem per urządzenie** w torze wyświetlania kamery i da się je przełączać
osobno. Mechanizm jest w zdekompilowanym `com.sony.imaging.app.srctrl`, klasa
`HDMIInfoWrapper`, a API potwierdziliśmy refleksją na działającej kamerze:

```java
mDisplayManager.setOSDOutput("DEVICE_ID_HDMI", "OSD_OUTPUT_OFF");
mDisplayManager.switchDisplayOutputTo("DEVICE_ID_PANEL");
```

```
setOSDOutput(String device, String mode)   OSD_OUTPUT_ON | OSD_OUTPUT_OFF
switchDisplayOutputTo(String device)       DEVICE_ID_PANEL | DEVICE_ID_HDMI | DEVICE_ID_FINDER
```

Zmierzone [HW]: `GET /disp?osd=hdmi:off` zostawia pasek statusu na ekranie kamery, a wyjście
HDMI niesie sam obraz; `osd=hdmi:on` przywraca pasek na oba. Widok Androida jest lustrzony
na każde wyjście — warstwa OSD nie.

Czego **nie** da się tym zrobić, zmierzone, żeby nie próbować ponownie:

- `controlGraphicsOutputAll(false)` jest globalne: chowa całe UI, łącznie z własnym UI
  kamery, a widoków aplikacji nie rusza.
- Instalacja przez PMCA-RE zamiast `adb` i uruchomienie z listy aplikacji Sony nic nie
  zmieniają.

## 4. Sześć rzeczy, na których to body stoi [HW]
1. **`SurfaceHolder.setType(SURFACE_TYPE_PUSH_BUFFERS)`** przed dodaniem callbacku.
   Bez tego podgląd nigdy nie startuje.
2. **Pierwsze `startPreview()` jest odrzucane** — `RuntimeException: startPreview failed`
   — i ekran zostaje ciemny. Trzeba pytać ponownie co 250 ms; u nas wstaje po kilku próbach.
3. **Otwierać przez `CameraEx`, nie przez `Camera.open()`.** Przy `Camera.open()` podgląd
   też jest odrzucany; przez `CameraEx` działa.
4. **`aperture` nie da się zapisać przez `Camera.Parameters`.** Wartość jest przyjmowana,
   ignorowana i wraca niezmieniona. Jedyna droga, która rusza przysłonę, to
   `CameraEx.incrementAperture()` / `decrementAperture()`, krok po kroku do wartości
   raportowanej przez kamerę.
5. **`zoom` też nie jest w `Camera.Parameters`** — raportuje `zoom-supported=false`.
   Steruje nim `CameraEx.startZoom(direction, speed)`: **0 w stronę tele, 1 w stronę
   szeroką**, `2` rzuca wyjątek; `stopZoom()` kończy ruch. `setZoomChangeListener`
   oddaje `ZoomInfo`, którego publiczne pola niosą `opticalPosition`,
   `opticalMagnification`, a poza końcem optycznym także stopień cyfrowy
   (`digitalZoomType=super-resolution`). Zmierzone na 16-50 PZ: `0` przy 1,0×, `100`
   przy 3,1×.
6. **`scene-mode` żyje tylko tyle, ile sesja.** Zapisane i odczytane jako
   `manual-exposure` wraca do `program-auto` w chwili zamknięcia kamery. Serwer, który
   otwiera kamerę na każde żądanie, nigdy nie utrzyma M; ten trzyma ją otwartą.

## 5. Procedura

```bash
cd tools/sonyhttpd && ./build.sh                     # aapt, javac, d8, zipalign, apksigner (v1)
adb install SonyHttpd.apk                            # zwykłe adb wystarcza; PMCA-RE niepotrzebne
adb shell am start -n com.rafal.sonyhttpd/.MainActivity
```

Klienta Wi-Fi ustawia się raz, w kamerze: OpenMemories-Tweak → *Developer → Wifi settings*
→ SSID i hasło, potem *Enable Wifi*.

Następnie z dowolnego hosta w LAN-ie:

```bash
curl http://<kamera>:10000/
curl "http://<kamera>:10000/set?scene-mode=manual-exposure&iso=400&shutter=1/125"
curl "http://<kamera>:10000/set?aperture=5.6"
curl "http://<kamera>:10000/zoom?dir=in&speed=4&ms=400"
curl "http://<kamera>:10000/osd?v=0"        # czysty obraz na LCD i w HDMI
curl http://<kamera>:10000/exit
```

## 6. Pułapki i jak wyglądają [HW]

| Objaw | Przyczyna | Naprawa |
|---|---|---|
| `camera not open (no preview surface)` | ekran jest zgaszony, więc powierzchnia nie powstaje | obudź kamerę; wake lock podtrzymuje ekran, ale nie potrafi go zapalić |
| szary, podświetlony ekran, przyciski nie reagują | proces zabity, gdy jego aktywność była na wierzchu — `mResumedActivity: null` | restart kamery; nigdy nie zabijaj procesu, użyj `/exit` |
| `am start` mówi *„Activity not started…"* i proces nie wstaje | `adb install -r` zostawił stary task | najpierw `adb uninstall`, potem instalacja |
| AP-y 2,4 GHz routera znikają wszystkim klientom | STA routera wciąż próbuje dosięgnąć AP wyłączonej kamery i radio staje | wyłącz ten STA (albo interfejs `cam`), potem `wifi reload` |
| `MENU` nic nie robi | na tym body klawisz przychodzi jako kod Sony `ScalarInput` (514), nie jako `KeyEvent` Androida | wyjście po HTTP |
| pasek aplikacji trafia do streamu HDMI | HDMI lustrzy panel, więc tytuł okna i nakładka są częścią obrazu | `FEATURE_NO_TITLE` + `FLAG_FULLSCREEN` w aplikacji, potem `/osd?v=0` |
| nakładka nadal jest w HDMI po tym wszystkim | widoki aplikacji są lustrzone na oba wyjścia. `DisplayManager.controlGraphicsOutputAll(false)` ich nie rusza, a instalacja przez PMCA-RE zamiast `adb` niczego nie zmienia | tylko `/osd?v=0`; patrz §6 |
| `pmca-console info` pokazuje inny model | body może mieć patchowaną nazwę modelu | wierz sprzętowi, nie stringowi |
| trzymanie kamery zostawia czarny ekran i martwe przyciski | otwarta sesja `CameraEx` zabiera kamerę firmware'owemu UI | oddaj body przez `/exit`, gdy chcesz fotografować ręcznie |
| body restartuje się po naciśnięciu PLAY | ta sama przyczyna: UI i sesja walczą o kamerę | j.w. |
| body wiesza się całkowicie po przekręceniu tarczy trybu — brak Wi-Fi, brak ping, nic nie odpowiada | tarcza reinicjalizuje kamerę pod otwartą sesją `CameraEx`, a serwis kamery pociąga za sobą resztę | wyjmij baterię; tryb ustaw przed uruchomieniem aplikacji i nie ruszaj tarczy, gdy działa |

## 7. Ograniczenia

- **Brak uwierzytelniania.** Endpoint odpowiada każdemu w LAN-ie. Zamykaj go `/exit` i
  trzymaj kamerę w sieci, której ufasz.
- **Aplikacja jest właścicielem kamery, gdy działa**, więc UI kamery nie da się w tym
  czasie używać. Sterowanie i podgląd są w aplikacji.
- **Start/stop nagrania nie zostało zaimplementowane.** `CameraEx` udostępnia
  `burstableTakePicture`, `cancelTakePicture`, nagrywanie interwałowe i inne przez
  interfejsy listenerów — to oczywisty następny krok, nie zmierzony wynik.
- **HDMI lustrzy panel, ale warstwę OSD da się od niego oddzielić** (§3). Pasek statusu
  to warstwa OSD i można ją wysłać tylko na panel; obraz jest lustrzony. `/osd?v=0`
  zostaje jako młotek, który usuwa pasek z obu.
- **UI kamery nie da się używać, gdy aplikacja trzyma kamerę.** Zmierzone, żeby nie
  próbować ponownie: przezroczysta aktywność nadal przejmuje przyciski; przeniesienie
  pracy do usługi w tle daje czarny ekran i martwe przyciski; otwarcie z
  `setPreview(false)` i `setInheritSetting(true)` — opcjami Sony — nic nie zmienia, a
  naciśnięcie PLAY restartuje body. Aplikacja Sony dostaje jedno i drugie, a jej manifest
  faktycznie ma aktywność obok usługi, ale odtworzenie tego układu tu nie wystarczyło.
  Traktuj aplikację jako tryb streamu: jest właścicielem kamery, `/exit` oddaje ją.
- **Tarczy trybu nie wolno ruszać, gdy aplikacja działa.** Przekręcenie jej reinicjalizuje
  kamerę pod sesją. Zmierzone dwa wyniki: `getParameters()` blokuje się na zawsze, a HTTP
  dalej odpowiada — oraz drugi raz, gdy **całe body padło**, razem z Wi-Fi: brak ping, brak
  HTTP. Watchdog (sześć sekund na wywołanie kamery) pokrywa tylko pierwszy przypadek; na
  drugi nie ma rady w aplikacji — trzeba wyjąć baterię.
- **Jedna instancja aplikacji na body**, ale właśnie to czyni kilka kamer tanimi: każda
  dostaje własny adres z DHCP, więc nic się nie koliduje i żadna bramka nie jest potrzebna.

## 8. Źródła

- `ma1co/Sony-PMCA-RE` — kanał instalacji, `updatershell`, `serviceshell`. [DOC]
- `ma1co/OpenMemories-Tweak` — root shell i ukryty ekran ustawień Wi-Fi. [DOC]
- `voxivoid/recipe-lab-sony-pmca` — działający setup podglądu
  (`SURFACE_TYPE_PUSH_BUFFERS`, pętla ponawiania co 250 ms) oraz dowód, że APK podpisany
  własnym kluczem v1 instaluje się i działa na tym body. [DOC]
- Dekompilacja `com.sony.imaging.app.srctrl` 4.31 — użycie `CameraEx`,
  `createEmptyParameters` / `createParametersModifier` i przepływ trybu ekspozycji. [DOC]
- Bezpośrednie wywołania po `adb` i `curl` do kamery, 14.12.2026. [HW]
