package io.github.daqinshihuang.sesame.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按天分文件追加日志（稳定性组件共用，无需改动 FileUtil）。
 *
 * <p>输出目录固定为 {@link FileUtil#LOG_DIRECTORY_FILE}，命名 {@code <prefix>.yyyy-MM-dd.log}，
 * 与现有 crash.日期.log 保持一致。单文件上限 2MB，避免长期运行把磁盘写满。
 * 崩溃/事件路径专用，全程 try-catch，不依赖 Log 类。
 *
 * <p>事件写盘属于低频但突发的后台 I/O：日期格式化器与前缀清洗结果都做复用，
 * 避免每次写一行都新建 SimpleDateFormat 并跑一遍正则。
 */
public final class DayFileAppender {

    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    private static final ThreadLocal<SimpleDateFormat> DAY_FORMAT = ThreadLocal.withInitial(
            () -> new SimpleDateFormat("yyyy-MM-dd", Locale.US));

    private static final Map<String, String> SAFE_PREFIX_CACHE = new ConcurrentHashMap<>();

    private DayFileAppender() {
    }

    public static void append(String prefix, String text) {
        try {
            File dir = FileUtil.LOG_DIRECTORY_FILE;
            if (dir == null) {
                return;
            }
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) {
                return;
            }
            String key = prefix == null ? "event" : prefix;
            String safePrefix = SAFE_PREFIX_CACHE.get(key);
            if (safePrefix == null) {
                safePrefix = key.replaceAll("[^A-Za-z0-9_]", "");
                SAFE_PREFIX_CACHE.put(key, safePrefix);
            }
            String day = DAY_FORMAT.get().format(new Date());
            File file = new File(dir, safePrefix + "." + day + ".log");
            if (file.length() > MAX_FILE_BYTES) {
                return;
            }
            try (OutputStreamWriter writer = new OutputStreamWriter(
                    new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
                writer.write(text);
            }
        } catch (Throwable ignored) {
        }
    }
}
