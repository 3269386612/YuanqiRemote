package com.hjz.padremote;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 合并版入口：选择本机作为「遥控端（手机）」还是「接收端（平板）」，
 * 选定后进入对应首页；返回键可回到这里重新选择。
 */
public class ModeActivity extends Activity {

    private ThemePalette th;
    private int INK, SUB, CARD, STROKE, ACCENT, ACCENT2;
    private String currentMode = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences("padremote", MODE_PRIVATE);
        currentMode = prefs.getString("mode", "");
        boolean force = getIntent() != null && getIntent().getBooleanExtra("force_choose", false);
        if (!force && !currentMode.isEmpty()) {
            // 已选过角色：直接进对应首页，不再每次询问
            Intent i = new Intent(this, "agent".equals(currentMode)
                    ? com.hjz.padagent.MainActivity.class : MainActivity.class);
            startActivity(i);
            finish();
            return;
        }
        int themeIdx;
        if ("agent".equals(currentMode)) {
            themeIdx = ThemePalette.clamp(getSharedPreferences("padagent", MODE_PRIVATE)
                    .getInt("padtheme", ThemePalette.clamp(prefs.getInt("theme", 0))));
        } else {
            themeIdx = ThemePalette.clamp(prefs.getInt("theme", 0));
        }
        th = ThemePalette.ALL[themeIdx];
        INK = th.text;
        SUB = th.sub;
        CARD = th.card;
        STROKE = th.stroke;
        ACCENT = th.accent;
        ACCENT2 = th.accent2;
        buildUi();
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{th.top, th.mid, th.bot});
        sv.setBackground(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(22);
        root.setPadding(pad, dp(30), pad, dp(26));
        sv.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tag = label("✨ 元气遥控", 12, ACCENT, true);
        tag.setBackground(roundRect(ThemePalette.tint(ACCENT, 0.16f), 12, 0));
        tag.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(tag, tagLp);

        TextView title = label("这台设备要当什么？", 26, INK, true);
        title.setPadding(0, dp(16), 0, dp(6));
        root.addView(title);

        TextView sub = label("同一款 App，两种身份：手机遥控，平板接收。", 13, SUB, false);
        sub.setLineSpacing(dp(3), 1f);
        root.addView(sub);

        View remoteCard = modeCard(
                "控", "遥控端", "用手机控制平板",
                "音量键翻视频、长按快进回退、双击暂停，同时按两键进入触控板模式；打开即自动发现同一网络里的平板。",
                "进入遥控端  →", ACCENT, true, "remote".equals(currentMode));
        remoteCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choose("remote");
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = dp(24);
        root.addView(remoteCard, lp1);

        View agentCard = modeCard(
                "收", "接收端", "让平板被遥控",
                "在平板上接收指令并模拟手势：上/下一条、快进回退、暂停，以及触控板光标、单击、滚动与拖拽。首次使用需开启无障碍服务。",
                "进入接收端  →", ACCENT2, false, "agent".equals(currentMode));
        agentCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choose("agent");
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(16);
        root.addView(agentCard, lp2);

        TextView hint = label("之后想换角色：按首页右上角的「切换角色」即可。", 11, SUB, false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(18);
        root.addView(hint, hlp);

        setContentView(sv);
        applySystemBars();
    }

    private void choose(String mode) {
        getSharedPreferences("padremote", MODE_PRIVATE).edit().putString("mode", mode).apply();
        Intent i = new Intent(this, "agent".equals(mode)
                ? com.hjz.padagent.MainActivity.class : MainActivity.class);
        startActivity(i);
        finish();
    }

    private View modeCard(String badgeText, String titleText, String subText,
                          String descText, String actionText, int accent, boolean filled,
                          boolean current) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(CARD, 22, STROKE));
        card.setElevation(dp(3));
        int p = dp(18);
        card.setPadding(p, p, p, p);
        card.setClickable(true);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = label(badgeText, 22, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColors(new int[]{accent, ThemePalette.tint(accent, 0.82f)});
        badgeBg.setOrientation(GradientDrawable.Orientation.TL_BR);
        badgeBg.setCornerRadius(dp(16));
        badge.setBackground(badgeBg);
        badge.setElevation(dp(2));
        head.addView(badge, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, 0, 0);
        col.addView(label(titleText, 20, INK, true));
        TextView st = label(subText, 12, accent, true);
        st.setPadding(0, dp(3), 0, 0);
        col.addView(st);
        head.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (current) {
            TextView cur = label("当前", 10, accent, true);
            cur.setBackground(roundRect(ThemePalette.tint(accent, 0.15f), 9, 0));
            cur.setPadding(dp(8), dp(3), dp(8), dp(3));
            head.addView(cur);
        }

        TextView arrow = label("›", 28, accent, false);
        arrow.setPadding(dp(4), 0, dp(4), 0);
        head.addView(arrow);
        card.addView(head);

        TextView desc = label(descText, 13, SUB, false);
        desc.setLineSpacing(dp(4), 1.0f);
        desc.setPadding(0, dp(14), 0, dp(16));
        card.addView(desc);

        TextView action = label(actionText, 14, filled ? 0xFFFFFFFF : accent, true);
        action.setGravity(Gravity.CENTER);
        action.setPadding(dp(12), dp(12), dp(12), dp(12));
        action.setBackground(roundRect(filled ? accent : ThemePalette.tint(accent, 0.15f), 14, 0));
        card.addView(action, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int a = event.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.975f).scaleY(0.975f).setDuration(90).start();
                    v.setAlpha(0.92f);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(130).start();
                    v.setAlpha(1f);
                }
                return false;
            }
        });
        return card;
    }

    private void applySystemBars() {
        Window w = getWindow();
        w.setStatusBarColor(th.top);
        w.setNavigationBarColor(th.bot);
        View decor = w.getDecorView();
        int flags = 0;
        if (!th.dark) {
            flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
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

    private TextView label(String text, int sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }
}
