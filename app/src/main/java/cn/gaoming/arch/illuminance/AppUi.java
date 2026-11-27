package cn.gaoming.arch.illuminance;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

final class AppUi {
    static final int BG = 0xff121619;
    static final int SURFACE = 0xff1b2023;
    static final int GOLD = 0xffffcc66;
    static final int SELECTED = 0xff2a2821;
    static final int TEXT = 0xfff1f3f4;
    static final int MUTED = 0xffaab1b8;
    static final int LINE = 0xff323a40;
    static final int BORDER = 0xff6b7580;
    static final int GOOD = 0xff59d886;
    static final int WARN = 0xffffc078;
    static final int ERROR = 0xffff8a83;
    static final int DARK_INPUT = 0xff151a1d;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    final Context context;

    AppUi(Context context) {
        this.context = context;
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    TextView text(CharSequence value, int sp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        view.setLineSpacing(dp(3), 1f);
        return view;
    }

    TextView heading(String value, int sp) {
        TextView view = text(value, sp, TEXT, true);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
        return view;
    }

    TextView number(String value, int sp) {
        TextView view = text(value, sp, GOLD, true);
        view.setFontFeatureSettings("tnum");
        return view;
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    LinearLayout row() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setBaselineAligned(false);
        return view;
    }

    void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(top);
        parent.addView(child, params);
    }

    void weight(LinearLayout parent, View child, int start) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1f);
        params.setMarginStart(dp(start));
        parent.addView(child, params);
    }

    void line(LinearLayout parent, int top) {
        View rule = new View(context);
        rule.setBackgroundColor(LINE);
        rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(1));
        params.topMargin = dp(top);
        parent.addView(rule, params);
    }

    GradientDrawable shape(int fill, int stroke, int width, float corner) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(corner));
        if (width > 0) drawable.setStroke(dp(width), stroke);
        return drawable;
    }

    LinearLayout panel() {
        LinearLayout panel = column();
        panel.setPadding(dp(16), dp(16), dp(16), dp(16));
        panel.setBackground(shape(SURFACE, LINE, 1, 12));
        return panel;
    }

    Button button(String label, boolean primary, View.OnClickListener action) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setTextColor(new ColorStateList(
            new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
            new int[] {MUTED, primary ? BG : TEXT}));
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        button.setStateListAnimator(null);
        button.setBackground(buttonBackground(primary, false));
        button.setOnClickListener(action);
        return button;
    }

    void select(Button button, boolean selected) {
        button.setSelected(selected);
        button.setTextColor(selected ? GOLD : TEXT);
        button.setBackground(buttonBackground(false, selected));
    }

    private RippleDrawable buttonBackground(boolean primary, boolean selected) {
        int fill = primary ? GOLD : selected ? SELECTED : SURFACE;
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {-android.R.attr.state_enabled}, shape(DARK_INPUT, LINE, 1, 8));
        background.addState(new int[] {android.R.attr.state_focused}, selectedSurface(fill,
            primary ? BG : selected ? TEXT : GOLD, 2, selected));
        background.addState(new int[0], selectedSurface(fill, selected ? GOLD : BORDER, primary ? 0 : 1, selected));
        return new RippleDrawable(ColorStateList.valueOf(primary ? 0x24121619 : 0x32ffcc66), background,
            shape(0xffffffff, 0, 0, 8));
    }

    private Drawable selectedSurface(int fill, int stroke, int width, boolean selected) {
        GradientDrawable surface = shape(fill, stroke, width, 8);
        if (!selected) return surface;
        LayerDrawable layered = new LayerDrawable(new Drawable[] {surface, shape(GOLD, 0, 0, 1)});
        layered.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        layered.setLayerWidth(1, dp(3));
        layered.setLayerGravity(1, Gravity.START | Gravity.FILL_VERTICAL);
        layered.setLayerInset(1, dp(5), dp(11), 0, dp(11));
        return layered;
    }

    Field field(String label, String hint, String suffix, boolean integer) {
        return new Field(label, hint, suffix, integer);
    }

    final class Field extends LinearLayout {
        final EditText input;
        final TextView error;
        final LinearLayout box;
        private String unit;

        Field(String label, String hint, String suffix, boolean integer) {
            super(context);
            setOrientation(VERTICAL);
            unit = suffix;
            TextView title = text(label, 15, TEXT, false);
            addView(title, new LayoutParams(MATCH, WRAP));

            box = row();
            box.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams boxParams = new LayoutParams(MATCH, WRAP);
            boxParams.topMargin = dp(7);
            addView(box, boxParams);

            input = new EditText(context);
            input.setId(View.generateViewId());
            title.setLabelFor(input.getId());
            input.setSingleLine(true);
            input.setTextColor(TEXT);
            input.setHintTextColor(MUTED);
            input.setTextSize(16);
            input.setHint(hint);
            input.setInputType(InputType.TYPE_CLASS_NUMBER | (integer ? 0 : InputType.TYPE_NUMBER_FLAG_DECIMAL));
            input.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            input.setBackground(null);
            input.setPadding(dp(11), dp(10), dp(4), dp(10));
            input.setMinHeight(dp(48));
            input.setSelectAllOnFocus(false);
            box.addView(input, new LayoutParams(0, WRAP, 1f));

            if (!unit.isEmpty()) {
                TextView suffixView = text(unit, 13, MUTED, false);
                suffixView.setPadding(dp(5), 0, dp(11), 0);
                suffixView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                title.setContentDescription(label + "，单位 " + unit);
                box.addView(suffixView, new LayoutParams(WRAP, WRAP));
            } else {
                input.setPadding(dp(11), dp(10), dp(11), dp(10));
            }

            error = text("", 13, ERROR, false);
            error.setVisibility(GONE);
            error.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            LayoutParams errorParams = new LayoutParams(MATCH, WRAP);
            errorParams.topMargin = dp(5);
            addView(error, errorParams);
            input.setOnFocusChangeListener((view, focused) -> border());
            border();
        }

        void setError(String message) {
            error.setText(message);
            error.setVisibility(message == null ? GONE : VISIBLE);
            border();
        }

        private void border() {
            int color = error.getVisibility() == VISIBLE ? ERROR : BORDER;
            if (input.hasFocus()) color = GOLD;
            box.setBackground(shape(DARK_INPUT, color, input.hasFocus() ? 2 : 1, 8));
        }
    }

    final class WidthColumn extends LinearLayout {
        WidthColumn() {
            super(context);
            setOrientation(VERTICAL);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = Math.min(View.MeasureSpec.getSize(widthSpec), dp(1160));
            int padding = dp(width >= dp(680) ? 24 : 16);
            if (getPaddingLeft() != padding) setPadding(padding, 0, padding, 0);
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), heightSpec);
        }
    }

    final class Pair extends LinearLayout {
        private boolean initialized;
        private boolean wide;

        Pair(View first, View second) {
            super(context);
            setBaselineAligned(false);
            setGravity(Gravity.TOP);
            addView(first);
            addView(second);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            float fontScale = context.getResources().getConfiguration().fontScale;
            boolean nextWide = MeasureSpec.getSize(widthSpec) >= dp(632) && fontScale < 1.25f;
            if (!initialized || wide != nextWide) {
                initialized = true;
                wide = nextWide;
                setOrientation(wide ? HORIZONTAL : VERTICAL);
                LayoutParams first = new LayoutParams(wide ? 0 : MATCH, WRAP, wide ? 1.07f : 0f);
                LayoutParams second = new LayoutParams(wide ? 0 : MATCH, WRAP, wide ? 1f : 0f);
                if (wide) second.setMarginStart(dp(20));
                else second.topMargin = dp(18);
                getChildAt(0).setLayoutParams(first);
                getChildAt(1).setLayoutParams(second);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    FrameLayout centered(WidthColumn content) {
        FrameLayout frame = new FrameLayout(context);
        frame.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        return frame;
    }

    final class LampGlyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        LampGlyph() {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setBackground(shape(SELECTED, GOLD, 1, 9));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.translate(getWidth() / 2f, getHeight() / 2f);
            float scale = Math.min(getWidth(), getHeight()) / 40f;
            canvas.scale(scale, scale);
            paint.setColor(GOLD);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.45f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            path.reset();
            path.moveTo(-9, 1);
            path.lineTo(-5, -6);
            path.lineTo(5, -6);
            path.lineTo(9, 1);
            path.close();
            canvas.drawPath(path, paint);
            canvas.drawLine(0, -6, 0, -11, paint);
            canvas.drawLine(-4, 5, -6, 9, paint);
            canvas.drawLine(0, 5, 0, 10, paint);
            canvas.drawLine(4, 5, 6, 9, paint);
            canvas.restore();
        }
    }
}
