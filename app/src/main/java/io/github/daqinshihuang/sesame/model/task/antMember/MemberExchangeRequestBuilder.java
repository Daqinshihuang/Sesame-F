package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.UUID;

/**
 * 会员权益兑换 RPC 请求参数构造（纯逻辑，无 Android / Xposed 依赖）。
 *
 * <p>原来 {@code requestId = "requestId" + System.currentTimeMillis()} 在整点首枪 5 并发下
 * 会撞到同一毫秒，服务端按 requestId 幂等去重时直接丢掉后几件商品，是「点了没成功」的
 * 隐性原因之一。现在拼入商品 id 与随机串，保证同一毫秒内不同商品、不同请求互不碰撞；
 * 同时改用 JSONObject 构造，避免商品名 / ID 中带引号或反斜杠时把整个 JSON 打坏。
 */
public final class MemberExchangeRequestBuilder {

    private MemberExchangeRequestBuilder() {
    }

    public static String buildExchangeArgs(String benefitId, String itemId, String strategyType, String yuan,
                                           String alipayClientVersion, long nowMillis, String nonce) {
        String exchangeType = MemberGrabRules.exchangeType(strategyType, yuan);
        String requestId = "requestId" + nowMillis + safeToken(benefitId) + safeToken(nonce);
        JSONObject sourcePassMap = new JSONObject();
        JSONObject body = new JSONObject();
        try {
            sourcePassMap.put("alipayClientVersion", alipayClientVersion == null ? "" : alipayClientVersion);
            sourcePassMap.put("innerSource", "a159.b52659");
            sourcePassMap.put("mobileOsType", "Android");
            sourcePassMap.put("source", "");
            sourcePassMap.put("unid", UUID.randomUUID().toString());
            body.put("benefitId", benefitId == null ? "" : benefitId);
            body.put("cityCode", "510100");
            body.put("exchangeType", exchangeType);
            body.put("itemId", itemId == null ? "" : itemId);
            body.put("miniAppId", "");
            body.put("orderSource", "");
            body.put("requestId", requestId);
            body.put("requestSourceInfo", "SID:|5");
            body.put("sourcePassMap", sourcePassMap);
            body.put("userOutAccount", "");
            return new JSONArray().put(body).toString();
        } catch (Throwable t) {
            // 参数全是字符串，实际不会失败；返回空串让调用方按「空回包」处理，别发出坏 JSON
            return "";
        }
    }

    /** 只保留字母数字，便于拼进 requestId 且避免非法分隔符 */
    public static String safeToken(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length() && sb.length() < 16; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                sb.append(c);
            }
        }
        if (sb.length() < 6) {
            sb.append(UUID.randomUUID().toString().replace("-", ""), 0, 8);
        }
        return sb.toString();
    }
}
