package io.github.daqinshihuang.sesame.util;

/**
 * 登录态失效恢复策略（纯逻辑，无 Android 依赖）。
 *
 * <p>Android 10+ 后台启动 Activity 受限，{@code reLogin()} 里的 {@code startActivity(AlipayLogin)}
 * 在锁屏/后台挂机时经常被系统拦截，导致「需登录」状态长期卡住、任务链停摆。
 * 这里给出更短的恢复探测间隔与高优先级通知兜底：即使后台启动被拦，用户点一下通知即可恢复。
 */
public final class LoginRecoveryPolicy {

    /** 连续几次探活判定需要登录后，补发可点击的恢复通知。 */
    public static final int NOTIFY_AFTER_ATTEMPTS = 2;
    /** 恢复探测最大间隔：60 秒（原来最长 180 秒，挂机用户恢复太慢）。 */
    public static final long MAX_RETRY_DELAY_MS = 60_000L;
    public static final String ALERT_TITLE = "支付宝登录态已失效";
    public static final String ALERT_BODY = "点击重新登录，芝麻粒-F 任务将自动恢复";

    private LoginRecoveryPolicy() {
    }

    public static boolean shouldNotify(int attempt) {
        return attempt >= NOTIFY_AFTER_ATTEMPTS;
    }

    public static long retryDelayMillis(int attempt) {
        if (attempt <= 0) {
            return 0L;
        }
        return Math.min(attempt * 5_000L, MAX_RETRY_DELAY_MS);
    }
}
