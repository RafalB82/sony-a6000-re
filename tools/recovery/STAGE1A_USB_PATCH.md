# Stage 1a — patch 5 słów jądra w RAM przez SWD (2026-12-17)

Cel: sprawdzić bez zapisu NAND, że zestaw 5 słów tekstu jądra A6000 3.21
wyciszających ekran trybu USB działa, gdy patch jest nałożony **przez SWD**
na działający aparat. Narzędzie: `tools/recovery/swd_usbpatch.cfg`.

Słowa (szczegóły w [`docs/pl/22-usb-power.md`](../../docs/pl/22-usb-power.md) §4.5):

| VA | PA | stock | patch |
|---|---|---|---|
| `0x401dac88` | `0x801dac88` | `0xebfffe04` | `0xe1a00000` |
| `0x401dac04` | `0x801dac04` | `0xe12fff33` | `0xe1a00000` |
| `0x401daa40` | `0x801daa40` | `0xe12fff33` | `0xe1a00000` |
| `0x401da4a0` | `0x801da4a0` | `0xe1a0c00d` | `0xe3a00000` |
| `0x401da4a4` | `0x801da4a4` | `0xe92dd830` | `0xe12fff1e` |

## Procedura i wynik (przejdź przez tę ścieżkę)

1. Aparat ON, w normalnym UI, **kabel USB odłączony**. SWD podpięte
   (`R4911`/`R4912`/GND, probe RP2040-Zero przez USB/IP).
2. Kontrola: `MODE=status` → 5/5 `STOCK`.
3. Patch:

   ```bash
   MODE=patch LOGF=/tmp/swd_usbpatch.log \
     openocd -f tools/recovery/swd_usbpatch.cfg
   ```

   Log (zweryfikowany):

   ```text
   cpu0 halted dscr=0x03080003 t=16ms
   r0 saved=0x41360ce0 t=38ms
   write 0x801dac88 -> 0xe1a00000
   write 0x801dac04 -> 0xe1a00000
   write 0x801daa40 -> 0xe1a00000
   write 0x801da4a0 -> 0xe3a00000
   write 0x801da4a4 -> 0xe12fff1e
   cache DSB/ICIALLUIS/ISB done t=154ms
   r0 restored=0x41360ce0 t=218ms
   resume dscr=0x02000002
   total=232ms
   FIN USB_PATCH_RAM patch OK
   ```

   Skrypt zatrzymuje tylko CPU0, zapisuje 5 słów przez AP0, wykonuje
   `DSB; ICIALLUIS; ISB` (broadcast inwalidacji I-cache na 4 rdzenie;
   `ACTLR.SMP=1`), przywraca R0 (weryfikowane odczytem) i wznawia CPU0.
4. **Podłączenie kabla USB do aparatu** (hot-plug): ekran USB (MTP /
   „Check the connected device”) **nie pojawia się**, aparat zostaje w
   normalnym UI, reaguje na przyciski. Host **nie widzi** kamery jako
   `054c:08b7`/MTP (brak danych USB; to zachowanie zgodne z wyciszeniem
   `event_vbus_exec`/`event_cid_exec`). Zasilanie z USB nie było w tym teście
   celowo włączane (`USB_CHG_IC_SET` to osobny krok).
5. Przywrócenie stocku:

   ```bash
   MODE=restore LOGF=/tmp/swd_usbpatch.log \
     openocd -f tools/recovery/swd_usbpatch.cfg
   ```

   → 5/5 `STOCK`, R0 zweryfikowane; potem odłącz/podłącz kabel lub power
   cycle wraca zwykłe MTP `054c:08b7`.

## Co nie działa (negatywny wynik — nie powtarzać)

- **Patch przy aktywnym MTP:** nałożenie tych samych 5 słów, gdy aparat był
  połączony i w MTP, a następnie odłączenie/zreset kabla → aparat został
  włączony, ale UI/USB się zawiesiło (host nadal widział `054c:08b7`, ale
  `pmca-console info` → USB I/O Error). Przywrócenie `MODE=restore` przez SWD
  (stock 5/5) i twardy reset (odłączenie/ON) przywróciły normalną pracę.
  Testuj patch tylko tak jak helper z dokumentacji: **normalny UI, kabel
  USB odłączony, patch, potem podłączenie kabla**.
- **Długi halt wszystkich rdzeni:** zatrzymanie 4 rdzeni na czas wolnych
  operacji OpenOCD/examine/DPM (ponad ~0,5 s) przewraca aparat w tryb
  ładowania `054c:0994` (USB Charger) przez watchdog (a w trybie ładowania
  pobór z portu Pi odcina zasilanie/USB huba i gubi probe SWD). Sam
  halt+resume 4 rdzeni (bez zapisu) = ~219 ms; patch z `swd_usbpatch.cfg`
  (tylko CPU0) = ~230–430 ms. Nie dodawać do skryptu zbędnych operacji
  w oknie z zatrzymanym CPU.

## Co pozostaje do Stage 1b/1c

Patch w RAM ginie po power cycle, więc **boot z już podłączonym kablem**
wymaga trwałego patcha jądra w `nflasha3`/`vmlinux.bin` (i spójnego WBI)
oraz wczesnego hooka `USB_CHG_IC_SET` przed `im.elf` — do zbudowania,
walidacji w QEMU i wgrania jako custom `.dat` zgodny z regułami TPZL
([`docs/pl/12-format-partycji.md`](../../docs/pl/12-format-partycji.md)).
