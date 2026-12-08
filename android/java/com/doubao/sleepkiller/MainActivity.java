package com.doubao.sleepkiller;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 单页说明 + 开关 + 日志，不做花哨 UI，方便快速看懂现在会做什么。 */
public class MainActivity extends Activity {

    private TextView status;
    private TextView logView;
    private Button monitorBtn;
    private Button ximalayaBtn;
    private Button wechatBtn;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Logs.init(this);
        setContentView(buildUi());
        handler.post(refresh);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(22), dp(18), dp(22));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("睡眠守夜人");
        title.setTextSize(22);
        title.setGravity(Gravity.START);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("检测到入睡后，自动把喜马拉雅（可选微信）关掉。判定条件模仿 HyperOS 系统睡眠省电："
                + "息屏时长 + 静止时长 + 光照 + 夜间时段；如果系统愿意把 powerkeeper 的睡眠广播发给第三方，"
                + "也会直接用它作为触发信号。");
        sub.setTextSize(13);
        sub.setPadding(0, dp(6), 0, dp(10));
        root.addView(sub);

        status = new TextView(this);
        status.setTextSize(13);
        root.addView(status);

        monitorBtn = button(root, "启动监控", v -> toggleMonitor());
        ximalayaBtn = button(root, "喜马拉雅：开", v -> {
            Prefs.setBool(this, "kill_ximalaya", !Prefs.killXimalaya(this));
            refresh.run();
        });
        wechatBtn = button(root, "微信：关", v -> {
            Prefs.setBool(this, "kill_wechat", !Prefs.killWechat(this));
            refresh.run();
        });

        root.addView(sectionTitle("判定条件（分钟 / 勒克斯 / 小时）"));
        root.addView(intRow("息屏满", "screen_off_min", Prefs.screenOffMinutes(this)));
        root.addView(intRow("静止满", "stationary_min", Prefs.stationaryMinutes(this)));
        root.addView(intRow("光照≤", "light_lux", Prefs.lightLux(this)));
        root.addView(intRow("开始时段", "start_hour", Prefs.startHour(this)));
        root.addView(intRow("结束时段", "end_hour", Prefs.endHour(this)));

        button(root, "打开无障碍设置（无 root 时靠它点“强行停止”）", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception ignored) { }
        });
        button(root, "加入电池优化白名单", v -> {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        button(root, "立即试一次（不等入睡）", v -> testNow());

        root.addView(sectionTitle("日志"));
        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setPadding(0, dp(4), 0, dp(8));
        root.addView(logView);

        return scroll;
    }

    private TextView sectionTitle(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(15);
        tv.setPadding(0, dp(16), 0, dp(6));
        return tv;
    }

    private Button button(LinearLayout parent, String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        parent.addView(b);
        return b;
    }

    private View intRow(String label, String key, int value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(2), 0, dp(2));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setWidth(dp(86));
        row.addView(tv);
        EditText et = new EditText(this);
        et.setText(String.valueOf(value));
        et.setTextSize(13);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setWidth(dp(90));
        et.setOnFocusChangeListener((v, has) -> {
            if (!has) saveInt(key, et);
        });
        row.addView(et);
        return row;
    }

    private void saveInt(String key, EditText et) {
        try {
            int v = Integer.parseInt(et.getText().toString().trim());
            Prefs.putInt(this, key, v);
            Logs.add("参数 " + key + " = " + v);
        } catch (Exception ignored) {
        }
    }

    private void toggleMonitor() {
        boolean on = SleepGuardService.RUNNING;
        Intent i = new Intent(this, SleepGuardService.class);
        if (on) {
            i.setAction(SleepGuardService.ACTION_STOP);
            startService(i);
            Prefs.setMonitor(this, false);
        } else {
            i.setAction(SleepGuardService.ACTION_START);
            Prefs.setMonitor(this, true);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        }
        handler.postDelayed(refresh, 600);
    }

    private void testNow() {
        Logs.add("手动测试：开始执行");
        new Thread(() -> KillExecutor.run(this, results -> handler.post(() -> {
            for (String s : results) Logs.add(s);
            refresh.run();
        }))).start();
    }

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            boolean running = SleepGuardService.RUNNING;
            monitorBtn.setText(running ? "停止监控" : "启动监控");
            ximalayaBtn.setText("喜马拉雅：" + (Prefs.killXimalaya(MainActivity.this) ? "开" : "关"));
            wechatBtn.setText("微信：" + (Prefs.killWechat(MainActivity.this) ? "开" : "关"));
            StringBuilder sb = new StringBuilder();
            sb.append("监控服务：").append(running ? "运行中" : "未运行").append('\n');
            sb.append("无障碍：").append(SleepA11yService.isReady() ? "已连接" : "未连接（未开启时只能清后台/抢焦点）").append('\n');
            sb.append("Root：").append(RootUtil.hasRoot() ? "可用（force-stop）" : "不可用").append('\n');
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) sb.append("省电模式：").append(pm.isPowerSaveMode() ? "开" : "关");
            status.setText(sb.toString());

            String log = Logs.dump();
            String[] lines = log.split("\n");
            StringBuilder tail = new StringBuilder();
            int start = Math.max(0, lines.length - 40);
            for (int i = start; i < lines.length; i++) tail.append(lines[i]).append('\n');
            logView.setText(tail.toString());
            handler.postDelayed(this, 2000);
        }
    };

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
