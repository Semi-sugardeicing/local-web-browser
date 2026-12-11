package com.sugardeicing.localserver;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 看网页的那一层：把导入进来的网页放进 WebView 里渲染。
 *
 * 页面不再用 file:// 打开。统一挂到一个假域名 https://localassets.local/ 下，
 * 请求在 shouldInterceptRequest 里映射到 APK assets 或 App 私有目录，
 * 这样页面有正常的 https 源，页内 fetch / 相对路径 / 存储都能按常规写法工作。
 *
 * 联网由两层开关决定：Prefs.netGlobal（总开关，默认关）与 Prefs.netSite（每站开关，默认关）。
 * 两个都开，页面发往外网的请求才放行；否则一律由本类返回 403，不会真的出网。
 */
public class ReaderActivity extends android.app.Activity {

    public static final String EXTRA_URL = "url";     // asset/builtin/<目录>/<路径>、site/<站点>/<路径>、imported/<文件名>
    public static final String EXTRA_TITLE = "title";

    /** 页面看到的假域名。请求不到网络，全在 shouldInterceptRequest 里被本地文件响应。 */
    private static final String HOST_NAME = "localassets.local";
    private static final String HOST = "https://" + HOST_NAME + "/";

    /** 给页面用的取数接口：window.LocalNet.fetchJson(url, callbackName) */
    private static final String JS_NAME = "LocalNet";
    /** 取数接口的错误码，页面按返回 JSON 的 error 字段判断。 */
    private static final String E_NET_DISABLED = "NET_DISABLED";   // 全局或本站开关没开
    private static final String E_NOT_HTTPS = "NOT_HTTPS";         // 只认 https://
    private static final String E_BAD_REQUEST = "BAD_REQUEST";     // 地址或回调名不合法
    private static final String E_TIMEOUT = "TIMEOUT";             // 超过 10 秒
    private static final String E_TOO_LARGE = "TOO_LARGE";         // 响应超过 512 KB
    private static final String E_HTTP_ERROR = "HTTP_ERROR";       // 对方返回非 200，带 status
    private static final String E_NETWORK_ERROR = "NETWORK_ERROR"; // 连不上、读失败
    private static final String E_BAD_JSON = "BAD_JSON";           // 返回的不是 JSON，原文放在 body
    private static final String E_BUSY = "BUSY";                   // 并发太多，稍后再试

    /** 取数的硬上限：10 秒、512 KB */
    private static final int NET_TIMEOUT_MS = 10000;
    private static final int NET_MAX_BYTES = 512 * 1024;

    /** 有界线程池：最多 2 个并发、8 个排队；防止页面高频调用拉起成百上千线程把 App 弄崩 */
    private final ExecutorService netPool = new ThreadPoolExecutor(
            2, 2, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),
            // 必须用 AbortPolicy：DiscardPolicy 会静默丢任务且不抛异常，
            // 导致下面的 RejectedExecutionException 分支永远进不去（"满了回 BUSY"成死代码）
            new ThreadPoolExecutor.AbortPolicy());

    /** 回调名只允许是普通 JS 标识符，避免页面拼出可执行的 JS 片段塞回来。 */
    private static final Pattern JS_IDENT =
            Pattern.compile("[A-Za-z_$][A-Za-z0-9_$.]{0,63}");

    private WebView web;
    private String url = "";
    /** 这台页面的开关 key：asset:<目录> / 站点 id / imported */
    private String netKey = "";
    /** 本页当前是否允许联网。shouldInterceptRequest 在后台线程读它，所以是 volatile。 */
    private volatile boolean netAllowed = false;
    /** 已记过日志的外网 host，避免同一页里每个资源都刷一行 */
    private final Set<String> blockedLogged = ConcurrentHashMap.newKeySet();
    private android.widget.TextView netBar;
    /** 当前页显示名：放到桌面时当默认图标名 */
    private String pageTitle = "网页";
    /** 当前联网权限弹窗（自定义 WebView 弹窗），销毁 Activity 时一并关掉 */
    private android.app.Dialog netDialog;
    /** 页面注入时的主题，回到前台时若主题变了就重载，让内置页跟着换肤 */
    private boolean themeApplied;
    /** 当前主文档对应的 assets 相对路径（builtin/...），null 表示不是内置页 */
    private String builtinRel;
    /** 主文档注入时用的主题，用于回前台时判断是否变化 */
    private boolean darkAtLoad;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reader);
        Ui.statusBar(this);
        Ui.navBar(this);
        Ui.fit(this, findViewById(R.id.root));
        // XML 里的底色/文字色是暗色常量，亮色下要按 Prefs 覆盖，别露出暗底
        android.view.View root = findViewById(R.id.root);
        if (root != null) root.setBackgroundColor(Prefs.bg(this));
        int fg = Prefs.fg(this);
        ((android.widget.TextView) findViewById(R.id.btnBack)).setTextColor(fg);
        ((android.widget.TextView) findViewById(R.id.title)).setTextColor(fg);
        ((android.widget.TextView) findViewById(R.id.btnMore)).setTextColor(fg);
        ((android.widget.TextView) findViewById(R.id.btnReload)).setTextColor(fg);

        url = getIntent().getStringExtra(EXTRA_URL);
        if (url == null) url = "";
        builtinRel = url.startsWith(HOST + "asset/builtin/")
                ? url.substring((HOST + "asset/").length()) : null;
        netKey = netKeyOf(url);
        netAllowed = netPermitted();
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null || title.isEmpty()) title = "网页";
        pageTitle = title;
        ((android.widget.TextView) findViewById(R.id.title)).setText(title);

        // 记一次「最近打开」：首页最上面那排横滑读的就是它，只改首页怎么排，不动文件。
        // 用页面路径当身份，同一页重复打开只更新时间、挪到最前，最多留 Prefs.RECENT_MAX 条。
        Prefs.recentAdd(this, url, title, url);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnReload).setOnClickListener(v -> {
            if (web == null) return;
            refreshNet();
            web.reload();
        });
        findViewById(R.id.btnMore).setOnClickListener(v -> showMore());

        // 顶部细状态条：显示这一页的联网状态，点一下切换本站开关
        netBar = findViewById(R.id.netBar);
        if (netBar != null) {
            netBar.setBackgroundColor(Prefs.card2(this));
            netBar.setOnClickListener(v -> toggleNet());
        }

        web = findViewById(R.id.web);
        if (web == null) return;
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        // 默认锁死缩放（跟设计稿一致），想放大在设置里开——那一版还没做
        boolean zoom = Prefs.zoom(this);
        web.getSettings().setSupportZoom(zoom);
        web.getSettings().setBuiltInZoomControls(zoom);
        web.getSettings().setDisplayZoomControls(false);
        web.setBackgroundColor(Prefs.bg(this)); // 底色跟随 App 主题，别让亮色模式下露出暗底

        // 页面取数接口：不依赖浏览器的 CORS，先过一遍本站开关再出网
        web.addJavascriptInterface(new LocalNet(), JS_NAME);

        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage m) {
                if (m != null) {
                    Logger.log("[网页] " + m.messageLevel() + " " + m.sourceId() + ":" + m.lineNumber()
                            + " " + m.message());
                }
                return false;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            /*
             * 统一闸门：
             *   1) host 是 localassets.local → 按路径映射到本地文件，返回 200；
             *   2) 其它 http(s) 请求（fetch、图片、iframe 都算）→ 开关没开就返回自造的 403，开了返回 null 让它正常出网。
             * 不用 setBlockNetworkLoads：那个连主文档一起挡，本地页面会打不开。
             */
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri u = request == null ? null : request.getUrl();
                if (u == null) return null;
                String scheme = u.getScheme();
                String host = u.getHost();
                if (HOST_NAME.equalsIgnoreCase(host == null ? "" : host)) {
                    // 不在这里打日志：Logger 每行都落盘，一页几十个资源会把磁盘写穿
                    return serve(u.getPath());
                }
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    if (netAllowed) return null;
                    String key = scheme + "://" + host;
                    if (blockedLogged.add(key)) {
                        Logger.log("403 拦截 " + key + " · 本页未允许联网");
                    }
                    return forbidden();
                }
                return null;
            }

            /** 页面导航：自己域的跳转照常在内部走，外链交给系统浏览器 */
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request == null ? null : request.getUrl();
                if (u == null) return false;
                String scheme = u.getScheme();
                if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return false;
                if (HOST_NAME.equalsIgnoreCase(u.getHost() == null ? "" : u.getHost())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception e) {
                    Logger.log("外链打不开 · " + e);
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                // 每次开始加载都按当前开关重算一遍：开关可能在别处被改过
                refreshNet();
                blockedLogged.clear();
                tellPageNetAllowed();
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                // 再补一次：onPageStarted 时文档可能还没建好，页面脚本读到的值以这次为准
                tellPageNetAllowed();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        android.webkit.WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    int code = error == null ? -1 : error.getErrorCode();
                    String desc = error == null ? "" : String.valueOf(error.getDescription());
                    Logger.log("ERR 页面没打开 " + code + " · " + desc + " · " + url);
                    showError(code, desc);
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                // 主文档 404（文件被删了、链接指错）时给一句人话，不要留白屏
                if (request != null && request.isForMainFrame() && response != null
                        && response.getStatusCode() == 404) {
                    Logger.log("ERR 页面 404 · " + url);
                    showError(-6, "Not Found");
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                boolean crashed = detail != null && detail.didCrash();
                Logger.log("渲染进程没了 · " + (crashed ? "崩了" : "被系统回收"));
                showError(crashed ? -100 : -101, crashed ? "内核进程崩溃" : "内核进程被系统回收");
                return true;
            }
        });

        refreshNet();
        web.loadUrl(HOST + url);
    }

    /* ---------------- 联网开关 ---------------- */

    /** 「全局开 && 本站开」才算允许；两处默认都是关。 */
    private boolean netPermitted() {
        return Prefs.netGlobal(this) && Prefs.netSite(this, netKey);
    }

    /** 当前 WebView 是否停在我们自己的本地页面上（LocalNet 只给本地页面用）。 */
    private boolean isLocalPage() {
        WebView w = web;
        if (w == null) return false;
        String u = w.getUrl();
        return u != null && u.regionMatches(true, 0, HOST, 0, HOST.length());
    }

    /** 重算本页是否允许联网，并刷新顶部状态条。 */
    private void refreshNet() {
        netAllowed = netPermitted();
        updateNetBar();
    }

    private void updateNetBar() {
        if (netBar == null) return;
        boolean on = netAllowed;
        netBar.setText(on ? "此页允许联网 · 点此禁止" : "此页未允许联网 · 点此允许");
        netBar.setTextColor(on ? Prefs.muted(this) : Prefs.accent(this));
    }

    /** 点状态条：切本站开关再重载。总开关没开时给出提示，否则点了没反应会让人困惑。 */
    private void toggleNet() {
        boolean next = !Prefs.netSite(this, netKey);
        Prefs.setNetSite(this, netKey, next);
        Logger.log("本站联网 " + (next ? "开" : "关") + " · " + netKey);
        if (!Prefs.netGlobal(this)) {
            toast("总开关关着：设置 → 网页 → 允许网页联网");
        }
        refreshNet();
        if (web != null) {
            web.reload();
        } else {
            updateNetBar();
        }
    }

    /**
     * 原生联网权限弹窗。任何页面通过 LocalNet.requestNetPermission 触发。
     * 同意：总开关 + 本站开关一起打开，刷新闸门并把结果回调给页面；
     * 拒绝：什么都不写，回调 granted:false，下次点查询会再次弹窗。
     */
    /**
     * 联网权限弹窗：设计稿同款自定义 WebView 弹窗（暗/亮双模式）。
     * 内容是一张自包含的 HTML（assets/dialog/net-permission.html），
     * 视觉与 design/net-permission-dialog.html 一致；按钮经 NetDlg 桥回调。
     */
    private void showNetPermissionDialog(String cb) {
        if (isFinishing() || isDestroyed()) return;
        // 防重入：弹窗还开着时不要再叠一个，避免覆盖旧 Dialog 导致其 WebView 泄漏
        if (netDialog != null && netDialog.isShowing()) return;
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        final WebView dv = new WebView(this);
        dv.setBackgroundColor(0x00000000);
        dv.getSettings().setJavaScriptEnabled(true);
        dv.getSettings().setDomStorageEnabled(true);
        dv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String u) {
                v.evaluateJavascript("document.documentElement ? document.documentElement.outerHTML.length : -1",
                        len -> Logger.log("弹窗DOM长度: " + len));
                String theme = Prefs.isDark(ReaderActivity.this) ? "dark" : "light";
                String body = "<b>「" + android.text.TextUtils.htmlEncode(pageTitle) + "」</b>想要访问网络，用来查询在线内容。"
                        + "允许后会同时打开本页联网和网络总开关，只在你点击查询时联网，App 不会在后台自行连接。";
                v.evaluateJavascript("window.setupDialog(" + JSONObject.quote(theme) + ","
                        + JSONObject.quote("请求联网权限") + "," + JSONObject.quote(body) + ");", null);
            }
        });
        dv.addJavascriptInterface(new NetDialogBridge(dlg, cb), "NetDlg");
        String html = readAsset("dialog/net-permission.html");
        // 明文加载：base64 在这台 WebView 上有概率被当文本显示，直接给 UTF-8 更稳
        dv.loadDataWithBaseURL("https://localassets.local/", html, "text/html", "UTF-8", null);
        dlg.setContentView(dv);
        dlg.setCancelable(false);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            w.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        }
        dlg.setOnDismissListener(d -> {
            try { dv.destroy(); } catch (Throwable ignored) {}
            if (netDialog == dlg) netDialog = null;
        });
        netDialog = dlg;
        dlg.show();
    }

    /** 弹窗里的两个按钮：拒绝=什么都不写；同意=本站+总开关一起开，都回调页面 */
    private class NetDialogBridge {
        private final android.app.Dialog dlg;
        private final String cb;
        NetDialogBridge(android.app.Dialog d, String c) { dlg = d; cb = c; }

        @JavascriptInterface
        public void deny() {
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Logger.log("联网权限 · 用户拒绝 · " + netKey);
                if (dlg.isShowing()) dlg.dismiss();
                fireNetResult(cb, false);
            });
        }

        @JavascriptInterface
        public void allow() {
            runOnUiThread(() -> {
                // Activity 正在销毁时别再写全局开关（页面随后也没机会用）
                if (isFinishing() || isDestroyed()) return;
                Prefs.setNetSite(ReaderActivity.this, netKey, true);
                Prefs.setNetGlobal(ReaderActivity.this, true);
                refreshNet();
                tellPageNetAllowed();
                Logger.log("联网权限 · 用户同意(本站+总开关) · " + netKey);
                if (dlg.isShowing()) dlg.dismiss();
                fireNetResult(cb, true);
            });
        }
    }

    /** 读 APK 内一个 UTF-8 文本资产；失败返回空串，不抛异常 */
    private String readAsset(String path) {
        try (java.io.InputStream in = getAssets().open(path)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Logger.log("读取弹窗资产失败 · " + e);
            return "";
        }
    }

    /** 把授权结果回调给页面，页面据此自动重查（同意）或保持不动（拒绝）。 */
    private void fireNetResult(String cb, boolean granted) {
        if (web == null || isFinishing() || isDestroyed()) return;
        web.evaluateJavascript(cb + "({\"granted\":" + (granted ? "true" : "false") + "});", null);
    }

    /** 把开关结果告诉页面：页面脚本可以读 window.__netAllowed 决定要不要发请求。 */
    private void tellPageNetAllowed() {
        if (web == null) return;
        web.evaluateJavascript("window.__netAllowed=" + (netAllowed ? "true" : "false") + ";", null);
    }

    /** 从 url 推出开关的 key：内置页按目录、导入站点按站点 id、单文件归到 imported。 */
    private static String netKeyOf(String u) {
        if (u == null) return "";
        if (u.startsWith("asset/builtin/")) {
            String rest = u.substring("asset/builtin/".length());
            int slash = rest.indexOf('/');
            return "asset:" + (slash < 0 ? rest : rest.substring(0, slash));
        }
        if (u.startsWith("site/")) {
            String rest = u.substring("site/".length());
            int slash = rest.indexOf('/');
            return slash < 0 ? rest : rest.substring(0, slash);
        }
        if (u.startsWith("imported/")) return "imported";
        return u;
    }

    /* ---------------- 页面取数接口 ---------------- */

    /**
     * 页面调用：LocalNet.fetchJson("https://…", "onData")
     * 成功回调 onData(响应体解析出来的 JSON)；失败回调 onData({"error":"错误码"})。
     * 错误码见上面的 E_* 常量：NET_DISABLED / NOT_HTTPS / BAD_REQUEST / TIMEOUT /
     * TOO_LARGE / HTTP_ERROR（带 status）/ NETWORK_ERROR / BAD_JSON（带 body）。
     * 所有回调都在主线程用 evaluateJavascript 执行，页面不用自己切线程。
     */
    public class LocalNet {

        @JavascriptInterface
        public void fetchJson(final String target, final String callbackName) {
            final String cb = callbackName == null ? "" : callbackName.trim();
            if (!JS_IDENT.matcher(cb).matches()) {
                Logger.log("LocalNet 回调名不合法 · " + cb);
                return;
            }
            // @JavascriptInterface 跑在 JavaBridge 线程，不是主线程；WebView.getUrl() 只能在主线程调。
            // 先切到主线程算好 localPage，再把网络请求丢进有界线程池，
            // 避免 "A WebView method was called on thread 'localnet'/'JavaBridge'" 崩溃，
            // 也避免高频调用 new 出成百上千线程把 App 弄崩。
            runOnUiThread(() -> {
                final boolean localPage = isLocalPage();
                try {
                    netPool.execute(() -> {
                        String payload;
                        try {
                            payload = fetch(target, localPage).toString();
                        } catch (Throwable t) {
                            payload = err(E_BAD_JSON).toString();
                        }
                        final String out = payload;
                        runOnUiThread(() -> {
                            if (web == null || isFinishing() || isDestroyed()) return;
                            web.evaluateJavascript(cb + "(" + out + ");", null);
                        });
                    });
                } catch (RejectedExecutionException busy) {
                    // 队列满了：不悄悄丢掉，给页面一个明确错误码
                    runOnUiThread(() -> {
                        if (web == null || isFinishing() || isDestroyed()) return;
                        web.evaluateJavascript(cb + "(" + err(E_BUSY).toString() + ");", null);
                    });
                }
            });
        }

        /**
         * 页面调用：LocalNet.requestNetPermission("onResult")
         * 任何页面检测到 NET_DISABLED 都可以调它弹出原生权限窗。
         * 同意 = 总开关 + 本站开关一起开，随后回调 onResult({"granted":true})，
         * 页面可据此自动重查；拒绝 = 什么都不写，回调 onResult({"granted":false})。
         * 这是 App 层的通用入口，不写死在金价页，其他联网页面/导入网页同样能用。
         */
        @JavascriptInterface
        public void requestNetPermission(final String callbackName) {
            final String cb = callbackName == null ? "" : callbackName.trim();
            if (!JS_IDENT.matcher(cb).matches()) {
                Logger.log("LocalNet 权限回调名不合法 · " + cb);
                return;
            }
            runOnUiThread(() -> showNetPermissionDialog(cb));
        }

        /** 后台线程：真正去取一次，任何情况都返回一段合法 JSON */
        private org.json.JSONObject fetch(String target, boolean localPage) {
            // 只认本 WebView 里我们自己的本地页面：远程页面不该借这个口子出去
            // localPage 由主线程算好传进来；这里绝不碰 WebView（WebView 只能在主线程调）。
            if (!localPage) return err(E_BAD_REQUEST);
            // 双保险：进网络前再查一次开关（页面上的状态可能是旧的）
            if (!netPermitted()) return err(E_NET_DISABLED);
            if (target == null || target.trim().isEmpty()) return err(E_BAD_REQUEST);
            String u = target.trim();
            if (!u.startsWith("https://") && !u.startsWith("HTTPS://")) return err(E_NOT_HTTPS);

            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(u).openConnection();
                conn.setConnectTimeout(NET_TIMEOUT_MS);
                conn.setReadTimeout(NET_TIMEOUT_MS);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "LocalHttp");
                conn.setRequestProperty("Accept", "application/json, text/plain, */*");
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    org.json.JSONObject e = err(E_HTTP_ERROR);
                    e.put("status", code);
                    Logger.log("LocalNet HTTP " + code + " · " + u);
                    return e;
                }
                long start = System.currentTimeMillis();
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                try (InputStream in = conn.getInputStream()) {
                    byte[] b = new byte[8192];
                    int n;
                    while ((n = in.read(b)) > 0) {
                        if (buf.size() + n > NET_MAX_BYTES) return err(E_TOO_LARGE);
                        buf.write(b, 0, n);
                        if (System.currentTimeMillis() - start > NET_TIMEOUT_MS) return err(E_TIMEOUT);
                    }
                }
                String text = new String(buf.toByteArray(), StandardCharsets.UTF_8);
                try {
                    // 本身是 JSON 就原样回，页面拿到的就是那个对象
                    Object v = new JSONTokener(text).nextValue();
                    if (v instanceof org.json.JSONObject) return (org.json.JSONObject) v;
                    org.json.JSONObject wrap = new org.json.JSONObject();
                    wrap.put("value", v == null ? org.json.JSONObject.NULL : v);
                    return wrap;
                } catch (Exception notJson) {
                    org.json.JSONObject e = err(E_BAD_JSON);
                    e.put("body", text.length() > 300 ? text.substring(0, 300) : text);
                    return e;
                }
            } catch (Exception e) {
                Logger.log("LocalNet 取数失败 · " + u + " · " + e);
                return err(E_NETWORK_ERROR);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        private org.json.JSONObject err(String code) {
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("error", code);
            } catch (Exception ignored) {
            }
            return o;
        }
    }

    /* ---------------- 本地文件 ---------------- */

    /**
     * URI 映射（页面看到的地址 → 本地文件）：
     *   https://localassets.local/asset/builtin/&lt;目录&gt;/&lt;路径&gt; → APK 内 assets/builtin/&lt;目录&gt;/&lt;路径&gt;
     *   https://localassets.local/site/&lt;站点&gt;/&lt;路径&gt;          → 私有目录 files/site/&lt;站点&gt;/&lt;路径&gt;
     *   https://localassets.local/imported/&lt;文件名&gt;             → 私有目录 files/imported/&lt;文件名&gt;
     * 其它路径、含 .. 或绝对路径的、跳出根目录的，一律 404。
     */
    private WebResourceResponse serve(String path) {
        if (path == null) return notFound();
        if (path.startsWith("/asset/")) {
            String rel = path.substring("/asset/".length());     // builtin/<目录>/<路径>
            if (badPath(rel)) return notFound();
            try {
                String type = mime(rel);
                // 图片/字体等二进制绝不能按 UTF-8 读成字符串再回写，会损坏文件：直接给原始字节流
                if (!"text/html".equals(type)) return response(type, getAssets().open(rel));
                String html = readAsset(rel);
                // 自带页面显式跟随 App 的主题设置（不经系统 uiMode），
                // 这样 App 切到亮色时页面也跟着亮，不再出现「原生亮、网页暗」的割裂。
                // 只处理内置页；用户导入的页面不注入，尊重他们自己的配色。
                if (rel.startsWith("builtin/") && html.contains(":root")) {
                    if (rel.equals(builtinRel)) { themeApplied = true; darkAtLoad = Prefs.isDark(this); } // 主文档确实注入了主题
                    html = html.replaceFirst("<html\\b", "<html data-app-theme=\"" + (Prefs.isDark(this) ? "dark" : "light") + "\"");
                    // 这段 CSS 的优先级高于页面自己的 :root 和 @media，强制按 App 主题重设变量
                    String inject = "<style id=\"dsh-app-theme\">"
                            + "html[data-app-theme=dark]{color-scheme:dark!important;"
                            + "--bg:#0F1013!important;--card:#191B1F!important;--chip:#23262B!important;"
                            + "--ink:#EDEEF0!important;--muted:#9AA1AC!important;--faint:#6E7480!important;"
                            + "--line:#2A2D33!important;--accent:#FF6A3D!important;--on-accent:#180C05!important;"
                            + "--ok:#5FD38B!important;--warn:#FFC24B!important;--bad:#FF6A6A!important;}"
                            + "html[data-app-theme=light]{color-scheme:light!important;"
                            + "--bg:#F1F2F4!important;--card:#FFFFFF!important;--chip:#EDEEF1!important;"
                            + "--ink:#17181C!important;--muted:#5C6270!important;--faint:#878D99!important;"
                            + "--line:#DFDFE2!important;--accent:#F0562A!important;--on-accent:#FFFFFF!important;"
                            + "--ok:#1E8A4C!important;--warn:#B77700!important;--bad:#C43434!important;}"
                            + "</style>";
                    html = html.replaceFirst("</head>", inject + "</head>");
                }
                if (html.isEmpty()) return notFound();
                return response(mime(rel), new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
            } catch (Exception e) {
                Logger.log("MISS asset/" + rel);
                return notFound();
            }
        }
        if (path.startsWith("/site/")) {
            String rel = path.substring("/site/".length());       // <站点>/<路径>
            int slash = rel.indexOf('/');
            if (slash <= 0) return notFound();
            String site = rel.substring(0, slash);
            String inner = rel.substring(slash + 1);
            if ("..".equals(site) || ".".equals(site)) return notFound();
            return serveFile(new File(FileStore.siteDir(this), site), inner);
        }
        if (path.startsWith("/imported/")) {
            String rel = path.substring("/imported/".length());
            return serveFile(FileStore.importedDir(this), rel);
        }
        return notFound();
    }

    /** 从 App 私有目录里把文件读出来交给 WebView；不许跳出 root */
    private WebResourceResponse serveFile(File root, String rel) {
        if (badPath(rel)) return notFound();
        try {
            File target = new File(root, rel);
            String rootPath = root.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            if (!targetPath.startsWith(rootPath + File.separator)) return notFound();
            if (!target.isFile()) {
                Logger.log("MISS " + rel);
                return notFound();
            }
            return response(mime(target.getName()), new FileInputStream(target));
        } catch (Exception e) {
            Logger.log("读取失败 " + rel + " · " + e);
            return notFound();
        }
    }

    /**
     * 路径穿越防护：绝对路径、反斜杠、空段、. 与 .. 全部拒绝。
     * 传进来的 path 已经是 Uri.getPath() 解过码的形式，这里不再二次解码。
     */
    private static boolean badPath(String rel) {
        if (rel == null || rel.isEmpty()) return true;
        if (rel.startsWith("/") || rel.indexOf('\\') >= 0 || rel.indexOf('\0') >= 0) return true;
        for (String seg : rel.split("/")) {
            if (seg.isEmpty() || ".".equals(seg) || "..".equals(seg)) return true;
        }
        return false;
    }

    private WebResourceResponse response(String mime, InputStream in) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, charset(mime), 200, "OK", headers, in);
    }

    private WebResourceResponse notFound() {
        Map<String, String> headers = new HashMap<>();
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", headers,
                new ByteArrayInputStream(new byte[0]));
    }

    /** 外网请求被闸门挡下时回的 403：空体，页面自己按状态码判断。 */
    private WebResourceResponse forbidden() {
        Map<String, String> headers = new HashMap<>();
        return new WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", headers,
                new ByteArrayInputStream(new byte[0]));
    }

    /** 文本类型给 UTF-8，二进制类型不给字符集（给了反而可能被当成文本处理）。 */
    private static String charset(String mime) {
        if ("text/html".equals(mime) || "text/css".equals(mime)
                || "application/javascript".equals(mime) || "application/json".equals(mime)
                || "text/plain".equals(mime)) {
            return "UTF-8";
        }
        return null;
    }

    private static String mime(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".js") || n.endsWith(".mjs")) return "application/javascript";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".ico")) return "image/x-icon";
        if (n.endsWith(".woff")) return "font/woff";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".ttf")) return "font/ttf";
        if (n.endsWith(".otf")) return "font/otf";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".txt") || n.endsWith(".md")) return "text/plain";
        return "application/octet-stream";
    }

    /** 打不开时给一句人话，而不是系统那张白页 */
    private void showError(int code, String desc) {
        if (web == null) return;
        String why;
        if (code == -6) why = "文件没找到（目录可能被删了，或者链接指错了）";
        else if (code == -2 || code == -13) why = "连不上本机文件（重开一次这个页面试试）";
        else if (code == -100) why = "内核进程崩溃了（重新打开 App 就行）";
        else if (code == -101) why = "内核进程被系统回收了（重新打开 App 就行）";
        else why = "没能打开这一页";
        String page = "<html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{background:#0F1013;color:#F2F3F5;font-family:sans-serif;margin:0;"
                + "padding:28px 22px;line-height:1.75}h1{font-size:20px;margin:0 0 14px}"
                + "p{color:#9AA1AC;font-size:14px}.box{background:#191B1F;border-radius:14px;"
                + "padding:16px;margin-top:18px;font-size:13px;color:#9AA1AC;word-break:break-all}</style></head>"
                + "<body><h1>" + why + "</h1>"
                + "<p>左上角返回上一页，或者点左上角箭头退出重来。</p>"
                + "<div class='box'>页面：" + esc(url) + "<br>错误码：" + code + " · " + esc(desc) + "</div>"
                + "</body></html>";
        web.loadDataWithBaseURL("about:blank", page, "text/html", "UTF-8", null);
    }

    private void toast(String s) {
        try {
            android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 设置页可能刚改过总开关：回来时重算一遍，状态条、闸门、页面变量一起更新
        refreshNet();
        tellPageNetAllowed();
        // 主题可能在设置页被改过：内置页 revive 时用新主题重新注入，页面跟着换肤
        if (web != null && builtinRel != null && themeApplied && Prefs.isDark(this) != darkAtLoad) {
            darkAtLoad = Prefs.isDark(this);
            web.reload();
        }
    }

    /** 右上角「⋯」：把这个页面放到桌面，或者重来一遍。 */
    private void showMore() {
        android.widget.LinearLayout c = new android.widget.LinearLayout(this);
        c.setOrientation(android.widget.LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        c.setPadding(p, Ui.dp(this, 16), p, Ui.dp(this, 20));

        android.widget.TextView t = new android.widget.TextView(this);
        t.setText(pageTitle);
        t.setTextSize(18);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setTextColor(Prefs.fg(this));
        t.setSingleLine(false);
        t.setPadding(0, 0, 0, Ui.dp(this, 4));
        c.addView(t);

        android.app.Dialog d = Ui.sheet(this, c);
        sheetAction(c, "放到桌面", Prefs.fg(this), () -> {
            d.dismiss();
            Shortcut.ask(this, pageTitle, url);
        });
        sheetAction(c, "重新载入", Prefs.fg(this), () -> {
            d.dismiss();
            if (web == null) return;
            refreshNet();
            web.reload();
        });
        Ui.ghost(this, c, "取消", 10, v -> d.dismiss());
        d.show();
    }

    /** 弹层里的一行操作：字 + 分隔线，样式跟首页的弹层一致。 */
    private void sheetAction(android.widget.LinearLayout c, String text, int color, Runnable r) {
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(color);
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        t.setOnClickListener(v -> r.run());
        c.addView(t, new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        Ui.divider(this, c);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // 「放到桌面」里挑的图片由 Shortcut 统一处理
        Shortcut.onResult(requestCode, resultCode, data);
    }

    @Override
    protected void onDestroy() {
        netPool.shutdownNow();
        if (netDialog != null) {
            if (netDialog.isShowing()) netDialog.dismiss();
            netDialog = null;
        }
        if (web != null) {
            web.setWebChromeClient(null);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    static Intent intent(android.content.Context ctx, String url, String title) {
        Intent i = new Intent(ctx, ReaderActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_TITLE, title);
        return i;
    }
}