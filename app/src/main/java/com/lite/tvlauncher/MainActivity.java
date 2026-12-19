package com.lite.tvlauncher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Lightweight Apple-TV-style home launcher. No third-party libraries. */
public class MainActivity extends Activity {

    private static class Entry {
        String label, pkg, cls;
        Drawable image;
        boolean banner;
    }

    private PackageManager pm;
    private float u; // layout unit: 1u = 1/960 of screen width, so it looks the same on any TV
    private LinearLayout row;
    private HorizontalScrollView scroller;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile int generation = 0;

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = getPackageManager();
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
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        focusFirst(); // Home pressed while already home: jump back to the start
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    public void onBackPressed() {
        // A launcher never exits on Back.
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
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF090E1D, 0xFF1A2745, 0xFF3B2B5E}));

        // Top bar: Settings (left), clock + date (right)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(px(56), px(34), px(56), 0);

        TextView settings = pill("Settings");
        settings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) {
                Toast.makeText(this, "Can't open Settings", Toast.LENGTH_SHORT).show();
            }
        });
        top.addView(settings);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockCol.setGravity(Gravity.END);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm a");
        time.setFormat24Hour("HH:mm");
        time.setTextColor(Color.WHITE);
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, 34 * u);
        time.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        time.setGravity(Gravity.END);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextColor(0xB0FFFFFF);
        date.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14 * u);
        date.setGravity(Gravity.END);
        clockCol.addView(time);
        clockCol.addView(date);
        top.addView(clockCol);
        root.addView(top, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // App row
        scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        scroller.setClipChildren(false);
        scroller.setPadding(0, px(50), 0, px(50));
        row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(px(44), 0, px(44), 0);
        scroller.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroller, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

        // Hint
        TextView hint = new TextView(this);
        hint.setText("Hold OK on an app for info / uninstall");
        hint.setTextColor(0x66FFFFFF);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, 12 * u);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        hp.bottomMargin = px(24);
        root.addView(hint, hp);

        return root;
    }

    private TextView pill(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15 * u);
        t.setPadding(px(20), px(9), px(20), px(9));
        t.setFocusable(true);
        t.setClickable(true);
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_focused}, rounded(0xFFFFFFFF, 40));
        sd.addState(new int[]{}, rounded(0x33FFFFFF, 40));
        t.setBackground(sd);
        t.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{0xFF111111, 0xFFFFFFFF}));
        t.setOnFocusChangeListener((v, f) ->
                v.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(150).start());
        return t;
    }

    private View makeItem(Entry e) {
        final int cw = px(216), ch = px(122);
        final float radius = px(14);

        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(px(12), 0, px(12), 0);
        item.setLayoutParams(ilp);

        final FrameLayout card = new FrameLayout(this);
        card.setBackground(rounded(0xFF2A3350, 14));
        card.setFocusable(true);
        card.setClickable(true);
        card.setElevation(px(4));
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        card.setClipToOutline(true);

        ImageView img = new ImageView(this);
        img.setImageDrawable(e.image);
        if (e.banner) {
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(img, new FrameLayout.LayoutParams(px(64), px(64), Gravity.CENTER));
        }

        // White focus ring drawn on top of the image
        View ring = new View(this);
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.TRANSPARENT);
        focused.setCornerRadius(radius);
        focused.setStroke(px(3), Color.WHITE);
        StateListDrawable ringSd = new StateListDrawable();
        ringSd.addState(new int[]{android.R.attr.state_focused}, focused);
        ringSd.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        ring.setBackground(ringSd);
        ring.setDuplicateParentStateEnabled(true);
        card.addView(ring, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        item.addView(card, new LinearLayout.LayoutParams(cw, ch));

        final TextView label = new TextView(this);
        label.setText(e.label);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15 * u);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(0, px(10), 0, 0);
        label.setAlpha(0f);
        item.addView(label, new LinearLayout.LayoutParams(cw, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.setOnFocusChangeListener((v, f) -> {
            float s = f ? 1.14f : 1f;
            item.animate().scaleX(s).scaleY(s).setDuration(150).start();
            card.animate().translationZ(f ? px(20) : 0).setDuration(150).start();
            label.animate().alpha(f ? 1f : 0f).setDuration(150).start();
            if (f) scroller.smoothScrollTo(item.getLeft() + item.getWidth() / 2 - scroller.getWidth() / 2, 0);
        });
        card.setOnClickListener(v -> launch(e));
        card.setOnLongClickListener(v -> { appInfo(e); return true; });
        return item;
    }

    // ---------------------------------------------------------------- Actions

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

    private void appInfo(Entry e) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", e.pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) {
            Toast.makeText(this, "App info unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- Data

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
            out.add(entry(ri, true));
            leanPkgs.add(ri.activityInfo.packageName);
        }

        // Also show normal apps that have no TV entry (one per package)
        Intent ni = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(ni, 0)) {
            String p = ri.activityInfo.packageName;
            if (self.equals(p) || leanPkgs.contains(p) || !seen.add(p)) continue;
            out.add(entry(ri, false));
        }

        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private Entry entry(ResolveInfo ri, boolean lean) {
        Entry e = new Entry();
        e.pkg = ri.activityInfo.packageName;
        e.cls = ri.activityInfo.name;
        CharSequence l = ri.loadLabel(pm);
        e.label = l == null ? e.pkg : l.toString();
        Drawable banner = null;
        if (lean) {
            try { banner = ri.activityInfo.loadBanner(pm); } catch (Throwable ignored) { }
        }
        if (banner != null) {
            e.image = banner;
            e.banner = true;
        } else {
            e.image = ri.loadIcon(pm);
        }
        return e;
    }

    private void populate(List<Entry> list) {
        int keep = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View card = ((ViewGroup) row.getChildAt(i)).getChildAt(0);
            if (card.hasFocus()) { keep = i; break; }
        }
        row.removeAllViews();
        for (Entry e : list) row.addView(makeItem(e));
        if (row.getChildCount() > 0) {
            keep = Math.min(keep, row.getChildCount() - 1);
            ((ViewGroup) row.getChildAt(keep)).getChildAt(0).requestFocus();
        }
    }

    private void focusFirst() {
        if (row == null || row.getChildCount() == 0) return;
        ((ViewGroup) row.getChildAt(0)).getChildAt(0).requestFocus();
        scroller.smoothScrollTo(0, 0);
    }
}
