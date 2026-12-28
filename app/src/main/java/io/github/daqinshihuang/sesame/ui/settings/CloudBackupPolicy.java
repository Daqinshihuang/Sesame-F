package io.github.daqinshihuang.sesame.ui.settings;

/**
 * 云端备份页的纯逻辑策略：输入校验、保存结果与各类提示文案。
 *
 * <p>原先地址、定时时间、保留数量的判定与中文提示都内联在 {@code CloudBackupScreen.persist()} 里，
 * 各回调的提示也是散落的字面量；这里集中一处，便于单测与两个入口保持一致。
 */
public final class CloudBackupPolicy {

    private CloudBackupPolicy() {
    }

    /** 地址非空时必须以 http:// 或 https:// 开头；合法返回 null。 */
    public static String validateUrl(String trimmedUrl) {
        if (trimmedUrl == null || trimmedUrl.isEmpty()) return null;
        if (trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://")) return null;
        return "地址需以 http:// 或 https:// 开头";
    }

    /**
     * 定时时间校验：只有「启用备份 + 启用定时」时才强制要求合法时间；其他情况允许留空。
     *
     * @param normalized 由 {@code CloudBackupScheduler.normalizeDailyTimeText} 归一化后的结果，非法为 null
     */
    public static String timeError(boolean enabled, boolean scheduledEnabled, String normalized) {
        if (enabled && scheduledEnabled && normalized == null) {
            return "定时备份时间格式应为 HH:mm，多个用逗号隔开";
        }
        return null;
    }

    /** 保留数量可留空（不限），填了就必须是非负整数。 */
    public static String keepCountError(String keepText) {
        if (keepText == null || keepText.isEmpty()) return null;
        Integer parsed = toIntOrNull(keepText);
        if (parsed == null || parsed < 0) {
            return "保留备份数量需为非负整数，留空表示不限制";
        }
        return null;
    }

    /** 写盘用的保留数量：非法或留空按 0（不限制）处理，负数夹到 0。 */
    public static int parseKeepCount(String keepCountText) {
        if (keepCountText == null) return 0;
        Integer parsed = toIntOrNull(keepCountText.trim());
        if (parsed == null) return 0;
        return Math.max(parsed, 0);
    }

    /**
     * 远端目录只填相对路径。
     * <p>粘贴完整地址会被当成相对路径拼到地址后面（{@code /dav/https:/host/...}），
     * 结果 MKCOL 能过、PUT 却 404，报错还看不出原因。
     */
    public static String remoteDirError(String dir) {
        if (dir == null) return null;
        String value = dir.trim();
        if (value.isEmpty()) return null;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return "远端目录只需填相对路径（如 backup），不要填完整地址";
        }
        return null;
    }

    public static String saveFailedToast() {
        return "「云端备份配置」保存失败，请检查存储权限";
    }

    public static String noUrlToast() {
        return "请先填写 WebDAV 地址";
    }

    public static String connectionToast(String error) {
        return error == null ? "连接成功，目录可用" : "连接失败：" + error;
    }

    /**
     * 远端目录复核失败。
     * <p>「测试连接」只证明根地址与账号可用；部分服务端不接受 MKCOL（返回 405）却不报错，
     * 目录其实没建出来，随后的 PUT 就只剩一个没有上下文的 404。这里给出可执行的提示。
     */
    public static String dirUnavailableMessage(String dir, int code) {
        String path = dir == null || dir.isEmpty() ? "根目录" : "「" + dir + "」";
        String hint;
        if (code == 404) {
            hint = "目录不存在，请先在 WebDAV 里手动创建该目录";
        } else if (code == 401 || code == 403) {
            hint = "账号没有该目录的写权限";
        } else if (code == 405 || code == 409) {
            hint = "服务器不允许自动创建目录，请先手动创建";
        } else {
            hint = "请检查地址与目录配置";
        }
        return "远端" + path + "不可用（HTTP " + code + "）：" + hint;
    }

    /** 上传失败：把常见状态码翻译成能直接照做的提示。 */
    public static String uploadFailedMessage(int code) {
        String hint;
        if (code == 404) {
            hint = "远端目录不存在或路径被服务端拒绝";
        } else if (code == 401 || code == 403) {
            hint = "账号无写权限";
        } else if (code == 409) {
            hint = "上级目录不存在";
        } else if (code == 507) {
            hint = "云端空间不足";
        } else {
            hint = "请稍后重试或检查服务器配置";
        }
        return "上传失败：" + code + "（" + hint + "）";
    }

    public static String savedText() {
        return "已保存";
    }

    /** 返回云端备份页时发现未保存修改的确认框标题。 */
    public static String unsavedTitle() {
        return "保存修改？";
    }

    /** 未保存确认框正文：说明哪些输入会被丢弃。 */
    public static String unsavedText() {
        return "WebDAV 设置与定时时间有未保存的修改，返回前是否保存？";
    }

    public static String unsavedSave() {
        return "保存并返回";
    }

    public static String unsavedDiscard() {
        return "不保存";
    }

    public static String fullBackupToast(String zipName) {
        return zipName == null || zipName.isEmpty()
                ? "备份失败，请检查文件权限"
                : "已备份到 Download/" + zipName;
    }

    /** 是否已有备份记录：时间与文案都要有才算。 */
    public static boolean hasRecord(long at, String message) {
        return at > 0L && message != null && !message.isEmpty();
    }

    public static String emptyRecordText() {
        return "还没有备份记录。配置好地址后点「立即备份」，或开启定时备份。";
    }

    /** 最近一次备份记录：第一行时间，第二行结果文案。 */
    public static String formatRecord(String time, String message) {
        return (time == null ? "" : time) + "\n" + (message == null ? "" : message);
    }

    private static Integer toIntOrNull(String text) {
        if (text == null) return null;
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
