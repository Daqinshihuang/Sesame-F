package io.github.daqinshihuang.sesame.model.task.manual;

import android.content.Context;

import io.github.daqinshihuang.sesame.data.ViewAppInfo;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.ui.HostBridge;
import io.github.daqinshihuang.sesame.util.Log;

/** 手动任务面板：按钮只发送受控命令，实际任务在支付宝注入进程执行。 */
public class ManualTaskModel extends ModelTask {

    private static final String TAG = "ManualTaskModel";

    @Override
    public String getName() {
        return "手动任务";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public ModelFields getFields() {
        ModelFields fields = new ModelFields();
        fields.addField(new EmptyModelField("manualWhackMole", "手动执行 | 森林打地鼠", () -> send("whackMole")));
        fields.addField(new EmptyModelField("manualEnergyRain", "手动执行 | 能量雨", () -> send("energyRain")));
        fields.addField(new EmptyModelField("manualSendBackAnimal", "手动执行 | 庄园遣返小鸡", () -> send("sendBackAnimal")));
        fields.addField(new EmptyModelField("manualFarmGame", "手动执行 | 庄园游戏改分", () -> send("farmGame")));
        return fields;
    }

    /** 手动任务不参与自动调度。 */
    @Override
    public Boolean check() {
        return false;
    }

    @Override
    public void run() {
    }

    private void send(String task) {
        try {
            Context context = ViewAppInfo.getContext();
            if (context == null) {
                Log.record("手动任务提交失败：应用上下文未就绪");
                return;
            }
            HostBridge.send(context, "manualTask", null, task, false);
            Log.record("手动任务已提交: " + task);
        } catch (Throwable t) {
            Log.err(TAG, "send manual task err:", t);
        }
    }
}
