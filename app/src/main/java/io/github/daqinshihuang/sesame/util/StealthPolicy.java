package io.github.daqinshihuang.sesame.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * 隐形容器的统一判定与跨进程标记策略（无 Android 依赖，单测/审计可直接跑）。
 *
 * <p>历史问题：主进程用容器类名白名单判定，容器类名随支付宝版本变化，漏判一个类名就会让
 * 游戏小程序整屏弹到前台；补一次类名只能管到一个版本，所以「修好了又复现」反复出现。
 *
 * <p>现在的判定分两层，都不再单纯依赖类名：
 * <ol>
 *   <li>标记有效期内有「全量兜底窗口」（{@link #BLANKET_WINDOW_MS}，从拉起容器开始算）：
 *       窗口内所有非豁免页面一律隐形，首跳的容器不管叫什么名字都挡得住；</li>
 *   <li>兜底窗口过后回落容器白名单，避免长时间隐形误伤用户自己打开的页面。</li>
 * </ol>
 * 容器专用子进程（{@code :lite*} 等）整段标记期都走全量兜底，因为它们里面只有容器页面。
 *
 * <p>钱相关与授权页（收银台、付款码、密码/指纹/人脸校验、授权登录、短信验证）永远豁免，
 * 任何模式下都不隐形 —— 遮住收银台比游戏弹前台严重得多。
 *
 * <p>标记写入采用「临时文件 + 原子 rename + 回读校验」，避免旧写法直接覆盖导致子进程
 * 读到半截数字、解析成 0 而跳过隐形。
 */
public final class StealthPolicy {

    /** 跨进程隐形标记文件名（与历史版本保持一致，子进程按同名读取）。 */
    public static final String MARKER_NAME = "sesame_stealth_until";
    /** 原子写入使用的临时文件名。 */
    public static final String MARKER_TMP_NAME = "sesame_stealth_until.tmp";
    /** endStealth 之后延后清标记的宽限期，给容器冷启动与收尾留缓冲。 */
    public static final long END_MARKER_GRACE_MS = 2000L;
    /** 单轮隐形最长允许时长，防止异常时间戳造成永久性隐形。 */
    public static final long MAX_STEALTH_SPAN_MS = 30L * 60L * 1000L;
    /** 拉起容器后的全量兜底窗口：这段时间内不认类名，一律隐形。 */
    public static final long BLANKET_WINDOW_MS = 30_000L;
    /** 隐形窗口的复检间隔与 attach 后的补刀延迟。 */
    public static final long REAPPLY_INTERVAL_MS = 800L;
    public static final long[] REAPPLY_DELAYS_MS = {80L, 260L, 700L, 1500L};
    /** 传给 {@link #shouldHide} 的 blanketUntil：标记有效期内始终全量隐形。 */
    public static final long BLANKET_ALWAYS = Long.MAX_VALUE;

    /** 豁免前缀：模块自身设置/日志页与支付宝主入口。 */
    private static final String[] EXCLUDED_PREFIXES = {
            "io.github.daqinshihuang.sesame.ui.",
            "com.eg.android.AlipayGphone.AlipayLogin",
    };

    /** 钱相关/授权页关键词：全量兜底窗口内也必须保持可见。 */
    private static final String[] SENSITIVE_TOKENS = {
            "Cashier", "Pay", "Password", "Pwd", "Fingerprint",
            "FaceId", "FaceVerify", "Verify", "Oauth", "Auth", "Login", "Sms",
    };

    private StealthPolicy() {
    }

    /**
     * 综合判定：当前页面是否该隐形。
     *
     * @param markerUntil   跨进程标记的 deadline（0 表示没有标记）
     * @param blanketUntil  全量兜底窗口的 deadline；传 {@link #BLANKET_ALWAYS} 表示标记期内始终兜底
     * @param armUntil      体育乐游记单次待命的 deadline
     * @param running       体育乐游记流程是否在跑
     */
    public static boolean shouldHide(String className, long markerUntil, long blanketUntil,
                                     long armUntil, boolean running, long now) {
        if (isExcluded(className)) {
            return false;
        }
        if (isValidMarker(markerUntil, now)) {
            if (blanketUntil >= now) {
                // 首跳兜底：容器类名还没稳定，不认类名，先把画面挡住
                return true;
            }
            return isH5Container(className);
        }
        boolean armed = armUntil > 0L && now <= armUntil;
        return (armed || running) && isH5Container(className);
    }

    /** 是否属于豁免界面（模块自身 UI、支付宝主入口、钱相关与授权页）。 */
    public static boolean isExcluded(String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        for (String prefix : EXCLUDED_PREFIXES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        for (String token : SENSITIVE_TOKENS) {
            if (className.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /** 容器类名识别：兜底窗口过后仍按这份白名单隐形。 */
    public static boolean isH5Container(String className) {
        if (className == null) {
            return false;
        }
        return className.contains("H5Activity")
                || className.contains("H5PageActivity")
                || className.contains("XRiver")
                || className.contains("ariver")
                || className.contains("Nebula")
                || className.contains("nebulacore")
                || className.contains("nebulax")
                || className.contains("MiniappActivity")
                || className.contains("MiniAppActivity")
                // 打开任务页前会先起一个 SchemeLauncherActivity 中转，它不隐形就会闪一下
                || className.contains("SchemeLauncherActivity")
                // 真正的页面常挂在 quinox 的通用启动器窗口里（scheme/插件页的公共宿主）
                || className.contains("quinox.LauncherActivity");
    }

    /** 标记 deadline 是否处于有效窗口内（未过期且跨度不超过上限）。 */
    public static boolean isValidMarker(long deadline, long now) {
        return deadline > now && deadline <= now + MAX_STEALTH_SPAN_MS;
    }

    /** 本进程状态或跨进程标记任一有效，即认为隐形窗口仍开启。 */
    public static boolean isStealthActive(long markerUntil, long localUntil, long now) {
        return isValidMarker(markerUntil, now) || isValidMarker(localUntil, now);
    }

    /** 序列化标记：纯十进制毫秒时间戳。 */
    public static String formatMarker(long deadline) {
        return Long.toString(deadline);
    }

    /**
     * 严格解析标记：只接受 1~19 位纯数字且大于 0。
     * <p>旧写法把整段文本直接交给 Long.parseLong，遇到半截内容或脏字符抛异常后又被吞掉，
     * 子进程会误以为隐形已结束，游戏界面就弹到前台。
     */
    public static long parseMarker(String text) {
        if (text == null) {
            return 0L;
        }
        String value = text.trim();
        if (value.isEmpty() || value.length() > 19) {
            return 0L;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return 0L;
            }
        }
        try {
            long parsed = Long.parseLong(value);
            return parsed > 0L ? parsed : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 原子写入隐形标记并回读校验；失败返回 false，调用方应拒绝拉起无保护的容器。 */
    public static boolean writeMarker(File filesDir, long deadline) {
        if (filesDir == null) {
            return false;
        }
        try {
            Path dir = filesDir.toPath();
            Files.createDirectories(dir);
            Path tmp = dir.resolve(MARKER_TMP_NAME);
            Path target = dir.resolve(MARKER_NAME);
            Files.write(tmp, formatMarker(deadline).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return readMarker(filesDir) == deadline;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读取并校验跨进程标记；文件不存在或内容损坏一律返回 0。 */
    public static long readMarker(File filesDir) {
        if (filesDir == null) {
            return 0L;
        }
        try {
            File file = new File(filesDir, MARKER_NAME);
            if (!file.isFile()) {
                return 0L;
            }
            return parseMarker(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** 清理正式标记与可能残留的临时文件。 */
    public static void clearMarker(File filesDir) {
        if (filesDir == null) {
            return;
        }
        try {
            Files.deleteIfExists(new File(filesDir, MARKER_NAME).toPath());
        } catch (Throwable ignored) {
        }
        try {
            Files.deleteIfExists(new File(filesDir, MARKER_TMP_NAME).toPath());
        } catch (Throwable ignored) {
        }
    }

    /** 补刀延迟列表副本，避免调用方修改共享数组。 */
    public static long[] reapplyDelays() {
        return Arrays.copyOf(REAPPLY_DELAYS_MS, REAPPLY_DELAYS_MS.length);
    }
}
