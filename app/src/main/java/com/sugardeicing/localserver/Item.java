package com.sugardeicing.localserver;

import java.util.List;

/** 首页列表里的一行：分组标题、站点、单独导入的文件 */
public class Item {

    public static final int TYPE_HEADER = 0;
    public static final int TYPE_SITE = 1;
    public static final int TYPE_FILE = 2;

    public final int type;
    public String name = "";
    public String meta = "";
    public String count = "";
    public String siteId = "";
    public String index = "";
    public String url = "";
    /**
     * 条目身份，分组、隐藏、桌面快捷方式都按它记：
     * 内置页是 asset:&lt;目录&gt;，导入站点是站点 id，单个文件是它的 url。
     */
    public String key = "";
    /** 这一行属于哪个分组（只有标题行用）；null 表示不显示「…」，空串表示「未分组」。 */
    public String groupId = null;
    /** 标题行专用：这一组现在收起来了（条目都不显示）。 */
    public boolean collapsed = false;
    /**
     * 标题行专用：搜索结果的「分组」「条目」小标题、以及命中的分组行——
     * 它们不是可折叠的分组标题，所以不画 ▾/▸，也不给右边的「…」。
     */
    public boolean plain = false;

    private Item(int type) {
        this.type = type;
    }

    public static Item header(String title) {
        Item it = new Item(TYPE_HEADER);
        it.name = title;
        return it;
    }

    public static Item site(String id, String name, String index, int pages, long size) {
        Item it = new Item(TYPE_SITE);
        it.siteId = id;
        it.key = id;
        it.name = name;
        it.index = index == null ? "" : index;
        StringBuilder sb = new StringBuilder();
        sb.append(it.index.isEmpty() ? "没有首页" : it.index);
        sb.append(" · ").append(pages).append(" 个页面");
        if (size > 0) sb.append(" · ").append(Format.size(size));
        it.meta = sb.toString();
        return it;
    }

    public static Item file(String name, String url, long size, long time) {
        Item it = new Item(TYPE_FILE);
        it.name = name;
        it.url = url;
        it.key = url;
        it.meta = Format.size(size) + " · " + Format.when(time);
        return it;
    }

    /** 打开这一行要交给阅读页的路径（快捷方式存的就是这个）。 */
    public String path() {
        if (type == TYPE_FILE) return url;
        if (siteId != null && siteId.startsWith("asset:")) {
            String dir = siteId.substring("asset:".length());
            return "asset/builtin/" + dir + "/" + (index == null || index.isEmpty() ? "index.html" : index);
        }
        String idx = index == null ? "" : index;
        return "site/" + siteId + "/" + (idx.isEmpty() ? "index.html" : idx);
    }

    /** 内置页（删不掉，只能隐藏） */
    public boolean builtin() {
        return siteId != null && siteId.startsWith("asset:");
    }

    /** 这一条放到桌面时的快捷方式 id，和 Shortcut 里生成的一致，用来判断桌面图标在不在。 */
    public String shortcutId() {
        return Shortcut.idFor(path());
    }

    /** 保留给旧调用方的兼容写法；新代码直接用 Library.all() 拿带身份和分组的列表。 */
    public static java.util.List<Item> build(List<Item> sites, List<Item> files) {
        java.util.ArrayList<Item> all = new java.util.ArrayList<>();
        if (!sites.isEmpty()) {
            Item h = header("站点");
            h.count = sites.size() + " 个";
            all.add(h);
            all.addAll(sites);
        }
        if (!files.isEmpty()) {
            Item h = header("单独导入的文件");
            h.count = files.size() + " 个";
            all.add(h);
            all.addAll(files);
        }
        return all;
    }
}