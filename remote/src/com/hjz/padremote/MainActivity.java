package com.hjz.padremote;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手机端遥控器。
 * 首页：浅色元气风；触控板模式：保持暗色。
 * 音量+ 短按=上一个；长按=回退；音量- 短按=下一个；长按=快进；双击=暂停/继续；
 * 同时按住两个音量键=进入/退出触控板模式（触控板内可拖拽）。
 * 息屏/后台时由 RemoteKeyService（无障碍按键接管）继续处理音量键。
 */
public class MainActivity extends Activity {

    public static volatile boolean appForeground = false;

    // 主题切换转场：旧界面截图 + 圆点扩散揭示
    private static Bitmap pendingShot;
    private static float pendingCx, pendingCy;
    private static int pendingScrollY = 0;

    private static final int PORT = 45678;
    private static final String PREFIX = "PADR:";
    private static final long LONG_PRESS_MS = 380L;
    private static final long DRAG_HOLD_MS = 320L;
    private static final long DOUBlE_TAP_MS = 280L;
    private static final long DRAG_SEND_INTERVAL_MS = 30L;
    private static final long ONLINE_TIMEOUT_MS = 4500L;

    // 首页主题色（随主题切换，见 ThemePalette）
    private int INK, INK2, MUTED, CORAL, BLUE, MINT, ROSE, AMBER;
    private int HOME_TOP, HOME_MID, HOME_BOT, CARD_W, CARD_STROKE, INPUT_BG, INPUT_STROKE, LOG_COLOR;
    private ThemePalette th = ThemePalette.ALL[0];
    private int themeIdx = 0;

    // 触控板暗色调色盘（保持原暗色）
    private static final int D_BG = 0xFF0B0F17;
    private static final int D_TEXT = 0xFFE8EEF7;
    private static final int D_SUB = 0xFF8A97A8;
    private static final int D_ACCENT = 0xFF7C5CFF;

    private FrameLayout container;
    private View mainView;
    private View trackpadView;
    private FrameLayout trackpadSurface;
    private TextView trackpadHint;
    private boolean trackpadMode = false;

    private LinearLayout deviceListBox;
    private TextView scanHint;
    private String deviceSig = "";
    private TextView statusDot;
    private TextView statusTitle;
    private TextView statusSub;
    private TextView speedValue;
    private SeekBar speedBar;
    private TextView logView;

    private SharedPreferences prefs;
    private int speed = 3;

    // 触控板震动反馈
    private static final int HAPTIC_TICK = 0;
    private static final int HAPTIC_CLICK = 1;
    private static final int HAPTIC_HEAVY = 2;
    private static final int HAPTIC_DOUBLE = 3;
    private static final int HAPTIC_MOVE = 4;
    private static final int HAPTIC_SCROLL = 5;
    private Vibrator vibrator;
    private long lastHapticAt = 0L;
    private long lastMoveHapticAt = 0L;
    private long lastScrollHapticAt = 0L;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private DatagramSocket socket;
    private volatile boolean alive = true;

    private static class Device {
        String id, name, ip;
        long lastSeen;
    }

    private static final long DEVICE_TIMEOUT_MS = 4500L;
    private final java.util.LinkedHashMap<String, Device> devices = new java.util.LinkedHashMap<>();
    private String selectedId = "";

    // 按键状态
    private int keyInUse = 0;
    private boolean keyLongFired = false;
    private boolean secondTap = false;
    private int pendingSingleKey = 0;
    private boolean volUpDown = false;
    private boolean volDownDown = false;
    private final ArrayList<String> logs = new ArrayList<>();

    // 触控板状态
    private float curX = 0.5f;
    private float curY = 0.5f;
    private float tpLastX = 0f;
    private float tpLastY = 0f;
    private float tpDownX = 0f;
    private float tpDownY = 0f;
    private long tpDownTime = 0L;
    private boolean tpMoved = false;
    private boolean tpScrolling = false;
    private float tpLastAvgY = 0f;
    private float tpScrollAccum = 0f;
    private long lastPtrAt = 0L;
    private boolean ptrPending = false;
    private boolean tpDragging = false;
    private long lastDragSentAt = 0L;
    private boolean dragPending = false;

    private final Runnable dragStartRunnable = new Runnable() {
        @Override
        public void run() {
            if (!trackpadMode) return;
            tpDragging = true;
            lastDragSentAt = 0L;
            dragPending = false;
            haptic(HAPTIC_HEAVY);
            send("DRAG_DOWN");
            addLog("按住 → 拖拽开始（移动手指拖动，松手放下）");
        }
    };

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (keyInUse == KeyEvent.KEYCODE_VOLUME_UP) {
                keyLongFired = true;
                send("REW_START");
                addLog("音量+ 长按 → 回退进度（松手停）");
            } else if (keyInUse == KeyEvent.KEYCODE_VOLUME_DOWN) {
                keyLongFired = true;
                send("FF_START");
                addLog("音量− 长按 → 快进（松手停）");
            }
        }
    };

    private final Runnable pendingSingleRunnable = new Runnable() {
        @Override
        public void run() {
            int k = pendingSingleKey;
            pendingSingleKey = 0;
            if (k == KeyEvent.KEYCODE_VOLUME_UP) {
                send("PREV");
                addLog("音量+ 短按 → 上一个视频");
            } else if (k == KeyEvent.KEYCODE_VOLUME_DOWN) {
                send("NEXT");
                addLog("音量− 短按 → 下一个视频");
            }
        }
    };

    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            if (!alive) return;
            sendBroadcastPing();
            String ip = targetIp();
            if (!ip.isEmpty()) {
                sendTo(ip, PREFIX + "PING");
                sendTo(ip, PREFIX + "SPEED:" + speed);
                sendTo(ip, PREFIX + "THEME:" + themeIdx);
            }
            updateStatus();
            rebuildDeviceList();
            ui.postDelayed(this, 1500L);
        }
    };

    private void initVibrator() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager vm = (VibratorManager) getSystemService(VIBRATOR_MANAGER_SERVICE);
                vibrator = vm != null ? vm.getDefaultVibrator() : null;
            } else {
                vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            }
        } catch (Exception ignored) {
        }
    }

    private void haptic(int kind) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            long now = SystemClock.uptimeMillis();
            if (kind == HAPTIC_MOVE) {
                if (now - lastMoveHapticAt < 75L) return;
                lastMoveHapticAt = now;
            } else if (kind == HAPTIC_SCROLL) {
                if (now - lastScrollHapticAt < 32L) return;
                lastScrollHapticAt = now;
                lastHapticAt = now;
            } else if (kind == HAPTIC_TICK) {
                if (now - lastHapticAt < 45L) return;
                lastHapticAt = now;
            } else {
                lastHapticAt = now;
            }
            // 该机型的 Composition 原语列表为空，改用带振幅的波形统一调轻，手感可控
            VibrationEffect e;
            switch (kind) {
                case HAPTIC_CLICK:
                    e = VibrationEffect.createOneShot(18L, 160);
                    break;
                case HAPTIC_HEAVY:
                    e = VibrationEffect.createWaveform(new long[]{0L, 20L, 8L, 12L},
                            new int[]{0, 190, 0, 135}, -1);
                    break;
                case HAPTIC_DOUBLE:
                    e = VibrationEffect.createWaveform(new long[]{0L, 14L, 70L, 12L},
                            new int[]{0, 145, 0, 120}, -1);
                    break;
                case HAPTIC_MOVE:
                    e = VibrationEffect.createOneShot(4L, 32);
                    break;
                case HAPTIC_SCROLL:
                    // 鼠标滚轮段落感：短促扎实的一次“咔哒”，尾段轻收
                    e = VibrationEffect.createWaveform(new long[]{0L, 8L, 2L, 2L},
                            new int[]{0, 200, 0, 130}, -1);
                    break;
                default:
                    e = VibrationEffect.createOneShot(7L, 85);
                    break;
            }
            vibrator.vibrate(e);
            android.util.Log.i("PadRemoteHaptic", "haptic kind=" + kind);
        } catch (Exception ignored) {
        }
    }

    private void captureThemeTransition(View v) {
        try {
            View decor = getWindow().getDecorView();
            int w = decor.getWidth(), h = decor.getHeight();
            if (w <= 0 || h <= 0) return;
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            decor.draw(c);
            pendingShot = bmp;
            int[] loc = new int[2];
            v.getLocationInWindow(loc);
            pendingCx = loc[0] + v.getWidth() / 2f;
            pendingCy = loc[1] + v.getHeight() / 2f;
            if (mainView instanceof ScrollView) {
                pendingScrollY = ((ScrollView) mainView).getScrollY();
            }
        } catch (Exception ignored) {
        }
    }

    private void revealTheme(final View content, final ImageView old, final Bitmap shot,
                             final float winCx, final float winCy) {
        content.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (pendingScrollY > 0 && content instanceof ScrollView) {
                        ((ScrollView) content).scrollTo(0, pendingScrollY);
                    }
                } catch (Exception ignored) {
                }
                pendingScrollY = 0;
                int w = content.getWidth();
                int h = content.getHeight();
                if (w <= 0 || h <= 0) {
                    cleanupReveal(old, shot);
                    return;
                }
                int[] loc = new int[2];
                content.getLocationInWindow(loc);
                int cx = Math.max(0, Math.min(w, Math.round(winCx - loc[0])));
                int cy = Math.max(0, Math.min(h, Math.round(winCy - loc[1])));
                float maxR = (float) Math.hypot(Math.max(cx, w - cx), Math.max(cy, h - cy));
                android.util.Log.i("PadRemoteReveal", "phone reveal cx=" + cx + " cy=" + cy + " r=" + (int) maxR);
                try {
                    Animator anim = ViewAnimationUtils.createCircularReveal(content, cx, cy, 0f, maxR);
                    anim.setDuration(560L);
                    anim.setInterpolator(new DecelerateInterpolator(2.0f));
                    anim.addListener(new AnimatorListenerAdapter() {
                        private boolean ended = false;

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (ended) return;
                            ended = true;
                            cleanupReveal(old, shot);
                        }

                        @Override
                        public void onAnimationCancel(Animator animation) {
                            if (ended) return;
                            ended = true;
                            cleanupReveal(old, shot);
                        }
                    });
                    anim.start();
                } catch (Exception e) {
                    cleanupReveal(old, shot);
                }
            }
        });
    }

    private void cleanupReveal(ImageView old, Bitmap shot) {
        try {
            if (old != null && old.getParent() instanceof ViewGroup) {
                ((ViewGroup) old.getParent()).removeView(old);
            }
        } catch (Exception ignored) {
        }
        try {
            if (shot != null && !shot.isRecycled()) shot.recycle();
        } catch (Exception ignored) {
        }
    }

    private void applyPalette(ThemePalette p) {
        th = p;
        INK = p.text;
        INK2 = p.sub;
        MUTED = p.sub;
        CORAL = p.accent;
        BLUE = p.accent2;
        MINT = 0xFF10B981;
        ROSE = 0xFFF43F5E;
        AMBER = 0xFFF59E0B;
        HOME_TOP = p.top;
        HOME_MID = p.mid;
        HOME_BOT = p.bot;
        CARD_W = p.card;
        CARD_STROKE = p.stroke;
        INPUT_BG = p.inputBg;
        INPUT_STROKE = p.inputStroke;
        LOG_COLOR = p.logText;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("padremote", MODE_PRIVATE);
        speed = Math.max(1, Math.min(5, prefs.getInt("speed", 3)));
        themeIdx = ThemePalette.clamp(prefs.getInt("theme", 0));
        applyPalette(ThemePalette.ALL[themeIdx]);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        buildUi();
        initVibrator();
        container = new FrameLayout(this);
        container.setBackgroundColor(D_BG);
        ImageView oldShot = null;
        Bitmap shot = null;
        float tcx = 0f, tcy = 0f;
        if (pendingShot != null) {
            shot = pendingShot;
            pendingShot = null;
            tcx = pendingCx;
            tcy = pendingCy;
            oldShot = new ImageView(this);
            oldShot.setImageBitmap(shot);
            oldShot.setScaleType(ImageView.ScaleType.FIT_XY);
            container.addView(oldShot, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        container.addView(mainView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(container);
        applySystemBars(false);
        if (getIntent() != null && getIntent().getBooleanExtra("haptic_test", false)) {
            haptic(HAPTIC_CLICK);
        }

        if (oldShot != null) {
            revealTheme(mainView, oldShot, shot, tcx, tcy);
        }
        String sid = prefs.getString("devId", "");
        String sip = prefs.getString("ip", "");
        String sname = prefs.getString("devName", "");
        if (!sid.isEmpty() && !sip.isEmpty()) {
            Device d = new Device();
            d.id = sid;
            d.name = sname.isEmpty() ? "上次连接的设备" : sname;
            d.ip = sip;
            d.lastSeen = 0L;
            devices.put(sid, d);
            selectedId = sid;
        }
        startNetwork();
        try {
            Intent svc = new Intent(this, VolumeWatchService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc); else startService(svc);
        } catch (Exception ignored) {
        }
        addLog("已启动，等待平板响应…");
    }

    @Override
    protected void onResume() {
        super.onResume();
        appForeground = true;
        updateStatus();
        ui.removeCallbacks(heartbeat);
        ui.post(heartbeat);
    }

    @Override
    protected void onPause() {
        appForeground = false;
        ui.removeCallbacks(heartbeat);
        ui.removeCallbacks(longPressRunnable);
        ui.removeCallbacks(pendingSingleRunnable);
        super.onPause();
    }

    private void applySystemBars(boolean dark) {
        Window w = getWindow();
        View decor = w.getDecorView();
        if (dark) {
            w.setStatusBarColor(D_BG);
            w.setNavigationBarColor(D_BG);
            decor.setSystemUiVisibility(0);
        } else {
            w.setStatusBarColor(HOME_TOP);
            w.setNavigationBarColor(HOME_BOT);
            int flags = 0;
            if (th == null || !th.dark) {
                flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    @Override
    protected void onDestroy() {
        appForeground = false;
        if (trackpadMode) sendSilent("HIDE");
        alive = false;
        ui.removeCallbacksAndMessages(null);
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        sender.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (trackpadMode) {
            exitTrackpad();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            boolean isUp = code == KeyEvent.KEYCODE_VOLUME_UP;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    if (isUp) volUpDown = true; else volDownDown = true;
                    if (volUpDown && volDownDown) {
                        ui.removeCallbacks(longPressRunnable);
                        ui.removeCallbacks(pendingSingleRunnable);
                        if (keyLongFired) {
                            send("REW_STOP");
                            send("FF_STOP");
                        }
                        keyLongFired = false;
                        keyInUse = 0;
                        pendingSingleKey = 0;
                        secondTap = false;
                        volUpDown = false;
                        volDownDown = false;
                        if (trackpadMode) {
                            exitTrackpad();
                        } else {
                            enterTrackpad();
                        }
                        return true;
                    }
                    keyInUse = code;
                    keyLongFired = false;
                    ui.removeCallbacks(longPressRunnable);
                    ui.postDelayed(longPressRunnable, LONG_PRESS_MS);
                    if (pendingSingleKey != 0) {
                        ui.removeCallbacks(pendingSingleRunnable);
                        pendingSingleKey = 0;
                        secondTap = true;
                    } else {
                        secondTap = false;
                    }
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                if (isUp) volUpDown = false; else volDownDown = false;
                ui.removeCallbacks(longPressRunnable);
                if (keyLongFired) {
                    send(code == KeyEvent.KEYCODE_VOLUME_UP ? "REW_STOP" : "FF_STOP");
                } else if (secondTap) {
                    send("TAP");
                    addLog("双击音量键 → 暂停 / 继续");
                } else {
                    pendingSingleKey = code;
                    ui.removeCallbacks(pendingSingleRunnable);
                    ui.postDelayed(pendingSingleRunnable, DOUBlE_TAP_MS);
                }
                keyLongFired = false;
                secondTap = false;
                keyInUse = 0;
                return true;
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    // ---------------- 触控板模式 ----------------

    private void enterTrackpad() {
        if (trackpadMode) return;
        trackpadMode = true;
        if (trackpadView == null) buildTrackpadView();
        if (trackpadHint != null) trackpadHint.setVisibility(View.VISIBLE);
        curX = 0.5f;
        curY = 0.5f;
        lastPtrAt = 0L;
        ptrPending = false;
        tpDragging = false;
        dragPending = false;
        ui.removeCallbacks(dragStartRunnable);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LOCKED);
        applySystemBars(true);
        container.addView(trackpadView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        haptic(HAPTIC_DOUBLE);
        send("PTR:0.500:0.500");
        addLog("进入触控板模式");
    }

    private void exitTrackpad() {
        if (!trackpadMode) return;
        trackpadMode = false;
        ui.removeCallbacks(dragStartRunnable);
        if (tpDragging) {
            send("DRAG_UP");
            tpDragging = false;
        }
        dragPending = false;
        if (trackpadView != null && trackpadView.getParent() != null) {
            container.removeView(trackpadView);
        }
        send("HIDE");
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        applySystemBars(false);
        volUpDown = false;
        volDownDown = false;
        pendingSingleKey = 0;
        secondTap = false;
        keyLongFired = false;
        keyInUse = 0;
        haptic(HAPTIC_TICK);
        addLog("退出触控板模式");
    }

    private void buildTrackpadView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(D_BG);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, dp(16));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("触控板模式", 22, D_TEXT, true);
        head.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button exitBtn = new Button(this);
        exitBtn.setText("退出");
        exitBtn.setAllCaps(false);
        exitBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        exitBtn.setTypeface(Typeface.DEFAULT_BOLD);
        exitBtn.setMinHeight(0);
        exitBtn.setMinimumHeight(0);
        exitBtn.setMinWidth(0);
        exitBtn.setMinimumWidth(0);
        exitBtn.setPadding(dp(18), dp(9), dp(18), dp(9));
        exitBtn.setStateListAnimator(null);
        exitBtn.setBackground(roundRect(0xFF16202E, 14, 0xFF2B3A4F));
        exitBtn.setTextColor(D_TEXT);
        exitBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitTrackpad();
            }
        });
        head.addView(exitBtn);
        root.addView(head);

        TextView sub = label("单指滑动：光标 · 轻点：单击 · 长按后拖动：拖拽 · 双指滑动：滚动", 11, D_SUB, false);
        sub.setPadding(0, dp(8), 0, dp(12));
        root.addView(sub);

        trackpadSurface = new FrameLayout(this);
        trackpadSurface.setBackground(roundRect(0xFF0F1622, 20, 0xFF26344A));
        trackpadHint = label("单指滑动移动光标 · 轻点单击\n长按 0.3 秒后拖动可拖拽（松手放下）\n双指上下滑动滚动", 13, 0xFF5B6979, false);
        trackpadHint.setGravity(Gravity.CENTER);
        trackpadHint.setLineSpacing(dp(4), 1f);
        trackpadSurface.addView(trackpadHint, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        trackpadSurface.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                return onTrackpadTouch(ev);
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(trackpadSurface, slp);

        TextView foot = label("按返回键或右上角“退出”结束触控板模式", 11, 0xFF5B6979, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(12), 0, 0);
        root.addView(foot);
        trackpadView = root;
    }

    private float avgY(MotionEvent ev) {
        int n = ev.getPointerCount();
        float s = 0f;
        for (int i = 0; i < n; i++) s += ev.getY(i);
        return n > 0 ? s / n : ev.getY();
    }

    private boolean onTrackpadTouch(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tpLastX = tpDownX = ev.getX();
                tpLastY = tpDownY = ev.getY();
                tpDownTime = SystemClock.uptimeMillis();
                tpMoved = false;
                tpScrolling = false;
                tpDragging = false;
                tpScrollAccum = 0f;
                dragPending = false;
                if (trackpadHint != null) trackpadHint.setVisibility(View.INVISIBLE);
                ui.removeCallbacks(dragStartRunnable);
                ui.postDelayed(dragStartRunnable, DRAG_HOLD_MS);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                ui.removeCallbacks(dragStartRunnable);
                if (tpDragging) {
                    flushDrag();
                    send("DRAG_UP");
                    tpDragging = false;
                    addLog("双指介入 → 结束拖拽");
                }
                if (ev.getPointerCount() >= 2) {
                    tpScrolling = true;
                    tpLastAvgY = avgY(ev);
                    tpScrollAccum = 0f;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (tpScrolling && ev.getPointerCount() >= 2) {
                    float ay = avgY(ev);
                    float dy = ay - tpLastAvgY;
                    tpLastAvgY = ay;
                    tpScrollAccum += dy;
                    float th = dp(12);
                    while (Math.abs(tpScrollAccum) >= th) {
                        boolean up = tpScrollAccum < 0;
                        send(up ? "SCROLL:UP" : "SCROLL:DOWN");
                        tpScrollAccum += up ? th : -th;
                        haptic(HAPTIC_SCROLL);
                    }
                } else {
                    float x = ev.getX();
                    float y = ev.getY();
                    float dx = x - tpLastX;
                    float dy = y - tpLastY;
                    tpLastX = x;
                    tpLastY = y;
                    if (Math.abs(x - tpDownX) > dp(10) || Math.abs(y - tpDownY) > dp(10)) {
                        tpMoved = true;
                        if (!tpDragging) ui.removeCallbacks(dragStartRunnable);
                    }
                    int w = trackpadSurface.getWidth();
                    int h = trackpadSurface.getHeight();
                    if (w > 0 && h > 0) {
                        curX = Math.max(0.01f, Math.min(0.99f, curX + dx / w * 1.4f));
                        curY = Math.max(0.01f, Math.min(0.99f, curY + dy / h * 1.4f));
                        if (Math.hypot(dx, dy) > dp(1) * 1.2f) {
                            haptic(HAPTIC_MOVE);
                        }
                        if (tpDragging) {
                            sendDragThrottled();
                        } else {
                            sendPtrThrottled();
                        }
                    }
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (ev.getPointerCount() <= 2) {
                    tpScrolling = false;
                    int keep = ev.getActionIndex() == 0 ? 1 : 0;
                    if (ev.getPointerCount() > 1) {
                        tpLastX = ev.getX(keep);
                        tpLastY = ev.getY(keep);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                ui.removeCallbacks(dragStartRunnable);
                if (tpDragging) {
                    flushDrag();
                    send("DRAG_UP");
                    tpDragging = false;
                    haptic(HAPTIC_TICK);
                    addLog("松手 → 完成拖拽");
                } else if (!tpScrolling && !tpMoved
                        && SystemClock.uptimeMillis() - tpDownTime < 260L) {
                    send("CLICK");
                    haptic(HAPTIC_CLICK);
                    addLog("触控板单击");
                }
                flushPtr();
                tpScrolling = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(dragStartRunnable);
                if (tpDragging) {
                    flushDrag();
                    send("DRAG_UP");
                    tpDragging = false;
                }
                tpScrolling = false;
                return true;
            default:
                return true;
        }
    }

    private void sendDragThrottled() {
        long now = SystemClock.uptimeMillis();
        if (now - lastDragSentAt >= DRAG_SEND_INTERVAL_MS) {
            sendDragNow();
        } else {
            dragPending = true;
        }
    }

    private void sendDragNow() {
        dragPending = false;
        lastDragSentAt = SystemClock.uptimeMillis();
        send("DRAG:" + String.format(Locale.US, "%.3f", curX)
                + ":" + String.format(Locale.US, "%.3f", curY));
    }

    private void flushDrag() {
        if (dragPending) sendDragNow();
    }

    private void sendPtrThrottled() {
        long now = SystemClock.uptimeMillis();
        if (now - lastPtrAt >= 18L) {
            sendPtrNow();
        } else {
            ptrPending = true;
        }
    }

    private void flushPtr() {
        if (ptrPending) sendPtrNow();
    }

    private void sendPtrNow() {
        ptrPending = false;
        lastPtrAt = SystemClock.uptimeMillis();
        send("PTR:" + String.format(Locale.US, "%.3f", curX)
                + ":" + String.format(Locale.US, "%.3f", curY));
    }

    // ---------------- 首页 UI（元气浅色） ----------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable roundRect(int color, int radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) d.setStroke(Math.max(1, dp(1)), strokeColor);
        return d;
    }

    private LinearLayout card(int marginTopDp) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundRect(CARD_W, 20, CARD_STROKE));
        c.setElevation(dp(2));
        int p = dp(16);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(marginTopDp);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView label(String text, int sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private Button softButton(String text, int bg, int textColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(12), dp(10), dp(12));
        b.setStateListAnimator(null);
        b.setBackground(roundRect(bg, 14, 0));
        b.setTextColor(textColor);
        return b;
    }

    private LinearLayout gestureRow(String key, String desc, int pillBg, int pillText) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(10);
        TextView k = label(key, 12, pillText, true);
        k.setGravity(Gravity.CENTER);
        k.setBackground(roundRect(pillBg, 9, 0));
        k.setPadding(dp(9), dp(5), dp(9), dp(5));
        row.addView(k);
        TextView d = label(desc, 12, INK2, false);
        d.setPadding(dp(12), 0, 0, 0);
        row.addView(d, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setLayoutParams(rp);
        return row;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{HOME_TOP, HOME_MID, HOME_BOT});
        sv.setBackground(bg);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = dp(20);
        root.setPadding(side, dp(18), side, dp(28));
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 顶部标签 + 切换角色
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = label("✨ 元气遥控", 12, CORAL, true);
        tag.setBackground(roundRect(ThemePalette.tint(CORAL, 0.16f), 12, 0));
        tag.setPadding(dp(12), dp(6), dp(12), dp(6));
        topRow.addView(tag, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View topSpacer = new View(this);
        topRow.addView(topSpacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        TextView switchRole = label("切换角色 ⇄", 11, MUTED, true);
        switchRole.setBackground(roundRect(INPUT_BG, 12, INPUT_STROKE));
        switchRole.setPadding(dp(11), dp(6), dp(11), dp(6));
        switchRole.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, ModeActivity.class);
                i.putExtra("force_choose", true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            }
        });
        topRow.addView(switchRole);
        root.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = label("音量键，就是遥控器", 26, INK, true);
        title.setPadding(0, dp(12), 0, dp(4));
        root.addView(title);
        TextView sub = label("手机按下音量键，平板刷视频 / 暂停 / 快进，不用起身", 13, INK2, false);
        sub.setPadding(0, 0, 0, dp(4));
        root.addView(sub);

        // 状态卡片
        LinearLayout statusCard = card(14);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = label("●", 20, ROSE, false);
        statusDot.setPadding(0, 0, dp(10), 0);
        statusCard.addView(statusDot);
        LinearLayout statusCol = new LinearLayout(this);
        statusCol.setOrientation(LinearLayout.VERTICAL);
        statusTitle = label("未连接", 17, INK, true);
        statusSub = label("正在查找平板…", 12, MUTED, false);
        statusSub.setPadding(0, dp(3), 0, 0);
        statusCol.addView(statusTitle);
        statusCol.addView(statusSub);
        statusCard.addView(statusCol);
        root.addView(statusCard);

        // 主题卡片
        LinearLayout themeCard = card(12);
        themeCard.addView(label("主题 · 点一下换肤（平板同步）", 12, MUTED, false));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < ThemePalette.ALL.length; i++) {
            final int idx = i;
            final ThemePalette p = ThemePalette.ALL[i];
            boolean sel = i == themeIdx;
            TextView chip = label((sel ? "● " : "") + p.name, 13,
                    sel ? Color.WHITE : p.accent, true);
            chip.setBackground(sel ? roundRect(p.accent, 14, 0)
                    : roundRect(ThemePalette.tint(p.accent, 0.15f), 14, 0));
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            chip.setSingleLine(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (idx == themeIdx) return;
                    captureThemeTransition(v);
                    prefs.edit().putInt("theme", idx).apply();
                    send("THEME:" + idx);
                    recreate();
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(8);
            chipRow.addView(chip, clp);
        }
        hs.addView(chipRow);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        themeCard.addView(hs, hlp);
        root.addView(themeCard);

        // 设备卡片（自动发现）
        LinearLayout devCard = card(12);
        devCard.addView(label("选择设备", 14, INK, true));
        TextView devHint = label("同一 Wi‑Fi / 热点下，已打开「元气遥控 · 平板端」的设备会自动出现，点一下即连接。", 11, MUTED, false);
        devHint.setPadding(0, dp(4), 0, dp(8));
        devCard.addView(devHint);
        deviceListBox = new LinearLayout(this);
        deviceListBox.setOrientation(LinearLayout.VERTICAL);
        devCard.addView(deviceListBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout scanRow = new LinearLayout(this);
        scanRow.setOrientation(LinearLayout.HORIZONTAL);
        scanRow.setGravity(Gravity.CENTER_VERTICAL);
        scanHint = label("正在搜索设备…", 11, MUTED, false);
        scanRow.addView(scanHint, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView manualBtn = label("设备没出现？手动输入 IP", 11, BLUE, true);
        manualBtn.setPadding(dp(8), dp(6), 0, dp(6));
        manualBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showManualDialog();
            }
        });
        scanRow.addView(manualBtn);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(6);
        devCard.addView(scanRow, srLp);
        root.addView(devCard);

        // 速度卡片
        LinearLayout speedCard = card(12);
        LinearLayout speedHead = new LinearLayout(this);
        speedHead.setOrientation(LinearLayout.HORIZONTAL);
        speedHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView sLabel = label("快进 / 回退速度", 14, INK, true);
        speedHead.addView(sLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        speedValue = label(speed + "x", 20, CORAL, true);
        speedHead.addView(speedValue);
        speedCard.addView(speedHead);

        speedBar = new SeekBar(this);
        speedBar.setMax(4);
        speedBar.setProgress(speed - 1);
        speedBar.setProgressTintList(ColorStateList.valueOf(CORAL));
        speedBar.setThumbTintList(ColorStateList.valueOf(CORAL));
        speedBar.setProgressBackgroundTintList(ColorStateList.valueOf(ThemePalette.tint(CORAL, 0.16f)));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(10);
        speedCard.addView(speedBar, sbLp);
        speedBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                applySpeed(progress + 1);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        TextView speedHint = label("按住音量键拖动进度条时的速度，1x 慢 · 5x 快", 11, MUTED, false);
        speedHint.setPadding(0, dp(2), 0, 0);
        speedCard.addView(speedHint);
        root.addView(speedCard);

        // 手势说明卡片
        LinearLayout gCard = card(12);
        gCard.addView(label("手势说明", 14, INK, true));
        gCard.addView(gestureRow("音量 +", "短按：上一个视频 · 长按：按住回退进度",
                ThemePalette.tint(CORAL, 0.18f), CORAL));
        gCard.addView(gestureRow("音量 −", "短按：下一个视频 · 长按：按住快进",
                ThemePalette.tint(BLUE, 0.16f), BLUE));
        gCard.addView(gestureRow("双击", "双击音量 + 或音量 −：暂停 / 继续",
                ThemePalette.tint(th.accent3, 0.18f), th.accent3));
        gCard.addView(gestureRow("同时按", "同时按住两个音量键：进入 / 退出触控板模式",
                ThemePalette.tint(MINT, 0.18f), MINT));
        gCard.addView(gestureRow("息屏", "手机锁屏 / 息屏也能用（音量键照常遥控）",
                ThemePalette.tint(AMBER, 0.20f), AMBER));
        root.addView(gCard);

        // 日志卡片
        LinearLayout lCard = card(12);
        lCard.addView(label("运行日志", 12, MUTED, false));
        logView = label("", 11, LOG_COLOR, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(dp(2), 1f);
        logView.setPadding(0, dp(8), 0, 0);
        lCard.addView(logView);
        root.addView(lCard);

        mainView = sv;
        refreshLog();
        updateStatus();
    }

    private void applySpeed(int v) {
        v = Math.max(1, Math.min(5, v));
        if (v == speed) return;
        speed = v;
        speedValue.setText(speed + "x");
        prefs.edit().putInt("speed", speed).apply();
        send("SPEED:" + speed);
        addLog("速度设为 " + speed + "x");
    }

    private void addLog(String s) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        logs.add(0, t + "  " + s);
        while (logs.size() > 14) logs.remove(logs.size() - 1);
        refreshLog();
    }

    private void refreshLog() {
        StringBuilder sb = new StringBuilder();
        for (String l : logs) sb.append(l).append('\n');
        logView.setText(sb.toString());
    }

    private void updateStatus() {
        Device sel = selectedId.isEmpty() ? null : devices.get(selectedId);
        if (sel == null) {
            statusDot.setTextColor(AMBER);
            statusTitle.setText("未选择设备");
            statusSub.setText("在下方列表点选同一网络的平板即可连接");
        } else if (isOnline(sel)) {
            statusDot.setTextColor(MINT);
            statusTitle.setText("已连接 · 在线");
            statusSub.setText(sel.name + " · " + sel.ip);
        } else {
            statusDot.setTextColor(ROSE);
            statusTitle.setText("正在重连…");
            statusSub.setText(sel.name + " · " + sel.ip + "（确认平板端已开、同一网络）");
        }
    }

    // ---------------- 设备发现 / 选择 ----------------

    private boolean isOnline(Device d) {
        return d != null && d.lastSeen > 0 && SystemClock.uptimeMillis() - d.lastSeen < DEVICE_TIMEOUT_MS;
    }

    private void selectDevice(Device d) {
        if (d == null) return;
        selectedId = d.id;
        prefs.edit().putString("devId", d.id).putString("devName", d.name).putString("ip", d.ip).apply();
        send("PING");
        send("SPEED:" + speed);
        send("THEME:" + themeIdx);
        addLog("已连接：" + d.name + " @ " + d.ip);
        updateStatus();
        rebuildDeviceList();
    }

    private void rebuildDeviceList() {
        if (deviceListBox == null) return;
        StringBuilder sig = new StringBuilder();
        for (Device d : devices.values()) {
            sig.append(d.id).append(',').append(d.name).append(',').append(d.ip)
                    .append(',').append(isOnline(d) ? 1 : 0)
                    .append(',').append(d.id.equals(selectedId) ? 1 : 0).append(';');
        }
        sig.append("|sel=").append(selectedId);
        String sg = sig.toString();
        if (sg.equals(deviceSig)) return;
        deviceSig = sg;
        deviceListBox.removeAllViews();
        scanHint.setText(devices.isEmpty() ? "正在搜索设备…" : "已发现 " + devices.size() + " 台设备 · 持续扫描中");
        if (devices.isEmpty()) {
            deviceListBox.addView(label("附近还没发现设备：请确认平板已打开「元气遥控 · 平板端」，并与手机连同一个 Wi‑Fi / 热点。", 12, MUTED, false));
            return;
        }
        for (final Device d : devices.values()) {
            boolean sel = d.id.equals(selectedId);
            boolean on = isOnline(d);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(roundRect(sel ? ThemePalette.tint(CORAL, 0.10f) : INPUT_BG, 14,
                    sel ? CORAL : INPUT_STROKE));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setClickable(true);
            TextView dot = label("●", 15, on ? MINT : 0xFF9CA3AF, false);
            dot.setPadding(0, 0, dp(8), 0);
            row.addView(dot);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(label(d.name, 14, INK, true));
            TextView sub = label(d.ip + (on ? " · 在线" : " · 离线"), 11, MUTED, false);
            sub.setPadding(0, dp(2), 0, 0);
            col.addView(sub);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView pill = label(sel ? "已连接" : "连接", 12, sel ? Color.WHITE : CORAL, true);
            pill.setBackground(roundRect(sel ? CORAL : ThemePalette.tint(CORAL, 0.14f), 12, 0));
            pill.setPadding(dp(14), dp(7), dp(14), dp(7));
            row.addView(pill);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectDevice(d);
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(8);
            deviceListBox.addView(row, rlp);
        }
    }

    private void showManualDialog() {
        final EditText input = new EditText(this);
        input.setHint("例如 192.168.43.100");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        String cur = targetIp();
        if (!cur.isEmpty()) input.setText(cur);
        new android.app.AlertDialog.Builder(this)
                .setTitle("手动输入平板端 IP")
                .setView(input)
                .setPositiveButton("连接", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        String ip = input.getText().toString().trim();
                        if (ip.isEmpty()) return;
                        Device d = devices.get("manual:" + ip);
                        if (d == null) {
                            d = new Device();
                            d.id = "manual:" + ip;
                            d.name = "手动设备 " + ip;
                            devices.put(d.id, d);
                        }
                        d.ip = ip;
                        d.lastSeen = SystemClock.uptimeMillis();
                        selectDevice(d);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 网络 ----------------

    private void startNetwork() {
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
        } catch (Exception e) {
            addLog("网络初始化失败：" + e);
            return;
        }
        Thread rx = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[512];
                while (alive) {
                    try {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        socket.receive(pkt);
                        String s = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(),
                                StandardCharsets.UTF_8).trim();
                        if (!s.startsWith(PREFIX)) continue;
                        String body = s.substring(PREFIX.length()).trim();
                        if (body.startsWith("PONG")) {
                            final String raw = body.length() > 4 ? body.substring(4).trim() : "";
                            final String ip = pkt.getAddress().getHostAddress();
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    String id, name;
                                    int sep = raw.indexOf('|');
                                    if (sep > 0) {
                                        id = raw.substring(0, sep).trim();
                                        name = raw.substring(sep + 1).trim();
                                    } else {
                                        id = ip;
                                        name = raw;
                                    }
                                    if (id.isEmpty()) id = ip;
                                    if (name.isEmpty()) name = "平板设备";
                                    Device d = devices.get(id);
                                    if (d == null) {
                                        d = new Device();
                                        d.id = id;
                                        d.name = name;
                                        devices.put(id, d);
                                    } else {
                                        d.name = name;
                                    }
                                    d.ip = ip;
                                    d.lastSeen = SystemClock.uptimeMillis();
                                    // 手动输入过同 IP 的设备：合并成自动发现的那条
                                    String manualKey = null;
                                    for (Device x : devices.values()) {
                                        if (x.id.startsWith("manual:") && x.ip.equals(ip)) {
                                            manualKey = x.id;
                                            break;
                                        }
                                    }
                                    if (manualKey != null) {
                                        devices.remove(manualKey);
                                        if (selectedId.equals(manualKey)) {
                                            selectedId = id;
                                            prefs.edit().putString("devId", id)
                                                    .putString("devName", name)
                                                    .putString("ip", ip).apply();
                                        }
                                    }
                                    if (id.equals(selectedId)) {
                                        if (!ip.equals(prefs.getString("ip", ""))
                                                || !name.equals(prefs.getString("devName", ""))) {
                                            prefs.edit().putString("ip", ip)
                                                    .putString("devName", name).apply();
                                        }
                                    }
                                    updateStatus();
                                    rebuildDeviceList();
                                }
                            });
                        }
                    } catch (Exception ignored) {
                        if (!alive || socket == null || socket.isClosed()) break;
                    }
                }
            }
        }, "padremote-rx");
        rx.start();
    }

    private String targetIp() {
        if (selectedId.isEmpty()) return "";
        Device d = devices.get(selectedId);
        return d == null || d.ip == null ? "" : d.ip;
    }

    private void send(String cmd) {
        String ip = targetIp();
        if (ip.isEmpty()) {
            addLog("未填写平板 IP");
            return;
        }
        sendTo(ip, PREFIX + cmd);
    }

    private void sendSilent(String cmd) {
        String ip = targetIp();
        if (ip.isEmpty()) return;
        sendTo(ip, PREFIX + cmd);
    }

    private void sendTo(final String ip, final String payload) {
        sender.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (socket == null) return;
                    byte[] b = payload.getBytes(StandardCharsets.UTF_8);
                    socket.send(new DatagramPacket(b, b.length, InetAddress.getByName(ip), PORT));
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void sendBroadcastPing() {
        final List<InetAddress> targets = new ArrayList<>();
        try {
            targets.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception ignored) {
        }
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface ni : Collections.list(nis)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null) targets.add(b);
                }
            }
        } catch (Exception ignored) {
        }
        final String payload = PREFIX + "PING";
        sender.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (socket == null) return;
                    byte[] b = payload.getBytes(StandardCharsets.UTF_8);
                    for (InetAddress t : targets) {
                        try {
                            socket.send(new DatagramPacket(b, b.length, t, PORT));
                        } catch (Exception ignored) {
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        });
    }
}
