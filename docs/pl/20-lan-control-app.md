# 20 — A6000 jako klient LAN: sterowanie po HTTP z aplikacji na kamerze

[19](19-sony-remote-lan.md) zostawia kamerę jako punkt dostępowy i stawia przed nią
router. Ten dokument robi odwrotnie: kamera dołącza do zwykłej sieci Wi-Fi jako
**klient**, a mała aplikacja działająca na kamerze udostępnia HTTP w LAN-ie. Bez drugiego
radia, bez NAT-u, bez bramki na kamerę.

Zmierzone na A6000, 14.12.2026, z root shella OpenMemories-Tweak oraz po ADB.
Aplikacja: [`tools/sonyhttpd/`](../../tools/sonyhttpd/).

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
| Czyste HDMI | brak paska tytułu, `FLAG_FULLSCREEN`, `/osd?v=0` |
| Wyjście | `GET /exit` |

## 3. Sześć rzeczy, na których to body stoi [HW]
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

## 4. Procedura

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

## 5. Pułapki i jak wyglądają [HW]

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

## 6. Ograniczenia

- **Brak uwierzytelniania.** Endpoint odpowiada każdemu w LAN-ie. Zamykaj go `/exit` i
  trzymaj kamerę w sieci, której ufasz.
- **Aplikacja jest właścicielem kamery, gdy działa**, więc UI kamery nie da się w tym
  czasie używać. Sterowanie i podgląd są w aplikacji.
- **Start/stop nagrania nie zostało zaimplementowane.** `CameraEx` udostępnia
  `burstableTakePicture`, `cancelTakePicture`, nagrywanie interwałowe i inne przez
  interfejsy listenerów — to oczywisty następny krok, nie zmierzony wynik.
- **HDMI lustrzy panel i aplikacja nie rozdzieli obu.** Wszystko, co rysuje aplikacja,
  trafia do streamu, więc pasek statusu trzeba wyłączyć przez `/osd?v=0`.

  Zmierzone, żeby nie próbować tego ponownie: `DisplayManager.controlGraphicsOutputAll(false)`
  — wywołanie, którego używa własna aplikacja Sony — nie rusza widoków aplikacji (zostają
  na obu wyjściach), a instalacja przez PMCA-RE zamiast `adb` i uruchomienie z listy
  aplikacji Sony też nic nie zmieniają. OSD SRC nie trafia na HDMI, bo jest rysowane
  własnym torem wyświetlania kamery (`avio`) — tym samym, który stoi za *HDMI Info.
  Display* — a nie widokami Androida.
- **Jedna instancja aplikacji na body**, ale właśnie to czyni kilka kamer tanimi: każda
  dostaje własny adres z DHCP, więc nic się nie koliduje i żadna bramka nie jest potrzebna.

## 7. Źródła

- `ma1co/Sony-PMCA-RE` — kanał instalacji, `updatershell`, `serviceshell`. [DOC]
- `ma1co/OpenMemories-Tweak` — root shell i ukryty ekran ustawień Wi-Fi. [DOC]
- `voxivoid/recipe-lab-sony-pmca` — działający setup podglądu
  (`SURFACE_TYPE_PUSH_BUFFERS`, pętla ponawiania co 250 ms) oraz dowód, że APK podpisany
  własnym kluczem v1 instaluje się i działa na tym body. [DOC]
- Dekompilacja `com.sony.imaging.app.srctrl` 4.31 — użycie `CameraEx`,
  `createEmptyParameters` / `createParametersModifier` i przepływ trybu ekspozycji. [DOC]
- Bezpośrednie wywołania po `adb` i `curl` do kamery, 14.12.2026. [HW]
