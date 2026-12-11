package com.sugardeicing.localserver;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.EditText;

/**
 * 原生界面的一点点公共件：顶栏、分组、行、开关。
 * 全部用系统控件画，不走浏览器内核，所以再怎么样都不会白屏。
 */
public final class Ui {

    private Ui() {
    }

    public static int dp(Activity a, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                a.getResources().getDisplayMetrics());
    }

    /** 圆角底：卡片、按钮都用它画。 */
    public static GradientDrawable round(Activity a, int fill, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(a, radiusDp));
        return d;
    }

    /** 整页骨架：深色底 + 顶栏 + 可滚动内容。返回内容容器。 */
    public static LinearLayout scaffold(Activity a, String title, Runnable onBack) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Prefs.bg(a));
        a.setContentView(root);
        statusBar(a);
        fit(a, root);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 12), dp(a, 14), dp(a, 12), dp(a, 10));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView back = new TextView(a);
        back.setText("‹");
        back.setTextSize(26);
        back.setTextColor(Prefs.fg(a));
        back.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44));
        bar.addView(back, blp);
        if (onBack != null) back.setOnClickListener(v -> onBack.run());

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(17);
        t.setTextColor(Prefs.fg(a));
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(a, 44), 1f);
        bar.addView(t, tlp);

        View spacer = new View(a);
        bar.addView(spacer, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));

        ScrollView sc = new ScrollView(a);
        sc.setFillViewport(true);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(a, 16), dp(a, 6), dp(a, 16), dp(a, 48));
        sc.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return content;
    }

    /** 把系统状态栏 / 导航栏的高度让出来，按钮就不会跟系统栏抢位置。 */
    public static void fit(final Activity a, final View root) {
        if (root == null) return;  // 防御：个别页面根布局没有 @+id/root，别让状态栏适配把整页带崩
        final int padLeft = root.getPaddingLeft();
        final int padTop = root.getPaddingTop();
        final int padRight = root.getPaddingRight();
        final int padBottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets sb = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(padLeft, padTop + sb.top, padRight, padBottom + sb.bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    public static void head(Activity a, LinearLayout parent, String text) {
        TextView v = new TextView(a);
        v.setText(text);
        v.setTextSize(12);
        v.setTextColor(Prefs.muted(a));
        v.setPadding(dp(a, 4), dp(a, 18), dp(a, 4), dp(a, 8));
        parent.addView(v);
    }

    public static LinearLayout card(Activity a, LinearLayout parent) {
        return card(a, parent, Prefs.card(a));
    }

    /** 同 card，底色自己指定。说明类信息块用浅一层的 Prefs.card2。 */
    public static LinearLayout card(Activity a, LinearLayout parent, int fill) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(a, fill, 14));
        parent.addView(c, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return c;
    }

    /** 一行：左边标题+说明，右边可选文字或箭头，可点 */
    public static LinearLayout row(Activity a, LinearLayout parent, String title, String desc,
                                   String right, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 14));

        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(a);
        t1.setText(title);
        t1.setTextSize(15 * Prefs.fsScale(a));
        t1.setTextColor(Prefs.fg(a));
        text.addView(t1);
        if (desc != null && !desc.isEmpty()) {
            TextView t2 = new TextView(a);
            t2.setText(desc);
            t2.setTextSize(12.5f * Prefs.fsScale(a));
            t2.setTextColor(Prefs.muted(a));
            t2.setLineSpacing(dp(a, 3), 1f);
            t2.setPadding(0, dp(a, 3), 0, 0);
            text.addView(t2);
        }
        r.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (right != null && !right.isEmpty()) {
            TextView rv = new TextView(a);
            rv.setText(right);
            rv.setTextSize(13 * Prefs.fsScale(a));
            rv.setTextColor(Prefs.muted(a));
            rv.setPadding(dp(a, 10), 0, 0, 0);
            r.addView(rv);
        }
        if (click != null) {
            r.setClickable(true);
            r.setFocusable(true);
            r.setOnClickListener(click);
        }
        parent.addView(r, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        divider(a, parent);
        return r;
    }

    public static void divider(Activity a, LinearLayout parent) {
        View v = new View(a);
        v.setBackgroundColor(Prefs.line(a));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 0.6f)));
        lp.leftMargin = dp(a, 16);
        lp.rightMargin = dp(a, 16);
        parent.addView(v, lp);
    }

    /** 开关行 */
    public static void toggle(final Activity a, LinearLayout parent, String title, String desc,
                              boolean checked, final boolean[] holder) {
        final String[] label = {checked ? "开" : "关"};
        final LinearLayout r = row(a, parent, title, desc, label[0], null);
        final TextView rv = (TextView) r.getChildAt(1);
        r.setOnClickListener(v -> {
            boolean now = "开".equals(rv.getText().toString());
            boolean next = !now;
            label[0] = next ? "开" : "关";
            rv.setText(label[0]);
            holder[0] = next;
        });
    }

    public static void gap(Activity a, LinearLayout parent, int dp) {
        View v = new View(a);
        parent.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, dp)));
    }

    public static TextView hint(Activity a, LinearLayout parent, String text) {
        TextView v = new TextView(a);
        v.setText(text);
        v.setTextSize(12 * Prefs.fsScale(a));
        v.setTextColor(Prefs.muted(a));
        v.setLineSpacing(dp(a, 3), 1f);
        v.setPadding(dp(a, 4), dp(a, 10), dp(a, 4), 0);
        parent.addView(v);
        return v;
    }

    public static LinearLayout button(Activity a, LinearLayout parent, String text,
                                      boolean primary, View.OnClickListener click) {
        int pBg = primary ? (Prefs.isDark(a) ? 0xFFEDEEF0 : 0xFF17181C) : Prefs.card(a);
        int pFg = primary ? (Prefs.isDark(a) ? 0xFF141519 : 0xFFF1F2F4) : Prefs.fg(a);
        TextView b = solid(a, parent, text, pBg, pFg, 22, click);
        return (LinearLayout) b.getParent();
    }

    /** 实心按钮：底色、字色、上边距都自己传。返回里层文字，方便改文案。 */
    public static TextView solid(Activity a, LinearLayout parent, String text, int fill, int fg,
                                 int topDp, View.OnClickListener click) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(0, dp(a, topDp), 0, 0);
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        b.setTextColor(fg);
        b.setBackground(round(a, fill, 14));
        b.setClickable(true);
        b.setOnClickListener(click);
        bar.addView(b, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 52)));
        parent.addView(bar);
        return b;
    }

    /** 描边按钮，占满宽度。返回里层文字。 */
    public static TextView ghost(Activity a, LinearLayout parent, String text, int topDp,
                                 View.OnClickListener click) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(0, dp(a, topDp), 0, 0);
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        b.setTextColor(Prefs.fg(a));
        GradientDrawable d = round(a, 0x00000000, 14);
        d.setStroke(Math.max(1, dp(a, 0.8f)), Prefs.line(a));
        b.setBackground(d);
        b.setClickable(true);
        b.setOnClickListener(click);
        bar.addView(b, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 52)));
        parent.addView(bar);
        return b;
    }

    /** 行内小描边按钮：只负责造控件，由调用方自己放进行里。 */
    public static TextView chip(Activity a, String text, View.OnClickListener click) {
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(12);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(Prefs.fg(a));
        b.setMinWidth(dp(a, 76));
        b.setPadding(dp(a, 12), dp(a, 6), dp(a, 12), dp(a, 6));
        GradientDrawable d = round(a, 0x00000000, 9);
        d.setStroke(Math.max(1, dp(a, 0.8f)), Prefs.line(a));
        b.setBackground(d);
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }

    /**
     * 底部弹层的外壳：圆角底、占满宽度、从底下推上来；内容比屏幕高就在壳里滚。
     * 没有 androidx core 的 BottomSheetDialog 可用，这里直接用平台 Dialog 拼。
     * 内容自己造（一般是一列 row / chip），本方法不管里面的样子。
     */
    public static Dialog sheet(final Activity a, View content) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.82f);

        final ScrollView sc = new ScrollView(a);
        sc.setFillViewport(false);
        sc.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Prefs.card(a));
        // 只圆上面两个角：底边贴着屏幕
        float r = dp(a, 20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        wrap.setBackground(bg);
        wrap.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        d.setContentView(wrap, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.45f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        // 内容太高就把滚动区卡在屏幕的 82%，剩下的交给手滑
        final ViewTreeObserver vto = wrap.getViewTreeObserver();
        vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                ViewTreeObserver v = wrap.getViewTreeObserver();
                if (v.isAlive()) v.removeOnPreDrawListener(this);
                if (content.getMeasuredHeight() > maxH) {
                    ViewGroup.LayoutParams lp = sc.getLayoutParams();
                    lp.height = maxH;
                    sc.setLayoutParams(lp);
                }
                return true;
            }
        });
        return d;
    }

    /* ---------------- 通用弹层：把以前的原生 AlertDialog 全部收口到这里 ---------------- */

    private static LinearLayout sheetBody(Activity a) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = dp(a, 16);
        c.setPadding(p, dp(a, 18), p, dp(a, 20));
        return c;
    }

    private static void sheetTitle(Activity a, LinearLayout c, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(18);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setTextColor(Prefs.fg(a));
        t.setPadding(0, 0, 0, dp(a, 8));
        c.addView(t);
    }

    private static void sheetNote(Activity a, LinearLayout c, String text) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(Prefs.muted(a));
        t.setLineSpacing(dp(a, 3), 1f);
        t.setPadding(0, 0, 0, dp(a, 10));
        c.addView(t);
    }

    /** 确认弹层：标题 + 说明 + 主按钮 + 取消，全部走 Ui.sheet 风格。 */
    public static Dialog confirm(Activity a, String title, String message,
                                 String positive, final Runnable ok) {
        final LinearLayout c = sheetBody(a);
        sheetTitle(a, c, title);
        sheetNote(a, c, message);
        final Dialog[] box = new Dialog[1];
        button(a, c, positive, true, v -> {
            box[0].dismiss();
            ok.run();
        });
        ghost(a, c, "取消", 12, v -> box[0].dismiss());
        box[0] = sheet(a, c);
        return box[0];
    }

    /** 输入弹层：onConfirm 返回 false 表示校验没过，弹层不关，调用方自己给提示。 */
    public static Dialog input(Activity a, String title, String hint, String initial,
                               String positive, final InputResult result) {
        final LinearLayout c = sheetBody(a);
        sheetTitle(a, c, title);
        final EditText input = new EditText(a);
        input.setHint(hint);
        input.setText(initial == null ? "" : initial);
        input.setTextSize(15);
        input.setTextColor(Prefs.fg(a));
        input.setHintTextColor(Prefs.muted(a));
        GradientDrawable ed = round(a, Prefs.card2(a), 10);
        ed.setStroke(Math.max(1, dp(a, 0.8f)), Prefs.line(a));
        input.setBackground(ed);
        input.setPadding(dp(a, 12), dp(a, 12), dp(a, 12), dp(a, 12));
        c.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final Dialog[] box = new Dialog[1];
        button(a, c, positive, true, v -> {
            String s = input.getText() == null ? "" : input.getText().toString().trim();
            if (result.onConfirm(s)) box[0].dismiss();
        });
        ghost(a, c, "取消", 12, v -> box[0].dismiss());
        box[0] = sheet(a, c);
        return box[0];
    }

    /** 单选弹层：列表里点一项就回调并关闭，当前项用强调色圆点标出。 */
    public static Dialog choice(Activity a, String title, String[] labels,
                                int checked, final ChoiceResult result) {
        final LinearLayout c = sheetBody(a);
        sheetTitle(a, c, title);
        final Dialog[] box = new Dialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView row = new TextView(a);
            row.setText((i == checked ? "●  " : "○  ") + labels[i]);
            row.setTextSize(15);
            row.setTextColor(i == checked ? Prefs.accent(a) : Prefs.fg(a));
            row.setPadding(0, dp(a, 12), 0, dp(a, 12));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                box[0].dismiss();
                result.onChoose(idx);
            });
            c.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            divider(a, c);
        }
        ghost(a, c, "取消", 12, v -> box[0].dismiss());
        box[0] = sheet(a, c);
        return box[0];
    }

    /** 列表弹层：选一行立刻回调并关闭。 */
    public static Dialog list(Activity a, String title, String[] items,
                              final ChoiceResult result) {
        final LinearLayout c = sheetBody(a);
        sheetTitle(a, c, title);
        final Dialog[] box = new Dialog[1];
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView row = new TextView(a);
            row.setText(items[i]);
            row.setTextSize(15);
            row.setTextColor(Prefs.fg(a));
            row.setPadding(0, dp(a, 13), 0, dp(a, 13));
            row.setClickable(true);
            row.setOnClickListener(v -> {
                box[0].dismiss();
                result.onChoose(idx);
            });
            c.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            divider(a, c);
        }
        ghost(a, c, "取消", 12, v -> box[0].dismiss());
        box[0] = sheet(a, c);
        return box[0];
    }

    public interface InputResult {
        /** 返回 true 关闭弹层；false 保留弹层（校验没过时用）。 */
        boolean onConfirm(String text);
    }

    public interface ChoiceResult {
        void onChoose(int index);
    }

    public static void statusBar(Activity a) {
        a.getWindow().setStatusBarColor(Prefs.bg(a));
        navBar(a);
        View decor = a.getWindow().getDecorView();
        int flags = 0;
        if (!Prefs.isDark(a)) {
            flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }

    /**
     * 系统导航栏颜色：部分设备（手势导航 / 特定 ROM）只在窗口创建时吃 setNavigationBarColor，
     * 主题切换或在 onResume 里重设一次才稳。亮色主题下让导航图标变深，暗色下用浅色图标。
     */
    public static void navBar(Activity a) {
        android.view.Window w = a.getWindow();
        w.setNavigationBarColor(Prefs.bg(a));
        View decor = w.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (Prefs.isDark(a)) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(flags);
    }
}
