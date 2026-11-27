package cn.gaoming.arch.illuminance;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Rect;
import android.text.Editable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

final class CalcPage {
    private static final int FLUX = 0;
    private static final int POWER = 1;
    private static final int REVERSE = 2;
    private static final String[] MODES = {"按光通量", "按功率", "反算功率"};
    private static final String[] COMMON = {"area", "target", "cu", "mf"};

    final View root;
    private final AppUi ui;
    private final Runnable hideKeyboard;
    private final Map<String, AppUi.Field> fields = new LinkedHashMap<>();
    private final Button[] modes = new Button[MODES.length];
    private final Button run;
    private final Button copy;
    private final TextView title;
    private final TextView number;
    private final Button targetToggle;
    private final Button presets;
    private final Button factorToggle;
    private final LinearLayout factors;
    private boolean targetExpanded;
    private boolean factorsExpanded;
    private final TextView status;
    private final TextView extension;
    private final LinearLayout result;
    private final LinearLayout details;
    private final JSONObject custom;
    private int mode;
    private JSONObject calculated;
    private Estimate estimate;
    private boolean repainting;

    CalcPage(AppUi ui, JSONObject saved, Runnable hideKeyboard) {
        this.ui = ui;
        this.hideKeyboard = hideKeyboard;
        mode = Math.max(FLUX, Math.min(REVERSE, saved.optInt("mode", FLUX)));
        targetExpanded = saved.optBoolean("targetExpanded");
        factorsExpanded = saved.optBoolean("factorsExpanded");
        JSONObject inputs = saved.optJSONObject("inputs");
        if (inputs == null) inputs = new JSONObject();
        JSONObject storedCustom = saved.optJSONObject("custom");
        custom = storedCustom == null ? new JSONObject() : storedCustom;

        LinearLayout input = ui.column();
        ui.add(input, ui.heading("计算参数", 18), 0);
        LinearLayout modePicker = ui.row();
        for (int i = 0; i < MODES.length; i++) {
            final int selection = i;
            modes[i] = ui.button(MODES[i], false, view -> selectMode(selection));
            ui.weight(modePicker, modes[i], i == 0 ? 0 : 6);
        }
        ui.add(input, modePicker, 12);

        LinearLayout space = ui.panel();
        ui.add(space, ui.heading("空间参数", 16), 0);
        field(space, inputs, "area", "空间面积", "输入面积", "m²", false, "");
        field(space, inputs, "target", "目标照度", "可选", "lx", false, "");
        presets = ui.button("选用场景参考值", false, view -> showPresets());
        ui.add(space, presets, 10);
        targetToggle = ui.button("设置目标或选用场景", false, view -> {
            targetExpanded = !targetExpanded;
            updateMode();
        });
        ui.add(space, targetToggle, 10);
        ui.add(input, space, 14);

        LinearLayout light = ui.panel();
        ui.add(light, ui.heading("灯具参数", 16), 0);
        field(light, inputs, "lumens", "单灯光通量", "输入光通量", "lm", false, "");
        field(light, inputs, "lamps", "灯具数量", "输入数量", "盏", true, "");
        field(light, inputs, "power", "装机总功率", "输入总功率", "W", false, "600");
        field(light, inputs, "eff", "灯具光效", "输入光效", "lm/W", false, "110");
        field(light, inputs, "unitPower", "单灯功率", "可选", "W", false, "30");
        factorToggle = ui.button("展开计算系数", false, view -> {
            factorsExpanded = !factorsExpanded;
            updateFactors();
        });
        ui.add(light, factorToggle, 12);
        factors = ui.column();
        LinearLayout coefficients = ui.row();
        AppUi.Field cu = newField(inputs, "cu", "利用系数", "0–1", "", false, "0.60");
        AppUi.Field mf = newField(inputs, "mf", "维护系数", "0–1", "", false, "0.80");
        ui.weight(coefficients, cu, 0);
        ui.weight(coefficients, mf, 10);
        ui.add(factors, coefficients, 13);
        ui.add(factors, ui.text("0.60 与 0.80 沿用原版算例，请按项目条件调整。", 12, AppUi.MUTED, false), 10);
        ui.add(light, factors, 0);
        ui.add(input, light, 12);

        run = ui.button("计算", true, view -> calculate());
        ui.add(input, run, 14);
        mf.input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        mf.input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            calculate();
            return true;
        });

        result = ui.panel();
        title = ui.heading("", 18);
        ui.add(result, title, 0);
        number = ui.number("—", 44);
        ui.add(result, number, 15);
        status = ui.text("", 14, AppUi.MUTED, true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.add(result, status, 9);
        ui.line(result, 15);
        details = ui.column();
        ui.add(result, details, 12);
        extension = ui.text("估算用于方案比较，取值应结合灯具资料与项目条件。", 12, AppUi.MUTED, false);
        ui.add(result, extension, 13);
        copy = ui.button("复制本次计算", false, view -> copyReport());
        ui.add(result, copy, 14);
        root = ui.new Pair(input, result);

        calculated = saved.optJSONObject("calculated");
        if (calculated != null && calculated.optInt("mode", -1) == mode) {
            try { estimate = estimate(calculated); }
            catch (IllegalArgumentException ignored) { calculated = null; }
        }
        updateMode();
        render();
    }

    private void field(LinearLayout parent, JSONObject inputs, String key, String label, String hint,
                       String suffix, boolean integer, String initial) {
        ui.add(parent, newField(inputs, key, label, hint, suffix, integer, initial), 12);
    }

    private AppUi.Field newField(JSONObject inputs, String key, String label, String hint,
                                 String suffix, boolean integer, String initial) {
        AppUi.Field field = ui.field(label, hint, suffix, integer);
        fields.put(key, field);
        field.input.setText(inputs.optString(key, initial));
        field.input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.setError(null);
                if (!repainting && estimate != null && active(key)) render();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        return field;
    }

    private void selectMode(int next) {
        if (next == mode) return;
        hideKeyboard.run();
        mode = next;
        calculated = null;
        estimate = null;
        for (AppUi.Field field : fields.values()) field.setError(null);
        updateMode();
        render();
    }

    private void updateMode() {
        for (int index = 0; index < modes.length; index++) ui.select(modes[index], index == mode);
        for (Map.Entry<String, AppUi.Field> field : fields.entrySet()) {
            field.getValue().setVisibility(active(field.getKey()) ? View.VISIBLE : View.GONE);
        }
        boolean showTarget = mode != FLUX || targetExpanded || !value("target").isEmpty();
        fields.get("target").setVisibility(showTarget ? View.VISIBLE : View.GONE);
        fields.get("target").input.setHint(mode == REVERSE ? "输入目标照度" : "可选");
        presets.setVisibility(showTarget ? View.VISIBLE : View.GONE);
        targetToggle.setVisibility(mode == FLUX && value("target").isEmpty() ? View.VISIBLE : View.GONE);
        targetToggle.setText(showTarget ? "收起目标设置" : "设置目标或选用场景");
        updateFactors();
    }

    private void updateFactors() {
        factors.setVisibility(factorsExpanded ? View.VISIBLE : View.GONE);
        factorToggle.setText(factorsExpanded ? "收起计算系数" : "计算系数 · " + factorSummary());
    }

    private String factorSummary() {
        String cu = value("cu");
        String mf = value("mf");
        if (cu.isEmpty() || mf.isEmpty() || cu.length() > 6 || mf.length() > 6) return "待复核";
        return cu + " / " + mf;
    }

    private boolean active(String key) {
        for (String name : COMMON) if (name.equals(key)) return true;
        switch (mode) {
            case FLUX: return key.equals("lumens") || key.equals("lamps");
            case POWER: return key.equals("power") || key.equals("eff") || key.equals("unitPower");
            case REVERSE: return key.equals("eff") || key.equals("unitPower");
            default: return false;
        }
    }

    private void calculate() {
        AppUi.Field firstInvalid = null;
        for (Map.Entry<String, AppUi.Field> entry : fields.entrySet()) {
            String key = entry.getKey();
            if (!active(key)) continue;
            AppUi.Field field = entry.getValue();
            String message = errorFor(key, value(key));
            field.setError(message);
            if (message != null && firstInvalid == null) firstInvalid = field;
        }
        if (firstInvalid != null) {
            if (firstInvalid == fields.get("cu") || firstInvalid == fields.get("mf")) {
                factorsExpanded = true;
                updateFactors();
            }
            status.setText(estimate == null ? "请检查标红字段后再计算" : "请检查标红字段，当前显示上次结果");
            status.setTextColor(AppUi.ERROR);
            firstInvalid.input.requestFocus();
            firstInvalid.requestRectangleOnScreen(new Rect(0, 0, firstInvalid.getWidth(), firstInvalid.getHeight()));
            return;
        }

        JSONObject snapshot = currentInputs(true);
        put(snapshot, "mode", mode);
        try {
            Estimate next = estimate(snapshot);
            estimate = next;
            calculated = snapshot;
            hideKeyboard.run();
            render();
            result.post(() -> title.requestRectangleOnScreen(new Rect(0, 0, title.getWidth(), ui.dp(135))));
        } catch (IllegalArgumentException error) {
            status.setText("计算失败。请检查输入后重试。\n" + error.getMessage());
            status.setTextColor(AppUi.ERROR);
        }
    }

    private String errorFor(String key, String text) {
        boolean optional = (key.equals("target") && mode != REVERSE) || key.equals("unitPower");
        if (text.isEmpty()) return optional ? null : "请输入此项数值";
        double number = parse(text);
        if (Double.isNaN(number) || Double.isInfinite(number)) return "请输入有效数字";
        if (key.equals("cu") || key.equals("mf")) {
            return number > 0 && number <= 1 ? null : "请输入大于 0 且不超过 1 的数值";
        }
        boolean nonnegative = key.equals("power") || key.equals("lumens") || key.equals("lamps") || optional;
        if (number < 0 || (!nonnegative && number == 0)) return nonnegative ? "数值不能小于 0" : "请输入大于 0 的数值";
        if (key.equals("lamps") && (number != Math.rint(number) || number > Integer.MAX_VALUE)) {
            return "请输入有效的整数盏数";
        }
        return number > 1_000_000_000d ? "数值超出支持范围" : null;
    }

    private void render() {
        boolean stale = estimate != null && !matchesCalculation();
        title.setText(mode == REVERSE ? "估算所需总功率" : "估算平均照度");
        String reading = estimate == null ? "—" : format(estimate.primary);
        String suffix = mode == REVERSE ? "W" : "lx";
        SpannableString readout = new SpannableString(reading + " " + suffix);
        readout.setSpan(new RelativeSizeSpan(16f / 44f), reading.length(), readout.length(), 0);
        readout.setSpan(new ForegroundColorSpan(AppUi.MUTED), reading.length(), readout.length(), 0);
        number.setText(readout);
        number.setTextColor(stale ? AppUi.MUTED : AppUi.GOLD);
        status.setText(estimate == null ? "填写参数后查看结果"
            : stale ? "参数已修改，请重新计算 · 上次结果" : "已计算");
        status.setTextColor(estimate == null ? AppUi.MUTED : stale ? AppUi.WARN : AppUi.GOOD);
        run.setText(estimate == null ? "计算" : "重新计算");
        details.removeAllViews();
        if (estimate == null) {
            ui.add(details, ui.text("计算后显示采用的参数、计算口径和结果明细。", 14, AppUi.MUTED, false), 0);
        } else {
            if (!estimate.metrics.isEmpty()) {
                for (Map.Entry<String, String> metric : estimate.metrics.entrySet()) {
                    LinearLayout item = ui.row();
                    item.setGravity(Gravity.CENTER_VERTICAL);
                    ui.weight(item, ui.text(metric.getKey(), 14, AppUi.MUTED, false), 0);
                    TextView output = ui.text(metric.getValue(), 14, AppUi.TEXT, true);
                    output.setFontFeatureSettings("tnum");
                    item.addView(output, new LinearLayout.LayoutParams(AppUi.WRAP, AppUi.WRAP));
                    ui.add(details, item, 0);
                    ui.line(details, 9);
                    item.setPadding(0, ui.dp(8), 0, 0);
                }
            }
            ui.add(details, ui.heading("本次参数", 15), 15);
            ui.add(details, ui.text(estimate.parameters, 13, AppUi.MUTED, false), 7);
            ui.add(details, ui.heading("计算口径", 15), 13);
            ui.add(details, ui.text(estimate.formula, 13, AppUi.MUTED, false), 7);
        }
        copy.setVisibility(estimate == null ? View.GONE : View.VISIBLE);
        copy.setText(stale ? "复制上次结果" : "复制本次计算");
    }

    private boolean matchesCalculation() {
        if (calculated == null || mode != calculated.optInt("mode", -1)) return false;
        for (String key : fields.keySet()) {
            if (active(key) && !value(key).equals(calculated.optString(key))) return false;
        }
        return true;
    }

    private Estimate estimate(JSONObject values) {
        int kind = values.optInt("mode", FLUX);
        double area = require(values, "area");
        double target = optional(values, "target");
        double cu = require(values, "cu");
        double mf = require(values, "mf");
        Estimate result = new Estimate(kind == REVERSE ? "估算所需总功率" : "估算平均照度",
            kind == REVERSE ? "W" : "lx");
        String room = "面积 " + format(area) + " m² · 利用系数 " + format(cu)
            + " · 维护系数 " + format(mf);
        if (target > 0) room += "\n目标照度 " + format(target) + " lx";

        if (kind == FLUX) {
            double lm = require(values, "lumens");
            int counts = (int) require(values, "lamps");
            result.primary = LightingMath.fromLumens(area, lm, counts, cu, mf);
            result.metrics.put("总光通量", format(lm * counts) + " lm");
            result.parameters = room + "\n单灯 " + format(lm) + " lm × " + counts + " 盏";
            result.formula = "E = Φ × N × CU × MF ÷ A\n"
                + format(lm) + " × " + counts + " × " + format(cu) + " × " + format(mf) + " ÷ " + format(area);
        } else {
            boolean reverse = kind == REVERSE;
            double power = reverse ? 0 : require(values, "power");
            double eff = require(values, "eff");
            double single = optional(values, "unitPower");
            LightingMath.Result computed = LightingMath.calculate(reverse, area, target, power, eff, cu, mf, single);
            result.primary = reverse ? computed.power : computed.lux;
            if (reverse) result.metrics.put("目标照度", format(target) + " lx");
            result.metrics.put("功率密度", format(computed.lpd) + " W/m²");
            result.metrics.put("总光通量", format(computed.flux) + " lm");
            if (!reverse && target > 0) result.metrics.put("目标理论功率", format(computed.requiredPower) + " W");
            if (computed.count > 0) {
                result.metrics.put("估算灯具数量（向上取整）", computed.count + " 盏");
                result.metrics.put("取整后总功率", format(computed.roundedPower) + " W");
                result.metrics.put("取整后平均照度", format(computed.roundedLux) + " lx");
            }
            result.parameters = room + (reverse ? "" : "\n总功率 " + format(power) + " W")
                + " · 光效 " + format(eff) + " lm/W"
                + (single > 0 ? " · 单灯 " + format(single) + " W" : "");
            result.formula = reverse ? "P = E × A ÷ (η × CU × MF)\n"
                + format(target) + " × " + format(area) + " ÷ (" + format(eff) + " × " + format(cu) + " × " + format(mf) + ")"
                : "E = P × η × CU × MF ÷ A\n"
                + format(power) + " × " + format(eff) + " × " + format(cu) + " × " + format(mf) + " ÷ " + format(area);
        }

        if (target > 0 && kind != REVERSE) {
            double difference = result.primary - target;
            result.metrics.put("相对目标", format(result.primary / target * 100) + "%");
            result.metrics.put("与目标差值", (difference > 0 ? "+" : "") + format(difference) + " lx");
        }
        return result;
    }

    private void showPresets() {
        hideKeyboard.run();
        ArrayList<String> categories = new ArrayList<>(LightingMath.PRESETS.keySet());
        categories.add("自定义场景");
        new AlertDialog.Builder(ui.context)
            .setTitle("场景参考值")
            .setItems(categories.toArray(new String[0]), (dialog, which) -> {
                String category = categories.get(which);
                if (LightingMath.PRESETS.containsKey(category)) showCategory(category);
                else showCustom();
            })
            .setPositiveButton("关闭", null)
            .show();
    }

    private void showCategory(String name) {
        Map<String, Integer> group = LightingMath.PRESETS.get(name);
        if (group == null) return;
        ArrayList<String> names = new ArrayList<>(group.keySet());
        String[] labels = new String[names.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = names.get(i) + "  ·  " + group.get(names.get(i)) + " lx";
        new AlertDialog.Builder(ui.context)
            .setTitle(name + " · 方案参考")
            .setItems(labels, (dialog, which) -> applyTarget(group.get(names.get(which)), names.get(which)))
            .setNegativeButton("返回", (dialog, which) -> showPresets())
            .show();
    }

    private void showCustom() {
        ArrayList<String> names = new ArrayList<>();
        Iterator<String> keys = custom.keys();
        while (keys.hasNext()) names.add(keys.next());
        String[] labels = new String[names.size()];
        for (int i = 0; i < labels.length; i++) {
            String name = names.get(i);
            labels[i] = name + "  ·  " + format(custom.optDouble(name)) + " lx";
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(ui.context).setTitle("自定义场景")
            .setPositiveButton("保存当前目标", (d, which) -> savePreset())
            .setNegativeButton("返回", (d, which) -> showPresets());
        if (labels.length == 0) dialog.setMessage("填写目标照度后，可保存为自定义场景。");
        else dialog.setItems(labels, (d, which) -> applyTarget(custom.optDouble(names.get(which)), names.get(which)))
                .setNeutralButton("删除", (d, which) -> removePreset(names));
        dialog.show();
    }

    private void savePreset() {
        double target = parse(value("target"));
        if (!(target > 0 && target <= 1_000_000_000d)) {
            AppUi.Field field = fields.get("target");
            field.setError("请先输入大于 0 的目标照度");
            field.input.requestFocus();
            return;
        }
        LinearLayout container = ui.column();
        container.setPadding(ui.dp(24), 0, ui.dp(24), 0);
        EditText name = new EditText(ui.context);
        name.setSingleLine();
        name.setHint("场景名称");
        ui.add(container, name, 0);
        AlertDialog dialog = new AlertDialog.Builder(ui.context).setTitle("保存为自定义场景")
            .setMessage("目标照度 " + format(target) + " lx。同名场景将更新。")
            .setView(container).setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(view -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String label = name.getText().toString().trim();
            if (label.isEmpty() || label.length() > 40) {
                name.setError("请输入 1–40 字的场景名称");
                return;
            }
            put(custom, label, target);
            dialog.dismiss();
            Toast.makeText(ui.context, "已保存自定义场景", Toast.LENGTH_SHORT).show();
        }));
        dialog.show();
    }

    private void removePreset(ArrayList<String> names) {
        new AlertDialog.Builder(ui.context).setTitle("删除自定义场景")
            .setItems(names.toArray(new String[0]), (d, which) -> {
                String name = names.get(which);
                new AlertDialog.Builder(ui.context).setTitle("删除「" + name + "」？")
                    .setPositiveButton("删除", (dialog, button) -> {
                        custom.remove(name);
                        showCustom();
                    }).setNegativeButton("取消", (dialog, button) -> showCustom()).show();
            }).setNegativeButton("返回", (d, which) -> showCustom()).show();
    }

    void useAsTarget(float lux) {
        if (lux > 0) applyTarget(lux, "现场读数");
    }

    private void applyTarget(double target, String source) {
        if (!(target > 0 && target <= 1_000_000_000d)) return;
        targetExpanded = true;
        fields.get("target").input.setText(decimal(target));
        updateMode();
        Toast.makeText(ui.context, source + "已填入目标照度", Toast.LENGTH_SHORT).show();
    }

    void applyMix(double watts, double efficacy) {
        selectMode(POWER);
        repainting = true;
        fields.get("power").input.setText(decimal(watts));
        fields.get("eff").input.setText(decimal(efficacy));
        fields.get("unitPower").input.setText("");
        repainting = false;
        render();
        Toast.makeText(ui.context, "已填入混合灯具总功率与加权光效", Toast.LENGTH_SHORT).show();
    }

    double area() { return parse(value("area")); }
    double utilization() { return parse(value("cu")); }
    double maintenance() { return parse(value("mf")); }

    JSONObject state() {
        JSONObject state = new JSONObject();
        put(state, "mode", mode);
        put(state, "targetExpanded", targetExpanded);
        put(state, "factorsExpanded", factorsExpanded);
        put(state, "inputs", currentInputs(false));
        put(state, "custom", custom);
        if (calculated != null) put(state, "calculated", calculated);
        return state;
    }

    private JSONObject currentInputs(boolean activeOnly) {
        JSONObject values = new JSONObject();
        for (String key : fields.keySet()) {
            if (!activeOnly || active(key)) put(values, key, value(key));
        }
        return values;
    }

    private String value(String key) {
        return fields.get(key).input.getText().toString().trim();
    }

    private void copyReport() {
        if (estimate == null) return;
        ClipboardManager clipboard = (ClipboardManager) ui.context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        String appName = ui.context.getString(R.string.app_name);
        StringBuilder note = new StringBuilder(ui.context.getString(R.string.app_name_with_version, appName))
            .append('\n');
        if (!matchesCalculation()) note.append("上次结果\n");
        note.append(estimate.title).append("  ").append(format(estimate.primary)).append(" ").append(estimate.unit).append("\n");
        for (Map.Entry<String, String> row : estimate.metrics.entrySet()) {
            note.append(row.getKey()).append("  ").append(row.getValue()).append("\n");
        }
        note.append("\n本次参数\n").append(estimate.parameters)
            .append("\n\n计算口径\n").append(estimate.formula)
            .append("\n\n用于方案估算。© 2026 高明建筑");
        clipboard.setPrimaryClip(ClipData.newPlainText(appName, note.toString()));
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ui.context, "已复制计算结果", Toast.LENGTH_SHORT).show();
    }

    private static double parse(String value) {
        try { return Double.parseDouble(value.trim().replace(',', '.').replace('，', '.')); }
        catch (NumberFormatException error) { return Double.NaN; }
    }

    private static double require(JSONObject values, String key) {
        double result = parse(values.optString(key));
        if (Double.isNaN(result) || Double.isInfinite(result)) throw new IllegalArgumentException("请填写有效的数值");
        return result;
    }

    private static double optional(JSONObject values, String key) {
        return values.optString(key).isEmpty() ? 0 : require(values, key);
    }

    static String format(double number) {
        NumberFormat formatter = NumberFormat.getNumberInstance(Locale.CHINA);
        formatter.setMaximumFractionDigits(2);
        if (Math.abs(number) > 0 && Math.abs(number) < 0.005 || Math.abs(number) >= 1_000_000_000_000d) {
            return String.format(Locale.CHINA, "%.2e", number);
        }
        return formatter.format(number);
    }

    private static String decimal(double number) {
        return BigDecimal.valueOf(number).setScale(6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static void put(JSONObject json, String key, Object value) {
        try { json.put(key, value); }
        catch (JSONException error) { throw new IllegalArgumentException("数据超出可保存范围", error); }
    }

    private static final class Estimate {
        final String title;
        final String unit;
        final Map<String, String> metrics = new LinkedHashMap<>();
        double primary;
        String parameters;
        String formula;

        Estimate(String title, String unit) {
            this.title = title;
            this.unit = unit;
        }
    }
}
