package io.github.daqinshihuang.sesame.model.task.other;

import org.json.JSONObject;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.util.Log;

/**
 * 其他任务（好家无忧卡）RPC 统一入口。
 *
 * <p>收口 {@code HaoJiaRpcCall} 对 {@code alipay.imasp.program.programInvoke} 的全部请求：
 * 先经 {@link OtherTaskRequestGate#allow(String, String)} 门控，再发请求，响应登记分级并走统一节拍；
 * 闸门拒绝返回空串（调用方已有空安全处理）。
 */
public final class OtherTaskRpcCall {

    private static final String TAG = "OtherTaskRpcCall";
    private static final String API = "alipay.imasp.program.programInvoke";

    private OtherTaskRpcCall() {
    }

    /** 统一调用：门控 → 发请求 → 登记结果 → 节拍。 */
    public static String call(String api, String data) {
        String category = categoryOf(api, data);
        if (!OtherTaskRequestGate.allow(requestKey(api, data), category)) {
            return "";
        }
        String resp;
        try {
            resp = ApplicationHook.requestString(api, data);
        } catch (Throwable t) {
            OtherTaskRequestGate.recordFailure();
            Log.i(TAG, "其他任务请求异常[" + api + "]：" + t.getClass().getSimpleName());
            OtherTaskRequestGate.sleep();
            throw t instanceof RuntimeException ? (RuntimeException) t : new RuntimeException(t);
        }
        OtherTaskRequestGate.record(resp);
        OtherTaskRequestGate.sleep();
        return resp == null ? "" : resp;
    }

    /** 接口路径 + 请求体（组件名/任务码）→ 其他任务每日预算分类。 */
    static String categoryOf(String api, String data) {
        String a = api == null ? "" : api.trim();
        String d = data == null ? "" : data;
        if (!a.contains("program.programInvoke") && !a.contains("programInvoke")) {
            return MemberActionBudget.CAT_OTHER_OTHER;
        }
        if (d.contains("independent_component_sign_in_recall") || d.contains("sign_in_00966139_independent_component_sign_in_recall")) {
            return MemberActionBudget.CAT_OTHER_HAOJIA_SIGN_QUERY;
        }
        if (d.contains("independent_component_sign_in_00966139_independent_component_sign_in\"")) {
            return MemberActionBudget.CAT_OTHER_HAOJIA_SIGN;
        }
        // 赚工分（job-right-center）：先于好家无忧卡判断——两个业务的组件名不重叠，顺序只为就近
        if (d.contains("job-right-center") || d.contains(JOB_RIGHT_OPERATION_ID)) {
            if (d.contains("01961456") || d.contains("sign_in")) {
                return MemberActionBudget.CAT_OTHER_JOB_SIGN;
            }
            if (d.contains("task_reward_process")) {
                return MemberActionBudget.CAT_OTHER_JOB_PROCESS;
            }
            if (d.contains("task_reward_apply")) {
                return MemberActionBudget.CAT_OTHER_JOB_APPLY;
            }
            return MemberActionBudget.CAT_OTHER_JOB_QUERY;
        }
        if (d.contains("independent_component_task_reward_query")) {
            return MemberActionBudget.CAT_OTHER_HAOJIA_TASK_QUERY;
        }
        if (d.contains("independent_component_task_reward_apply")) {
            return MemberActionBudget.CAT_OTHER_HAOJIA_TASK_APPLY;
        }
        if (d.contains("independent_component_sign_in")) {
            return MemberActionBudget.CAT_OTHER_HAOJIA_SIGN;
        }
        if (d.contains("independent_component_task_reward")) {
            return MemberActionBudget.CAT_OTHER_HAOJIA_TASK_APPLY;
        }
        return MemberActionBudget.CAT_OTHER_OTHER;
    }

    /** 同 key 去重键：接口路径 + 组件/任务码。 */
    static String requestKey(String api, String data) {
        String name = api == null ? "" : api.trim();
        String detail = detailOf(data);
        return detail.isEmpty() ? name : name + "|" + detail;
    }

    /** 从请求体提取首个组件/任务码，取不到返回空串。 */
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
                org.json.JSONArray arr = new org.json.JSONArray(t);
                jo = arr.length() > 0 ? arr.optJSONObject(0) : null;
            } else if (t.startsWith("{")) {
                jo = new JSONObject(t);
            }
            if (jo == null) {
                return "";
            }
            JSONObject components = jo.optJSONObject("components");
            if (components != null) {
                java.util.Iterator<String> it = components.keys();
                if (it.hasNext()) {
                    String key = it.next();
                    JSONObject body = components.optJSONObject(key);
                    String code = body == null ? "" : body.optString("code", "");
                    return code.isEmpty() ? key : key + ":" + code;
                }
            }
            String code = jo.optString("code", "");
            if (!code.isEmpty()) {
                return "code=" + code;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 赚工分（职业权益中心 job-right-center）的 operationParamIdentify */
    private static final String JOB_RIGHT_OPERATION_ID = "independent_component_program2024121902034600";
    private static final String JIAOFEI_QUERY_COMPONENT =
            "independent_component_task_reward_01961455_independent_component_task_reward_query";
    private static final String JIAOFEI_APPLY_COMPONENT =
            "independent_component_task_reward_01961455_independent_component_task_reward_apply";
    private static final String JIAOFEI_PROCESS_COMPONENT =
            "independent_component_task_reward_01961455_independent_component_task_reward_process";
    /** 赚工分：签到组件（必须调 sign_in 并带 code，recall 只是渲染不签到） */
    private static final String JIAOFEI_SIGNIN_COMPONENT =
            "independent_component_sign_in_01961456_independent_component_sign_in";
    /** 签到组件固定 code（抓包实证） */
    private static final String JIAOFEI_SIGNIN_CODE = "SIG2025010702647012";

    /**
     * 赚工分通用 programInvoke（channel=job-right-center）。
     * 与好家无忧卡的 channel / operationParamIdentify 不同，所以单独拼一次 body。
     */
    private static String jobRightInvoke(JSONObject components) {
        try {
            JSONObject body = new JSONObject();
            body.put("channel", "job-right-center");
            body.put("operationParamIdentify", JOB_RIGHT_OPERATION_ID);
            body.put("source", "job-right-center");
            body.put("components", components);
            return call(API, "[" + body + "]");
        } catch (Throwable th) {
            return "";
        }
    }

    /** 赚工分：查询可做任务列表 */
    public static String jiaoFeiCardQueryTask() {
        try {
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_QUERY_COMPONENT, new JSONObject());
            return jobRightInvoke(components);
        } catch (Throwable th) {
            return "";
        }
    }

    /** 赚工分：领取单个任务（拿 recordNo） */
    public static String jiaoFeiCardApplyTask(String code) {
        try {
            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_APPLY_COMPONENT, compBody);
            return jobRightInvoke(components);
        } catch (Throwable th) {
            return "";
        }
    }

    /** 赚工分：提交任务完成（拿工分） */
    public static String jiaoFeiCardProcessTask(String code, String recordNo) {
        try {
            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("outBizNo", System.currentTimeMillis());
            compBody.put("recordNo", recordNo);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_PROCESS_COMPONENT, compBody);
            return jobRightInvoke(components);
        } catch (Throwable th) {
            return "";
        }
    }

    /** 赚工分：执行签到 */
    public static String jiaoFeiCardSignIn() {
        try {
            JSONObject component = new JSONObject();
            component.put("code", JIAOFEI_SIGNIN_CODE);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_SIGNIN_COMPONENT, component);
            return jobRightInvoke(components);
        } catch (Throwable th) {
            return "";
        }
    }

    /** 赚工分：查询签到历史（code + cycleDateRange, yyyyMMdd） */
    public static String jiaoFeiCardSignInHistory(String startDate, String endDate) {
        try {
            JSONObject component = new JSONObject();
            component.put("code", JIAOFEI_SIGNIN_CODE);
            JSONObject range = new JSONObject();
            range.put("startDate", startDate);
            range.put("endDate", endDate);
            component.put("cycleDateRange", range);
            JSONObject components = new JSONObject();
            components.put(JIAOFEI_SIGNIN_COMPONENT + "_query_history", component);
            return jobRightInvoke(components);
        } catch (Throwable th) {
            return "";
        }
    }
}
