package com.hjz.padagent;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;

/**
 * 平板端界面：浅色主题（与手机端同步换肤）、无障碍权限检测（已就绪时不再提醒）。
 */
public class MainActivity extends Activity {

    private static final int GREEN = 0xFF10B981;
    private static final int RED = 0xFFF43F5E;
    private static final int AMBER = 0xFFF59E0B;

    private ThemePalette th = ThemePalette.ALL[0];
    private int themeIdx = 0;
    private View mainView;
    private FrameLayout container;

    // 换肤转场
    private static Bitmap pendingShot;
    private static float pendingCx, pendingCy;

    private TextView statusDot;
    private TextView statusTitle;
    private TextView statusSub;
    private TextView ipView;
    private TextView lastView;
    private Button openBtn;
    private LinearLayout guideCard;
    private LinearLayout okCard;
    private TextView themeNameView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            int want = ThemePalette.clamp(getSharedPreferences("padagent", MODE_PRIVATE)
                    .getInt("padtheme", 0));
            if (want != themeIdx) {
                captureTransition();
                recreate();
                return;
            }
            boolean on = PadAccessibilityService.listening;
            boolean enabled = isServiceEnabledInSettings();
            if (on) {
                statusDot.setTextColor(GREEN);
                statusTitle.setText("服务运行中 · 已就绪");
                statusSub.setText("监听 UDP " + PadAccessibilityService.PORT + " · 等待手机端指令");
                openBtn.setVisibility(View.GONE);
                guideCard.setVisibility(View.GONE);
                okCard.setVisibility(View.VISIBLE);
            } else if (enabled) {
                statusDot.setTextColor(AMBER);
                statusTitle.setText("已授权 · 等待服务启动");
                statusSub.setText("如一直不恢复，可点下方按钮重开一次无障碍服务");
                openBtn.setVisibility(View.VISIBLE);
                openBtn.setText("打开无障碍设置");
                guideCard.setVisibility(View.VISIBLE);
                okCard.setVisibility(View.GONE);
            } else {
                statusDot.setTextColor(RED);
                statusTitle.setText("服务未开启");
                statusSub.setText("点下方按钮，在无障碍里开启「元气遥控 手势执行服务」");
                openBtn.setVisibility(View.VISIBLE);
                openBtn.setText("打开无障碍设置");
                guideCard.setVisibility(View.VISIBLE);
                okCard.setVisibility(View.GONE);
            }
            ipView.setText(localIps());
            String lc = PadAccessibilityService.lastCmd;
            String cn;
            if (lc == null || lc.isEmpty()) {
                cn = "暂无";
            } else if (lc.equals("NEXT")) {
                cn = "NEXT · 下一个视频";
            } else if (lc.equals("PREV")) {
                cn = "PREV · 上一个视频";
            } else if (lc.equals("TAP")) {
                cn = "TAP · 暂停 / 继续";
            } else if (lc.equals("FF_START") || lc.equals("FF_STOP")) {
                cn = lc + " · 快进";
            } else if (lc.equals("REW_START") || lc.equals("REW_STOP")) {
                cn = lc + " · 回退";
            } else if (lc.equals("CLICK")) {
                cn = "CLICK · 触控板单击";
            } else if (lc.equals("SCROLL:UP") || lc.equals("SCROLL:DOWN")) {
                cn = "SCROLL · 滚动";
            } else if (lc.equals("DRAG_UP")) {
                cn = "DRAG_UP · 拖拽结束";
            } else {
                cn = lc;
            }
            lastView.setText(cn);
            handler.postDelayed(this, 800L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        themeIdx = ThemePalette.clamp(getSharedPreferences("padagent", MODE_PRIVATE)
                .getInt("padtheme", 0));
        th = ThemePalette.ALL[themeIdx];
        applySystemBars();
        buildUi();
        container = new FrameLayout(this);
        container.setBackgroundColor(th.top);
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
        if (oldShot != null) revealTheme(mainView, oldShot, shot, tcx, tcy);
    }

    private void captureTransition() {
        try {
            View decor = getWindow().getDecorView();
            int w = decor.getWidth(), h = decor.getHeight();
            if (w <= 0 || h <= 0) return;
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            decor.draw(c);
            pendingShot = bmp;
            pendingCx = w / 2f;
            pendingCy = h * 0.32f;
        } catch (Exception ignored) {
        }
    }

    private void revealTheme(final View content, final ImageView old, final Bitmap shot,
                             final float winCx, final float winCy) {
        content.post(new Runnable() {
            @Override
            public void run() {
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
                try {
                    Animator anim = ViewAnimationUtils.createCircularReveal(content, cx, cy, 0f, maxR);
                    anim.setDuration(620L);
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

    private void applySystemBars() {
        Window w = getWindow();
        w.setStatusBarColor(th.top);
        w.setNavigationBarColor(th.bot);
        int flags = 0;
        if (!th.dark) {
            flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresh);
    }

    private boolean isServiceEnabledInSettings() {
        try {
            String s = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (s == null) return false;
            String full = getPackageName() + "/" + PadAccessibilityService.class.getName();
            String shortName = getPackageName() + "/." + PadAccessibilityService.class.getSimpleName();
            return s.contains(full) || s.contains(shortName);
        } catch (Exception e) {
            return false;
        }
    }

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
        c.setBackground(roundRect(th.card, 20, th.stroke));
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

    private LinearLayout gestureRow(String key, String desc, int pillColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(10);
        TextView k = label(key, 12, pillColor, true);
        k.setGravity(Gravity.CENTER);
        k.setBackground(roundRect(ThemePalette.tint(pillColor, 0.16f), 9, 0));
        k.setPadding(dp(9), dp(5), dp(9), dp(5));
        row.addView(k);
        TextView d = label(desc, 12, th.sub, false);
        d.setPadding(dp(12), 0, 0, 0);
        row.addView(d, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setLayoutParams(rp);
        return row;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{th.top, th.mid, th.bot});
        sv.setBackground(bg);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = dp(20);
        root.setPadding(side, dp(18), side, dp(28));
        sv.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = label("✨ 元气遥控 · 接收端", 12, th.accent, true);
        tag.setBackground(roundRect(ThemePalette.tint(th.accent, 0.16f), 12, 0));
        tag.setPadding(dp(12), dp(6), dp(12), dp(6));
        topRow.addView(tag, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View topSpacer = new View(this);
        topRow.addView(topSpacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        TextView switchRole = label("切换角色 ⇄", 11, th.sub, true);
        switchRole.setBackground(roundRect(th.inputBg, 12, th.inputStroke));
        switchRole.setPadding(dp(11), dp(6), dp(11), dp(6));
        switchRole.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, com.hjz.padremote.ModeActivity.class);
                i.putExtra("force_choose", true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            }
        });
        topRow.addView(switchRole);
        root.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = label("遥控接收站", 26, th.text, true);
        title.setPadding(0, dp(12), 0, dp(4));
        root.addView(title);
        TextView sub = label("手机一声令下，翻视频 / 快进 / 暂停 / 触控板，统统我来动", 13, th.sub, false);
        sub.setPadding(0, 0, 0, dp(4));
        root.addView(sub);

        // 状态卡片
        LinearLayout statusCard = card(14);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = label("●", 20, RED, false);
        statusDot.setPadding(0, 0, dp(10), 0);
        statusCard.addView(statusDot);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        statusTitle = label("检测中…", 17, th.text, true);
        statusSub = label("检测中…", 12, th.sub, false);
        statusSub.setPadding(0, dp(3), 0, 0);
        col.addView(statusTitle);
        col.addView(statusSub);
        statusCard.addView(col);
        root.addView(statusCard);

        // 打开按钮（仅未就绪时显示）
        openBtn = new Button(this);
        openBtn.setText("打开无障碍设置");
        openBtn.setAllCaps(false);
        openBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        openBtn.setTypeface(Typeface.DEFAULT_BOLD);
        openBtn.setTextColor(0xFFFFFFFF);
        openBtn.setBackground(roundRect(th.accent, 14, 0));
        openBtn.setPadding(dp(10), dp(14), dp(10), dp(14));
        openBtn.setMinHeight(0);
        openBtn.setMinimumHeight(0);
        openBtn.setStateListAnimator(null);
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent("android.settings.ACCESSIBILITY_SETTINGS"));
                } catch (Exception e) {
                    startActivity(new Intent("android.settings.SETTINGS"));
                }
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        root.addView(openBtn, blp);

        // 已就绪卡片
        okCard = card(12);
        okCard.addView(label("✓ 一切就绪", 14, GREEN, true));
        TextView okTip = label("无障碍服务已开启并在监听，无需再操作。手机端打开「元气遥控」会自动发现本机；换主题时本页会跟着变。", 12, th.sub, false);
        okTip.setLineSpacing(dp(3), 1f);
        okTip.setPadding(0, dp(8), 0, 0);
        okCard.addView(okTip);
        root.addView(okCard);

        // 引导卡片
        guideCard = card(12);
        guideCard.addView(label("开启无障碍服务", 14, th.text, true));
        TextView t1 = label("1. 点上方按钮进入无障碍设置\n2. 在「已下载的应用」里找到并开启「元气遥控 手势执行服务」\n3. 开启后返回本页，状态会变成绿色“服务运行中”\n4. 手机与平板连同一 Wi‑Fi / 热点，在平板打开短视频 App 并进入视频播放页", 12, th.sub, false);
        t1.setLineSpacing(dp(3), 1f);
        t1.setPadding(0, dp(8), 0, 0);
        guideCard.addView(t1);
        root.addView(guideCard);

        // IP 卡片
        LinearLayout ipCard = card(12);
        ipCard.addView(label("本机 IP（手机端自动发现）", 12, th.sub, false));
        ipView = label("", 24, th.text, true);
        ipView.setTypeface(Typeface.MONOSPACE);
        ipView.setPadding(0, dp(8), 0, dp(4));
        ipCard.addView(ipView);
        ipCard.addView(label("手机与平板需在同一 Wi‑Fi / 热点", 11, th.sub, false));
        root.addView(ipCard);

        // 最近指令
        LinearLayout lastCard = card(12);
        lastCard.addView(label("最近指令", 12, th.sub, false));
        lastView = label("暂无", 16, th.accent, true);
        lastView.setPadding(0, dp(8), 0, 0);
        lastCard.addView(lastView);
        root.addView(lastCard);

        // 手势说明
        LinearLayout gCard = card(12);
        gCard.addView(label("手势说明", 14, th.text, true));
        gCard.addView(gestureRow("音量 +", "短按：上一个视频 · 长按：按住回退进度", th.accent));
        gCard.addView(gestureRow("音量 −", "短按：下一个视频 · 长按：按住快进", th.accent2));
        gCard.addView(gestureRow("双击", "双击音量 + 或音量 −：暂停 / 继续", th.accent3));
        gCard.addView(gestureRow("同时按", "同时按住两个音量键：进入 / 退出触控板模式", GREEN));
        gCard.addView(gestureRow("速度", "手机端滑杆可调 1x–5x 快进/回退速度", AMBER));
        root.addView(gCard);

        // 主题
        LinearLayout tCard = card(12);
        tCard.addView(label("当前主题（在手机端切换，自动同步）", 12, th.sub, false));
        themeNameView = label(th.name, 17, th.accent, true);
        themeNameView.setPadding(0, dp(8), 0, 0);
        tCard.addView(themeNameView);
        root.addView(tCard);

        mainView = sv;
    }

    private String localIps() {
        ArrayList<String> out = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface ni : Collections.list(nis)) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        out.add(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (out.isEmpty()) return "未联网";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append("  /  ");
            sb.append(out.get(i));
        }
        return sb.toString();
    }
}
