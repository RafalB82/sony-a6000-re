# E-mount — referencja elektryczna i zrzut magistrali obiektywu

Osobna notatka dla ILCE-6000 (A6000) i bagnetu E: gdzie fizycznie dostępna jest
szeregowa magistrala obiektywu, jak ją zrzucić i co musi zawierać zrzut, żeby
zsyntetyzować deskryptor obiektywu.

Oznaczenia: `[S]` analiza statyczna / RE, `[H]` pomiar na sprzęcie, `[?]` nieustalone.

> **Nota proweniencji (2026-12).** Layout ramki i tabela długości bloków w §2 pochodzą z
> **ciała referencyjnego — ILCE-5000, firmware 1.10** — i **nie zostały odnalezione w A6000
> 3.21**: zewnętrzny audyt tego repozytorium mówi to wprost, jednocześnie używając tej
> samej notatki do zbudowania modelu obiektywu w maszynie QEMU A6000. Dane elektryczne z §1
> (zmierzone na A6000) traktować jako fakt sprzętowy, a stałe protokołu z §2 jako 1.10,
> dopóki ktoś nie zrzuci ich z ciała 3.21.

## 1. Styki w korpusie

Patrząc od tyłu obiektywu, piny 1 → 10. Numeracja i funkcje pochodzą ze zrzutów
analizatora logiki z `github.com/Entropy512/sigrok-dumps`
(`lens_mounts/sony_emount`), wykonanych na **ILCE-A6000** `[H]`.

| Pin | Sieć | Kierunek | Funkcja |
|---|---|---|---|
| 1 | `LENS_GND` | – | masa silnika |
| 2 | `LENS_POWER` | body → lens | zasilanie silnika: 5,0 V albo niestabilizowane Vbat (7,4 V), negocjowane |
| 3 | `LOGIC_GND` | – | **masa logiki — referencja sondy** |
| 4 | `BODY_VD_LENS` | body → lens | sygnalizacja body→lens; normalnie wysoki, impulsy niskie ~60 Hz |
| 5 | `LOGIC_VCC` | body → lens | **zasilanie logiki 3,15 V** |
| 6 | `LENS_CS_BODY` | lens → body | handshake; wysoki podczas transmisji RXD |
| 7 | `RXD` | **lens → body** | dane szeregowe z obiektywu |
| 8 | `TXD` | **body → lens** | dane szeregowe do obiektywu |
| 9 | `BODY_CS_LENS` | body → lens | handshake; wysoki podczas transmisji TXD |
| 10 | `LENS_XDETECT` | lens → body | obecność obiektywu; zwierany przez obiektyw; korpus podaje zasilanie tylko przy zwarciu |

Nie mylić pinu 1 (masa silnika) z pinem 3 (masa logiki). Masa analizatora idzie na pin 3.

## 2. Magistrala szeregowa

- UART SoC (`UART1` w CXD90014), **8N1, LSB first, 750 kbaud**, negocjowany do
  1,5 Mbaud dla obiektywów z obsługą `[S]`.
- Poziom logiki **3,15 V** (pin 5); dostarcza go korpus, nigdy analizator.
- Ramka `[S]` `[H]`:

```
F0 | u16 length LE | type | b4 | bloki… | u16 sum LE | 55
```

  - `length` liczy całą ramkę wraz z nagłówkiem i stopką;
  - `sum` to zwykła 16-bitowa suma bajtów `[1 .. length-4]`, nie CRC16;
  - `type & 7 == 2` to żądanie korpusu, odpowiadane jedną ramką typu 2 z jednym
    blokiem na każdy żądany id, po kolei;
  - blok to `{id, dane}` o stałej długości dla danego id z tabeli bloków
    (referencja a5000 1.10: av-cam `0x43ED86E0`); id 5 i 6 są zmienne.
- Handshake: korpus steruje `P5.4`/`P2.11`, obiektyw odbija `P0.5`/`P2.10`; potem
  piny są przełączane na UART `[S]`.
- Bloki startowe żądane przez korpus (referencja a5000 1.10): `01 07 08 09 0a 0b
  0d 10`; blok 1 niesie bitmapę zdolności obiektywu `[S]` `[?]` dla 3.21.

## 3. Gdzie magistrala jest dostępna

### 3.1 Styki bagnetu — jedyne miejsce z ruchem obiektywu

Magistrala istnieje wyłącznie na dziesięciu stykach bagnetu. **Żadne złącze
serwisowe** jej nie wystawia.

Do zrzutu z podłączonym obiektywem potrzebny jest elektryczny przelot między
obiektywem a korpusem, np.:

- rozcięta tania tuleja/extension tube E-mount, albo
- pierścień bagnetu z dawcy z cienkim flexem, albo
- przewody 0,1 mm wlutowane w sprężynowe piny korpusu (kruche; obiektyw nadal musi
  się zatrzasnąć).

Sondy na piny 7 i 8, masa na pin 3. Piny 6 i 9 (CS) opcjonalne, ale pomocne przy
rozdzielaniu ramek.

### 3.2 UART serwisowy (konsola SoC) — nie magistrala obiektywu

Service manual, arkusz 6-26, str. 38: footprint **`CN4906`**, 18 pinów, **nie
zamontowany** (`XX`) w tym wariancie `[S]`.

| Pin | Sieć |
|---|---|
| 4 | `UART_RXD_MSS` — BIONZ UART0 |
| 5 | `UART_TXD_MSS` — BIONZ UART0 |
| 6 | `UART_RXD_DWN` — konsola Darwina |
| 7 | `UART_TXD_DWN` — konsola Darwina |
| 11/12 | SWCLK/SWDIO (wspólne z Darwin TCK/TMS) |

Logika 3,15 V. To daje konsolę bootloadera/kernela, nie dane obiektywu. Piny 11/12
to wspólny węzeł z MCU zasilania — sondowanie może go zakłócić.

### 3.3 Multi terminal `CN4001`

Piny 8/9 to `UART_TX`/`UART_RX`, ale rezystory szeregowe `R4002`/`R4003` są
**nielutowane** w tym wariancie, więc UART nie wychodzi na złącze `[S]`.

### 3.4 Emulator

W maszynie QEMU `sony-a6000` opcja `lens=ekit` modeluje UART1 na 750 kbaud przez
DMA pamięci (`cxd90014_lens.c`); konsola gościa to **inny** UART (UART2) wystawiony
jako socket TCP przez `A6K_SHELL=<port>`. Magistrala obiektywu nie jest eksportowana.

## 4. Przygotowanie zrzutu

1. Analizator logiki tolerujący 3,3 V, co najmniej 10 MS/s na kanał (750 kbaud
   wymaga ~5 próbek/bit minimum, 10+ jest komfortowe).
2. Masa na **pin 3**; CH0 na **pin 7** (lens → body), CH1 na **pin 8**
   (body → lens); opcjonalnie CH2/CH3 na piny 6/9.
3. **Nie** zasilać obiektywu z zewnątrz i nie sterować żadną linią. Tylko odczyt.
4. Trigger na nagłówek `0xF0`, dekodowanie 8N1 LSB-first przy 750 kbaud (przełączyć
   na 1,5 Mbaud, jeśli pierwsze ramki wynegocjują wyższą prędkość).
5. Włączyć aparat z podłączonym obiektywem i nagrywać od włączenia przez pierwsze
   klatki live-view, żeby złapać sekwencję startową i co najmniej jedną okresową
   ramkę typu 1.

## 5. Co musi zawierać zrzut

Do syntezy deskryptora (patrz `07-obiektywy.md` §5 i §7):

| Element | Rozmiar | Po co |
|---|---|---|
| blok 1 | 33 B (id + 32-bajtowa bitmapa) | jakie bloki obsługuje obiektyw; bramkuje każde późniejsze żądanie |
| blok 7 | 35 B | info obiektywu: klasa zasilania (`[1]` bity1:0), bit baud (`[2]` bit1), błąd firmware (`[5]`), pola id |
| blok 8 | 202 B | dane obiektywu; kandydat na źródło typu/ID |
| blok 9 | 12 B | startup info (`[8] = [9] = 0`) |
| bloki 5/6 | zmienne | okresowy status ostrości/przysłony/zoomu |
| timing | – | opóźnienie odpowiedzi po opadnięciu `P5.4`, okres VD |

Zachować surowy plik analizatora oraz zdekodowany dump tekstowy (jedna linia na
ramkę: czas, kierunek, typ, id bloków i hex payloadu). Zapisać model obiektywu i
wersję firmware korpusu.

## 6. Bezpieczeństwo

- Pin 2 może mieć niestabilizowane napięcie baterii; nigdy nie zwieraj go z pinem logiki.
- Logikę 3,15 V daje korpus; zasilanie z analizatora nie jest potrzebne i może
  uszkodzić szynę.
- Stosować ochronę ESD i krótkie przewody sond przy 750 kbaud–1,5 Mbaud.
- To zrzut tylko do odczytu: nie nadawać na TXD.

## 7. Proweniencja

- Pinout i ramkowanie 750 kbaud: `Entropy512/sigrok-dumps`, zrzuty z ILCE-A6000
  `[H]` (z drugiej ręki).
- Ramki/bloki, handshake i ścieżka DMA: analiza statyczna av-cam `[S]`; patrz
  `07-obiektywy.md` §3 i `17-emulator-and-isp.md`.
- Złącza serwisowe `CN4906` i `CN4001`: service manual, arkusze 6-26 / 6-25 `[S]`,
  przepisane w `16-service-manual.md`.
- Długości bloków i kolejność startowa: referencja a5000 1.10, **nie sprawdzona
  ponownie na A6000 3.21** `[?]`.
