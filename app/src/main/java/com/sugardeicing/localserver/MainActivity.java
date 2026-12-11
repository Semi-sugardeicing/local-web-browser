package com.sugardeicing.localserver;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * 首页：全部用系统自带控件画，不经过浏览器内核。
 * 只有点进某个网页时，才交给 ReaderActivity 的 WebView 去渲染。
 * <p>
 * 结构是两级的，同一个 Activity 里换模式，不新开页面：
 * 一级 = 分组卡片（一屏 2 列）；二级 = 组里的条目；搜索框一输入就切到平铺结果。
 * 分组、隐藏都只动这里的排列，不碰文件。
 */
public class MainActivity extends Activity implements RowAdapter.OnClick {

    private static final int REQ_FILE = 1001;
    private static final int REQ_TREE = 1002;

    /** 一级：分组卡片 */
    private static final int MODE_GRID = 0;
    /** 二级：组里的条目 */
    private static final int MODE_LIST = 1;
    /** 搜索结果：所有命中的条目平铺 */
    private static final int MODE_SEARCH = 2;

    private int mode = MODE_GRID;
    /** 二级时正在看的组；一级/搜索时是空串 */
    private String groupId = "";
    /** 搜索词（空串表示没在搜） */
    private String query = "";

    /** 所有没被隐藏的条目，卡片和列表都从这里筛 */
    private List<Item> visible = new ArrayList<>();
    /** 分组顺序 + 名字 */
    private List<Prefs.Grp> groups = new ArrayList<>();
    /** 当前显示的行（二级 / 搜索结果） */
    private final List<Item> rows = new ArrayList<>();
    /** 一级的卡片 */
    private final List<GroupCard> cards = new ArrayList<>();
    private int hiddenTotal = 0;

    private RecyclerView listView;
    private GridLayoutManager gridLm;
    private LinearLayoutManager linearLm;
    private RowAdapter rowAdapter;
    private GroupAdapter gridAdapter;
    private ItemTouchHelper touchHelper;
    private EditText search;
    private TextView head;
    private TextView sub;
    private View bottomBar;
    /** 首页最上面那一排「最近打开」 */
    private View recentBar;
    private LinearLayout recentRow;
    private TextView emptyHint;
    private TextView btnClear;
    /** 卡片页 / 组内页右上角的「排序」 */
    private TextView btnSort;
    private boolean busy = false;
    /** 当前摊开的底部弹层；换一个先收掉上一个，别叠罗汉 */
    private Dialog sheet;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 先装崩溃钩子，再干别的：万一哪里出错，日志里至少有一条
        installCrashHook();
        Logger.init(this);
        try {
            FileStore.ensureDirs(this);
        } catch (Throwable t) {
            Logger.log("建目录失败：" + t);
        }
        setContentView(R.layout.activity_main);
        Ui.statusBar(this);
        Ui.fit(this, findViewById(R.id.root));
        applyTheme();
        Ui.navBar(this);

        listView = findViewById(R.id.list);
        head = findViewById(R.id.head);
        sub = findViewById(R.id.sub);
        search = findViewById(R.id.search);
        bottomBar = findViewById(R.id.bottomBar);
        recentBar = findViewById(R.id.recentBar);
        recentRow = findViewById(R.id.recentRow);
        btnSort = findViewById(R.id.btnSort);
        emptyHint = findViewById(R.id.emptyHint);
        btnClear = findViewById(R.id.btnClear);

        gridLm = new GridLayoutManager(this, 2);
        linearLm = new LinearLayoutManager(this);
        rowAdapter = new RowAdapter(rows, this);
        gridAdapter = new GroupAdapter(cards, new GroupAdapter.OnClick() {
            @Override
            public void onGroup(GroupCard card) {
                openGroup(card);
            }

            @Override
            public void onGroupLong(GroupCard card) {
                showGroupMenu(card);
            }

            @Override
            public void onGroupMore(GroupCard card) {
                // 卡片右下角的「⋯」：和长按开的是同一份菜单
                showGroupMenu(card);
            }
        });

        // 一个滑动助手全局复用：只在二级列表挂上，卡片页和搜索结果不挂
        touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder a,
                                  @NonNull RecyclerView.ViewHolder b) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int dir) {
                int pos = vh.getAdapterPosition();
                if (pos < 0 || pos >= rows.size()) {
                    rowAdapter.notifyDataSetChanged();
                    return;
                }
                Item it = rows.get(pos);
                // 先把这一行弹回原位再问：滑出去只是「想藏」，确认了才算数
                rowAdapter.notifyItemChanged(pos);
                Ui.confirm(MainActivity.this, "隐藏这一条？",
                        "「" + it.name + "」会从首页收起来。\n\n"
                                + "只在本 App 里藏起来，不动文件；要找回走 设置 → 恢复隐藏的页面。",
                        "隐藏", () -> {
                            Prefs.setHidden(MainActivity.this, it.key, true);
                            toast("已隐藏，可在设置 → 恢复隐藏的页面里找回");
                            refresh();
                        }).show();
            }
        });

        if (btnClear != null) {
            btnClear.setOnClickListener(v -> {
                if (search == null) return;
                search.setText("");
                search.requestFocus();
            });
        }
        if (search != null) {
            search.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(Editable e) {
                    String q = e == null ? "" : e.toString().trim();
                    if (q.equals(query)) return;  // 自己 setText 引起的不重来
                    query = q;
                    if (btnClear != null) btnClear.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                    if (q.isEmpty()) {
                        if (mode == MODE_SEARCH) showGrid();
                        else apply();
                    } else if (!groupId.isEmpty()) {
                        // 组内搜索：只筛这一组，不跳去总搜索
                        mode = MODE_LIST;
                        apply();
                    } else {
                        mode = MODE_SEARCH;
                        apply();
                    }
                }
            });
        }

        View btnAdd = findViewById(R.id.btnAdd);
        if (btnAdd != null) btnAdd.setOnClickListener(v -> showAddDialog());
        View btnGroup = findViewById(R.id.btnGroup);
        if (btnGroup != null) btnGroup.setOnClickListener(v -> showGroupsSheet());
        if (btnSort != null) btnSort.setOnClickListener(v -> showSortMenu());
        View gear = findViewById(R.id.btnSettings);
        if (gear != null) {
            gear.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        }

        Logger.log("启动 · " + getString(R.string.app_name));
        showGrid();
        refresh();
        handleExternalIntent(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyTheme();
        Ui.statusBar(this); // 含 navBar：主题切换后回首页时状态栏也要跟着刷新，否则停在旧颜色
        refresh();
    }

    @Override
    public void onBackPressed() {
        // 二级或搜索结果里，返回键先回卡片页；已经在卡片页就交给系统
        if (mode != MODE_GRID) {
            showGrid();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleExternalIntent(intent);
    }

    /**
     * 外部进来的意图：
     * 1) 桌面快捷方式：localweb://open?path=…&name=… 直接开那一页；
     * 2) 别的 App 用「本地网页浏览器打开」给的 content:// 收进来。
     */
    private void handleExternalIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri uri = intent.getData();
        if ("localweb".equals(uri.getScheme()) && "open".equals(uri.getHost())) {
            String path = uri.getQueryParameter("path");
            String name = uri.getQueryParameter("name");
            if (path == null || path.isEmpty()) {
                toast("这个桌面图标没有指向任何页面");
                return;
            }
            startActivity(ReaderActivity.intent(this, path, name == null ? "" : name));
            return;
        }
        if (!"content".equals(uri.getScheme())) return;
        importOne(uri);
    }

    /* ---------------- 主题 ---------------- */

    private void applyTheme() {
        int fg = Prefs.fg(this);
        int muted = Prefs.muted(this);
        View root = findViewById(R.id.root);
        if (root != null) root.setBackgroundColor(Prefs.bg(this));
        if (head != null) head.setTextColor(fg);
        if (sub != null) sub.setTextColor(muted);
        View gear = findViewById(R.id.btnSettings);
        if (gear != null) ((TextView) gear).setTextColor(fg);
        if (search != null) {
            search.setBackground(Ui.round(this, Prefs.card2(this), 12));
            search.setTextColor(fg);
            search.setHintTextColor(muted);
        }
        if (btnClear != null) btnClear.setTextColor(muted);
        TextView add = findViewById(R.id.btnAdd);
        if (add != null) {
            // 底栏按钮必须按当前主题画：@drawable/bg_btn 里的 @color/ink 是写死的暗色版浅色值，
            // 亮色/暗色切换时只会它不变，这里强制覆盖成 Prefs 的主按钮配色。
            int fill = Prefs.isDark(this) ? 0xFFEDEEF0 : 0xFF17181C;
            int text = Prefs.isDark(this) ? 0xFF141519 : 0xFFF1F2F4;
            add.setBackground(Ui.round(this, fill, 14));
            add.setTextColor(text);
        }
        // 底栏那条：applyTheme 里只顾着给按钮上色，底栏底色一直沿用 XML 的透明，
        // 暗色下露出的是内层背景。这里显式压一层当前主题色，保证底栏不会泛白。
        View bottom = findViewById(R.id.bottomBar);
        if (bottom != null) bottom.setBackgroundColor(Prefs.bg(this));
        // 「分组」是次按钮：描边，不抢「添加文件」的位置
        TextView group = findViewById(R.id.btnGroup);
        if (group != null) {
            GradientDrawable d = Ui.round(this, 0x00000000, 14);
            d.setStroke(Math.max(1, Ui.dp(this, 0.8f)), Prefs.line(this));
            group.setBackground(d);
            group.setTextColor(fg);
        }
    }

    /* ---------------- 数据 ---------------- */

    /** 在后台把「内置 + 站点 + 文件」和分组读出来，再按当前模式摆界面。 */
    private void refresh() {
        new Thread(() -> {
            final List<Item> all = Library.all(this);
            final Set<String> hidden = Prefs.hiddenKeys(this);
            final List<Prefs.Grp> gs = Prefs.groups(this);
            final List<Item> vis = new ArrayList<>();
            for (Item it : all) {
                if (hidden.contains(it.key)) continue;
                // 分组关系存在 Prefs 里，这里补到条目上，界面只认 it.groupId
                it.groupId = Prefs.groupOf(this, it.key);
                vis.add(it);
            }
            final int hid = all.size() - vis.size();
            runOnUiThread(() -> {
                visible = vis;
                groups = gs;
                hiddenTotal = hid;
                apply();
            });
        }).start();
    }

    /** 按当前模式重摆内容：卡片、组内条目、还是搜索结果。 */
    private void apply() {
        if (cards == null || rows == null) return;
        if (mode == MODE_GRID) {
            buildCards();
        } else {
            buildRows();
        }
        updateAdapters();
        updateHeadText();
        if (sub != null) sub.setText(subText());
        // 底栏：卡片页和组内页都留（组内也要能「＋ 添加文件」），搜索结果里收起来
        if (bottomBar != null) bottomBar.setVisibility(mode == MODE_SEARCH ? View.GONE : View.VISIBLE);
        // 「分组」只在卡片页有意义；组内页底栏只留「＋ 添加文件」
        View groupBtn = findViewById(R.id.btnGroup);
        if (groupBtn != null) groupBtn.setVisibility(mode == MODE_GRID ? View.VISIBLE : View.GONE);
        // 排序只在卡片页（排分组）和组内页（排条目）有用，搜索时不显示
        if (btnSort != null) btnSort.setVisibility(mode == MODE_SEARCH ? View.GONE : View.VISIBLE);
        renderRecent();
        updateEmpty();
    }

    /**
     * 首页最上面那排「最近打开」：按最近打开时间从新到旧，最多 5 个。
     * 没有记录时整排藏起来（不留空位）；只在卡片页显示，进组/搜索时收起来。
     * 数据在 Prefs.recent，ReaderActivity 每次打开页面时追加。
     */
    private void renderRecent() {
        if (recentBar == null || recentRow == null) return;
        recentRow.removeAllViews();
        if (mode != MODE_GRID) {
            recentBar.setVisibility(View.GONE);
            return;
        }
        List<Prefs.Recent> list = Prefs.recent(this);
        if (list.isEmpty()) {
            recentBar.setVisibility(View.GONE);
            return;
        }
        recentBar.setVisibility(View.VISIBLE);
        for (Prefs.Recent r : list) {
            TextView chip = new TextView(this);
            chip.setText(r.name.isEmpty() ? "未命名" : r.name);
            chip.setTextSize(13);
            chip.setTextColor(Prefs.fg(this));
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setMaxWidth(Ui.dp(this, 160));
            chip.setBackground(Ui.round(this, Prefs.card(this), 12));
            int ph = Ui.dp(this, 12), pv = Ui.dp(this, 8);
            chip.setPadding(ph, pv, ph, pv);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> startActivity(ReaderActivity.intent(this, r.path, r.name)));
            recentRow.addView(chip);
        }
    }

    /**
     * 空态：组内空了、搜不到、首页一条都没有时，在列表下方说一句，别留白屏。
     * 三种模式文案不一样：组内提示回去加，搜索提示换个词，首页提示点按钮。
     */
    private void updateEmpty() {
        if (emptyHint == null) return;
        String t = "";
        if (mode == MODE_LIST) {
            if (rows.isEmpty()) {
                t = query.isEmpty()
                        ? "这一组里没有。回首页加一个，或者搜全部。"
                        : "这一组里没搜到。换个词，或者回首页搜全部。";
            }
        } else if (mode == MODE_SEARCH) {
            if (rows.isEmpty()) t = "没有找到。换个词试试。";
        } else {
            if (cards.isEmpty()) t = "还没有页面。点下面的「＋ 添加文件」，导一个进来。";
        }
        emptyHint.setText(t);
        emptyHint.setVisibility(t.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void buildRows() {
        rows.clear();
        if (mode == MODE_SEARCH) {
            if (query.isEmpty()) return;
            // 搜索结果分两段：分组在前（点进去）、条目在后
            List<GroupCard> hits = new ArrayList<>();
            String q = query.toLowerCase();
            for (Prefs.Grp g : sortedGroups()) {
                if (!g.name.toLowerCase().contains(q)) continue;
                hits.add(new GroupCard(g.id, g.name, countIn(g.id), Prefs.groupIcon(this, g.id),
                        recentIn(g.id), Prefs.G_SYS.equals(g.id)));
            }
            if (!hits.isEmpty()) {
                Item title = Item.header("分组");
                title.plain = true;
                title.count = hits.size() + " 个";
                rows.add(title);
                for (GroupCard c : hits) {
                    Item it = Item.header(c.name);
                    it.plain = true;
                    it.groupId = c.id;
                    it.count = c.count + " 个页面";
                    rows.add(it);
                }
            }
            List<Item> matched = new ArrayList<>();
            for (Item it : visible) {
                if (Library.matches(it, query)) matched.add(it);
            }
            if (!matched.isEmpty()) {
                Item title = Item.header("条目");
                title.plain = true;
                title.count = matched.size() + " 个";
                rows.add(title);
                rows.addAll(ordered(matched, Prefs.sortHome(this)));
            }
        } else {
            // 组内：只搜本组；总搜索在卡片页那一档
            List<Item> in = new ArrayList<>();
            for (Item it : visible) {
                if (!groupId.equals(it.groupId)) continue;
                if (!query.isEmpty() && !Library.matches(it, query)) continue;
                in.add(it);
            }
            rows.addAll(ordered(in, Prefs.sortGroup(this)));
        }
    }

    /**
     * 组内的顺序：置顶的排最前（后置顶的靠前），其余按当前排序方式。
     * custom 保留原顺序，name 按名称（中文按拼音），recent 按这个页面最近一次打开的时间。
     * 置顶在三种排序方式下都保留在最前——用户是手动点名要它靠前的。
     */
    private List<Item> ordered(List<Item> src, String mode) {
        List<Item> head = new ArrayList<>();
        for (String k : Prefs.itemPins(this)) {
            for (Item it : src) {
                if (k.equals(it.key) && !head.contains(it)) head.add(it);
            }
        }
        List<Item> rest = new ArrayList<>(src);
        rest.removeAll(head);
        if ("name".equals(mode)) {
            final java.text.Collator col = java.text.Collator.getInstance(java.util.Locale.CHINA);
            rest.sort((a, b) -> col.compare(a.name, b.name));
        } else if ("recent".equals(mode)) {
            rest.sort((a, b) -> Long.compare(
                    Prefs.recentTime(this, b.path()), Prefs.recentTime(this, a.path())));
        }
        head.addAll(rest);
        return head;
    }

    /** 组内最后一条的名字，卡片上显示「最近：…」用；空组回空串。 */
    private String recentIn(String gid) {
        String last = "";
        for (Item it : visible) {
            if (gid.equals(it.groupId)) last = it.name;
        }
        return last;
    }

    /** 这一组里最近一次打开的毫秒时间，排序「按最近打开」用。 */
    private long groupRecentMs(String gid) {
        long max = 0L;
        for (Item it : visible) {
            if (!gid.equals(it.groupId)) continue;
            max = Math.max(max, Prefs.recentTime(this, it.path()));
        }
        return max;
    }

    /**
     * 卡片页的顺序：示例永远第一 → 置顶组（后置顶的靠前）→ 其余分组 → 未分组最后。
     * 排序方式只改中间那一段：custom 按分组自己的顺序，name 按名称，recent 按组内最近一次打开。
     */
    private List<Prefs.Grp> sortedGroups() {
        List<Prefs.Grp> sys = new ArrayList<>();
        List<Prefs.Grp> pinned = new ArrayList<>();
        List<Prefs.Grp> rest = new ArrayList<>();
        List<String> pins = Prefs.groupPins(this);
        for (Prefs.Grp g : groups) {
            if (Prefs.G_SYS.equals(g.id)) sys.add(g);
            else if (!pins.contains(g.id)) rest.add(g);
        }
        // 置顶组：按置顶表顺序（后置顶的在前）；表里已经没了的组自动跳过
        for (String id : pins) {
            Prefs.Grp g = Prefs.findGroup(groups, id);
            if (g != null && !Prefs.G_SYS.equals(id)) pinned.add(g);
        }
        String mode = Prefs.sortHome(this);
        if ("name".equals(mode)) {
            final java.text.Collator col = java.text.Collator.getInstance(java.util.Locale.CHINA);
            rest.sort((a, b) -> col.compare(a.name, b.name));
        } else if ("recent".equals(mode)) {
            rest.sort((a, b) -> Long.compare(groupRecentMs(b.id), groupRecentMs(a.id)));
        }
        List<Prefs.Grp> out = new ArrayList<>();
        out.addAll(sys);
        out.addAll(pinned);
        out.addAll(rest);
        return out;
    }

    private void buildCards() {
        cards.clear();
        for (Prefs.Grp g : sortedGroups()) {
            int n = countIn(g.id);
            if (n == 0) continue;  // 空组不出卡片
            cards.add(new GroupCard(g.id, g.name, n, Prefs.groupIcon(this, g.id),
                    recentIn(g.id), Prefs.G_SYS.equals(g.id), Prefs.isGroupPinned(this, g.id)));
        }
        int rest = countIn("");
        if (rest > 0) {
            cards.add(new GroupCard("", "未分组", rest, Prefs.groupIcon(this, ""),
                    recentIn(""), false));
        }
    }

    private int countIn(String gid) {
        int n = 0;
        for (Item it : visible) {
            if (gid.equals(it.groupId)) n++;
        }
        return n;
    }

    private void updateAdapters() {
        if (listView == null) return;
        if (mode == MODE_GRID) {
            listView.setLayoutManager(gridLm);
            listView.setAdapter(gridAdapter);
            gridAdapter.notifyDataSetChanged();
            touchHelper.attachToRecyclerView(null);
        } else {
            listView.setLayoutManager(linearLm);
            listView.setAdapter(rowAdapter);
            rowAdapter.notifyDataSetChanged();
            rowAdapter.setPinned(pinnedIds());
            if (Prefs.swipe(this)) touchHelper.attachToRecyclerView(listView);
            else touchHelper.attachToRecyclerView(null);
        }
    }

    private void updateHeadText() {
        if (head == null) return;
        if (mode == MODE_GRID) {
            head.setText("你的网页");
            head.setOnClickListener(null);
        } else if (mode == MODE_SEARCH) {
            head.setText("‹ 搜索结果");
            head.setOnClickListener(v -> showGrid());
        } else {
            head.setText("‹ " + Prefs.groupName(this, groupId));
            head.setOnClickListener(v -> showGrid());
        }
    }

    private String subText() {
        if (mode == MODE_GRID) {
            String s = visible.size() + " 个页面 · " + cards.size() + " 个分组，全在本机";
            if (hiddenTotal > 0) s += "；另有 " + hiddenTotal + " 条已隐藏";
            return s + "。";
        }
        if (mode == MODE_SEARCH) {
            int g = 0, n = 0;
            for (Item it : rows) {
                if (it.type == Item.TYPE_HEADER) {
                    // 命中的分组行：plain 且带 groupId（「分组」「条目」这两个小标题不带）
                    if (it.plain && it.groupId != null && !it.groupId.isEmpty()) g++;
                } else {
                    n++;
                }
            }
            if (g == 0 && n == 0) return "没有找到。换个词试试。";
            return g + " 个分组 · " + n + " 个条目";
        }
        return rows.size() + " 个页面";
    }

    /* ---------------- 模式切换 ---------------- */

    private void showGrid() {
        mode = MODE_GRID;
        groupId = "";
        // 清搜索框（会触发一次 afterTextChanged，靠 query 已空来消化）
        query = "";
        if (search != null && search.getText() != null && search.getText().length() > 0) {
            search.setText("");
        }
        apply();
    }

    private void openGroup(GroupCard card) {
        mode = MODE_LIST;
        groupId = card.id;
        query = "";
        if (search != null && search.getText() != null && search.getText().length() > 0) {
            search.setText("");
        }
        apply();
        if (listView != null) listView.scrollToPosition(0);
    }

    /* ---------------- 分组 ---------------- */

    /** 长按卡片：置顶 / 选图标 / 重命名 / 隐藏 / 解散。示例组固定第一张，只读。 */
    private void showGroupMenu(final GroupCard card) {
        dismissSheet();
        final boolean sys = Prefs.G_SYS.equals(card.id);
        final boolean mine = Prefs.G_MINE.equals(card.id);
        LinearLayout c = sheetBody();
        sheetTitle(c, card.name);
        if (sys) {
            sheetNote(c, card.count + " 个页面 · 内置示例组，固定第一张，不能改名、不能隐藏、不能移走。");
        } else {
            sheetNote(c, card.count + " 个页面 · 隐藏只在本 App 里藏起来，不会动你手机上的文件。");
        }

        if (!sys) {
            final boolean pinned = Prefs.isGroupPinned(this, card.id);
            sheetAction(c, pinned ? "取消置顶" : "置顶", Prefs.fg(this), () -> {
                if (pinned) Prefs.unpinGroup(this, card.id);
                else Prefs.pinGroup(this, card.id);
                dismissSheet();
                refresh();
            });
        }
        // 示例组默认 📚，可以换成别的，但「去掉图标」不给（这组固定要有个标记）
        sheetAction(c, "选个图标", Prefs.fg(this), () -> showIconPicker(card));
        if (!sys && !card.icon.isEmpty()) {
            sheetAction(c, "去掉图标", Prefs.muted(this), () -> {
                Prefs.setGroupIcon(this, card.id, "");
                dismissSheet();
                refresh();
            });
        }
        if (!sys) {
            sheetAction(c, "重命名分组", Prefs.fg(this), () -> renameGroup(card.id, card.name));
            sheetAction(c, "隐藏这一组（" + card.count + " 个）", Prefs.fg(this),
                    () -> askHideGroup(card.id, card.name, card.count));
        }
        if (!sys && !mine) {
            sheetAction(c, "解散分组", 0xFFE0556B, () -> askDissolveGroup(card.id));
        }

        sheet = Ui.sheet(this, c);
        sheetCancel(c, sheet);
        sheet.show();
    }

    /** 选个图标：复用快捷方式那批 emoji，点一个就换、也可以在这儿去掉。 */
    private void showIconPicker(final GroupCard card) {
        dismissSheet();
        LinearLayout c = sheetBody();
        sheetTitle(c, "给「" + card.name + "」选个图标");
        sheetNote(c, "图标只显示在这张卡片上，不影响页面本身。默认不显示图标。");

        String[] glyphs = Shortcut.glyphs();
        final int perRow = 6;
        LinearLayout row = null;
        for (int i = 0; i < glyphs.length; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                c.addView(row);
            }
            final String g = glyphs[i];
            TextView b = new TextView(this);
            b.setText(g);
            b.setTextSize(22);
            b.setGravity(Gravity.CENTER);
            b.setBackground(Ui.round(this, Prefs.card(this), 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
            int m = Ui.dp(this, 4);
            lp.setMargins(m, m, m, m);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                Prefs.setGroupIcon(this, card.id, g);
                dismissSheet();
                refresh();
            });
            row.addView(b);
        }
        if (!card.sys) {
            sheetAction(c, "去掉图标", Prefs.muted(this), () -> {
                Prefs.setGroupIcon(this, card.id, "");
                dismissSheet();
                refresh();
            });
        }

        sheet = Ui.sheet(this, c);
        sheetCancel(c, sheet);
        sheet.show();
    }

    private void askHideGroup(final String gid, String name, int count) {
        Ui.confirm(this, "隐藏这一组？",
                "「" + name + "」里的 " + count + " 条会从首页收起来。\n\n"
                        + "只在本 App 里藏起来，不会动你手机上的文件；要找回走 设置 → 恢复隐藏的页面。",
                "隐藏", () -> hideGroup(gid, name)).show();
    }

    /* ---------------- 点条目 ---------------- */

    @Override
    public void onSite(Item item) {
        startActivity(ReaderActivity.intent(this, item.path(), item.name));
    }

    @Override
    public void onFile(Item item) {
        startActivity(ReaderActivity.intent(this, item.path(), item.name));
    }

    @Override
    public void onHeader(Item item) {
        // 搜索结果里的分组行：点进去看这个组；「分组」「条目」这种小标题点了不做事
        if (item.groupId != null && !item.groupId.isEmpty()) {
            openGroup(new GroupCard(item.groupId, item.name, countIn(item.groupId),
                    Prefs.groupIcon(this, item.groupId), recentIn(item.groupId),
                    Prefs.G_SYS.equals(item.groupId)));
        }
    }

    @Override
    public void onHeaderMore(Item item) {
        String gid = item.groupId == null ? "" : item.groupId;
        showGroupMenu(new GroupCard(gid, item.name, countIn(gid), Prefs.groupIcon(this, gid),
                recentIn(gid), Prefs.G_SYS.equals(gid)));
    }

    @Override
    public void onItemLong(Item item) {
        showItemSheet(item);
    }

    /** 系统里已经放到桌面的快捷方式 id。拿不到就当没有，不显示「⤴」。 */
    private Set<String> pinnedIds() {
        try {
            android.content.pm.ShortcutManager sm =
                    getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) return Collections.emptySet();
            Set<String> out = new java.util.HashSet<>();
            for (android.content.pm.ShortcutInfo s : sm.getPinnedShortcuts()) {
                if (s != null) out.add(s.getId());
            }
            return out;
        } catch (Throwable t) {
            Logger.log("读桌面快捷方式失败：" + t);
            return Collections.emptySet();
        }
    }

    /* ---------------- 弹层：条目 ---------------- */

    private void showItemSheet(final Item item) {
        dismissSheet();
        LinearLayout c = sheetBody();
        sheetTitle(c, item.name);
        sheetNote(c, "只在本 App 里藏起来，不会动你手机上的文件。");

        sheetAction(c, "放到桌面", Prefs.fg(this), () -> {
            dismissSheet();
            Shortcut.ask(this, item.name, item.path());
        });
        sheetAction(c, "移动到分组…", Prefs.fg(this), () -> moveToGroup(item));
        final boolean pinned = Prefs.isItemPinned(this, item.key);
        sheetAction(c, pinned ? "取消置顶" : "置顶", Prefs.fg(this), () -> {
            if (pinned) Prefs.unpinItem(this, item.key);
            else Prefs.pinItem(this, item.key);
            dismissSheet();
            refresh();
        });
        sheetAction(c, "隐藏这一条", Prefs.fg(this), () -> {
            Prefs.setHidden(this, item.key, true);
            toast("已隐藏，可在设置 → 恢复隐藏的页面里找回");
            dismissSheet();
            refresh();
        });

        sheet = Ui.sheet(this, c);
        sheetCancel(c, sheet);
        sheet.show();
    }

    private void moveToGroup(final Item item) {
        final List<Prefs.Grp> gs = Prefs.groups(this);
        List<String> names = new ArrayList<>();
        for (Prefs.Grp g : gs) names.add(g.name);
        names.add("未分组");
        Ui.list(this, "移动到分组", names.toArray(new String[0]), which -> {
            String gid = which < gs.size() ? gs.get(which).id : "";
            Prefs.setGroupOf(this, item.key, gid);
            dismissSheet();
            refresh();
        }).show();
    }

    /* ---------------- 弹层：分组管理 ---------------- */

    private void showGroupsSheet() {
        dismissSheet();
        final LinearLayout c = sheetBody();
        sheetTitle(c, "管理分组");
        sheetNote(c, "分组只改首页怎么排，不动文件。");

        final List<Prefs.Grp> gs = Prefs.groups(this);
        for (final Prefs.Grp g : gs) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));

            TextView name = new TextView(this);
            name.setText(g.name);
            name.setTextSize(15);
            name.setTextColor(Prefs.fg(this));
            r.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView num = new TextView(this);
            num.setText(countIn(g.id) + " 个");
            num.setTextSize(12.5f);
            num.setTextColor(Prefs.muted(this));
            num.setPadding(0, 0, Ui.dp(this, 10), 0);
            r.addView(num);

            boolean readOnly = Prefs.G_SYS.equals(g.id);
            boolean canDelete = !readOnly && !Prefs.G_MINE.equals(g.id);
            if (!readOnly) {
                TextView rn = Ui.chip(this, "重命名", v -> renameGroup(g.id, g.name));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = Ui.dp(this, 6);
                r.addView(rn, lp);
            }
            if (canDelete) {
                r.addView(Ui.chip(this, "解散", v -> askDissolveGroup(g.id)));
            } else if (readOnly) {
                TextView ro = new TextView(this);
                ro.setText("内置");
                ro.setTextSize(12);
                ro.setTextColor(Prefs.muted(this));
                r.addView(ro);
            }
            c.addView(r);
        }

        final EditText input = new EditText(this);
        input.setHint("新分组的名字");
        input.setTextColor(Prefs.fg(this));
        input.setHintTextColor(Prefs.muted(this));
        input.setTextSize(15);
        input.setBackground(Ui.round(this, Prefs.card2(this), 12));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(this, 14);
        c.addView(input, ilp);

        final Dialog d = Ui.sheet(this, c);
        sheet = d;
        Ui.solid(this, c, "新建分组", Prefs.isDark(this) ? 0xFFEDEEF0 : 0xFF17181C,
                Prefs.isDark(this) ? 0xFF141519 : 0xFFF1F2F4, 10, v -> {
                    String name = input.getText() == null ? "" : input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast("给分组起个名字");
                        return;
                    }
                    Prefs.addGroup(this, name);
                    d.dismiss();
                    showGroupsSheet();
                });
        sheetCancel(c, d);
        d.show();
    }

    private void renameGroup(final String gid, String old) {
        final EditText input = new EditText(this);
        input.setText(old);
        Ui.input(this, "重命名分组", "分组名字", old, "保存", name -> {
            if (name.isEmpty()) {
                toast("名字不能是空的");
                return false;
            }
            Prefs.renameGroup(this, gid, name);
            dismissSheet();
            showGroupsSheet();
            return true;
        }).show();
    }

    private void askDissolveGroup(final String gid) {
        String name = Prefs.groupName(this, gid);
        Ui.confirm(this, "解散这个分组？",
                "「" + name + "」里的条目会回到「未分组」。\n\n"
                        + "只改首页怎么排，不会动你手机上的文件。",
                "解散", () -> {
                    Prefs.removeGroup(this, gid);
                    dismissSheet();
                    showGroupsSheet();
                }).show();
    }

    /**
     * 右上角「排序」：卡片页排分组，组内页排条目，三档存进 Prefs，重开还记得。
     * 置顶的条目 / 分组在任何一档下都排最前，这里只改「其余」那一段。
     */
    private void showSortMenu() {
        final boolean home = mode == MODE_GRID;
        final String cur = home ? Prefs.sortHome(this) : Prefs.sortGroup(this);
        final String[] labels = {"自定义", "按名称", "按最近打开"};
        final String[] values = {"custom", "name", "recent"};
        int checked = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(cur)) checked = i;
        }
        Ui.choice(this, home ? "分组排序" : "条目排序", labels, checked, which -> {
            if (home) Prefs.setSortHome(this, values[which]);
            else Prefs.setSortGroup(this, values[which]);
            apply();
        }).show();
    }

    private void hideGroup(String gid, String name) {
        int n = 0;
        for (Item it : visible) {
            if (gid.equals(it.groupId)) {
                Prefs.setHidden(this, it.key, true);
                n++;
            }
        }
        toast(n > 0 ? ("「" + name + "」里的 " + n + " 条都隐藏了") : "这一组本来就空的");
        dismissSheet();
        if (mode == MODE_LIST && gid.equals(groupId)) showGrid();
        else refresh();
    }

    /* ---------------- 弹层小零件 ---------------- */

    private LinearLayout sheetBody() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        c.setPadding(p, Ui.dp(this, 16), p, Ui.dp(this, 20));
        return c;
    }

    private void sheetTitle(LinearLayout c, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setTextColor(Prefs.fg(this));
        t.setSingleLine(false);
        t.setPadding(0, 0, 0, Ui.dp(this, 6));
        c.addView(t);
    }

    private void sheetNote(LinearLayout c, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12.5f);
        t.setTextColor(Prefs.muted(this));
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        t.setPadding(0, 0, 0, Ui.dp(this, 8));
        c.addView(t);
    }

    private void sheetAction(LinearLayout c, String text, int color, Runnable r) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        t.setOnClickListener(v -> r.run());
        c.addView(t, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        Ui.divider(this, c);
    }

    /** 添加文件弹层里的一行：图标 + 标题 + 说明 + 箭头，照设计稿 add.html 的 .opt。 */
    private void sheetOption(LinearLayout c, int iconRes, String title, String desc, Runnable r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
        row.setBackground(Ui.round(this, 0x00000000, 9));

        // 矢量图标，染成主题强调色：比 Unicode 简笔字符清晰，也不会因字体缺失变成方块
        ImageView ico = new ImageView(this);
        ico.setImageResource(iconRes);
        ico.setColorFilter(Prefs.accent(this));
        ico.setPadding(0, 0, Ui.dp(this, 14), 0);
        int box = Ui.dp(this, 30);
        row.addView(ico, new LinearLayout.LayoutParams(box, box));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setTextColor(Prefs.fg(this));
        txt.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(Prefs.muted(this));
        txt.addView(d);
        row.addView(txt, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextSize(22);
        chev.setTextColor(Prefs.muted(this));
        row.addView(chev, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        row.setClickable(true);
        row.setOnClickListener(v -> r.run());
        c.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        Ui.divider(this, c);
    }

    private void sheetCancel(LinearLayout c, final Dialog d) {
        Ui.ghost(this, c, "取消", 12, v -> d.dismiss());
    }

    /** 收起当前弹层（没有就什么都不做）；换弹层、开新页前先调它。 */
    private void dismissSheet() {
        Dialog d = sheet;
        sheet = null;
        if (d != null) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        dismissSheet();
        super.onDestroy();
    }

    /* ---------------- 添加文件 ---------------- */

    private void showAddDialog() {
        if (busy) {
            toast("正在导入，等这一次弄完");
            return;
        }
        // 用和设计稿同款的底部弹层，别再用系统原生 AlertDialog（风格跟全 App 不一致）
        dismissSheet();
        LinearLayout c = sheetBody();
        sheetTitle(c, "添加文件");
        sheetNote(c, "导入的东西会复制进 App，原文件删了也不影响。");
        sheetOption(c, R.drawable.ic_folder, "选择文件夹", "连子文件夹一起导进来，最稳", () -> {
            dismissSheet();
            pickFolder();
        });
        sheetOption(c, R.drawable.ic_file, "选择一个文件", "单个 .html，图片和样式得自己带全", () -> {
            dismissSheet();
            pickFile();
        });
        sheetOption(c, R.drawable.ic_link, "粘贴一个地址", "content:// 或 file:///storage/…", () -> {
            dismissSheet();
            askPaste();
        });
        sheet = Ui.sheet(this, c);
        sheetCancel(c, sheet);
        sheet.show();
    }

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_TREE);
        } catch (ActivityNotFoundException e) {
            toast("这台手机没有文件选择器");
        }
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_FILE);
        } catch (ActivityNotFoundException e) {
            toast("这台手机没有文件选择器");
        }
    }

    private void askPaste() {
        Ui.input(this, "粘贴地址", "content:// 或 file:///storage/…", null, "导入", s -> {
            if (s.isEmpty()) {
                toast("没填地址");
                return false;
            }
            if (s.startsWith("content://")) {
                importOne(Uri.parse(s));
            } else if (s.startsWith("file://")) {
                importPath(Uri.parse(s).getPath());
            } else {
                toast("只认 content:// 或 file:// 开头的地址");
                return false;
            }
            return true;
        }).show();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // 「放到桌面」弹层里选的图片：交给 Shortcut 处理
        if (Shortcut.onResult(requestCode, resultCode, data)) return;
        if (resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        if (requestCode == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception e) {
                Logger.log("记授权失败（不影响这次导入）· " + e.getMessage());
            }
            importTree(uri);
        } else if (requestCode == REQ_FILE) {
            importOne(uri);
        }
    }

    private void importTree(final Uri treeUri) {
        busy = true;
        toast("正在复制这个文件夹…");
        final String gid = groupId;  // 在组里点的「＋ 添加文件」：导完落进这一组
        new Thread(() -> {
            Set<String> before = keysNow();
            String msg;
            try {
                String site = FileStore.copyTree(this, treeUri);
                Logger.log("导入完成 " + site);
                attachNewToGroup(before, gid);
                msg = "导入好了";
            } catch (Exception e) {
                Logger.log("导入文件夹失败：" + e);
                msg = "没有导入成功：" + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> {
                busy = false;
                toast(m);
                refresh();
            });
        }).start();
    }

    private void importOne(final Uri uri) {
        busy = true;
        final String gid = groupId;
        new Thread(() -> {
            Set<String> before = keysNow();
            String msg;
            try {
                String name = FileStore.copySingle(this, uri);
                attachNewToGroup(before, gid);
                msg = "已导入 " + name;
            } catch (Exception e) {
                Logger.log("导入文件失败：" + e);
                msg = "没有导入成功：" + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> {
                busy = false;
                toast(m);
                refresh();
            });
        }).start();
    }

    /** 当前全部条目的 key。导入前后各取一次，差出来的就是这次新加的（后台线程用）。 */
    private Set<String> keysNow() {
        Set<String> out = new java.util.HashSet<>();
        for (Item it : Library.all(this)) out.add(it.key);
        return out;
    }

    /** 在组内页点的「＋ 添加文件」：新导入的条目默认落进当前分组，不用再手动挪。 */
    private void attachNewToGroup(Set<String> before, String gid) {
        if (gid == null || gid.isEmpty() || before == null) return;
        for (Item it : Library.all(this)) {
            if (!before.contains(it.key)) Prefs.setGroupOf(this, it.key, gid);
        }
    }

    /** file:// 地址没有 content 授权，只能按路径直读（有权限才行） */
    private void importPath(final String path) {
        if (path == null || path.isEmpty()) {
            toast("地址里没有路径");
            return;
        }
        busy = true;
        final String gid = groupId;
        new Thread(() -> {
            Set<String> before = keysNow();
            String msg;
            File src = new File(path);
            try {
                File dir = FileStore.importedDir(this);
                FileStore.ensureDirs(this);
                File dst = FileStore.uniqueFile(dir, src.getName());
                try (InputStream in = new FileInputStream(src);
                     OutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                Logger.log("按路径导入 " + dst.getName());
                attachNewToGroup(before, gid);
                msg = "已导入 " + dst.getName();
            } catch (Exception e) {
                Logger.log("按路径导入失败：" + e);
                msg = "没读到这个文件（安卓 11 以上不能直接读路径，请改用「选择一个文件」）";
            }
            final String m = msg;
            runOnUiThread(() -> {
                busy = false;
                toast(m);
                refresh();
            });
        }).start();
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    /* ---------------- 崩溃钩子 ---------------- */

    /** 崩了先把栈同步落盘，再交给系统默认处理器（该弹的崩溃框照常弹） */
    private void installCrashHook() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((th, ex) -> {
            try {
                Logger.log("崩溃 · 线程 " + (th == null ? "?" : th.getName())
                        + " · " + ex.getClass().getName() + " · " + ex.getMessage());
                StackTraceElement[] st = ex.getStackTrace();
                for (int i = 0; i < Math.min(14, st.length); i++) Logger.crash(st[i].toString());
                Throwable c = ex.getCause();
                if (c != null) {
                    Logger.crash("Caused by: " + c.getClass().getName() + " · " + c.getMessage());
                    StackTraceElement[] cs = c.getStackTrace();
                    for (int i = 0; i < Math.min(6, cs.length); i++) Logger.crash("  " + cs[i].toString());
                }
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(th, ex);
            else android.os.Process.killProcess(android.os.Process.myPid());
        });
    }
}