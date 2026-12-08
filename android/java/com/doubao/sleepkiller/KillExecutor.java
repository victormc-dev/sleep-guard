package com.doubao.sleepkiller;

import android.app.ActivityManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * 三种关闭手段，按优先级自动选择：
 * 1) root：am force-stop，最干净；
 * 2) 无障碍：打开系统“应用详情”页，自动点“强行停止/结束运行”，无需 root；
 * 3) 兜底：抢占音频焦点让播放器暂停 + killBackgroundProcesses 清后台。
 */
public class KillExecutor {

    public interface Callback {
        void done(List<String> results);
    }

    public static List<String> targets(Context c) {
        List<String> list = new ArrayList<>();
        if (Prefs.killXimalaya(c)) list.add(Prefs.PKG_XIMALAYA);
        if (Prefs.killWechat(c)) list.add(Prefs.PKG_WECHAT);
        return list;
    }

    public static void run(Context ctx, Callback cb) {
        List<String> pkgs = targets(ctx);
        List<String> results = new ArrayList<>();
        if (pkgs.isEmpty()) {
            results.add("没有勾选任何目标应用，什么也没做");
            cb.done(results);
            return;
        }
        // 先走“让播放停下来”的通用动作，避免应用还在前台服务里硬撑。
        muteByFocus(ctx, results);
        for (String pkg : pkgs) {
            results.add(forceStop(ctx, pkg));
        }
        // 无障碍是异步的，给它留出点时间再回调。
        cb.done(results);
    }

    private static String forceStop(Context ctx, String pkg) {
        if (Build.VERSION.SDK_INT >= 26 && RootUtil.hasRoot()) {
            String err = RootUtil.exec("am force-stop " + pkg);
            if (err == null) return pkg + "：已 force-stop（root）";
            Logs.add("root 执行失败：" + err);
        }
        if (SleepA11yService.isReady() && isScreenOn(ctx)) {
            SleepA11yService.enqueue(pkg);
            return pkg + "：已交给无障碍服务点击“强行停止”";
        }
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) am.killBackgroundProcesses(pkg);
            return pkg + "：无 root/无障碍，仅清理了后台（前台播放可能仍在）";
        } catch (Exception e) {
            return pkg + "：清理失败 " + e;
        }
    }

    private static boolean isScreenOn(Context c) {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isInteractive();
        } catch (Exception e) {
            return false;
        }
    }

    /** 抢一次永久的音频焦点，多数播放器收到 AUDIOFOCUS_LOSS 会自动暂停。 */
    private static void muteByFocus(Context ctx, List<String> results) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        AudioManager.OnAudioFocusChangeListener l = focus -> { };
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                        .setOnAudioFocusChangeListener(l)
                        .build();
                am.requestAudioFocus(req);
                results.add("已请求音频焦点（让播放器自行暂停）");
                try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
                am.abandonAudioFocusRequest(req);
            } else {
                am.requestAudioFocus(l, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
                results.add("已请求音频焦点（让播放器自行暂停）");
                try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
                am.abandonAudioFocus(l);
            }
        } catch (Exception e) {
            results.add("音频焦点请求失败：" + e);
        }
    }
}
