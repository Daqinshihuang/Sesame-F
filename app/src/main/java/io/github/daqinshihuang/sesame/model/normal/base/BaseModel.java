package io.github.daqinshihuang.sesame.model.normal.base;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectAndCountModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.entity.AlipayAntMemberAdTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayAntMemberTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayrpcRequest;
import io.github.daqinshihuang.sesame.hook.CaptchaHook;
import lombok.Getter;

import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.ListModelField;
import io.github.daqinshihuang.sesame.model.task.protectEcology.ProtectEcology;
import io.github.daqinshihuang.sesame.util.*;
import io.github.daqinshihuang.sesame.util.idMap.*;

import java.util.ArrayList;

/**
 * 基础配置模块
 */
public class BaseModel extends Model {
     @Getter
    private static final BooleanModelField stayAwake = new BooleanModelField("stayAwake", "保持唤醒", true);
    @Getter
    private static final IntegerModelField.MultiplyIntegerModelField checkInterval = new IntegerModelField.MultiplyIntegerModelField("checkInterval", "执行间隔(分钟)", 20, 1, 12 * 60, 60_000);
    @Getter
    private static final ListModelField.ListJoinCommaToStringModelField execAtTimeList = new ListModelField.ListJoinCommaToStringModelField("execAtTimeList", "定时执行(关闭:-1)", ListUtil.newArrayList("065530", "2359", "24"));
    @Getter
    private static final ListModelField.ListJoinCommaToStringModelField wakenAtTimeList = new ListModelField.ListJoinCommaToStringModelField("wakenAtTimeList", "定时唤醒(关闭:-1)", ListUtil.newArrayList("0650", "2350"));
    @Getter
    private static final ListModelField.ListJoinCommaToStringModelField energyTime = new ListModelField.ListJoinCommaToStringModelField("energyTime", "只收能量时间(范围)", ListUtil.newArrayList("0700-0731"));
    @Getter
    private static final ChoiceModelField timedTaskModel = new ChoiceModelField("timedTaskModel", "定时任务模式", TimedTaskModel.SYSTEM, TimedTaskModel.nickNames);
    @Getter
    private static final BooleanModelField timeoutRestart = new BooleanModelField("timeoutRestart", "超时重启", true);
    @Getter
    private static final IntegerModelField.MultiplyIntegerModelField waitWhenException = new IntegerModelField.MultiplyIntegerModelField("waitWhenException", "异常等待时间(分钟)", 60, 0, 24 * 60, 60_000);
    @Getter
    public static final IntegerModelField backupConfigDays = new IntegerModelField("backupConfigDays", "备份配置保存数", 5)
            .setDescription("按天和按修改分别保留，超出后滚动覆盖");
    @Getter
    private static final SelectAndCountModelField rpcRequestList = new SelectAndCountModelField("rpcRequestList", "RPC请求列表及每日执行数(慎用)", new LinkedHashMap<>(), AlipayrpcRequest::getList, "请填写每日执行次数", 1, 100);
    @Getter
    private static final SelectModelField rpcRequestTaskList= new SelectModelField("rpcRequestTaskList", "RPC可选任务列表", new LinkedHashSet<>(), AlipayrpcRequest::getList,"长按仅移除列表项，请求内容在 rpcResquest.json 中配置");
    /** 链接任务单个每日最大执行次数（0 = 只收集不执行） */
    @Getter
    private static final IntegerModelField maxGameTaskSubmitPerDay = new IntegerModelField("maxGameTaskSubmitPerDay", "链接任务单个每日最大执行次数(0仅收集不执行)", 1, 0, 10);
    /**
     * 每个账号独立配置：勾选的「游戏任务 + 任务列表」不执行，默认空 = 全部执行。
     */
    @Getter
    private static final SelectModelField miniGameTaskDisallowList = new SelectModelField("miniGameTaskDisallowList", "跳转任务 | 不允许执行列表(游戏、第三方)", new LinkedHashSet<>(), MiniGameTaskListMap::getOptions);
    /**
     * 接口凭证自动更新：打开对应页面时从请求头里留下新凭证（目前支持 3小时公益）。
     * 默认开启，免去抓包工具；凭证值只存本地，不在设置页显示。
     */
    @Getter
    private static final BooleanModelField autoCredentialUpdate = new BooleanModelField("autoCredentialUpdate", "自动更新接口凭证", true)
            .setDescription("打开对应页面时自动更新凭证(如3小时公益)，无需抓包工具");

    public static boolean isMiniGameTaskDisallowed(String taskTitle, String listTitle) {
        return isMiniGameTaskDisallowed(taskTitle, "", listTitle);
    }

    /**
     * 带描述的判定：新键为「任务名[描述] + 任务列表类」，同时兼容历史只存任务名的旧键。
     */
    public static boolean isMiniGameTaskDisallowed(String taskTitle, String desc, String listTitle) {
        Set<String> value = miniGameTaskDisallowList.getValue();
        if (value == null) {
            return false;
        }
        return value.contains(MiniGameTaskListMap.key(MiniGameTaskListMap.name(taskTitle, desc), listTitle))
                || value.contains(MiniGameTaskListMap.key(taskTitle, listTitle));
    }
    @Override
    public String getName() {
        return "基础";
    }
    
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.BASE;
    }
    
    @Override
    public String getEnableFieldName() {
        return "启用模块";
    }
    
    public void boot(ClassLoader classLoader) {
        try {
            // 开关已迁到全局配置 AppConfig（模块级，不分账号）
            CaptchaHook.updateHooks(io.github.daqinshihuang.sesame.data.AppConfig.INSTANCE.getCloseCaptchaDialog());
            Log.record("✅ 验证码Hook配置已同步");
        } catch (Throwable t) {
            Log.printStackTrace("⚠️ 验证码Hook配置同步失败", t);
        }
    }
    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(stayAwake);
        modelFields.addField(checkInterval);
        modelFields.addField(execAtTimeList);
        modelFields.addField(wakenAtTimeList);
        modelFields.addField(energyTime);
        modelFields.addField(timedTaskModel);
        modelFields.addField(timeoutRestart);
        // 字段早已声明并被 AntForestV2 / OldRpcBridge 读取，但漏了注册，导致界面无法修改、恒为默认 60 分钟
        modelFields.addField(waitWhenException);
        modelFields.addField(backupConfigDays);
        modelFields.addField(rpcRequestList);
        modelFields.addField(rpcRequestTaskList);
        modelFields.addField(maxGameTaskSubmitPerDay);
        modelFields.addField(miniGameTaskDisallowList);
        // 凭证自动更新放在基础配置最下面：默认开启，绝大多数人不用管
        modelFields.addField(autoCredentialUpdate);
        // 多账号切换相关（自动切号、验证处理、账号限制）都是全局配置，
        // 已移到「多账号切换」统一设置页（AccountSwitchFields），不在基础分组里重复渲染
        return modelFields;
    }
    
    public static void initData() {
        new Thread(() -> {
            try {
                BaseModelRequestGate.pause(5000);
                ProtectEcology.initForest();
                ProtectEcology.initOcean();
                // 合种条目列表：这是「合种 | 日浇水量列表」勾选项的唯一数据来源，
                // 只靠任务执行时刷新的话，用户得先跑一轮「保护」才能在设置页看到条目，
                // 且没开「开启保护」就永远看不到。这里在启动后无条件刷新一次。
                ProtectEcology.refreshCooperateList(UserIdMap.getCurrentUid());
            }
            catch (Exception e) {
                Log.printStackTrace(e);
            }
        }).start();
    }
    
    public static void destroyData() {
        try {
            TreeIdMap.clear();
            ReserveIdMap.clear();
            AnimalIdMap.clear();
            MarathonIdMap.clear();
            NewAncientTreeIdMap.clear();
            BeachIdMap.clear();
            PlantSceneIdMap.clear();
            ForestHuntIdMap.clear();
            MemberCreditSesameTaskListMap.clear();
            AntForestVitalityTaskListMap.clear();
            AntForestHuntTaskListMap.clear();
            AntFarmDoFarmTaskListMap.clear();
            AntFarmDrawMachineTaskListMap.clear();
            AntKitchenTaskListMap.clear();
            AntDodoTaskListMap.clear();
            AntOceanAntiepTaskListMap.clear();
            AntOceanFishBlackListMap.clear();
            AntOrchardTaskListMap.clear();
            OrchardChouChouLeTaskListMap.clear();
            WelfareFundTaskListMap.clear();
            AntStallTaskListMap.clear();
            AntSportsTaskListMap.clear();
            AntMemberTaskListMap.clear();
            AlipayAntMemberTaskList.clear();
            AntMemberAdTaskListMap.clear();
            AlipayAntMemberAdTaskList.clear();
            // 这两个列表原先漏了 clear，切换账号后候选项会残留上一个账号的任务
            MonopolyTaskListMap.clear();
            GoldenBeansTaskListMap.clear();
            GoldenBeansMallItemMap.clear();
            PathThemeMapListMap.clear();
        }
        catch (Exception e) {
            Log.printStackTrace(e);
        }
    }
    
    public interface TimedTaskModel {
        
        int SYSTEM = 0;
        
        int PROGRAM = 1;
        
        String[] nickNames = {"系统计时", "程序计时"};
        
    }
    
    public static void initRpcRequest() {
        rpcRequestMap.load();
        rpcRequestMap.add("{\"methodName\":\"alipay.antforest.forest.h5.queryMiscInfo\",\"requestData\":[{\"queryBizType\":\"usingProp\",\"source\":\"SELF_HOME\",\"version\":\"20240201\"}]}", "查询森林使用道具(示例)");
        rpcRequestMap.add("{\"methodName\":\"alipay.antforest.forest.h5.updateUserConfig\",\"requestData\":[{\"configMap\":{\"inTeam\":\"Y\"},\"source\":\"chInfo_ch_appcenter__chsub_9patch\"}]}", "切换到组队浇水(示例)");
        rpcRequestMap.add("{\"methodName\":\"alipay.antforest.forest.h5.updateUserConfig\",\"requestData\":[{\"configMap\":{\"inTeam\":\"N\"},\"source\":\"chInfo_ch_appcenter__chsub_9patch\"}]}", "切换到个人主页(示例)");
        
        rpcRequestMap.save();
        
    }
    public static void taskRpcRequest() {
        
        // 1. 获取Map集合，增加空判断避免NPE
        Map<String, Integer> taskRpcList = rpcRequestList.getValue();
        if (taskRpcList == null || taskRpcList.isEmpty()) {
            // 集合为空时直接返回，避免无效遍历
            return;
        }
        // 2. 遍历Map的键值对
        rpcRequestMap.load();
        BaseModelRequestGate.beginRoundIfIdle();
        for (Map.Entry<String, Integer> taskRpc : taskRpcList.entrySet()) {
            // 本轮已熔断（风控/繁忙/连续失败/预算耗尽）：停止后续自主 RPC
            if (BaseModelRequestGate.isStopped()) {
                Log.record("自主调用⏹请求闸门已熔断，停止后续自主 RPC（"
                        + BaseModelRequestGate.stopDetail() + "）");
                break;
            }
            // 获取键（待解析的JSON字符串）和值（计数）
            String taskRpcRequestMethodAndData = taskRpc.getKey();
            Integer taskRpcCount = taskRpc.getValue();
            String taskRpcName = rpcRequestMap.get(taskRpcRequestMethodAndData);
            int taskRpcNameTodayCount = Status.getrpcRequestListToday(taskRpcName);
            if (taskRpcNameTodayCount >= taskRpcCount) {
                continue;
            }
            // 3. 解析JSON字符串，处理异常避免崩溃
            JSONObject taskRpcJo = null;
            try {
                //保守执行，不管是否异常均认为执行
                Status.rpcRequestListToday(taskRpcName, taskRpcNameTodayCount+1);
                // 先判空，再解析JSON
                if (taskRpcRequestMethodAndData == null || taskRpcRequestMethodAndData.isEmpty()) {
                    continue; // 跳过空字符串，继续下一次遍历
                }
                taskRpcJo = new JSONObject(taskRpcRequestMethodAndData);
                // 【可选】这里添加解析后的业务逻辑，比如获取JSON中的字段
                String methodName = taskRpcJo.getString("methodName"); // 假设JSON中有method字段
                String requestData = taskRpcJo.getString("requestData");     // 假设JSON中有data字段
                Log.debug("自主调用🈸RPC["+taskRpcName+"]第" + (taskRpcNameTodayCount+1)+"["+taskRpcCount+"]次\n方法：" + methodName + "\n参数：" + StringUtil.truncate(requestData, 200));
                //调用接口执行请求（统一闸门：预算/节拍/熔断/结果分级）
                String taskRpcResult = BaseModelRpcCall.call(methodName, requestData);
                if (taskRpcResult == null || taskRpcResult.isEmpty()) {
                    Log.debug("自主调用⏹RPC[" + taskRpcName + "]被闸门拒绝或空响应");
                    continue;
                }
                Log.debug("自主调用🈸RPC["+taskRpcName+"]返回\n数据：" + StringUtil.truncate(taskRpcResult, 200));
            }
            catch (JSONException e) {
                // 统一走 Log 出口（含脱敏与分级），避免裸 printStackTrace 绕过脱敏
                Log.err("BaseModel#自主RPC", "JSON解析失败，字符串内容："
                        + StringUtil.truncate(taskRpcRequestMethodAndData, 200), e);
            }
        }
    }
}