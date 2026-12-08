package com.doubao.sleepkiller;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/** Root 检测与提权执行。不做任何“申请 root”的花活，只检测 su 是否可用。 */
public class RootUtil {

    private static Boolean cached;

    public static synchronized boolean hasRoot() {
        if (cached != null) return cached;
        cached = check();
        return cached;
    }

    private static boolean check() {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
            if (!p.waitFor(2, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line = r.readLine();
            return line != null && line.contains("uid=0");
        } catch (Exception e) {
            return false;
        } finally {
            if (p != null) try { p.destroy(); } catch (Exception ignored) { }
        }
    }

    /** 返回 null 表示成功，否则返回错误摘要。 */
    public static String exec(String cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            if (!p.waitFor(8, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return "timeout";
            }
            return p.exitValue() == 0 ? null : sb.toString().trim();
        } catch (Exception e) {
            return e.toString();
        } finally {
            if (p != null) try { p.destroy(); } catch (Exception ignored) { }
        }
    }
}
