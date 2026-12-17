package com.hjz.padremote;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * 手机端：通过无障碍的按键过滤（flagRequestFilterKeyEvents）在 App 不在前台 / 息屏时继续接管音量键。
 * 当 PadRemote 遥控端在前台时本服务不处理（return false），让 Activity 的 dispatchKeyEvent 处理，避免重复。
 */
public class RemoteKeyService extends AccessibilityService {

    private static final String TAG = "PadRemoteKey";
    private static final long LONG_PRESS_MS = 380L;
    private static final long DOUBLE_TAP_MS = 280L;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private int keyInUse = 0;
    private boolean keyLongFired = false;
    private boolean secondTap = false;
    private int pendingSingleKey = 0;
    private boolean volUpDown = false;
    private boolean volDownDown = false;

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (keyInUse == KeyEvent.KEYCODE_VOLUME_UP) {
                keyLongFired = true;
                Link.send(RemoteKeyService.this, "REW_START");
                Log.i(TAG, "long vol+ -> REW_START");
            } else if (keyInUse == KeyEvent.KEYCODE_VOLUME_DOWN) {
                keyLongFired = true;
                Link.send(RemoteKeyService.this, "FF_START");
                Log.i(TAG, "long vol- -> FF_START");
            }
        }
    };

    private final Runnable pendingSingleRunnable = new Runnable() {
        @Override
        public void run() {
            int k = pendingSingleKey;
            pendingSingleKey = 0;
            if (k == KeyEvent.KEYCODE_VOLUME_UP) {
                Link.send(RemoteKeyService.this, "PREV");
                Log.i(TAG, "short vol+ -> PREV");
            } else if (k == KeyEvent.KEYCODE_VOLUME_DOWN) {
                Link.send(RemoteKeyService.this, "NEXT");
                Log.i(TAG, "short vol- -> NEXT");
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
                setServiceInfo(info);
                Log.i(TAG, "onServiceConnected flags=" + info.flags);
            }
        } catch (Exception e) {
            Log.i(TAG, "onServiceConnected err " + e);
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        Log.v(TAG, "onKeyEvent code=" + code + " action=" + event.getAction()
                + " repeat=" + event.getRepeatCount() + " fg=" + MainActivity.appForeground);
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false;
        }
        // App 在前台时交给 Activity 的 dispatchKeyEvent 处理
        if (MainActivity.appForeground) return false;

        boolean isUp = code == KeyEvent.KEYCODE_VOLUME_UP;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                if (isUp) volUpDown = true; else volDownDown = true;
                if (volUpDown && volDownDown) {
                    ui.removeCallbacks(longPressRunnable);
                    ui.removeCallbacks(pendingSingleRunnable);
                    if (keyLongFired) {
                        Link.send(this, "REW_STOP");
                        Link.send(this, "FF_STOP");
                    }
                    keyLongFired = false;
                    keyInUse = 0;
                    pendingSingleKey = 0;
                    secondTap = false;
                    volUpDown = false;
                    volDownDown = false;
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
                Link.send(this, code == KeyEvent.KEYCODE_VOLUME_UP ? "REW_STOP" : "FF_STOP");
            } else if (secondTap) {
                Link.send(this, "TAP");
                Log.i(TAG, "double vol -> TAP");
            } else {
                pendingSingleKey = code;
                ui.removeCallbacks(pendingSingleRunnable);
                ui.postDelayed(pendingSingleRunnable, DOUBLE_TAP_MS);
            }
            keyLongFired = false;
            secondTap = false;
            keyInUse = 0;
            return true;
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
