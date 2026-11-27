package cn.gaoming.arch.illuminance;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

public final class MainActivity extends Activity implements MixPage.Host {
    private static final int CALC = 0;
    private static final int SENSOR = 1;
    private static final int MIX = 2;

    private AppUi ui;
    private FrameLayout pageFrame;
    private ScrollView scroll;
    private final Button[] tabs = new Button[3];
    private final int[] scrollPositions = new int[3];
    private SharedPreferences local;
    private CalcPage calc;
    private LightPage light;
    private LightMonitor monitor;
    private MixPage mix;
    private int tab = -1;
    private JSONArray savedRows;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new AppUi(this);
        local = getSharedPreferences("illuminance", MODE_PRIVATE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        LinearLayout app = ui.column();
        app.setBackgroundColor(AppUi.BG);
        installInsets(app);
        app.setFocusableInTouchMode(true);
        setContentView(app);

        AppUi.WidthColumn header = ui.new WidthColumn();
        LinearLayout brand = headerContents();
        ui.add(header, brand, 0);
        app.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int availableHeight = app.getHeight() - app.getPaddingTop() - app.getPaddingBottom();
            boolean shortEditor = availableHeight < ui.dp(310)
                && getCurrentFocus() instanceof android.widget.EditText;
            int visibility = shortEditor ? View.GONE : View.VISIBLE;
            if (brand.getVisibility() != visibility) brand.setVisibility(visibility);
        });
        ui.add(header, navigation(), 11);
        ui.add(app, ui.centered(header), 0);
        ui.line(app, 10);

        scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        AppUi.WidthColumn body = ui.new WidthColumn();
        pageFrame = new FrameLayout(this);
        ui.add(body, pageFrame, 16);
        TextView footer = ui.text("© 2026 高明建筑", 12, AppUi.MUTED, false);
        footer.setPadding(0, 0, 0, ui.dp(24));
        ui.add(body, footer, 24);
        scroll.addView(ui.centered(body), new ScrollView.LayoutParams(AppUi.MATCH, AppUi.WRAP));
        app.addView(scroll, new LinearLayout.LayoutParams(AppUi.MATCH, 0, 1f));

        JSONObject saved = parseObject(state == null ? local.getString("calculator", "") : state.getString("calculator"));
        calc = new CalcPage(ui, saved, this::dismissKeyboard);
        monitor = new LightMonitor(this, snapshot -> {
            if (light != null) light.render(snapshot);
        });
        savedRows = parseArray(state == null ? local.getString("lamps", "") : state.getString("lamps"));
        if (state != null) {
            int[] positions = state.getIntArray("scroll");
            if (positions != null) System.arraycopy(positions, 0, scrollPositions, 0, scrollPositions.length);
        }
        int startingTab = state == null ? CALC : state.getInt("tab", CALC);
        show(startingTab);
        app.requestFocus();
    }

    private void installInsets(View app) {
        getWindow().getDecorView().setSystemUiVisibility(0);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
            getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
            getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            app.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                android.graphics.Insets bars = windowInsets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int ime = windowInsets.getInsets(WindowInsets.Type.ime()).bottom;
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime));
                return windowInsets;
            });
        } else {
            getWindow().setStatusBarColor(AppUi.BG);
            getWindow().setNavigationBarColor(AppUi.BG);
        }
    }

    private LinearLayout headerContents() {
        LinearLayout header = ui.row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, ui.dp(14), 0, 0);

        AppUi.LampGlyph glyph = ui.new LampGlyph();
        header.addView(glyph, new LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)));

        LinearLayout title = ui.column();
        ui.add(title, ui.heading(getString(R.string.app_name), 23), 0);
        ui.add(title, ui.text("高明建筑", 12, AppUi.GOLD, true), 4);
        ui.weight(header, title, 11);

        Button about = ui.button("关于", false, view -> showAbout());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(AppUi.WRAP, AppUi.WRAP);
        params.setMarginStart(ui.dp(4));
        header.addView(about, params);
        return header;
    }

    private LinearLayout navigation() {
        LinearLayout navigation = ui.row();
        String[] labels = {"照度计算", "照度检测", "混合灯具"};
        for (int index = 0; index < labels.length; index++) {
            int next = index;
            tabs[index] = ui.button(labels[index], false, view -> show(next));
            ui.weight(navigation, tabs[index], index == 0 ? 0 : 7);
        }
        return navigation;
    }

    private void show(int nextTab) {
        if (nextTab < CALC || nextTab > MIX) nextTab = CALC;
        if (tab == nextTab) return;
        if (tab >= CALC) {
            scrollPositions[tab] = scroll.getScrollY();
            dismissKeyboard();
        }
        if (tab == SENSOR) monitor.setVisible(false);
        tab = nextTab;
        pageFrame.removeAllViews();
        View content;
        if (tab == SENSOR) {
            if (light == null) light = new LightPage(ui, monitor, this::useAsTarget);
            content = light.root;
            monitor.setVisible(true);
            light.render(monitor.getSnapshot());
        } else if (tab == MIX) {
            if (mix == null) mix = new MixPage(ui, savedRows, this);
            mix.refresh();
            content = mix.root;
        } else {
            content = calc.root;
        }
        pageFrame.addView(content, new FrameLayout.LayoutParams(AppUi.MATCH, AppUi.WRAP));
        for (int index = 0; index < tabs.length; index++) ui.select(tabs[index], index == tab);
        int position = scrollPositions[tab];
        scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void useAsTarget(float lux) {
        show(CALC);
        calc.useAsTarget(lux);
        scroll.post(() -> scroll.smoothScrollTo(0, 0));
    }

    private void dismissKeyboard() {
        View current = getCurrentFocus();
        if (current == null) return;
        InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(current.getWindowToken(), 0);
        current.clearFocus();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
            .setTitle(getString(R.string.app_name_with_version, getString(R.string.app_name)))
            .setMessage("高明建筑系列软件\n© 2026 高明建筑 版权所有\n\n"
                + "照度估算用于方案比较。场景参考值与演算系数需按项目条件复核。"
                + "手机环境光读数适用于现场相对比较，工程验收请使用校准照度计。\n\n"
                + "计算和检测均在设备上完成。")
            .setPositiveButton("关闭", null)
            .show();
    }

    @Override
    public double area() {
        return calc.area();
    }

    @Override
    public double utilization() {
        return calc.utilization();
    }

    @Override
    public double maintenance() {
        return calc.maintenance();
    }

    @Override
    public void apply(double watts, double efficacy) {
        show(CALC);
        calc.applyMix(watts, efficacy);
        scroll.post(() -> scroll.smoothScrollTo(0, 0));
    }

    @Override
    public void save(JSONArray rows) {
        savedRows = rows;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (monitor != null) monitor.setResumed(true);
    }

    @Override
    protected void onPause() {
        if (monitor != null) monitor.setResumed(false);
        local.edit().putString("calculator", calc.state().toString())
            .putString("lamps", savedRows == null ? null : savedRows.toString()).apply();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (tab >= CALC) scrollPositions[tab] = scroll.getScrollY();
        out.putInt("tab", tab);
        out.putIntArray("scroll", scrollPositions);
        out.putString("calculator", calc.state().toString());
        out.putString("lamps", savedRows == null ? null : savedRows.toString());
    }

    @Override
    protected void onDestroy() {
        if (monitor != null) monitor.close();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (tab != CALC) show(CALC);
        else super.onBackPressed();
    }

    private static JSONObject parseObject(String source) {
        try { return new JSONObject(source == null ? "" : source); }
        catch (org.json.JSONException ignored) { return new JSONObject(); }
    }

    private static JSONArray parseArray(String source) {
        try { return new JSONArray(source == null ? "" : source); }
        catch (org.json.JSONException ignored) { return null; }
    }
}
