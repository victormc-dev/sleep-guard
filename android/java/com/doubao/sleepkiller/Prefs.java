package com.doubao.sleepkiller;

import android.content.Context;
import android.content.SharedPreferences;

/** 所有可调参数集中在这里，界面上改动会立刻被服务读到。 */
public class Prefs {

    public static final String PKG_XIMALAYA = "com.ximalaya.ting.android";
    public static final String PKG_WECHAT = "com.tencent.mm";

    private static final String NAME = "sleepkiller_cfg";

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean monitor(Context c) {
        return sp(c).getBoolean("monitor", false);
    }

    public static void setMonitor(Context c, boolean v) {
        sp(c).edit().putBoolean("monitor", v).apply();
    }

    public static boolean killXimalaya(Context c) {
        return sp(c).getBoolean("kill_ximalaya", true);
    }

    public static boolean killWechat(Context c) {
        return sp(c).getBoolean("kill_wechat", false);
    }

    public static void setBool(Context c, String key, boolean v) {
        sp(c).edit().putBoolean(key, v).apply();
    }

    public static int screenOffMinutes(Context c) {
        return sp(c).getInt("screen_off_min", 20);
    }

    public static int stationaryMinutes(Context c) {
        return sp(c).getInt("stationary_min", 9);
    }

    public static int lightLux(Context c) {
        return sp(c).getInt("light_lux", 5);
    }

    public static int startHour(Context c) {
        return sp(c).getInt("start_hour", 23);
    }

    public static int endHour(Context c) {
        return sp(c).getInt("end_hour", 7);
    }

    public static boolean requireUnplugged(Context c) {
        return sp(c).getBoolean("require_unplugged", true);
    }

    public static void putInt(Context c, String key, int v) {
        sp(c).edit().putInt(key, v).apply();
    }
}
