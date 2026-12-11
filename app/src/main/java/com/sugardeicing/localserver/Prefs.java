package com.sugardeicing.localserver;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 一点点设置，全部存在一张 SharedPreferences 里，重开还在。 */
public final class Prefs {

    private static final String NAME = "localhttp";
    private static final String K_THEME = "theme";     // auto / light / dark
    private static final String K_ZOOM = "zoom";       // 网页允许双指缩放
    private static final String K_DEV = "dev";         // 开发者选项解锁
    private static final String K_FS = "fs";           // md / lg / xl
    private static final String K_ICONS = "group_icons";  // 分组 id → emoji 图标
    private static final String K_RECENT = "recent";      // 最近打开：id/name/path/time 的数组
    private static final String K_SWIPE = "swipe";     // 左滑隐藏（开发者里开）
    private static final String K_GROUP_PINS = "group_pins"; // 置顶分组 id，后置顶的在前
    private static final String K_ITEM_PINS = "item_pins";   // 置顶条目 key，后置顶的在前
    private static final String K_SORT_HOME = "sort_home";   // 卡片页排序：custom/name/recent
    private static final String K_SORT_GROUP = "sort_group"; // 组内排序：custom/name/recent
    private static final String K_NET = "net_global";  // 联网总开关，默认关
    private static final String K_NET_SITE = "net_site_"; // 每站开关，后面直接接站点 id
    private static final String K_GROUPS = "groups";      // 分组顺序，JSON：[{"id":"mine","name":"我导入的"},…]
    private static final String K_GROUP_OF = "grp_of_";   // 条目 → 分组，后面接条目 key
    private static final String K_HIDDEN = "hidden";      // 隐藏的条目 key，JSON 数组
    private static final String K_COLLAPSED = "collapsed"; // 收起来的组 id，JSON 数组（未分组是空串）

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static String theme(Context c) {
        return sp(c).getString(K_THEME, "dark");
    }

    public static void setTheme(Context c, String v) {
        sp(c).edit().putString(K_THEME, v).apply();
    }

    public static boolean isDark(Context c) {
        String t = theme(c);
        if ("light".equals(t)) return false;
        if ("dark".equals(t)) return true;
        try {
            int mode = c.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable e) {
            return true;
        }
    }

    public static int bg(Context c) {
        return isDark(c) ? 0xFF0F1013 : 0xFFF1F2F4;
    }

    public static int fg(Context c) {
        return isDark(c) ? 0xFFEDEEF0 : 0xFF17181C;
    }

    public static int muted(Context c) {
        return isDark(c) ? 0xFF9AA1AC : 0xFF5C6270;
    }

    public static int card(Context c) {
        return isDark(c) ? 0xFF191B1F : 0xFFFFFFFF;
    }

    /** 比卡片再浅一层的底，用来放说明、仓库地址这类信息块。 */
    public static int card2(Context c) {
        return isDark(c) ? 0xFF23262B : 0xFFEDEEF1;
    }

    /** 主题强调色，用在主按钮和编号上。 */
    public static int accent(Context c) {
        return isDark(c) ? 0xFFFF6A3D : 0xFFF0562A;
    }

    public static int line(Context c) {
        return isDark(c) ? 0xFF2A2D33 : 0xFFDFDFE2;
    }

    public static boolean zoom(Context c) {
        return sp(c).getBoolean(K_ZOOM, false);
    }

    public static void setZoom(Context c, boolean v) {
        sp(c).edit().putBoolean(K_ZOOM, v).apply();
    }

    public static boolean swipe(Context c) {
        return sp(c).getBoolean(K_SWIPE, false);
    }

    public static void setSwipe(Context c, boolean v) {
        sp(c).edit().putBoolean(K_SWIPE, v).apply();
    }

    /**
     * 联网总开关。默认关。
     * 开了也只是「允许」，具体某页还要再单独允许（见 netSite）。
     */
    public static boolean netGlobal(Context c) {
        return sp(c).getBoolean(K_NET, false);
    }

    public static void setNetGlobal(Context c, boolean v) {
        sp(c).edit().putBoolean(K_NET, v).apply();
    }

    /**
     * 某一页是否允许联网。默认关。
     * siteId 的取法：内置页是 asset:&lt;目录&gt;，导入站点是站点 id，单独导入的文件统一记 imported。
     */
    public static boolean netSite(Context c, String siteId) {
        if (siteId == null || siteId.isEmpty()) return false;
        return sp(c).getBoolean(K_NET_SITE + siteId, false);
    }

    public static void setNetSite(Context c, String siteId, boolean v) {
        if (siteId == null || siteId.isEmpty()) return;
        sp(c).edit().putBoolean(K_NET_SITE + siteId, v).apply();
    }

    /* ---------------- 首页分组 ---------------- */

    /** 预置分组：我导入的（用户的东西默认落这儿，可改名不可删）。 */
    public static final String G_MINE = "mine";
    /** 预置分组：示例（7 个内置页，只读，不给改名、不给删）。 */
    public static final String G_SYS = "sys";

    /** 一个分组：id + 显示名。列表里的先后就是首页上显示的先后。 */
    public static final class Grp {
        public final String id;
        public final String name;

        public Grp(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /**
     * 分组列表，按首页显示的顺序：我导入的 → 自定义（按建组先后）→ 示例。
     * 「未分组」不在这里，它排在最后、空了不显示。
     * 存坏了、或者从旧版本升上来缺预置组，都会补齐。
     */
    public static List<Grp> groups(Context c) {
        List<Grp> out = new ArrayList<>();
        String raw = sp(c).getString(K_GROUPS, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    String id = o.optString("id");
                    String name = o.optString("name");
                    if (id.isEmpty()) continue;
                    out.add(new Grp(id, name.isEmpty() ? id : name));
                }
            } catch (Exception ignored) {
            }
        }
        if (findGroup(out, G_MINE) == null) out.add(0, new Grp(G_MINE, "我导入的"));
        if (findGroup(out, G_SYS) == null) out.add(new Grp(G_SYS, "示例"));
        return out;
    }

    public static void saveGroups(Context c, List<Grp> gs) {
        JSONArray arr = new JSONArray();
        for (Grp g : gs) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", g.id);
                o.put("name", g.name);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        sp(c).edit().putString(K_GROUPS, arr.toString()).apply();
    }

    public static Grp findGroup(List<Grp> gs, String id) {
        for (Grp g : gs) if (g.id.equals(id)) return g;
        return null;
    }

    /** 分组名；id 是「未分组」或已经删掉的组就回空串。 */
    public static String groupName(Context c, String id) {
        if (id == null || id.isEmpty()) return "";
        Grp g = findGroup(groups(c), id);
        return g == null ? "" : g.name;
    }

    /** 新建自定义分组。示例永远排最后，所以新组插在它前面。 */
    public static String addGroup(Context c, String name) {
        List<Grp> gs = groups(c);
        String id = "g" + System.currentTimeMillis();
        int at = gs.size();
        for (int i = 0; i < gs.size(); i++) {
            if (G_SYS.equals(gs.get(i).id)) {
                at = i;
                break;
            }
        }
        gs.add(at, new Grp(id, name));
        saveGroups(c, gs);
        return id;
    }

    public static void renameGroup(Context c, String id, String name) {
        if (id == null || id.isEmpty() || G_SYS.equals(id)) return;
        if (name == null || name.trim().isEmpty()) return;
        List<Grp> gs = groups(c);
        List<Grp> next = new ArrayList<>();
        for (Grp g : gs) next.add(g.id.equals(id) ? new Grp(id, name.trim()) : g);
        saveGroups(c, next);
    }

    /**
     * 删掉一个自定义分组。组里的条目不动文件，只是映射失效——
     * groupOf 找不到组就当「未分组」，所以这里不用逐条改。
     */
    public static void removeGroup(Context c, String id) {
        if (id == null || id.isEmpty() || G_SYS.equals(id) || G_MINE.equals(id)) return;
        List<Grp> next = new ArrayList<>();
        for (Grp g : groups(c)) if (!g.id.equals(id)) next.add(g);
        saveGroups(c, next);
    }

    /** 条目默认在哪一组：内置页进「示例」，自己导入的进「我导入的」。 */
    public static String defaultGroup(String key) {
        return key != null && key.startsWith("asset:") ? G_SYS : G_MINE;
    }

    /** 条目实际在哪个组。没记过按默认；记了但组已经删了就回「未分组」（空串）。 */
    public static String groupOf(Context c, String key) {
        if (key == null || key.isEmpty()) return "";
        String v = sp(c).getString(K_GROUP_OF + key, null);
        if (v == null) return defaultGroup(key);
        if (v.isEmpty()) return "";
        return findGroup(groups(c), v) == null ? "" : v;
    }

    public static void setGroupOf(Context c, String key, String groupId) {
        if (key == null || key.isEmpty()) return;
        sp(c).edit().putString(K_GROUP_OF + key, groupId == null ? "" : groupId).apply();
    }

    /* ---------------- 隐藏 ---------------- */

    /** 被隐藏的条目 key。隐藏只动列表，不动文件。 */
    public static Set<String> hiddenKeys(Context c) {
        Set<String> out = new LinkedHashSet<>();
        String raw = sp(c).getString(K_HIDDEN, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String k = arr.optString(i);
                if (k != null && !k.isEmpty()) out.add(k);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void setHidden(Context c, String key, boolean v) {
        if (key == null || key.isEmpty()) return;
        Set<String> s = hiddenKeys(c);
        boolean changed = v ? s.add(key) : s.remove(key);
        if (!changed) return;
        JSONArray arr = new JSONArray();
        for (String k : s) arr.put(k);
        sp(c).edit().putString(K_HIDDEN, arr.toString()).apply();
    }

    public static int hiddenCount(Context c) {
        return hiddenKeys(c).size();
    }

    /* ---------------- 分组折叠 ---------------- */

    /** 记着「哪几个组收起来了」。未分组用空串当 id。 */
    private static Set<String> collapsedSet(Context c) {
        Set<String> out = new LinkedHashSet<>();
        String raw = sp(c).getString(K_COLLAPSED, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String k = arr.optString(i);
                if (k != null) out.add(k);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static boolean groupCollapsed(Context c, String groupId) {
        return collapsedSet(c).contains(groupId == null ? "" : groupId);
    }

    public static void setGroupCollapsed(Context c, String groupId, boolean v) {
        String id = groupId == null ? "" : groupId;
        Set<String> s = collapsedSet(c);
        boolean changed = v ? s.add(id) : s.remove(id);
        if (!changed) return;
        JSONArray arr = new JSONArray();
        for (String k : s) arr.put(k);
        sp(c).edit().putString(K_COLLAPSED, arr.toString()).apply();
    }

    /* ---------------- 分组图标 ---------------- */

    /**
     * 分组卡片上的图标。默认不显示任何图标（回空串），只有用户主动选过才有——
     * 例外是「示例」组，内置默认 📚，用户也可以换成别的、或者去掉。
     * 存的是 emoji 文本，不是资源，所以不用跟着包体积走。
     */
    public static String groupIcon(Context c, String id) {
        String gid = id == null ? "" : id;
        try {
            JSONObject o = new JSONObject(sp(c).getString(K_ICONS, "{}"));
            String v = o.optString(gid, null);
            if (v != null) return v;   // 用户明确设过（包括设成空串 = 去掉图标）
        } catch (Exception ignored) {
        }
        return G_SYS.equals(gid) ? "📚" : "";
    }

    /** 设分组图标；传空串表示「去掉图标」。示例组的默认值也能被这里的记录覆盖。 */
    public static void setGroupIcon(Context c, String id, String glyph) {
        String gid = id == null ? "" : id;
        try {
            JSONObject o = new JSONObject(sp(c).getString(K_ICONS, "{}"));
            o.put(gid, glyph == null ? "" : glyph.trim());
            sp(c).edit().putString(K_ICONS, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /* ---------------- 最近打开 ---------------- */

    /** 一条「最近打开」记录：打开的是哪一页、什么时候打开的。 */
    public static final class Recent {
        public final String key;   // 条目身份，和 Item.key 一致
        public final String name;  // 显示名
        public final String path;  // 交给阅读页的路径
        public final long time;

        public Recent(String key, String name, String path, long time) {
            this.key = key;
            this.name = name;
            this.path = path;
            this.time = time;
        }
    }

    /** 最近打开的页面，最新的在前；最多 {@link #RECENT_MAX} 条。 */
    public static List<Recent> recent(Context c) {
        List<Recent> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(c).getString(K_RECENT, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String path = o.optString("path");
                if (path.isEmpty()) continue;
                out.add(new Recent(o.optString("key"), o.optString("name"), path, o.optLong("time")));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /**
     * 记一次「打开」：同一个页面只留一条，时间刷新后挪到最前，最多留 {@link #RECENT_MAX} 条。
     * 只改首页怎么排，不动文件。
     */
    public static void recentAdd(Context c, String key, String name, String path) {
        if (path == null || path.isEmpty()) return;
        String k = key == null || key.isEmpty() ? path : key;
        List<Recent> next = new ArrayList<>();
        next.add(new Recent(k, name == null ? "" : name, path, System.currentTimeMillis()));
        for (Recent r : recent(c)) {
            if (r.key.equals(k)) continue;
            next.add(r);
        }
        while (next.size() > RECENT_MAX) next.remove(next.size() - 1);
        JSONArray arr = new JSONArray();
        for (Recent r : next) {
            JSONObject o = new JSONObject();
            try {
                o.put("key", r.key);
                o.put("name", r.name);
                o.put("path", r.path);
                o.put("time", r.time);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        sp(c).edit().putString(K_RECENT, arr.toString()).apply();
    }

    /** 首页最多显示几条「最近打开」 */
    public static final int RECENT_MAX = 5;

    /* ---------------- 置顶与排序 ---------------- */

    /**
     * 置顶表：最新的置顶排最前（所以「后置顶的靠前」）。
     * 分组和条目各用一张，值分别是分组 id / 条目 key。
     */
    private static List<String> pinList(Context c, String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp(c).getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (!v.isEmpty()) out.add(v);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void savePinList(Context c, String key, List<String> list) {
        JSONArray arr = new JSONArray();
        for (String v : list) arr.put(v);
        sp(c).edit().putString(key, arr.toString()).apply();
    }

    public static List<String> groupPins(Context c) {
        return pinList(c, K_GROUP_PINS);
    }

    public static List<String> itemPins(Context c) {
        return pinList(c, K_ITEM_PINS);
    }

    public static boolean isGroupPinned(Context c, String id) {
        return id != null && groupPins(c).contains(id);
    }

    public static boolean isItemPinned(Context c, String key) {
        return key != null && itemPins(c).contains(key);
    }

    /** 置顶：先摘掉旧的再插到最前，重复置顶不会出现两条。 */
    public static void pinGroup(Context c, String id) {
        if (id == null || id.isEmpty() || G_SYS.equals(id)) return;
        List<String> list = groupPins(c);
        list.remove(id);
        list.add(0, id);
        savePinList(c, K_GROUP_PINS, list);
    }

    public static void unpinGroup(Context c, String id) {
        if (id == null) return;
        List<String> list = groupPins(c);
        if (list.remove(id)) savePinList(c, K_GROUP_PINS, list);
    }

    public static void pinItem(Context c, String key) {
        if (key == null || key.isEmpty()) return;
        List<String> list = itemPins(c);
        list.remove(key);
        list.add(0, key);
        savePinList(c, K_ITEM_PINS, list);
    }

    public static void unpinItem(Context c, String key) {
        if (key == null) return;
        List<String> list = itemPins(c);
        if (list.remove(key)) savePinList(c, K_ITEM_PINS, list);
    }

    /** 排序方式：custom（自定义，默认）/ name（按名称）/ recent（按最近打开）。 */
    public static String sortHome(Context c) {
        String v = sp(c).getString(K_SORT_HOME, "custom");
        return "name".equals(v) || "recent".equals(v) ? v : "custom";
    }

    public static void setSortHome(Context c, String v) {
        sp(c).edit().putString(K_SORT_HOME, v == null ? "custom" : v).apply();
    }

    public static String sortGroup(Context c) {
        String v = sp(c).getString(K_SORT_GROUP, "custom");
        return "name".equals(v) || "recent".equals(v) ? v : "custom";
    }

    public static void setSortGroup(Context c, String v) {
        sp(c).edit().putString(K_SORT_GROUP, v == null ? "custom" : v).apply();
    }

    /** 某个页面的最近打开时间，没记录过就是 0；排序「按最近打开」用它。 */
    public static long recentTime(Context c, String path) {
        for (Recent r : recent(c)) {
            if (r.path.equals(path)) return r.time;
        }
        return 0L;
    }

    public static boolean dev(Context c) {
        return sp(c).getBoolean(K_DEV, false);
    }

    public static void setDev(Context c, boolean v) {
        sp(c).edit().putBoolean(K_DEV, v).apply();
    }

    public static String fs(Context c) {
        return sp(c).getString(K_FS, "md");
    }

    public static void setFs(Context c, String v) {
        sp(c).edit().putString(K_FS, v).apply();
    }

    public static float fsScale(Context c) {
        String v = fs(c);
        if ("lg".equals(v)) return 1.12f;
        if ("xl".equals(v)) return 1.25f;
        return 1f;
    }

    public static void clear(Context c) {
        sp(c).edit().clear().apply();
    }
}
