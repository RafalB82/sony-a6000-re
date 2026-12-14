#!/usr/bin/env python3
"""Klient Sony Camera Remote API (ILCE-6100 przez bramkę OpenWrt).

Kamera pracuje w trybie [Steruj smartf.] (SSID DIRECT-xxxx) i udostępnia
API JSON-RPC na porcie 10000. Router OpenWrt łączy się z tym AP jako STA,
własną strefę `cam` i NAT, więc kamera jest osiągalna z LAN pod adresem
192.168.122.1. To NIE jest nowszy Camera Remote SDK (port 8080).

Użycie:
  sony_remote.py [--host IP] [--port N] info
  sony_remote.py apis
  sony_remote.py get  <method> [param ...]
  sony_remote.py set  <iso|shutter|aperture|quality|format|exposure> <wartość>
  sony_remote.py zoom <in|out> [--seconds N] [--step]
  sony_remote.py events [--version 1.8]

Przykłady:
  sony_remote.py set iso 400
  sony_remote.py set shutter 1/125
  sony_remote.py set aperture 5.6
  sony_remote.py zoom in --seconds 2
  sony_remote.py zoom out --step
  sony_remote.py get getAvailableIsoSpeedRate

Wartości do `set` są sprawdzane przeciwko getAvailable* (nie getSupported*),
czyli temu, co kamera faktycznie dopuszcza w bieżącym trybie (movie/manual).
"""
import argparse
import json
import sys
import time
import urllib.error
import urllib.request

DEFAULT_HOST = "192.168.122.1"
DEFAULT_PORT = 10000
SERVICE = "camera"


class ApiError(Exception):
    pass


class Camera:
    def __init__(self, host=DEFAULT_HOST, port=DEFAULT_PORT, timeout=10):
        self.url = f"http://{host}:{port}/sony/{SERVICE}"
        self.timeout = timeout

    def call(self, method, params=None, version="1.0"):
        body = json.dumps({
            "method": method,
            "params": params or [],
            "id": 1,
            "version": version,
        }).encode()
        req = urllib.request.Request(
            self.url, data=body, headers={"Content-Type": "application/json"}
        )
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                data = json.loads(resp.read().decode())
        except urllib.error.HTTPError as e:
            raise ApiError(f"HTTP {e.code}: {e.read().decode(errors='replace')[:200]}")
        except Exception as e:
            raise ApiError(str(e))
        if "error" in data:
            raise ApiError(f"{method}: error {data['error']}")
        return data

    def available(self):
        return set(self.call("getAvailableApiList")["result"][0])

    def require(self, method):
        if method not in self.available():
            raise ApiError(
                f"{method} nie jest teraz dostępne — sprawdź 'apis' i tryb kamery"
            )

    def events(self, version="1.8", long_poll=False):
        data = self.call("getEvent", [long_poll], version)
        out = []
        for e in data.get("result", []):
            if e is None:
                continue
            out.append(e)
        return out

    def settled(self, getter, attempts=6, delay=0.4):
        """Odczyt, który przestaje się zmieniać.

        Przysłona ma czas mechanicznego ustalania: po `setFNumber("4.5")`
        `getFNumber` potrafi zwrócić 7.1, a chwilę później 4.0. Dwa identyczne
        odczyty z rzędu traktujemy jako stan ustalony. Zwraca (wartość, flaga).
        """
        time.sleep(delay)  # kamera potrzebuje chwili, zanim odzwierciedli zapis
        prev = None
        value = None
        for i in range(attempts):
            if i:
                time.sleep(delay)
            value = self.call(getter)["result"]
            if prev is not None and value == prev:
                return value, True
            prev = value
        return value, False

    def zoom_position(self):
        """Zwraca zoomPosition; getEvent jest przyrostowy, publikowany z opóźnieniem."""
        self.events()  # opróżnij kolejkę
        time.sleep(0.4)
        pos = None
        for e in self.events():
            if isinstance(e, dict) and e.get("type") == "zoomInformation":
                pos = e.get("zoomPosition", pos)
        return pos


# wartość -> (setter, getter dostępnych wartości, indeks listy kandydatów)
AVAILABLE_GETTERS = {
    "iso": ("setIsoSpeedRate", "getAvailableIsoSpeedRate", 1),
    "shutter": ("setShutterSpeed", "getAvailableShutterSpeed", 1),
    "aperture": ("setFNumber", "getAvailableFNumber", 1),
    "quality": ("setMovieQuality", "getAvailableMovieQuality", 1),
    "exposure": ("setExposureMode", "getAvailableExposureMode", 1),
}


def candidates(cam, key):
    if key == "format":
        return cam.call("getAvailableMovieFileFormat")["result"][0]["candidate"]
    if key == "wb":
        # tryb WB -> temperatura z pary (tryb, zakres) w odpowiedzi API
        modes = {}
        for entry in cam.call("getAvailableWhiteBalance")["result"][1]:
            modes[entry["whiteBalanceMode"]] = entry.get("colorTemperatureRange") or []
        return modes
    setter, getter, idx = AVAILABLE_GETTERS[key]
    return cam.call(getter)["result"][idx]


def cmd_info(args, cam):
    app = cam.call("getApplicationInfo")["result"]
    print(f"aplikacja       : {app[0]} {app[1]}")
    print(f"shoot mode      : {cam.call('getShootMode')['result'][0]}")
    print(f"exposure mode   : {cam.call('getExposureMode')['result'][0]}")
    print(f"ISO / migawka   : {cam.call('getIsoSpeedRate')['result'][0]} / "
          f"{cam.call('getShutterSpeed')['result'][0]}")
    print(f"przysłona       : {cam.call('getFNumber')['result'][0]}")
    print(f"zoom position   : {cam.zoom_position()}")
    print(f"dostępne API    : {len(cam.available())}")


def cmd_apis(args, cam):
    for name in sorted(cam.available()):
        print(name)


def cmd_get(args, cam):
    params = []
    for raw in args.params:
        try:
            params.append(json.loads(raw))
        except ValueError:
            params.append(raw)
    print(json.dumps(cam.call(args.method, params, args.version), ensure_ascii=False))


def cmd_set(args, cam):
    key = args.key
    if key not in AVAILABLE_GETTERS and key not in ("format", "wb"):
        raise ApiError("brak klucza %r (iso, shutter, aperture, quality, format, exposure, wb)" % key)
    setters = {
        "format": "setMovieFileFormat",
        "wb": "setWhiteBalance",
    }
    setter = setters[key] if key in setters else AVAILABLE_GETTERS[key][0]
    cam.require(setter)
    allowed = candidates(cam, key)
    value = args.value
    kelvin = args.kelvin
    if key == "wb":
        if value not in allowed:
            raise ApiError(f"{key}: {value!r} niedostępne; dozwolone: {list(allowed)}")
        rng = allowed[value]
        if kelvin is not None:
            if not rng:
                raise ApiError(f"wb: tryb {value!r} nie przyjmuje temperatury")
            # API podaje [max, min, step]
            hi, lo = rng[0], rng[1]
            if not lo <= kelvin <= hi:
                raise ApiError(f"wb: temperatura {kelvin} poza zakresem {lo}-{hi}")
    elif value not in allowed:
        raise ApiError(f"{key}: {value!r} niedostępne; dozwolone: {allowed}")

    if key == "format":
        params = [{"movieFileFormat": value}]
    elif key == "wb":
        if kelvin is not None:
            params = [value, False, kelvin]
        elif rng and not args.kelvin:
            # tryb wymaga temperatury, a jej nie podano — kamera i tak jej nie
            # zastosuje (patrz docs/19 §7), więc odmawiamy zamiast udawać sukces
            raise ApiError(
                f"wb: tryb {value!r} wymaga --kelvin; kamera ignoruje wysłaną "
                f"temperaturę i ustawia 5500 K"
            )
        else:
            params = [value, False, 0]
    else:
        params = [value]
    result = cam.call(setter, params)
    print(f"{key} = {value} -> {json.dumps(result)}")
    reader = {
        "iso": "getIsoSpeedRate", "shutter": "getShutterSpeed",
        "aperture": "getFNumber", "quality": "getMovieQuality",
        "format": "getMovieFileFormat", "exposure": "getExposureMode",
        "wb": "getWhiteBalance",
    }[key]
    value_out, stable = cam.settled(reader)
    notes = []
    if not stable:
        notes.append("wartość nie ustabilizowała się")
    if value not in json.dumps(value_out, ensure_ascii=False):
        notes.append(f"kamera ustawiła inną wartość niż {value!r}")
    note = f"  (uwaga: {'; '.join(notes)})" if notes else ""
    print(f"odczyt: {json.dumps(value_out)}{note}")


def cmd_zoom(args, cam):
    cam.require("actZoom")
    before = cam.zoom_position()
    direction = args.direction
    if args.step:
        result = cam.call("actZoom", [direction, "1shot"])
        print(f"actZoom({direction}, 1shot) -> {json.dumps(result)}")
    else:
        if args.seconds <= 0:
            raise ApiError("--seconds musi być > 0")
        cam.call("actZoom", [direction, "start"])
        try:
            time.sleep(args.seconds)
        finally:
            cam.call("actZoom", [direction, "stop"])
        print(f"actZoom({direction}, start/stop {args.seconds}s) -> [0]")
    after = cam.zoom_position()
    print(f"zoomPosition: {before} -> {after}")


def cmd_events(args, cam):
    for e in cam.events(args.version):
        if isinstance(e, dict):
            t = e.get("type", "?")
            body = {k: v for k, v in e.items() if k != "type"}
            print(f"{t:28s} {json.dumps(body, ensure_ascii=False)[:300]}")
        else:
            print(json.dumps(e, ensure_ascii=False)[:300])


def main():
    p = argparse.ArgumentParser(description=__doc__,
                                formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--host", default=DEFAULT_HOST)
    p.add_argument("--port", type=int, default=DEFAULT_PORT)
    sub = p.add_subparsers(dest="cmd", required=True)

    sub.add_parser("info", help="podstawowy stan kamery")
    sub.add_parser("apis", help="lista aktualnie dostępnych metod")

    g = sub.add_parser("get", help="wywołaj dowolną metodę (bezpieczny odczyt)")
    g.add_argument("method")
    g.add_argument("params", nargs="*")
    g.add_argument("--version", default="1.0")

    s = sub.add_parser("set", help="zmiana ustawienia z walidacją getAvailable*")
    s.add_argument("key")
    s.add_argument("value")
    s.add_argument("--kelvin", type=int,
                   help="temperatura dla wb='Color Temperature' (kamera jej nie "
                        "stosuje — patrz docs/19 §7)")

    z = sub.add_parser("zoom", help="zoom in/out w bieżącym trybie")
    z.add_argument("direction", choices=["in", "out"])
    z.add_argument("--seconds", type=float, default=1.0)
    z.add_argument("--step", action="store_true",
                   help="pojedynczy krok (1shot); na a6100 bywa ignorowany — "
                        "12 wywołań potrafi nie ruszyć pozycji, więc do ruchu "
                        "używaj --seconds")

    e = sub.add_parser("events", help="pełny stan z getEvent")
    e.add_argument("--version", default="1.8")

    args = p.parse_args()
    cam = Camera(args.host, args.port)
    handlers = {
        "info": cmd_info, "apis": cmd_apis, "get": cmd_get,
        "set": cmd_set, "zoom": cmd_zoom, "events": cmd_events,
    }
    try:
        handlers[args.cmd](args, cam)
    except ApiError as exc:
        print(f"błąd: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
