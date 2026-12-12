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
import io.github.daqinshihuang.sesame.util.Log;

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
        if (!this.checkIn.getValue().booleanValue()) {
            Log.record(getName() + "：领取签到奖励开关未开启，本轮跳过");
            return;
        }
        // 合并为单一实现：委托给「青春特权」的统一签到逻辑，与扩展任务共用
        // 同一份 doCheckIn 与每日标记 FLAG_CHECK_IN，同一天 / 同一轮只发一次签到请求，
        // 避免两套入口（独立模型 vs 扩展任务）重复调用。
        io.github.daqinshihuang.sesame.model.task.antMember.YouthPrivilege.runCheckInOnly();
    }
}
