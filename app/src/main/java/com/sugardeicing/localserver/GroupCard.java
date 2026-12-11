package com.sugardeicing.localserver;

/**
 * 首页第一级的一张分组卡：组名 + 条数 + 最近一条 +（可选的）一个图标。
 * 只是给列表用的轻量对象，真正的数据还在 Prefs / Library 里。
 */
public class GroupCard {

    public final String id;     // 分组 id；未分组是空串
    public final String name;
    public final int count;
    /** 卡片图标：默认空串（不显示），示例组默认 📚，用户可以在分组菜单里换成别的 emoji。 */
    public final String icon;
    /** 这一组里最后一条的名字，卡片上显示「最近：…」；组是空的时候为空串。 */
    public final String recent;
    /** 是不是内置的「示例」组：排第一、不能隐藏、不能改名、不能移走。 */
    public final boolean sys;
    /** 这一组被用户置顶了：卡片上画一个小 📌（置顶本身在 Prefs 里）。 */
    public final boolean pinned;

    public GroupCard(String id, String name, int count, String icon, String recent, boolean sys) {
        this(id, name, count, icon, recent, sys, false);
    }

    public GroupCard(String id, String name, int count, String icon, String recent,
                     boolean sys, boolean pinned) {
        this.id = id;
        this.name = name;
        this.count = count;
        this.icon = icon == null ? "" : icon;
        this.recent = recent == null ? "" : recent;
        this.sys = sys;
        this.pinned = pinned;
    }
}