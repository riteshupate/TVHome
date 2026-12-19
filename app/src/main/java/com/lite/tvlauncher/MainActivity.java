package com.lite.tvlauncher;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lightweight TV home launcher. No third-party libraries. */
public class MainActivity extends Activity {

    private static final int COLS = 7;
    private static final int BG = 0xFF1F1E1D;
    private static final int SURFACE = 0xFF2B2A27;
    private static final int CREAM = 0xFFF5F1EA;
    private static final int MUTED = 0xFFA8A29A;
    private static final int ACCENT = 0xFFD97757;
    private static final int DARK = 0xFF1F1E1D;
    private static final String PREFS = "tvhome";
    private static final String KEY_ORDER = "order";

    private static class Entry {
        String label, pkg, cls, key;
        Drawable icon;
        LinearLayout item;
        FrameLayout tile;
        View ring;
        TextView name;
    }

    private PackageManager pm;
    private SharedPreferences prefs;
    private float u; // 1u = 1/960 of the long screen side, so the UI looks the same on any TV
    private LinearLayout grid;
    private ScrollView scroller;
    private ViewGroup content;
    private View panel;
    private ImageView gear;
    private TextView greeting;
    private LinearLayout rowDefault;
    private TextView defaultValue;
    private final List<Entry> entries = new ArrayList<>();
    private Entry moving;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile int generation = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateGreeting();
            ui.postDelayed(this, 60000);
        }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    // ---------------------------------------------------------------- Lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = getPackageManager();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        u = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels) / 960f;
        setContentView(buildUi());
        hideSystemUi();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);

        loadApps();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(tick);
        ui.post(tick);
        refreshDefaultStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: reset to a clean state
        if (moving != null) endMove();
        if (panel.getVisibility() == View.VISIBLE) closePanel();
        if (!entries.isEmpty()) {
            entries.get(0).item.requestFocus();
            scroller.smoothScrollTo(0, 0);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        refreshDefaultStatus();
    }

    @Override
    public void onBackPressed() {
        if (panel.getVisibility() == View.VISIBLE) closePanel();
        // otherwise a launcher never exits on Back
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (panel.getVisibility() == View.VISIBLE) closePanel(); else openPanel();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (moving != null) {
            boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
            switch (ev.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (down) moveBy(-1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (down) moveBy(1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down) moveBy(-COLS);
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (down) moveBy(COLS);
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    // ignore the key-up and key-repeat of the long press that started move mode
                    if (down && ev.getRepeatCount() == 0) endMove();
                    return true;
                case KeyEvent.KEYCODE_BACK:
                    if (down) endMove();
                    return true;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    // ---------------------------------------------------------------- UI

    private int px(float v) { return Math.round(v * u); }

    private GradientDrawable rounded(int color, float radiusU) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radiusU));
        return g;
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);

        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientRadius(px(620));
        glow.setGradientCenter(0.08f, 0f);
        glow.setColors(new int[]{0x30D97757, 0x00D97757});
        root.setBackground(new LayerDrawable(new Drawable[]{new ColorDrawable(BG), glow}));

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        content = main;

        // ---- Top bar: greeting + date (left), gear + clock (right)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(px(60), px(30), px(60), px(4));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        greeting = new TextView(this);
        greeting.setTextColor(CREAM);
        greeting.setTypeface(Typeface.SERIF);
        greeting.setTextSize(TypedValue.COMPLEX_UNIT_PX, 28 * u);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextColor(MUTED);
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13 * u);
        left.addView(greeting);
        left.addView(date);
        top.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        gear = new ImageView(this);
        gear.setImageResource(R.drawable.ic_settings);
        gear.setImageTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{DARK, CREAM}));
        gear.setPadding(px(10), px(10), px(10), px(10));
        gear.setFocusable(true);
        gear.setClickable(true);
        GradientDrawable gearOn = new GradientDrawable();
        gearOn.setShape(GradientDrawable.OVAL);
        gearOn.setColor(ACCENT);
        GradientDrawable gearOff = new GradientDrawable();
        gearOff.setShape(GradientDrawable.OVAL);
        gearOff.setColor(SURFACE);
        StateListDrawable gearBg = new StateListDrawable();
        gearBg.addState(new int[]{android.R.attr.state_focused}, gearOn);
        gearBg.addState(new int[]{}, gearOff);
        gear.setBackground(gearBg);
        gear.setOnFocusChangeListener((v, f) ->
                v.animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f).setDuration(140).start());
        gear.setOnClickListener(v -> openPanel());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(px(42), px(42));
        glp.rightMargin = px(24);
        top.addView(gear, glp);

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        time.setTextColor(CREAM);
        time.setTypeface(Typeface.SERIF);
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, 40 * u);
        timeRow.addView(time);
        TextClock ampm = new TextClock(this);
        ampm.setFormat12Hour("a");
        ampm.setFormat24Hour("a");
        ampm.setTextColor(MUTED);
        ampm.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14 * u);
        ampm.setPadding(px(6), 0, 0, 0);
        if (DateFormat.is24HourFormat(this)) ampm.setVisibility(View.GONE);
        timeRow.addView(ampm);
        top.addView(timeRow);

        main.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- App grid
        scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        scroller.setClipChildren(false);
        scroller.setPadding(0, px(14), 0, px(30));
        scroller.setVerticalFadingEdgeEnabled(true);
        scroller.setFadingEdgeLength(px(26));
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(px(60), px(10), px(60), 0);
        scroller.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        main.addView(scroller, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(main, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildPanel(root);
        updateGreeting();
        return root;
    }

    // ---- Settings panel

    private void buildPanel(FrameLayout root) {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0xE6141413);
        scrim.setVisibility(View.GONE);
        scrim.setClickable(true);
        panel = scrim;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(SURFACE, 26));
        card.setPadding(px(28), px(26), px(28), px(22));

        TextView title = new TextView(this);
        title.setText("Settings");
        title.setTextColor(CREAM);
        title.setTypeface(Typeface.SERIF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26 * u);
        title.setPadding(px(18), 0, 0, px(14));
        card.addView(title);

        rowDefault = makeRow("Set as default launcher", "");
        defaultValue = (TextView) rowDefault.getTag();
        rowDefault.setOnClickListener(v -> requestDefault());
        card.addView(rowDefault, rowParams());

        LinearLayout rowSort = makeRow("Sort apps A to Z", "");
        rowSort.setOnClickListener(v -> sortAz());
        card.addView(rowSort, rowParams());

        LinearLayout rowSystem = makeRow("Android settings", "");
        rowSystem.setOnClickListener(v -> openSystemSettings());
        card.addView(rowSystem, rowParams());

        scrim.addView(card, new FrameLayout.LayoutParams(px(460),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout.LayoutParams rowParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = px(4);
        return p;
    }

    private LinearLayout makeRow(String title, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(18), px(14), px(18), px(14));
        row.setFocusable(true);
        row.setClickable(true);
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_focused}, rounded(ACCENT, 14));
        sd.addState(new int[]{}, rounded(0x00000000, 14));
        row.setBackground(sd);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16 * u);
        t.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{DARK, CREAM}));
        t.setDuplicateParentStateEnabled(true);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13 * u);
        v.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xCC1F1E1D, MUTED}));
        v.setDuplicateParentStateEnabled(true);
        row.addView(v);
        row.setTag(v);
        return row;
    }

    private void openPanel() {
        refreshDefaultStatus();
        panel.setVisibility(View.VISIBLE);
        content.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        rowDefault.requestFocus();
    }

    private void closePanel() {
        panel.setVisibility(View.GONE);
        content.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        gear.requestFocus();
    }

    private void updateGreeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        greeting.setText(h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening");
    }

    // ---- App tiles

    private void buildItem(Entry e) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setClipChildren(false);
        item.setPadding(0, px(8), 0, px(2));
        item.setFocusable(true);
        item.setClickable(true);
        item.setLayoutParams(new LinearLayout.LayoutParams(px(120), ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout tile = new FrameLayout(this);
        tile.setBackground(rounded(SURFACE, 22));
        ImageView img = new ImageView(this);
        img.setImageDrawable(e.icon);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(img, new FrameLayout.LayoutParams(px(66), px(66), Gravity.CENTER));

        View ring = new View(this);
        GradientDrawable stroke = new GradientDrawable();
        stroke.setColor(Color.TRANSPARENT);
        stroke.setCornerRadius(px(22));
        stroke.setStroke(px(3), ACCENT);
        ring.setBackground(stroke);
        ring.setAlpha(0f);
        tile.addView(ring, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        item.addView(tile, new LinearLayout.LayoutParams(px(96), px(96)));

        TextView name = new TextView(this);
        name.setText(e.label);
        name.setTextColor(MUTED);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX, 12.5f * u);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(px(112),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = px(9);
        item.addView(name, nlp);

        e.item = item;
        e.tile = tile;
        e.ring = ring;
        e.name = name;

        item.setOnFocusChangeListener((v, f) -> applyStyle(e));
        item.setOnClickListener(v -> launch(e));
        item.setOnLongClickListener(v -> { startMove(e); return true; });
    }

    private void applyStyle(Entry e) {
        boolean f = e.item.isFocused();
        boolean m = e == moving;
        float s = m ? 1.2f : (f ? 1.1f : 1f);
        e.tile.animate().scaleX(s).scaleY(s).setDuration(140).start();
        e.ring.animate().alpha((f || m) ? 1f : 0f).setDuration(140).start();
        e.name.setTextColor(m ? ACCENT : (f ? CREAM : MUTED));
    }

    private void rebuildGrid() {
        grid.removeAllViews();
        LinearLayout cur = null;
        for (int i = 0; i < entries.size(); i++) {
            if (i % COLS == 0) {
                cur = new LinearLayout(this);
                cur.setOrientation(LinearLayout.HORIZONTAL);
                cur.setClipChildren(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = px(10);
                grid.addView(cur, rlp);
            }
            View v = entries.get(i).item;
            ViewGroup old = (ViewGroup) v.getParent();
            if (old != null) old.removeView(v);
            cur.addView(v);
        }
    }

    // ---- Arrange mode

    private void startMove(Entry e) {
        moving = e;
        applyStyle(e);
    }

    private void endMove() {
        Entry m = moving;
        moving = null;
        if (m != null) applyStyle(m);
    }

    private void moveBy(int delta) {
        int i = entries.indexOf(moving);
        int j = Math.max(0, Math.min(entries.size() - 1, i + delta));
        if (i < 0 || j == i) return;
        entries.remove(i);
        entries.add(j, moving);
        rebuildGrid();
        moving.item.requestFocus();
        applyStyle(moving);
        saveOrder();
    }

    private void saveOrder() {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) sb.append(e.key).append('\n');
        prefs.edit().putString(KEY_ORDER, sb.toString()).apply();
    }

    private void sortAz() {
        prefs.edit().remove(KEY_ORDER).apply();
        Collections.sort(entries, (a, b) -> a.label.compareToIgnoreCase(b.label));
        rebuildGrid();
        Toast.makeText(this, "Sorted A to Z", Toast.LENGTH_SHORT).show();
    }

    // ---- Actions

    private void launch(Entry e) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(new ComponentName(e.pkg, e.cls));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        } catch (Exception ex) {
            Toast.makeText(this, "Can't open " + e.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void openSystemSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            Toast.makeText(this, "Can't open Android settings", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isDefaultLauncher() {
        Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = pm.resolveActivity(h, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private void refreshDefaultStatus() {
        if (defaultValue != null) defaultValue.setText(isDefaultLauncher() ? "Active" : "Not set");
    }

    private void requestDefault() {
        if (isDefaultLauncher()) {
            Toast.makeText(this, "Already the default launcher", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
                    return;
                }
            }
        } catch (Exception ignored) { }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
            return;
        } catch (Exception ignored) { }
        Toast.makeText(this, "Open Android settings > Apps > Default apps > Home app",
                Toast.LENGTH_LONG).show();
    }

    // ---- Data

    private void loadApps() {
        final int gen = ++generation;
        new Thread(() -> {
            final List<Entry> list = queryApps();
            ui.post(() -> { if (gen == generation && !isDestroyed()) populate(list); });
        }).start();
    }

    private List<Entry> queryApps() {
        List<Entry> out = new ArrayList<>();
        Set<String> leanPkgs = new HashSet<>();
        String self = getPackageName();

        Intent li = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(li, 0)) {
            if (self.equals(ri.activityInfo.packageName)) continue;
            out.add(entry(ri));
            leanPkgs.add(ri.activityInfo.packageName);
        }

        // Also show normal apps that have no TV entry (one per package)
        Intent ni = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(ni, 0)) {
            String p = ri.activityInfo.packageName;
            if (self.equals(p) || leanPkgs.contains(p) || !seen.add(p)) continue;
            out.add(entry(ri));
        }

        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private Entry entry(ResolveInfo ri) {
        Entry e = new Entry();
        e.pkg = ri.activityInfo.packageName;
        e.cls = ri.activityInfo.name;
        e.key = e.pkg + "/" + e.cls;
        CharSequence l = ri.loadLabel(pm);
        e.label = l == null ? e.pkg : l.toString();
        e.icon = ri.loadIcon(pm);
        return e;
    }

    private List<Entry> applySavedOrder(List<Entry> alpha) {
        String saved = prefs.getString(KEY_ORDER, "");
        if (saved == null || saved.isEmpty()) return alpha;
        Map<String, Entry> map = new HashMap<>();
        for (Entry e : alpha) map.put(e.key, e);
        List<Entry> out = new ArrayList<>();
        for (String k : saved.split("\n")) {
            Entry e = map.remove(k);
            if (e != null) out.add(e);
        }
        for (Entry e : alpha) if (map.containsKey(e.key)) out.add(e); // new apps go last
        return out;
    }

    private void populate(List<Entry> list) {
        boolean firstLoad = entries.isEmpty();
        String focusKey = null;
        for (Entry e : entries) if (e.item.isFocused()) focusKey = e.key;

        entries.clear();
        entries.addAll(applySavedOrder(list));
        moving = null;
        for (Entry e : entries) buildItem(e);
        rebuildGrid();

        if (panel.getVisibility() == View.VISIBLE || entries.isEmpty()) return;
        if (firstLoad) {
            entries.get(0).item.requestFocus();
        } else if (focusKey != null) {
            for (Entry e : entries) if (e.key.equals(focusKey)) e.item.requestFocus();
        }
    }
}
