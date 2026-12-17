package com.hjz.padagent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 平板端：监听 UDP 指令，用无障碍手势模拟刷视频操作，并可显示触控板光标。
 * 端口 45678，协议为 ASCII 文本，前缀 PADR:。
 */
public class PadAccessibilityService extends AccessibilityService {

    public static final int PORT = 45678;
    public static final String PREFIX = "PADR:";

    public static volatile boolean connected = false;
    public static volatile boolean listening = false;
    public static volatile String lastCmd = "";

    private static final String TAG = "PadRemoteAgent";

    /** 进度条所在高度（屏幕高度比例），长按快进/回退时沿着这条线拖动。 */
    private static final float Y_BAR = 0.955f;
    /** 速度 1x 时的每次拖动步长（屏幕宽度比例），实际步长 = BASE_SEEK_STEP * speed */
    private static final float BASE_SEEK_STEP = 0.020f;
    private static final float SEEK_START = 0.45f;
    /** 快进/回退速度档位 1..5，由手机端 SPEED:n 指令设置 */
    private volatile int speed = 3;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean running = false;
    private DatagramSocket socket;
    private Thread rxThread;

    private boolean seeking = false;
    private float seekPos = SEEK_START;
    private float seekDir = 0f;

    // 触控板光标
    private WindowManager wm;
    private View cursorView;
    private WindowManager.LayoutParams cursorLp;
    private int cursorSize;
    private float cursorX = 0.5f;
    private float cursorY = 0.5f;

    // 触控板拖拽（continueStroke 连续手势）
    private boolean dragging = false;
    private GestureDescription.StrokeDescription lastStroke;
    private float dragLastPxX = 0f;
    private float dragLastPxY = 0f;
    private long dragQueueEnd = 0L;

    private final Runnable dragTicker = new Runnable() {
        @Override
        public void run() {
            if (!dragging) return;
            long now = SystemClock.uptimeMillis();
            if (dragQueueEnd - now < 22L) {
                dispatchDragStep(dragLastPxX, dragLastPxY, 50L, true);
            }
            handler.postDelayed(this, 18L);
        }
    };

    private final Runnable seekRunnable = new Runnable() {
        @Override
        public void run() {
            if (!seeking) return;
            float[] wh = screenSize();
            float w = wh[0];
            float h = wh[1];
            float next = seekPos + seekDir * (BASE_SEEK_STEP * speed);
            if (next > 0.95f) next = 0.95f;
            if (next < 0.05f) next = 0.05f;
            if (Math.abs(next - seekPos) < 0.0001f) {
                seeking = false;
                return;
            }
            Path p = new Path();
            p.moveTo(seekPos * w, Y_BAR * h);
            p.lineTo(next * w, Y_BAR * h);
            GestureDescription.StrokeDescription st =
                    new GestureDescription.StrokeDescription(p, 0L, 200L);
            dispatchGesture(new GestureDescription.Builder().addStroke(st).build(), null, null);
            seekPos = next;
            handler.postDelayed(this, 240L);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        startListener();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不需要监听事件
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        connected = false;
        dragging = false;
        handler.removeCallbacks(dragTicker);
        stopListener();
        removeCursor();
        super.onDestroy();
    }

    private void startListener() {
        if (running) return;
        running = true;
        rxThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    socket = new DatagramSocket(null);
                    socket.setReuseAddress(true);
                    socket.bind(new InetSocketAddress(PORT));
                    listening = true;
                    Log.i(TAG, "UDP listening on " + PORT);
                    byte[] buf = new byte[512];
                    while (running) {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        socket.receive(pkt);
                        final String s = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(),
                                StandardCharsets.UTF_8).trim();
                        if (!s.startsWith(PREFIX)) continue;
                        final String cmd = s.substring(PREFIX.length()).trim();
                        Log.i(TAG, "RX " + cmd);
                        if (!cmd.equals("PING") && !cmd.startsWith("SPEED:")
                                && !cmd.startsWith("THEME:") && !cmd.startsWith("PTR:")
                                && !cmd.startsWith("DRAG:") && !cmd.equals("DRAG_DOWN")
                                && !cmd.equals("HIDE")) {
                            lastCmd = cmd;
                        }
                        if (cmd.equals("PING")) {
                            String reply = PREFIX + "PONG " + deviceId() + "|" + deviceName();
                            byte[] rb = reply.getBytes(StandardCharsets.UTF_8);
                            socket.send(new DatagramPacket(rb, rb.length, pkt.getAddress(), pkt.getPort()));
                        } else {
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    handle(cmd);
                                }
                            });
                        }
                    }
                } catch (Exception ignored) {
                }
                listening = false;
                Log.i(TAG, "UDP listener stopped");
            }
        }, "pad-agent-rx");
        rxThread.start();
    }

    private String deviceIdCache = null;

    private String deviceId() {
        if (deviceIdCache == null) {
            try {
                deviceIdCache = android.provider.Settings.Secure.getString(
                        getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            } catch (Exception ignored) {
            }
            if (deviceIdCache == null || deviceIdCache.isEmpty()) deviceIdCache = Build.MODEL;
        }
        return deviceIdCache;
    }

    private String deviceName() {
        return Build.BRAND + " " + Build.MODEL;
    }

    private void stopListener() {
        listening = false;
        running = false;
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        socket = null;
    }

    private void handle(String cmd) {
        Log.i(TAG, "HANDLE " + cmd);
        if (cmd.equals("NEXT")) {
            swipe(0.50f, 0.68f, 0.50f, 0.28f, 160L);
        } else if (cmd.equals("PREV")) {
            swipe(0.50f, 0.36f, 0.50f, 0.78f, 160L);
        } else if (cmd.equals("TAP")) {
            tap(0.50f, 0.50f);
        } else if (cmd.equals("FF_START")) {
            startSeek(1f);
        } else if (cmd.equals("REW_START")) {
            startSeek(-1f);
        } else if (cmd.equals("FF_STOP") || cmd.equals("REW_STOP")) {
            seeking = false;
            handler.removeCallbacks(seekRunnable);
        } else if (cmd.startsWith("SPEED:")) {
            try {
                int v = Integer.parseInt(cmd.substring(6).trim());
                if (v < 1) v = 1;
                if (v > 5) v = 5;
                speed = v;
                Log.i(TAG, "SPEED set to " + speed);
            } catch (Exception ignored) {
            }
        } else if (cmd.startsWith("PTR:")) {
            try {
                String[] p = cmd.split(":");
                float x = Float.parseFloat(p[1]);
                float y = Float.parseFloat(p[2]);
                moveCursor(x, y);
            } catch (Exception ignored) {
            }
        } else if (cmd.equals("CLICK")) {
            ensureCursor();
            tap(cursorX, cursorY);
        } else if (cmd.equals("SCROLL:UP")) {
            swipe(0.50f, 0.63f, 0.50f, 0.49f, 150L);
        } else if (cmd.equals("SCROLL:DOWN")) {
            swipe(0.50f, 0.45f, 0.50f, 0.59f, 150L);
        } else if (cmd.equals("DRAG_DOWN")) {
            startDrag();
        } else if (cmd.startsWith("DRAG:")) {
            try {
                String[] p = cmd.split(":");
                moveDrag(Float.parseFloat(p[1]), Float.parseFloat(p[2]));
            } catch (Exception ignored) {
            }
        } else if (cmd.equals("DRAG_UP")) {
            endDrag();
        } else if (cmd.startsWith("THEME:")) {
            try {
                int v = Integer.parseInt(cmd.substring(6).trim());
                if (v < 0) v = 0;
                if (v > 6) v = 6;
                getSharedPreferences("padagent", MODE_PRIVATE).edit().putInt("padtheme", v).apply();
                Log.i(TAG, "THEME set to " + v);
            } catch (Exception ignored) {
            }
        } else if (cmd.equals("HIDE")) {
            endDrag();
            removeCursor();
        }
    }

    // ---------------- 触控板拖拽 ----------------

    private void startDrag() {
        if (dragging) return;
        float[] wh = screenSize();
        float px = cursorX * wh[0];
        float py = cursorY * wh[1];
        try {
            Path p = new Path();
            p.moveTo(px, py);
            GestureDescription.StrokeDescription s =
                    new GestureDescription.StrokeDescription(p, 0L, 40L, true);
            boolean ok = dispatchGesture(new GestureDescription.Builder().addStroke(s).build(), null, null);
            Log.i(TAG, "drag start dispatch=" + ok);
            lastStroke = s;
            dragLastPxX = px;
            dragLastPxY = py;
            dragQueueEnd = SystemClock.uptimeMillis() + 40L;
            dragging = true;
            handler.post(dragTicker);
        } catch (Exception e) {
            Log.i(TAG, "startDrag fail: " + e);
            dragging = false;
        }
    }

    private void moveDrag(float x, float y) {
        cursorX = Math.max(0.01f, Math.min(0.99f, x));
        cursorY = Math.max(0.01f, Math.min(0.99f, y));
        if (cursorView != null) {
            try {
                positionCursor();
                wm.updateViewLayout(cursorView, cursorLp);
            } catch (Exception ignored) {
            }
        }
        if (!dragging) return;
        float[] wh = screenSize();
        float nx = cursorX * wh[0];
        float ny = cursorY * wh[1];
        double dist = Math.hypot(nx - dragLastPxX, ny - dragLastPxY);
        if (dist < 3.0) return;
        dispatchDragStep(nx, ny, 26L, true);
    }

    private void dispatchDragStep(float nx, float ny, long dur, boolean willContinue) {
        if (lastStroke == null) return;
        try {
            Path p = new Path();
            p.moveTo(dragLastPxX, dragLastPxY);
            if (nx != dragLastPxX || ny != dragLastPxY) p.lineTo(nx, ny);
            GestureDescription.StrokeDescription c =
                    lastStroke.continueStroke(p, 0L, Math.max(1L, dur), willContinue);
            boolean ok = dispatchGesture(new GestureDescription.Builder().addStroke(c).build(), null, null);
            Log.i(TAG, "drag step dispatch=" + ok + " dur=" + dur);
            lastStroke = c;
            dragLastPxX = nx;
            dragLastPxY = ny;
            dragQueueEnd = Math.max(SystemClock.uptimeMillis(), dragQueueEnd) + Math.max(1L, dur);
        } catch (Exception e) {
            Log.i(TAG, "drag step fail: " + e);
        }
    }

    private void endDrag() {
        if (!dragging) return;
        dragging = false;
        handler.removeCallbacks(dragTicker);
        if (lastStroke != null) {
            try {
                Path p = new Path();
                p.moveTo(dragLastPxX, dragLastPxY);
                GestureDescription.StrokeDescription c =
                        lastStroke.continueStroke(p, 0L, 30L, false);
                dispatchGesture(new GestureDescription.Builder().addStroke(c).build(), null, null);
            } catch (Exception e) {
                Log.i(TAG, "endDrag fail: " + e);
            }
        }
        lastStroke = null;
    }

    private void startSeek(float dir) {
        handler.removeCallbacks(seekRunnable);
        seekDir = dir;
        seekPos = SEEK_START;
        seeking = true;
        handler.post(seekRunnable);
    }

    // ---------------- 触控板光标 ----------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void ensureCursor() {
        if (cursorView != null) return;
        try {
            if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            cursorSize = dp(18);
            View v = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0xE6FFFFFF);
            g.setStroke(dp(2), 0xCC111827);
            v.setBackground(g);
            cursorLp = new WindowManager.LayoutParams(
                    cursorSize, cursorSize,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            cursorLp.gravity = Gravity.TOP | Gravity.START;
            positionCursor();
            wm.addView(v, cursorLp);
            cursorView = v;
        } catch (Exception e) {
            Log.i(TAG, "cursor add failed: " + e);
            cursorView = null;
        }
    }

    private void positionCursor() {
        if (cursorLp == null) return;
        float[] wh = screenSize();
        cursorLp.x = (int) (cursorX * wh[0]) - cursorSize / 2;
        cursorLp.y = (int) (cursorY * wh[1]) - cursorSize / 2;
    }

    private void moveCursor(float x, float y) {
        cursorX = Math.max(0.01f, Math.min(0.99f, x));
        cursorY = Math.max(0.01f, Math.min(0.99f, y));
        if (cursorView == null) {
            ensureCursor();
            return;
        }
        try {
            positionCursor();
            wm.updateViewLayout(cursorView, cursorLp);
        } catch (Exception ignored) {
        }
    }

    private void removeCursor() {
        if (cursorView != null) {
            try {
                wm.removeView(cursorView);
            } catch (Exception ignored) {
            }
        }
        cursorView = null;
        cursorLp = null;
    }

    // ---------------- 手势 ----------------

    private float[] screenSize() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager w = getSystemService(WindowManager.class);
                if (w != null) {
                    Rect r = w.getCurrentWindowMetrics().getBounds();
                    if (r.width() > 0 && r.height() > 0) {
                        return new float[]{r.width(), r.height()};
                    }
                }
            }
        } catch (Exception ignored) {
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return new float[]{dm.widthPixels, dm.heightPixels};
    }

    private void swipe(float x1, float y1, float x2, float y2, long duration) {
        float[] wh = screenSize();
        Path p = new Path();
        p.moveTo(x1 * wh[0], y1 * wh[1]);
        p.lineTo(x2 * wh[0], y2 * wh[1]);
        GestureDescription.StrokeDescription st =
                new GestureDescription.StrokeDescription(p, 0L, duration);
        dispatchGesture(new GestureDescription.Builder().addStroke(st).build(), null, null);
    }

    private void tap(float nx, float ny) {
        float[] wh = screenSize();
        Path p = new Path();
        p.moveTo(nx * wh[0], ny * wh[1]);
        GestureDescription.StrokeDescription st =
                new GestureDescription.StrokeDescription(p, 0L, 70L);
        dispatchGesture(new GestureDescription.Builder().addStroke(st).build(), null, null);
    }
}
