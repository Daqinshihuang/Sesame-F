/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Sesame-GR (Dragon813)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.idMap.AntOrchardDrawTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntOrchardTaskListMap;

public class AlipayAntOrchardDrawTaskList extends IdAndName {
    public String icon;

    private static List<AlipayAntOrchardDrawTaskList> list;

    public AlipayAntOrchardDrawTaskList(String i, String n, String iconUrl) {
        id = i;
        name = n;
    icon = iconUrl;
    }

    public static List<AlipayAntOrchardDrawTaskList> getList() {
        if (list == null) {
            list = new ArrayList<>();
            for (Map.Entry<String, String> entry : AntOrchardDrawTaskListMap.getMap().entrySet()) {
                list.add(new AlipayAntOrchardDrawTaskList(entry.getKey(), entry.getKey(), entry.getValue()));
            }
        }
        return list;
    }

    public static void remove(String id) {
        getList();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
                break;
            }
        }
    }

}
