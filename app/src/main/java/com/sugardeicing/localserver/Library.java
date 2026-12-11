package com.sugardeicing.localserver;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 首页条目的唯一来源：内置 7 篇 + 导入的站点 + 单独导入的文件。
 * 首页列表、分组、隐藏、「恢复隐藏的页面」、桌面快捷方式都从这里拿，
 * 保证同一条东西在各处的身份（Item.key）是同一个。
 */
public final class Library {

    private Library() {
    }

    /** 内置 7 篇：5 份说明 + 联网示例 + 给 Agent 的网页能力说明。装在包里，删不掉，只能隐藏。 */
    public static List<Item> builtin() {
        List<Item> l = new ArrayList<>();
        l.add(Item.site("asset:guide", "使用说明", "index.html", 1, 0));
        l.add(Item.site("asset:rules-import", "导入守则", "index.html", 1, 0));
        l.add(Item.site("asset:rules-use", "使用守则", "index.html", 1, 0));
        l.add(Item.site("asset:faq", "常见问题", "index.html", 1, 0));
        l.add(Item.site("asset:troubleshoot", "排错清单", "index.html", 1, 0));
        l.add(Item.site("asset:net-demo", "联网示例", "index.html", 1, 0));
        l.add(Item.site("asset:agent-guide", "给 Agent 的网页说明", "index.html", 1, 0));
        return l;
    }

    /** 全部条目，顺序：内置 → 导入的站点 → 单独导入的文件。都在本机读，不联网。 */
    public static List<Item> all(Context c) {
        List<Item> l = new ArrayList<>(builtin());
        try {
            JSONArray sites = new JSONArray(FileStore.listSites(c));
            for (int i = 0; i < sites.length(); i++) {
                JSONObject o = sites.getJSONObject(i);
                l.add(Item.site(o.optString("id"), o.optString("name"), o.optString("index"),
                        o.optInt("pages"), o.optLong("size")));
            }
        } catch (Exception e) {
            Logger.log("读站点失败：" + e);
        }
        try {
            JSONArray arr = new JSONArray(FileStore.listImported(c));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                l.add(Item.file(o.optString("name"), o.optString("url"),
                        o.optLong("size"), o.optLong("time")));
            }
        } catch (Exception e) {
            Logger.log("读文件失败：" + e);
        }
        return l;
    }

    /** 按 key 找显示名。找不到（比如站点已经被删了）就回 key 本身，别让界面出现空行。 */
    public static String nameOf(Context c, String key) {
        if (key == null || key.isEmpty()) return "";
        for (Item it : all(c)) {
            if (key.equals(it.key)) return it.name;
        }
        return key;
    }

    /**
     * 内置页的别名。搜「教程」「说明书」「帮助」这类词时，
     * 靠它们把对应的说明页也带出来（名字本身没那么长）。
     */
    public static String keywords(String key) {
        if (key == null) return "";
        switch (key) {
            case "asset:guide":
                return "说明书 教程 帮助 指南";
            case "asset:rules-import":
                return "导入 教程";
            case "asset:rules-use":
                return "使用 教程";
            case "asset:faq":
                return "问题 帮助";
            case "asset:troubleshoot":
                return "排错 故障 帮助";
            case "asset:net-demo":
                return "联网 示例 教程";
            case "asset:agent-guide":
                return "Agent AI 智能体 网页 能力 说明 教程 联网 跳页面";
            default:
                return "";
        }
    }

    /** 名字或别名里含这个词就命中：不分大小写、按子串匹配。 */
    public static boolean matches(Item it, String q) {
        if (q == null || q.isEmpty()) return true;
        String s = q.toLowerCase(java.util.Locale.ROOT);
        if (it.name != null && it.name.toLowerCase(java.util.Locale.ROOT).contains(s)) return true;
        String kw = keywords(it.key);
        return !kw.isEmpty() && kw.toLowerCase(java.util.Locale.ROOT).contains(s);
    }
}