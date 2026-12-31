package io.github.daqinshihuang.sesame.model.task.sesameSports;

import java.util.Locale;

/**
 * 后台 WebView 的 native 桥接安全策略（纯逻辑，可单测）。
 *
 * <p>任务下发的跳转链接不完全可信，因此只给阿里系授信域名挂载 {@code SesameNative} 桥接，
 * 且桥接内的 mtop 调用只允许支付宝生态的只读/任务类接口，拒绝资金、登录、授权等敏感接口。
 */
public final class SportsBridgePolicy {

    private static final String[] TRUSTED_HOST_SUFFIXES = {
            "alipay.com", "alipayobjects.com", "alipay.net",
            "taobao.com", "tmall.com", "alicdn.com", "tbcdn.cn"
    };

    private static final String[] ALLOWED_API_PREFIXES = {"alipay.", "com.alipay."};

    private static final String[] DENIED_API_KEYWORDS = {
            "trade", "pay", "transfer", "withdraw", "recharge", "bankcard", "credit",
            "oauth", "auth", "login", "password", "passwd", "sms", "captcha",
            "bind", "unbind", "security", "risk", "account"
    };

    private SportsBridgePolicy() {
    }

    /** 授信域名判定：解析 host 后做后缀精确匹配，挡住 {@code alipay.com.evil.com} 这类伪装。 */
    public static boolean allowBridgeHost(String url) {
        if (url == null || url.isEmpty()) {
            return false;
        }
        String low = url.toLowerCase(Locale.ROOT);
        int scheme = low.indexOf("://");
        if (scheme < 0) {
            return false;
        }
        String rest = low.substring(scheme + 3);
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == ':' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String host = rest.substring(0, end);
        if (host.isEmpty()) {
            return false;
        }
        for (String suffix : TRUSTED_HOST_SUFFIXES) {
            if (host.equals(suffix) || host.endsWith("." + suffix)) {
                return true;
            }
        }
        return false;
    }

    /** mtop 接口白名单：仅支付宝生态且不含资金/登录/授权等高风险关键字。 */
    public static boolean isAllowedMtopApi(String api) {
        if (api == null || api.isEmpty()) {
            return false;
        }
        String name = api.toLowerCase(Locale.ROOT);
        String body = null;
        for (String p : ALLOWED_API_PREFIXES) {
            if (name.startsWith(p)) {
                body = name.substring(p.length());
                break;
            }
        }
        if (body == null) {
            return false;
        }
        // 只在前缀之后匹配敏感词，避免 "alipay" 自身的 "pay" 误杀全部合法接口
        for (String keyword : DENIED_API_KEYWORDS) {
            if (body.contains(keyword)) {
                return false;
            }
        }
        return true;
    }
}
