package io.github.daqinshihuang.sesame.data;

import io.github.daqinshihuang.sesame.entity.AlipayAntMemberAdTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayAntMemberTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayGoldenBeansMallItem;
import io.github.daqinshihuang.sesame.entity.AlipayGoldTicketTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayWelfareFundTaskList;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.idMap.AnimalIdMap;
import io.github.daqinshihuang.sesame.util.idMap.AntDodoTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntFarmDoFarmTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntFarmDrawMachineTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntKitchenTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntForestHuntTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntForestVitalityTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntMemberAdTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntMemberTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntOceanAntiepTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntOceanFishBlackListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntOrchardTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntSportsTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntStallTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.BeachIdMap;
import io.github.daqinshihuang.sesame.util.idMap.CooperationIdMap;
import io.github.daqinshihuang.sesame.util.idMap.FarmOrnamentsIdMap;
import io.github.daqinshihuang.sesame.util.idMap.GameCenterMallItemMap;
import io.github.daqinshihuang.sesame.util.idMap.GoldenBeansTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.GoldenBeansMallItemMap;
import io.github.daqinshihuang.sesame.util.idMap.MarathonIdMap;
import io.github.daqinshihuang.sesame.util.idMap.MemberBenefitIdMap;
import io.github.daqinshihuang.sesame.util.idMap.MemberCreditSesameTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.MonopolyTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.NewAncientTreeIdMap;
import io.github.daqinshihuang.sesame.util.idMap.OrchardChouChouLeTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.PathThemeMapListMap;
import io.github.daqinshihuang.sesame.util.idMap.PlantSceneIdMap;
import io.github.daqinshihuang.sesame.util.idMap.PromiseSimpleTemplateIdMap;
import io.github.daqinshihuang.sesame.util.idMap.ReserveIdMap;
import io.github.daqinshihuang.sesame.util.idMap.TreeIdMap;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;
import io.github.daqinshihuang.sesame.util.idMap.VitalityBenefitIdMap;
import io.github.daqinshihuang.sesame.util.idMap.GoldTicketTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.WelfareFundTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.ForestHuntIdMap;
import io.github.daqinshihuang.sesame.util.idMap.rpcRequestMap;

/**
 * 配置相关的预加载逻辑（原 SettingsActivity / NewSettingsActivity 中的初始化）。
 * miuix Compose 界面复用同一套数据，必须在这里完成 IdMap 加载与 ConfigV2.load，
 * 否则 SELECT_ONE / SELECT 等字段的选项列表为空。
 */
public final class ConfigPreload {

    private ConfigPreload() {
    }

    public static void prepare(String userId) {
        UserIdMap.setCurrentUserId(userId);
        UserIdMap.load(userId);
        CooperationIdMap.load(userId);
        VitalityBenefitIdMap.load(userId);
        GameCenterMallItemMap.load(userId);
        FarmOrnamentsIdMap.load(userId);
        MemberBenefitIdMap.load(userId);
        PromiseSimpleTemplateIdMap.load(userId);
        TreeIdMap.load();
        ReserveIdMap.load();
        AnimalIdMap.load();
        MarathonIdMap.load();
        NewAncientTreeIdMap.load();
        BeachIdMap.load();
        PlantSceneIdMap.load();
        rpcRequestMap.load();
        ForestHuntIdMap.load();
        MemberCreditSesameTaskListMap.load();
        AntForestVitalityTaskListMap.load();
        AntForestHuntTaskListMap.load();
        AntFarmDoFarmTaskListMap.load();
        AntFarmDrawMachineTaskListMap.load();
        AntKitchenTaskListMap.load();
        AntDodoTaskListMap.load();
        AntOceanAntiepTaskListMap.load();
        AntOceanFishBlackListMap.load();
        AntOrchardTaskListMap.load();
        OrchardChouChouLeTaskListMap.load();
        AntStallTaskListMap.load();
        AntSportsTaskListMap.load();
        PathThemeMapListMap.load();
        AntMemberTaskListMap.load();
        AlipayAntMemberTaskList.clear();
        AntMemberAdTaskListMap.load();
        AlipayAntMemberAdTaskList.clear();
        GoldenBeansTaskListMap.load();
        GoldenBeansMallItemMap.load();
        // 候选实体的静态缓存是注入进程写的，App 进程必须清一次才会重建
        AlipayGoldenBeansMallItem.clear();
        WelfareFundTaskListMap.load();
        AlipayWelfareFundTaskList.clear();
        GoldTicketTaskListMap.load();
        AlipayGoldTicketTaskList.clear();
        MonopolyTaskListMap.load();
        ConfigV2.load(userId);
    }

    public static boolean isEmpty(String userId) {
        return StringUtil.isEmpty(userId);
    }

    public static java.io.File getConfigFile(String userId) {
        if (StringUtil.isEmpty(userId)) {
            return FileUtil.getDefaultConfigV2File();
        }
        return FileUtil.getConfigV2File(userId);
    }
}
