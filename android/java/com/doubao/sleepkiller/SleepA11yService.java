package com.doubao.sleepkiller;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 无障碍服务：唯一的职责是“帮用户点一下应用详情页里的强行停止”。
 * 不读取任何输入框内容，也不上传任何数据。
 */
public class SleepA11yService extends AccessibilityService {

    private static volatile SleepA11yService instance;
    private static final ConcurrentLinkedQueue<String> QUEUE = new ConcurrentLinkedQueue<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String currentPkg;
    private int phase;                 // 0=已拉起详情页 1=已点强行停止待确认
    private long deadline;

    public static boolean isReady() {
        return instance != null;
    }

    public static void enqueue(String pkg) {
        QUEUE.add(pkg);
        SleepA11yService s = instance;
        if (s != null) s.handler.post(s::nextStep);
    }

    private static boolean enabled(Context c) {
        String flat = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return flat != null && flat.contains(c.getPackageName() + "/" + SleepA11yService.class.getName());
    }

    public static boolean enabledAnywhere(Context c) {
        return enabled(c);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Logs.add("无障碍服务已连接");
        handler.post(this::nextStep);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (currentPkg != null) handler.post(this::inspect);
    }

    @Override
    public void onInterrupt() {
    }

    private void nextStep() {
        if (currentPkg != null) return;
        String pkg = QUEUE.poll();
        if (pkg == null) return;
        currentPkg = pkg;
        phase = 0;
        deadline = System.currentTimeMillis() + 20000;
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            Logs.add("无障碍：已打开 " + pkg + " 的应用详情页");
        } catch (Exception e) {
            Logs.add("无障碍：打开详情页失败 " + e);
            finishCurrent();
            return;
        }
        handler.postDelayed(this::inspect, 800);
    }

    private void inspect() {
        if (currentPkg == null) return;
        if (System.currentTimeMillis() > deadline) {
            Logs.add("无障碍：超时，放弃 " + currentPkg);
            finishCurrent();
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            if (phase == 0) {
                if (clickByTexts(root, new String[]{"强行停止", "强制停止", "结束运行", "Force stop", "Stop app"})) {
                    phase = 1;
                    Logs.add("无障碍：已点击强行停止，等待确认");
                }
            } else {
                if (clickByTexts(root, new String[]{"确定", "确认", "OK", "确定停止"})) {
                    Logs.add("无障碍：已确认关闭 " + currentPkg);
                    finishCurrent();
                    return;
                }
            }
        }
        handler.postDelayed(this::inspect, 600);
    }

    private boolean clickByTexts(AccessibilityNodeInfo root, String[] texts) {
        for (String t : texts) {
            java.util.List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(t);
            if (nodes == null) continue;
            for (AccessibilityNodeInfo n : nodes) {
                AccessibilityNodeInfo clickable = findClickable(n);
                if (clickable != null) {
                    if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
                }
            }
        }
        return false;
    }

    private AccessibilityNodeInfo findClickable(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 6 && cur != null; i++) {
            if (cur.isClickable()) return cur;
            cur = cur.getParent();
        }
        return null;
    }

    private void finishCurrent() {
        currentPkg = null;
        handler.postDelayed(this::nextStep, 1200);
    }
}
