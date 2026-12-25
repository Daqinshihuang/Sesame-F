package io.github.daqinshihuang.sesame.mtop.bridge;

import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.mtop.intervallimit.MtopIntervalLimit;
import io.github.daqinshihuang.sesame.hook.MtopSender;
import io.github.daqinshihuang.sesame.rpc.bridge.RpcCallTimeout;
import io.github.daqinshihuang.sesame.util.Log;

import java.lang.reflect.Method;

/**
 * MTOP 通用调用器（已接入限流）。
 *
 * 默认调用（读类接口，GET、不 WUA、15 秒超时，无 headers）：
 *   String resp = MtopCaller.call(loader,
 *       "mtop.tmall.farm.commonapi.get",
 *       "{\"bizParam\":\"{}\",\"bizType\":\"plantTree.showFruitList\"}");
 *
 * 高级调用（带 headers，headersJson 形如 {"asac":"xxx"}）：
 *   String resp = MtopCaller.call(loader, apiName, dataText,
 *       "{\"asac\":\"xxx\"}", false, true, 15000);
 *
 * 返回体 JSON 字符串；失败返回 null（会打日志）。
 */
public class MtopCaller {

    private static final String TAG = "MtopCaller";

    private static volatile Class<?> jsonClsCache;
    private static volatile Method putCache;
    private static volatile Class<?> methodEnumClsCache;
    private static volatile Method parseObjectMethodCache;

    public static String call(ClassLoader loader, String apiName, String dataText) {
        return call(loader, apiName, dataText, (String) null, false, false, 15000);
    }

    public static String call(ClassLoader loader, String apiName, String dataText,
                              boolean usePost, boolean needWua, int timeoutMs) {
        return call(loader, apiName, dataText, (String) null, usePost, needWua, timeoutMs);
    }

    public static String call(ClassLoader loader, String apiName, String dataText,
                              String headersJson,
                              boolean usePost, boolean needWua, int timeoutMs) {
        return call(loader, apiName, "1.0", dataText, headersJson, "", usePost, needWua, timeoutMs);
    }

    /**
     * 旧签名兼容：不带 ttid 的完整调用，ttid 传空（与改动前行为一致）。
     */
    public static String call(ClassLoader loader, String apiName, String apiVersion, String dataText,
                              String headersJson,
                              boolean usePost, boolean needWua, int timeoutMs) {
        return call(loader, apiName, apiVersion, dataText, headersJson, "", usePost, needWua, timeoutMs);
    }

    /**
     * 带 apiVersion / ttid 的完整调用。
     * <p>部分淘宝 H5 接口按请求 ttid 判定端能力：支付宝内 ttid 为空时，
     * 农场道具施肥（waterTimes &gt; 5）会被一键施肥上限限制；显式传淘宝端 ttid 才能一次施 20 次。
     * 其余调用保持空 ttid，与改动前一致。
     */
    public static String call(ClassLoader loader, String apiName, String apiVersion, String dataText,
                              String headersJson, String ttid,
                              boolean usePost, boolean needWua, int timeoutMs) {
        MtopIntervalLimit.enterIntervalLimit(apiName);

        try {
            Object svc = MtopHook.resolveInstance(loader);
            if (svc == null) {
                Log.i(TAG, "call 失败：MtopService 为 null，api=" + apiName);
                return null;
            }

            Class<?> jsonCls = ensureJsonCls(loader);
            if (jsonCls == null) {
                Log.i(TAG, "call 失败：fastjson JSONObject 不可用，api=" + apiName);
                return null;
            }
            Method put = ensurePut(jsonCls);
            if (put == null) {
                Log.i(TAG, "call 失败：JSONObject.put 不可用，api=" + apiName);
                return null;
            }

            Object map = XHelpers.newInstance(jsonCls);
            put.invoke(map, "apiName", apiName);
            put.invoke(map, "apiVersion", apiVersion == null || apiVersion.isEmpty() ? "1.0" : apiVersion);
            put.invoke(map, "dataText", dataText);
            put.invoke(map, "usePost", resolveMethodEnum(loader, usePost));
            put.invoke(map, "type", "originaljson");
            put.invoke(map, "timeout", timeoutMs > 0 ? timeoutMs : 15000);
            put.invoke(map, "needHttps", Boolean.TRUE);
            put.invoke(map, "needSpdy", Boolean.TRUE);
            put.invoke(map, "needWua", needWua ? Boolean.TRUE : Boolean.FALSE);
            put.invoke(map, "needEcodeSign", Boolean.FALSE);
            put.invoke(map, "shouldSkipAutoLogin", Boolean.FALSE);
            put.invoke(map, "ignore_aliauth_autologin", Boolean.FALSE);
            put.invoke(map, "isvOpenAppkey", "DEFAULT_AUTH");
            put.invoke(map, "isvAccessToken", "");
            put.invoke(map, "customHost", "");
            put.invoke(map, "ttid", ttid == null ? "" : ttid);
            put.invoke(map, "tb_eagleeyex_scm_project", "");

            Object headersObj;
            if (headersJson != null && !headersJson.isEmpty()) {
                headersObj = parseJson(loader, headersJson);
                if (headersObj == null) {
                    headersObj = XHelpers.newInstance(jsonCls);
                }
            } else {
                headersObj = XHelpers.newInstance(jsonCls);
            }
            put.invoke(map, "headers", headersObj);

            Object ret;
            try {
                final Object svcFinal = svc;
                final Object mapFinal = map;
                // 硬超时兜底: 基座异常时 syncRequestFastJson 可能无限挂起(3.9.0 卡死的挂死点之一),
                // 超时后放弃等待, 调用方拿到 null 走失败分支而不是拖死线程
                ret = RpcCallTimeout.call(() -> {
                    MtopSender.enterSelfCall();
                    try {
                        return XHelpers.callMethod(svcFinal, "syncRequestFastJson", mapFinal);
                    } finally {
                        MtopSender.exitSelfCall();
                    }
                }, (timeoutMs > 0 ? timeoutMs : 15000) + 5000L);
            } catch (java.util.concurrent.TimeoutException e) {
                Log.record(TAG + "⚠️ syncRequestFastJson 超时(" + ((timeoutMs > 0 ? timeoutMs : 15000) + 5000L)
                        + "ms), 已放弃等待, api=" + apiName);
                return null;
            } catch (Throwable t) {
                Log.err(TAG, "syncRequestFastJson 异常, api=" + apiName, t);
                return null;
            }
            if (ret == null) {
                Log.i(TAG, "call 返回 null，api=" + apiName);
                return null;
            }

            try {
                Object second = XHelpers.getObjectField(ret, "second");
                if (second != null) return String.valueOf(second);
                Object first = XHelpers.getObjectField(ret, "first");
                if (first != null) return String.valueOf(first);
            } catch (Throwable ignored) {
            }
            return String.valueOf(ret);
        } catch (Throwable t) {
            Log.err(TAG, "call 异常，api=" + apiName + " : " + t, t);
            return null;
        }
    }

    private static Class<?> ensureJsonCls(ClassLoader loader) {
        if (jsonClsCache != null) return jsonClsCache;
        try {
            Class<?> c = XHelpers.findClass("com.alibaba.fastjson.JSONObject", loader);
            jsonClsCache = c;
            return c;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method ensurePut(Class<?> jsonCls) {
        if (putCache != null) return putCache;
        try {
            Method m = jsonCls.getMethod("put", String.class, Object.class);
            putCache = m;
            return m;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object resolveMethodEnum(ClassLoader loader, boolean usePost) {
        try {
            if (methodEnumClsCache == null) {
                methodEnumClsCache = XHelpers.findClass(
                        "mtopsdk.mtop.domain.MethodEnum", loader);
            }
            return XHelpers.getStaticObjectField(
                    methodEnumClsCache, usePost ? "POST" : "GET");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object parseJson(ClassLoader loader, String json) {
        try {
            if (parseObjectMethodCache == null) {
                Class<?> jsonParserCls = XHelpers.findClass(
                        "com.alibaba.fastjson.JSON", loader);
                parseObjectMethodCache = jsonParserCls.getMethod("parseObject", String.class);
            }
            return parseObjectMethodCache.invoke(null, json);
        } catch (Throwable t) {
            Log.i(TAG, "parseJson 失败: " + t);
            return null;
        }
    }
}
