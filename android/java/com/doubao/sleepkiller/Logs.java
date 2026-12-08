package com.doubao.sleepkiller;

import android.content.Context;
import android.text.format.DateFormat;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 极简本地日志：内存环形缓冲 + 追加到 files/sleepkiller.log，方便 adb pull 复查。 */
public class Logs {

    private static final int MAX = 200;
    private static final List<String> ring = new ArrayList<>();
    private static File file;

    public static synchronized void init(Context c) {
        file = new File(c.getFilesDir(), "sleepkiller.log");
    }

    public static synchronized void add(String msg) {
        String line = DateFormat.format("MM-dd HH:mm:ss", System.currentTimeMillis()) + "  " + msg;
        ring.add(line);
        while (ring.size() > MAX) ring.remove(0);
        if (file != null) {
            try (FileWriter w = new FileWriter(file, true)) {
                w.write(line + "\n");
            } catch (IOException ignored) {
            }
        }
    }

    public static synchronized List<String> recent() {
        return new ArrayList<>(ring);
    }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String s : ring) sb.append(s).append('\n');
        return sb.toString();
    }
}
