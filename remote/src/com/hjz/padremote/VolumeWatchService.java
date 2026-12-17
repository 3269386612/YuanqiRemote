package com.hjz.padremote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * 手机端前台服务：
 * 1) 让进程在息屏/后台存活；
 * 2) 息屏时监听媒体音量变化（音量键会改媒体音量），把短按 / 双击 / 长按换算成遥控指令。
 *    仅在「息屏且 App 不在前台」时接管，避免影响正常使用手机音量键。
 *    每次按键后把媒体音量复位到中间档，保证连续按都能产生可检测的变化。
 */
public class VolumeWatchService extends Service {

    private static final String TAG = "PadRemoteVol";
    private static final String CH_ID = "padremote_run";
    private static final int NOTIF_ID = 1001;

    // 判定参数（按实测按键节奏调）
    private static final long BURST_GAP_MS = 260L;      // 同一按击内各音量步的最大间隔
    private static final long HOLD_END_GAP_MS = 320L;   // 长按中，最后一步之后多久算松手
    private static final long DOUBLE_WINDOW_MS = 300L;  // 双击窗口

    private final Handler h = new Handler(Looper.getMainLooper());
    private AudioManager am;
    private PowerManager pm;
    private int anchor = 7;
    private int origVolume = -1;
    private boolean hadOrig = false;
    private boolean expectingReset = false;

    private int activeDir = 0;
    private int stepCount = 0;
    private long lastStepAt = 0L;
    private boolean holding = false;
    private int pendingKey = 0; // +1 音量+, -1 音量−

    private final Runnable burstCheck = new Runnable() {
        @Override
        public void run() {
            // 一个 burst 结束：只有 1 步 → 短按候选
            if (holding) return;
            if (stepCount == 1 && pendingKey == 0) {
                pendingKey = activeDir;
                h.postDelayed(pendingSingle, DOUBLE_WINDOW_MS);
            }
        }
    };

    private final Runnable pendingSingle = new Runnable() {
        @Override
        public void run() {
            int k = pendingKey;
            pendingKey = 0;
            if (k > 0) {
                Link.send(VolumeWatchService.this, "PREV");
                Log.i(TAG, "short UP -> PREV");
            } else if (k < 0) {
                Link.send(VolumeWatchService.this, "NEXT");
                Log.i(TAG, "short DOWN -> NEXT");
            }
        }
    };

    private final Runnable holdEndCheck = new Runnable() {
        @Override
        public void run() {
            if (!holding) return;
            if (SystemClock.uptimeMillis() - lastStepAt >= HOLD_END_GAP_MS) {
                holding = false;
                Link.send(VolumeWatchService.this, activeDir > 0 ? "REW_STOP" : "FF_STOP");
                Log.i(TAG, "hold end -> STOP");
                activeDir = 0;
                stepCount = 0;
            } else {
                h.postDelayed(this, 60L);
            }
        }
    };

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent == null ? null : intent.getAction();
            if ("android.media.VOLUME_CHANGED_ACTION".equals(a)) {
                int stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
                int val = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1);
                int prev = intent.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1);
                if (stream != AudioManager.STREAM_MUSIC) return;
                Log.i(TAG, "VOL " + prev + "->" + val + " anchor=" + anchor
                        + " interactive=" + (pm != null && pm.isInteractive())
                        + " fg=" + MainActivity.appForeground
                        + " expectReset=" + expectingReset);
                handleVolume(prev, val);
            } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                onScreenOn();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (am != null) {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            anchor = Math.max(1, max / 2);
            origVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            hadOrig = true;
        }
        createChannelAndNotify();
        IntentFilter f = new IntentFilter();
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        f.addAction(Intent.ACTION_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(rx, f);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private void createChannelAndNotify() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CH_ID, "元气遥控 · 运行状态",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CH_ID)
                    : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle("元气遥控 已就绪")
                    .setContentText("音量键可遥控平板 · 息屏也生效")
                    .setOngoing(true)
                    .setShowWhen(false);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, b.build(),
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, b.build());
            }
        } catch (Exception e) {
            Log.i(TAG, "startForeground fail: " + e);
        }
    }

    private void handleVolume(int prev, int val) {
        if (MainActivity.appForeground) return;
        if (pm != null && pm.isInteractive()) return; // 只有息屏才接管
        if (am == null) return;
        if (expectingReset) {
            expectingReset = false;
            if (val == anchor) return; // 自己复位产生的变化
        }
        int delta = val - prev;
        if (delta == 0) return;
        int dir = delta > 0 ? 1 : -1;
        // 复位到中间档，保证下一次按键一定有变化
        try {
            expectingReset = true;
            am.setStreamVolume(AudioManager.STREAM_MUSIC, anchor, 0);
        } catch (Exception ignored) {
        }
        onStep(dir);
    }

    private void onStep(int dir) {
        long now = SystemClock.uptimeMillis();
        Log.i(TAG, "STEP dir=" + dir + " holding=" + holding + " count=" + stepCount
                + " gap=" + (now - lastStepAt) + " pending=" + pendingKey);
        if (holding) {
            if (dir == activeDir) {
                lastStepAt = now;
            }
            return;
        }
        // 双击判定：有 pending 的短按，在任何一步新按键到来时立刻判为双击
        if (pendingKey != 0) {
            h.removeCallbacks(pendingSingle);
            pendingKey = 0;
            Link.send(this, "TAP");
            Log.i(TAG, "double tap -> TAP");
            // 把这次 burst 吞掉，等它结束
            activeDir = dir;
            stepCount = 99;
            lastStepAt = now;
            h.removeCallbacks(burstCheck);
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!holding && stepCount == 99) {
                        activeDir = 0;
                        stepCount = 0;
                    }
                }
            }, BURST_GAP_MS + 50);
            return;
        }
        if (stepCount > 0 && dir == activeDir && now - lastStepAt <= BURST_GAP_MS) {
            stepCount++;
            lastStepAt = now;
            if (stepCount == 2) {
                // 进入按住模式
                holding = true;
                stepCount = 0;
                activeDir = dir;
                h.removeCallbacks(burstCheck);
                Link.send(this, dir > 0 ? "REW_START" : "FF_START");
                Log.i(TAG, "hold start -> " + (dir > 0 ? "REW_START" : "FF_START"));
                h.removeCallbacks(holdEndCheck);
                h.postDelayed(holdEndCheck, HOLD_END_GAP_MS);
            }
        } else {
            // 新 burst
            activeDir = dir;
            stepCount = 1;
            lastStepAt = now;
            h.removeCallbacks(burstCheck);
            h.postDelayed(burstCheck, BURST_GAP_MS);
        }
    }

    private void onScreenOn() {
        if (holding) {
            holding = false;
            Link.send(this, activeDir > 0 ? "REW_STOP" : "FF_STOP");
        }
        h.removeCallbacks(holdEndCheck);
        h.removeCallbacks(burstCheck);
        if (pendingKey != 0) {
            h.removeCallbacks(pendingSingle);
            pendingKey = 0;
        }
        activeDir = 0;
        stepCount = 0;
        // 亮屏后恢复原来的媒体音量
        if (am != null && hadOrig && origVolume >= 0) {
            try {
                expectingReset = true;
                am.setStreamVolume(AudioManager.STREAM_MUSIC, origVolume, 0);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(rx);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
