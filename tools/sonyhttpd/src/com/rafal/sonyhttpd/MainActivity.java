package com.rafal.sonyhttpd;

import android.app.Activity;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Live view + OSD + HTTP control in one app.
 *
 * Two things the A6000 insists on, both taken from Recipe Lab's working implementation:
 * the surface must be SURFACE_TYPE_PUSH_BUFFERS, and the first startPreview is refused —
 * it has to be asked again every 250 ms until it takes.
 *
 * The camera is opened through CameraEx and held for the whole session: the exposure
 * mode only survives while the session lives, so holding it is what makes "M" stick.
 *
 *   /                                             fixed JSON
 *   /params                                       every parameter the camera exposes
 *   /cls?name=com.sony.scalar.hardware.CameraEx   reflection dump of a Sony class
 *   /set?scene-mode=manual-exposure&shutter=1/125&aperture=5.6&iso=400
 *   /exit                                         close the app
 */
public class MainActivity extends Activity implements SurfaceHolder.Callback {

    private static final String TAG = "sonyhttpd";
    private static final int PORT = 10000;
    private static final int RESTART_TRIES = 24;
    private static final int RESTART_MS = 250;

    private final Object lock = new Object();
    private final Handler handler = new Handler();

    private Camera camera;
    private Object camex;
    private SurfaceHolder holder;

    private TextView status;
    private Thread server;
    private ServerSocket serverSocket;
    private android.os.PowerManager.WakeLock wakeLock;
    private volatile String lastRequest = "-";
    private volatile String zoomInfo = "-";
    private Object displayManager;
    private volatile boolean graphicsOff;
    private int restartTries;
    private final StringBuilder keyLog = new StringBuilder();
    private volatile String scalarState = "-";
    private final java.util.concurrent.ExecutorService camExec =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile boolean cameraStuck;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // No window title bar: HDMI mirrors the LCD, and the bar would end up in the stream.
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);

        FrameLayout root = new FrameLayout(this);
        SurfaceView preview = new SurfaceView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(0x99000000);
        status.setPadding(12, 8, 12, 8);
        status.setText("starting");
        root.addView(status, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        setContentView(root);

        holder = preview.getHolder();
        // Required on Android 2.3: without it the camera preview never starts.
        holder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        holder.addCallback(this);

        acquireWakeLock();
        startServer();
        startKeyPolling();
    }

    // ---- camera ---------------------------------------------------------------

    /**
     * Subscribes to zoom changes through a dynamic proxy. ZoomInfo carries
     * opticalPosition and opticalMagnification as public fields, which is the only way to
     * read the zoom back from this body (Camera.Parameters reports zoom-supported=false).
     */
    private void registerZoomListener(Class<?> cx) {
        try {
            Class<?> lc = Class.forName("com.sony.scalar.hardware.CameraEx$ZoomChangeListener");
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(
                    lc.getClassLoader(), new Class<?>[]{lc},
                    new java.lang.reflect.InvocationHandler() {
                        public Object invoke(Object p, Method m, Object[] args) {
                            if ("onChanged".equals(m.getName()) && args != null && args.length > 0) {
                                zoomInfo = describeZoom(args[0]);
                            }
                            return null;
                        }
                    });
            cx.getMethod("setZoomChangeListener", lc).invoke(camex, proxy);
        } catch (Throwable t) {
            Log.e(TAG, "zoom listener failed", t);
        }
    }

    private String describeZoom(Object info) {
        if (info == null) {
            return "no ZoomInfo";
        }
        try {
            Class<?> c = info.getClass();
            return "opticalPos=" + c.getField("opticalPosition").getInt(info)
                    + " opticalMag=" + c.getField("opticalMagnification").getInt(info)
                    + " digitalPos=" + c.getField("digitalPosition").getInt(info)
                    + " digitalMag=" + c.getField("digitalMagnification").getInt(info)
                    + " type=" + c.getField("digitalZoomType").get(info)
                    + " stopped=" + c.getField("stopped").getBoolean(info);
        } catch (Throwable t) {
            return "ZoomInfo unreadable: " + t;
        }
    }

    /** startZoom(direction, speed) for a while, then stopZoom(). */
    /** Hides or shows the overlay: HDMI mirrors the LCD, so the bar would end up in the stream. */
    private String setOsd(Map<String, String> q) {
        String v = q.containsKey("v") ? q.get("v") : "1";
        final boolean show = v.equals("1") || v.equalsIgnoreCase("on");
        runOnUiThread(new Runnable() {
            public void run() {
                status.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        });
        return "osd " + (show ? "on" : "off") + "\n";
    }

    /**
     * The camera's own display pipeline, the one Sony's app uses: separate video and
     * graphics planes, three output devices. /disp?g=0|1 switches the graphics plane,
     * /disp?out=panel|hdmi|finder routes the output.
     */
    private String displayCtl(Map<String, String> q) {
        StringBuilder log = new StringBuilder();
        Object dm = null;
        try {
            Class<?> c = Class.forName("com.sony.scalar.hardware.avio.DisplayManager");
            dm = displayManager();
            if (dm == null) {
                dm = c.newInstance();
                displayManager = dm;
            }
            log.append("active=").append(java.util.Arrays.toString(
                    (String[]) c.getMethod("getActiveDevices").invoke(dm))).append('\n');
            log.append("current=").append(c.getMethod("getActiveDevice").invoke(dm)).append('\n');

            if (q.containsKey("osd")) {
                // SRC's mechanism: the OSD is a per-device output, not a global plane.
                String v = q.get("osd");
                int colon = v.indexOf(':');
                String devPart = colon > 0 ? v.substring(0, colon) : v;
                String modePart = colon > 0 ? v.substring(colon + 1) : "off";
                String dev = devPart.equalsIgnoreCase("hdmi") ? "DEVICE_ID_HDMI"
                        : devPart.equalsIgnoreCase("panel") ? "DEVICE_ID_PANEL"
                        : devPart.equalsIgnoreCase("finder") ? "DEVICE_ID_FINDER" : devPart;
                String mode = modePart.equalsIgnoreCase("on") ? "OSD_OUTPUT_ON" : "OSD_OUTPUT_OFF";
                c.getMethod("setOSDOutput", String.class, String.class).invoke(dm, dev, mode);
                log.append("osd ").append(dev).append(" -> ").append(mode).append('\n');
            }
            if (q.containsKey("g")) {
                boolean on = q.get("g").equals("1") || q.get("g").equalsIgnoreCase("on");
                c.getMethod("controlGraphicsOutputAll", boolean.class).invoke(dm, on);
                graphicsOff = !on;
                log.append("graphics ").append(on ? "on" : "off").append('\n');
                if (!on) {
                    int ms = q.containsKey("ms") ? Integer.parseInt(q.get("ms")) : 5000;
                    handler.removeCallbacks(restoreGraphics);
                    handler.postDelayed(restoreGraphics, ms);
                    log.append("will restore graphics in ").append(ms).append(" ms\n");
                }
            }
            if (q.containsKey("out")) {
                String o = q.get("out");
                String dev = o.equalsIgnoreCase("panel") ? "DEVICE_ID_PANEL"
                        : o.equalsIgnoreCase("hdmi") ? "DEVICE_ID_HDMI"
                        : o.equalsIgnoreCase("finder") ? "DEVICE_ID_FINDER" : o;
                c.getMethod("switchDisplayOutputTo", String.class).invoke(dm, dev);
                log.append("output -> ").append(dev).append('\n');
            }
            log.append("active after=").append(java.util.Arrays.toString(
                    (String[]) c.getMethod("getActiveDevices").invoke(dm))).append('\n');
        } catch (Throwable t) {
            log.append("disp FAILED: ").append(t).append('\n');
        }
        return log.toString();
    }

    /** The single DisplayManager instance: one per app, finished on the way out. */
    private Object displayManager() {
        if (displayManager == null) {
            try {
                Class<?> c = Class.forName("com.sony.scalar.hardware.avio.DisplayManager");
                displayManager = c.newInstance();
            } catch (Throwable t) {
                Log.e(TAG, "DisplayManager could not be created", t);
            }
        }
        return displayManager;
    }

    /**
     * Puts the display back the way the camera expects it: OSD on for HDMI, graphics on,
     * then finish(). Called when the app is leaving, so an exit never leaves the camera
     * with its OSD hidden from HDMI or its UI invisible.
     */
    private void shutdownDisplay() {
        if (displayManager == null) {
            return;
        }
        try {
            Class<?> c = Class.forName("com.sony.scalar.hardware.avio.DisplayManager");
            if (graphicsOff) {
                c.getMethod("controlGraphicsOutputAll", boolean.class).invoke(displayManager, true);
                graphicsOff = false;
            }
            c.getMethod("setOSDOutput", String.class, String.class)
                    .invoke(displayManager, "DEVICE_ID_HDMI", "OSD_OUTPUT_ON");
            c.getMethod("finish").invoke(displayManager);
        } catch (Throwable t) {
            Log.e(TAG, "display shutdown failed", t);
        }
        displayManager = null;
    }

    /** Turns the graphics plane back on: leaving it off hides every UI, including the camera's own. */
    private final Runnable restoreGraphics = new Runnable() {
        public void run() {
            try {
                Class<?> c = Class.forName("com.sony.scalar.hardware.avio.DisplayManager");
                if (displayManager == null) {
                    displayManager = c.newInstance();
                }
                c.getMethod("controlGraphicsOutputAll", boolean.class).invoke(displayManager, true);
                graphicsOff = false;
                Log.i(TAG, "graphics restored");
            } catch (Throwable t) {
                Log.e(TAG, "graphics restore failed", t);
            }
        }
    };

    private String cameraZoom(Map<String, String> q) {
        synchronized (lock) {
            if (camex == null) {
                return "no CameraEx handle\n";
            }
            StringBuilder log = new StringBuilder();
            try {
                Class<?> cx = camex.getClass();
                String d = q.containsKey("dir") ? q.get("dir") : "in";
                // 0 = towards tele, 1 = towards wide (measured on the 16-50 PZ)
                int dir = d.equals("in") ? 0 : (d.equals("out") ? 1 : Integer.parseInt(d));
                int speed = Integer.parseInt(q.containsKey("speed") ? q.get("speed") : "1");
                int ms = Integer.parseInt(q.containsKey("ms") ? q.get("ms") : "500");
                log.append("startZoom(").append(dir).append(", ").append(speed).append(") for ")
                        .append(ms).append(" ms\n");
                cx.getMethod("startZoom", int.class, int.class).invoke(camex, dir, speed);
                Thread.sleep(ms);
                cx.getMethod("stopZoom").invoke(camex);
                Thread.sleep(300);
                log.append("zoom: ").append(zoomInfo).append('\n');
            } catch (Throwable t) {
                log.append("zoom FAILED: ").append(t).append('\n');
            }
            return log.toString();
        }
    }

    /** Sony's camera, opened the way Sony's own app opens it. */
    private boolean openCamera() {
        try {
            Class<?> cx = Class.forName("com.sony.scalar.hardware.CameraEx");
            Method open = cx.getMethod("open", int.class,
                    Class.forName("com.sony.scalar.hardware.CameraEx$OpenOptions"));
            camex = open.invoke(null, 0, null);
            camera = (Camera) cx.getMethod("getNormalCamera").invoke(camex);
            registerZoomListener(cx);
            Log.i(TAG, "camera opened through CameraEx");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "CameraEx.open failed, falling back to Camera.open", t);
            try {
                camera = Camera.open();
                return true;
            } catch (Throwable t2) {
                Log.e(TAG, "Camera.open failed too", t2);
                camera = null;
                return false;
            }
        }
    }

    private void releaseCamera() {
        try {
            if (camera != null) {
                camera.stopPreview();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (camex != null) {
                camex.getClass().getMethod("release").invoke(camex);
            }
        } catch (Throwable ignored) {
        }
        camex = null;
        camera = null;
    }

    /**
     * The A6000 refuses the first startPreview and the screen stays dark. Recipe Lab
     * retries every 250 ms until it takes; this is the same loop.
     */
    private final Runnable restartPreview = new Runnable() {
        public void run() {
            synchronized (lock) {
                if (camera == null) {
                    return;
                }
                try {
                    camera.startPreview();
                    if (restartTries > 0) {
                        setStatus("preview after " + (restartTries * RESTART_MS) + " ms, server on :" + PORT);
                    }
                } catch (Throwable t) {
                    if (++restartTries < RESTART_TRIES) {
                        handler.postDelayed(this, RESTART_MS);
                        return;
                    }
                    setStatus("preview failed after retries: " + t);
                    return;
                }
            }
            setStatus("preview running, server on :" + PORT);
            updateOverlay();
        }
    };

    public void surfaceCreated(SurfaceHolder h) {
        synchronized (lock) {
            try {
                if (camera == null && !openCamera()) {
                    setStatus("camera open failed");
                    return;
                }
                camera.setPreviewDisplay(h);
            } catch (Throwable t) {
                Log.e(TAG, "setPreviewDisplay failed", t);
                setStatus("setPreviewDisplay failed: " + t);
                return;
            }
        }
        restartTries = 0;
        handler.removeCallbacks(restartPreview);
        handler.post(restartPreview);
    }

    public void surfaceChanged(SurfaceHolder h, int format, int width, int height) {
    }

    public void surfaceDestroyed(SurfaceHolder h) {
        handler.removeCallbacks(restartPreview);
        synchronized (lock) {
            releaseCamera();
        }
    }

    // ---- HTTP -------------------------------------------------------------------

    private void startServer() {
        server = new Thread(new Runnable() {
            public void run() {
                ServerSocket ss = null;
                try {
                    ss = new ServerSocket(PORT);
                    serverSocket = ss;
                    while (true) {
                        Socket s = ss.accept();
                        handle(s);
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "server stopped", t);
                    setStatus("server error: " + t);
                } finally {
                    if (ss != null) {
                        try {
                            ss.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }, "sonyhttpd");
        server.setDaemon(true);
        server.start();
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(3000);
            String requestLine = readRequestLine(s.getInputStream());
            lastRequest = requestLine;

            String target = targetOf(requestLine);
            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) {
                path = target.substring(0, q);
                query = target.substring(q + 1);
            }

            String type = "text/plain; charset=utf-8";
            String body;

            if (path.startsWith("/params")) {
                body = withCamera(new java.util.concurrent.Callable<String>() {
                    public String call() {
                        return cameraParams();
                    }
                });
            } else if (path.startsWith("/keys")) {
                synchronized (keyLog) {
                    body = "scalar: " + scalarState + "\n"
                            + (keyLog.length() == 0 ? "(no key events)\n" : keyLog.toString());
                }
                type = "text/plain; charset=utf-8";
            } else if (path.startsWith("/disp")) {
                body = displayCtl(parse(query));
            } else if (path.startsWith("/osd")) {
                body = setOsd(parse(query));
            } else if (path.startsWith("/zoom")) {
                final Map<String, String> zq = parse(query);
                body = withCamera(new java.util.concurrent.Callable<String>() {
                    public String call() {
                        return cameraZoom(zq);
                    }
                });
            } else if (path.startsWith("/cls")) {
                body = dumpClass(parse(query).get("name"));
            } else if (path.startsWith("/set")) {
                final Map<String, String> sq = parse(query);
                body = withCamera(new java.util.concurrent.Callable<String>() {
                    public String call() {
                        return cameraSet(sq);
                    }
                });
            } else if (path.startsWith("/exit")) {
                body = "closing\n";
            } else {
                type = "application/json";
                body = "{\"ok\":true,\"app\":\"sonyhttpd\",\"request\":\""
                        + requestLine.replace('"', '\'') + "\"}";
            }

            updateOverlay();

            byte[] payload = body.getBytes("UTF-8");
            String head = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: " + type + "\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = s.getOutputStream();
            out.write(head.getBytes("US-ASCII"));
            out.write(payload);
            out.flush();

            if (path.startsWith("/exit")) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        finish();
                    }
                });
            }
        } catch (Throwable t) {
            Log.e(TAG, "handle failed", t);
        } finally {
            try {
                s.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private String cameraParams() {
        synchronized (lock) {
            if (camera == null) {
                return "# camera not open (no preview surface)\n";
            }
            try {
                String flat = camera.getParameters().flatten();
                return "# " + flat.split(";").length + " entries\n" + flat.replace(';', '\n');
            } catch (Throwable t) {
                return "# FAILED: " + t + "\n";
            }
        }
    }

    private String cameraSet(Map<String, String> q) {
        synchronized (lock) {
            StringBuilder log = new StringBuilder();
            if (camera == null) {
                return "# camera not open (no preview surface)\n";
            }
            long start = System.currentTimeMillis();
            try {
                // The exposure mode has to land before shutter and aperture: the camera
                // validates each write against the mode it currently holds.
                if (q.containsKey("scene-mode")) {
                    Camera.Parameters mode = camera.getParameters();
                    mode.set("scene-mode", q.get("scene-mode"));
                    camera.setParameters(mode);
                    log.append("write scene-mode=").append(q.get("scene-mode")).append(" (applied)\n");
                }

                Camera.Parameters p = camera.getParameters();
                Integer apertureTarget = null;
                for (Map.Entry<String, String> e : q.entrySet()) {
                    String k = e.getKey();
                    String v = e.getValue();
                    if (k.equals("scene-mode")) {
                        continue;
                    }
                    try {
                        if (k.equals("iso")) {
                            p.set("iso-sensitivity", v);
                        } else if (k.equals("shutter")) {
                            String[] nd = v.split("/");
                            if (nd.length != 2) {
                                log.append("write shutter needs 1/125\n");
                                continue;
                            }
                            p.set("shutter-speed-nume", nd[0].trim());
                            p.set("shutter-speed-deno", nd[1].trim());
                        } else if (k.equals("aperture")) {
                            apertureTarget = Integer.valueOf(
                                    String.valueOf((int) Math.round(Double.parseDouble(v) * 100.0)));
                        } else {
                            p.set(k, v);
                        }
                        log.append("write ").append(k).append('=').append(v).append('\n');
                    } catch (Throwable t) {
                        log.append("write ").append(k).append(" FAILED: ").append(t.getMessage()).append('\n');
                    }
                }

                camera.setParameters(p);
                log.append("setParameters ok in ").append(System.currentTimeMillis() - start).append(" ms\n");

                if (apertureTarget != null) {
                    log.append(stepAperture(apertureTarget.intValue()));
                }

                Camera.Parameters after = camera.getParameters();
                String[] keys = {"scene-mode", "iso-sensitivity", "shutter-speed-nume",
                        "shutter-speed-deno", "aperture", "whitebalance", "exposure-compensation"};
                for (String k : keys) {
                    log.append("read ").append(k).append('=').append(after.get(k)).append('\n');
                }
            } catch (Throwable t) {
                Log.e(TAG, "cameraSet", t);
                log.append("FAILED: ").append(t).append('\n');
            }
            return log.toString();
        }
    }

    /**
     * Walks the iris with CameraEx's own step calls until the camera reports the wanted
     * value. Parameters cannot set the aperture at all; this is the only path that moves it.
     */
    private String stepAperture(int target) {
        StringBuilder log = new StringBuilder();
        if (camex == null) {
            return "aperture: no CameraEx handle, cannot step\n";
        }
        try {
            Class<?> cx = camex.getClass();
            Method inc = cx.getMethod("incrementAperture");
            Method dec = cx.getMethod("decrementAperture");
            for (int i = 0; i < 30; i++) {
                String cur = camera.getParameters().get("aperture");
                if (cur == null || cur.length() == 0) {
                    break;
                }
                int curVal = Integer.parseInt(cur);
                if (curVal == target) {
                    return log.append("aperture reached ").append(target)
                            .append(" after ").append(i).append(" steps\n").toString();
                }
                if (target > curVal) {
                    inc.invoke(camex);
                } else {
                    dec.invoke(camex);
                }
                Thread.sleep(120);
            }
            log.append("aperture did not reach ").append(target)
                    .append(", camera says ").append(camera.getParameters().get("aperture")).append('\n');
        } catch (Throwable t) {
            log.append("aperture step FAILED: ").append(t).append('\n');
        }
        return log.toString();
    }

    private String dumpClass(String name) {
        StringBuilder sb = new StringBuilder();
        if (name == null || name.length() == 0) {
            return "usage: /cls?name=com.sony.scalar.hardware.CameraEx\n";
        }
        try {
            Class<?> c = Class.forName(name);
            sb.append("class ").append(c.getName()).append('\n');
            Method[] methods = c.getMethods();
            for (int i = 0; i < methods.length; i++) {
                sb.append(methods[i].toString()).append('\n');
            }
            java.lang.reflect.Field[] fields = c.getFields();
            for (int i = 0; i < fields.length; i++) {
                sb.append("field ").append(fields[i].toString()).append('\n');
            }
            sb.append("# ").append(methods.length).append(" methods, ")
              .append(fields.length).append(" fields\n");
        } catch (Throwable t) {
            sb.append("FAILED: ").append(t).append('\n');
        }
        return sb.toString();
    }

    // ---- OSD --------------------------------------------------------------------

    private void updateOverlay() {
        final StringBuilder sb = new StringBuilder();
        sb.append(lastRequest).append('\n');
        synchronized (lock) {
            if (camera == null) {
                sb.append("camera closed");
            } else {
                try {
                    Camera.Parameters p = camera.getParameters();
                    String iso = p.get("iso-sensitivity");
                    String nume = p.get("shutter-speed-nume");
                    String deno = p.get("shutter-speed-deno");
                    String apr = p.get("aperture");
                    String mode = p.get("scene-mode");
                    // Sony's footer line: shutter, aperture, ISO — plus EV and the mode.
                    sb.append("ISO ").append("0".equals(iso) ? "AUTO" : iso);
                    sb.append("   ").append(nume).append('/').append(deno);
                    if (apr != null && apr.length() > 0) {
                        sb.append("   f/").append(Double.parseDouble(apr) / 100.0);
                    }
                    String ev = p.get("exposure-compensation");
                    if (ev != null && ev.length() > 0) {
                        sb.append("   EV ").append(Integer.parseInt(ev) > 0 ? "+" : "")
                                .append(ev);
                    }
                    sb.append("   ").append(shortMode(mode));
                    sb.append("   ").append(zoomInfo);
                } catch (Throwable t) {
                    sb.append("params failed: ").append(t);
                }
            }
        }
        runOnUiThread(new Runnable() {
            public void run() {
                status.setText(sb.toString());
            }
        });
    }

    /** M in one letter, the way the camera's own OSD writes it. */
    private String shortMode(String mode) {
        if (mode == null) {
            return "?";
        }
        if (mode.startsWith("manual")) {
            return "M";
        }
        if (mode.startsWith("shutter")) {
            return "S";
        }
        if (mode.startsWith("aperture")) {
            return "A";
        }
        if (mode.startsWith("program")) {
            return "P";
        }
        return mode;
    }

    // ---- keys -----------------------------------------------------------------

    /**
     * No key ever arrives as a KeyEvent on this body: a plain application is given none.
     * Sony's app reads the hardware directly instead — ScalarInput.getKeyStatus() on the
     * dial counters and on the buttons — and so does this, because the camera keys are
     * counters and levels rather than events.
     */
    private void startKeyPolling() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    Class<?> si = Class.forName("com.sony.scalar.sysutil.ScalarInput");
                    Method gks = si.getMethod("getKeyStatus", int.class);
                    int kuruCWc = si.getField("ISV_DIAL_KURU_CLOCKWISE").getInt(null);
                    int kuruCCWc = si.getField("ISV_DIAL_KURU_COUNTERCW").getInt(null);
                    int d1CWc = si.getField("ISV_DIAL_1_CLOCKWISE").getInt(null);
                    int d1CCWc = si.getField("ISV_DIAL_1_COUNTERCW").getInt(null);
                    int menuC = si.getField("ISV_KEY_MENU").getInt(null);
                    int dispC = si.getField("ISV_KEY_DISP").getInt(null);

                    int kuruCW = status(gks, kuruCWc);
                    int kuruCCW = status(gks, kuruCCWc);
                    int d1CW = status(gks, d1CWc);
                    int d1CCW = status(gks, d1CCWc);
                    boolean menuWas = status(gks, menuC) == 1;
                    boolean dispWas = status(gks, dispC) == 1;

                    while (true) {
                        Thread.sleep(25);

                        int c1 = status(gks, kuruCWc);
                        int c2 = status(gks, kuruCCWc);
                        int e1 = status(gks, d1CWc);
                        int e2 = status(gks, d1CCWc);
                        boolean menu = status(gks, menuC) == 1;
                        boolean disp = status(gks, dispC) == 1;

                        scalarState = "kuru " + kuruCW + "/" + kuruCCW + " -> " + c1 + "/" + c2
                                + "  dial1 " + d1CW + "/" + d1CCW + " -> " + e1 + "/" + e2
                                + "  menu=" + menu + " disp=" + disp;

                        // The dial counters stay at zero on this body; the dials arrive as
                        // KeyEvents instead (scan 525/526 top, 528/529 rear).
                        kuruCW = c1;
                        kuruCCW = c2;
                        d1CW = e1;
                        d1CCW = e2;

                        if (menu && !menuWas) {
                            toggleOsd();
                        }
                        if (disp && !dispWas) {
                            toggleOsd();
                        }
                        menuWas = menu;
                        dispWas = disp;
                    }
                } catch (Throwable t2) {
                    Log.e(TAG, "key polling stopped", t2);
                }
            }
        }, "sonykeys");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Runs a camera operation with a deadline. A blocked native call cannot be interrupted,
     * so the task thread stays stuck; what this buys is that the HTTP side keeps answering
     * and reports the freeze instead of hanging with it.
     */
    private String withCamera(java.util.concurrent.Callable<String> task) {
        if (cameraStuck) {
            return "# camera is not answering; restart the body (mode dial changed?)\n";
        }
        java.util.concurrent.Future<String> future = camExec.submit(task);
        try {
            return future.get(6, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException te) {
            cameraStuck = true;
            future.cancel(true);
            Log.e(TAG, "camera call timed out");
            return "# timeout: no answer from the camera in 6 s; the session is stuck\n";
        } catch (Throwable t) {
            return "# " + t + "\n";
        }
    }

    private int status(Method gks, int code) {
        try {
            Object ks = gks.invoke(null, Integer.valueOf(code));
            if (ks == null) {
                return 0;
            }
            return ks.getClass().getField("status").getInt(ks);
        } catch (Throwable t) {
            return 0;
        }
    }

    private void stepShutter(boolean up) {
        synchronized (lock) {
            if (camex == null) {
                return;
            }
            try {
                camex.getClass()
                        .getMethod(up ? "incrementShutterSpeed" : "decrementShutterSpeed")
                        .invoke(camex);
            } catch (Throwable t) {
                Log.e(TAG, "shutter step failed", t);
            }
        }
        updateOverlay();
    }

    private void stepApertureKey(boolean up) {
        synchronized (lock) {
            if (camex == null) {
                return;
            }
            try {
                camex.getClass()
                        .getMethod(up ? "incrementAperture" : "decrementAperture")
                        .invoke(camex);
            } catch (Throwable t) {
                Log.e(TAG, "aperture step failed", t);
            }
        }
        updateOverlay();
    }

    private void toggleOsd() {
        runOnUiThread(new Runnable() {
            public void run() {
                status.setVisibility(status.getVisibility() == View.VISIBLE
                        ? View.GONE : View.VISIBLE);
            }
        });
    }

    private void recordKey(String what, int keyCode, KeyEvent event) {
        synchronized (keyLog) {
            if (keyLog.length() > 4000) {
                keyLog.delete(0, keyLog.length() - 2000);
            }
            keyLog.append(what).append(" code=").append(keyCode)
                    .append(" scan=").append(event.getScanCode())
                    .append(" repeat=").append(event.getRepeatCount()).append('\n');
        }
    }

    /**
     * The top dial is handled by the firmware (it changes the aperture on its own), so it is
     * deliberately not mapped here. The rear dial is not: it arrives as scan 528/529 and does
     * nothing, so it drives the shutter through CameraEx.
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        recordKey("down", keyCode, event);
        switch (event.getScanCode()) {
            case 528:  // DIAL2_RIGHT (rear wheel)
            case 522:  // SHUTTLE_RIGHT, should another body use it
                stepShutter(true);
                return true;
            case 529:  // DIAL2_LEFT
            case 523:  // SHUTTLE_LEFT
                stepShutter(false);
                return true;
            default:
                break;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        recordKey("up", keyCode, event);
        return super.onKeyUp(keyCode, event);
    }

    private void setStatus(final String text) {
        Log.i(TAG, text);
        runOnUiThread(new Runnable() {
            public void run() {
                status.setText(text);
            }
        });
    }

    // ---- helpers ----------------------------------------------------------------

    private Map<String, String> parse(String query) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        if (query == null || query.length() == 0) {
            return map;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(pair.substring(0, eq), pair.substring(eq + 1));
            }
        }
        return map;
    }

    private String targetOf(String requestLine) {
        String[] parts = requestLine.split(" ");
        return parts.length >= 2 ? parts[1] : "/";
    }

    private String readRequestLine(InputStream in) throws Exception {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int b;
        int newlines = 0;
        while ((b = in.read()) != -1) {
            head.write(b);
            if (head.size() > 4096) {
                break;
            }
            if (b == '\n') {
                newlines++;
                if (newlines >= 2) {
                    break;
                }
            } else if (b != '\r') {
                newlines = 0;
            }
        }
        String text = head.toString("UTF-8");
        int lineEnd = text.indexOf('\n');
        String line = lineEnd < 0 ? text : text.substring(0, lineEnd);
        return line.replace("\r", "").trim();
    }

    private void acquireWakeLock() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(android.os.PowerManager.SCREEN_DIM_WAKE_LOCK, "sonyhttpd");
            wakeLock.acquire();
        } catch (Throwable t) {
            Log.e(TAG, "wake lock failed", t);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (graphicsOff) {
            restoreGraphics.run();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(restartPreview);
        // Accept() blocks; interrupting the thread does not release the socket, so the
        // server survived every /exit until it was closed here.
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Throwable ignored) {
            }
            serverSocket = null;
        }
        shutdownDisplay();
        if (server != null) {
            server.interrupt();
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }
}
