package com.sugardeicing.localserver;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/** 首页列表：分组标题 + 站点 / 文件行，全部用系统自带控件画 */
public class RowAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface OnClick {
        void onSite(Item item);

        void onFile(Item item);

        /** 点组标题：收起 / 展开这一组 */
        void onHeader(Item item);

        /** 组标题右边的「…」 */
        void onHeaderMore(Item item);

        /** 长按一条：弹出放到桌面 / 移动分组 / 隐藏或移除 */
        void onItemLong(Item item);
    }

    private final List<Item> items;
    private final OnClick onClick;
    /** 已经在桌面上的快捷方式 id。拿不到系统固定列表时是空集，就不显示「⤴」。 */
    private Set<String> pinnedIds = Collections.emptySet();

    public RowAdapter(List<Item> items, OnClick onClick) {
        this.items = items;
        this.onClick = onClick;
    }

    public void setPinned(Set<String> ids) {
        this.pinnedIds = ids == null ? Collections.emptySet() : ids;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return items.get(position).type;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == Item.TYPE_HEADER) {
            return new HeaderHolder(inf.inflate(R.layout.item_header, parent, false));
        }
        return new RowHolder(inf.inflate(R.layout.item_row, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Item it = items.get(position);
        if (holder instanceof HeaderHolder) {
            HeaderHolder h = (HeaderHolder) holder;
            Context ctx = h.itemView.getContext();
            h.title.setTextColor(Prefs.fg(ctx));
            h.count.setTextColor(Prefs.muted(ctx));
            // 收起来的组前面给个「▸」，展开的给「▾」，点标题切换；搜索结果的小标题是纯标题，不带箭头
            h.title.setText(it.plain ? it.name : (it.collapsed ? "▸ " : "▾ ") + it.name);
            h.count.setText(it.count);
            h.count.setVisibility(it.count == null || it.count.isEmpty() ? View.GONE : View.VISIBLE);
            // 「未分组」不给菜单：它没有名字可改、也没有整个组可以隐藏；搜索结果的分组行同样不给
            boolean menu = !it.plain && it.groupId != null && !it.groupId.isEmpty();
            if (h.more != null) {
                h.more.setTextColor(Prefs.muted(ctx));
                h.more.setVisibility(menu ? View.VISIBLE : View.GONE);
                h.more.setOnClickListener(menu ? v -> onClick.onHeaderMore(it) : null);
            }
            // 「…」自己有点击监听，会先把点击吃掉，所以点「…」不会连带折叠
            h.itemView.setOnClickListener(v -> onClick.onHeader(it));
            return;
        }
        RowHolder h = (RowHolder) holder;
        Context ctx = h.itemView.getContext();
        h.name.setTextColor(Prefs.fg(ctx));
        h.meta.setTextColor(Prefs.muted(ctx));
        if (h.go != null) h.go.setTextColor(Prefs.muted(ctx));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Prefs.card(ctx));
        bg.setCornerRadius(Ui.dp((android.app.Activity) ctx, 14));
        h.itemView.setBackground(bg);
        h.name.setTextSize(15 * Prefs.fsScale(ctx));
        h.meta.setTextSize(12.5f * Prefs.fsScale(ctx));
        h.name.setText(it.name);
        h.meta.setText(it.meta);
        // 站点给一条橙色竖条，文件不给，一眼分得清
        h.bar.setVisibility(it.type == Item.TYPE_SITE ? View.VISIBLE : View.GONE);
        // 置顶的条目：行尾一个小 📌，排在「⤴」前面（12sp，不吃宽度）
        if (h.pinmark != null) {
            h.pinmark.setVisibility(Prefs.isItemPinned(ctx, it.key) ? View.VISIBLE : View.GONE);
        }
        // 已经在桌面上的，右侧给个小「⤴」；不影响点按
        if (h.pinned != null) {
            boolean on = pinnedIds.contains(it.shortcutId());
            h.pinned.setVisibility(on ? View.VISIBLE : View.GONE);
        }
        h.itemView.setOnClickListener(v -> {
            if (it.type == Item.TYPE_SITE) onClick.onSite(it);
            else onClick.onFile(it);
        });
        h.itemView.setOnLongClickListener(v -> {
            onClick.onItemLong(it);
            return true;
        });
    }

    static class HeaderHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView count;
        final TextView more;

        HeaderHolder(View v) {
            super(v);
            title = v.findViewById(R.id.headTitle);
            count = v.findViewById(R.id.headCount);
            more = v.findViewById(R.id.headMore);
        }
    }

    static class RowHolder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final TextView go;
        final TextView pinned;
        final TextView pinmark;
        final View bar;

        RowHolder(View v) {
            super(v);
            name = v.findViewById(R.id.name);
            meta = v.findViewById(R.id.meta);
            bar = v.findViewById(R.id.bar);
            go = v.findViewById(R.id.go);
            pinned = v.findViewById(R.id.pinned);
            pinmark = v.findViewById(R.id.pinmark);
        }
    }
}