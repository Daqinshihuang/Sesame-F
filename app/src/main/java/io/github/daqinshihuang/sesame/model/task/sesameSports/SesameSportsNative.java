package io.github.daqinshihuang.sesame.model.task.sesameSports;

import android.webkit.JavascriptInterface;

import io.github.daqinshihuang.sesame.util.Log;

/**
 * 后台 WebView 的 native 通道: 让页面里的 mock {@code AlipayJSBridge.call('mtop')} 走
 * 支付宝自己的 mtop 通道, 而不是裸 XHR。
 *
 * <p>裸 XHR 打 {@code acs.m.taobao.com} 没有 sign/timestamp 必然被拒 ({@code FAIL_SYS_ILLEGAL_ACCESS}),
 * 页面拿不到数据就一直停在骨架屏 —— 2026-12-13 09:13 自检实证: DOM 69 个节点、innerHTML 55KB,
 * 但 innerText 为空。这里换成 {@link SesameSportsRpcCall#rawJsonCall(String, String)},
 * 由支付宝 native 侧签名, 页面就能拿到真数据并完成渲染。
 *
 * <p>JS 侧调用是同步的: 页面在 WebView 的 JS 线程里等返回值。后台任务页面本身就不可见,
 * 阻塞几秒不影响用户。
 */
public class SesameSportsNative {

    private static final String TAG = "SportsNative";

    /** 页面调用: SesameNative.mtopCall(api, jsonData) -> 支付宝 mtop 原始 JSON 文本。 */
    @JavascriptInterface
    public String mtopCall(String api, String dataJson) {
        if (!SportsBridgePolicy.isAllowedMtopApi(api)) {
            return "{\"success\":false,\"error\":1,\"errorMessage\":\"api-not-allowed\"}";
        }
        String data = dataJson == null || dataJson.length() == 0 ? "{}" : dataJson;
        try {
            String r = SesameSportsRpcCall.rawJsonCall(api, data);
            if (r == null) {
                return "{\"success\":false,\"error\":1,\"errorMessage\":\"gate-blocked\"}";
            }
            return r;
        } catch (Throwable t) {
            Log.debug("[" + TAG + "] mtopCall " + api + " err: " + t);
            return "{\"success\":false,\"error\":1,\"errorMessage\":\"native:"
                    + t.getClass().getSimpleName() + "\"}";
        }
    }

    /** 页面探活: 判断 native 通道在不在。 */
    @JavascriptInterface
    public boolean ping() {
        return true;
    }

    /** 页面自报状态, 便于在模块日志里看页面到底走到哪一步。 */
    @JavascriptInterface
    public void trace(String what) {
        if (what != null && what.length() > 0) {
            Log.record("体育乐游记🕶️ 页面: " + (what.length() > 160 ? what.substring(0, 160) : what));
        }
    }
}
