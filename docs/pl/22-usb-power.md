# 22 — Zasilanie USB w A6000: bezflashowe zasilanie, pomijanie ekranu i funkcja A6300/A6500

[20](20-lan-control-app.md) zostawia aparat na ładowarce USB podczas pracy. A6000 nie
chce z tego zasilania korzystać: port się enumeruje (Mass Storage, MTP albo *Check the
connected device*), a body dalej ciągnie z baterii. A6300 i A6500 mają na to pozycję w
menu — **Setup → USB Power Supply** — a ten dokument zapisuje, co jest potrzebne, co
sprawdzono i dlaczego moduły bliźniaków nie dają się tak po prostu przenieść.

Zmierzone na A6000 3.21, A6300 2.01 i A6500 1.06 oraz na maszynie QEMU `sony-a6000`.
`[HW]` = fizyczny aparat, `[E]` = emulator, `[S]` = pliki.

> **Wynik.** Moduły kernel/UPM bliźniaków się nie przenoszą (§4.2–§4.3), ale A6000 nie
> potrzebuje ich, żeby **jechać z USB**: stockowy Darwin przyjmuje rozkaz
> `USB_CHG_IC_SET` i włącza ścieżkę zasilania OZ8072 bez flashowania (§4.4) `[HW]`.
> Helper z patchem RAM ponawia go po starcie i pomija ekran trybu USB przy hot-plugu
> (§4.5) `[HW]`; boot z już podłączonym kablem nadal wymaga hooka wczesnego bootu —
> próba ominięcia migawki WBI zakończyła się utratą bootu, odzyskaną 2026-12-16 przez SWD
> i przywrócenie nagłówka WBI (§4.5, `tools/recovery/README.md`). **2026-12-18:** A6000
> ma teraz trwałą pozycję **Setup → USB Power Active (On/Off)** w custom firmware **3.35**
> (warunkowa brama w jądrze + hook inita + synchronizacja Backupu; §12) `[HW]`.

## 1. Co robi ta funkcja

A6300/A6500: `MENU → Setup → USB Power Supply → On`. Body odłącza transmisję danych USB
i używa portu tylko do zasilania. Bateria musi zostać w środku i nie jest ładowana, gdy
aparat jest włączony.

Wzorzec A6300, ładowarka + kabel Apple 2.4 A, aparat włączony `[HW]`:

```
USB Darwin IF Driver: Adapter Type : 8 Apple 2000mA
USB Darwin IF Driver: Current limit : 4 900mA
pobór: ~303 mA
tryb USB: nie przełącza się
```

A6000: nie ma tej pozycji. `USB Connection` to tylko Auto / Mass Storage / MTP / PC Remote.
Z podłączoną ładowarką SoC nadal się enumeruje i pokazuje *Check the connected device*;
miernik wskazał **0,0001 A**, a bateria spadła 62 → 60 → 59 → 57 % w trakcie testów `[HW]`.
Ładowanie działa tylko przy **wyłączonym** aparacie (1,5 A zmierzone tym samym kablem).

## 2. Sprzęt

Serwisówki A6000/A6300 pokazują tę samą ścieżkę zasilania (dok. [16](16-serwisowka.md)):

| Element | Rola |
|---|---|
| `IC5651` OZ8072PN-C5-0-TR | zarządzanie zasilaniem USB; `VBUS1/2` ← `USB_VBUS`, `SYS1/SYS2` → szyna systemowa, `BATT/BATTG` ↔ bateria |
| `IC5600` BD11600NUX-E2 | selektor USB: `D+/D−` między Darwinem a BIONZ, sterowany `DWN_USB_SEL` |
| `Q0600` | przełącznik B+ |
| Darwin `IC5700` | MB9AF004BGL, steruje ładowarką po `USB_CHG_SDA/SCL` |

Power-path jest fizycznie obecny w A6000. A6500 też jest CXD90014 i ma tę funkcję, ale
jego serwisówki nie czytano ponownie na potrzeby tego dokumentu; A6400/A6600 to
**CXD90045** (podpisane, inna platforma) i nie są źródłem tych modułów.

Stockowy `usb_portMonitor` A6000 zna selektor:

```
/proc/udm/usb_portMonitor
  1 : Switch USB Selector to Me
  2 : Switch USB Selector to BusPowerIC
```

`echo 2` zwraca 0, ale samo w sobie nie zasila body (§4).

## 3. Warstwy

| Warstwa | A6000 3.21 | A6300 2.01 | A6500 1.06 |
|---|---|---|---|
| UI | brak `CmnViewModelWrpUsbPowerSupplyType`; tylko `model/USB_POWER` i `DefRootView::CheckerUSBCharge` | ma klasę ustawienia i menu | ma ustawienie |
| kernel | **brak** `usb_darwin.ko`, `usb_buspwr.ko` | `usb_darwin` 0.9.0.0, `usb_buspwr` 1.0.3 | te same wersje, inne buildy |
| userland | brak `libUsbChargingApp.so` | jest | jest |
| UPM | **brak** `PS_BATT_SUPPLY_*`, brak `k_upm_is_usb_power_supply`; tylko `PS_USB_POWER_SUPPLY_HIGH/LOW/NONE` | ma maszynę stanu USB supply | ma ją (`k_upm_is_included_usb_power_for_battlevel`) |
| Darwin | **0.78** (157 276 B), ma już stringi USB BC / Apple / Sony | 0.71 (181 040 B) | 0.83 (185 892 B) |

Różnica Darwinów **nie** jest więc oczywistym brakiem: power MCU A6000 zna już typy
ładowarek. Brakuje warstwy kernel/UPM.

## 4. Testy na aparacie [HW]

### 4.1 A6300 jako wzorzec

Z ładowarką i `USB Power Supply = On` driver odpowiada na dwa zapytania:

```
echo 3 > /proc/udm/usb_darwin     # adapter type
echo 4 > /proc/udm/usb_darwin     # current limit
```

i loguje `Adapter Type : 8 Apple 2000mA`, `Current limit : 4 900mA`. Aparat nie wchodzi w
Mass Storage/MTP; pobiera ~303 mA.

`echo d > /proc/udm/usb_buspwr` (**Get Current Port Type**) **wisi także na A6300**, z
ładowarką i bez. To nie jest użyteczna diagnostyka; trzeba używać zapytań `usb_darwin`.

### 4.2 A6000 z modułami A6300

Oba moduły ładują się (`rc=0`), `/dev/usb/buspwric` otwiera się, a `/proc/devices`
dostaje `usb/buspwric` i `usb/buspwr`. Potem:

```
echo 2 > /proc/udm/usb_portMonitor   → rc=0, selektor na BusPowerIC
miernik                             → 0,0001 A
echo 3 > /proc/udm/usb_darwin       → rc=0, dmesg:
  Fail to get adapter type from Darwin.
echo 4 > /proc/udm/usb_darwin       → rc=0, dmesg:
  Fail to get current limit from Darwin.
```

`echo 3 > /proc/udm/usb_buspwr` (**Enable Charging**) i `echo d` blokują się; driver czeka
na odpowiedź, która nie nadchodzi, a body wymaga restartu. Moduły A6500 (ich `vermagic` ma
`+`; patchowany do `3.0.27_nl-rt106`) zawodzą dokładnie tak samo.

### 4.3 UPM A6500 nie jest drop-in

A6500 `upm.ko` (131 968 B) ma maszynę stanu USB supply, ale potrzebuje trzech symboli,
których kernel A6000 nie eksportuje:

```
upm: Unknown symbol pcie_slot_ctrl
upm: Unknown symbol pcie_root_ctrl
upm: Unknown symbol __bug_noarg
```

Podmiana stockowego UPM, a potem nieudane ładowanie A6500, zostawia body bez zarządzania
zasilaniem; ponowne `insmod` stockowego `/usr/kmod/upm.ko` zawisło i aparat trzeba było
wyłączyć baterią. Moduły są tylko w RAM, więc po restarcie body wraca do stocku.

### 4.4 A6000 bez flashowania: `USB_CHG_IC_SET` [HW]

Brakujących modułów kernel/UPM nie trzeba do samej ścieżki zasilania. Darwin ma już rozkaz
BIONZ `USB_CHG_IC_SET` (blok `0x0d20`, kod `0xa0`, obsługa `0xc8bc` → `0xc660`: reg4/reg5/
reg6 OZ8072), a stockowy `/usr/bin/adjstctl.elf` potrafi go wysłać z root shella Tweak.

`adjstctl.elf` 3.21 zawsze wkłada w pakiet sekwencję `1`, a Darwin odrzuca rozkaz, którego
sekwencja powtarza poprzednią (`res 0x88`). Kopia w `/tmp` z łatką pod offsetem pliku
`0xd20`: `63 80` (`strh r3,[r4,#2]`) → `66 80` (`strh r6,[r4,#2]`; sekwencją staje się
blok `0x0d20`) unika powtórzenia, gdy używać jej naprzemiennie z oryginałem. Md5 kopii to
`29f0962ddd598124f09dd9c97194a57c`, oryginału `5cf81ede715d2f05c69875dca28e7ee7`.

```
# oba polecenia muszą zwrócić res: 0x01
/tmp/adjseq.elf 0xd20 0xa0 b:0x02 b:0x0a b:0x00 b:0x00 b:0x00 b:0x00 b:0x00 b:0x00
/usr/bin/adjstctl.elf 0xd20 0xa0 b:0x02 b:0x0a b:0x00 b:0x00 b:0x00 b:0x00 b:0x00 b:0x00
```

Pierwsze trzy bajty to dane, które Darwin kopiuje do swojego bufora (`0xc660`):

| Bajt | Pole | Wartość |
|---|---|---|
| `0x02` | reg4[2:0] limit wejściowy | `0`=100, `1`=500, `2`=1500, `3`=900, `4`=2000 mA |
| `0x0a` | reg5 = `(reg5 & 0x30) \| bajt` | wartość Off-exit (`2`) + bit 3 (`8`): USB zasila system |
| `0x00` | reg6[2:0] wakeup charge | bity ładowania wyłączone |

`carga` używa zamiast tego `b:0x02 b:0xc9 b:0x04` (reg5 `0xc0` + bit 3 + bit 0, reg6 `4`),
skopiowane z wywołania ładowania w trybie off `0xc4e8(1,0xc0,4)`.

Zmierzone na A6000 3.21 z włączonym aparatem i zasilaczem ściennym/serwisowym 5 V `[HW]`:

| Stan | Pobór USB | Bateria |
|---|---|---|
| stock, przed rozkazem | ~90 mA | spada |
| po `0x02 0x0a 0x00` (USB PWR, bez bitów ładowania) | 255–300 mA (≈288 mA stabilnie; skoki ~300 mA to aktywność aparatu) | 100% stoi na 100%, `BATT_V` `0xd2–0xd4` |
| po `0x02 0xc9 0x04` (`carga`) | brak trwałego skoku powyżej 300 mA | 100% stoi; z akumulatorem 39% stał na 39% przez ~3 min, `BATT_V` `0xc5` stabilne |
| zamiana/wyjęcie akumulatora przy włączonym aparacie po rozkazie | aparat nie gaśnie | **dowód**: body jedzie z USB, nie z ogniwa |
| restart/wyłączenie aparatu | — | ładowanie w trybie off podniosło ogniwo 39% → 42% |

Późniejszy pomiar na pracującym aparacie z aktywnym helperem/Wi-Fi (Wi-Fi, telnet i ADB
włączone) pokazał **550–790 mA** na zewnętrznym mierniku USB (2,75–3,95 W przy 5 V)
`[HW]`. Warunki różnią się od wcześniejszego pomiaru na zasilaczu serwisowym 5 V
(255–300 mA), więc obowiązują oba zakresy: port USB 2.0 500 mA nie pokryje pracującego
aparatu, a limit wejściowy 1500 mA (`0x02`) zostawia tylko 0,7–0,95 A zapasu na
ładowanie.

**Telemetria prądu w aparacie.** Sam aparat nie udostępnia prądu wejściowego USB: Linux
nie ma `/sys/class/power_supply` ani hwmon, a A6000 nie rejestruje `usb/buspwr`; `ACV_V`
zwraca 0, `GeneralAD`/`SystemAD` nie odpowiadają, a `IB_CURRENT` w UPM
(`0xd03 0x4005 b:0x01`) zwraca 0, podczas gdy `BATT_V` (`0xd01 0x10`) to tylko
jednobajtowy ADC napięcia baterii. Ze zlecenia znany jest skonfigurowany limit wejściowy
(`0x02` = 1500 mA), ale rzeczywisty prąd USB wymaga zewnętrznego miernika `[HW]`.

Czyli bit ścieżki zasilania OZ8072 plus limit prądu wystarczą, żeby A6000 chodził z USB bez
maszyny stanu UPM. To **nie** daje ładowania baterii przy włączonym aparacie (tak samo jest
w USB Power Supply A6300/A6500) i nie ma nadzoru (temperatura/koniec ładowania); do
streamu używać wariantu bez ładowania `0x02 0x0a 0x00`.

Rozkaz żyje w RAM Darwina i nie przetrwa power cycle: po restarcie body wraca do stocku
i trzeba wysłać komendę ponownie. Bez helpera z §4.5 ekran trybu USB się nie zmienia:
zasilacz serwisowy daje VBUS bez hosta USB, więc A6000 pokazuje ekran MTP / *Could not find
the connected device*.
`echo 2 > /proc/udm/usb_portMonitor` (`rc=0`) ani `rmmod usb_portMonitor` (`rc=0`) nie
zmieniły ekranu; wyładowanie modułów funkcji gadget (`usbg_stillimage`, `usbg_storage`,
`usbg_sen`) położyło stronę Linux/sieć i wymagało power cycle — **nie robić tego**. A6300
omija ten ekran, bo `libBusPower.so` zatrzymuje gadget (`UsbCtrl_StopGadgetBusPower`)
i powiadamia UPM; A6000 nie ma ani `libBusPower.so`, ani `libUsbChargingApp.so`, ani
`k_upm_is_usb_power_supply`. Do czystego streamu użyć apki LAN / wyłączyć OSD HDMI
([20](20-lan-control-app.md)) oraz pomijania ekranu w czasie działania z §4.5.

### 4.5 Pomijanie ekranu trybu USB w czasie działania (hot-plug) [HW]

Ekran USB da się wyciszyć bez flashowania, przynajmniej gdy kabel jest podłączany po
starcie Androida/helpera. To patch tekstu jądra w RAM, nakładany przez niewidzialny APK
pomocniczy (`com.rafal.tweakboot`), uruchamiany broadcastem Sony
`com.android.server.DAConnectionManagerService.BootCompleted` (standardowy
`BOOT_COMPLETED` nie był dostarczany do Tweak na tym body). Wszystko siedzi w RAM i jest
ładowane przez helper po każdym boocie; nic nie jest zapisywane do skompresowanych
partycji `/usr` ani `/system`.

**Skąd bierze się ekran.** Przy zmianie VBUS/CID jądro uruchamia `event_vbus_exec`
(`0x401dab30`) i `event_cid_exec` (`0x401da984`). Poza wywołaniem `usb_event_add_queue`
(`0x401da4a0`) obie funkcje wołają zarejestrowany callback sterownika OTG przez `blx r3`
(`0x401dac04` w `event_vbus_exec`, `0x401daa40` w `event_cid_exec`). Zarejestrowany moduł
`usb_portMonitor` wysyła komunikat OSAL (kolejka `0x00e942cd`, jest też w
`libUsbControl.so`) do userlandowego `UsbControl`; jego FSM otwiera wtedy
`/usr/share/app/viewUsbMTP.uxc` w `im.elf`. `/dev/usb/event` to druga, równoległa ścieżka.

**Przetestowany zestaw patchy jądra.** Wirtualne jądra `0x40000000` mapuje się na
fizyczne `0x80000000` (`fizyczne = wirtualne + 0x40000000`), więc słowa tekstu jądra
A6000 3.21 są zapisywane przez `/dev/mem` pod:

| Wirtualne | Fizyczne | Słowo | Efekt |
|---|---|---|---|
| `0x401dac88` | `0x801dac88` | `0xe1a00000` | NOP `bl usb_event_add_queue` w `event_vbus_exec` |
| `0x401dac04` | `0x801dac04` | `0xe1a00000` | NOP `blx r3` callbacku sterownika w `event_vbus_exec` |
| `0x401daa40` | `0x801daa40` | `0xe1a00000` | NOP `blx r3` callbacku sterownika w `event_cid_exec` |
| `0x401da4a0` | `0x801da4a0` | `0xe3a00000` | `mov r0, #0` — `usb_event_add_queue` jako no-op |
| `0x401da4a4` | `0x801da4a4` | `0xe12fff1e` | `bx lr` (zwraca 0) |

Offset'y dotyczą konkretnie jądra A6000 3.21; przed użyciem na innym firmware trzeba je
wyliczyć z `/proc/kallsyms` i żywego tekstu. Zapis działa natychmiast (sprawdzone
tymczasowym patchem `sys_getpid`, potem przywróconym). Po pełnym zestawie
`viewUsbMTP.uxc` nie ma w `/proc/148/maps` po hot-plugu, a aparat zostaje w normalnym UI.
Wcześniejsze częściowe patche (tylko callback/kolejka w `event_vbus_exec`) przepuszczały
ekran ścieżką callbacku z `event_cid_exec`, więc potrzebne są wszystkie cztery miejsca.

**Zachowanie helpera.** Helper trzyma flagę autobootu w trwałym pliku vfat
`/data/local/tmp/tweakboot_enabled` (`/data/data` jest na `ram8`; wymuszony reboot
przywrócił tam starszy snapshot i zgubił preferencje Tweak/helpera). Po broadcastcie
bootu czyta flagę, nakłada cztery patche jądra dołączonym statycznym binarką `mempatch`,
uruchamia Wi-Fi, `telnetd` i `adbd` oraz wysyła `USB_CHG_IC_SET` dołączonym
`adjseq.elf` i stockowym `/usr/bin/adjstctl.elf` (ta sama kolejność co §4.4). Logi:
`/tmp/usbpatch.log`, `/tmp/usbchg.log`. Przełącznik ADB w Tweak nauczyliśmy szukać też
ścieżki `libadbd.so` helpera (`/data/lib/com.rafal.tweakboot/lib/libadbd.so`); wcześniej
pokazywał ADB wyłączone, mimo że port 5555 żył.

**Konflikt z firmware 3.35 Off [HW].** Jeśli `com.rafal.tweakboot` pozostaje włączony,
po starcie ponownie nakłada stare 5 słów jądra i wysyła `USB_CHG_IC_SET` nawet przy
menu 3.35 ustawionym na **USB Power Active = Off** (sprawdzone: stare słowa w żywym RAM
i rosnący `/tmp/usbpatch.log`). Dla 3.35 wyłączyć go, wpisując `0` do
`/data/local/tmp/tweakboot_enabled` (NAND nflasha17 `/local/tmp/tweakboot_enabled`);
potem SWD pokazało brak starych słów patcha, a Off/MTP działało.

**Zweryfikowana procedura [HW].** Włącz aparat **bez** USB, poczekaj aż Wi-Fi/helper
będą gotowe (BootCompleted pojawia się ~11 s po starcie Androida; łączenie Wi-Fi może
potrwać dłużej), a potem podłącz kabel USB: ekran MTP / *Sprawdź podłączone urządzenie*
się nie pojawia, a zasilanie z USB zostaje włączone. Gdy kabel jest już podłączony przy
włączaniu, pierwsze zdarzenia VBUS/CID docierają do `im.elf` (~1,4 s) przed startem
helpera (~11 s), ekran USB wyskakuje, a klawisze go nie zamykają (trzeba power cycle).
Obecny działający sposób to więc **boot bez kabla, potem podłączenie po starcie helpera**.
Bateria musi mieć dość ładunku na boot; przy wyłączonym aparacie ładowanie z USB działa
(~1,5 A).

**Weryfikacja SWD (2026-12-17).** Ten sam zestaw 5 słów nałożono bezpośrednio w RAM
przez SWD (`tools/recovery/swd_usbpatch.cfg`, tylko CPU0 + `ICIALLUIS`, bez zapisu NAND)
na aparacie w normalnym UI z odłączonym kablem: po podłączeniu kabla ekran USB się nie
pojawił, aparat został w normalnym UI i reagował; host nie enumerował MTP. Patch nałożony
przy aktywnej sesji MTP i odłączenie kabla zawiesiło UI/USB (stock przywrócony przez SWD,
potem reset). Szczegóły, log i ograniczenie watchdoga (nie trzymać 4 rdzeni zatrzymanych
długo): `tools/recovery/STAGE1A_USB_PATCH.md`.

**Wczesny hook, WBI i incydent 2026-12-15.** Żeby obsłużyć boot z już podłączonym
kablem, jądro trzeba załatać przed startem `im.elf`. Planowany hook inita przez
`/setting/mode/dmode` + `/setting/env.txt` zadziałał w QEMU, ale nie na aparacie:
`/proc/1/environ` i `/proc/134/environ` mają domyślny `PATH`, brak `TWEAKBOOT` i brak
`LD_PRELOAD` po `dmode=3k`. Śledztwo ustaliło przyczynę: **A6000 startuje z migawki WBI
(`nflasha5`, `WBI1`), a migawka zawiera starą stronę FAT `/setting`** (wpisy
`BACKUP.BAK`, `SEN`, `UPDATER`, `HASP~1`, `BACKUP.BIN`, `DMMCON~1.BIN`, `APPFW~1`,
`FACEDMY.BIN`, `ETOOLS~1`, `KEMCO.TXT`, `PSD.BIN`, `ULOGIO.BIN`, `GPS`, `INIT_BK.BAK`,
`INIOK`; brak `MODE` i `ENV.TXT`). Dlatego `dmode=2`/`3k`/`3w` i `env.txt` są
niewidoczne dla `init`/`bootin` przy ~1,3 s, choć później `cat /setting/...` widzi pliki;
także `statfs` `/setting` podaje nieaktualne wolne klastry z WBI (365), więc
zapełnienie `/setting` i gałąź `dosfsck -Y` nie pomogły. Próba dodania `/bin/im.elf`
na rootfs nie powiodła się: `dnflasha7`/`dnflasha15` są efektywnie read-only
(`echo > /bin/...` → `EINVAL`), a zapisywalne są `nflasha*` (`/setting`, `/tmp`).

WBI jest statyczną migawką stockową 3.21 (6 próbek 4 KB `nflasha5` zgodnych z lokalnym
firmware; `/system/initrd.img` md5 `9d2567ea…`, `/sbin/init` md5 `95d4544e…`). Próba
wymuszenia świeżego odczytu NAND przez wyzerowanie pierwszego sektora WBI (jak fabryczny
`ud_wbi_drop.elf`: `dd if=/dev/zero of=/dev/nflasha5 bs=512 count=1`) **zakończyła się
utratą bootu na tej sztuce**: po `OFF/ON` jest czarny ekran, brak sieci i brak enumeracji
USB (także po zamianie kabla), a przełącznik reaguje dopiero po wyjęciu baterii; po
2–3 min nic się nie działo (pełnego 15 min nie czekano). **Nie powtarzać dropu WBI bez
gotowego SWD/odzysku.**

**Stan w dniu incydentu (2026-12-15).** Pierwsze 512 B `nflasha5` = zera; reszta WBI
niezmieniona. Kopia pierwszych 4 KB stockowego nagłówka: `/tmp/wbi_head4k.bin` na
aparacie (jeśli `/tmp` przetrwał) i `/tmp/opencode/wbi_head4k_stock.bin` na hoście,
md5 `8af74a6069f8f87d773cc6281a709be2` (identyczna z lokalnym `nflasha5`). W `/setting`:
`mode/dmode` = `2`, `env.txt` = `PATH=/tmp:...` + `TWEAKBOOT=1`/`TESTHOOK=1`/`EARLYHOOK=1`,
brak `fill.bin`; w `/tmp`: `im.elf` = earlypatch (md5
`b07ae5c6334ceaca14987e69312d8fe5`), brak `earlypatch.log`. Nie flashowano
`nflasha3/7/15/16`; `initrd.img` i `/sbin/init` są stockowe.

**Odzysk zakończony (2026-12-16).** Bez działającego Linuksa jedyna droga to **SWD** na
padach `R4911` (SWCLK) / `R4912` (SWDIO) + masa od strony BIONZ. Użyto RP2040-Zero z
`debugprobe_on_pico.uf2` v2.3.1 (`2e8a:000c`, CMSIS-DAP) i OpenOCD 0.12.0 na zimaboardzie;
`tools/recovery/r48_updater_swd.cfg` zatrzymał Loader3 i przy `chk updater` (`0xc01f15c0`)
ustawił `r0=0` (ekwiwalent istnienia `\updater\mode`), co wybrało BootMode 3 (`0xc01f1e16`)
i wpisało w fabryczny updater z `nflasha1` (`0xc01f1378`) — log zakończył się
`FIN: actualizador en marcha; sonda en reposo` (bez zapisu NAND). Po podłączeniu USB aparat
wystawił `054c:03e2`. W `pmca-console updatershell -m ILCE-6000` (przez `sudo`) wgrano
`wbi_head4k_stock.bin` do `/tmp_updater/wbi_head4k.bin`, a w remote ash wykonano
`dd if=/tmp_updater/wbi_head4k.bin of=/dev/nflasha5 bs=4096 count=1` + `sync`; odczyt
pierwszych 4 KB NAND dał md5 `8af74a6069f8f87d773cc6281a709be2`. Usunięto
`/setting/mode/dmode` i `/setting/env.txt`, wyszło z shelli i po power cycle aparat
wystartował normalnie: `lsusb` pokazuje `054c:08b7 Sony Corp. ILCE-6000 (aka Alpha-6000) in
MTP mode`, a `pmca-console info` odpowiada (firmware 3.21, product code `0032826830`,
obiektyw wykryty). Zapisano wyłącznie pierwsze 4096 B `nflasha5`; `nflasha3/7/15/16`
pozostały nietknięte. Pełna procedura krok po kroku, logi i pułapki:
`tools/recovery/README.md`; materiały: `r48_updater_swd.cfg`, `wbi_head4k_stock.bin`,
`swd_soldering_points.svg`/`.png`. Plan i skrypt SWD pochodzą z
`nicolvus/a6000-fw-decomp` — `analysis/e26-recovery/r48_updater_swd.cfg`,
`docs/capture/e26-r48-plan-recuperacion-actualizador-swd.md`,
`docs/capture/e26-r49-cierre-recuperacion-326.md`.

**Rozwiązane na aparacie — własny firmware 3.23 (2026-12-17).** Zamiast zależnego od
`/setting` hooka `dmode`/`env.txt` (którego wczesny widok jest nieświeży w WBI), firmware
3.23 łata pięć słów tekstu jądra wyciszających zdarzenia ekranu USB i ścieżkę
`usb_event_add_queue` zarówno w jądrze cold-boot (`nflasha3`), jak i w migawce WBI
(`nflasha5`), oraz dopisuje `/tmp` do `PATH` inita dla cold-bootu. Warm resume WBI nie
uruchamia ponownie `init`/`bootin`, więc drugi hook w `enter_state` (po `thaw_processes`
i `usermodehelper_enable`) uruchamia `/tmp/usbpower.elf` przez
`call_usermodehelper_setup/exec`; helper wysyła `USB_CHG_IC_SET`. `.dat` wgrano przez
PMCA (`3.22 → 3.23`, `Done`); SWD potwierdziło żywe załatane słowa i bajty hooka, a aparat
przeszedł test sprzętowy (normalny UI bez ekranu USB; wyjęcie akumulatora przy włączonym
aparacie nie zgasiło go — zasilanie z USB). Patch celowo wycisza zdarzenia USB, więc
aparat nie enumeruje MTP, dopóki stockowe słowa nie zostaną przywrócone w RAM przez SWD
i kabel nie zostanie przełożony. Build, sumy, instrukcja i oczyszczony obraz `/tmp`
(`nflasha10-3.23.img`) są w `tools/recovery/STAGE1B_CFW_323.md` oraz wydaniu `fw-3.23`;
czysty trwały tryb USB Power Supply (odcięte dane jak w A6300) pozostaje osobną pracą
portową z §6.

## 5. Emulator [E]

Maszyna QEMU `sony-a6000` (zewnętrzna linia `a6000-qemu`, dok. [17](17-emulator-i-isp.md))
bootuje stockowy NAND 3.21 do root shella na UART2. Odtwarza zachowanie modułów bez
ryzyka dla aparatu:

| Test | Wynik |
|---|---|
| moduły A6300/A6500 na stockowym UPM A6000 | ładują się, `echo 3/4` → te same `Fail to get … from Darwin` |
| UPM A6500 ze stubami PCIe (`R_ARM_NONE`, `SHN_ABS`, `mov r0,#0`) | moduł się ładuje, potem gość wykonuje **cold power-off** (`sub-micro off … cold`) |
| UPM A6300 z tymi samymi stubami PCIe | moduł się ładuje, potem gość **wyłącza się** tak samo |

Emulator nie modeluje OZ8072/ładowarki ani protokołu USB power Darwina, więc nie pokaże
dodatniego wyniku power-path. Jest natomiast wiernym, bezpiecznym stanowiskiem dla pytania
o moduły/ABI: negatywne wyniki zgadzają się z body, a aparat nie jest narażony.

## 6. Dlaczego moduły się nie przenoszą

- Brakujący stan jest w **UPM**: UPM A6000 ma tylko wartości zdolności ładowarki
  (`PS_USB_POWER_SUPPLY_*`), a nie maszynę `PS_BATT_SUPPLY_*` /
  `k_upm_is_usb_power_supply`, która mówi „system jedzie z USB”.
- UPM A6300/A6500 są związane ze swoim DMM/Darwinem i topologią zasilania. Nawet po
  zastubowaniu PCIe wyłączają A6000; nie są drop-in.
- Darwin A6000 0.78 ma już detekcję BC/Apple/Sony, więc patch Darwina nie jest pierwszą
  rzeczą do próby.
- A6400/A6600 to CXD90045 (podpisane/inna platforma), nie źródło tych modułów.
- Dlatego nie działają `insmod`, patch vermagic ani stub PCIe. Rozkaz runtime z §4.4 omija
  brakujące warstwy bez flashowania; port maszyny UPM/Darwina byłby nadal potrzebny do
  automatycznego, trwałego trybu albo rozłączenia danych USB jak w A6300. Ten port
  **nie jest zaimplementowany**.

## 7. Odtworzenie testów

### Na aparacie

```
# root shell (telnet z OpenMemories-Tweak), moduły w /android/data
insmod /android/data/usb_darwin_a6500.ko      # vermagic patchowany pod A6000
insmod /android/data/usb_buspwr_a6500.ko
echo 2 > /proc/udm/usb_portMonitor
echo 3 > /proc/udm/usb_darwin
echo 4 > /proc/udm/usb_darwin
dmesg
```

Oczekiwane na A6000: dwie linie `Fail to get … from Darwin`. **Nie** uruchamiaj
`echo d`/`echo 3` na `usb_buspwr`, jeśli nie jesteś gotów na power cycle body.

### Emulator

`run.sh`, `provision/` i `tools/a6kshell.py` pochodzą z zewnętrznego drzewa `a6000-qemu`.
Maszyna potrzebuje rozpakowanego updatera 3.21, zaprowizjonowanego NAND i stage-1 loadera:

```bash
A6K_FW=<unpacked-3.21> \
A6K_NAND=<a6000.nand> \
A6K_SHELL=46310 \
./run.sh -display none
python3 tools/a6kshell.py --port 46310 run 'uname -a'
python3 tools/a6kshell.py --port 46310 push upm_a6500_stub.ko
```

NAND jest otwierany z `nand-snapshot=on`; zapisy gościa są odrzucane.

## 8. Co zrobić zamiast tego

Do streamu aparat może jechać z USB **bez flashowania** rozkazem z §4.4 (`0x02 0x0a 0x00`,
bez ładowania, limit 1500 mA); helper z §4.5 ponawia go przy starcie i wycisza ekran trybu
USB A6000 przy hot-plugu. Sposób bez flashowania: boot bez USB, poczekać na
Wi-Fi/helper, potem podłączyć USB (§4.5). Do bootu z już podłączonym kablem — i trwałego
wyboru On/Off — służy custom firmware **3.35** (§12): ustawia warunkową bramę w jądrze
przed modułami USB i wysyła `USB_CHG_IC_SET` z wczesnego hooka. **Dummy NP-FW50**
(Sony AC-PW20 albo dummy USB-C PD) omija stos USB i ekran trybu całkowicie. Ładowarka
dodaje też opóźnienie Wi-Fi (15 → 137 ms średniego pinga w jednym pomiarze).

Dla trwałego trybu USB Power Supply albo ekranu bez danych jak w A6300 następnym sensownym
krokiem jest studium portu `libBusPower.so` / `libUsbChargingApp.so` oraz maszyny USB supply
z UPM A6500/A6300 do A6000, testowane najpierw w emulatorze. Nie wgrywaj obrazu Darwina ani
nie podmieniaj `upm.ko` na działającym body bez planu odzysku.

## 9. Wersje i pliki

| Element | A6000 3.21 | A6300 2.01 | A6500 1.06 |
|---|---|---|---|
| Darwin | `DWN_VER0.78`, 157 276 B | `DWN_VER0.71`, 181 040 B | `DWN_VER0.83`, 185 892 B |
| `upm.ko` | 125 096 B | 154 288 B | 131 968 B |
| `usb_darwin.ko` | brak | 28 568 B, 0.9.0.0 | 28 568 B, inny build |
| `usb_buspwr.ko` | brak | 13 584 B, 1.0.3 | 13 584 B, inny build |
| `libUsbChargingApp.so` | brak | 37 572 B | 37 572 B |

Pliki driverów A6300 i A6500 mają te same rozmiary, ale inne hashe; `vermagic` A6500 to
`3.0.27_nl-rt106+`, A6000/A6300 `3.0.27_nl-rt106` `[S]`.

## 10. Źródła

- Mapa arkuszy serwisówki i okablowanie USB power/selektora: [16](16-serwisowka.md).
- Maszyna QEMU a6000 i jej ograniczenia: [17](17-emulator-i-isp.md).
- Aplikacja LAN, która ujawniła problem: [20](20-lan-control-app.md).
- Firmware: Sony ILCE-6000 3.21, ILCE-6300 2.01, ILCE-6500 1.06; rozpakowane
  `fwtool.py`; installer A6500 wyciągnięty przez Wine, `.dat` odszyfrowany jako CXD90014.

## 11. Odłożone notatki projektowe: pozycja „USB Power Supply” (2026-12-17)

**Status: ZASTĄPIONE przez §12 — wdrożone i zweryfikowane w firmware 3.35 (2026-12-18).**
Sekcja zachowana jako zapis ustaleń z 2026-12-17; implementacja używa nazwy
„USB Power Active”, właściwości Backup `0x010701d0` i warunkowej bramy w jądrze zamiast
przywracania słów w runtime.

**Decyzje użytkownika:**
- pozycja ma być **osobnym wierszem „USB Power Supply” (On/Off) na stronie Setup, obok
  „USB Connection”** (wariant jak w A6300), a nie opcją wewnątrz submenu „USB Connection”;
- **Off = zwykły tryb USB**: bez wymuszania zasilania z USB i z przywróconym normalnym
  zachowaniem USB (ekran/obsługa MTP / Mass Storage);
- przełączanie może wymagać **wyłączenia i ponownego włączenia aparatu**.

**Ustalenia statyczne (A6000 3.21):**
- **Wybór konfiguracji menu:** `viewUnified2.so` ok. `0x1641b4` czyta Backup
  `0x01070316`, odejmuje 1 i wybiera jeden z korzeni; dla `0x1d` (wartość z dostępnego
  `Backup.bin`) korzeń to `0x4c5f60`. W nim sekcja Setup = `0x4c5074`, strona USB =
  obiekt `0x4c4990`, tablica dzieci `0x4a34f8` (5 pozycji: `SetupUSBConnection`,
  `SetupUSBLunSetting`, `SetupLanguage`, `ClockDateTimeSetup`, `ClockAreaSetting`) —
  **brak `USBSupply`**.
- **Gotowy węzeł w `CautionConfig.so`:** `cmnViewSettingNodeRootUSBSupply` z dziećmi
  `USBSupplyOn` / `USBSupplyOff` (kolejność On, Off), ProcessId **`0x8c`**; teksty
  `0xef8c` „USB Power Supply”, `0xefff`, `0xe153`/`0xe109` On/Off, `0xef43`/`0xf00c`
  są już we **wszystkich 33 językach** `string_*.uxc` (poza `_guide`) — nie trzeba
  dodawać tekstów.
- **Descriptor ProcessId `0x8c`:** tabela `D` @ `0x4457d4` → `0x4b5df0`; model `@M084`,
  zapis event `2`, klucz `0x100`, wartości opcji On=1 / Off=0; odczyt id `0`, klucz
  `0x100`.
- **Czego brakuje na A6000:** UI nie ma `CmnViewModelWrpUsbPowerSupplyType` ani
  `PROCDATA_VALUE_USBSUPPLY`; brak UPM `PS_BATT_SUPPLY_*` / `k_upm_is_usb_power_supply`
  oraz modułów `usb_darwin.ko` / `usb_buspwr.ko` / `libBusPower.so`. Stockowy
  `ModelUsbPower` w `libObj.so` istnieje, ale nie ma dowodu, że wybór On/Off wysyła
  `USB_CHG_IC_SET`; sam węzeł w menu nie wystarczy.
- **Obecny 3.23:** 5 słów jądra wycisza zdarzenia USB (w `nflasha3` i WBI `nflasha5`),
  hooki cold/warm uruchamiają helper z `USB_CHG_IC_SET` (`0x02 0x0a 0x00`).
- **Rozważone „Off z pozostawionym zasilaniem USB”:** nie upraszcza głównego problemu
  (i tak trzeba warunkowo przywracać 5 stockowych słów jądra przy starcie/WBI), a grozi
  przekroczeniem limitu portu USB PC (wymuszony limit 1500 mA przy MTP/Mass Storage).
  Dlatego Off ma **nie wysyłać `USB_CHG_IC_SET`** i zostawić stockowe USB.

**Plan na później:**
1. `viewUnified2.so`: wstawić `cmnViewSettingNodeRootUSBSupply` do tablicy `0x4a34f8`
   aktywnej strony (5→6) metodą `add_menu_entry.py` (nowy `PT_LOAD` RW, rozszerzony
   `.rel.dyn` + `R_ARM_ABS32`, przełączenie literału i `count` konstruktora strony
   `0x4c4990`); bez zmian `.uxc` i `CautionConfig.so`.
2. Zapisać trwały stan On/Off (plik na `nflasha10`/`/tmp` albo pole Backup/NVRAM) i
   odczytywać go w hooku cold-boot oraz warm-resume; ogarnąć wyświetlanie wybranej
   wartości w menu (stockowy odczyt `@M084` może nie działać na A6000).
3. Logika rozruchu:
   - **On:** obecne 5 załatanych słów jądra + `USB_CHG_IC_SET` (`0x02 0x0a 0x00`);
   - **Off:** nie wysyłać `USB_CHG_IC_SET` i warunkowo przywrócić stockowe 5 słów jądra
     (m.in. przez `/dev/mem` w helperze, metodą sprawdzoną w §4.5 / albo inne wczesne
     rozwiązanie), żeby wróciły zdarzenia VBUS/CID i MTP/Mass Storage. Do sprawdzenia
     przypadek kabla podłączonego już przy starcie (czy po przywróceniu słów zdarzenie
     zostanie wygenerowane, czy trzeba wymusić wykrycie).
4. Po zgodzie: przebudować `/usr` (`nflasha15`) + wymagane strony WBI (`nflasha5`),
   `part_image.sum`, podbić wersję (np. 3.24); najpierw testy offline, potem kamera z
   miernikiem, MTP i gotowym SWD.

## 12. Wdrożone: trwała pozycja „USB Power Active” w firmware 3.35 (2026-12-18)

**Status: wdrożone i sprawdzone na aparacie (ILCE-6000, 3.21 → 3.35).**

Pozycja **Setup → USB Power Active** (On/Off) jest podpięta do właściwości Backup
`0x010701d0` (surowe wartości `[0, 1]` = `[On, Off]`, domyślnie `0` = On, attr `0x00`).
Teksty we wszystkich 33 językach `string_*.uxc` podmieniono na „USB Power Active”,
a deskryptor `D[0x8c]` w `viewUnified2.so` jest dwuopcyjnym deskryptorem backup-only.
Model pozostaje `ILCE-6000`.

### 12.1 Elementy firmware 3.35

- **Bez migawki WBI**: pakiet pomija `nflasha5` i jego linię w `part_image.sum`, więc
  updater unieważnia WBI i startuje cold-boot z `nflasha3`/`nflasha7`. `nflasha15` to
  poprawiony obraz menu (`811bad41…`). `nflasha10` (`/tmp`) jest zapisywany osobno.
- **Jądro w `nflasha3`**: zamiast 5 słów przywracanych w runtime przez `/dev/mem`
  wyciszanie USB jest bramkowane jednym bajtem w RAM pod VA `0x40333ff0` / PA
  `0x80333ff0` (domyślnie w flashu `0`):
  - `1` (On): wycisza zdarzenia ekranu USB;
  - `0` (Off): wykonuje oryginalne ścieżki stockowe.
  Trzy jaskinie kodu leżą w wolnym zerowym obszarze między `_etext` i `_sinittext`
  (`0x40333100`, `0x40333200`, `0x40333300`). Skoki z:
  - `0x401da4a8` — prolog `usb_event_add_queue` (`sub fp, ip, #4`); flag=1 zwraca 0
    natychmiast, flag=0 wraca do stockowego `0x401da4ac`;
  - `0x401dac04` — callback `event_vbus_exec` (`blx r3`); brama sprawdza flagę, woła
    callback i wraca do `0x401dac08`;
  - `0x401daa40` — callback `event_cid_exec`; analogicznie, powrót do `0x401daa44`.
  `0x401dac88` (`bl usb_event_add_queue`) zostaje stockowe. Unika to przywracania tekstu
  jądra w runtime przez `/dev/mem`: wcześniejszy test Off na 3.34 nie pokazał stockowych
  słów w żywym RAM, ale był zaburzony przez helper Tweak ponownie nakładający te same
  stare słowa (dochodzi też ryzyko spójności I-cache między rdzeniami). Flaga w danych
  unika obu problemów; zapisy `/dev/mem` do strony flagi były od razu widoczne przez SWD.
- **Hook inita przed modułami**: zarówno initrd `/sbin/init` w `nflasha3`, jak i
  `/sbin/init` w `nflasha7` mają `PATH=/tmp:/…` oraz podmieniony `check_oreore2`
  (`0x9408` → jaskinia Thumb `0x9dac`): po zamontowaniu `/setting`, `/tmp`, `/usr`, a
  **przed** załadowaniem modułów USB (`usb_portMonitor`, `usbg_sen`, …) uruchamia
  `system("/tmp/usbflag.elf")`. `/tmp/usbflag.elf` parsuje `/setting/Backup.bin`
  właściwość `0x010701d0` i zapisuje bajt flagi przez `/dev/mem`; log:
  `/tmp/usbflag.log`.
- **Helpery `/tmp` (`nflasha10`)**:
  - `/tmp/im.elf` — statyczny wrapper wczesny (przez `bootin` PATH przed prawdziwym
    `/usr/bin/im.elf`): czyta właściwość, ustawia flagę (fallback), forkuje demona
    synchronizacji, forkuje `/tmp/usbpower.elf` tylko przy On, potem
    `execve("/usr/bin/im.elf")`;
  - `/tmp/usbpower.elf` — tylko On: wysyła `/tmp/adjseq.elf` + `/usr/bin/adjstctl.elf`
    (`USB_CHG_IC_SET 0xd20 0xa0 b:0x02 b:0x0a b:0x00 …`) do 60 prób co 2 s. We
    wczesnym starcie próba 1 kończy się kodem 255 (raw `wait4` 65280), próba 2 zwraca 0;
    log `/tmp/usbpower_335.log`;
  - `/tmp/usbsync.sh` — stale działający demon w tle: co 1 s sprawdza
    `/usr/bin/bk.elf r 0x010701d0` i przy zmianie woła `/usr/bin/bk.elf s`
    (`Backup_sync_all` → `/setting/Backup.bin`). Jest potrzebny, bo menu zapisuje stan
    tylko w Backup RAM; bez synchronizacji restart przywracał On (`/tmp/usbsync.log`);
  - `/tmp/usbflag.elf` — ustawiacz flagi przed modułami.
- **Stary helper Tweak Boot**: jeśli w danych Androida jest zainstalowany
  `com.rafal.tweakboot`, jego `BootReceiver` przy starcie łata stare 5 słów jądra i
  wysyła `USB_CHG_IC_SET`, co unieważnia tryb Off. Trzeba go wyłączyć, wpisując `0` do
  `/local/tmp/tweakboot_enabled` na nflasha17 (Android
  `/data/local/tmp/tweakboot_enabled`). Na tym aparacie wpisano `0` i sprawdzono
  (`usbpatch.log` przestał rosnąć; SWD nie pokazywało już starych 5 słów).

### 12.2 Potwierdzone na sprzęcie

**On:** menu On przetrwało restart (dzięki sync helperowi). SWD: flaga
`0x80333ff0=1`; słowa w runtime `0x801da4a8=ea056314`,
`0x801dac04=ea05617d`, `0x801daa40=ea05622e`, `0x801dac88=ebfffe04`,
`0x801da4a0=e1a0c00d`, `0x801da4a4=e92dd830` (starych 5 patchy brak przy wyłączonym
Tweak). Ekran normalny UI z podłączonym USB (bez ekranu USB/MTP); wyjęcie dummy
NP-FW50 przy włączonym aparacie nie wyłączyło aparatu (zasilanie z USB).
`/tmp/usbpower_335.log`: `attempt=1 adjseq=65280 adjst=65280`,
`attempt=2 adjseq=0 adjst=0`.

**Off:** zmiana w menu, odczekanie 5 s na sync, czysty restart. Po restarcie menu
pokazuje **Off**; SWD flaga `0x80333ff0=0`, bramy/jaskinie nietknięte (aktywne ścieżki
stockowe). Aparat pokazuje ekran USB/MTP; `lsusb` widzi `054c:08b7 ILCE-6000 (MTP mode)`
(również po hotplug/przełożeniu), `pmca-console info` zwróciło Model `ILCE-6000`, kod
produktu `0032826830`, firmware `3.35`, wykryty obiektyw. W Off nie jest forkowany
`usbpower.elf` (brak `USB_CHG_IC_SET`), a SWD potwierdziło flagę `0` i brak starego
5-słowowego patcha po wyłączeniu Tweak Boot.

### 12.3 Uwagi z wdrażania 3.35

- Najpierw zapis `nflasha10` przez SWD BootMode3 (`r48_direct3.cfg`) + updater shell;
  `dd` obrazu 5 MiB i weryfikacja md5. BootMode3 wymaga odłączenia USB na czas cyklu
  baterii i potem podłączenia USB; aparat potrafi czekać w BootMode3 (z podłączonym USB
  CPU nie schodził przy wyjęciu dummy baterii).
- Na hoście odpiąć sterownik `usb-storage` (`echo 1-2:1.0 > /sys/bus/usb/drivers/usb-storage/unbind`)
  przed `pmca-console firmware -f`; inaczej sonda `sd` koliduje z ruchem MSC PMCA
  (objaw: `USB disconnect` przy ~15% albo zawieszone `CMD_INIT`). Udany flash:
  `Updating from version 3.34 to 3.35` → `100% Done`.
- Po flashu dać czysty cold-boot (bez WBI); pierwszy boot z jeszcze włączonym Tweak
  pokazywał stare słowa; po wyłączeniu Tweak sprawdzono On/Off jak wyżej. Czyste
  wyłączenie aparatu trwa kilka sekund — poczekać na zgaśnięcie ekranu przed ON.

### 12.4 Artefakty (poza repo)

Wszystko w `/home/rafal/sony-cfw/3.35-menu/`:

| Plik | Rozmiar | SHA-256 |
|---|---:|---|
| `A6000-CFW-3.35-full.zip` (kompletny pakiet wydania) | 159 160 302 | `785de34e5760b0d1c1e26d9be9b7dad5657b9f442260de864d9e2204f775a09c` |
| `out/firmware_packed.dat` | 171 165 848 | `07f87acc153ae9a30822c782dbbc976644f87068e515587c31ccc16f00b56981` |
| `nflasha3.new` | 11 489 280 | `9feaafe6104de16424f746ecd6438621e2ff2948757d1f1db9ec9bb41d34c24e` |
| `nflasha7.new` | 3 324 928 | `8af6648ac2516feea411c5ff0c868786951318de6646d5bda2785ca60f35a40e` |
| `nflasha15` (w tarze) | 84 677 120 | `811bad41dbbdbdb95a3c9befb3fe6097ac71419c1a8ec8abbb40ad916bb43754` |
| `nflasha10-3.35.img` / `.clean` (obraz wydaniowy: `im.elf`, `usbpower.elf`, `usbflag.elf`, `usbsync.sh`, `adjseq.elf`) | 5 242 880 | `059ec0a19ae4b6bf1ec276ae58eaf8ebc22e828b715e07bb00fd132623deb914` |
| `nflasha10.335.img` (pełny obraz roboczy zapisany w aparacie) | 5 242 880 | `39acc77c3744e81fde6c84dd83966b47b3d6d8998bb2c46e97348c266224a3c0` |

Wydanie GitHub: <https://github.com/RafalB82/sony-a6000-re/releases/tag/fw-3.35>
(`A6000-CFW-3.35-full.zip`, `firmware_packed.dat`, `nflasha10-3.35.img`,
`SHA256SUMS-3.35.txt`; zip zawiera `.dat`, obraz helperów, README i sumy).

Hashe helperów: `early_usb_hook.elf` `ee08a1aa925b6c65d72599aec355d453bb4239b24f0c28c1f3beccac2820d6ff`;
`usbpower.elf` `9b4ba13a599bbb6d89e849abd797e028697e4553d88c9fb84c031c1a71e7eb9f`;
`usbflag.elf` `7d82fb6041515a95e84aac46d814287265437aa7a788f3b5d6cd83cbcc447e9b`;
`usbsync.sh` `194c86bc1df0c44da741100f2613f6c686f0f725ccc37d3b76112f110f23cab0`.
Skrypt budujący i źródła (lokalnie, poza repo): `/home/rafal/sony-cfw/3.35-menu/`
(`build_335.py`, `early_usb_hook.c`, `usbpower.c`, `usbflag.c`, `usbsync.sh`).
