package com.quiet.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Quiet: a text-only, black-and-white launcher.
 *
 *  - Home: clock, date, up to 6 favourite apps.
 *  - Swipe up (or tap "all apps"): searchable app list.
 *  - Long-press an app: favourite / hide / app info / uninstall.
 *  - Long-press empty home area: launcher options.
 */
public class MainActivity extends Activity {

    private static final int MAX_FAVS = 6;
    private static final String PREFS = "quiet";
    private static final String K_FAVS = "favs";
    private static final String K_HIDDEN = "hidden";
    private static final String K_SHOW_HIDDEN = "show_hidden";

    private static final int FG = Color.WHITE;
    private static final int DIM = Color.rgb(120, 120, 120);

    private static class App {
        String label;
        ComponentName cn;
        String key;
    }

    private SharedPreferences prefs;
    private PackageManager pm;
    private InputMethodManager imm;

    private final List<App> apps = new ArrayList<>();
    private final List<App> shown = new ArrayList<>();

    private LinearLayout favBox;
    private View drawer;
    private EditText search;
    private ListView list;
    private BaseAdapter adapter;

    private float downX, downY;
    private int density100; // 100dp in px, used for swipe thresholds

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        pm = getPackageManager();
        imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        density100 = dp(100);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadApps();
        refreshFavs();
        applyFilter();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home button pressed while we're already on top: go back to the quiet screen.
        if (Intent.ACTION_MAIN.equals(intent.getAction())) closeDrawer();
    }

    @Override
    public void onBackPressed() {
        if (drawer.getVisibility() == View.VISIBLE) closeDrawer();
        // On home, back does nothing: a launcher must not exit.
    }

    // ------------------------------------------------------------------ UI

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // ---- Home
        LinearLayout home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(32), dp(56), dp(32), dp(28));
        home.setOnLongClickListener(v -> {
            showHomeMenu();
            return true;
        });

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextColor(FG);
        clock.setTextSize(64);
        clock.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        clock.setIncludeFontPadding(false);
        home.addView(clock);

        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        date.setTextColor(DIM);
        date.setTextSize(16);
        date.setPadding(dp(4), dp(4), 0, 0);
        home.addView(date);

        favBox = new LinearLayout(this);
        favBox.setOrientation(LinearLayout.VERTICAL);
        favBox.setGravity(Gravity.CENTER_VERTICAL);
        home.addView(favBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView all = new TextView(this);
        all.setText("all apps");
        all.setTextColor(DIM);
        all.setTextSize(16);
        all.setPadding(0, dp(12), dp(24), dp(12));
        all.setOnClickListener(v -> openDrawer());
        home.addView(all);

        root.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- Drawer
        LinearLayout d = new LinearLayout(this);
        d.setOrientation(LinearLayout.VERTICAL);
        d.setBackgroundColor(Color.BLACK);
        d.setPadding(dp(32), dp(24), dp(32), 0);
        d.setVisibility(View.GONE);
        d.setClickable(true); // swallow touches so the home screen underneath stays inert
        drawer = d;

        search = new EditText(this);
        search.setHint("search");
        search.setHintTextColor(DIM);
        search.setTextColor(FG);
        search.setTextSize(22);
        search.setSingleLine(true);
        search.setBackground(null);
        search.setPadding(0, dp(12), 0, dp(12));
        search.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { applyFilter(); }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (!shown.isEmpty()) launch(shown.get(0));
            return true;
        });
        d.addView(search);

        list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> launch(shown.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            showAppMenu(shown.get(pos));
            return true;
        });
        d.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(d, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return root;
    }

    private class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            TextView t = (TextView) convert;
            if (t == null) {
                t = new TextView(MainActivity.this);
                t.setTextSize(22);
                t.setPadding(0, dp(12), 0, dp(12));
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
            }
            App a = shown.get(i);
            t.setText(a.label);
            t.setTextColor(getHidden().contains(a.key) ? DIM : FG);
            return t;
        }
    }

    // ------------------------------------------------------------ Gestures

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                break;
            case MotionEvent.ACTION_UP:
                float dy = ev.getY() - downY;
                float dx = ev.getX() - downX;
                boolean vertical = Math.abs(dy) > Math.abs(dx) * 1.5f;
                if (vertical) {
                    boolean open = drawer.getVisibility() == View.VISIBLE;
                    if (!open && dy < -density100) {
                        openDrawer();
                    } else if (open && dy > density100 * 1.5f && listAtTop()) {
                        closeDrawer();
                    }
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean listAtTop() {
        if (list.getChildCount() == 0) return true;
        return list.getFirstVisiblePosition() == 0 && list.getChildAt(0).getTop() >= 0;
    }

    // ------------------------------------------------------------- Drawer

    private void openDrawer() {
        search.setText("");
        applyFilter();
        list.setSelection(0);
        drawer.setVisibility(View.VISIBLE);
        search.requestFocus();
        search.postDelayed(() -> imm.showSoftInput(search, 0), 100);
    }

    private void closeDrawer() {
        if (drawer.getVisibility() != View.VISIBLE) return;
        imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
        drawer.setVisibility(View.GONE);
        search.setText("");
    }

    private void applyFilter() {
        if (search == null) return;
        String q = search.getText().toString().trim().toLowerCase(Locale.getDefault());
        boolean showHidden = prefs.getBoolean(K_SHOW_HIDDEN, false);
        Set<String> hidden = getHidden();
        shown.clear();
        for (App a : apps) {
            if (!showHidden && hidden.contains(a.key)) continue;
            if (!q.isEmpty() && !a.label.toLowerCase(Locale.getDefault()).contains(q)) continue;
            shown.add(a);
        }
        adapter.notifyDataSetChanged();
    }

    // --------------------------------------------------------------- Apps

    private void loadApps() {
        apps.clear();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai.packageName.equals(getPackageName())) continue;
            App a = new App();
            a.label = String.valueOf(ri.loadLabel(pm));
            a.cn = new ComponentName(ai.packageName, ai.name);
            a.key = a.cn.flattenToString();
            apps.add(a);
        }
        Collections.sort(apps, (x, y) -> x.label.compareToIgnoreCase(y.label));
    }

    private App find(String key) {
        for (App a : apps) if (a.key.equals(key)) return a;
        return null;
    }

    private void launch(App a) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(a.cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i);
            closeDrawer();
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Can't open " + a.label, Toast.LENGTH_SHORT).show();
            loadApps();
            applyFilter();
        }
    }

    // ---------------------------------------------------------- Favourites

    private List<String> getFavs() {
        List<String> out = new ArrayList<>();
        String s = prefs.getString(K_FAVS, "");
        if (!s.isEmpty()) for (String k : s.split("\n")) if (!k.isEmpty()) out.add(k);
        return out;
    }

    private void saveFavs(List<String> favs) {
        prefs.edit().putString(K_FAVS, TextUtils.join("\n", favs)).apply();
    }

    private void refreshFavs() {
        favBox.removeAllViews();
        int count = 0;
        for (String key : getFavs()) {
            final App a = find(key);
            if (a == null) continue; // uninstalled
            count++;
            TextView t = new TextView(this);
            t.setText(a.label);
            t.setTextColor(FG);
            t.setTextSize(28);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(0, dp(10), 0, dp(10));
            t.setOnClickListener(v -> launch(a));
            t.setOnLongClickListener(v -> {
                showAppMenu(a);
                return true;
            });
            favBox.addView(t);
        }
        if (count == 0) {
            TextView hint = new TextView(this);
            hint.setText("Swipe up, then long-press an app\nto put it here.");
            hint.setTextColor(DIM);
            hint.setTextSize(16);
            favBox.addView(hint);
        }
    }

    private Set<String> getHidden() {
        return new HashSet<>(prefs.getStringSet(K_HIDDEN, new HashSet<String>()));
    }

    // -------------------------------------------------------------- Menus

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert);
    }

    private void showAppMenu(final App a) {
        final List<String> favs = getFavs();
        final Set<String> hidden = getHidden();
        final boolean isFav = favs.contains(a.key);
        final boolean isHidden = hidden.contains(a.key);

        final String[] items = {
                isFav ? "Remove from home" : "Add to home",
                isHidden ? "Unhide" : "Hide",
                "App info",
                "Uninstall"
        };
        dialog().setTitle(a.label).setItems(items, (dlg, which) -> {
            switch (which) {
                case 0:
                    if (isFav) {
                        favs.remove(a.key);
                    } else if (favs.size() >= MAX_FAVS) {
                        Toast.makeText(this, "Home is full (" + MAX_FAVS + ")", Toast.LENGTH_SHORT).show();
                        return;
                    } else {
                        favs.add(a.key);
                    }
                    saveFavs(favs);
                    break;
                case 1:
                    if (isHidden) {
                        hidden.remove(a.key);
                    } else {
                        hidden.add(a.key);
                        favs.remove(a.key);
                        saveFavs(favs);
                    }
                    prefs.edit().putStringSet(K_HIDDEN, hidden).apply();
                    break;
                case 2:
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + a.cn.getPackageName())));
                    } catch (ActivityNotFoundException ignored) { }
                    break;
                case 3:
                    try {
                        startActivity(new Intent(Intent.ACTION_DELETE,
                                Uri.parse("package:" + a.cn.getPackageName())));
                    } catch (ActivityNotFoundException | SecurityException e) {
                        Toast.makeText(this, "Can't uninstall this app", Toast.LENGTH_SHORT).show();
                    }
                    break;
                default:
                    break;
            }
            refreshFavs();
            applyFilter();
        }).show();
    }

    private void showHomeMenu() {
        final boolean showHidden = prefs.getBoolean(K_SHOW_HIDDEN, false);
        final String[] items = {
                showHidden ? "Hide hidden apps" : "Show hidden apps",
                "Default launcher settings",
                "Phone settings"
        };
        dialog().setItems(items, (dlg, which) -> {
            try {
                switch (which) {
                    case 0:
                        prefs.edit().putBoolean(K_SHOW_HIDDEN, !showHidden).apply();
                        applyFilter();
                        break;
                    case 1:
                        startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
                        break;
                    case 2:
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                        break;
                    default:
                        break;
                }
            } catch (ActivityNotFoundException ignored) { }
        }).show();
    }

    // ------------------------------------------------------------- Helpers

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
