package com.doubao.sleepkiller;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 开机后若用户曾开启监控，自动恢复常驻服务。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Prefs.monitor(context)) return;
        Intent i = new Intent(context, SleepGuardService.class).setAction(SleepGuardService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
            Logs.init(context);
            Logs.add("开机自启：监控服务已恢复");
        } catch (Exception e) {
            Logs.init(context);
            Logs.add("开机自启失败：" + e);
        }
    }
}
