package cn.gaoming.arch.illuminance;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class LightPage {
    interface Target { void accept(float lux); }

    final View root;
    private final AppUi ui;
    private final DecimalFormat valueFormat = new DecimalFormat("#,##0.##", new DecimalFormatSymbols(Locale.CHINA));
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
    private final TextView status, source, sampleInfo, max, avg, min, currentRange;
    private final Readout number;
    private final Button run, reset, target;
    private final View dot;
    private final Plot chart;
    private final Scale scale;
    private LightMonitor.Snapshot current;

    LightPage(AppUi ui, LightMonitor monitor, Target onTarget) {
        this.ui = ui;
        LinearLayout instrument = ui.panel();
        LinearLayout top = ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        ui.weight(top, ui.heading("环境照度", 20), 0);
        dot = new View(ui.context);
        dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(dot, new LinearLayout.LayoutParams(ui.dp(7), ui.dp(7)));
        status = ui.text("", 13, AppUi.MUTED, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(ui.dp(6), 0, 0, 0);
        top.addView(status);
        ui.add(instrument, top, 0);

        number = new Readout();
        ui.add(instrument, number, 16);
        source = ui.text("", 13, AppUi.MUTED, false);
        ui.add(instrument, source, 4);
        LinearLayout actions = ui.row();
        run = ui.button("开始测量", true, v -> monitor.setStarted(!monitor.getSnapshot().started));
        reset = ui.button("重置记录", false, v -> monitor.reset());
        ui.weight(actions, run, 0);
        ui.weight(actions, reset, 8);
        ui.add(instrument, actions, 18);
        ui.line(instrument, 18);

        LinearLayout chartTitle = ui.row();
        chartTitle.setGravity(Gravity.CENTER_VERTICAL);
        ui.weight(chartTitle, ui.heading("照度趋势", 16), 0);
        chartTitle.addView(ui.text("最近 60 秒 · lx", 12, AppUi.MUTED, false));
        ui.add(instrument, chartTitle, 16);
        chart = new Plot();
        LinearLayout.LayoutParams plotParams = new LinearLayout.LayoutParams(AppUi.MATCH, ui.dp(138));
        plotParams.topMargin = ui.dp(9);
        instrument.addView(chart, plotParams);

        LinearLayout details = ui.column();
        LinearLayout session = ui.panel();
        ui.add(session, ui.heading("本轮测量", 18), 0);
        sampleInfo = ui.text("", 13, AppUi.MUTED, false);
        ui.add(session, sampleInfo, 7);
        LinearLayout metrics = new Metrics();
        min = metric(metrics, "最小值", 0);
        avg = metric(metrics, "平均值", 6);
        max = metric(metrics, "最大值", 6);
        ui.add(session, metrics, 17);
        ui.line(session, 16);
        currentRange = ui.text("照度量级", 14, AppUi.TEXT, true);
        ui.add(session, currentRange, 13);
        scale = new Scale();
        session.addView(scale, new LinearLayout.LayoutParams(AppUi.MATCH, ui.dp(29) + Math.round(sp(13))));
        target = ui.button("将读数用于目标照度", false, v -> {
            if (current != null && current.hasReading && current.latestLux > 0) onTarget.accept(current.latestLux);
        });
        ui.add(session, target, 12);
        ui.add(details, session, 0);
        LinearLayout guide = ui.panel();
        ui.add(guide, ui.heading("现场测量提示", 16), 0);
        ui.add(guide, ui.text("将手机平放于待测工作面，光感窗口朝上。移开手指和身体的阴影，待读数稳定后记录。", 14, AppUi.MUTED, false), 8);
        ui.add(guide, ui.text("手机读数用于现场估测。工程验收请使用经校准的照度计。", 13, AppUi.MUTED, false), 9);
        ui.add(details, guide, 12);
        root = ui.new Pair(instrument, details);
        render(monitor.getSnapshot());
    }

    private TextView metric(LinearLayout row, String name, int space) {
        LinearLayout col = ui.column();
        ui.add(col, ui.text(name + " · lx", 12, AppUi.MUTED, false), 0);
        TextView result = ui.text("—", 19, AppUi.TEXT, true);
        result.setFontFeatureSettings("tnum");
        ui.add(col, result, 5);
        ui.weight(row, col, space);
        return result;
    }

    void render(LightMonitor.Snapshot s) {
        boolean stateChanged = current == null || current.active != s.active || current.stale != s.stale
                || current.hasReading != s.hasReading || current.started != s.started
                || !current.status.equals(s.status);
        current = s;
        if (stateChanged) {
            int stateColor = s.active ? (s.stale || !s.hasReading ? AppUi.WARN : AppUi.GOOD) : AppUi.MUTED;
            dot.setBackground(ui.shape(stateColor, 0, 0, 4));
            status.setText(!s.available ? "无传感器" : s.active ? (s.stale ? "读数保持" : s.hasReading ? "测量中" : "等待读数")
                    : s.started ? "未在采集" : s.hasReading ? "已暂停" : "待测量");
            status.setTextColor(stateColor);
            run.setEnabled(s.available);
            run.setText(s.started ? "暂停测量" : s.hasReading ? "继续测量" : "开始测量");
            reset.setEnabled(s.hasReading);
        }
        target.setEnabled(s.hasReading && s.latestLux > 0);
        String reading = format(s.latestLux);
        number.showValue(reading);
        set(source, !s.available ? "此设备未提供环境光照传感器。" : s.status + " · " + s.sensorName);
        set(sampleInfo, s.hasReading ? s.count + " 次采样  ·  最近 " + clockFormat.format(new Date(s.latestWallTimeMs))
                : "0 次采样");
        set(min, format(s.minLux));
        set(avg, format(s.averageLux));
        set(max, format(s.maxLux));
        set(currentRange, s.hasReading ? "照度量级  ·  " + magnitude(s.latestLux) : "照度量级");
        chart.invalidate();
        scale.invalidate();
        String description = "最近一分钟，暂无测量数据";
        if (s.historyLux.length > 0) {
            float low = s.historyLux[0], high = low;
            for (float value : s.historyLux) {
                low = Math.min(low, value);
                high = Math.max(high, value);
            }
            description = "最近一分钟趋势，曲线范围 " + format(low) + " 至 " + format(high) + " 勒克斯";
        }
        if (!description.contentEquals(chart.getContentDescription() == null ? "" : chart.getContentDescription())) {
            chart.setContentDescription(description);
        }
    }

    private float sp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value,
                ui.context.getResources().getDisplayMetrics());
    }

    /** Keep the unit attached and size the entire measured string to the available width. */
    private final class Readout extends TextView {
        private String shown;
        private final android.text.TextPaint measuring = new android.text.TextPaint();

        Readout() {
            super(ui.context);
            setTextColor(AppUi.GOLD);
            setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            setFontFeatureSettings("tnum");
            setIncludeFontPadding(false);
            setSingleLine(true);
        }

        void showValue(String value) {
            if (value.equals(shown)) return;
            shown = value;
            SpannableString label = new SpannableString(value + "  lx");
            label.setSpan(new RelativeSizeSpan(0.4f), value.length(), label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            setText(label);
            setContentDescription("—".equals(value) ? "环境照度，暂无读数" : "环境照度 " + value + " 勒克斯");
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            float desiredSize = sp(58);
            int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            if (width > 2 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                measuring.set(getPaint());
                measuring.setTextSize(desiredSize);
                float desiredWidth = Layout.getDesiredWidth(getText(), measuring);
                if (desiredWidth > width - 2) desiredSize *= (width - 2) / desiredWidth;
            }
            if (Math.abs(getTextSize() - desiredSize) > 0.1f) {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, desiredSize);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Switch to label/value rows whenever the actual texts exceed a three-column layout. */
    private final class Metrics extends LinearLayout {
        private Boolean stacked;

        Metrics() {
            super(ui.context);
            setBaselineAligned(false);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int cellWidth = (MeasureSpec.getSize(widthSpec) - 2 * ui.dp(6)) / 3;
            boolean stack = false;
            for (int i = 0; i < getChildCount(); i++) {
                LinearLayout cell = (LinearLayout) getChildAt(i);
                for (int j = 0; j < cell.getChildCount(); j++) {
                    TextView text = (TextView) cell.getChildAt(j);
                    if (Layout.getDesiredWidth(text.getText(), text.getPaint()) + 2 > cellWidth) stack = true;
                }
            }
            if (stacked == null || stack != stacked) {
                stacked = stack;
                setOrientation(stack ? VERTICAL : HORIZONTAL);
                for (int i = 0; i < getChildCount(); i++) {
                    LinearLayout cell = (LinearLayout) getChildAt(i);
                    LayoutParams cellParams = new LayoutParams(stack ? AppUi.MATCH : 0, AppUi.WRAP, stack ? 0f : 1f);
                    if (i > 0) {
                        if (stack) cellParams.topMargin = ui.dp(9);
                        else cellParams.setMarginStart(ui.dp(6));
                    }
                    cell.setLayoutParams(cellParams);
                    cell.setOrientation(stack ? HORIZONTAL : VERTICAL);
                    cell.setGravity(stack ? Gravity.CENTER_VERTICAL : Gravity.TOP);
                    cell.getChildAt(0).setLayoutParams(new LayoutParams(stack ? 0 : AppUi.MATCH, AppUi.WRAP, stack ? 1f : 0f));
                    LayoutParams valueParams = new LayoutParams(stack ? AppUi.WRAP : AppUi.MATCH, AppUi.WRAP);
                    if (!stack) valueParams.topMargin = ui.dp(5);
                    cell.getChildAt(1).setLayoutParams(valueParams);
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private static void set(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private String format(float value) {
        if (Float.isNaN(value)) return "—";
        if (value >= 10_000_000f) return String.format(Locale.ROOT, "%.2e", value);
        if (value > 0 && value < 0.01f) return "<0.01";
        return valueFormat.format(value);
    }

    private String magnitude(float value) {
        if (value < 10) return "低于 10 lx";
        if (value < 100) return "10–100 lx";
        if (value < 1_000) return "100–1,000 lx";
        if (value < 10_000) return "1,000–10,000 lx";
        return "10,000 lx 及以上";
    }

    private final class Plot extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path trace = new Path();

        Plot() { super(ui.context); }

        private String label(double value) {
            if (value >= 1e7) return String.format(Locale.ROOT, "%.0e", value);
            if (value >= 1000) return valueFormat.format(value / 1000) + "k";
            return valueFormat.format(value);
        }

        @Override protected void onDraw(Canvas c) {
            if (current == null) return;
            float[] values = current.historyLux;
            long[] times = current.historyElapsedMs;
            double peak = 10;
            for (float value : values) peak = Math.max(peak, value);
            double power = Math.pow(10, Math.floor(Math.log10(peak)));
            double n = peak / power;
            double ceiling = (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * power;
            p.setStyle(Paint.Style.FILL);
            p.setStrokeWidth(ui.dp(1));
            p.setTextSize(sp(10));
            float left = Math.max(ui.dp(30), Math.max(p.measureText(label(ceiling)),
                    p.measureText(label(ceiling / 2))) + ui.dp(8));
            float right = getWidth() - ui.dp(5);
            float top = p.getTextSize(), bottom = getHeight() - (p.getTextSize() + ui.dp(12));
            if (right <= left || bottom <= top) return;
            p.setTextAlign(Paint.Align.RIGHT);
            for (int i = 0; i < 5; i++) {
                float y = bottom - i * (bottom - top) / 4f;
                p.setColor(AppUi.LINE);
                c.drawLine(left, y, right, y, p);
                if (i % 2 == 0) {
                    p.setColor(AppUi.MUTED);
                    c.drawText(label(ceiling * i / 4), left - ui.dp(5), y + ui.dp(3), p);
                }
            }
            for (int i = 0; i <= 6; i++) {
                float x = left + i * (right - left) / 6f;
                p.setColor(AppUi.LINE);
                c.drawLine(x, top, x, bottom, p);
            }
            p.setColor(AppUi.MUTED);
            p.setTextAlign(Paint.Align.LEFT);
            float baseline = bottom + p.getTextSize() + ui.dp(4);
            c.drawText("−60 s", left, baseline, p);
            p.setTextAlign(Paint.Align.CENTER);
            if (right - left > p.measureText("末次采样") * 3.6f) {
                c.drawText("−30 s", (left + right) / 2, baseline, p);
            }
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(current.active || !current.hasReading ? "现在" : "末次采样", right, baseline, p);
            if (values.length == 0) {
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(sp(12));
                String msg = !current.available ? "无传感器数据" : !current.hasReading ? "等待测量数据" : "近一分钟暂无新采样";
                float x = (left + right) / 2, y = (top + bottom) / 2;
                float half = p.measureText(msg) / 2 + ui.dp(8);
                p.setColor(AppUi.SURFACE);
                float centerBaseline = y - (p.ascent() + p.descent()) / 2;
                c.drawRect(x - half, centerBaseline + p.ascent(), x + half, centerBaseline + p.descent(), p);
                p.setColor(AppUi.MUTED);
                c.drawText(msg, x, centerBaseline, p);
                return;
            }
            long end = current.active ? SystemClock.elapsedRealtime() : current.latestElapsedMs;
            long start = end - LightMonitor.HISTORY_MS;
            float x = 0, y = 0;
            trace.reset();
            p.setColor(AppUi.GOLD);
            for (int i = 0; i < values.length; i++) {
                x = left + Math.max(0f, Math.min(1f, (times[i] - start) / (float) LightMonitor.HISTORY_MS)) * (right - left);
                y = bottom - (float) (values[i] / ceiling) * (bottom - top);
                if (i == 0 || times[i] - times[i - 1] > 5_000) {
                    trace.moveTo(x, y);
                    c.drawCircle(x, y, ui.dp(1.6f), p);
                } else trace.lineTo(x, y);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(ui.dp(2));
            p.setStrokeJoin(Paint.Join.ROUND);
            c.drawPath(trace, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, ui.dp(3), p);
        }
    }

    private final class Scale extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] ticks = {"1", "10", "100", "1k", "10k", "100k lx"};

        Scale() {
            super(ui.context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            if (current == null) return;
            float left = ui.dp(4), right = getWidth() - ui.dp(4);
            float y = ui.dp(15);
            paint.setStrokeWidth(ui.dp(2));
            paint.setColor(AppUi.BORDER);
            c.drawLine(left, y, right, y, paint);
            if (current.hasReading) {
                float fraction = (float) Math.max(0, Math.min(1, Math.log10(Math.max(1, current.displayLux)) / 5));
                float x = left + fraction * (right - left);
                paint.setColor(AppUi.GOLD);
                c.drawLine(left, y, x, y, paint);
                c.drawCircle(x, y, ui.dp(4), paint);
            }
            paint.setTextSize(sp(10));
            paint.setStrokeWidth(ui.dp(1));
            paint.setColor(AppUi.MUTED);
            for (int i = 0; i < ticks.length; i++) {
                float x = left + i * (right - left) / (ticks.length - 1);
                c.drawLine(x, y + ui.dp(4), x, y + ui.dp(8), paint);
                boolean crowded = (right - left) / 5 < paint.measureText("100k lx") + ui.dp(6);
                if (crowded && i != 0 && i != 2 && i != ticks.length - 1) continue;
                paint.setTextAlign(i == 0 ? Paint.Align.LEFT : i == ticks.length - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                c.drawText(ticks[i], x, y + paint.getTextSize() + ui.dp(10), paint);
            }
        }
    }
}
