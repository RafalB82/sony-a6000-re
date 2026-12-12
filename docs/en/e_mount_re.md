# E-mount electrical reference and lens-bus capture

Standalone note for the ILCE-6000 (A6000) E-mount: where the lens serial bus is
physically reachable, how to capture it, and what a capture has to contain to
synthesise a lens descriptor.

Labels: `[S]` static analysis / reverse engineering, `[H]` measured on hardware,
`[?]` not established.

> **Provenance note (2026-12).** The frame layout and the block-length table in §2 come
> from a **reference body — ILCE-5000, firmware 1.10** — and were **not re-found in A6000
> 3.21**: an external audit of this repository says so explicitly, while using the same
> note to build the lens model of the A6000 QEMU machine. Treat the electrical data in §1
> (measured on an A6000) as hardware fact and the protocol constants in §2 as 1.10 until
> someone captures them on a 3.21 body.

## 1. Body-side contacts

Viewed from the rear of a lens, pin 1 → 10. Pin numbering and functions are from
the logic-analyser dumps in `github.com/Entropy512/sigrok-dumps`
(`lens_mounts/sony_emount`), taken on an **ILCE-A6000** `[H]`.

| Pin | Net | Direction | Function |
|---|---|---|---|
| 1 | `LENS_GND` | – | motor ground |
| 2 | `LENS_POWER` | body → lens | motor power: 5.0 V or unregulated Vbat (7.4 V), negotiated |
| 3 | `LOGIC_GND` | – | **logic ground — probe reference** |
| 4 | `BODY_VD_LENS` | body → lens | body→lens signalling; normally high, low pulses at ~60 Hz |
| 5 | `LOGIC_VCC` | body → lens | **3.15 V logic supply** |
| 6 | `LENS_CS_BODY` | lens → body | handshake; high while RXD transfers |
| 7 | `RXD` | **lens → body** | serial data from the lens |
| 8 | `TXD` | **body → lens** | serial data to the lens |
| 9 | `BODY_CS_LENS` | body → lens | handshake; high while TXD transfers |
| 10 | `LENS_XDETECT` | lens → body | lens presence; grounded by the lens; body powers the lens only when grounded |

Do not confuse pin 1 (motor ground) with pin 3 (logic ground). The analyser ground
belongs on pin 3.

## 2. The serial bus

- SoC UART (`UART1` on the CXD90014), **8N1, LSB first, 750 kbaud**, negotiated up
  to 1.5 Mbaud for capable lenses `[S]`.
- Logic level **3.15 V** (pin 5); the body supplies it, never the analyser.
- Frame `[S]` `[H]`:

```
F0 | u16 length LE | type | b4 | blocks… | u16 sum LE | 55
```

  - `length` counts the whole frame including header and footer;
  - `sum` is the plain 16-bit byte sum of bytes `[1 .. length-4]`, not a CRC16;
  - `type & 7 == 2` is a body request, answered with one type-2 frame carrying one
    block per requested id, in order;
  - each block is `{id, data}`, fixed length per id from the block table (a5000
    1.10 reference: av-cam `0x43ED86E0`); ids 5 and 6 are variable.
- Handshake: body drives `P5.4`/`P2.11`, lens echoes `P0.5`/`P2.10`; then the pins
  are muxed to UART `[S]`.
- Startup blocks requested by the body (a5000 1.10 reference): `01 07 08 09 0a 0b
  0d 10`; block 1 carries the lens capability bitmap `[S]` `[?]` for 3.21.

## 3. Where the bus is reachable

### 3.1 Lens contacts — the only place with lens traffic

The bus exists only on the ten mount contacts. There is **no service connector**
that exposes it.

To capture with a lens attached you need an electrical pass-through between the
lens and the body, for example:

- a cheap E-mount extension tube opened up, or
- a donor mount ring with a thin flex, or
- 0.1 mm enamelled wires soldered to the body-side spring pins (fragile, and the
  lens must still latch).

Probe pins 7 and 8, ground on pin 3. Pins 6 and 9 (CS) are optional but useful to
separate frames.

### 3.2 Service UART (SoC console) — not the lens bus

Service manual sheet 6-26, page 38: footprint **`CN4906`**, 18 pins, **not fitted**
(`XX`) on this variant `[S]`.

| Pin | Net |
|---|---|
| 4 | `UART_RXD_MSS` — BIONZ UART0 |
| 5 | `UART_TXD_MSS` — BIONZ UART0 |
| 6 | `UART_RXD_DWN` — Darwin console |
| 7 | `UART_TXD_DWN` — Darwin console |
| 11/12 | SWCLK/SWDIO (shared with Darwin TCK/TMS) |

3.15 V logic. This gives the bootloader/kernel console, not lens data. Pins 11/12
are a shared node with the power MCU — probing them can disturb it.

### 3.3 Multi terminal `CN4001`

Pins 8/9 are `UART_TX`/`UART_RX`, but the series resistors `R4002`/`R4003` are
**not fitted** on this variant, so the UART does not reach the connector `[S]`.

### 3.4 Emulator

In the QEMU `sony-a6000` machine, `lens=ekit` models UART1 at 750 kbaud over the
memory DMA (`cxd90014_lens.c`); the guest shell is a **different** UART (UART2)
exposed as a TCP socket with `A6K_SHELL=<port>`. The lens bus is not exported.

## 4. Capture setup

1. Logic analyser tolerant of 3.3 V, at least 10 MS/s per channel (750 kbaud needs
   ~5 samples/bit minimum, 10+ is comfortable).
2. Ground clip on **pin 3**; CH0 on **pin 7** (lens → body), CH1 on **pin 8**
   (body → lens); optionally CH2/CH3 on pins 6/9.
3. Do **not** power the lens externally and do not drive any line. Capture only.
4. Trigger on the `0xF0` header, decode 8N1 LSB-first at 750 kbaud (switch to
   1.5 Mbaud if the first frames negotiate it).
5. Power the camera with the lens attached and record from power-on through the
   first live-view frames, so the startup sequence and at least one periodic
   type-1 frame are included.

## 5. What the capture must contain

For descriptor synthesis (see `07-lens.md` §5 and §7):

| Item | Size | Why |
|---|---|---|
| block 1 | 33 B (id + 32-byte bitmap) | which blocks the lens supports; gates every later request |
| block 7 | 35 B | lens info: power class (`[1]` bits1:0), baud bit (`[2]` bit1), firmware error (`[5]`), id fields |
| block 8 | 202 B | lens data; the candidate source of the lens type/ID |
| block 9 | 12 B | startup info (`[8] = [9] = 0`) |
| blocks 5/6 | variable | periodic focus/aperture/zoom status |
| timing | – | reply delay after `P5.4` falls, VD period |

Save the raw logic-analyser file plus a decoded text dump (one line per frame with
timestamp, direction, type, block ids and hex payload). Record the lens model and
the body firmware version.

## 6. Safety

- Pin 2 can carry unregulated battery voltage; never bridge it to a logic pin.
- The body supplies 3.15 V logic; back-powering it from the analyser is not needed
  and can damage the rail.
- Use ESD protection and keep the probe wires short at 750 kbaud–1.5 Mbaud.
- This is a read-only capture: do not transmit on TXD.

## 7. Provenance

- Pinout and 750 kbaud framing: `Entropy512/sigrok-dumps`, ILCE-A6000 captures
  `[H]` (second-hand).
- Frame/block rules, handshake and DMA path: av-cam static analysis `[S]`; see
  `07-lens.md` §3 and `17-emulator-and-isp.md`.
- Service connector `CN4906` and `CN4001`: service manual sheets 6-26 / 6-25
  `[S]`, transcribed in `16-service-manual.md`.
- Block lengths and startup order: a5000 1.10 reference, **not re-verified on
  A6000 3.21** `[?]`.
