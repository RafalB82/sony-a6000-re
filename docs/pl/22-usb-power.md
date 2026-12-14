# 22 — USB Power Supply: funkcja A6300/A6500, której nie da się przenieść

[20](20-lan-control-app.md) zostawia aparat na ładowarce USB podczas pracy. A6000 nie
chce z tego zasilania korzystać: port się enumeruje (Mass Storage, MTP albo *Check the
connected device*), a body dalej ciągnie z baterii. A6300 i A6500 mają na to pozycję w
menu — **Setup → USB Power Supply** — a ten dokument zapisuje, co jest potrzebne, co
sprawdzono i dlaczego moduły bliźniaków nie dają się tak po prostu przenieść.

Zmierzone na A6000 3.21, A6300 2.01 i A6500 1.06 oraz na maszynie QEMU `sony-a6000`.
`[HW]` = fizyczny aparat, `[E]` = emulator, `[S]` = pliki.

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

## 6. Dlaczego to się nie przenosi

- Brakujący stan jest w **UPM**: UPM A6000 ma tylko wartości zdolności ładowarki
  (`PS_USB_POWER_SUPPLY_*`), a nie maszynę `PS_BATT_SUPPLY_*` /
  `k_upm_is_usb_power_supply`, która mówi „system jedzie z USB”.
- UPM A6300/A6500 są związane ze swoim DMM/Darwinem i topologią zasilania. Nawet po
  zastubowaniu PCIe wyłączają A6000; nie są drop-in.
- Darwin A6000 0.78 ma już detekcję BC/Apple/Sony, więc patch Darwina nie jest pierwszą
  rzeczą do próby.
- A6400/A6600 to CXD90045 (podpisane/inna platforma), nie źródło tych modułów.
- Prawdziwa poprawka to port maszyny stanu USB supply do UPM A6000 (albo równoważna praca
  na Darwinie), a nie `insmod`, patch vermagic czy stub PCIe. To projekt firmware'owy z
  wysokim ryzykiem zawieszeń; **nie jest zaimplementowany**.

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

Użyj **dummy NP-FW50** (Sony AC-PW20 albo dummy USB-C PD). To jedyny pewny sposób pracy
aparatu przy streamie; omija stos USB, enumerację i dodatkowe opóźnienie Wi-Fi widoczne po
podłączeniu ładowarki (15 → 137 ms średniego pinga w jednym pomiarze).

Jeśli chcesz iść drogą software'ową, następnym sensownym krokiem jest read-only studium
portu maszyny USB supply z UPM A6500/A6300 do UPM A6000, testowane najpierw w emulatorze.
Nie wgrywaj obrazu Darwina ani nie podmieniaj `upm.ko` na działającym body bez planu
odzysku.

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
