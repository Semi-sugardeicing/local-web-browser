package com.sugardeicing.localserver;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.Collections;

/**
 * 「放到桌面」：用系统自带的固定快捷方式 API（ShortcutManager），不引第三方库。
 * <p>
 * 桌面图标点开的地址是 {@code localweb://open?path=<页面路径>&name=<显示名>}，
 * 显式指向 MainActivity，由它在 handleExternalIntent 里转给阅读页。
 * 图标可以是自己画的 192×192 圆角方块（一个字 + 底色），
 * 也可以是用户从相册 / 文件里挑的一张图（居中裁方、缩到 192×192，存进 App 私有目录）。
 */
public final class Shortcut {

    /** 选图片的请求码：MainActivity / ReaderActivity 的 onActivityResult 转发给 {@link #onResult}。 */
    public static final int REQ_IMAGE = 3001;

    /** 28 个可选字符：常用计时、记账、阅读、笔记类，够用。 */
    private static final String[] GLYPHS = {
            "⏰", "🕐", "🌡️", "💰", "📈", "📊", "🛒", "📦", "📖", "📚", "🧾",
            "🗂️", "⭐", "❤️", "🧭", "🎯", "🌤️", "🍚", "🎵", "🖼️", "⚡", "🏦",
            "📝", "🗒️", "📌", "🖊️", "✏️", "📓"
    };

    /** 给分组图标面板复用同一批 emoji，别在两处各写一份。 */
    public static String[] glyphs() {
        return GLYPHS;
    }

    /** 6 个背景色：橙、蓝、绿、紫、石墨、玫红。 */
    private static final int[] COLORS = {
            0xFFFF6A3D, 0xFF3B82F6, 0xFF22A06B, 0xFF8B5CF6, 0xFF3F4650, 0xFFE0556B
    };

    /** 正在等回图片的那个弹层：只记弱引用，弹层关了也不拖住页面。 */
    private static WeakReference<Activity> pendingActivity;
    private static String pendingPath;
    private static Runnable pendingPaint;

    private Shortcut() {
    }

    /** 快捷方式 id：同一页永远同一个 id，重复放会更新原来那个，不会叠出两个。 */
    public static String idFor(String path) {
        return "lw" + String.format("%08x", (path == null ? "" : path).hashCode());
    }

    /** 用户挑的那张图存在这里；没有这个文件就说明还在用字符图标。 */
    public static File iconFile(Activity a, String path) {
        return new File(new File(a.getFilesDir(), "icon"), idFor(path) + ".png");
    }

    /**
     * 弹层：给用户改图标、改名字，确认后交给系统去固定。
     *
     * @param title 默认名字（条目名）
     * @param path  阅读页的路径，比如 asset/builtin/faq/index.html
     */
    public static void ask(final Activity a, final String title, final String path) {
        final LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 16);
        c.setPadding(p, Ui.dp(a, 16), p, Ui.dp(a, 18));

        TextView h = new TextView(a);
        h.setText("放到桌面");
        h.setTextSize(18);
        h.setTypeface(h.getTypeface(), android.graphics.Typeface.BOLD);
        h.setTextColor(Prefs.fg(a));
        c.addView(h);

        TextView tip = new TextView(a);
        tip.setText("给这个页面做一个桌面图标，点一下直接打开。");
        tip.setTextSize(12.5f);
        tip.setTextColor(Prefs.muted(a));
        tip.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 4));
        c.addView(tip);

        // 预览：96dp 圆角方块，铺图或者居中放一个字 / emoji
        final TextView preview = new TextView(a);
        preview.setGravity(Gravity.CENTER);
        preview.setTextSize(40);
        preview.setTextColor(Color.WHITE);
        LinearLayout wrap = new LinearLayout(a);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        wrap.addView(preview, new LinearLayout.LayoutParams(Ui.dp(a, 96), Ui.dp(a, 96)));
        c.addView(wrap, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 名字：最多 20 字
        final EditText name = new EditText(a);
        name.setText(safeTitle(title));
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(20)});
        name.setTextColor(Prefs.fg(a));
        name.setTextSize(15);
        name.setSingleLine(true);
        name.setHint("图标上显示的名字");
        name.setHintTextColor(Prefs.muted(a));
        name.setBackground(Ui.round(a, Prefs.card2(a), 12));
        name.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(a, 6);
        c.addView(name, nlp);

        // 当前选择：字、底色、以及可选的一张图（图优先）
        final String[] glyph = {firstGlyph(title)};
        final int[] color = {COLORS[0]};
        final Bitmap[] image = {loadIcon(a, path)};
        final Runnable paint = () -> {
            if (image[0] != null) {
                preview.setText("");
                preview.setBackground(new android.graphics.drawable.BitmapDrawable(
                        a.getResources(), roundSquare(image[0], 192, 44)));
            } else {
                preview.setText(glyph[0]);
                preview.setBackground(Ui.round(a, color[0], 22));
            }
        };
        paint.run();

        // 「选一张图片」+「清除图片」
        LinearLayout imgRow = new LinearLayout(a);
        imgRow.setOrientation(LinearLayout.HORIZONTAL);
        imgRow.setPadding(0, Ui.dp(a, 10), 0, 0);
        final TextView pick = Ui.chip(a, "选一张图片", null);
        pick.setOnClickListener(v -> {
            pendingActivity = new WeakReference<>(a);
            pendingPath = path;
            imageSlot = image;  // 选图回来写进这里
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                a.startActivityForResult(i, REQ_IMAGE);
            } catch (Exception e) {
                toast(a, "这台手机没有图片选择器");
            }
        });
        imgRow.addView(pick);
        final TextView clear = Ui.chip(a, "清除图片", v -> {
            image[0] = null;
            paint.run();
        });
        clear.setVisibility(image[0] != null ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(a, 8);
        imgRow.addView(clear, clp);
        c.addView(imgRow);

        // 选完图回来：清掉「清除图片」的隐藏状态并重画（这个按钮只在有图时才出现）
        pendingPaint = () -> {
            paint.run();
            clear.setVisibility(image[0] != null ? View.VISIBLE : View.GONE);
        };

        // 一排字：横向滑，不占高度
        TextView gl = new TextView(a);
        gl.setText("图标字符");
        gl.setTextSize(12.5f);
        gl.setTextColor(Prefs.muted(a));
        gl.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 6));
        c.addView(gl);

        LinearLayout glyphRow = new LinearLayout(a);
        glyphRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final String g : GLYPHS) {
            TextView b = new TextView(a);
            b.setText(g);
            b.setTextSize(20);
            b.setGravity(Gravity.CENTER);
            b.setPadding(Ui.dp(a, 7), Ui.dp(a, 4), Ui.dp(a, 7), Ui.dp(a, 4));
            b.setOnClickListener(v -> {
                glyph[0] = g;
                image[0] = null;  // 点字就是明确改回字符图标
                paint.run();
                clear.setVisibility(View.GONE);
            });
            glyphRow.addView(b, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(a, 40)));
        }
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(glyphRow);
        c.addView(hs, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 一排色
        TextView cl = new TextView(a);
        cl.setText("底色");
        cl.setTextSize(12.5f);
        cl.setTextColor(Prefs.muted(a));
        cl.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 6));
        c.addView(cl);

        LinearLayout colorRow = new LinearLayout(a);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final int col : COLORS) {
            View dot = new View(a);
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(col);
            dot.setBackground(d);
            dot.setOnClickListener(v -> {
                color[0] = col;
                paint.run();
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28));
            dlp.rightMargin = Ui.dp(a, 12);
            colorRow.addView(dot, dlp);
        }
        c.addView(colorRow);

        TextView note = new TextView(a);
        note.setText("桌面图标由系统桌面画，各机型样子不完全一样；卸了 App，桌面上的快捷方式会跟着消失。");
        note.setTextSize(12);
        note.setTextColor(Prefs.muted(a));
        note.setLineSpacing(Ui.dp(a, 3), 1f);
        note.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 2));
        c.addView(note);

        final Dialog d = Ui.sheet(a, c);
        Ui.solid(a, c, "放到桌面",
                Prefs.isDark(a) ? 0xFFEDEEF0 : 0xFF17181C,
                Prefs.isDark(a) ? 0xFF141519 : 0xFFF1F2F4, 10, v -> {
                    String label = name.getText() == null ? "" : name.getText().toString().trim();
                    if (label.isEmpty()) {
                        toast(a, "给图标起个名字");
                        return;
                    }
                    d.dismiss();
                    pendingPaint = null;
                    // 用图片就落盘（SAF 的授权只在这一次有效，不存下来下次就没了）；用字符就把旧图删掉
                    boolean useImage = image[0] != null;
                    try {
                        if (useImage) saveIcon(a, path, image[0]);
                        else {
                            File old = iconFile(a, path);
                            if (old.exists() && !old.delete()) Logger.log("没删掉旧图标 " + old.getName());
                        }
                    } catch (Exception e) {
                        Logger.log("存图标失败：" + e);
                    }
                    pin(a, label, glyph[0], color[0], useImage ? image[0] : null, path);
                });
        Ui.ghost(a, c, "取消", 10, v -> {
            pendingPaint = null;
            d.dismiss();
        });
        d.show();
    }

    /**
     * 选完图片回来了。任何 Activity 的 onActivityResult 都可以先调它：
     * 不是这个请求会回 false，调用方继续走自己的逻辑。
     */
    public static boolean onResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_IMAGE) return false;
        Activity a = pendingActivity == null ? null : pendingActivity.get();
        pendingActivity = null;
        if (a == null) return true;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        try {
            Bitmap bm = readSquare(a, data.getData());
            // 把读到的那一张塞回弹层里的数组：弹层那边用 pendingPaint 重画
            if (imageSlot != null) imageSlot[0] = bm;
            imageSlot = null;
            Runnable r = pendingPaint;
            pendingPaint = null;
            if (r != null) r.run();
            toast(a, "图片已选好，点「放到桌面」生效");
        } catch (Exception e) {
            Logger.log("读图片失败：" + e);
            toast(a, "这张图读不出来，换一张试试");
        }
        return true;
    }

    /** 等图片回来时，把结果写进弹层里的这个槽位（一次只有一个弹层）。 */
    private static Bitmap[] imageSlot;

    /** 真正交给系统去固定（系统自己会弹「要添加吗？」）。 */
    private static void pin(Activity a, String label, String glyph, int color, Bitmap image, String path) {
        try {
            ShortcutManager sm = a.getSystemService(ShortcutManager.class);
            if (sm == null) {
                toast(a, "这个系统不支持桌面快捷方式");
                return;
            }
            if (!sm.isRequestPinShortcutSupported()) {
                toast(a, "这个桌面不支持直接放，可以加到桌面上的浏览器里打开");
                return;
            }
            String id = idFor(path);
            Intent i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("localweb://open?path=" + Uri.encode(path)
                            + "&name=" + Uri.encode(label)));
            i.setClass(a, MainActivity.class);

            ShortcutInfo info = new ShortcutInfo.Builder(a, id)
                    .setShortLabel(shortLabel(label))
                    .setLongLabel(label)
                    .setIcon(Icon.createWithBitmap(drawIcon(glyph, color, image)))
                    .setIntent(i)
                    .build();

            // 已经固定过的：先把名字 / 图标更新掉，再请系统放一个（同一 id 不会叠）
            boolean already = false;
            for (ShortcutInfo s : sm.getPinnedShortcuts()) {
                if (s != null && id.equals(s.getId())) already = true;
            }
            if (already) {
                try {
                    sm.updateShortcuts(Collections.singletonList(info));
                    toast(a, "桌面图标已更新");
                } catch (Throwable t) {
                    Logger.log("更新桌面图标失败：" + t);
                }
                return;
            }
            if (!sm.requestPinShortcut(info, null)) {
                toast(a, "这个桌面不支持直接放，可以加到桌面上的浏览器里打开");
            }
        } catch (Throwable t) {
            Logger.log("放到桌面失败：" + t);
            toast(a, "这一次没放成，桌面可能不支持");
        }
    }

    /**
     * 192×192 图标：有图就把图铺满、按圆角裁一下；
     * 没图就画一个圆角方块，中间一个字或一个 emoji。桌面自己会按需要缩放。
     */
    private static Bitmap drawIcon(String glyph, int color, Bitmap image) {
        int size = 192;
        Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        float r = 44;
        if (image != null) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            cv.drawRoundRect(new RectF(0, 0, size, size), r, r, p);
            return bm;
        }
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(color);
        cv.drawRoundRect(new RectF(0, 0, size, size), r, r, bg);

        Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        fg.setColor(Color.WHITE);
        fg.setTextAlign(Paint.Align.CENTER);
        fg.setTextSize(96);
        fg.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        Paint.FontMetrics fm = fg.getFontMetrics();
        float cy = size / 2f - (fm.ascent + fm.descent) / 2f;
        cv.drawText(glyph, size / 2f, cy, fg);
        return bm;
    }

    /** 把一张图居中裁成正方形、缩到 192×192（只适合图标，别拿去干别的）。 */
    private static Bitmap readSquare(Activity a, Uri uri) throws Exception {
        InputStream in = a.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("打不开这张图");
        Bitmap src;
        try {
            src = BitmapFactory.decodeStream(in);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
        if (src == null) throw new Exception("这张图解不出来");
        int w = src.getWidth();
        int h = src.getHeight();
        int s = Math.min(w, h);
        Bitmap crop = Bitmap.createBitmap(src, (w - s) / 2, (h - s) / 2, s, s);
        return Bitmap.createScaledBitmap(crop, 192, 192, true);
    }

    /** 存进私有目录：SAF 的读授权不长期有效，落盘才下次打开还在。 */
    private static void saveIcon(Activity a, String path, Bitmap bm) throws Exception {
        File f = iconFile(a, path);
        File dir = f.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) throw new Exception("建不了图标目录");
        try (FileOutputStream out = new FileOutputStream(f)) {
            bm.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** 之前存过的图片图标；没有就返回 null，退回字符图标。 */
    private static Bitmap loadIcon(Activity a, String path) {
        try {
            File f = iconFile(a, path);
            if (!f.exists()) return null;
            byte[] data = new byte[(int) f.length()];
            try (InputStream in = new java.io.FileInputStream(f)) {
                int off = 0;
                while (off < data.length) {
                    int n = in.read(data, off, data.length - off);
                    if (n <= 0) break;
                    off += n;
                }
            }
            return BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Throwable t) {
            Logger.log("读图标失败：" + t);
            return null;
        }
    }

    /** 预览用的小图：也按圆角裁一下，跟桌面上的样子接近。 */
    private static Bitmap roundSquare(Bitmap src, int size, float radius) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        cv.drawRoundRect(new RectF(0, 0, size, size), radius, radius, p);
        return out;
    }

    /** 桌面上的短名字别太长 */
    private static String shortLabel(String label) {
        if (label.length() <= 8) return label;
        return label.substring(0, 8) + "…";
    }

    private static String safeTitle(String title) {
        if (title == null || title.trim().isEmpty()) return "网页";
        return title.length() > 20 ? title.substring(0, 20) : title;
    }

    /** 默认图标取名字的第一个字；名字是空的给个链环。 */
    private static String firstGlyph(String title) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) return "🔗";
        return t.substring(0, t.codePointCount(0, t.length()) > 0 ? t.offsetByCodePoints(0, 1) : 0);
    }

    private static void toast(Activity a, String msg) {
        try {
            Toast.makeText(a, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}