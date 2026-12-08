package com.doubao.sleepkiller;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 唯一的“心跳”接收器。用 setExactAndAllowWhileIdle 的精确广播把进程叫醒：
 * 进程被杀/被冻结时，服务没了，但这个闹钟还在系统里，时间一到就会打到这里，
 * 重新把前台服务拉起来。这样即使被杀，最多 5 分钟就能自己复活。
 */
public class ReviveReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Logs.init(context);
        if (!Prefs.monitor(context)) {
            return;
        }
        Logs.add("心跳广播到达（onReceive）");
        Intent svc = new Intent(context, SleepGuardService.class)
                .setAction(SleepGuardService.ACTION_TICK);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Exception e) {
            Logs.add("拉活服务失败：" + e);
        }
    }
}
