package io.github.daqinshihuang.sesame.rpc.bridge;

import org.json.JSONException;
import org.json.JSONObject;
import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.data.RuntimeInfo;
import io.github.daqinshihuang.sesame.entity.RpcEntity;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.rpc.RpcStats;
import io.github.daqinshihuang.sesame.rpc.intervallimit.RpcIntervalLimit;
import io.github.daqinshihuang.sesame.util.*;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.TimeoutException;

public class OldRpcBridge implements RpcBridge {

    private static final String TAG = OldRpcBridge.class.getSimpleName();

    private ClassLoader loader;

    private Class<?> h5PageClazz;

    private Method rpcCallMethod;

    private Method getResponseMethod;

    private Object curH5PageImpl;

    @Override
    public RpcVersion getVersion() {
        return RpcVersion.NEW;
    }

    public void load() throws Exception {
        loader = ApplicationHook.getClassLoader();
        try {
            h5PageClazz = loader.loadClass(ClassUtil.H5PAGE_NAME);
            Log.i(TAG, "rpc loadClass successfully");
        } catch (ClassNotFoundException t) {
            Log.err(TAG, "rpc loadClass err:", t);
            throw new RuntimeException(t);
        } catch (Throwable t) {
            Log.err(TAG, "rpc loadClass err:", t);
            throw t;
        }
        if (rpcCallMethod == null) {
            try {
                rpcCallMethod = loader.loadClass("com.alipay.mobile.nebulaappproxy.api.rpc.H5RpcUtil").getMethod(
                        "rpcCall", String.class, String.class, String.class,
                        boolean.class, loader.loadClass(ClassUtil.JSON_OBJECT_NAME), String.class, boolean.class, h5PageClazz,
                        int.class, String.class, boolean.class, int.class, String.class);
                getResponseMethod = loader.loadClass("com.alipay.mobile.nebulaappproxy.api.rpc.H5Response").getMethod("getResponse");
                Log.i(TAG, "get oldRpcCallMethod successfully");
            } catch (Exception e) {
                Log.i(TAG, "get oldRpcCallMethod err:");
                throw e;
            }
        }
    }

    @Override
    public void unload() {
        getResponseMethod = null;
        rpcCallMethod = null;
        h5PageClazz = null;
        loader = null;
    }

    /** load() 成功后反射成员才可用; 未就绪时发请求会对 null Method invoke 直接 NPE。 */
    private boolean isLoaded() {
        return loader != null && h5PageClazz != null
                && rpcCallMethod != null && getResponseMethod != null;
    }

    public String requestString(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        RpcEntity resRpcEntity = requestObject(rpcEntity, tryCount, retryInterval);
        if (resRpcEntity != null) {
            return resRpcEntity.getResponseString();
        }
        return null;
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

    private RpcEntity doRequestObject(RpcEntity rpcEntity, int tryCount, int retryInterval) {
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
        String args = rpcEntity.getRequestData();
        try {
            int count = 0;
            do {
                count++;
                Object resp;
                try {
                    RpcIntervalLimit.enterIntervalLimit(method);
                    if (rpcCallMethod.getParameterTypes().length == 12) {
                        resp = RpcCallTimeout.invoke(rpcCallMethod,
                                null, method, args, "", true, null, null, false, curH5PageImpl, 0, "", false, -1);
                    } else {
                        resp = RpcCallTimeout.invoke(rpcCallMethod,
                                null, method, args, "", true, null, null, false, curH5PageImpl, 0, "", false, -1, "");
                    }
                } catch (TimeoutException e) {
                    Log.record("RPC 请求超时（30秒），跳过本次：" + method);
                    return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                } catch (Throwable t) {
                    rpcEntity.setError();
                    Log.error("old rpc request | id: " + id + " | method: " + method + " err:");
                    Log.printStackTrace(t);
                    if (t instanceof InvocationTargetException) {
                        Throwable cause = t.getCause();
                        if (cause != null) {
                            String msg = cause.getMessage();
                            if (!StringUtil.isEmpty(msg)) {
                                if (msg.contains("登录超时")) {
                                    if (!ApplicationHook.isOffline()) {
                                        ApplicationHook.setOffline(true);
                                        NotificationUtil.updateStatusText("登录超时");
                                        if (BaseModel.getTimeoutRestart().getValue()) {
                                            Log.record("尝试重新登录");
                                            ApplicationHook.reLogin();
                                        }
                                    }
                                } else if (msg.contains("[1004]") && "alipay.antmember.forest.h5.collectEnergy".equals(method)) {
                                    /*
                                     * 1004 是「系统忙」的请求级软拒绝，不是账号被限制：
                                     * 以前这里直接按「异常等待时间」(默认 60 分钟) 把森林整模块停掉，
                                     * 实机日志里 23:59 命中一次就停到次日 00:59，整段收能量窗口无人值守。
                                     * 现在交给森林降档：L1 只放慢、L2 起才给短冷却（上限 3 分钟）。
                                     */
                                    String uid = io.github.daqinshihuang.sesame.util.idMap.UserIdMap.getCurrentUid();
                                    long pause = io.github.daqinshihuang.sesame.model.task.antForest.ForestCollectThrottle
                                            .softRejectPauseMs(uid, BaseModel.getWaitWhenException().getValue());
                                    if (pause > 0) {
                                        long waitTime = System.currentTimeMillis() + pause;
                                        RuntimeInfo.getInstance().put(RuntimeInfo.RuntimeInfoKey.ForestPauseTime, waitTime);
                                        NotificationUtil.updateStatusText("异常");
                                        Log.record("系统繁忙[1004]#森林冷却至" + TimeUtil.getCommonDate(waitTime));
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
                                } else if (msg.contains("MMTPException")) {
                                    try {
                                        String jsonString = "{\"resultCode\":\"FAIL\",\"memo\":\"MMTPException\",\"resultDesc\":\"MMTPException\"}";
                                        rpcEntity.setResponseObject(new JSONObject(jsonString), jsonString);
                                        return rpcEntity;
                                    } catch (JSONException e) {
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
                                    continue;
                                }
                            }
                        }
                    }
                    return null;
                }
                try {
                    String resultStr = (String) getResponseMethod.invoke(resp);
                    JSONObject resultObject = new JSONObject(resultStr);
                    rpcEntity.setResponseObject(resultObject, resultStr);
                    // 限流/验证/繁忙/不支持 rpc：按类别降频，不再走内部重试与逐条错误日志
                    ServerGuard.onResponse(method, args, resultObject);
                    // 「系统繁忙」由 ServerGuard 按接口冷却，不能当成离线：否则整轮任务停摆
                    if (!ServerGuard.isNoise(resultStr)
                            && !resultObject.optBoolean("success")
                            && !resultObject.optBoolean("isSuccess")) {
                        rpcEntity.setError();
                        MessageUtil.logRpcResponseWithoutSuccess("old rpc response", id, method, args,
                                rpcEntity.getResponseString());
                    }
                    return rpcEntity;
                } catch (Throwable t) {
                    Log.error("old rpc response | id: " + id + " | method: " + method + " get err:");
                }
                return null;
            } while (count < tryCount);
            return null;
        } finally {
            Log.debug("Old RPC\n方法: " + method + "\n参数: " + args + "\n数据: " + rpcEntity.getResponseString() + "\n");
        }
    }

}
