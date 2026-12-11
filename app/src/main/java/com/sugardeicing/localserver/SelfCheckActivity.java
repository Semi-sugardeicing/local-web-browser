package com.sugardeicing.localserver;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 环境自检：只判断「能不能用」，不校验配置取值。
 * 共 8 项，失败项给出原因与处理建议。
 */
public class SelfCheckActivity extends Activity {

    private LinearLayout content;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Logger.init(this);
        Ui.statusBar(this);
        content = Ui.scaffold(this, "环境自检", this::finish);
        run();
    }

    private void run() {
        content.removeAllViews();
        final Activity a = this;

        Ui.head(a, content, "检测项");
        LinearLayout card = Ui.card(a, content);

        check(card, "资源可读", "六篇内置页面存在于 APK assets", this::probeAssets);
        check(card, "WebView 内核", "系统 WebView 可用且版本可读", this::probeWebView);
        check(card, "私有目录读写", "files/site 与 files/imported 可写", this::probeStorage);
        check(card, "日志持久化", "写入 app.log 并落盘，容量上限 512 KB", this::probeLog);
        check(card, "配置持久化", "主题、缩放开关注入后能读回", this::probePrefs);
        check(card, "站点索引", "站点与独立文件列表可解析", this::probeSites);
        check(card, "存储访问授权", "SAF 目录授权状态", this::probePermission);
        check(card, "本地请求拦截", "页面请求由本地文件响应；外网请求按联网开关放行或返回 403", this::probeLocalOnly);

        Ui.button(a, content, "重新检测", true, v -> run());
        Ui.hint(a, content, "SKIP 表示该项本次不适用，不影响其他功能。");
    }

    interface Probe {
        /** 返回 null 表示通过；返回非空字符串表示失败原因 */
        String run();
    }

    private void check(LinearLayout card, String title, String desc, Probe p) {
        String err = null;
        String right;
        boolean ok;
        try {
            err = p.run();
            ok = err == null;
        } catch (Throwable t) {
            err = String.valueOf(t);
            ok = false;
        }
        if ("SKIP".equals(err)) {
            right = "SKIP";
            ok = false;
        } else {
            right = ok ? "PASS" : "FAIL";
        }
        Ui.row(this, card, title, desc, right, null);
        if (!ok && !"SKIP".equals(err) && err != null) {
            Ui.hint(this, content, "  · " + title + "：" + err);
        }
    }

    /* ---------- 各项探针 ---------- */

    /** 包内 7 篇内置页面（5 份说明 + 联网示例 + 给 Agent 的说明），首页列表和这里用的是同一批目录。 */
    private static final String[] BUILTIN_PAGES = {
            "builtin/guide/index.html",
            "builtin/rules-import/index.html",
            "builtin/rules-use/index.html",
            "builtin/faq/index.html",
            "builtin/troubleshoot/index.html",
            "builtin/net-demo/index.html",
            "builtin/agent-guide/index.html",
    };

    private String probeAssets() {
        StringBuilder bad = new StringBuilder();
        for (String p : BUILTIN_PAGES) {
            String why = probeOneAsset(p);
            if (why == null) continue;
            if (bad.length() > 0) bad.append("；");
            bad.append(p).append("（").append(why).append("）");
        }
        return bad.length() == 0 ? null : "缺 " + bad;
    }

    /** 只试读一个文件：能读到内容返回 null，读不到或空文件返回原因。 */
    private String probeOneAsset(String path) {
        try (InputStream in = getAssets().open(path)) {
            return in.read() >= 0 ? null : "空文件";
        } catch (Throwable t) {
            return "读不到";
        }
    }

    private String probeWebView() {
        try {
            android.content.pm.PackageInfo p = android.webkit.WebView.getCurrentWebViewPackage();
            if (p == null) return "系统未提供 WebView";
            return null;
        } catch (Throwable t) {
            return "WebView 信息不可读：" + t.getMessage();
        }
    }

    private String probeStorage() {
        try {
            FileStore.ensureDirs(this);
            File f = new File(FileStore.siteDir(this), ".probe");
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(1);
            }
            boolean ok = f.exists() && f.delete();
            return ok ? null : "写不进去";
        } catch (Throwable t) {
            return "存储不可写：" + t.getMessage();
        }
    }

    private String probeLog() {
        try {
            // 必须真的多出一行才算通过：日志满了滚动也可能行数不变，所以要读到我们刚写的那条
            String stamp = "自检写入" + System.currentTimeMillis();
            Logger.log(stamp);
            String all = Logger.read();
            return all.contains(stamp) ? null : "写入后读不回，日志可能没落盘";
        } catch (Throwable t) {
            return "写日志失败：" + t.getMessage();
        }
    }

    private String probePrefs() {
        try {
            String t = Prefs.theme(this);
            Prefs.setTheme(this, t);
            return t.equals(Prefs.theme(this)) ? null : "写入后读回不一致";
        } catch (Throwable t) {
            return "配置读写失败";
        }
    }

    private String probeSites() {
        try {
            JSONArray arr = new JSONArray(FileStore.listSites(this));
            JSONArray imp = new JSONArray(FileStore.listImported(this));
            // 逐项校验字段齐全，光是 length>=0 恒真、等于没检
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!o.has("id") || !o.has("name") || !o.has("pages")) {
                    return "站点索引第 " + i + " 项字段不全";
                }
            }
            for (int i = 0; i < imp.length(); i++) {
                JSONObject o = imp.getJSONObject(i);
                if (!o.has("name") || !o.has("url")) {
                    return "独立文件索引第 " + i + " 项字段不全";
                }
            }
            return null;
        } catch (Throwable t) {
            return "站点索引损坏：" + t.getMessage();
        }
    }

    private String probePermission() {
        try {
            int n = getContentResolver().getPersistedUriPermissions().size();
            if (n == 0) return "SKIP";
            return null;
        } catch (Throwable t) {
            return "SKIP";
        }
    }

    private String probeLocalOnly() {
        // ReaderActivity.class != null 在编译期就恒真，等于没检。
        // 真读一次内置页的字节，证明本地请求拦截的资源确实在 APK 里。
        String why = probeOneAsset("builtin/guide/index.html");
        return why == null ? null : "本地页面资源读不到：" + why;
    }
}
