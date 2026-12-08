package com.doubao.sleepkiller;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.Calendar;
import java.util.List;

/**
 * 常驻监控服务：模仿 HyperOS 睡眠省电的判定条件（息屏 30 分钟 + 静止 9 分钟 + 光照 ≤5lux + 23:00–07:00），
 * 同时尝试直接接收 powerkeeper 的睡眠广播（com.miui.powerkeeper_sleep_changed）。
 * 判定成立后调用 KillExecutor 关掉目标应用。
 */
public class SleepGuardService extends Service implements SensorEventListener {

    public static final String ACTION_START = "com.doubao.sleepkiller.START";
    public static final String ACTION_STOP = "com.doubao.sleepkiller.STOP";
    public static final String ACTION_TICK = "com.doubao.sleepkiller.TICK";

    public static volatile boolean RUNNING = false;

    private static final int NOTI_ID = 7;
    private static final String CHANNEL = "guard";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SensorManager sensorManager;
    private PowerManager powerManager;

    private long screenOffAt = 0;       // 0 表示屏幕亮着
    private long lastMoveAt = 0;
    private float light = Float.MAX_VALUE;
    private boolean hasLight = true;
    private boolean armed = true;       // 一次睡眠周期只执行一次
    private boolean busy = false;
    private String lastReason = "";

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            evaluate("定时检查");
            handler.postDelayed(this, 60_000);
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                screenOffAt = SystemClock.elapsedRealtime();
                lastMoveAt = screenOffAt;
                armed = true;
                Logs.add("息屏，开始计时");
            } else if (Intent.ACTION_SCREEN_ON.equals(a) || Intent.ACTION_USER_PRESENT.equals(a)) {
                screenOffAt = 0;
                armed = true;
                Logs.add("亮屏/解锁，重置睡眠周期");
            }
            updateNotification("监控中");
        }
    };

    private final BroadcastReceiver sleepReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int state = intent.getIntExtra("state", -1);
            String reason = intent.getStringExtra("reason");
            String cfg = intent.getStringExtra("config");
            Logs.add("收到 powerkeeper 广播 state=" + state + " reason=" + reason + " config=" + cfg);
            if (state == 1) {
                fire("系统睡眠广播（powerkeeper 已进入睡眠模式）");
            } else if (state == 0) {
                armed = true;
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        RUNNING = true;
        Logs.init(this);
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        createChannel();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, f);

        IntentFilter sf = new IntentFilter("com.miui.powerkeeper_sleep_changed");
        try {
            registerReceiver(sleepReceiver, sf);
            Logs.add("已注册 powerkeeper 睡眠广播监听（能否收到取决于系统是否放行第三方）");
        } catch (Exception e) {
            Logs.add("注册睡眠广播失败：" + e);
        }


        if (sensorManager != null) {
            Sensor lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (lightSensor == null) {
                hasLight = false;
            } else {
                sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
            }
            Sensor acc = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (acc != null) {
                sensorManager.registerListener(this, acc, SensorManager.SENSOR_DELAY_NORMAL);
            }
        }

        startForeground(NOTI_ID, buildNotification("监控中"));
        handler.post(ticker);
        scheduleWakeup();
        Logs.add("监控服务已启动");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            Prefs.setMonitor(this, false);
            cancelWakeup();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null) {
            Logs.add("服务被系统回收后由 START_STICKY 重启");
        }
        if (ACTION_TICK.equals(action)) {
            evaluate("心跳唤醒");
        }
        // 每次被叫醒（不论来自心跳还是系统重启）都重新排下一次，保证心跳不会断。
        scheduleWakeup();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try { unregisterReceiver(screenReceiver); } catch (Exception ignored) { }
        try { unregisterReceiver(sleepReceiver); } catch (Exception ignored) { }
        if (sensorManager != null) sensorManager.unregisterListener(this);
        RUNNING = false;
        Logs.add("监控服务已停止");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------- 判定 ----------

    private void evaluate(String from) {
        if (busy) return;
        long now = SystemClock.elapsedRealtime();
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int sh = Prefs.startHour(this), eh = Prefs.endHour(this);
        boolean timeOk = sh <= 12 ? (hour >= sh && hour < eh) : (hour >= sh || hour < eh);

        if (screenOffAt == 0) return;                                   // 还亮着，不可能睡
        long offMin = (now - screenOffAt) / 60000L;
        boolean screenOk = offMin >= Prefs.screenOffMinutes(this);
        boolean stillOk = (now - lastMoveAt) / 60000L >= Prefs.stationaryMinutes(this);
        boolean lightOk = !hasLight || light <= Prefs.lightLux(this);
        boolean chargeOk = !Prefs.requireUnplugged(this) || !isCharging();

        if (screenOk && timeOk && stillOk && lightOk && chargeOk) {
            fire(String.format("本地判定：息屏%d分/静止%d分/光照%.0flux/时段%d-%d",
                    offMin, (now - lastMoveAt) / 60000L, hasLight ? light : -1f, sh, eh));
        }
    }

    private void fire(String reason) {
        if (!armed || busy) return;
        armed = false;
        busy = true;
        lastReason = reason;
        Logs.add("判定入睡 → " + reason);
        updateNotification("正在关闭目标应用…");
        final Context ctx = this;
        new Thread(() -> KillExecutor.run(ctx, results -> handler.post(() -> {
            for (String s : results) Logs.add(s);
            busy = false;
            updateNotification("已执行：" + reason);
        }))).start();
    }

    private boolean isCharging() {
        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        return bm != null && bm.isCharging();
    }

    // ---------- 传感器 ----------

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_LIGHT) {
            light = e.values[0];
            return;
        }
        if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            float x = e.values[0], y = e.values[1], z = e.values[2];
            float g = (float) Math.sqrt(x * x + y * y + z * z);
            if (Math.abs(g - 9.8f) > 0.6f) lastMoveAt = SystemClock.elapsedRealtime();
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    // ---------- 常驻通知与闹钟 ----------

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "睡眠守夜人", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setContentTitle("睡眠守夜人")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTI_ID, buildNotification(text));
    }

    private PendingIntent tickPending(int requestCode) {
        Intent i = new Intent(this, ReviveReceiver.class).setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(this, requestCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 精确闹钟 + allow-while-idle：Doze 里也能按点把进程叫醒，顺带完成“被杀复活”。 */
    private void scheduleWakeup() {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am == null) return;
        am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 5 * 60_000L, tickPending(1));
    }

    private void cancelWakeup() {
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am != null) am.cancel(tickPending(1));
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 从最近任务划掉时，系统会杀服务；这里补一次 15 秒后的复活闹钟。
        Logs.add("任务被划掉，安排 15 秒后复活");
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (am != null) {
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 15_000L, tickPending(2));
        }
        super.onTaskRemoved(rootIntent);
    }
}
