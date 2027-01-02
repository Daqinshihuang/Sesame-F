package io.github.daqinshihuang.sesame.rpc.bridge;

import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.entity.RpcEntity;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.rpc.RpcStats;
import io.github.daqinshihuang.sesame.rpc.intervallimit.RpcIntervalLimit;
import io.github.daqinshihuang.sesame.util.ClassUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.NotificationUtil;
import io.github.daqinshihuang.sesame.util.RandomUtil;
import io.github.daqinshihuang.sesame.util.RunGeneration;
import io.github.daqinshihuang.sesame.util.ServerGuard;
import io.github.daqinshihuang.sesame.util.TaskCancelledException;
import io.github.daqinshihuang.sesame.util.ThrottleFeedback;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/** 新版 RPC 接口与抓包记录，最低支持支付宝 v10.3.96.8100 */
public class NewRpcBridge implements RpcBridge {

    private static final String TAG = NewRpcBridge.class.getSimpleName();

    private ClassLoader loader;

    private Object newRpcInstance;

    private Method parseObjectMethod;

    private Class<?>[] bridgeCallbackClazzArray;

    private Method newRpcCallMethod;

    @Override
    public RpcVersion getVersion() {
        return RpcVersion.NEW;
    }

    @Override
    public void load() throws Exception {
        loader = ApplicationHook.getClassLoader();
        try {
            Object service = XHelpers.callStaticMethod(XHelpers.findClass("com.alipay.mobile.nebulacore.Nebula", loader), "getService");
            Object extensionManager = XHelpers.callMethod(service, "getExtensionManager");
            Method getExtensionByName = extensionManager.getClass().getDeclaredMethod("createExtensionInstance", Class.class);
            getExtensionByName.setAccessible(true);
            newRpcInstance = getExtensionByName.invoke(null, loader.loadClass("com.alibaba.ariver.commonability.network.rpc.RpcBridgeExtension"));
            if (newRpcInstance == null) {
                Object nodeExtensionMap = XHelpers.callMethod(extensionManager, "getNodeExtensionMap");
                if (nodeExtensionMap != null) {
                    @SuppressWarnings("unchecked")
                    Map<Object, Map<String, Object>> map = (Map<Object, Map<String, Object>>) nodeExtensionMap;
                    for (Map.Entry<Object, Map<String, Object>> entry : map.entrySet()) {
                        Map<String, Object> map1 = entry.getValue();
                        for (Map.Entry<String, Object> entry1 : map1.entrySet()) {
                            if ("com.alibaba.ariver.commonability.network.rpc.RpcBridgeExtension".equals(entry1.getKey())) {
                                newRpcInstance = entry1.getValue();
                                break;
                            }
                        }
                    }
                }
                if (newRpcInstance == null) {
                    Log.i(TAG, "get newRpcInstance null");
                    throw new RuntimeException("get newRpcInstance is null");
                }
            }
            parseObjectMethod = loader.loadClass("com.alibaba.fastjson.JSON").getMethod("parseObject", String.class);
            Class<?> bridgeCallbackClazz = loader.loadClass("com.alibaba.ariver.engine.api.bridge.extension.BridgeCallback");
            bridgeCallbackClazzArray = new Class[]{bridgeCallbackClazz};
            newRpcCallMethod = newRpcInstance.getClass().getMethod("rpc"
                    , String.class
                    , boolean.class
                    , boolean.class
                    , String.class
                    , loader.loadClass(ClassUtil.JSON_OBJECT_NAME)
                    , String.class
                    , loader.loadClass(ClassUtil.JSON_OBJECT_NAME)
                    , boolean.class
                    , boolean.class
                    , int.class
                    , boolean.class
                    , String.class
                    , loader.loadClass("com.alibaba.ariver.app.api.App")
                    , loader.loadClass("com.alibaba.ariver.app.api.Page")
                    , loader.loadClass("com.alibaba.ariver.engine.api.bridge.model.ApiContext")
                    , bridgeCallbackClazz
            );
        } catch (Exception e) {
            Log.i(TAG, "get newRpcCallMethod err:");
            throw e;
        }
    }

    @Override
    public void unload() {
        newRpcCallMethod = null;
        bridgeCallbackClazzArray = null;
        parseObjectMethod = null;
        newRpcInstance = null;
        loader = null;
    }

    /** load() 成功后反射成员才可用; 未就绪时发请求会对 null Method invoke 直接 NPE。 */
    private boolean isLoaded() {
        return loader != null && newRpcInstance != null
                && parseObjectMethod != null && newRpcCallMethod != null;
    }

    /**
     * 代理回调的 Object 方法：宿主的 RPC 拦截链会把回调代理放进 ConcurrentHashMap，
     * 从而调用 hashCode()（此时 args 为 null）。原实现直接读 args.length 抛 NPE，
     * 整次 RPC 失败并被重试，是「系统繁忙/不支持 rpc/人气太旺」成串出现的直接原因之一。
     */
    private static Object proxyObjectMethod(Object proxy, Method method, Object[] args) {
        String name = method.getName();
        if ("hashCode".equals(name)) {
            return System.identityHashCode(proxy);
        }
        if ("equals".equals(name)) {
            return proxy == (args == null || args.length == 0 ? null : args[0]);
        }
        if ("toString".equals(name)) {
            return "SesameRpcCallback@" + Integer.toHexString(System.identityHashCode(proxy));
        }
        return null;
    }

    public String requestString(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        RpcEntity resRpcEntity = requestObject(rpcEntity, tryCount, retryInterval);
        if (resRpcEntity != null) {
            return resRpcEntity.getResponseString();
        }
        return null;
    }

    /**
     * 把调用方拼好的信封 JSON 原样发给 RpcBridgeExtension.rpc，不做任何字段加工。
     * 用来逐字节复现抓包里的真实请求（例如手点的 platformTaskSignUp 信封只有 4 个字段）。
     */
    @Override
    public String requestRawEnvelope(String method, String envelopeJson) {
        ServerGuard.requireAvailable(method);
        String replay = ServerGuard.blockedResponse(method, envelopeJson);
        if (replay != null) {
            return replay;
        }
        if (ApplicationHook.isOffline()) {
            return null;
        }
        final String[] result = new String[1];
        try {
            if (!isLoaded()) {
                Log.record("RPC桥未就绪(反射成员缺失), 跳过请求: " + method);
                return null;
            }
            RpcIntervalLimit.enterIntervalLimit(method);
            RpcCallTimeout.invoke(newRpcCallMethod, newRpcInstance, method, false, false, "json",
                    parseObjectMethod.invoke(null, envelopeJson),
                    "", null, true, false, 0, false, "", null, null, null,
                    Proxy.newProxyInstance(loader, bridgeCallbackClazzArray, new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method innerMethod, Object[] args) {
                            if (innerMethod.getDeclaringClass() == Object.class) {
                                return proxyObjectMethod(proxy, innerMethod, args);
                            }
                            if (args != null && args.length == 1 && "sendJSONResponse".equals(innerMethod.getName())) {
                                try {
                                    result[0] = (String) XHelpers.callMethod(args[0], "toJSONString");
                                } catch (Throwable ignored) {
                                }
                            }
                            return null;
                        }
                    })
            );
        } catch (TimeoutException e) {
            Log.record("RPC 请求超时（30秒），跳过本次：" + method);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Throwable t) {
            Log.error("raw envelope | method: " + method + " err:");
            Log.printStackTrace(t);
        }
        return result[0];
    }

    @Override
    public RpcEntity requestObject(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        String method = rpcEntity == null ? null : rpcEntity.getRequestMethod();
        // 只有该接口失败退避过才会真正等待；正常态零开销
        ThrottleFeedback.awaitBefore(method);
        long rpcStart = System.currentTimeMillis();
        RpcEntity result = null;
        try {
            result = doRequestObject(rpcEntity, tryCount, retryInterval);
            return result;
        } finally {
            RpcStats.onRpc(System.currentTimeMillis() - rpcStart);
            // 只回报失败：成功复位交给 ServerGuard 的分类，否则会把刚记下的风控退避立刻抹掉
            if (result == null) {
                ThrottleFeedback.onRpcFailure(method);
            }
        }
    }

    /**
     * 是否属于「数据不是合法 JSON」的确定性失败。
     *
     * <p>fastjson 的解析异常（如 {@code expect ':' at 0, name version}）说明请求参数或应答体本身
     * 不是 JSON，重试拿到的还是同一份内容，只会白等 600ms 再打两遍、把 error 日志刷成三条重复。
     */
    private static boolean isUnparsableJson(Throwable t) {
        return findJsonError(t) != null;
    }

    /** 取最内层的 JSON 解析异常；不是这类异常返回 null。 */
    private static Throwable findJsonError(Throwable t) {
        Throwable cur = t;
        Throwable found = null;
        for (int depth = 0; cur != null && depth < 8; depth++, cur = cur.getCause()) {
            String name = cur.getClass().getName();
            if (name.endsWith("JSONException") || name.endsWith("JsonParseException")) {
                found = cur;
            }
        }
        return found;
    }

    /** 一行式的 JSON 解析异常描述（类名 + 文案），用于替代整段堆栈。 */
    private static String describeJsonError(Throwable t) {
        Throwable json = findJsonError(t);
        if (json == null) {
            return t.getClass().getSimpleName();
        }
        return json.getClass().getSimpleName() + ": " + json.getMessage();
    }

    private RpcEntity doRequestObject(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        // 火力全开提升桥内重试次数；解除封印起请求间隔为 0，默认退避也同样跳过。
        tryCount = PerformanceMode.retryAttempts(tryCount);
        if (PerformanceMode.isCooldownOff()) {
            retryInterval = 0;
        }
        // 本代已作废就不再发请求，避免旧代继续消耗资产
        if (RunGeneration.isStale()) {
            throw new TaskCancelledException();
        }
        String method = rpcEntity.getRequestMethod();
        // 未就绪短路: load 失败/已卸载时反射成员为 null, 绝不进入重试循环空转(NPE)
        if (!isLoaded()) {
            Log.record("RPC桥未就绪(反射成员缺失), 跳过请求: " + method);
            return null;
        }
        // 服务端限流/验证冷却期内直接结束本轮，不再发请求
        ServerGuard.requireAvailable(method);
        // 该接口已命中限流/繁忙/活动内专用：冷却期内跳过，不发请求
        String replay = ServerGuard.blockedResponse(method, rpcEntity.getRequestData());
        if (replay != null) {
            rpcEntity.setResponseObject(ServerGuard.parseBody(replay), replay);
            return rpcEntity;
        }
        if (ApplicationHook.isOffline()) {
            return null;
        }
        int id = rpcEntity.hashCode();
        String data = rpcEntity.getRequestData();
        String relation = rpcEntity.getRequestRelation();
        try {
            int count = 0;
            do {
                count++;
                try {
                    RpcIntervalLimit.enterIntervalLimit(method);
                    RpcCallTimeout.invoke(newRpcCallMethod,
                            newRpcInstance, method, false, false, "json", parseObjectMethod.invoke(null, "{\"__apiCallStartTime\":" + System.currentTimeMillis() + ",\"apiCallLink\":\"XRiverNotFound\",\"execEngine\":\"XRiver\",\"operationType\":\"" + method + "\",\"requestData\":" + data + (relation == null ? "" : ",\"relationLocal\":" + relation) + "}"), "", null, true, false, 0, false, "", null, null, null, Proxy.newProxyInstance(loader, bridgeCallbackClazzArray, new InvocationHandler() {
                                @Override
                                public Object invoke(Object proxy, Method innerMethod, Object[] args) {
if (innerMethod.getDeclaringClass() == Object.class) {
                                        return proxyObjectMethod(proxy, innerMethod, args);
                                    }
                                    if (args != null && args.length == 1 && "sendJSONResponse".equals(innerMethod.getName())) {                                        try {
                                            Object obj = args[0];
                                            rpcEntity.setResponseObject(obj, (String) XHelpers.callMethod(obj, "toJSONString"));
                                            ServerGuard.onResponse(method, data, rpcEntity.getResponseString());
                                            if (!ServerGuard.isNoise(rpcEntity.getResponseString())
                                                    && !(Boolean) XHelpers.callMethod(obj, "containsKey", "success")
                                                    && !(Boolean) XHelpers.callMethod(obj, "containsKey", "isSuccess")) {
                                                rpcEntity.setError();
                                                MessageUtil.logRpcResponseWithoutSuccess("new rpc response",
                                                        rpcEntity.hashCode(), rpcEntity.getRequestMethod(),
                                                        rpcEntity.getRequestData(), rpcEntity.getResponseString());
                                            }
                                        } catch (Exception e) {
                                            rpcEntity.setError();
                                            Log.error("new rpc response | id: " + id + " | method: " + method + " err:");
                                            Log.printStackTrace(e);
                                        }
                                    }
                                    return null;
                                }
                            })
                    );
                    if (!rpcEntity.getHasResult()) {
                        return null;
                    }
                    if (!rpcEntity.getHasError()) {
                        return rpcEntity;
                    }
                    try {
                        String errorCode = (String) XHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                        if ("2000".equals(errorCode)) {
                            if (!ApplicationHook.isOffline()) {
                                ApplicationHook.setOffline(true);
                                NotificationUtil.updateStatusText("登录超时");
                                if (BaseModel.getTimeoutRestart().getValue()) {
                                    Log.record("尝试重新登录");
                                    ApplicationHook.reLogin();
                                }
                            }
                            return null;
                        }
                        return rpcEntity;
                    } catch (Exception e) {
                        Log.error("new rpc response | id: " + id + " | method: " + method + " get err:");
                        Log.printStackTrace(e);
                    }
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                } catch (TimeoutException e) {
                    Log.record("RPC 请求超时（30秒），跳过本次：" + method);
                    return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                } catch (Throwable t) {
                    // 请求体不是合法 JSON（fastjson 解析失败）是确定性错误：同一次请求重试 3 遍
                    // 只在同一份坏数据上打转，日志里就是几条一模一样的 JSONException + 整段堆栈
                    // （实机 2027-01-02 12:02 的 submitAnswer 即此形态）。这类失败只留一行可定位的
                    // 记录：带上请求参数与最内层异常文案，下次复现能直接看出是哪一段拼坏的。
                    if (isUnparsableJson(t)) {
                        Log.record("RPC数据非JSON，本次不再重试：" + method + "｜参数:"
                                + io.github.daqinshihuang.sesame.util.StringUtil.truncate(
                                        String.valueOf(data), 300)
                                + "｜" + describeJsonError(t));
                        return null;
                    }
                    Log.error("new rpc request | id: " + id + " | method: " + method + " err:");
                    Log.printStackTrace(t);
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            } while (count < tryCount);
            return null;
        } finally {
            Log.debug("New RPC\n方法: " + method + "\n参数: " + data + "\n数据: " + rpcEntity.getResponseString() + "\n");
        }
    }

    public RpcEntity newAsyncRequest(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        tryCount = PerformanceMode.retryAttempts(tryCount);
        if (PerformanceMode.isCooldownOff()) {
            retryInterval = 0;
        }
        String method = rpcEntity.getRequestMethod();
        // 未就绪短路: 同 doRequestObject, 防止对 null Method invoke 抛 NPE
        if (!isLoaded()) {
            Log.record("RPC桥未就绪(反射成员缺失), 跳过请求: " + method);
            return null;
        }
        ServerGuard.requireAvailable(method);
        String replay = ServerGuard.blockedResponse(method, rpcEntity.getRequestData());
        if (replay != null) {
            rpcEntity.setResponseObject(ServerGuard.parseBody(replay), replay);
            return rpcEntity;
        }
        if (ApplicationHook.isOffline()) {
            return null;
        }
        int id = rpcEntity.hashCode();
        String args = rpcEntity.getRequestData();
        try {
            int count = 0;
            do {
                count++;
                try {
                    RpcCallTimeout.invoke(newRpcCallMethod,
                                newRpcInstance, method, false, false, "json", parseObjectMethod.invoke(null, "{\"__apiCallStartTime\":" + System.currentTimeMillis() + ",\"apiCallLink\":\"XRiverNotFound\",\"execEngine\":\"XRiver\",\"operationType\":\"" + method + "\",\"requestData\":" + args + "}"), "", null, true, false, 0, false, "", null, null, null, Proxy.newProxyInstance(loader, bridgeCallbackClazzArray, new InvocationHandler() {
                                    @Override
                                    public Object invoke(Object proxy, Method innerMethod, Object[] innerArgs) {
                                        if (innerMethod.getDeclaringClass() == Object.class) {
                                            return proxyObjectMethod(proxy, innerMethod, innerArgs);
                                        }
                                        if (innerArgs.length == 1 && "sendJSONResponse".equals(innerMethod.getName())) {
                                            try {
                                                synchronized (rpcEntity) {
                                                    Object obj = innerArgs[0];
                                                    String result = (String) XHelpers.callMethod(obj, "toJSONString");
                                                    rpcEntity.setResponseObject(obj, result);
                                                    ServerGuard.onResponse(method, args, result);
                                                    if (!ServerGuard.isNoise(result)
                                                            && !(Boolean) XHelpers.callMethod(obj, "containsKey", "success")
                                                            && !(Boolean) XHelpers.callMethod(obj, "containsKey", "isSuccess")) {
                                                        rpcEntity.setError();
                                                        MessageUtil.logRpcResponseWithoutSuccess("new rpc response",
                                                                rpcEntity.hashCode(), rpcEntity.getRequestMethod(),
                                                                rpcEntity.getRequestData(), rpcEntity.getResponseString());
                                                    }
                                                    Thread thread = rpcEntity.getRequestThread();
                                                    if (thread != null) {
                                                        rpcEntity.notifyAll();
                                                    }
                                                }
                                            } catch (Exception e) {
                                                rpcEntity.setError();
                                                Log.error("new rpc response | id: " + id + " | method: " + method + " err:");
                                                Log.printStackTrace(e);
                                                synchronized (rpcEntity) {
                                                    Thread thread = rpcEntity.getRequestThread();
                                                    if (thread != null) {
                                                        rpcEntity.notifyAll();
                                                    }
                                                }
                                            }
                                        }
                                        return null;
                                    }
                                })
                    );
                    synchronized (rpcEntity) {
                        if (!rpcEntity.getHasResult()) {
                            rpcEntity.wait(30_000);
                        }
                    }
                    if (!rpcEntity.getHasResult()) {
                        return null;
                    }
                    if (!rpcEntity.getHasError()) {
                        return rpcEntity;
                    }
                    try {
                        String errorCode = (String) XHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                        if ("2000".equals(errorCode)) {
                            if (!ApplicationHook.isOffline()) {
                                ApplicationHook.setOffline(true);
                                NotificationUtil.updateStatusText("登录超时");
                                if (BaseModel.getTimeoutRestart().getValue()) {
                                    Log.record("尝试重新登录");
                                    ApplicationHook.reLogin();
                                }
                            }
                            return null;
                        }
                        return rpcEntity;
                    } catch (Exception e) {
                        Log.error("new rpc response | id: " + id + " | method: " + method + " get err:");
                        Log.printStackTrace(e);
                    }
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                } catch (TimeoutException e) {
                    Log.record("RPC 请求超时（30秒），跳过本次：" + method);
                    return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                } catch (Throwable t) {
                    // 请求体不是合法 JSON（fastjson 解析失败）是确定性错误：同一次请求重试 3 遍
                    // 只在同一份坏数据上打转，日志里就是几条一模一样的 JSONException + 整段堆栈
                    // （实机 2027-01-02 12:02 的 submitAnswer 即此形态）。这类失败只留一行可定位的
                    // 记录：带上请求参数与最内层异常文案，下次复现能直接看出是哪一段拼坏的。
                    if (isUnparsableJson(t)) {
                        Log.record("RPC数据非JSON，本次不再重试：" + method + "｜参数:"
                                + io.github.daqinshihuang.sesame.util.StringUtil.truncate(
                                        String.valueOf(args), 300)
                                + "｜" + describeJsonError(t));
                        return null;
                    }
                    Log.error("new rpc request | id: " + id + " | method: " + method + " err:");
                    Log.printStackTrace(t);
                    if (retryInterval < 0) {
                        try {
                            Thread.sleep(600 + RandomUtil.delay());
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    } else if (retryInterval > 0) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException e) {
                            Log.printStackTrace(e);
                            Thread.currentThread().interrupt();
                        }
                    }
                }
            } while (count < tryCount);
            return null;
        } finally {
            Log.debug("New RPC\n方法: " + method + "\n参数: " + args + "\n数据: " + rpcEntity.getResponseString() + "\n");
        }
    }

}
