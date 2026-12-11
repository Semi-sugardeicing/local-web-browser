package com.sugardeicing.localserver;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** 首页第一级：一屏 2 列的分组卡片（纯色底 + 组名 + 条数 + 最近一条，图标可选）。 */
public class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.CardHolder> {

    public interface OnClick {
        void onGroup(GroupCard card);

        void onGroupLong(GroupCard card);

        /** 点卡片右下角的「⋯」：和长按同一份菜单 */
        void onGroupMore(GroupCard card);
    }

    private final List<GroupCard> cards;
    private final OnClick onClick;
    /** 每种底一个颜色，按组 id 稳定分配 */
    private static final int[] TINTS = {
            0xFFFF6A3D, 0xFF3B82F6, 0xFF22A06B, 0xFF8B5CF6, 0xFF3F4650, 0xFFE0556B
    };

    public GroupAdapter(List<GroupCard> cards, OnClick onClick) {
        this.cards = cards;
        this.onClick = onClick;
    }

    @NonNull
    @Override
    public CardHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new CardHolder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_group_card, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull CardHolder h, int position) {
        GroupCard c = cards.get(position);
        android.app.Activity act = (android.app.Activity) h.itemView.getContext();

        h.name.setText(c.name);
        // 示例组多带一句「内置」：用户一眼知道这组删不掉、改不了名
        h.count.setText(c.sys ? (c.count + " 个 · 内置") : (c.count + " 个页面"));
        h.recent.setText(c.recent.isEmpty() ? "" : "最近：" + c.recent);
        h.recent.setVisibility(c.recent.isEmpty() ? View.GONE : View.VISIBLE);

        // 置顶的组：名字后面一个小 📌（不压组名，名字自己会 ellipsize）
        if (h.pin != null) h.pin.setVisibility(c.pinned ? View.VISIBLE : View.GONE);

        // 示例组前面挂一个「只读」小标：圆角浅底，10.5sp
        if (h.badge != null) {
            if (c.sys) {
                h.badge.setVisibility(View.VISIBLE);
                h.badge.setBackground(Ui.round(act, 0x33FFFFFF, 6));
                int ph = Ui.dp(act, 5), pv = Ui.dp(act, 1);
                h.badge.setPadding(ph, pv, ph, pv);
            } else {
                h.badge.setVisibility(View.GONE);
            }
        }

        // 「⋯」= 以前的长按菜单；44dp 可点区域，长按卡片也还能用
        if (h.more != null) h.more.setOnClickListener(v -> onClick.onGroupMore(c));

        // 图标默认不显示；用户选过 emoji（或示例组的 📚）才有
        if (c.icon.isEmpty()) {
            h.icon.setVisibility(View.GONE);
        } else {
            h.icon.setVisibility(View.VISIBLE);
            h.icon.setText(c.icon);
        }

        int tint = TINTS[Math.abs((c.id == null ? "" : c.id).hashCode()) % TINTS.length];
        // 示例组是固定第一张，底色淡一档、加一圈浅描边，跟别的卡区分开
        int base = c.sys ? lighten(tint, 0.22f) : tint;
        android.graphics.drawable.GradientDrawable bg = Ui.round(act, base, 16);
        if (c.sys) bg.setStroke(Ui.dp(act, 1), 0x66FFFFFF);
        h.itemView.setBackground(bg);

        h.name.setTextColor(0xFFFFFFFF);
        h.count.setTextColor(c.sys ? 0xD9FFFFFF : 0xCCFFFFFF);
        h.recent.setTextColor(c.sys ? 0xCCFFFFFF : 0x99FFFFFF);

        h.itemView.setOnClickListener(v -> onClick.onGroup(c));
        h.itemView.setOnLongClickListener(v -> {
            onClick.onGroupLong(c);
            return true;
        });
    }

    /** 往白色混一点，得到「淡一档」的底色。 */
    private static int lighten(int color, float amount) {
        int r = (int) (((color >> 16) & 0xFF) + (255 - ((color >> 16) & 0xFF)) * amount);
        int g = (int) (((color >> 8) & 0xFF) + (255 - ((color >> 8) & 0xFF)) * amount);
        int b = (int) ((color & 0xFF) + (255 - (color & 0xFF)) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    @Override
    public int getItemCount() {
        return cards.size();
    }

    static class CardHolder extends RecyclerView.ViewHolder {
        final TextView icon;
        final TextView name;
        final TextView count;
        final TextView recent;
        final TextView pin;
        final TextView badge;
        final TextView more;

        CardHolder(View v) {
            super(v);
            icon = v.findViewById(R.id.gIcon);
            name = v.findViewById(R.id.gName);
            count = v.findViewById(R.id.gCount);
            recent = v.findViewById(R.id.gRecent);
            pin = v.findViewById(R.id.gPin);
            badge = v.findViewById(R.id.gBadge);
            more = v.findViewById(R.id.gMore);
        }
    }
}