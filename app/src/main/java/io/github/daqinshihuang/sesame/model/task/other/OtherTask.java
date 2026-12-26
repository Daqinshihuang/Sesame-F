/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.other;

import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class OtherTask extends ModelTask {
    private static final String TAG = "OtherTask";
    /** 赚工分按小时限流：任务列表每小时刷新，同一小时只做一轮 */
    private static final String FLAG_JIAOFEI_HOUR = "OtherTask::jiaoFeiCardHour";
    /** 当天已无待办（HOUR_DONE 哨兵值） */
    private static final int HOUR_DONE = -1;

    private BooleanModelField haojiaWuyou;
    /** 赚工分（职业权益中心 job-right-center）：签到 + 做任务拿工分 */
    private BooleanModelField jiaoFeiCard;
    private IntegerModelField jiaoFeiCardInterval;

    @Override
    public String getName() {
        return "其他";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        BooleanModelField booleanModelField2 = new BooleanModelField("haojiaWuyou", "好家无忧卡", false);
        this.haojiaWuyou = booleanModelField2;
        modelFields.addField(booleanModelField2);
        jiaoFeiCard = new BooleanModelField("jiaoFeiCard", "赚工分 | 签到+任务", false);
        modelFields.addField(jiaoFeiCard);
        jiaoFeiCardInterval = new IntegerModelField("jiaoFeiCardInterval", "赚工分 | 任务间隔(毫秒)", 15000, 0, 60000);
        modelFields.addField(jiaoFeiCardInterval);
        return modelFields;
    }

    @Override
    public Boolean check() {
        return true;
    }

    @Override
    public void run() {
        try {
            if (this.haojiaWuyou != null && Boolean.TRUE.equals(this.haojiaWuyou.getValue())) {
                runHaoJia();
            }
            if (this.jiaoFeiCard != null && Boolean.TRUE.equals(this.jiaoFeiCard.getValue())) {
                runJiaoFeiCard();
            }
        } catch (Throwable th) {
            Log.i(TAG, "其他任务执行异常");
            Log.printStackTrace(TAG, th);
        }
    }


    private void runHaoJia() {
        Log.record("好家无忧卡开始执行");
        OtherTaskRequestGate.beginRound();
        try {
            if (OtherTaskRequestGate.isStopped()) {
                return;
            }
            // 闸门拒绝/接口空响应时 call() 返回空串：直接收工，不再 new JSONObject("") 抛异常
            String signResp = HaoJiaRpcCall.querySignIn();
            if (signResp == null || signResp.isEmpty()) {
                Log.i(TAG, "好家无忧卡签到查询无响应，本轮跳过");
                return;
            }
            JSONObject jSONObject = new JSONObject(signResp);
            JSONArray jSONArrayOptJSONArray = null;
            if (ok(jSONObject)) {
                JSONObject jSONObjectComponent = component(jSONObject, "independent_component_sign_in_00966139_independent_component_sign_in_recall");
                JSONObject jSONObjectOptJSONObject = jSONObjectComponent == null ? null : jSONObjectComponent.optJSONObject("content");
                JSONArray jSONArrayOptJSONArray2 = jSONObjectOptJSONObject == null ? null : jSONObjectOptJSONObject.optJSONArray("playSignInOrderInfoList");
                if (jSONArrayOptJSONArray2 != null && jSONArrayOptJSONArray2.length() > 0) {
                    JSONObject jSONObjectOptJSONObject2 = jSONArrayOptJSONArray2.optJSONObject(0);
                    JSONObject jSONObjectOptJSONObject3 = jSONObjectOptJSONObject2 == null ? null : jSONObjectOptJSONObject2.optJSONObject("playSignInTemplateInfo");
                    String strOptString = jSONObjectOptJSONObject3 == null ? "" : jSONObjectOptJSONObject3.optString("code");
                    JSONArray jSONArrayOptJSONArray3 = jSONObjectOptJSONObject2 == null ? null : jSONObjectOptJSONObject2.optJSONArray("signInRecordInfoList");
                    if (!strOptString.isEmpty() && !hasSignedToday(jSONArrayOptJSONArray3) && !OtherTaskRequestGate.isStopped() && ok(new JSONObject(HaoJiaRpcCall.doSignIn(strOptString)))) {
                        Log.record("好家无忧卡签到完成");
                    }
                }
            }
            if (OtherTaskRequestGate.isStopped()) {
                return;
            }
            String taskResp = HaoJiaRpcCall.queryTaskList();
            if (taskResp == null || taskResp.isEmpty()) {
                Log.i(TAG, "好家无忧卡任务列表无响应，本轮跳过");
                return;
            }
            JSONObject jSONObjectComponent2 = component(new JSONObject(taskResp), "independent_component_task_reward_00793835_independent_component_task_reward_query");
            JSONObject jSONObjectOptJSONObject4 = jSONObjectComponent2 == null ? null : jSONObjectComponent2.optJSONObject("content");
            if (jSONObjectOptJSONObject4 != null) {
                jSONArrayOptJSONArray = jSONObjectOptJSONObject4.optJSONArray("playTaskOrderInfoList");
            }
            if (jSONArrayOptJSONArray != null) {
                for (int i = 0; i < jSONArrayOptJSONArray.length(); i++) {
                    if (OtherTaskRequestGate.isStopped()) {
                        break;
                    }
                    if (i > 0) {
                        sleep(1500 + (long) (Math.random() * 1000));
                    }
                    JSONObject jSONObjectOptJSONObject5 = jSONArrayOptJSONArray.optJSONObject(i);
                    if (jSONObjectOptJSONObject5 != null && "init".equals(jSONObjectOptJSONObject5.optString("taskStatus")) && !"eventPush".equals(jSONObjectOptJSONObject5.optString("advanceType"))) {
                        JSONObject jSONObjectOptJSONObject6 = jSONObjectOptJSONObject5.optJSONObject("displayInfo");
                        String strOptString2 = jSONObjectOptJSONObject6 == null ? "" : jSONObjectOptJSONObject6.optString("activityName");
                        if (!containsRisk(strOptString2)) {
                            String strOptString3 = jSONObjectOptJSONObject5.optString("code");
                            int iOptInt = jSONObjectOptJSONObject6 == null ? 0 : jSONObjectOptJSONObject6.optInt("browseTime", 0);
                            if (iOptInt > 0) {
                                sleep(((long) iOptInt) * 1000);
                            }
                            if (!strOptString3.isEmpty() && !OtherTaskRequestGate.isStopped() && ok(new JSONObject(HaoJiaRpcCall.applyTask(strOptString3)))) {
                                Log.record("好家无忧卡完成任务 " + strOptString2);
                            }
                        }
                    }
                }
            }
        } catch (Throwable th) {
            Log.i(TAG, "好家无忧卡执行异常");
            Log.printStackTrace(TAG, th);
        }
    }

    private static JSONObject component(JSONObject jSONObject, String str) {
        JSONObject jSONObjectOptJSONObject = jSONObject == null ? null : jSONObject.optJSONObject("components");
        if (jSONObjectOptJSONObject == null) {
            return null;
        }
        return jSONObjectOptJSONObject.optJSONObject(str);
    }

    private static boolean containsRisk(String str) {
        return str.contains("流量") || str.contains("话费") || str.contains("理财") || str.contains("保险") || str.contains("购车") || str.contains("开通") || str.contains("办理") || str.contains("咨询") || str.contains("黄金");
    }

    private static boolean hasSignedToday(JSONArray jSONArray) {
        String str = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(new Date());
        for (int i = 0; jSONArray != null && i < jSONArray.length(); i++) {
            JSONObject jSONObjectOptJSONObject = jSONArray.optJSONObject(i);
            if (jSONObjectOptJSONObject != null && str.equals(jSONObjectOptJSONObject.optString("date").replaceAll("[^0-9]", ""))) {
                return true;
            }
        }
        return false;
    }

    private static boolean ok(JSONObject jSONObject) {
        return jSONObject != null && (jSONObject.optBoolean("success") || jSONObject.optBoolean("isSuccess") || "SUCCESS".equalsIgnoreCase(jSONObject.optString("resultCode")) || "200".equals(jSONObject.optString("resultCode")) || "处理成功".equals(jSONObject.optString("desc")));
    }

    private static void sleep(long millis) {
        OtherTaskRequestGate.pause(millis);
    }

    /** 赚工分：签到 + 做任务拿工分（job-right-center）。按小时限流，任务列表每小时刷新。 */
    private void runJiaoFeiCard() {
        int currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int lastHour = Status.getIntFlagToday(FLAG_JIAOFEI_HOUR);
        if (lastHour == currentHour || lastHour == HOUR_DONE) {
            return;
        }
        hitVerifyThisRound = false;
        try {
            OtherTaskRequestGate.beginRound();
            String resp = OtherTaskRpcCall.jiaoFeiCardQueryTask();
            if (resp == null || resp.isEmpty()) {
                Log.i(TAG, "赚工分:查询无响应");
                return;
            }
            JSONObject jo = new JSONObject(resp);
            if (!MessageUtil.checkSuccess(jo)) {
                return;
            }
            JSONObject res = component(jo, "independent_component_task_reward_01961455_independent_component_task_reward_query");
            JSONObject content = res == null ? null : res.optJSONObject("content");
            JSONArray taskList = content == null ? null : content.optJSONArray("playTaskOrderInfoList");
            if (taskList == null) {
                Log.i(TAG, "赚工分:无任务列表");
                Status.setIntFlagToday(FLAG_JIAOFEI_HOUR, HOUR_DONE);
                return;
            }
            int done = 0;
            int pending = 0;
            for (int i = 0; i < taskList.length(); i++) {
                if (OtherTaskRequestGate.isStopped() || hitVerifyThisRound) {
                    break;
                }
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String status = task.optString("taskStatus");
                String advanceType = task.optString("advanceType");
                String code = task.optString("code");
                // finish=已完成；eventPush=事件推送型（不能主动提交）
                if ("finish".equals(status) || "eventPush".equals(advanceType) || code.isEmpty()) {
                    continue;
                }
                pending++;
                if (doJiaoFeiCardTask(code)) {
                    done++;
                }
                long gap = jiaoFeiCardInterval == null ? 15000L : jiaoFeiCardInterval.getValue();
                if (gap > 0) {
                    sleep(gap);
                }
            }
            if (pending == 0) {
                Log.other("赚工分🪙今日已全部完成");
                Status.setIntFlagToday(FLAG_JIAOFEI_HOUR, HOUR_DONE);
                return;
            }
            if (hitVerifyThisRound) {
                // 撞到验证不写小时标记，下一轮重试
                Log.other("赚工分🪙本轮完成" + done + "个任务（待办" + pending + "个）因验证中断");
                return;
            }
            Log.other("赚工分🪙本轮完成" + done + "个任务（待办" + pending + "个）");
            Status.setIntFlagToday(FLAG_JIAOFEI_HOUR, Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        } catch (Throwable th) {
            Log.err(TAG, "赚工分执行异常:", th);
        }
    }

    /** 单个任务：apply 拿 recordNo → process 提交。返回是否真拿到工分。 */
    private boolean doJiaoFeiCardTask(String code) {
        try {
            String applyResp = OtherTaskRpcCall.jiaoFeiCardApplyTask(code);
            if (applyResp == null || applyResp.isEmpty()) {
                return false;
            }
            JSONObject applyJo = new JSONObject(applyResp);
            if (isNeedVerify(applyJo) || !MessageUtil.checkSuccess(applyJo)) {
                return false;
            }
            JSONObject applyRes = component(applyJo, "independent_component_task_reward_01961455_independent_component_task_reward_apply");
            JSONObject applyContent = applyRes == null ? null : applyRes.optJSONObject("content");
            JSONObject claimed = applyContent == null ? null : applyContent.optJSONObject("claimedTask");
            String recordNo = claimed == null ? "" : claimed.optString("recordNo");
            if (recordNo.isEmpty()) {
                return false;
            }
            String processResp = OtherTaskRpcCall.jiaoFeiCardProcessTask(code, recordNo);
            if (processResp == null || processResp.isEmpty()) {
                return false;
            }
            JSONObject processJo = new JSONObject(processResp);
            if (isNeedVerify(processJo) || !MessageUtil.checkSuccess(processJo)) {
                return false;
            }
            JSONObject processRes = component(processJo, "independent_component_task_reward_01961455_independent_component_task_reward_process");
            JSONObject processContent = processRes == null ? null : processRes.optJSONObject("content");
            JSONObject processed = processContent == null ? null : processContent.optJSONObject("processedTask");
            JSONObject displayInfo = processed == null ? null : processed.optJSONObject("displayInfo");
            if (displayInfo != null) {
                Log.other("赚工分🪙[" + displayInfo.optString("activityName") + "]"
                        + displayInfo.optString("activityValue") + displayInfo.optString("activitySubTitle"));
            }
            return true;
        } catch (Throwable th) {
            Log.err(TAG, "赚工分任务异常:", th);
            return false;
        }
    }

    /** 识别风控验证要求：命中立刻停，本轮不再继续打接口。 */
    private boolean isNeedVerify(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        String text = jo.toString();
        if (text.contains("请进行验证") || text.contains("操作安全")) {
            hitVerifyThisRound = true;
            Log.other("赚工分⚠️触发风控验证，本轮中止，下轮再试");
            return true;
        }
        return false;
    }

    /** 本轮是否撞到风控验证 */
    private boolean hitVerifyThisRound = false;
}
