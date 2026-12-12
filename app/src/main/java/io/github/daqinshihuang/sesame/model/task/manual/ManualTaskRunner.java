package io.github.daqinshihuang.sesame.model.task.manual;

import java.util.concurrent.atomic.AtomicBoolean;

import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.model.task.antFarm.AntFarm;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestV2;
import io.github.daqinshihuang.sesame.util.Log;

/** 手动任务执行器：由 ApplicationHook 的后台线程在支付宝注入进程调用。 */
public final class ManualTaskRunner {

    private static final String TAG = "ManualTaskRunner";
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private ManualTaskRunner() {
    }

    public static void run(String task) {
        if (task == null) {
            return;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            Log.record("手动任务正在执行，跳过重复提交: " + task);
            return;
        }
        try {
            switch (task) {
                case "whackMole": {
                    AntForestV2 forest = Model.getModel(AntForestV2.class);
                    if (forest != null) {
                        forest.manualWhackMole(5);
                    }
                    break;
                }
                case "energyRain": {
                    AntForestV2 forest = Model.getModel(AntForestV2.class);
                    if (forest != null) {
                        forest.manualEnergyRain();
                    }
                    break;
                }
                case "sendBackAnimal": {
                    AntFarm farm = Model.getModel(AntFarm.class);
                    if (farm != null) {
                        farm.manualSendBackAnimal();
                    }
                    break;
                }
                case "farmGame": {
                    AntFarm farm = Model.getModel(AntFarm.class);
                    if (farm != null) {
                        farm.manualFarmGame();
                    }
                    break;
                }
                default:
                    Log.record("手动任务未知类型: " + task);
            }
        } catch (Throwable t) {
            Log.err(TAG, "manual task err: " + task, t);
        } finally {
            RUNNING.set(false);
        }
    }
}
