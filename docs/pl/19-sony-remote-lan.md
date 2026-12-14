# 19 — Sony ILCE-6100: sterowanie przez LAN za darmo, na istniejącym routerze OpenWrt (2026-12)

Ten dokument różni się od 01–18. Dotyczy **modelu bliźniaczego, a6100**, i jest pierwszą
sekcją w repozytorium, której główne twierdzenia **sprawdzono na fizycznym sprzęcie**
14.12.2026. Etykiety dowodów: **[HW]** = wykonane na kamerze i routerze tego dnia;
**[DOC]** = z publicznych materiałów Sony (help guide / API); **[INFER]** = wywnioskowane
z tych dwóch źródeł. Bez zrzutów firmware, bez dekompilacji, bez modyfikacji kamery.

Efekt praktyczny: a6100 siedzący we własnej sieci `DIRECT-xxxx` jest osiągalny ze
zwykłych hostów LAN, a jego ustawienia ekspozycji i zoom napędu można czytać i zmieniać
przez HTTP. Nie kupiono i nie doinstalowano niczego.

> **Dlaczego to powstało.** Tryb „Steruj smartf." zamienia aparat w punkt dostępu Wi-Fi z
> **jednym klientem** — zwykle telefonem. Komputer, NAS, timer ani skrypt w LAN nie mają
> do niego dostępu. Znane obejścia coś kosztują: USB Wi-Fi do komputera, drugie urządzenie,
> przekaźnik w chmurze albo telefon trzymany jako most. Tymczasem router, który i tak
> obsługuje tę sieć, potrafi zrobić to samo: podłączyć się do AP kamery jako klient i
> zNAT-ować ją do LAN. **Koszt sprzętu: 0 zł.** Żadnego nowego portu, żadnej nowej skrzynki,
> żadnej zależności od telefonu, żadnej usługi wystawionej na internet.

---

## 1. Topologia

```
   LAN 192.168.100.0/24                 własna sieć Wi-Fi kamery
   ┌──────────────────┐                 ┌────────────────────────┐
   │ zimaboard .117   │                 │ ILCE-6100              │
   │ NAS itp.         │                 │ AP DIRECT-xxxx, kan. 6 │
   └────────┬─────────┘                 │ IP 192.168.122.1       │
            │  Ethernet                │ API HTTP na :10000     │
   ┌────────▼──────────────────┐        └────────▲───────────────┘
   │ Router OpenWrt .4        │   STA (wlan)    │
   │ strefa lan ──forward──▶ strefa cam         │
   │ NAT/masquerade na cam     ├────────────────┘
   └───────────────────────────┘
```

Kamera **nie** dołącza do LAN jako klient — to router dołącza do jej AP. Bez bridge'a,
bez VLAN, bez zmiany adresacji LAN. LAN zostaje `192.168.100.0/24`, strona kamery to
osobna sieć routowana z NAT-em.

## 2. Strona OpenWrt — co faktycznie skonfigurowano

Sprzęt: **Banana Pi BPI-R4**, OpenWrt `25.12-SNAPSHOT r33508-abeb37aa3b`,
LuCI `26.304.26398` (ArgonTheme). [HW]

Router ma trzy radia MT7996E. `radio0` to 2.4 GHz i już hostowało dwa AP-y
(`iFixThis` na kanale 1, `iFixThis-IoT`). Skan z `radio0` znalazł kamerę:

| Pole | Wartość |
|---|---|
| SSID | `DIRECT-jCE1:ILCE-6100` (wzorzec `DIRECT-xx:ILCE-6100`) [HW] |
| BSSID | `D6:4D:A4:AA:BC:E7` (adres P2P GO, lokalnie administrowany) [HW] |
| Kanał | 6 (2,437 GHz) [HW] |
| Zabezpieczenia | WPA2 PSK / CCMP [HW] |
| Sygnał | −46 … −48 dBm [HW] |

Kroki w LuCI (Network → Wireless → *Scan* → *Join Network*):

1. **Interfejs bezprzewodowy (STA):** urządzenie `radio0`, tryb Client, SSID i hasło takie
   jak pokazuje kamera, **Lock to BSSID** włączony, przypisany do nowej sieci `cam`.
   „Replace wireless configuration" zostawione wyłączone.
2. **Sieć `cam`:** protokół **DHCP client**. DHCP kamery przydzielił routerowi
   `192.168.0.2/16`. Zmieniono dwie opcje względem domyślnych: **Use default gateway =
   off** (`defaultroute 0`) oraz **Use DNS servers advertised by peer = off**
   (`peerdns 0`). Bez tego kamera mogłaby wstrzyknąć drugą trasę domyślną i zepsuć
   internet na PPPoE. [HW]
3. **Strefa firewalla `cam`:** input `REJECT`, output `ACCEPT`, forward wewnątrz strefy
   `REJECT`, **IPv4 masquerading ON**, **MSS clamping ON**, forwarding **z `lan` do
   `cam`**, brak forwardingu `cam → lan`. [HW]

Równoważny UCI (hasła jako placeholder — prawdziwe wartości są tylko w
`/etc/config/wireless` na routerze):

```sh
uci add wireless wifi-iface
uci set wireless.@wifi-iface[-1].device='radio0'
uci set wireless.@wifi-iface[-1].mode='sta'
uci set wireless.@wifi-iface[-1].ssid='DIRECT-xxxx:ILCE-6100'
uci set wireless.@wifi-iface[-1].key='<hasło z ekranu kamery>'
uci set wireless.@wifi-iface[-1].encryption='psk2'
uci set wireless.@wifi-iface[-1].bssid='D6:4D:A4:AA:BC:E7'
uci set wireless.@wifi-iface[-1].network='cam'

uci set network.cam=interface
uci set network.cam.proto='dhcp'
uci set network.cam.defaultroute='0'
uci set network.cam.peerdns='0'

uci add firewall zone
uci set firewall.@zone[-1].name='cam'
uci set firewall.@zone[-1].network='cam'
uci set firewall.@zone[-1].input='REJECT'
uci set firewall.@zone[-1].output='ACCEPT'
uci set firewall.@zone[-1].forward='REJECT'
uci set firewall.@zone[-1].masq='1'
uci set firewall.@zone[-1].mtu_fix='1'

uci add firewall forwarding
uci set firewall.@forwarding[-1].src='lan'
uci set firewall.@forwarding[-1].dest='cam'

uci commit && /etc/init.d/network restart && wifi restart
```

Masquerade jest wymagany: kamera nie ma trasy powrotnej do `192.168.100.0/24`, więc
hosty LAN muszą wyglądać dla niej jak adres `cam` routera. [INFER, potwierdzone
działającym ruchem w obie strony — HW]

**Efekt uboczny — kanał.** `radio0` przeszedł z kanału 1 na 6, bo jedno radio podąża za
AP swojego STA. Oba AP-y 2.4 GHz przeszły razem z nim i ich klienci się zreassocjowali.
[HW] Jeśli to nie do zaakceptowania, STA można dać na osobny dongle USB Wi-Fi
(`radio1`/`radio2`) — to jedyna rzecz, która kosztowałaby sprzęt, i jest opcjonalna.

**Weryfikacja.** `ping 192.168.122.1` z hosta LAN: 0% strat, TTL 63. LuCI pokazywało
`Client "DIRECT-…" (phy0.0-sta0)` zrzeszony z BSSID kamery przy 65 Mbit/s. Trasa
domyślna i internet bez zmian. [HW]

## 3. Dokumentacja API kamery

### 3.1 Transport i serwisy

`POST http://192.168.122.1:10000/sony/<serwis>`, `Content-Type: application/json`,
treść:

```json
{"method":"getAvailableApiList","params":[],"id":1,"version":"1.0"}
```

To **starszy Camera Remote API**, z którego korzysta Imaging Edge Mobile — nie nowszy
Camera Remote SDK (`:8080/sony/`, który nie listuje a6100). [DOC + HW]

| Serwis | Wersje | Uwagi |
|---|---|---|
| `camera` | 1.0–1.8 | wszystko, co użyteczne |
| `system` | 1.0–1.2 | tylko `getVersions` / `getMethodTypes` |
| `accessControl` | 1.0 | tylko `actEnableMethods` (wymaga podpisu dewelopera) |
| `avContent` | 1.0–1.3 | tylko metody meta — brak przeglądania plików |

`getApplicationInfo` → `Smart Remote Control __SAK__`, wersja API `2.1.7`. [HW]

### 3.2 Discovery — żeby nie zgadywać

| Wywołanie | Daje |
|---|---|
| `getVersions` | wersje serwisów |
| `getAvailableApiList` | **metody odblokowane właśnie teraz** — lista rozstrzygająca |
| `getMethodTypes` z `params:[""]` | dokładne typy parametrów i zwracanych wartości każdej metody |
| `getSupportedX` / `getAvailableX` | co model umie vs co wolno w bieżącym trybie |
| `getEvent` z `params:[false]`, v1.8 | pełny stan przy pierwszym wywołaniu, potem tylko zmiany |
| `getTemporarilyUnavailableApiList` | chwilowe blokady |

Przykłady sygnatur prosto z `getMethodTypes`: `actZoom(string, string) → int`,
`setWhiteBalance(string, bool, int) → int`, `setExposureCompensation(int) → int`. [HW]

### 3.3 Dostępne metody (53, odczyt 14.12.2026 w trybie movie)

- **Akcje:** `actZoom`, `actHalfPressShutter`, `cancelHalfPressShutter`,
  `startLiveview`, `stopLiveview`, `startMovieRec`, `stopMovieRec`
- **Settery:** `setExposureCompensation`, `setExposureMode`, `setFNumber`,
  `setIsoSpeedRate`, `setMovieFileFormat`, `setMovieQuality`, `setShutterSpeed`,
  `setWhiteBalance`
- **Gettery (bieżące + wspierane + dostępne):** tryb i kompensacja ekspozycji, przysłona,
  ISO, migawka, WB, jakość i format wideo, tryb zdjęcia; dodatkowo
  `getSupportedFlashMode`, `getSupportedSelfTimer`, `getSupportedProgramShift`,
  `getSupportedContShootingMode`, `getSupportedViewAngleMode`,
  `getSupportedNearModeInPF`, `getSupportedWirelessFlashSetting`
- **Meta:** `getApplicationInfo`, `getAvailableApiList`, `getEvent`, `getMethodTypes`,
  `getTemporarilyUnavailableApiList`, `getVersions`

Dosłowna lista w §6; do odtworzenia komendą `sony_remote.py apis`.

### 3.4 Co czytać na żywo (`getEvent` v1.8)

Schematy obejmują `cameraStatus`, `zoomInformation` (`zoomPosition`, `zoomNumberBox`,
`zoomPositionCurrentBox`), `liveviewStatus`, `liveviewOrientation`, `takePictureUrl`,
`continuousError`, `triggeredError`, liczniki zapisu i pamięci, ustawienia dźwięku,
kamery i wideo, blok ekspozycji (tryb, kompensacja, przysłona, ISO, migawka, WB, flash,
focus, creative style, picture effect, program shift), `zoomScale`, `batteryInfo`,
`recordingTime`, `numberOfShots`, `autoPowerOff`, `lampMode`, `gpsStatus`,
`bluetoothRemotePowerMode`, `temporarilyUnavailableApiList`. [HW/DOC przez `getMethodTypes`]

`getEvent` jest przyrostowy: pierwsze wywołanie zwraca cały migawkę, kolejne tylko zmiany,
a publikacja opóźnia się o kilkaset milisekund. Gdy potrzebna jest pewna aktualna wartość,
czytaj bezpośredni getter (`getIsoSpeedRate`, `getFNumber`, …). [HW]

### 3.5 Czego ten model/firmware NIE udostępnia

| Metoda | Odpowiedź | Znaczenie |
|---|---|---|
| `setShootMode("still")` | `error 1` | `getAvailableShootMode` zwraca tylko `movie`; API nie nadpisuje pokrętła [HW] |
| `getZoomSetting` / `setZoomSetting` | `40401` | jest tylko `actZoom` — brak przełączania trybu zoomu [HW] |
| `getFlashMode`, `getSelfTimer`, `getViewAngleMode`, `getContShootingMode` | `error 1` | wyłączone w bieżącym trybie |
| `getFocusMode`, `getStillSize`, `getSceneSelection` | `40401` | niezaimplementowane |
| `actTakePicture`, `awaitTakePicture`, `startBulbShooting`, `startContShooting` | nie ma na `getAvailableApiList` | brak wyzwalania migawki przez to API |

Kody błędów: `1` = metoda niedostępna w obecnym stanie, `40401` = niezaimplementowane
w tym modelu, `12` = brak metody w serwisie, `14` = zły argument. `[0]` w `result` = sukces. [HW]

### 3.6 Wywołania ekspozycji i zoomu, które przetestowano

```sh
API=http://192.168.122.1:10000/sony/camera

# ekspozycja — tryb movie, ekspozycja Manual, pokrętło nietknięte
curl -s -X POST $API -d '{"method":"setIsoSpeedRate","params":["400"],"id":2,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"setShutterSpeed","params":["1/125"],"id":3,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"setFNumber","params":["5.6"],"id":4,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"getIsoSpeedRate","params":[],"id":5,"version":"1.0"}'

# zoom ciągły i pojedynczy krok
curl -s -X POST $API -d '{"method":"actZoom","params":["in","start"],"id":6,"version":"1.0"}'
sleep 2
curl -s -X POST $API -d '{"method":"actZoom","params":["out","stop"],"id":7,"version":"1.0"}'
curl -s -X POST $API -d '{"method":"actZoom","params":["in","1shot"],"id":8,"version":"1.0"}'
```

Wartości bierz z `getAvailable*`, nie z `getSupported*`: w trybie movie kandydaci migawki
to `1/4 … 1/4000`, choć `getSupportedShutterSpeed` podaje też `BULB` i długie czasy.
Podawaj dokładne stringi (`"1/125"`, nie `125`). [HW]

`zoomPosition` to licznik kroków, nie milimetry; zmierzona prędkość ≈ 1–1,5 kroku/s. [HW]

## 4. `tools/sony_remote.py`

Małe CLI na standardowej bibliotece Pythona, napisane pod ten układ. Domyślnie
`--host 192.168.122.1 --port 10000`. Waliduje wartości `set` przeciwko `getAvailable*`,
po zapisie robi odczyt zwrotny, a w `zoom` czyta pozycję przed i po oraz zawsze wysyła
`stop` w bloku `finally`.

```sh
python3 tools/sony_remote.py info
python3 tools/sony_remote.py apis
python3 tools/sony_remote.py set iso 400
python3 tools/sony_remote.py set shutter 1/125
python3 tools/sony_remote.py set aperture 5.6
python3 tools/sony_remote.py zoom in --seconds 2
python3 tools/sony_remote.py zoom out --seconds 2
python3 tools/sony_remote.py zoom in --step
python3 tools/sony_remote.py get getAvailableIsoSpeedRate
python3 tools/sony_remote.py events
```

## 5. Log weryfikacji — 14.12.2026 [HW]

| Test | Wynik |
|---|---|
| Kamera pod starym adresem LAN `192.168.100.154` | brak ARP, ICMP i TCP — nieosiągalna |
| Skan OpenWrt z `radio0` | znaleziono AP kamery, kan. 6, WPA2 PSK |
| Asocjacja STA | `phy0.0-sta0` ↔ `D6:4D:A4:AA:BC:E7`, 65 Mbit/s |
| LAN → kamera | `ping 192.168.122.1`, 0% strat, TTL 63 |
| Internet po konfiguracji | bez zmian, trasa domyślna przez `192.168.100.4` |
| `getAvailableApiList` | 53 metody, w tym `actZoom` |
| ISO `AUTO → 400` | `result [0]`, odczyt `400`, przywrócone `AUTO` |
| Migawka `1/60 → 1/125` | `result [0]`, odczyt `1/125`, przywrócone `1/60` |
| Przysłona `4.5 → 5.6` | `result [0]`, odczyt `5.6`, przywrócone `4.5` |
| Tryb w czasie zapisów | `movie` + `Manual` przez cały czas |
| Zoom `in` 2 s | `zoomPosition 0 → 3` |
| Zoom `out` 2 s | `zoomPosition 3 → 0` |

Wszystkie zmienione wartości po teście przywrócono.

## 6. Dosłowna lista `getAvailableApiList` (14.12.2026, tryb movie)

```
actHalfPressShutter, actZoom, cancelHalfPressShutter,
getApplicationInfo, getAvailableApiList,
getAvailableExposureCompensation, getAvailableExposureMode, getAvailableFNumber,
getAvailableIsoSpeedRate, getAvailableMovieFileFormat, getAvailableMovieQuality,
getAvailableShootMode, getAvailableShutterSpeed, getAvailableWhiteBalance,
getEvent, getExposureCompensation, getExposureMode, getFNumber, getIsoSpeedRate,
getMovieFileFormat, getMovieQuality, getShootMode, getShutterSpeed,
getSupportedContShootingMode, getSupportedExposureCompensation,
getSupportedExposureMode, getSupportedFNumber, getSupportedFlashMode,
getSupportedIsoSpeedRate, getSupportedMovieFileFormat, getSupportedMovieQuality,
getSupportedNearModeInPF, getSupportedProgramShift, getSupportedSelfTimer,
getSupportedShootMode, getSupportedShutterSpeed, getSupportedViewAngleMode,
getSupportedWhiteBalance, getSupportedWirelessFlashSetting,
getTemporarilyUnavailableApiList, getWhiteBalance,
setExposureCompensation, setExposureMode, setFNumber, setIsoSpeedRate,
setMovieFileFormat, setMovieQuality, setShutterSpeed, setWhiteBalance,
startLiveview, startMovieRec, stopLiveview, stopMovieRec
```

## 7. Ograniczenia i bezpieczeństwo

- **Jeden klient Wi-Fi naraz.** Router zajmuje miejsce; telefon z Imaging Edge Mobile nie
  może się podłączyć równolegle. [DOC/HW]
- **Discovery nie przechodzi przez router.** SSDP `239.255.255.250:1900` i mDNS są
  link-local. Aplikacje automatycznie wykrywające kamerę nie znajdą jej z LAN — trzeba
  wołać API po IP. [INFER]
- **AP kamery działa tylko w 2,4 GHz**, tu na kanale 6; współdzielone radio podążyło za nim.
- **Uśpienie/wyłączenie kamery zrywa link.** „Zawsze podłączony" w menu kamery ogranicza
  to zjawisko kosztem poboru prądu. [DOC]
- **W repozytorium nie ma poświadczeń.** Hasło istnieje tylko w
  `/etc/config/wireless` na routerze i w kamerze; przykłady UCI używają placeholdera
  `<hasło z ekranu kamery>`. SSID zapisano w §2 wyłącznie jako dowód z sprzętu, nie jako
  tajemnicę. Użytkownik informuje, że hasło jest zmienne, więc jego ujawnienie nie jest
  traktowane jako problem bezpieczeństwa.
- **Zakres:** zdalne sterowanie a6100. Nie odblokowuje migawki, AF, pozycji menu ani
  żadnych modyfikacji firmware a6000 opisanych w 01–18.

## 8. Czy kamera może wejść do LAN i nadal udostępniać API? (A6000: nie)

Bramka z §1 istnieje dlatego, że kamera nie jest zwykłym hostem LAN. Oczywista
alternatywa — kamera dołącza do sieci Wi-Fi i udostępnia tam API — została sprawdzona na
**A6000** (a6100 zostaje za routerem). Nie działa to ustawieniem, a ten rozdział zapisuje
dlaczego, żeby nie próbować tego drugi raz.

**Układ testu.** OpenMemories:Tweak, zainstalowany przez Sony-PMCA-RE po USB, odsłania
przełącznik, który Sony ukrył: *Developer → Wifi settings* uruchamia własną aktywność
kamery `com.sony.scalar.app.wifisettings.WifiSettings`, gdzie wpisuje się SSID i hasło.
*Enable Wifi* to jedno wywołanie `WifiManager.setWifiEnabled(true)`. *Enable Telnet*
uruchamia `busybox telnetd -l sh`, czyli powłokę root bez uwierzytelniania na porcie 23. [HW]

Kamera faktycznie dołączyła do LAN-u: `192.168.100.221/24`, trasa domyślna przez
`192.168.100.4`, sygnał −39 dBm. Z jej powłoki root:

| Element | Wartość |
|---|---|
| Jądro | `3.0.27_nl-rt106` armv7l, PREEMPT RT, Sony CE Linux |
| Sterownik | `ath6kl_sdio` + `cfg80211` |
| `ath0` | STA, MAC `00:AE:FA:75:5D:1D`, adres z DHCP |
| `ath1` | drugi, wirtualny interfejs, MAC `02:AE:FA:75:DD:1D`, up, bez adresu |
| Userspace | tylko busybox — brak `iptables`, `socat`, `nc`, `curl` |

Następnie uruchomiono Smart Remote Control — jedyny proces, który udostępnia `:10000`:

| Obserwacja po starcie SRC | Wynik |
|---|---|
| `ping 192.168.100.221` | 0 z 3, potem 0 z 12 przez 60 s |
| wpis ARP | `INCOMPLETE`, później `FAILED` |
| porty 23 i 10000 na kamerze | zamknięte |
| po wyjściu z SRC | nadal nieosiągalna; ponowny skan `/24`, `:10000` nigdzie |
| powrót | ręczne włączenie *Enable Wifi* w Tweaku |

Czyli **SRC zabiera radio na własny AP i link STA gaśnie**, a wyjście z aplikacji go nie
przywraca. Stan STA nie jest też trwały: przełącznik to wyłącznie wywołanie w czasie
działania, a odbiornik `DisableWiFiOnSuspend` gasi Wi-Fi, gdy tylko aplikacja zostanie
zawieszona — ustawienie ginie, gdy kamera zaśnie. [HW]

**Wniosek.** W tym modelu API i przynależność do LAN wykluczają się: `:10000` istnieje
tylko wewnątrz SRC, a SRC działa wyłącznie z radiem w trybie AP. „Kamera jako zwykły
klient LAN z API" nie jest więc problemem konfiguracji, który rozwiązałoby ukryte
ustawienie. Zostaje własna aplikacja PlayMemories udostępniająca sterowanie po linku STA —
z własnym protokołem, patrz 09 — albo bramka z §1, która już działa przy zerowym koszcie
sprzętu. [HW/INFER]

Nieurządzone, warte zmierzenia przy ewentualnym powrocie do tematu:

- czy SRC wiąże `:10000` do `0.0.0.0`, czy tylko do interfejsu AP,
- czy drugi interfejs (`ath1`) przetrwałby asocjację STA, gdyby SRC nie przełączał radia.

**Wynik poboczny:** starsze API nie potrafi zidentyfikować modelu.
`system/getSystemInformation` nie istnieje (`error 12`, a przy wersji 1.2 `5`),
`getVersions` zwraca wyłącznie wersje usług (`["1.0","1.1","1.2"]`), a
`getApplicationInfo` podaje tylko nazwę i wersję aplikacji (`Smart Remote Control __SAK__
2.1.7`), identyczne w różnych modelach. Każde body w trybie AP odpowiada pod
`192.168.122.1`, więc sterownik musi mapować adresy na kamery poza pasmem.

**Uwaga o bezpieczeństwie:** dopóki *Enable Telnet* jest włączony, kamera oferuje
powłokę root bez uwierzytelniania całej podsieci. Do przyjęcia dla body włączanego tylko
na czas sesji w zaufanym LAN-ie; nie do przyjęcia na stałe.

## 9. Źródła

- Sony ILCE-6100 Help Guide: *Ctrl w/ Smartphone*, *Imaging Edge*, *Operating the
  camera remotely* (SSID `DIRECT-xxxx`, zachowanie jednego klienta, „Always
  Connected"). [DOC]
- Sony Camera Remote API / Camera Remote Toolkit: lista obsługiwanych urządzeń zawiera
  `ILCE-6100` (nowszy Camera Remote SDK jej nie zawiera). [DOC]
- Dokumentacja OpenWrt: podłączanie sieci Wi-Fi w trybie klienckim, strefy firewalla i
  masquerading. [DOC]
- OpenMemories:Tweak (`ma1co/OpenMemories-Tweak`) i Sony-PMCA-RE
  (`ma1co/Sony-PMCA-RE`): zakładka Developer, ukryta aktywność
  `com.sony.scalar.app.wifisettings.WifiSettings`, `telnetd -l sh` oraz odbiornik
  `DisableWiFiOnSuspend` — odczytane ze źródeł. [DOC]
- Bezpośrednie wywołania `192.168.122.1:10000` i LuCI na `192.168.100.4`, 14.12.2026. [HW]
