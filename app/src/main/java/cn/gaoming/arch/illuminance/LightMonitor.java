package cn.gaoming.arch.illuminance;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Activity-owned ambient light monitor. Call all methods from the main thread. */
public final class LightMonitor {
    private static final int PERIOD_US = 200_000;
    private static final long UI_PERIOD_MS = 250;
    private static final long QUIET_MS = 5_000;
    public static final long HISTORY_MS = 60_000;
    private static final long GRAPH_BIN_MS = 200;
    private static final int CAPACITY = (int) (HISTORY_MS / GRAPH_BIN_MS) + 1;

    public interface Listener {
        void onChanged(Snapshot snapshot);
    }

    public static final class Snapshot {
        public final boolean available, started, active, stale, hasReading;
        public final String sensorName, status;
        public final float latestLux, averageLux, minLux, maxLux, displayLux;
        public final long count, latestElapsedMs, latestWallTimeMs;
        public final float[] historyLux;
        public final long[] historyElapsedMs;

        private Snapshot(LightMonitor monitor, long now) {
            available = monitor.sensor != null;
            started = monitor.started;
            active = monitor.registration != null;
            hasReading = monitor.count > 0;
            latestElapsedMs = monitor.lastNanos / 1_000_000L;
            latestWallTimeMs = monitor.lastWallMs;
            stale = active && hasReading && now - latestElapsedMs >= QUIET_MS;
            sensorName = available ? monitor.sensor.getName() : "未检测到光照传感器";
            status = monitor.status(now, stale);
            count = monitor.count;
            latestLux = monitor.latest;
            minLux = monitor.minimum;
            maxLux = monitor.maximum;
            averageLux = hasReading ? (float) (monitor.total / count) : Float.NaN;
            displayLux = monitor.smoothed;
            historyLux = new float[monitor.size];
            historyElapsedMs = new long[monitor.size];
            for (int i = 0; i < monitor.size; i++) {
                int index = (monitor.head + i) % CAPACITY;
                historyLux[i] = monitor.luxHistory[index];
                historyElapsedMs[i] = monitor.timeHistory[index];
            }
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SensorManager manager;
    private final Sensor sensor;
    private final Listener listener;
    private final float[] luxHistory = new float[CAPACITY];
    private final long[] timeHistory = new long[CAPACITY];
    private final Runnable tick = this::publish;
    private Registration registration;
    private boolean started, visible, resumed, closed, registrationFailed, received;
    private int head, size;
    private long count, lastNanos, lastWallMs, activationMs, smoothingMs, dispatchMs;
    private double total;
    private float latest = Float.NaN, minimum = Float.NaN, maximum = Float.NaN;
    private float smoothed = Float.NaN;

    public LightMonitor(Context context, Listener listener) {
        manager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor found = null;
        if (manager != null) {
            try {
                found = manager.getDefaultSensor(Sensor.TYPE_LIGHT);
            } catch (RuntimeException ignored) {
                // A vendor sensor service may be unavailable on this device.
            }
        }
        sensor = found;
        this.listener = listener;
    }

    public void setStarted(boolean value) {
        if (started == value || closed) return;
        started = value;
        reconcile();
    }

    public void setVisible(boolean value) {
        if (visible == value || closed) return;
        visible = value;
        reconcile();
    }

    public void setResumed(boolean value) {
        if (resumed == value || closed) return;
        resumed = value;
        reconcile();
    }

    /** Clears the whole measurement session. Re-enabling an on-change sensor requests its initial value. */
    public void reset() {
        if (closed) return;
        detach();
        count = lastNanos = lastWallMs = 0;
        head = size = 0;
        total = 0;
        latest = minimum = maximum = smoothed = Float.NaN;
        reconcile();
    }

    public void close() {
        closed = true;
        started = false;
        detach();
    }

    public Snapshot getSnapshot() {
        long now = SystemClock.elapsedRealtime();
        smooth(now);
        trimHistory(registration == null ? lastNanos / 1_000_000L : now);
        return new Snapshot(this, now);
    }

    private String status(long now, boolean stale) {
        if (sensor == null) return "设备未提供光照传感器";
        if (registrationFailed) return "传感器启动失败，可停止后重试";
        if (!started) return count == 0 ? "准备测量" : "测量已暂停";
        if (registration == null) return "测量已暂停";
        if (!received) {
            return now - activationMs >= QUIET_MS ? "尚无新读数，可改变光线后再看" : "等待读取光照";
        }
        return stale ? "暂无新读数，显示上次测量" : "正在测量";
    }

    private void reconcile() {
        boolean shouldRegister = started && visible && resumed && sensor != null;
        if (!shouldRegister) {
            detach();
            registrationFailed = false;
        } else if (registration == null) {
            Registration candidate = new Registration();
            received = false;
            activationMs = SystemClock.elapsedRealtime();
            boolean success;
            try {
                success = manager.registerListener(candidate, sensor, PERIOD_US, handler);
            } catch (RuntimeException unavailable) {
                success = false;
            }
            registrationFailed = !success;
            if (success) registration = candidate;
        }
        publish();
    }

    private void detach() {
        handler.removeCallbacks(tick);
        Registration previous = registration;
        registration = null;
        if (previous != null) {
            try {
                manager.unregisterListener(previous);
            } catch (RuntimeException ignored) {
                // Any queued callback is also rejected by its registration identity.
            }
        }
        smoothed = latest;
    }

    private final class Registration implements SensorEventListener {
        @Override public void onSensorChanged(SensorEvent event) {
            if (registration != this || event == null || event.sensor != sensor
                    || event.values == null || event.values.length == 0) return;
            float lux = event.values[0];
            long nanos = event.timestamp;
            long nowNanos = SystemClock.elapsedRealtimeNanos();
            if (Float.isNaN(lux) || Float.isInfinite(lux) || lux < 0
                    || nanos <= 0 || nanos > nowNanos || nanos < lastNanos) return;
            boolean first = !received;
            received = true;
            if (nanos == lastNanos) {
                if (first) publish();
                return;
            }
            long now = nowNanos / 1_000_000L;
            smooth(now);
            if (first || count == 0) smoothed = lux;
            smoothingMs = now;
            minimum = count == 0 ? lux : Math.min(minimum, lux);
            maximum = count == 0 ? lux : Math.max(maximum, lux);
            latest = lux;
            count++;
            total += lux;
            lastNanos = nanos;
            lastWallMs = System.currentTimeMillis() - (nowNanos - nanos) / 1_000_000L;
            appendHistory(nanos / 1_000_000L, lux);
            handler.removeCallbacks(tick);
            long delay = UI_PERIOD_MS - (now - dispatchMs);
            if (first || delay <= 0) publish();
            else handler.postDelayed(tick, delay);
        }

        @Override public void onAccuracyChanged(Sensor changed, int accuracy) { }
    }

    private void smooth(long now) {
        if (registration != null && count != 0 && now > smoothingMs) {
            double residual = Math.exp(-(now - smoothingMs) / 300.0);
            smoothed = (float) (latest + ((double) smoothed - latest) * residual);
            if (Math.abs(smoothed - latest) < 0.05f) smoothed = latest;
        }
        smoothingMs = now;
    }

    private void publish() {
        handler.removeCallbacks(tick);
        if (closed) return;
        dispatchMs = SystemClock.elapsedRealtime();
        listener.onChanged(getSnapshot());
        if (registration != null && !closed) {
            long interval = smoothed != latest && count > 0 ? UI_PERIOD_MS : 1_000;
            handler.postDelayed(tick, interval);
        }
    }

    private void trimHistory(long until) {
        while (size > 0 && timeHistory[head] < until - HISTORY_MS) {
            head = (head + 1) % CAPACITY;
            size--;
        }
    }

    private void appendHistory(long millis, float lux) {
        trimHistory(millis);
        int index = (head + size) % CAPACITY;
        if (size > 0) {
            int last = (index + CAPACITY - 1) % CAPACITY;
            if (timeHistory[last] / GRAPH_BIN_MS == millis / GRAPH_BIN_MS) {
                timeHistory[last] = millis;
                luxHistory[last] = lux;
                return;
            }
        }
        if (size == CAPACITY) head = (head + 1) % CAPACITY;
        else size++;
        timeHistory[index] = millis;
        luxHistory[index] = lux;
    }
}
