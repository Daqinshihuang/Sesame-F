/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.hook;

import io.github.daqinshihuang.sesame.data.task.ModelTask;

public final class TaskLifecycle {

    public static final class Freeze {
    }

    public static void thaw(Freeze freeze) {
    }

    private TaskLifecycle() {
    }

    public static Freeze freezeIfIdle() {
        if (ModelTask.isAllTaskIdle()) {
            return new Freeze();
        }
        return null;
    }
}
