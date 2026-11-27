/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.youthPrivilege;

import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.model.task.rewardSupport.IsolatedRewardTask;
import io.github.daqinshihuang.sesame.model.task.rewardSupport.RewardRunPolicy;
import io.github.daqinshihuang.sesame.util.Log;
import org.json.JSONObject;

public final class YouthPrivilege extends IsolatedRewardTask {
    private BooleanModelField checkIn;

    @Override
    public String getName() {
        return "青春特权签到";
    }

    @Override
    protected void addFields(ModelFields modelFields) {
        BooleanModelField booleanModelField = new BooleanModelField("checkIn", "领取签到奖励", false);
        this.checkIn = booleanModelField;
        modelFields.addField(booleanModelField);
    }

    @Override
    protected void execute(IsolatedRewardTask.Run run) throws Exception {
        JSONObject jSONObjectOptJSONObject = run.query("alipay.membertangram.biz.rpc.student.queryCheckInModel", "[{\"chInfo\":\"ch_appcenter__chsub_9patch\",\"skipTaskModule\":false}]").optJSONObject("studentCheckInInfo");
        if (jSONObjectOptJSONObject == null) {
            Log.record(getName() + "：未返回签到状态，本轮结束");
            return;
        }
        if (!RewardRunPolicy.mayCheckIn(jSONObjectOptJSONObject.optString("action"))) {
            Log.record(getName() + "：当前没有可执行的签到动作");
            return;
        }
        if (!this.checkIn.getValue().booleanValue()) {
            Log.record(getName() + "：可签到，领取开关未开启");
            return;
        }
        if (run.onceToday("checkIn", "alipay.membertangram.biz.rpc.student.checkIn", "[{\"source\":\"ch_appcenter__chsub_9patch\"}]", new IsolatedRewardTask.Allowed() {
            @Override
            public final boolean isAllowed() {
                return YouthPrivilege.this.checkIn.getValue().booleanValue();
            }
        }) != null) {
            Log.record(getName() + "：签到接口返回成功");
        }
    }
}
