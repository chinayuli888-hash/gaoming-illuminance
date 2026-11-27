package cn.gaoming.arch.illuminance;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class MixPage {
    interface Host {
        double area();
        double utilization();
        double maintenance();
        void apply(double watts, double efficacy);
        void save(JSONArray rows);
    }

    final View root;
    private final AppUi ui;
    private final Host host;
    private final List<LampRow> rows = new ArrayList<>();
    private final LinearLayout list;
    private final TextView empty, lux, power, flux, efficacy, status;
    private final Button apply;
    private LightingMath.Mix result;

    MixPage(AppUi ui, JSONArray savedRows, Host host) {
        this.ui = ui;
        this.host = host;
        LinearLayout editor = ui.column();
        ui.add(editor, ui.heading("灯具明细", 20), 0);
        list = ui.column();
        ui.add(editor, list, 0);
        empty = ui.text("尚未添加灯具", 15, AppUi.MUTED, false);
        ui.add(editor, empty, 14);
        ui.add(editor, ui.button("添加一种灯具", false, v -> {
            LampRow row = append("", "", "1", "110");
            persist();
            row.name.requestFocus();
        }), 12);

        LinearLayout output = ui.panel();
        ui.add(output, ui.heading("组合平均维持照度", 20), 0);
        lux = ui.number("— lx", 34);
        ui.add(output, lux, 10);
        ui.line(output, 16);
        power = metric(output, "合计输入功率");
        flux = metric(output, "合计光通量");
        efficacy = metric(output, "加权灯具光效");
        status = ui.text("", 14, AppUi.MUTED, false);
        ui.add(output, status, 16);
        apply = ui.button("将组合用于计算", true, v -> {
            if (result == null || result.power <= 0) return;
            InputMethodManager keyboard = (InputMethodManager)
                    ui.context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(v.getWindowToken(), 0);
            host.apply(result.power, result.efficacy);
        });
        ui.add(output, apply, 12);
        root = ui.new Pair(editor, output);

        if (savedRows == null) {
            append("LED 筒灯", "30", "8", "110");
        } else {
            for (int i = 0; i < savedRows.length(); i++) {
                JSONObject saved = savedRows.optJSONObject(i);
                if (saved != null) append(saved.optString("name"), saved.optString("w"),
                        saved.optString("n"), saved.optString("e"));
            }
        }
        refresh();
    }

    private TextView metric(LinearLayout parent, String label) {
        LinearLayout line = ui.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        ui.weight(line, ui.text(label, 15, AppUi.MUTED, false), 0);
        TextView value = ui.text("—", 16, AppUi.TEXT, true);
        value.setGravity(Gravity.END);
        ui.weight(line, value, 8);
        ui.add(parent, line, 12);
        return value;
    }

    private LampRow append(String name, String watts, String count, String efficacy) {
        LampRow row = new LampRow(name, watts, count, efficacy);
        rows.add(row);
        ui.add(list, row.panel, 12);
        renumber();
        return row;
    }

    private void renumber() {
        for (int i = 0; i < rows.size(); i++) {
            String label = "灯具 " + (i + 1);
            LampRow row = rows.get(i);
            row.heading.setText(label);
            row.remove.setContentDescription("删除" + label);
        }
    }

    private final class LampRow {
        final LinearLayout panel = ui.panel();
        final TextView heading;
        final Button remove;
        final EditText name;
        final AppUi.Field watts, count, efficiency;

        LampRow(String savedName, String savedWatts, String savedCount, String savedEfficiency) {
            LinearLayout toolbar = ui.row();
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            heading = ui.heading("", 17);
            ui.weight(toolbar, heading, 0);
            remove = ui.button("删除", false, v -> {
                rows.remove(this);
                list.removeView(panel);
                renumber();
                persist();
            });
            toolbar.addView(remove);
            ui.add(panel, toolbar, 0);

            AppUi.Field nameField = ui.field("灯具名称（选填）", "例如：线性灯", "", false);
            name = nameField.input;
            name.setInputType(InputType.TYPE_CLASS_TEXT);
            name.setSingleLine(true);
            ui.add(panel, nameField, 8);

            watts = ui.field("单灯功率", "0", "W", false);
            count = ui.field("数量", "0", "盏", true);
            efficiency = ui.field("整灯光效", "0", "lm/W", false);
            LinearLayout numeric = ui.row();
            ui.weight(numeric, watts, 0);
            ui.weight(numeric, count, 12);
            ui.add(panel, numeric, 12);
            ui.add(panel, efficiency, 12);
            bind(name, savedName);
            bind(watts.input, savedWatts);
            bind(count.input, savedCount);
            bind(efficiency.input, savedEfficiency);
        }

        JSONObject snapshot() {
            JSONObject state = new JSONObject();
            try {
                state.put("name", name.getText().toString());
                state.put("w", watts.input.getText().toString());
                state.put("n", count.input.getText().toString());
                state.put("e", efficiency.input.getText().toString());
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
            return state;
        }
    }

    private void bind(EditText edit, String savedValue) {
        edit.setText(savedValue);
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { persist(); }
        });
    }

    private void persist() {
        JSONArray snapshot = new JSONArray();
        for (LampRow row : rows) snapshot.put(row.snapshot());
        host.save(snapshot);
        refresh();
    }

    void refresh() {
        result = null;
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        apply.setEnabled(false);
        power.setText("— W");
        flux.setText("— lm");
        efficacy.setText("— lm/W");
        lux.setText("— lx");
        if (rows.isEmpty()) {
            message("添加灯具后即可查看组合结果。", false);
            return;
        }
        double[] watts = new double[rows.size()];
        double[] efficacies = new double[rows.size()];
        int[] counts = new int[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            LampRow row = rows.get(i);
            try {
                watts[i] = Double.parseDouble(row.watts.input.getText().toString());
                counts[i] = Integer.parseInt(row.count.input.getText().toString());
                efficacies[i] = Double.parseDouble(row.efficiency.input.getText().toString());
                if (watts[i] <= 0 || counts[i] <= 0 || efficacies[i] <= 0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException invalid) {
                message("请补全灯具 " + (i + 1) + " 的参数。功率和光效须大于零，数量须为正整数。", true);
                return;
            }
        }
        try {
            result = LightingMath.mix(watts, counts, efficacies);
            power.setText(display(result.power, "W"));
            flux.setText(display(result.flux, "lm"));
            efficacy.setText(display(result.efficacy, "lm/W"));
            apply.setEnabled(result.power > 0);
        } catch (IllegalArgumentException invalid) {
            message(invalid.getMessage(), true);
            return;
        }
        try {
            double area = host.area();
            double cu = host.utilization();
            double mf = host.maintenance();
            lux.setText(display(result.lux(area, cu, mf), "lx"));
            message("面积 " + display(area, "m²") + " · CU " + format(cu) + " · MF " + format(mf), false);
        } catch (IllegalArgumentException invalid) {
            message("请在计算页填写有效面积、利用系数和维护系数，以估算组合照度。", true);
        }
    }

    private void message(String text, boolean warning) {
        status.setText(text);
        status.setTextColor(warning ? AppUi.WARN : AppUi.MUTED);
    }

    private static String display(double value, String unit) {
        return format(value) + " " + unit;
    }

    private static String format(double value) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.CHINA);
        format.setMaximumFractionDigits(2);
        return format.format(value);
    }
}
