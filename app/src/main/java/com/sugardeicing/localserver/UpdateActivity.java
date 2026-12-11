package com.sugardeicing.localserver;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 获取更新：读 GitHub 的公开接口拿最新 tag。
 * 只读一个 tag_name，不上传任何本地内容；连不上就照实说查不到，不假装查到了。
 * 主线程回调、checking 复位、destroyed 保护都在这里管。
 */
public class UpdateActivity extends Activity {

    private static final String REPO = "https://github.com/Semi-sugardeicing/local-web-browser";
    private static final String REPO_SHORT = "github.com/Semi-sugardeicing/local-web-browser";
    private static final String LATEST_API =
            "https://api.github.com/repos/Semi-sugardeicing/local-web-browser/releases/latest";
    /** 查不到时的说法：现在的常见原因是网络不通或被 GitHub 挡了。 */
    private static final String NET_FAIL = "查不到（网络问题）";
    /** 强调色按钮上的字：深咖色，亮暗两套都够对比。 */
    private static final int ACCENT_INK = 0xFF180C05;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** 2 秒后把复制按钮改回「复制」；要等 copy 字段初始化完才能引用，所以走方法引用。 */
    private final Runnable resetCopy = this::resetCopyLabel;

    private boolean destroyed;
    private boolean checking;
    private TextView latest;
    private TextView copy;
    private TextView checkBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Logger.init(this);
        Ui.statusBar(this);
        LinearLayout content = Ui.scaffold(this, "获取更新", this::finish);
        build(content);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** 复制按钮的「✓ 已复制」停留 2 秒后回到「复制」。 */
    private void resetCopyLabel() {
        if (copy != null && !destroyed) copy.setText("复制");
    }

    private void build(LinearLayout content) {
        final Activity a = this;

        Ui.head(a, content, "版本");
        LinearLayout card = Ui.card(a, content);
        Ui.row(a, card, "当前版本", null, versionText(), null);
        LinearLayout latestRow = Ui.row(a, card, "最新版本", null, "尚未检查", null);
        latest = (TextView) latestRow.getChildAt(1);
        repoRow(a, card);

        checkBtn = Ui.solid(a, content, "检查更新", Prefs.accent(a), ACCENT_INK, 14, v -> check());

        Ui.head(a, content, "怎么自己更新");
        LinearLayout steps = Ui.card(a, content, Prefs.card2(a));
        step(a, steps, 1, "在浏览器打开仓库页（点下面的按钮，或把仓库地址粘到浏览器）");
        step(a, steps, 2, "在 Releases 里下载最新的 APK");
        step(a, steps, 3, "安装时允许「安装未知应用」");
        step(a, steps, 4, "覆盖安装即可，已导入的页面不会丢");

        Ui.ghost(a, content, "在浏览器打开仓库", 14, v -> openRepo());

        Ui.hint(a, content,
                "检查更新只读 GitHub 的公开版本号，不上传任何本地内容。"
                        + "页面默认不联网；需要联网的网页，要在阅读页顶部单独点开。");
    }

    /* ---------------- 版本卡 ---------------- */

    /** 当前版本：直接用包管理器读，项目没开 BuildConfig。 */
    private String versionText() {
        try {
            PackageInfo p = getPackageManager()
                    .getPackageInfo(getPackageName(), PackageManager.PackageInfoFlags.of(0));
            return "v" + p.versionName + "（版本号 " + p.getLongVersionCode() + "）";
        } catch (PackageManager.NameNotFoundException e) {
            Logger.log("读版本失败：" + e);
            return "v" + getString(R.string.version_label) + "（版本号未知）";
        }
    }

    /** 仓库地址行：整行可点复制，右侧还有一个描边小按钮。 */
    private void repoRow(Activity a, LinearLayout card) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(a);
        title.setText("仓库地址");
        title.setTextSize(15 * Prefs.fsScale(a));
        title.setTextColor(Prefs.fg(a));
        col.addView(title);
        TextView addr = new TextView(a);
        addr.setText(REPO_SHORT);
        addr.setTextSize(12.5f * Prefs.fsScale(a));
        addr.setTextColor(Prefs.muted(a));
        addr.setLineSpacing(Ui.dp(a, 3), 1f);
        addr.setPadding(0, Ui.dp(a, 3), 0, 0);
        col.addView(addr);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        copy = Ui.chip(a, "复制", v -> copyRepo());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(a, 10);
        row.addView(copy, clp);

        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> copyRepo());
        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.divider(a, card);
    }

    /** 编号说明的一行：左边一个小圆编号，右边正文。 */
    private void step(Activity a, LinearLayout parent, int no, String text) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(a, 16), Ui.dp(a, 11), Ui.dp(a, 16), Ui.dp(a, 11));

        TextView n = new TextView(a);
        n.setText(String.valueOf(no));
        n.setTextSize(11.5f);
        n.setGravity(Gravity.CENTER);
        n.setTypeface(n.getTypeface(), android.graphics.Typeface.BOLD);
        n.setTextColor(Prefs.accent(a));
        GradientDrawable d = new GradientDrawable();
        int accent = Prefs.accent(a);
        d.setColor(Color.argb(Prefs.isDark(a) ? 0x1F : 0x14,
                Color.red(accent), Color.green(accent), Color.blue(accent)));
        d.setCornerRadius(Ui.dp(a, 11));
        n.setBackground(d);
        row.addView(n, new LinearLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22)));

        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(13.5f * Prefs.fsScale(a));
        t.setTextColor(Prefs.muted(a));
        t.setLineSpacing(Ui.dp(a, 3), 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(a, 12);
        row.addView(t, tlp);

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /* ---------------- 复制 / 打开 / 检查 ---------------- */

    /** 复制走系统剪贴板：不要权限，Android 13+ 会自己弹复制提示，这里不再 Toast。 */
    private void copyRepo() {
        if (destroyed) return;
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm == null) {
            toast("这台设备没有剪贴板");
            return;
        }
        cm.setPrimaryClip(ClipData.newPlainText("仓库地址", REPO));
        if (copy == null) return;
        copy.setText("✓ 已复制");
        main.removeCallbacks(resetCopy);
        main.postDelayed(resetCopy, 2000);
    }

    private void openRepo() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(REPO)));
        } catch (ActivityNotFoundException e) {
            toast("这台设备没装浏览器");
        }
    }

    private void check() {
        if (checking || destroyed) return;
        checking = true;
        checkBtn.setText("检查中…");
        checkBtn.setEnabled(false);
        new Thread(() -> {
            final String tag = fetchLatestTag();
            main.post(() -> {
                if (destroyed || isFinishing()) return;
                checking = false;
                checkBtn.setText("检查更新");
                checkBtn.setEnabled(true);
                if (tag != null) {
                    latest.setText(tag);
                    latest.setTextColor(Prefs.fg(this));
                    toast("有新版本就去 Releases 下载");
                } else {
                    latest.setText(NET_FAIL);
                    toast("网络不通或 GitHub 暂时打不开，可以点仓库地址去浏览器看");
                }
            });
        }, "check-update").start();
    }

    /** 后台线程：10 秒超时读 tag_name。没网、DNS 不通、被墙都会落到 null。 */
    private String fetchLatestTag() {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(LATEST_API).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "LocalHttp");
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                Logger.log("检查更新：HTTP " + code);
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            String tag = new JSONObject(sb.toString()).optString("tag_name", "").trim();
            return tag.isEmpty() ? null : tag;
        } catch (SecurityException e) {
            Logger.log("检查更新：没有联网权限");
            return null;
        } catch (IOException e) {
            Logger.log("检查更新失败：" + e);
            return null;
        } catch (JSONException e) {
            Logger.log("检查更新：返回内容不是 JSON");
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}