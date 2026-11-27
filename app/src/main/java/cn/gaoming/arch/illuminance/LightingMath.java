package cn.gaoming.arch.illuminance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Scheme-stage lumen-method estimates. All powers are input watts and all areas are m². */
public final class LightingMath {
    public static final Map<String, Map<String, Integer>> PRESETS;

    static {
        Map<String, Map<String, Integer>> rooms = new LinkedHashMap<>();
        rooms.put("办公室", presets(new String[]{"普通办公室", "设计室", "会议室", "接待室", "办公走道"},
                300, 500, 300, 200, 100));
        rooms.put("医院", presets(new String[]{"普通病房", "诊室", "护士站", "治疗室", "医院走道"},
                100, 300, 300, 500, 100));
        rooms.put("图书馆", presets(new String[]{"普通阅览室", "老年阅览室", "书库", "采编工作间"},
                300, 500, 100, 500));
        rooms.put("报告厅", presets(new String[]{"观众席（一般照明）", "会议报告区", "门厅", "休息区"},
                200, 300, 150, 150));
        rooms.put("住宅", presets(new String[]{"客厅（一般活动）", "客厅（阅读）", "卧室（一般活动）",
                "餐厅", "厨房（一般活动）", "厨房操作台", "卫生间"}, 100, 300, 75, 150, 100, 300, 100));
        rooms.put("商业", presets(new String[]{"普通商店营业厅", "精品店", "商场公共通道", "收银台", "展示区"},
                300, 500, 200, 500, 500));
        rooms.put("学校", presets(new String[]{"普通教室", "实验室", "美术教室", "阅览室", "走廊"},
                300, 300, 500, 300, 100));
        PRESETS = Collections.unmodifiableMap(rooms);
    }

    private LightingMath() {}

    private static Map<String, Integer> presets(String[] names, int... illuminances) {
        Map<String, Integer> group = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            group.put(names[i], illuminances[i]);
        }
        return Collections.unmodifiableMap(group);
    }

    public static final class Result {
        public final double lux, power, lpd, flux, requiredPower, roundedPower, roundedLux;
        public final int count;

        private Result(double lux, double power, double lpd, double flux, double requiredPower,
                       int count, double roundedPower, double roundedLux) {
            this.lux = lux;
            this.power = power;
            this.lpd = lpd;
            this.flux = flux;
            this.requiredPower = requiredPower;
            this.count = count;
            this.roundedPower = roundedPower;
            this.roundedLux = roundedLux;
        }
    }

    public static final class Mix {
        public final double power, flux, efficacy;

        private Mix(double power, double flux) {
            this.power = power;
            this.flux = flux;
            this.efficacy = power > 0 ? checked(flux / power) : 0;
        }

        public double lux(double area, double cu, double mf) {
            return checked(flux * roomFactor(area, cu, mf));
        }
    }

    /** Set target to zero in forward mode to omit sizing. Zero or NaN omits single-lamp sizing. */
    public static Result calculate(boolean reverse, double area, double target, double power,
                                   double efficacy, double cu, double mf, double unitPower) {
        double spaceFactor = roomFactor(area, cu, mf);
        positive(efficacy, "灯具光效");
        if (reverse) {
            positive(target, "目标照度");
        } else {
            nonnegative(power, "总功率");
            nonnegative(target, "目标照度");
        }
        if (!Double.isNaN(unitPower)) {
            nonnegative(unitPower, "单灯功率");
        }

        double required = target > 0 ? checked(target / (efficacy * spaceFactor)) : Double.NaN;
        double actualPower = reverse ? required : power;
        double flux = checked(actualPower * efficacy);
        double lux = reverse ? target : checked(flux * spaceFactor);
        double density = checked(actualPower / area);

        int count = 0;
        double roundedPower = Double.NaN;
        double roundedLux = Double.NaN;
        if (target > 0 && unitPower > 0) {
            // Work from the entered decimal quantities so an exact whole lamp stays whole.
            BigDecimal needed = BigDecimal.valueOf(target).multiply(BigDecimal.valueOf(area));
            BigDecimal perLamp = BigDecimal.valueOf(unitPower).multiply(BigDecimal.valueOf(efficacy))
                    .multiply(BigDecimal.valueOf(cu)).multiply(BigDecimal.valueOf(mf));
            try {
                count = needed.divide(perLamp, 0, RoundingMode.CEILING).intValueExact();
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException("所需灯具数量超出可计算范围", ex);
            }
            roundedPower = checked(count * unitPower);
            roundedLux = checked(roundedPower * efficacy * spaceFactor);
        }
        return new Result(lux, actualPower, density, flux, required, count, roundedPower, roundedLux);
    }

    public static double fromLumens(double area, double unitLumens, int units, double cu, double mf) {
        nonnegative(unitLumens, "单灯光通量");
        nonnegative(units, "灯具数量");
        return checked(unitLumens * units * roomFactor(area, cu, mf));
    }

    public static Mix mix(double[] watts, int[] counts, double[] efficacies) {
        if (watts == null || counts == null || efficacies == null
                || watts.length != counts.length || watts.length != efficacies.length) {
            throw new IllegalArgumentException("每种灯具须提供功率、数量和光效");
        }
        double power = 0;
        double flux = 0;
        for (int i = 0; i < counts.length; i++) {
            nonnegative(watts[i], "单灯功率");
            nonnegative(counts[i], "灯具数量");
            positive(efficacies[i], "灯具光效");
            double rowPower = watts[i] * counts[i];
            power += rowPower;
            flux += rowPower * efficacies[i];
        }
        return new Mix(checked(power), checked(flux));
    }

    private static double roomFactor(double area, double cu, double mf) {
        positive(area, "面积");
        positive(cu, "利用系数");
        positive(mf, "维护系数");
        if (cu > 1 || mf > 1) {
            throw new IllegalArgumentException("利用系数和维护系数最大为 1");
        }
        return checked(cu * mf / area);
    }

    private static void positive(double value, String field) {
        if (!finite(value) || value <= 0) {
            throw new IllegalArgumentException(field + "须为大于零的有效数值");
        }
    }

    private static void nonnegative(double value, String field) {
        if (!finite(value) || value < 0) {
            throw new IllegalArgumentException(field + "须为非负有效数值");
        }
    }

    private static double checked(double value) {
        if (!finite(value)) {
            throw new IllegalArgumentException("数值超出可计算范围");
        }
        return value;
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }
}
