package io.github.daqinshihuang.sesame.model.task.antGame;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.mtop.bridge.MtopCaller;
import io.github.daqinshihuang.sesame.util.Log;

/**
 * 游戏任务统一完成入口（{@code antGame/TaskAlternative}）的 RPC 统一入口。
 *
 * <p>收口 TaskAlternative 的全部网络调用：13 处游戏中心/淘宝 {@code ApplicationHook.requestString}
 * 与 2 处 {@code MtopCaller.call}（淘宝任务上报 {@code notifyAlipayTaskFinish}、淘宝人生上报
 * {@code taobaolife.get antFinishTask}）。此前这些调用直连，无统一门控、无分类预算、无节拍、
 * 无连续失败熔断；本类按接口路径映射到 {@code MemberActionBudget} 的游戏任务分类
 * （{@code taskalt.*}），先经 {@link TaskAlternativeRequestGate#allow(String, String)} 门控，
 * 再发请求，响应登记分级并走统一节拍；闸门拒绝返回空对象 {@code "{}"}。
 *
 * <p>同 key 尝试上限依赖 {@link #detailOf(String)} 从请求体提取 appId / gameId / sceneId /
 * sceneCode / activityId / taskId / prizeId 等关键参数，避免同一游戏多档任务被误熔断。
 */
public final class TaskAlternativeRpcCall {

    private static final String TAG = "TaskAlternativeRpcCall";

    private TaskAlternativeRpcCall() {
    }

    /** 宿主上下文：主类不直连 ApplicationHook，统一从这里取（真实容器试玩需要 startActivity）。 */
    public static android.content.Context context() {
        return ApplicationHook.getContext();
    }

    /** 普通 RPC：门控 → 发请求 → 登记结果 → 节拍。 */
    public static String call(String api, String data) {
        String category = categoryOf(api, data);
        if (!TaskAlternativeRequestGate.allow(requestKey(api, data), category)) {
            return "{}";
        }
        String resp;
        try {
            resp = ApplicationHook.requestString(api, data);
        } catch (Throwable t) {
            TaskAlternativeRequestGate.recordFailure();
            Log.i(TAG, "游戏任务请求异常[" + api + "]：" + t.getClass().getSimpleName());
            TaskAlternativeRequestGate.sleep();
            throw t instanceof RuntimeException ? (RuntimeException) t : new RuntimeException(t);
        }
        TaskAlternativeRequestGate.record(resp);
        TaskAlternativeRequestGate.sleep();
        return resp == null ? "" : resp;
    }

    /** MTOP 调用（淘宝任务上报 / 淘宝人生上报）：同样先门控、登记、节拍。 */
    public static String callMtop(String api, String data, String ext) {
        String category = categoryOf(api, data);
        if (!TaskAlternativeRequestGate.allow(requestKey(api, data), category)) {
            return "{}";
        }
        String resp;
        try {
            resp = MtopCaller.call(ApplicationHook.getClassLoader(), api, data, ext,
                    false, false, 15000);
        } catch (Throwable t) {
            TaskAlternativeRequestGate.recordFailure();
            Log.i(TAG, "游戏任务 MTOP异常[" + api + "]：" + t.getClass().getSimpleName());
            TaskAlternativeRequestGate.sleep();
            throw t instanceof RuntimeException ? (RuntimeException) t : new RuntimeException(t);
        }
        TaskAlternativeRequestGate.record(resp);
        TaskAlternativeRequestGate.sleep();
        return resp == null ? "{}" : resp;
    }

    /** 接口路径（+ 请求体特征）→ 游戏任务每日预算分类。 */
    static String categoryOf(String api, String data) {
        String a = api == null ? "" : api.trim();
        String d = data == null ? "" : data;
        if (a.contains("queryGameComponent")) {
            return MemberActionBudget.CAT_TASKALT_COMPONENT;
        }
        if (a.contains("submitUserAction") || a.contains("submitEvent")
                || a.contains("submitUserPlayDurationAction")) {
            return MemberActionBudget.CAT_TASKALT_ENTER;
        }
        if (a.contains("drawGameCenterAward")) {
            return MemberActionBudget.CAT_TASKALT_AWARD;
        }
        if (a.contains("queryHomePage") || a.contains("completeBrowseTask")
                || a.contains("batchReceiveTaskPrize") || a.contains("queryRecommendGames")) {
            return MemberActionBudget.CAT_TASKALT_BROWSE;
        }
        if (a.contains("floatingball")) {
            return MemberActionBudget.CAT_TASKALT_FLOATING;
        }
        if (a.contains("queryCallAppSchema")) {
            return MemberActionBudget.CAT_TASKALT_SCHEMA;
        }
        if (a.contains("receiveLadderTaskPrize") || a.contains("receiveZlTaskPrize")) {
            return MemberActionBudget.CAT_TASKALT_PRIZE;
        }
        if (a.contains("notifyAlipayTaskFinish")) {
            return MemberActionBudget.CAT_TASKALT_TAOBAO;
        }
        if (a.contains("taobaolife") && d.contains("antFinishTask")) {
            return MemberActionBudget.CAT_TASKALT_TAOLIFE;
        }
        return MemberActionBudget.CAT_TASKALT_OTHER;
    }

    /** 同 key 去重键：接口路径 + 关键参数（appId / sceneId / activityId 等）。 */
    static String requestKey(String api, String data) {
        String name = api == null ? "" : api.trim();
        String detail = detailOf(data);
        return detail.isEmpty() ? name : name + "|" + detail;
    }

    /** 从请求体（JSON 数组首项或 JSON 对象）提取第一个关键参数，取不到返回空串。 */
    static String detailOf(String data) {
        if (data == null) {
            return "";
        }
        String t = data.trim();
        if (t.isEmpty()) {
            return "";
        }
        try {
            JSONObject jo = null;
            if (t.startsWith("[")) {
                JSONArray arr = new JSONArray(t);
                jo = arr.length() > 0 ? arr.optJSONObject(0) : null;
            } else if (t.startsWith("{")) {
                jo = new JSONObject(t);
            }
            if (jo == null) {
                return "";
            }
            for (String key : new String[]{"appId", "gameId", "sceneId", "sceneCode", "activityId",
                    "taskId", "prizeId", "trafficDriverId", "taskCode", "convertTag"}) {
                String value = jo.optString(key, "");
                if (!value.isEmpty()) {
                    return key + "=" + value;
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }
}
