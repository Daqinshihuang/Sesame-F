package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.daqinshihuang.sesame.data.ConfigV2;
import io.github.daqinshihuang.sesame.data.ModelFields;

import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.StringModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.data.task.TaskAttemptPolicy;
import io.github.daqinshihuang.sesame.data.task.TaskAward;
import io.github.daqinshihuang.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.daqinshihuang.sesame.entity.AlipayAntMemberAdTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayAntMemberTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayMemberCreditSesameTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayWelfareFundTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayGoldTicketTaskList;
import io.github.daqinshihuang.sesame.entity.MemberBenefit;
import io.github.daqinshihuang.sesame.util.idMap.GoldTicketTaskListMap;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.model.base.TaskCommon;
import io.github.daqinshihuang.sesame.model.base.TaskAlternative;
import io.github.daqinshihuang.sesame.model.extensions.ExtensionsHandle;
import io.github.daqinshihuang.sesame.model.task.antGame.GameTask;
import io.github.daqinshihuang.sesame.model.task.antOrchard.AntOrchard;
import io.github.daqinshihuang.sesame.model.task.antOrchard.AntOrchardRpcCall;
import io.github.daqinshihuang.sesame.util.*;
import io.github.daqinshihuang.sesame.util.idMap.AntMemberAdTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.AntMemberTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.MemberBenefitIdMap;
import io.github.daqinshihuang.sesame.util.idMap.MemberCreditSesameTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.PromiseSimpleTemplateIdMap;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class AntMember extends BaseAntMember {

    private static final String TAG = AntMember.class.getSimpleName();

    /** 轮内快照：同一轮内多次读取首页/签到日历/凭证页/黄金票首页/积分球列表合并为一次请求。 */
    private static final MemberHomeCache memberCache = new MemberHomeCache();

    private static JSONObject cachedJson(String key, MemberHomeCache.Loader loader) {
        try {
            String raw = memberCache.get(key, loader, System.currentTimeMillis());
            return raw == null ? null : new JSONObject(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    private static JSONObject memberHome() {
        return cachedJson(MemberHomeCache.KEY_MEMBER_HOME, AntMemberRpcCall::queryHome);
    }

    private static JSONObject certPage(int page, int pageSize) {
        return cachedJson(MemberHomeCache.PREFIX_CERT_PAGE + page + ":" + pageSize,
                () -> AntMemberRpcCall.queryPointCert(page, pageSize));
    }

    private static JSONObject signCalendarRaw() {
        return cachedJson(MemberHomeCache.KEY_SIGN_CALENDAR, AntMemberRpcCall::queryMemberSigninCalendar);
    }

    private static String pointBallListStr() {
        return memberCache.get(MemberHomeCache.KEY_POINT_BALL_LIST, AntMemberRpcCall::queryPointBallList,
                System.currentTimeMillis());
    }

    /** 解析响应串：空/非法一律返回 null，由调用方按「本轮不可用」处理。 */
    private static JSONObject parseQuiet(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * `doFarmTask` 已发出、但响应不足以判定成败的游戏中心任务：{@code taskId -> 任务标题}。
     * <p>由 {@link #verifyPendingTasks()} 在列表处理完后按任务列表状态核对。
     */
    private final Map<String, String> pendingVerifyTasks = new LinkedHashMap<>();


    /** 同轮核对配置（见 TaskAlternative.verify） */
    private static final TaskAlternative.VerifyConfig VERIFY_CFG = new TaskAlternative.VerifyConfig(
            "AntMember", "AntMemberTaskList", "会员任务（新版）", "游戏中心", true, msg -> Log.other(msg));

    /** 游戏中心宝箱每日上限（首页 {@code taskModule.dailyTaskCertCntUpperLimit} 的兜底值）。 */
    private static final int GAME_CENTER_CERT_LIMIT = 30;

    /** 「会员任务丨新旧切换」的当日标记：一侧确认无待做任务后置位，两侧都置位就当天停手。 */
    private static final String FLAG_SWITCH_NEW_DONE = "MemberTaskSwitch::newDone";
    private static final String FLAG_SWITCH_LEGACY_DONE = "MemberTaskSwitch::legacyDone";
    private static final String FLAG_SWITCH_BOTH_DONE = "MemberTaskSwitch::bothDone";
    /** 每天最多来回切几次：防止两侧都判「做完」时反复翻面 */
    private static final String INT_SWITCH_TIMES = "MemberTaskSwitch::times";
    private static final int MAX_SWITCH_PER_DAY = 4;

    @Override
    public String getName() {
        return "会员";
    }
    
    @Override
    public ModelGroup getGroup() {
        return ModelGroup.MEMBER;
    }

    private BooleanModelField AntMemberTask;
    private BooleanModelField AutoAntMemberTaskList;
    private SelectModelField AntMemberTaskList;

    // 会员任务（旧版）：原「会员广告任务」开关，恢复重构前的会员任务流程；新版由 AntMemberTask 承载
    private BooleanModelField enableAdTask;
    private BooleanModelField AutoAntMemberAdTaskList;
    private SelectModelField AntMemberAdTaskList;

    /**
     * 会员任务丨新旧切换：打开后新版与旧版互斥，同一时间只跑一侧；
     * 一侧今日无待做任务后自动切到另一侧，两侧都做完就当天停手。
     */
    private BooleanModelField memberTaskAutoSwitch;

    private BooleanModelField memberSign;
    private SelectModelField memberPointExchangeBenefitList;
    /** 额外兑换商品：权益列表之外的兜底候选，勾选顺序接在主列表之后 */
    private SelectModelField memberPointExchangeExtraList;
    // ===== GR 积分兑换扩展：整点秒杀 / 额外按名称兑换 =====
    private BooleanModelField memberPointExchangeSecKill;
    /** 10 点整点开关：绝大多数活动集中在 10 点与 20 点，用开关代替手写时间点 */
    private BooleanModelField memberSecKillAtTen;
    private BooleanModelField memberSecKillAtTwenty;
    private StringModelField memberPointExchangeSecKillTimes;
    /** 整点秒杀爆发窗口内是否让其他模块暂停（用户可关） */
    private BooleanModelField memberSecKillBurstYield;
    /** 秒杀成功后通过支付宝独立通知渠道提醒，待支付订单也会提示 */
    private BooleanModelField memberSecKillSuccessNotify;
    /** 秒杀库存自动刷新区间：前秒,后秒,间隔秒（整点前 N 秒到整点后 M 秒内每 K 秒刷一次库存） */
    private StringModelField memberPointExchangeStockRefresh;
    // ===== 积分许愿（wishCamp）：每天 7 次、每次扣 30 积分；仅部分账号有该活动 =====
    private BooleanModelField wishCamp;
    private IntegerModelField wishCampInterval;
    
    private BooleanModelField collectSesame;
    private BooleanModelField AutoMemberCreditSesameTaskList;
    private SelectModelField MemberCreditSesameTaskList;
    private BooleanModelField SesameGrowthBehavior;
    private BooleanModelField promise;
    private SelectModelField promiseList;
    private BooleanModelField enableGameCenter;
    private BooleanModelField midnightCash;

    public boolean midnightCashEnabled() {
        return midnightCash != null && Boolean.TRUE.equals(isEnable()) && Boolean.TRUE.equals(midnightCash.getValue());
    }

    /** 黄金票：总开关 enableGoldTicketTask 之下分为签到 / 提取 / 任务三路 */
    private BooleanModelField enableGoldTicketTask;
    private BooleanModelField enableGoldTicketSign;
    private BooleanModelField enableGoldTicketConsume;
    private BooleanModelField enableGoldTicketBrowse;
    private BooleanModelField AutoGoldTicketTaskList;
    private SelectModelField GoldTicketTaskList;

    private BooleanModelField KuaiDiFuLiJia;

    /** 芝麻炼金：消耗芝麻粒炼金 */
    private BooleanModelField sesameAlchemy;
    /** 芝麻炼金：签到 */
    private BooleanModelField sesameAlchemySign;
    /** 芝麻积分：宝箱 */
    private BooleanModelField pointTreasureBox;

    /** 网商银行福利金 */
    private BooleanModelField welfareFund;
    private BooleanModelField welfareFundSign;
    private BooleanModelField welfareFundTask;
    private BooleanModelField AutoWelfareFundTaskList;
    private SelectModelField WelfareFundTaskList;

    /** 商家服务：签到 / 开门打卡 */
    private BooleanModelField merchantSignIn;
    private BooleanModelField merchantKMDK;

    /** 蚂蚁保障：父开关，控制下面四路动作是否执行 */
    private BooleanModelField insGroup;
    private BooleanModelField insBeanSignIn;
    private BooleanModelField insBeanExchangeBubbleBoost;
    private BooleanModelField insBeanExchangeGoldenTicket;
    private BooleanModelField insGainSumInsured;



    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        // 新旧两侧互斥：开关本身不绑定依赖，避免用户同时打开后两边各跑一遍
        modelFields.addField(memberTaskAutoSwitch = new BooleanModelField("memberTaskAutoSwitch", "会员任务丨新旧切换", false)
                .setDescription("打开后新版与旧版会员任务互斥：只启用一侧，一侧今日做完自动切到另一侧，不会同时开启"));
        modelFields.addField(AntMemberTask = new BooleanModelField("AntMemberTask", "会员任务（新版）", false));
        modelFields.addField(AutoAntMemberTaskList = new BooleanModelField("AutoAntMemberTaskList", "会员任务（新版） | 自动黑名单", true).setDependsOn("AntMemberTask"));
        modelFields.addField(AntMemberTaskList = new SelectModelField("AntMemberTaskList", "会员任务（新版） | 黑名单列表", new LinkedHashSet<>(), AlipayAntMemberTaskList::getList).setDependsOn("AutoAntMemberTaskList"));
        modelFields.addField(enableAdTask = new BooleanModelField("AntMemberAdTask", "会员任务（旧版）", false));
        modelFields.addField(AutoAntMemberAdTaskList = new BooleanModelField("AutoAntMemberAdTaskList", "会员任务（旧版） | 自动黑名单", true).setDependsOn("AntMemberAdTask"));
        modelFields.addField(AntMemberAdTaskList = new SelectModelField("AntMemberAdTaskList", "会员任务（旧版） | 黑名单列表", new LinkedHashSet<>(), AlipayAntMemberAdTaskList::getList).setDependsOn("AutoAntMemberAdTaskList"));
        modelFields.addField(memberSign = new BooleanModelField("memberSign", "会员签到", false));
        modelFields.addField(wishCamp = new BooleanModelField("wishCamp", "会员积分 | 积分许愿", false)
                .setDescription("支付宝会员「积分许愿」：每天 7 次、每次扣 30 积分；仅部分账号有该活动，没活动的账号自动跳过"));
        modelFields.addField(wishCampInterval = new IntegerModelField("wishCampInterval", "会员积分 | 许愿间隔(毫秒)", 3000, 2000, 8000)
                .setDependsOn("wishCamp"));
        // 会员积分：父开关统一控制「秒杀兑换」下的商品、时间点与刷新节奏，避免平铺一长串
        modelFields.addField(memberPointExchangeSecKill = new BooleanModelField("memberPointExchangeSecKill", "会员积分 | 秒杀兑换", true));
        modelFields.addField(memberPointExchangeBenefitList = new SelectModelField("memberPointExchangeBenefitList", "会员积分 | 权益列表", new LinkedHashSet<>(), MemberBenefit::getList,
                "只列 10 点/20 点限量需抢的商品，勾选顺序即秒杀顺序；列表为空时点右上角刷新，或用「手动添加」")
                .setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberPointExchangeExtraList = new SelectModelField("memberPointExchangeExtraList", "会员积分 | 额外兑换", new LinkedHashSet<>(), MemberBenefit::getAllList,
                "权益列表没有的商品可在这里按名称搜索勾选，排在权益列表之后")
                .setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberSecKillAtTen = new BooleanModelField("memberSecKillAtTen", "会员积分 | 10 点", true).setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberSecKillAtTwenty = new BooleanModelField("memberSecKillAtTwenty", "会员积分 | 20 点", true).setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberPointExchangeSecKillTimes = new StringModelField("memberPointExchangeSecKillTimes", "会员积分 | 自定义时间(可留空)", "").setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberSecKillBurstYield = new BooleanModelField("memberSecKillBurstYield", "会员积分 | 暂停其他任务", true).setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberSecKillSuccessNotify = new BooleanModelField("memberSecKillSuccessNotify", "会员积分 | 秒杀成功通知", true)
                .setDescription("由支付宝发出高优先级通知；可在系统通知的「芝麻粒-F 秒杀成功」渠道中单独设置铃声和震动")
                .setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(memberPointExchangeStockRefresh = new StringModelField("memberPointExchangeStockRefresh", "会员积分 | 库存刷新(前秒,后秒,间隔秒)", "30,180,10")
                .setDescription("只填一个数字表示间隔秒")
                .setDependsOn("memberPointExchangeSecKill"));
        modelFields.addField(collectSesame = new BooleanModelField("collectSesame", "芝麻粒 | 领取", false));
        modelFields.addField(AutoMemberCreditSesameTaskList = new BooleanModelField("AutoMemberCreditSesameTaskList", "芝麻粒任务 | 自动黑名单", true).setDependsOn("collectSesame"));
        modelFields.addField(MemberCreditSesameTaskList = new SelectModelField("MemberCreditSesameTaskList", "芝麻粒任务 | 黑名单列表", new LinkedHashSet<>(), AlipayMemberCreditSesameTaskList::getList).setDependsOn("AutoMemberCreditSesameTaskList"));
        modelFields.addField(SesameGrowthBehavior = new BooleanModelField("SesameGrowthBehavior", "攒芝麻分进度", false));
        modelFields.addField(midnightCash = new BooleanModelField("gameCenterMidnightCash",
                "游戏中心丨兑换10元", false));
        modelFields.addField(enableGameCenter = new BooleanModelField("enableGameCenter", "游戏中心 | 乐园豆", false));        //modelFields.addField(promise = new BooleanModelField("promise", "生活记录 | 坚持做", false));
        //modelFields.addField(promiseList = new SelectModelField("promiseList", "生活记录 | 坚持做列表", new LinkedHashSet<>(), PromiseSimpleTemplate::getList));
        modelFields.addField(KuaiDiFuLiJia = new BooleanModelField("KuaiDiFuLiJia", "我的快递 | 福利加", false));
        modelFields.addField(sesameAlchemy = new BooleanModelField("sesameAlchemy", "芝麻炼金 | 炼金", false));
        modelFields.addField(sesameAlchemySign = new BooleanModelField("sesameAlchemySign", "芝麻炼金 | 签到", false));
        modelFields.addField(pointTreasureBox = new BooleanModelField("pointTreasureBox", "芝麻积分 | 宝箱", false));
        modelFields.addField(enableGoldTicketTask = new BooleanModelField("enableGoldTicketTask", "黄金票", false));
        modelFields.addField(enableGoldTicketSign = new BooleanModelField("enableGoldTicketSign", "黄金票 | 签到", false).setDependsOn("enableGoldTicketTask"));
        modelFields.addField(enableGoldTicketConsume = new BooleanModelField("enableGoldTicketConsume", "黄金票 | 提取", false).setDependsOn("enableGoldTicketTask"));
        modelFields.addField(enableGoldTicketBrowse = new BooleanModelField("enableGoldTicketBrowse", "黄金票 | 任务", false).setDependsOn("enableGoldTicketTask"));
        modelFields.addField(AutoGoldTicketTaskList = new BooleanModelField("AutoGoldTicketTaskList", "黄金票任务 | 自动黑名单", true).setDependsOn("enableGoldTicketBrowse"));
        modelFields.addField(GoldTicketTaskList = new SelectModelField("GoldTicketTaskList", "黄金票任务 | 黑名单列表", new LinkedHashSet<>(), AlipayGoldTicketTaskList::getList).setDependsOn("AutoGoldTicketTaskList"));
        modelFields.addField(welfareFund = new BooleanModelField("welfareFund", "福利金", false));
        modelFields.addField(welfareFundSign = new BooleanModelField("welfareFundSign", "福利金 | 签到", true).setDependsOn("welfareFund"));
        modelFields.addField(welfareFundTask = new BooleanModelField("welfareFundTask", "福利金 | 任务", true).setDependsOn("welfareFund"));
        modelFields.addField(AutoWelfareFundTaskList = new BooleanModelField("AutoWelfareFundTaskList", "福利金任务 | 自动黑名单", true).setDependsOn("welfareFundTask"));
        modelFields.addField(WelfareFundTaskList = new SelectModelField("WelfareFundTaskList", "福利金任务 | 黑名单列表", new LinkedHashSet<>(), AlipayWelfareFundTaskList::getList).setDependsOn("AutoWelfareFundTaskList"));
        modelFields.addField(merchantSignIn = new BooleanModelField("merchantSignIn", "商家服务 | 签到", false));
        modelFields.addField(merchantKMDK = new BooleanModelField("merchantKMDK", "商家服务 | 开门打卡", false));
        // 蚂蚁保障：四路动作原来平铺在同一页，收进一个父开关，展开后仍是各自独立开关
        modelFields.addField(insGroup = new BooleanModelField("insGroup", "蚂蚁保障", true));
        modelFields.addField(insBeanSignIn = new BooleanModelField("insBeanSignIn", "蚂蚁保障 | 安心豆签到", false).setDependsOn("insGroup"));
        modelFields.addField(insBeanExchangeBubbleBoost = new BooleanModelField("insBeanExchangeBubbleBoost", "蚂蚁保障 | 安心豆兑换时光加速器", false).setDependsOn("insGroup"));
        modelFields.addField(insBeanExchangeGoldenTicket = new BooleanModelField("insBeanExchangeGoldenTicket", "蚂蚁保障 | 安心豆兑换黄金票", false).setDependsOn("insGroup"));
        modelFields.addField(insGainSumInsured = new BooleanModelField("insGainSumInsured", "蚂蚁保障 | 保障金领取", false).setDependsOn("insGroup"));
        return modelFields;
    }
    
    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️蚂蚁会员:当前为仅收能量时间");
            return false;
        }
        return true;
    }
    
    @Override
    public void run() {
        try {
            // 每轮重置节拍器/循环守卫并按北京业务日校验每日预算
            beginMemberRound();
            // 跨轮清空快照：上一轮读到的首页/凭证/黄金票内容已可能被写操作改变
            memberCache.invalidateAll();
            // 映射是进程内存态，重启后为空，每轮先按账号载入（当天不会重复拉列表）
            AntMemberTaskListMap.load();
            AntMemberAdTaskListMap.load();
            //初始任务列表：拉取成功才写当日标记，失败留到下一轮重试
            if (!hasFlag("BlackList::initMember")) {
                if (initMemberTaskListMap(AutoAntMemberTaskList.getValue(), AutoMemberCreditSesameTaskList.getValue(),
                        AntMemberTask.getValue() || enableAdTask.getValue(), collectSesame.getValue())) {
                    flagDay("BlackList::initMember");
                }
            }
            else if (AntMemberTaskListMap.getMap().isEmpty() && !hasFlag("BlackList::initMemberRecover")) {
                // 当天已初始化过、映射却为空：补拉一次，否则配置页候选项会一直是空的
                if (initMemberTaskListMap(AutoAntMemberTaskList.getValue(), AutoMemberCreditSesameTaskList.getValue(),
                        AntMemberTask.getValue() || enableAdTask.getValue(), collectSesame.getValue())) {
                    flagDay("BlackList::initMemberRecover");
                }
            }
            
            if (memberSign.getValue()) {
                memberSign();
            }
            if (wishCamp != null && Boolean.TRUE.equals(wishCamp.getValue())) {
                runWishCamp();
            }
            
            boolean autoSwitch = Boolean.TRUE.equals(memberTaskAutoSwitch.getValue());
            if (autoSwitch) {
                normalizeMemberTaskSwitch();
            }
            boolean runNewTask = Boolean.TRUE.equals(AntMemberTask.getValue());
            boolean runLegacyTask = Boolean.TRUE.equals(enableAdTask.getValue());
            if (runNewTask || runLegacyTask) {
                if (!hasFlag("MemberTask::queryPointCertDone")) {
                    if (queryPointCert(1, 8)) {
                        flagDay("MemberTask::queryPointCertDone");
                    }
                }
            }
            if (runLegacyTask && Boolean.TRUE.equals(AutoAntMemberAdTaskList.getValue())) {
                // 旧版候选项与旧版黑名单：与新版列表分开维护，互不覆盖
                Set<String> blackList = MessageUtil.presetBlackList("AntMember", "AntMemberAdTaskList");
                Set<String> whiteList = new LinkedHashSet<>();
                whiteList.add("会员签到");
                whiteList.add("会员积分");
                whiteList.add("游戏中心");
                whiteList.add("黄金票");
                whiteList.add("福利金");
                whiteList.add("网商银行");
                whiteList.add("蚂蚁积分");
                whiteList.add("攒积分");
                MessageUtil.syncTaskBlackList("会员任务（旧版）", "AntMemberAdTaskList", blackList, whiteList, AntMemberAdTaskList);
            }
            if (runNewTask) {
                // 新版会员任务：统一任务列表（含浏览、游戏、广告任务），旧版黑名单条目一并生效
                Set<String> memberBlacklist = new LinkedHashSet<>();
                if (AntMemberTaskList.getValue() != null) {
                    memberBlacklist.addAll(AntMemberTaskList.getValue());
                }
                if (AntMemberAdTaskList.getValue() != null) {
                    memberBlacklist.addAll(AntMemberAdTaskList.getValue());
                }
                if (!autoSwitch || !hasFlag(FLAG_SWITCH_NEW_DONE)) {
                    if (runMemberTaskList(memberBlacklist) && autoSwitch) {
                        switchMemberTaskSide(true);
                    }
                }
            } else if (runLegacyTask) {
                // 旧版会员任务：重构前的接口与浏览上报流程，黑名单单独一份
                Set<String> legacyBlacklist = AntMemberAdTaskList.getValue() == null
                        ? new LinkedHashSet<>() : AntMemberAdTaskList.getValue();
                if (!autoSwitch || !hasFlag(FLAG_SWITCH_LEGACY_DONE)) {
                    if (runLegacyMemberTaskList(legacyBlacklist) && autoSwitch) {
                        switchMemberTaskSide(false);
                    }
                }
            }
            
            // 权益库每天无条件刷新一次：勾选列表与整点秒杀的候选都依赖它
            if (!hasFlag("MemberTask::memberPointExchangeBenefitDone")) {
                if (refreshPointBenefitLibrary()) {
                    flagDay("MemberTask::memberPointExchangeBenefitDone");
                }
            }
            AntMemberExchange.scheduleSecKill(this, AntMemberExchange.secKillTimesFor(this), memberPointExchangeSecKill.getValue());
            if (collectSesame.getValue()) {
                CheckInTaskRpcManager();
                collectSesame();
            }
            
            //芝麻积攒进度
            if (SesameGrowthBehavior.getValue()) {
                handleGrowthGuideTasks();
                queryAndCollect();
            }
            // 我的快递任务
            if (KuaiDiFuLiJia.getValue()) {
                RecommendTask();
                OrdinaryTask();
            }
            if (enableGoldTicketTask.getValue()) {
                goldTicket();
            }
            if (enableGameCenter.getValue()) {
                // 游戏中心（签到/平台任务/乐豆/赚现金任务/抽金币）
                GameCenter.run();
                // 会员场景（xlyy_WJCNJT）宝箱领取：GameCenter 未覆盖这一步，单独补上
                //游戏中心试玩得积分任务（浮球时长，极速结项并以首页回读确认）
                handleGameCenterBrowseTask();
                //先开已有待开宝箱（满30上限也需开启，防当日失效）
                gameCenterTaskPrize();
                //推进战令玩法任务赚宝箱（仅 GAME_ACTION，厂商动作码上报，回读进度确认）
                handleGameCenterWarOrderTasks();
                //再开本轮新赚到的宝箱
                gameCenterTaskPrize();
            }
            // 芝麻炼金（消耗芝麻粒炼金 + 签到）与芝麻积分宝箱。
            // 炼金金豆夺宝（签到/任务/小游戏/芝麻粒换豆）已统一到「金豆夺宝」独立模块，这里不再保留重复开关。
            if (sesameAlchemy.getValue() || sesameAlchemySign.getValue() || pointTreasureBox.getValue()) {
                SesameAlchemy.run(sesameAlchemy.getValue(), sesameAlchemySign.getValue(),
                        false, null, false, 0, 0,
                        pointTreasureBox.getValue());
            }
            // 商家服务：签到 / 开门打卡
            if (merchantSignIn.getValue() || merchantKMDK.getValue()) {
                if (MerchantService.transcodeCheck()) {
                    if (merchantSignIn.getValue()) {
                        MerchantService.taskListQueryV2();
                    }
                    if (merchantKMDK.getValue()) {
                        MerchantService.merchantKMDK();
                    }
                }
            }
            // 蚂蚁保障：安心豆签到/兑换、保障金领取（父开关关闭时整块不做）
            if (insGroup.getValue() && (insBeanSignIn.getValue() || insBeanExchangeBubbleBoost.getValue()
                    || insBeanExchangeGoldenTicket.getValue() || insGainSumInsured.getValue())) {
                Set<String> insuranceTasks = new HashSet<>();
                if (insBeanSignIn.getValue()) {
                    insuranceTasks.add("beanSignIn");
                }
                if (insBeanExchangeBubbleBoost.getValue()) {
                    insuranceTasks.add("beanExchangeBubbleBoost");
                }
                if (insBeanExchangeGoldenTicket.getValue()) {
                    insuranceTasks.add("beanExchangeGoldenTicket");
                }
                if (insGainSumInsured.getValue()) {
                    insuranceTasks.add("gainSumInsured");
                }
                AntInsurance.executeTask(insuranceTasks);
            }
            if (welfareFund.getValue()) {
                WelfareFund.run(welfareFundSign.getValue(), welfareFundTask.getValue(),
                        AutoWelfareFundTaskList.getValue(), WelfareFundTaskList.getValue());
            }
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        } finally {
            // 每个账号在自己的会员轮次结束后落盘，首页的“全部账号合计”才有各号积分，而非只记当前登录号。
            try {
                MemberPointLedger.sync(false);
            } catch (Throwable t) {
                Log.debug(TAG + " member point sync failed: " + t);
            }
        }
    }
    
    /** 初始化候选列表与正式任务列表共用会员节拍、守卫、日预算和结果分级。 */
    private static JSONObject initTaskListRpc(String key, String category,
                                              java.util.function.Supplier<String> rpc) {
        if (PACER.isStopped() || !GUARD.tryRequest("initMemberTaskList", key, 4)
                || !consumeBudget(category)) {
            return null;
        }
        try {
            JSONObject jo = new JSONObject(rpc.get());
            MemberResultPolicy.Outcome outcome = MemberResultPolicy.classify(jo);
            if (BaseAntMember.isSuccess(jo) && (outcome == MemberResultPolicy.Outcome.UNKNOWN
                    || outcome == MemberResultPolicy.Outcome.RETRYABLE)) {
                outcome = MemberResultPolicy.Outcome.SUCCESS;
            }
            recordOutcome(outcome);
            paceSleep();
            return jo;
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
            paceSleep();
            return null;
        }
    }

    /** 会员任务丨新旧切换：两侧互斥，打开后只保留一侧；都关着时默认启用新版。 */
    private void normalizeMemberTaskSwitch() {
        boolean newOn = Boolean.TRUE.equals(AntMemberTask.getValue());
        boolean legacyOn = Boolean.TRUE.equals(enableAdTask.getValue());
        if (newOn && legacyOn) {
            enableAdTask.setObjectValue(false);
            saveMemberTaskSwitch("新旧互斥，已自动关闭旧版会员任务");
        } else if (!newOn && !legacyOn) {
            AntMemberTask.setObjectValue(true);
            saveMemberTaskSwitch("两侧都未开启，已自动启用新版会员任务");
        }
    }

    /**
     * 一侧今日已无待做任务：翻到另一侧并落盘。
     * <p>两侧都已完成就不再翻面，避免同一批列表被反复取数；切换次数也有当日上限。
     */
    private void switchMemberTaskSide(boolean finishedNew) {
        flagDay(finishedNew ? FLAG_SWITCH_NEW_DONE : FLAG_SWITCH_LEGACY_DONE);
        boolean otherDone = hasFlag(finishedNew ? FLAG_SWITCH_LEGACY_DONE : FLAG_SWITCH_NEW_DONE);
        if (otherDone) {
            if (!hasFlag(FLAG_SWITCH_BOTH_DONE)) {
                flagDay(FLAG_SWITCH_BOTH_DONE);
                Log.record("会员任务丨新旧切换✅新版与旧版今日均已完成，不再切换");
            }
            return;
        }
        int times = Status.getIntFlagToday(INT_SWITCH_TIMES);
        if (times >= MAX_SWITCH_PER_DAY) {
            Log.i(TAG, "会员任务丨新旧切换⏭️今日已切换" + times + "次，停止自动切换");
            return;
        }
        String finished = finishedNew ? "新版" : "旧版";
        String next = finishedNew ? "旧版" : "新版";
        AntMemberTask.setObjectValue(!finishedNew);
        enableAdTask.setObjectValue(finishedNew);
        Status.setIntFlagToday(INT_SWITCH_TIMES, times + 1);
        saveMemberTaskSwitch(finished + "今日已完成，自动切到" + next);
    }

    private void saveMemberTaskSwitch(String message) {
        if (ConfigV2.save(UserIdMap.getCurrentUid(), false)) {
            Log.record("会员任务丨新旧切换🔁" + message);
        } else {
            Log.record("会员任务丨新旧切换⚠️" + message + "，但配置保存失败");
        }
    }

    /**
     * 初始化会员任务候选（积分凭证 / 可领任务 / 芝麻信用）。
     *
     * @return 是否真正拉到列表：失败返回 false，调用方据此决定是否写当日标记（下一轮可重试）
     */
    public static boolean initMemberTaskListMap(boolean AutoAntMemberTaskList, boolean AutoMemberCreditSesameTaskList, boolean AntMemberTask, boolean collectSesame) {
        try {
            //初始化AntMemberTaskListMap
            AntMemberTaskListMap.load();
            AntMemberAdTaskListMap.load();
            // 广告任务的预置黑名单（当前为空）
            for (String task : MessageUtil.presetBlackList("AntMember", "AntMemberAdTaskList")) {
                AntMemberAdTaskListMap.add(task, task);
            }
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntMember", "AntMemberTaskList");
            // 可继续添加更多黑名单任务
            
            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一逛芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntMemberTaskListMap.add(task, task);
            }
            
            JSONObject jo;
            if (AntMemberTask) {
                boolean hasNextPage = true;
                int page = 1;
                // 页数上限 10：列表异常时不再无限翻页，避免每轮把风控窗口拉长
                int guardPages = 0;
                do {
                    if (guardPages++ >= 10) {
                        break;
                    }
                    if (!consumeBudget(MemberActionBudget.CAT_CERT_PAGE)) {
                        break;
                    }
                    jo = certPage(page, 8);
                    if (jo == null) {
                        break;
                    }
                    MemberResultPolicy.Outcome initPageOutcome = MemberResultPolicy.classify(jo);
                    recordOutcome(initPageOutcome);
                    paceSleep();
                    if (!MemberResultPolicy.isSuccessLike(initPageOutcome)) {
                        break;
                    }
                    hasNextPage = jo.optBoolean("hasNextPage", false);
                    page++;
                    JSONArray jaCertList = jo.optJSONArray("certList");
                    if (jaCertList == null) {
                        continue;
                    }
                    for (int i = 0; i < jaCertList.length(); i++) {
                        jo = jaCertList.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        String bizTitle = jo.optString("bizTitle", "");
                        if (!bizTitle.isEmpty()) {
                            AntMemberTaskListMap.add(bizTitle, bizTitle);
                        }
                    }
                }
                while (hasNextPage);
                
                // 新接口为主、旧接口兼容兜底；只补候选，不改已选黑名单
                Set<String> normalNames = new LinkedHashSet<>();
                Set<String> adNames = new LinkedHashSet<>();
                JSONObject taskListJo = initTaskListRpc("signPageTaskListV2",
                        MemberActionBudget.CAT_TASK_FETCH, AntMemberRpcCall::signPageTaskListV2);
                if (BaseAntMember.isSuccess(taskListJo)) {
                    BaseAntMember.collectCandidateNames(taskListJo, normalNames, adNames);
                }
                taskListJo = initTaskListRpc("queryAllStatusTaskListV2",
                        MemberActionBudget.CAT_TASK_QUERY, AntMemberRpcCall::queryAllStatusTaskListV2);
                if (!BaseAntMember.isSuccess(taskListJo)) {
                    taskListJo = initTaskListRpc("queryAllStatusTaskList",
                            MemberActionBudget.CAT_TASK_QUERY, AntMemberRpcCall::queryAllStatusTaskList);
                }
                if (BaseAntMember.isSuccess(taskListJo)) {
                    BaseAntMember.collectCandidateNames(taskListJo, normalNames, adNames);
                }
                for (String name : normalNames) {
                    AntMemberTaskListMap.add(name, name);
                    AntMemberAdTaskListMap.add(name, name);
                }
                for (String name : adNames) {
                    AntMemberTaskListMap.add(name, name);
                    AntMemberAdTaskListMap.add(name, name);
                }
                
                //保存任务到配置文件
                AntMemberTaskListMap.save();
                if (!AntMemberAdTaskListMap.getMap().isEmpty()) {
                    AntMemberAdTaskListMap.save();
                }
                Log.record("同步任务🉑会员任务列表");
                
                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntMemberTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields antMember = config.getModelFieldsMap().get("AntMember");
                    SelectModelField AntMemberTaskList = (SelectModelField) antMember.get("AntMemberTaskList");
                    if (AntMemberTaskList == null) {
                        return false;
                    }
                    
                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("会员任务（新版）", "AntMemberTaskList", blackList, whiteList, AntMemberTaskList);
                }
            }
            //初始化MemberCreditSesameTaskListMap
            MemberCreditSesameTaskListMap.load();
            // 只预置拉黑真实交易/履约类（下单/租赁/订酒店/回收/雇佣/付钱/查车）：没真做就申报"完成"属虚假履约，有风控风险
            // 其余任务类型交给任务循环自动完成；预置集登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            blackList = MessageUtil.presetBlackList("AntMember", "MemberCreditSesameTaskList");
            // 可继续添加更多黑名单任务
            
            whiteList = new HashSet<>();
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                MemberCreditSesameTaskListMap.add(task, task);
            }
            
            if (collectSesame) {
                jo = memberHome();
                if (jo != null && MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jo))) {
                    JSONObject entrance = jo.getJSONObject("entrance");
                    if (entrance.optBoolean("openApp")) {
                        if (!consumeBudget(MemberActionBudget.CAT_SESAME_TASK)) {
                            return true;
                        }
                        jo = new JSONObject(AntMemberRpcCall.CreditAccumulateStrategyRpcManager());
                        recordOutcome(MemberResultPolicy.classify(jo));
                        paceSleep();
                        if (MessageUtil.checkResultCode(TAG, jo)) {
                            if (jo.has("data")) {
                                JSONObject data = jo.getJSONObject("data");
                                if (data.has("completeVOS")) {
                                    JSONArray completeVOS = data.getJSONArray("completeVOS");
                                    for (int i = 0; i < completeVOS.length(); i++) {
                                        JSONObject toCompleteVO = completeVOS.getJSONObject(i);
                                        String title = toCompleteVO.optString("title");
                                        if (title.isEmpty()) {
                                            continue;
                                        }
                                        MemberCreditSesameTaskListMap.add(title, title);
                                    }
                                }
                                if (data.has("toCompleteVOS")) {
                                    JSONArray toCompleteVOS = data.getJSONArray("toCompleteVOS");
                                    for (int i = 0; i < toCompleteVOS.length(); i++) {
                                        JSONObject toCompleteVO = toCompleteVOS.getJSONObject(i);
                                        String title = toCompleteVO.optString("title");
                                        if (title.isEmpty()) {
                                            continue;
                                        }
                                        MemberCreditSesameTaskListMap.add(title, title);
                                    }
                                }
                            }
                        }
                    }
                }
                //保存任务到配置文件
                MemberCreditSesameTaskListMap.save();
                Log.record("同步任务🉑会员芝麻信用任务芝麻粒列表");
                
                //自动按模块初始化设定调整黑名单和白名单
                if (AutoMemberCreditSesameTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields antMember = config.getModelFieldsMap().get("AntMember");
                    SelectModelField MemberCreditSesameTaskList = (SelectModelField) antMember.get("MemberCreditSesameTaskList");
                    if (MemberCreditSesameTaskList == null) {
                        return false;
                    }
                    
                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("会员芝麻信用任务芝麻粒", "MemberCreditSesameTaskList", blackList, whiteList, MemberCreditSesameTaskList);
                }
            }
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "initMemberTaskListMap err:", t);
            return false;
        }
    }
    
    private void memberSign() {
        try {
            if (!hasFlag("member::sign")) {
                if (!consumeBudget(MemberActionBudget.CAT_MEMBER_SIGN)) {
                    return;
                }
                JSONObject jo = signCalendarRaw();
                if (jo == null) {
                    return;
                }
                MemberResultPolicy.Outcome outcome = MemberResultPolicy.classify(jo);
                recordOutcome(outcome);
                paceSleep();
                if (!MemberResultPolicy.isSuccessLike(outcome)) {
                    Log.i(TAG, "会员签到未成功: " + outcome + " " + MemberResultPolicy.descOf(jo));
                    if (MemberResultPolicy.shouldStopDay(outcome)) {
                        flagDay("member::sign");
                    }
                    return;
                }
                // RPC 成功不代表签到完成：只有 autoSignInSuccess=true 才写当日标记，否则下一轮重试
                if (jo.optBoolean("autoSignInSuccess", false)) {
                    int signinPoint = jo.optInt("signinPoint", 0);
                    if (signinPoint > 0) {
                        TodayLedger.actual("领取积分", signinPoint, "积分", "会员签到实领"
                                + signinPoint + "积分，连续" + jo.optString("signinSumDay") + "天");
                    } else {
                        TodayLedger.detail(TodayLedger.ACTUAL, "会员签到成功，奖励"
                                + jo.optString("signinPoint", "未知") + "积分");
                    }
                    Log.other("会员任务📅签到[坚持" + jo.optString("signinSumDay") + "天]#获得[" + jo.optString("signinPoint") + "积分]");
                    flagDay("member::sign");
                    memberCache.invalidate(MemberHomeCache.KEY_SIGN_CALENDAR);
                } else {
                    Log.i(TAG, "会员签到 autoSignInSuccess=false，本轮不写当日标记");
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "memberSign err:", t);
        }
    }
    
    /**
     * 列表状态探针：重拉积分凭证列表（该列表是"待领"清单），按 id 逐页匹配——
     * 仍在列表＝确实没领到；消失了＝已领到。一次都没拉到则返回 UNKNOWN（不据此判"已领到"）。
     */
    private static TaskAttemptPolicy.ProbeResult probePointCertStatus(int page, int pageSize, String certId) {
        try {
            boolean anyFetched = false;
            for (int p = 1; p <= page; p++) {
                if (!consumeBudget(MemberActionBudget.CAT_CERT_PAGE)) {
                    return TaskAttemptPolicy.ProbeResult.UNKNOWN;
                }
                JSONObject jo = certPage(p, pageSize);
                if (jo == null || !MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jo))) {
                    continue;
                }
                anyFetched = true;
                JSONArray certList = jo.optJSONArray("certList");
                if (certList == null) {
                    continue;
                }
                for (int i = 0; i < certList.length(); i++) {
                    JSONObject cert = certList.optJSONObject(i);
                    if (cert != null && certId.equals(cert.optString("id"))) {
                        return TaskAttemptPolicy.ProbeResult.TODO;
                    }
                }
            }
            // 凭证已不在待领清单里：视为已领到；但一次都没拉到列表时不可据此判定
            return anyFetched ? TaskAttemptPolicy.ProbeResult.RECEIVED : TaskAttemptPolicy.ProbeResult.UNKNOWN;
        } catch (Throwable t) {
            Log.err(TAG, "probePointCertStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /**
     * 领取积分凭证：按页迭代（最多 12 页），任一条领取失败仍走「待领列表复核 → 自动拉黑」收口。
     * <p>尾页失败同样返回 false：调用方不会写 {@code queryPointCertDone}，下一轮可继续补领剩余页。
     */
    private boolean queryPointCert(int page, int pageSize) {
        int current = page;
        int pages = 0;
        Set<String> handledIds = new HashSet<>();
        try {
            while (pages++ < 12) {
                if (!consumeBudget(MemberActionBudget.CAT_CERT_PAGE)) {
                    return false;
                }
                JSONObject pageJo = certPage(current, pageSize);
                MemberResultPolicy.Outcome pageOutcome = MemberResultPolicy.classify(pageJo);
                recordOutcome(pageOutcome);
                paceSleep();
                if (!MemberResultPolicy.isSuccessLike(pageOutcome)) {
                    Log.i(TAG, "queryPointCert page=" + current + " 接口返回失败: " + pageOutcome);
                    if (MemberResultPolicy.shouldStopDay(pageOutcome)) {
                        flagDay("MemberTask::queryPointCertDone");
                    }
                    return false;
                }
                boolean hasNextPage = pageJo.optBoolean("hasNextPage", false);
                JSONArray jaCertList = pageJo.optJSONArray("certList");
                if (jaCertList == null) {
                    jaCertList = new JSONArray();
                }
                Log.i(TAG, "queryPointCert page=" + current + " certList.size=" + jaCertList.length() + " hasNextPage=" + hasNextPage);
                for (int i = 0; i < jaCertList.length(); i++) {
                    JSONObject cert = jaCertList.optJSONObject(i);
                    if (cert == null) {
                        continue;
                    }
                    String bizTitle = cert.optString("bizTitle", "");
                    //黑名单任务跳过
                    if (AntMemberTaskList.getValue().contains(bizTitle)) {
                        continue;
                    }
                    String id = cert.optString("id", "");
                    int pointAmount = cert.optInt("pointAmount", 0);
                    if (id.isEmpty() || !handledIds.add(id)) {
                        continue;
                    }
                    if (!consumeBudget(MemberActionBudget.CAT_CERT_RECEIVE)) {
                        return false;
                    }
                    JSONObject recJo = parseQuiet(AntMemberRpcCall.receivePointByUser(id));
                    MemberResultPolicy.Outcome recOutcome = MemberResultPolicy.classify(recJo);
                    recordOutcome(recOutcome);
                    if (MemberResultPolicy.isSuccessLike(recOutcome)) {
                        memberCache.invalidatePrefix(MemberHomeCache.PREFIX_CERT_PAGE);
                        TodayLedger.actual("领取积分", pointAmount, "积分", "[" + bizTitle + "]实领"
                                + pointAmount + "积分");
                        Log.other("会员任务🎖️领取[" + bizTitle + "]奖励#获得[" + pointAmount + "积分]");
                    } else if (MemberResultPolicy.shouldStopLoop(recOutcome)) {
                        Log.i(TAG, "queryPointCert 领取[" + bizTitle + "]命中" + recOutcome + "，本轮停止");
                        if (MemberResultPolicy.shouldStopDay(recOutcome)) {
                            flagDay("MemberTask::queryPointCertDone");
                        }
                        return false;
                    } else {
                        // 领奖收口：先按积分凭证列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
                        // 失败响应另存 final：jo 在循环里会被反复赋值，不能直接被 lambda 捕获
                        final JSONObject failJo = recJo == null ? new JSONObject() : recJo;
                        final int pageIndex = current;
                        boolean confirmed = TaskAward.confirmReceivedOrBlackList("会员任务🎖️领取",
                                k -> probePointCertStatus(pageIndex, pageSize, id), id, bizTitle,
                                () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", bizTitle, failJo),
                                msg -> Log.other(msg));
                        if (confirmed) {
                            memberCache.invalidatePrefix(MemberHomeCache.PREFIX_CERT_PAGE);
                            TodayLedger.actual("领取积分", pointAmount, "积分", "[" + bizTitle
                                    + "]经待领列表确认实领" + pointAmount + "积分");
                        } else {
                            TodayLedger.failure("积分领取[" + bizTitle + "]：" + failJo.optString("desc",
                                    failJo.optString("resultDesc", failJo.optString("resultCode", "未返回原因"))));
                        }
                    }
                }
                if (!hasNextPage) {
                    return true;
                }
                current++;
            }
            Log.i(TAG, "queryPointCert 已达页数上限，剩余页次轮继续");
            return false;
        }
        catch (Throwable t) {
            Log.err(TAG, "queryPointCert err:", t);
            return false;
        }
    }
    
    
    
    // 生活记录
    private void promise() {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.promiseQueryHome());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            JSONArray promiseSimpleTemplates = jo.getJSONArray("promiseSimpleTemplates");
            for (int i = 0; i < promiseSimpleTemplates.length(); i++) {
                jo = promiseSimpleTemplates.getJSONObject(i);
                String templateId = jo.getString("templateId");
                String promiseName = jo.getString("promiseName");
                String status = jo.getString("status");
                if ("un_join".equals(status) && promiseList.getValue().contains(templateId)) {
                    promiseJoin(querySingleTemplate(templateId));
                }
                PromiseSimpleTemplateIdMap.add(templateId, promiseName);
            }
            PromiseSimpleTemplateIdMap.save(UserIdMap.getCurrentUid());
        }
        catch (Throwable t) {
            Log.err(TAG, "promise err:", t);
        }
    }
    
    private JSONObject querySingleTemplate(String templateId) {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.querySingleTemplate(templateId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return null;
            }
            jo = jo.getJSONObject("data");
            JSONObject result = new JSONObject();
            
            result.put("joinFromOuter", false);
            result.put("templateId", jo.getString("templateId"));
            result.put("autoRenewStatus", Boolean.valueOf(jo.getString("autoRenewStatus")));
            
            JSONObject joinGuarantyRule = jo.getJSONObject("joinGuarantyRule");
            joinGuarantyRule.put("selectValue", joinGuarantyRule.getJSONArray("canSelectValues").getString(0));
            joinGuarantyRule.remove("canSelectValues");
            result.put("joinGuarantyRule", joinGuarantyRule);
            
            JSONObject joinRule = jo.getJSONObject("joinRule");
            joinRule.put("selectValue", joinRule.getJSONArray("canSelectValues").getString(0));
            joinRule.remove("joinRule");
            result.put("joinRule", joinRule);
            
            JSONObject periodTargetRule = jo.getJSONObject("periodTargetRule");
            periodTargetRule.put("selectValue", periodTargetRule.getJSONArray("canSelectValues").getString(0));
            periodTargetRule.remove("canSelectValues");
            result.put("periodTargetRule", periodTargetRule);
            
            JSONObject dataSourceRule = jo.getJSONObject("dataSourceRule");
            dataSourceRule.put("selectValue", dataSourceRule.getJSONArray("canSelectValues").getJSONObject(0).getString("merchantId"));
            dataSourceRule.remove("canSelectValues");
            result.put("dataSourceRule", dataSourceRule);
            return result;
        }
        catch (Throwable t) {
            Log.err(TAG, "querySingleTemplate err:", t);
        }
        return null;
    }
    
    private void promiseJoin(JSONObject data) {
        if (data == null) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.promiseJoin(data));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            String promiseName = jo.getString("promiseName");
            Log.other("生活记录📝加入[" + promiseName + "]");
        }
        catch (Throwable t) {
            Log.err(TAG, "promiseJoin err:", t);
        }
    }
    
    // 查询持续做明细任务
    private JSONObject promiseQueryDetail(String recordId) throws JSONException {
        JSONObject jo = new JSONObject(AntMemberRpcCall.promiseQueryDetail(recordId));
        if (!jo.optBoolean("success")) {
            return null;
        }
        return jo;
    }
    
    

    
    private void goldTicket() {
        try {
            boolean doSignIn = enableGoldTicketSign.getValue();
            boolean doTask = enableGoldTicketBrowse.getValue();
            boolean doConsume = enableGoldTicketConsume.getValue();
            if (!doSignIn && !doTask && !doConsume) {
                return;
            }
            // 收取随签到：待收的票是签到等行为攒下的，归在「签到」这一路
            boolean needCollect = doSignIn && !hasFlag("goldTicket::collect");
            boolean needSignIn = doSignIn && !hasFlag("goldTicket::sign");
            boolean needHomeCheck = doTask && !hasFlag("goldTicket::home");
            boolean needWelfare = doTask && !hasFlag("goldTicket::welfare");
            boolean needConsume = doConsume && !hasFlag("goldTicket::consume");
            if (!needCollect && !needSignIn && !needHomeCheck && !needWelfare && !needConsume) {
                Log.i("黄金票🎫[今日已处理，跳过]");
                return;
            }
            Log.i("黄金票🎫[开始执行]");
            // 先把预置黑名单落进字段值：任务处理是在循环里读该字段的，晚一步就会先发请求再拉黑
            syncGoldTicketCandidates(null);
            JSONObject home = null;
            if (needCollect || needSignIn || needHomeCheck) {
                home = queryGoldTicketHome();
            }
            if (needCollect || needSignIn) {
                if (home == null) {
                    Log.error("黄金票🎫[首页查询失败]跳过签到与收取");
                } else {
                    if (needCollect) {
                        // 收取成功才写当日标记：失败/风控留到下一轮，避免整天不再收取
                        if (doGoldTicketCollect(home)) {
                            flagDay("goldTicket::collect");
                            memberCache.invalidate(MemberHomeCache.KEY_GOLD_TICKET_HOME);
                        }
                    }
                    if (needSignIn && doGoldTicketSignIn(home)) {
                        flagDay("goldTicket::sign");
                        memberCache.invalidate(MemberHomeCache.KEY_GOLD_TICKET_HOME);
                    }
                }
            }
            // 首页与福利中心的任务列表有重叠，本轮已提交过的任务名记在这里，避免重复提交
            Set<String> handledTitles = new HashSet<>();
            if (needHomeCheck) {
                if (home == null) {
                    Log.error("黄金票🎫[首页查询失败]跳过任务扫描");
                } else if (handleGoldTicketHomeTasks(home, handledTitles)) {
                    flagDay("goldTicket::home");
                }
            }
            if (needWelfare) {
                if (handleGoldTicketWelfareTasks(handledTitles)) {
                    flagDay("goldTicket::welfare");
                }
            }
            if (needConsume) {
                doGoldTicketConsume();
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /**
     * 黄金票系接口只返回 success:true（无 desc / resultCode），而 checkResultCode 要求 desc="处理成功"，
     * 会把这些响应全部误判为失败；故先按结果分级判定，再回退通用判定。
     */
    private static boolean goldTicketOk(String tag, JSONObject jo) {
        if (jo == null) {
            return false;
        }
        if (MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jo))) {
            return true;
        }
        return MessageUtil.checkResultCode(tag, jo);
    }

    /** 黄金票首页：轮内复用快照，收取/签到/任务/消费后由调用方按 key 失效。 */
    private JSONObject queryGoldTicketHome() {
        try {
            JSONObject jo = cachedJson(MemberHomeCache.KEY_GOLD_TICKET_HOME, AntMemberRpcCall::queryGoldTicketHome);
            if (jo == null || !goldTicketOk(TAG, jo)) {
                return null;
            }
            return jo;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    private JSONObject getGoldTicketAssetInfo(JSONObject home) {
        if (home == null) {
            return null;
        }
        // 首页响应在 result.upsertData.assetInfo 下，旧的 result.assetInfo 作兜底
        JSONObject asset = home.optJSONObject("assetInfo");
        if (asset == null) {
            JSONObject result = home.optJSONObject("result");
            if (result != null) {
                JSONObject upsertData = result.optJSONObject("upsertData");
                if (upsertData != null) {
                    asset = upsertData.optJSONObject("assetInfo");
                }
                if (asset == null) {
                    asset = result.optJSONObject("assetInfo");
                }
            }
        }
        return asset;
    }

    private boolean doGoldTicketSignIn(JSONObject home) {
        try {
            if (!consumeBudget(MemberActionBudget.CAT_GOLD_SIGN)) {
                return true;
            }
            JSONObject assetInfo = getGoldTicketAssetInfo(home);
            boolean canSign = assetInfo != null && assetInfo.optBoolean("canSign", false);
            if (!canSign) {
                Log.i("黄金票🎫[今日已签到]");
                return true;
            }
            Log.i("黄金票🎫[准备签到]");
            boolean signSuccess = false;
            int collectCount = doGoldTicketIndexCollect("签到尝试");
            // 收取后首页内容已变，失效快照再复查
            memberCache.invalidate(MemberHomeCache.KEY_GOLD_TICKET_HOME);
            JSONObject refreshed = queryGoldTicketHome();
            if (refreshed != null) {
                JSONObject ra = getGoldTicketAssetInfo(refreshed);
                boolean stillCanSign = ra != null && ra.optBoolean("canSign", false);
                if (!stillCanSign) {
                    refreshGoldTicketWelfareCenter("首页收取签到");
                    Log.other(collectCount > 0 ? "黄金票🎫[签到成功]#通过首页收取完成签到" : "黄金票🎫[签到成功]");
                    signSuccess = true;
                }
            }
            if (!signSuccess) {
                String signRes = AntMemberRpcCall.welfareCenterTrigger("SIGN");
                recordOutcome(MemberResultPolicy.classify(parseQuiet(signRes)));
                paceSleep();
                if (signRes != null && !signRes.isEmpty()) {
                    JSONObject signJson = new JSONObject(signRes);
                    if (goldTicketOk(TAG, signJson)) {
                        JSONObject signResult = signJson.optJSONObject("result");
                        String amount = "";
                        if (signResult != null) {
                            JSONObject prize = signResult.optJSONObject("prize");
                            if (prize != null) {
                                amount = prize.optString("amount");
                            }
                        }
                        refreshGoldTicketWelfareCenter("签到");
                        memberCache.invalidate(MemberHomeCache.KEY_GOLD_TICKET_HOME);
                        JSONObject refreshed2 = queryGoldTicketHome();
                        JSONObject ra2 = refreshed2 != null ? getGoldTicketAssetInfo(refreshed2) : null;
                        signSuccess = refreshed2 != null && (ra2 == null || !ra2.optBoolean("canSign", false));
                        if (signSuccess || (amount != null && !amount.isEmpty())) {
                            Log.other(amount != null && !amount.isEmpty()
                                    ? "黄金票🎫[签到成功]#获得[" + amount + "]" : "黄金票🎫[签到成功]");
                            signSuccess = true;
                        }
                    }
                }
            }
            if (!signSuccess) {
                Log.error("黄金票🎫[签到失败]未找到可用签到返回");
            }
            return signSuccess;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private int doGoldTicketIndexCollect(String source) {
        if (!consumeBudget(MemberActionBudget.CAT_GOLD_COLLECT)) {
            return 0;
        }
        String needleResponse = AntMemberRpcCall.goldTicketIndexCollect();
        recordOutcome(MemberResultPolicy.classify(parseQuiet(needleResponse)));
        paceSleep();
        if (needleResponse != null && !needleResponse.isEmpty()) {
            return logGoldTicketCollectResponse(needleResponse, source);
        }
        return logGoldTicketCollectResponse(AntMemberRpcCall.goldBillCollect(), source + "-旧版兼容");
    }

    private boolean refreshGoldTicketWelfareCenter(String source) {
        try {
            String updateResponse = AntMemberRpcCall.welfareCenterUpdate(9);
            if (updateResponse == null || updateResponse.isEmpty()) {
                Log.error("黄金票🎫[" + source + "]福利中心刷新无返回");
                return false;
            }
            JSONObject updateJson = new JSONObject(updateResponse);
            if (!goldTicketOk(TAG, updateJson)) {
                Log.error("黄金票🎫[" + source + "]福利中心刷新失败："
                        + updateJson.optString("resultDesc", updateJson.optString("memo")));
                return false;
            }
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private int logGoldTicketCollectResponse(String response, String source) {
        if (response == null || response.isEmpty()) {
            return 0;
        }
        try {
            JSONObject collectJson = new JSONObject(response);
            if (!goldTicketOk(TAG, collectJson)) {
                String message = collectJson.optString("resultDesc", collectJson.optString("memo"));
                if (message != null && !message.isEmpty()) {
                    Log.other("黄金票🎫[" + source + "]" + message);
                }
                return 0;
            }
            JSONObject result = collectJson.optJSONObject("result");
            if (result == null) {
                return 0;
            }
            JSONArray collectedList = result.optJSONArray("collectedList");
            if (collectedList == null) {
                return 0;
            }
            int count = 0;
            for (int i = 0; i < collectedList.length(); i++) {
                String item = collectedList.optString(i);
                if (item == null || item.isEmpty()) {
                    continue;
                }
                count++;
                Log.other("黄金票🎫[" + source + "]#" + item);
            }
            if (count > 0) {
                JSONObject collectedCamp = result.optJSONObject("collectedCamp");
                String totalAmount = collectedCamp != null ? collectedCamp.optString("amount") : "";
                if (totalAmount != null && !totalAmount.isEmpty()) {
                    Log.other("黄金票🎫[" + source + "]#本次共得[" + totalAmount + "]份");
                }
            }
            return count;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return 0;
        }
    }

    /**
     * 首页场景收取。
     *
     * @return 是否已完成收取（无可收或收取到奖励）；异常/接口失败返回 false，调用方不写当日标记
     */
    private boolean doGoldTicketCollect(JSONObject home) {
        try {
            JSONObject assetInfo = getGoldTicketAssetInfo(home);
            JSONObject toBeCollectInfo = assetInfo != null ? assetInfo.optJSONObject("toBeCollectInfo") : null;
            int totalProfitValue = toBeCollectInfo != null ? toBeCollectInfo.optInt("totalProfitValue", 0) : 0;
            if (totalProfitValue <= 0) {
                return true;
            }
            int collectCount = doGoldTicketIndexCollect("场景收取");
            if (collectCount == 0) {
                Log.i("黄金票🎫[场景收取]暂无可领取奖励");
            }
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private boolean isGoldTicketRewardReady(String status) {
        return "TO_RECEIVE".equals(status) || "WAIT_RECEIVE".equals(status)
                || "FINISHED".equals(status) || "COMPLETE".equals(status);
    }

    private boolean isGoldTicketSignupRequired(String status) {
        return "NONE_SIGNUP".equals(status) || "SIGNUP_EXPIRED".equals(status);
    }

    /**
     * 任务候选同步为黑名单选项。原先是写死 6 个 taskId 的白名单，活动一换任务就全部跳过；
     * 改为随每次列表请求刷新候选，准入交给状态与黑名单生命周期。
     */
    private void syncGoldTicketCandidates(JSONArray list) {
        try {
            GoldTicketTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> preset = MessageUtil.presetBlackList("AntMember", "GoldTicketTaskList");
            int count = 0;
            for (String title : preset) {
                if (GoldTicketTaskListMap.get(title) == null) {
                    GoldTicketTaskListMap.add(title, title);
                    count++;
                }
            }
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject task = list.optJSONObject(i);
                    if (task == null) {
                        continue;
                    }
                    String title = task.optString("title");
                    if (title.isEmpty() || GoldTicketTaskListMap.get(title) != null) {
                        continue;
                    }
                    GoldTicketTaskListMap.add(title, title);
                    count++;
                }
            }
            if (count > 0) {
                GoldTicketTaskListMap.save();
                AlipayGoldTicketTaskList.clear();
                Log.record("同步任务🉑黄金票任务列表[新增" + count + "]");
            }
            // 让预置项出现在配置页勾选列表里（注入进程写盘、配置页独立进程另读）
            MessageUtil.syncTaskBlackList("黄金票任务", "GoldTicketTaskList",
                    preset, new HashSet<>(), GoldTicketTaskList);
        } catch (Throwable t) {
            Log.err(TAG, "syncGoldTicketCandidates err:", t);
        }
    }

    private JSONArray extractGoldTicketHomeTodoTasks(JSONObject home) {
        // 首页响应在 result.upsertData.task 下，旧的 result.task 作兜底
        JSONObject task = home.optJSONObject("task");
        if (task == null) {
            JSONObject result = home.optJSONObject("result");
            if (result != null) {
                JSONObject upsertData = result.optJSONObject("upsertData");
                if (upsertData != null) {
                    task = upsertData.optJSONObject("task");
                }
                if (task == null) {
                    task = result.optJSONObject("task");
                }
            }
        }
        if (task == null) {
            return new JSONArray();
        }
        JSONObject tasks = task.optJSONObject("tasks");
        if (tasks == null) {
            return new JSONArray();
        }
        JSONArray todo = tasks.optJSONArray("todo");
        return todo != null ? todo : new JSONArray();
    }

    private JSONArray queryGoldTicketWelfareTodoTasks() {
        try {
            String welfareResponse = AntMemberRpcCall.queryWelfareHome();
            if (welfareResponse == null || welfareResponse.isEmpty()) {
                return null;
            }
            JSONObject welfareJson = new JSONObject(welfareResponse);
            if (!goldTicketOk(TAG, welfareJson)) {
                return null;
            }
            JSONObject result = welfareJson.optJSONObject("result");
            if (result == null) {
                return null;
            }
            JSONObject goldbillTasks = result.optJSONObject("goldbillTasks");
            if (goldbillTasks == null) {
                return new JSONArray();
            }
            JSONArray todo = goldbillTasks.optJSONArray("todo");
            return todo != null ? todo : new JSONArray();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    /**
     * 推送任务。返回 null 表示未完成，且响应体已放进 {@link #goldTicketPushLastResponse}
     * 供拉黑判定使用（拉黑逻辑读的是响应里的错误文案，丢了响应就无法计数）。
     */
    private JSONObject pushGoldTicketTask(String taskId) {
        goldTicketPushLastResponse = null;
        try {
            String response = AntMemberRpcCall.taskQueryPush(taskId);
            if (response == null || response.isEmpty()) {
                return null;
            }
            JSONObject result = new JSONObject(response);
            goldTicketPushLastResponse = result;
            if (!goldTicketOk(TAG, result)) {
                return null;
            }
            JSONObject r = result.optJSONObject("result");
            JSONObject pushResult = r != null ? r.optJSONObject("pushResult") : null;
            boolean done = pushResult != null ? pushResult.optBoolean("done", true) : true;
            return done ? result : null;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    /** 最近一次推送的响应体，仅用于拉黑判定 */
    private JSONObject goldTicketPushLastResponse;

    /**
     * 未完成项计数；列表自身可能含同名重复项，按任务名去重后再数。
     * 本轮已提交过的与黑名单内的都不计入：前者推送后不会立即置 RECEIVE_SUCCESS，
     * 后者是主动不做；两者若计入会永远残留、当日完成标记永不置位，导致每轮重扫重发。
     */
    private int countGoldTicketPendingAutoTasks(JSONArray todo, Set<String> handledTitles, Set<String> blackList) {
        if (todo == null || todo.length() == 0) {
            return 0;
        }
        Set<String> titles = new HashSet<>();
        for (int i = 0; i < todo.length(); i++) {
            JSONObject task = todo.optJSONObject(i);
            if (task == null) {
                continue;
            }
            if (!"RECEIVE_SUCCESS".equalsIgnoreCase(task.optString("taskProcessStatus"))) {
                String title = task.optString("title", task.optString("taskId"));
                if (handledTitles != null && handledTitles.contains(title)) {
                    continue;
                }
                if (blackList != null && blackList.contains(title)) {
                    continue;
                }
                titles.add(title);
            }
        }
        return titles.size();
    }

    /**
     * 处理黄金票任务列表（首页 / 福利中心共用）。
     * 准入按状态而不按 taskId：未完成就尝试报名+完成，失败交自动黑名单，
     * 由它按「连续 3 次命中」的周期决定何时停手。
     */
    private int processGoldTicketTasks(JSONArray todo, String source, Set<String> blackList) {
        return processGoldTicketTasks(todo, source, blackList, null);
    }

    private int processGoldTicketTasks(JSONArray todo, String source, Set<String> blackList, Set<String> handledTitles) {
        if (todo == null || todo.length() == 0) {
            return 0;
        }
        syncGoldTicketCandidates(todo);
        int pending = 0;
        for (int i = 0; i < todo.length(); i++) {
            JSONObject task = todo.optJSONObject(i);
            if (task == null) {
                continue;
            }
            String taskId = task.optString("taskId");
            String title = task.optString("title", taskId);
            String status = task.optString("taskProcessStatus");
            if (taskId.isEmpty() || title.isEmpty()) {
                continue;
            }
            if ("RECEIVE_SUCCESS".equalsIgnoreCase(status)) {
                continue;
            }
            // 黑名单跳过静默：条目由用户在配置页维护，内容恒定，不打日志
            if (blackList != null && blackList.contains(title)) {
                continue;
            }
            // 两处列表重叠时只提交一次
            if (handledTitles != null && !handledTitles.add(title)) {
                continue;
            }
            if (!consumeBudget(MemberActionBudget.CAT_GOLD_TASK)) {
                break;
            }
            if (!GUARD.tryRequest("goldTask", taskId)) {
                continue;
            }
            String amount = task.optString("amount");
            if (isGoldTicketSignupRequired(status)) {
                String triggerRes = AntMemberRpcCall.goldBillTaskTrigger(taskId);
                JSONObject triggerJson = parseGoldTicket(triggerRes);
                if (!goldTicketOk(TAG, triggerJson)) {
                    markGoldTicketBlackList(source, title, triggerJson);
                    pending++;
                    continue;
                }
                Log.i("黄金票🎫[" + source + "任务报名成功]#" + title);
                recordOutcome(MemberResultPolicy.classify(triggerJson));
                paceSleep();
            }
            // 推送响应只有 success，没有回执也没有金额：这里只能记「已提交」，
            // 是否真完成交给随后的复查（复查未完成即进黑名单）
            JSONObject pushed = pushGoldTicketTask(taskId);
            recordOutcome(MemberResultPolicy.classify(pushed));
            paceSleep();
            if (pushed != null) {
                Log.other("黄金票🎫[" + source + "任务已提交]#" + title
                        + (amount.isEmpty() ? "" : "#可得[" + amount + "份]"));
            } else {
                markGoldTicketBlackList(source, title, goldTicketPushLastResponse);
                pending++;
            }
        }
        return pending;
    }

    /**
     * 任务未完成时交自动黑名单计数。响应体为空（连报文都没拿到）时无法判定原因，
     * 只记日志不计数，避免网络抖动被当成"任务不可做"而误拉黑。
     */
    private void markGoldTicketBlackList(String source, String title, JSONObject jo) {
        Log.record("黄金票📋[" + source + "任务未完成]#" + title);
        if (jo == null) {
            return;
        }
        MessageUtil.checkResultCodeAndMarkTaskBlackList("GoldTicketTaskList", title, jo);
    }

    /** requestString 在请求体非法/宿主解析失败时返回 null，统一兜底 */
    private JSONObject parseGoldTicket(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            Log.err(TAG, "黄金票响应解析失败:" + StringUtil.truncate(raw, 200), t);
            return null;
        }
    }

    private boolean handleGoldTicketHomeTasks(JSONObject home, Set<String> handledTitles) {
        try {
            JSONArray todo = extractGoldTicketHomeTodoTasks(home);
            processGoldTicketTasks(todo, "首页", GoldTicketTaskList.getValue(), handledTitles);
            // 任务提交后首页状态已变，失效快照再复查
            memberCache.invalidate(MemberHomeCache.KEY_GOLD_TICKET_HOME);
            JSONObject refreshed = queryGoldTicketHome();
            if (refreshed == null) {
                Log.other("黄金票🎫[首页任务复查失败]暂不写入今日完成");
                return false;
            }
            int pending = countGoldTicketPendingAutoTasks(extractGoldTicketHomeTodoTasks(refreshed), handledTitles, GoldTicketTaskList.getValue());
            if (pending > 0) {
                Log.i("黄金票🎫[首页任务]#保留" + pending + "项待重试");
            }
            return pending == 0;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    /**
     * 福利中心与首页的任务列表有重叠（同一条任务两处都在列），
     * 上一路已提交过的不再重复提交一遍，否则同一条会被打两次且多挨一次风控。
     */
    private boolean handleGoldTicketWelfareTasks(Set<String> handledTitles) {
        try {
            JSONArray todo = queryGoldTicketWelfareTodoTasks();
            if (todo == null) {
                Log.error("黄金票🎫[福利中心任务查询失败]");
                return false;
            }
            processGoldTicketTasks(todo, "福利中心", GoldTicketTaskList.getValue(), handledTitles);
            JSONArray refreshed = queryGoldTicketWelfareTodoTasks();
            if (refreshed == null) {
                Log.other("黄金票🎫[福利中心任务复查失败]暂不写入今日完成");
                return false;
            }
            int pendingRetry = countGoldTicketPendingAutoTasks(refreshed, handledTitles, GoldTicketTaskList.getValue());
            if (pendingRetry > 0) {
                Log.i("黄金票🎫[福利中心任务]#保留" + pendingRetry + "项待重试");
            }
            return pendingRetry == 0;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    private void doGoldTicketConsume() {
        boolean consumeDone = false;
        try {
            if (!consumeBudget(MemberActionBudget.CAT_GOLD_CONSUME)) {
                return;
            }
            Log.i("黄金票🎫[准备检查余额及提取]");
            String queryRes = AntMemberRpcCall.queryConsumeHome();
            recordOutcome(MemberResultPolicy.classify(parseQuiet(queryRes)));
            paceSleep();
            if (queryRes == null || queryRes.isEmpty()) {
                return;
            }
            JSONObject queryJson = new JSONObject(queryRes);
            if (!goldTicketOk(TAG, queryJson)) {
                return;
            }
            JSONObject result = queryJson.optJSONObject("result");
            if (result == null) {
                return;
            }
            JSONObject assetInfo = result.optJSONObject("assetInfo");
            if (assetInfo == null) {
                return;
            }
            int availableAmount = assetInfo.optInt("availableAmount", 0);
            int minExchangeAmount = assetInfo.optInt("minExchangeAmount", 100);
            int exchangeAmountUnit = assetInfo.optInt("exchangeAmountUnit", minExchangeAmount);
            if (exchangeAmountUnit < 1) {
                exchangeAmountUnit = 1;
            }
            int extractAmount = (availableAmount / exchangeAmountUnit) * exchangeAmountUnit;
            if (extractAmount < minExchangeAmount) {
                Log.other("黄金票🎫[余额不足]#当前[" + availableAmount + "]最低需[" + minExchangeAmount + "]");
                consumeDone = true;
                return;
            }
            String productId = "";
            JSONObject product = result.optJSONObject("product");
            if (product != null) {
                productId = product.optString("productId");
            } else if (result.has("productList")) {
                JSONArray productList = result.optJSONArray("productList");
                if (productList != null && productList.length() > 0) {
                    productId = productList.optJSONObject(0).optString("productId");
                }
            } else if (assetInfo.has("mainExchangePrizeList")) {
                JSONArray list = assetInfo.optJSONArray("mainExchangePrizeList");
                if (list != null && list.length() > 0) {
                    productId = list.optJSONObject(0).optString("bizNo");
                }
            } else if (assetInfo.has("footerExchangePrizeList")) {
                JSONArray list = assetInfo.optJSONArray("footerExchangePrizeList");
                if (list != null && list.length() > 0) {
                    productId = list.optJSONObject(0).optString("bizNo");
                }
            } else {
                JSONObject backupPrize = assetInfo.optJSONObject("backupPrize");
                if (backupPrize != null && "GOLD".equalsIgnoreCase(backupPrize.optString("prizeType"))) {
                    productId = backupPrize.optString("bizNo");
                }
            }
            if (productId == null || productId.isEmpty()) {
                Log.error("黄金票🎫[提取异常]未找到有效的基金ID");
                return;
            }
            int bonusAmount = 0;
            JSONObject bonusInfo = result.optJSONObject("bonusInfo");
            if (bonusInfo != null) {
                bonusAmount = bonusInfo.optInt("bonusAmount", 0);
            }
            String exchangeMoney = null;
            JSONObject calcInfo = result.optJSONObject("calcInfo");
            if (calcInfo != null) {
                exchangeMoney = calcInfo.optString("exchangeMoney");
            }
            if (exchangeMoney == null || exchangeMoney.isEmpty()) {
                exchangeMoney = String.format("%.2f", (double) extractAmount / 1000.0);
            }
            Log.i("黄金票🎫[开始提取]#计划[" + extractAmount + "份]预计[" + exchangeMoney
                    + "元]持有[" + availableAmount + "]");
            String submitRes = AntMemberRpcCall.submitConsume(extractAmount, productId, bonusAmount);
            recordOutcome(MemberResultPolicy.classify(parseQuiet(submitRes)));
            paceSleep();
            if (submitRes == null || submitRes.isEmpty()) {
                Log.error("黄金票🎫[提取失败]接口无返回");
                return;
            }
            JSONObject submitJson = new JSONObject(submitRes);
            if (!goldTicketOk(TAG, submitJson)) {
                String desc = submitJson.optString("resultDesc", submitJson.optString("memo"));
                if (desc != null && !desc.isEmpty()) {
                    Log.error("黄金票🎫[提取失败]" + desc);
                }
                return;
            }
            JSONObject submitResult = submitJson.optJSONObject("result");
            String writeOffNo = submitResult != null ? submitResult.optString("writeOffNo") : "";
            String successTitle = submitResult != null ? submitResult.optString("successTitle") : "";
            if ((writeOffNo != null && !writeOffNo.isEmpty())
                    || (successTitle != null && successTitle.contains("成功"))) {
                Log.other("黄金票🎫[提取成功]#" + exchangeMoney + "元#" + extractAmount + "份");
                consumeDone = true;
            } else {
                Log.error("黄金票🎫[提取失败]未返回核销码");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        } finally {
            if (consumeDone) {
                flagDay("goldTicket::consume");
            }
        }
    }
    
    /**
     * 芝麻分任务处理（每日问答、公益任务、芭芭农场施肥等）
     */
    private void handleGrowthGuideTasks() {
        try {
            JSONObject jo = memberHome();
            if (jo == null || !MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jo))) {
                return;
            }
            JSONObject root = new JSONObject(AntMemberRpcCall.queryGrowthBehaviorToDoList());
            if (!MessageUtil.checkResultCode(TAG, root)) {
                return;
            }
            
            // 待处理任务列表
            JSONArray toDoList = root.optJSONArray("toDoList");
            int toDoCount = toDoList == null ? 0 : toDoList.length();
            if (toDoList == null || toDoCount == 0) {
                return;
            }
            
            for (int i = 0; i < toDoList.length(); i++) {
                JSONObject task = toDoList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                
                String behaviorId = task.optString("behaviorId", "");
                String title = task.optString("title", "");
                String status = task.optString("status", "");
                String subTitle = task.optString("subTitle", "");
                
                // 公益类任务（待领取）
                if ("wait_receive".equals(status)) {
                    String openResp = AntMemberRpcCall.openBehaviorCollect(behaviorId);
                    JSONObject openJo = new JSONObject(openResp);
                    if (MessageUtil.checkResultCode(TAG, openJo)) {
                        Log.other("攒芝麻分🧾[任务领取]#" + title);
                    }
                    continue;
                }
                
                // 每日问答
                if ("meiriwenda".equals(behaviorId) && "wait_doing".equals(status)) {
                    if (subTitle.contains("今日已参与")) {
                        Log.i("攒芝麻分🧾[每日问答] " + subTitle + "（跳过答题）");
                        continue;
                    }
                    
                    // 查询题目
                    JSONObject quizJo = new JSONObject(AntMemberRpcCall.queryDailyQuiz(behaviorId));
                    if (!MessageUtil.checkSuccess(TAG, quizJo)) {
                        continue;
                    }
                    JSONObject data = quizJo.optJSONObject("data");
                    if (data == null) {
                        continue;
                    }
                    
                    JSONObject qVo = data.optJSONObject("questionVo");
                    if (qVo == null) {
                        continue;
                    }
                    
                    JSONObject rightAnswer = qVo.optJSONObject("rightAnswer");
                    if (rightAnswer == null) {
                        continue;
                    }
                    
                    long bizDate = data.optLong("bizDate", 0L);
                    String questionId = qVo.optString("questionId", "");
                    String questionContent = qVo.optString("questionContent", "");
                    String answerId = rightAnswer.optString("answerId", "");
                    String answerContent = rightAnswer.optString("answerContent", "");
                    
                    if (bizDate <= 0 || questionId.isEmpty() || answerId.isEmpty()) {
                        continue;
                    }
                    
                    // 提交答案
                    JSONObject pushJo = new JSONObject(AntMemberRpcCall.pushDailyQuizAnswer(behaviorId, bizDate, answerId, questionId, "RIGHT"));
                    if (MessageUtil.checkResultCode(TAG, pushJo)) {
                        Log.other("攒芝麻分🎖️[每日答题成功] " + StringUtil.truncate(questionContent, 200)
                                + " | 答案=" + StringUtil.truncate(answerContent, 200) + "(" + answerId + ")"
                                + (subTitle.isEmpty() ? "" : " | " + subTitle));
                    }
                }
                
                // 视频问答
                if ("shipingwenda".equals(behaviorId) && "wait_doing".equals(status)) {
                    long bizDate = System.currentTimeMillis();
                    String questionId = "question3";
                    String answerId = "A";
                    String answerType = "RIGHT";
                    
                    jo = new JSONObject(AntMemberRpcCall.pushDailyQuizAnswer(behaviorId, bizDate, answerId, questionId, answerType));
                    
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        Log.other("攒芝麻分🎖️[视频问答提交成功]");
                    }
                }
                
                // 芭芭农场施肥
                if ("babanongchang_7d".equals(behaviorId) && "wait_doing".equals(status)) {
                    
                    // 获取WUA
                    String wua = new AntOrchard().getWua();
                    String source = "DNHZ_NC_zhimajingnangSF";
                    
                    JSONObject spreadManureData = new JSONObject(AntOrchardRpcCall.orchardSpreadManure("main", false, wua));
                    
                    if (!"100".equals(spreadManureData.optString("resultCode"))) {
                        continue;
                    }
                    
                    String taobaoDataStr = spreadManureData.optString("taobaoData", "");
                    if (taobaoDataStr.isEmpty()) {
                        continue;
                    }
                    
                    JSONObject spreadTaobaoData = new JSONObject(taobaoDataStr);
                    
                    JSONObject currentStage = spreadTaobaoData.optJSONObject("currentStage");
                    if (currentStage == null) {
                        Log.error(TAG + "GrowthGuideTasks" + "芭芭农场[缺少currentStage]");
                        continue;
                    }
                    
                    String stageText = currentStage.optString("stageText", "");
                    JSONObject statistics = spreadTaobaoData.optJSONObject("statistics");
                    int dailyAppWateringCount = statistics == null ? 0 : statistics.optInt("dailyAppWateringCount", 0);
                    
                    Log.farm("芭芭农场🌳施肥" + dailyAppWateringCount + "次[" + stageText + "]");
                    Log.other("攒芝麻分🎖️芭芭农场施肥[" + title + "]已施肥" + dailyAppWateringCount + "次");
                    
                }
            }
        }
        catch (Throwable e) {
            Log.printStackTrace(TAG + ".handleGrowthGuideTasks", e);
        }
    }

    
    public static void queryAndCollect() {
        try {
            // 1. 查询进度球状态
            String queryResp = AntMemberRpcCall.queryScoreProgress();
            if (queryResp == null || queryResp.isEmpty()) {
                return;
            }
            
            JSONObject json = new JSONObject(queryResp);
            
            // 检查 success
            if (!MessageUtil.checkSuccess(TAG, json)) {
                return;
            }
            
            JSONObject totalWait = json.optJSONObject("totalWaitProcessVO");
            if (totalWait == null) {
                return;
            }
            
            JSONArray idList = totalWait.optJSONArray("totalProgressIdList");
            if (idList == null || idList.length() == 0) {
                return;
            }
            
            // 直接传 JSONArray
            String collectResp = AntMemberRpcCall.collectProgressBall(idList);
            if (collectResp == null) {
                return;
            }
            
            JSONObject collectJson = new JSONObject(collectResp);
            int collectedAccelerateProgress = collectJson.optInt("collectedAccelerateProgress", -1);
            int currentAccelerateValue = collectJson.optInt("currentAccelerateValue", 0);
            int totalAccelerateProgress = collectJson.optInt("totalAccelerateProgress", 0);
            Log.other("攒芝麻分🎁领取#本次加速进度:" + collectedAccelerateProgress + "(总" + totalAccelerateProgress + "%)加速倍率:" + currentAccelerateValue);
        }
        catch (JSONException e) {
            Log.printStackTrace(TAG + "queryAndCollect JSON err", e);
        }
        catch (Exception e) {
            Log.printStackTrace(TAG + "queryAndCollect err", e);
        }
    }
    
    /**
     * 收取黄金票
     */
    private void goldBillCollect(String signInfo) {
        try {
            String str = AntMemberRpcCall.goldBillCollect(signInfo);
            JSONObject jsonObject = new JSONObject(str);
            if (!jsonObject.optBoolean("success")) {
                Log.i(TAG + ".goldBillCollect.goldBillCollect", jsonObject.optString("resultDesc"));
                return;
            }
            JSONObject object = jsonObject.getJSONObject("result");
            JSONArray jsonArray = object.getJSONArray("collectedList");
            int length = jsonArray.length();
            if (length == 0) {
                return;
            }
            for (int i = 0; i < length; i++) {
                Log.other("黄金票🎫[" + jsonArray.getString(i) + "]");
            }
            Log.other("黄金票🏦本次总共获得[" + JsonUtil.getValueByPath(object, "collectedCamp.amount") + "]");
        }
        catch (Throwable th) {
            Log.err(TAG, "signIn err:", th);
        }
    }
    //游戏中心任务
    
    /**
     * 批量领取玩乐豆
     */
    public static void batchReceivePointBall() {
        try {
            JSONObject jsonObject = new JSONObject(AntMemberRpcCall.batchReceivePointBall());
            if (MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jsonObject))) {
                memberCache.invalidate(MemberHomeCache.KEY_POINT_BALL_LIST);
                JSONObject dataObj = jsonObject.getJSONObject("data");
                String totalAmount = dataObj.getString("totalAmount");
                Log.other("游戏中心🎮批量领取#获得[" + totalAmount + "玩乐豆]");
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "batchReceivePointBall err:", t);
        }
    }
    
    /**
     * 每日签到
     *
     * @return 签到是否成功
     */
    public static boolean dailySignIn() {
        try {
            JSONObject jsonObject = new JSONObject(AntMemberRpcCall.continueSignIn());
            if (MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jsonObject))) {
                JSONObject toastModule = jsonObject.getJSONObject("data").getJSONObject("autoSignInToastModule");
                String desc = toastModule.getString("desc");
                String beanNum = desc.substring(desc.indexOf("玩乐豆+") + 4);
                Log.other("游戏中心🎮每日签到#获得[" + beanNum + "玩乐豆]");
                return true;
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "continueSignIn err:", t);
        }
        return false;
    }
    
    /**
     * 处理单个任务
     *
     * @param taskObj 任务JSON对象
     */
    public void processTask(JSONObject taskObj) {
        try {
            String actionType = taskObj.optString("actionType");
            String taskId = taskObj.getString("taskId");
            String subTitle = taskObj.getString("subTitle");
            String taskStatus = taskObj.getString("taskStatus");
            int prizeAmount = taskObj.optInt("prizeAmount", 0);

            //黑名单任务跳过
            if (AntMemberTaskList.getValue().contains(subTitle)) {
                return;
            }
            // 底线：交易/支付类任务一律不申报、一次即永久拉黑（不进"满 N 天解禁重试"生命周期）。
            // 本调用点的 TaskAttemptPolicy.Site 未带 bizKey/listField，handle 顶部那条通用判定到不了这里，
            // 故在此显式拦；bizKey 取值与 attemptDoTask 伪申报时一致。
            String txBizKey = taskObj.optString("bizKey", "").trim();
            if (txBizKey.isEmpty()) {
                txBizKey = taskId;
            }
            if (TaskAlternative.isTransactionTask(txBizKey)) {
                MessageUtil.MarkTaskBlackListPermanent("AntMember", "AntMemberTaskList", "会员任务", subTitle);
                Log.other("游戏中心⏭️交易/履约类[" + subTitle + "]#不申报，已永久拉黑");
                return;
            }
            // 任务未完成且需要报名（needSignUp 可能缺字段，用 optBoolean 避免整条任务被异常打断）
            if ("NOT_DONE".equals(taskStatus) && taskObj.optBoolean("needSignUp", false)) {
                JSONObject jsonObject = new JSONObject(AntMemberRpcCall.doTaskSignup(taskId));
                if (!MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jsonObject))) {
                    //检查并标记黑名单任务
                    MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", subTitle, jsonObject);
                    return;
                }
            }

            // 各类任务都尝试一次；做不了的当天只试一次（见 TaskAttemptPolicy）
            // 完成与否一律以任务列表为准（探针 probeMemberStatus 复核），响应不可信；
            // 兜底后的核对交给本模块的 verifyPendingTasks，故 listField 传 null（黑名单由 verify 管）
            TaskAttemptPolicy.handle("member::game::" + taskId, subTitle, null,
                    () -> attemptDoTask(taskObj, taskId, subTitle, actionType, prizeAmount), Log::other,
                    new TaskAttemptPolicy.Site(null, "游戏中心", null, taskObj.optString("sceneCode", "").trim(),
                            (k) -> probeMemberStatus(taskId))
                            // 场景码取任务自带（会员各入口不同），不能用庄园的
                            .withScene(taskObj.optString("sceneCode", "").trim()));
        }
        catch (Throwable t) {
            Log.err(TAG, "doTask err:", t);
        }
    }

    /** 游戏中心任务上报：doTaskSend 常被 400000040 拒绝，改用兜底方案；做不了的不写任务黑名单 */
    private Outcome attemptDoTask(JSONObject taskObj, String taskId, String subTitle, String actionType, int prizeAmount) {
        try {
            JSONObject doTaskjo = new JSONObject(AntMemberRpcCall.doTaskSend(taskId));
            if (MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(doTaskjo))) {
                Log.other("游戏中心🎮完成任务[" + subTitle + "]#待领[" + prizeAmount + "玩乐豆]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(doTaskjo) || MessageUtil.isServerBusy(doTaskjo)) {
                return Outcome.RETRY;
            }
            // 另一种实现方案（见 TaskAlternative）；version 传本模块原值。
            // bizKey 优先取任务自带的：游戏中心任务流的 bizKey/gameId 与 v3 的 taskId 不是一回事
            String sceneCode = taskObj.optString("sceneCode", "").trim();
            // 本模块自行伪申报并登记同轮核对（verifyPendingTasks），故返回 FORGED 而不是交给通用类
            if (TaskAlternative.hit(doTaskjo, sceneCode)) {
                String bizKey = taskObj.optString("bizKey", "").trim();
                if (bizKey.isEmpty()) {
                    bizKey = taskId;
                }
                // 场景码也用任务自带的（原先走兜底默认的庄园，属跨模组冒用）
                TaskAlternative.trigger(pendingVerifyTasks, taskId, subTitle, bizKey, sceneCode,
                        AntMemberRpcCall.DO_FARM_TASK_VERSION, sceneCode, "游戏中心", msg -> Log.other(msg));
                return Outcome.FORGED;
            }
            Log.other("游戏中心⚠️未完成[" + subTitle + "]");
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", subTitle, doTaskjo);
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "doTaskSend err:", t);
        }
        return Outcome.RETRY;
    }

    /**
     * 核对「已触发但响应不可信」的游戏中心任务：重拉任务列表，仍为 NOT_DONE 的才计入自动拉黑。
     * <p>状态由服务端异步推进，只有列表里的 {@code taskStatus} 才是最终判据。
     */
    private void verifyPendingTasks() {
        TaskAlternative.verify(pendingVerifyTasks, VERIFY_CFG, () -> {
            Set<String> notDone = new LinkedHashSet<>();
            collectNotDoneIds(AntMemberRpcCall.queryModularTaskList(), notDone);
            return notDone;
        });
    }

    /** 列表状态探针：重拉游戏中心任务列表，按 taskId 匹配；仅 NOT_DONE 视为未完成（消失即已完成）。 */
    private static TaskAttemptPolicy.ProbeResult probeMemberStatus(String taskId) {
        // 结构为 data.taskModuleList[].taskList[]；用模块数组作"列表"，statusOf 里再向下找任务
        return TaskAttemptPolicy.probeByNestedList(TAG, AntMemberRpcCall::queryModularTaskList,
                jo -> true,
                jo -> {
                    JSONObject data = jo.optJSONObject("data");
                    return data == null ? null : data.optJSONArray("taskModuleList");
                },
                module -> {
                    JSONArray tasks = module.optJSONArray("taskList");
                    if (tasks == null) {
                        return null;
                    }
                    for (int j = 0; j < tasks.length(); j++) {
                        JSONObject task = tasks.optJSONObject(j);
                        if (task == null || !taskId.equals(task.optString("taskId", "").trim())) {
                            continue;
                        }
                        String status = task.optString("taskStatus", "").trim();
                        // 状态词与通用映射不同，这里显式给出
                        if ("NOT_DONE".equals(status)) {
                            return "TODO";
                        }
                        if ("RECEIVED".equals(status)) {
                            return "RECEIVED";
                        }
                        return "FINISHED";
                    }
                    return null;
                });
    }

    /**
     * 从 v3 任务列表响应里收集 {@code taskStatus=NOT_DONE} 的 taskId
     * （{@code data.taskModuleList[].taskList[]}）。
     */
    private static void collectNotDoneIds(String response, Set<String> out) {
        try {
            JSONObject data = new JSONObject(response).optJSONObject("data");
            if (data == null) {
                return;
            }
            JSONArray modules = data.optJSONArray("taskModuleList");
            if (modules != null) {
                for (int i = 0; i < modules.length(); i++) {
                    JSONObject module = modules.optJSONObject(i);
                    collectNotDoneFromArray(module == null ? null : module.optJSONArray("taskList"), out);
                }
            }

        } catch (Throwable t) {
            Log.err(TAG, "collectNotDoneIds err:", t);
        }
    }


    private static void collectNotDoneFromArray(JSONArray tasks, Set<String> out) {
        if (tasks == null) {
            return;
        }
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject task = tasks.optJSONObject(i);
            if (task == null || !"NOT_DONE".equals(task.optString("taskStatus", "").trim())) {
                continue;
            }
            String taskId = task.optString("taskId", "").trim();
            if (!taskId.isEmpty()) {
                out.add(taskId);
            }
        }
    }
    
    /**
     * 查询并处理任务列表
     */
    public void queryAndProcessTaskList() {
        try {
            JSONObject jsonObject = new JSONObject(AntMemberRpcCall.queryModularTaskList());
            if (!MessageUtil.checkSuccess(TAG, jsonObject)) {
                return;
            }
            JSONObject data = jsonObject.optJSONObject("data");
            JSONArray taskModuleList = data == null ? null : data.optJSONArray("taskModuleList");
            if (taskModuleList == null) {
                // 接口偶发只返回 success 不带列表（如活动切换/风控降级）：按空列表跳过，不抛 JSONException
                Log.i(TAG, "任务列表为空或结构变化，本轮跳过");
                return;
            }
            for (int i = 0; i < taskModuleList.length(); i++) {
                JSONObject moduleObj = taskModuleList.optJSONObject(i);
                JSONArray taskList = moduleObj == null ? null : moduleObj.optJSONArray("taskList");
                if (taskList == null) {
                    continue;
                }
                for (int j = 0; j < taskList.length(); j++) {
                    JSONObject task = taskList.optJSONObject(j);
                    if (task != null) {
                        processTask(task);
                    }
                }
            }
            // 核对本轮 doFarmTask 的结果（响应不可信，以任务列表为准）
            verifyPendingTasks();
        }
        catch (Throwable t) {
            Log.err(TAG, "queryModularTaskList err:", t);
        }
    }
    

    /** 保留服务端落账所需等待，同时先走统一节拍；熔断后不再等待。 */
    private static void gameCenterPause(long interval) {
        if (PACER.isStopped()) {
            return;
        }
        long start = System.currentTimeMillis();
        paceSleep();
        if (PACER.isStopped()) {
            return;
        }
        long remaining = interval - (System.currentTimeMillis() - start);
        if (remaining > 0) {
            TimeUtil.sleep(remaining);
        }
    }

    /** 新增游戏中心链路统一走会员每日预算、轮内同 key 上限、结果分级与节拍。 */
    private static JSONObject gameCenterRpc(String category, String key,
                                            java.util.function.Supplier<String> rpc) {
        if (PACER.isStopped() || !GUARD.tryRequest("gameCenter", key, 48) || !consumeBudget(category)) {
            return new JSONObject();
        }
        try {
            JSONObject jo = new JSONObject(rpc.get());
            boolean allowed = recordOutcome(MemberResultPolicy.classify(jo));
            paceSleep();
            return allowed ? jo : new JSONObject();
        } catch (Throwable t) {
            recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
            paceSleep();
            Log.err(TAG, "gameCenterRpc err[" + key + "]:", t);
            return new JSONObject();
        }
    }

    /** 游戏索引首页查询：供 GameTask 后台刷新复用，不绕过会员请求闸门。 */
    public static String queryGameIndexHome(String data) {
        return gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "indexHome",
                () -> ApplicationHook.requestString("com.alipay.gamecenterhome.biz.rpc.queryHomePage", data)).toString();
    }

    /** 游戏索引信息流查询：页码进入同 key，防止翻页失控。 */
    public static String queryGameIndexFeeds(String data, int page) {
        return gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "indexFeeds::" + page,
                () -> ApplicationHook.requestString("com.alipay.gamecenterhome.biz.rpc.gameFeedsQuery", data)).toString();
    }

    /**
     * 游戏中心首页「试玩任意一个游戏xx秒，得xx积分」浮球时长任务：不真等倒计时也不刷动作码，
     * 提交服务端下发的签名参数后回读首页确认任务项消失或更换，才按服务端下发积分数记结果。
     * <p>挂在已有「游戏中心」开关下；黑名单只按任务标题拦截本条积分试玩。
     */
    private void handleGameCenterBrowseTask() {
        boolean candidateChanged = false;
        try {
            AntMemberTaskListMap.load();
            for (int round = 0; round < 3; round++) {
                JSONObject homeJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "home", AntMemberRpcCall::gameCenterHomePage);
                if (!MessageUtil.checkSuccess(TAG, homeJo)) {
                    Log.i(TAG, "游戏中心首页查询失败，积分试玩任务留待下轮");
                    return;
                }
                JSONObject data = homeJo.optJSONObject("data");
                JSONObject bvo = data == null ? null : data.optJSONObject("browseTaskVO");
                if (bvo == null) {
                    return;
                }
                String ext = bvo.optString("sceneExtInfo", "").trim();
                String taskId = bvo.optString("taskId", "").trim();
                String title = bvo.optString("taskTitle", "试玩得积分").trim();
                if (ext.isEmpty()) {
                    return;
                }
                if (AntMemberTaskListMap.get(title) == null) {
                    AntMemberTaskListMap.add(title, title);
                    candidateChanged = true;
                }
                if (AntMemberTaskList.getValue().contains(title) || TaskAlternative.isTransactionTask(title)) {
                    Log.i(TAG, "游戏中心积分试玩[" + title + "]按黑名单或交易规则跳过");
                    return;
                }
                String flag = "member::gcBrowseTask::" + (taskId.isEmpty() ? title : taskId);
                if (Status.hasFlagToday(flag)) {
                    return;
                }
                int amount = 0;
                try {
                    amount = new JSONObject(ext).optInt("amount", 0);
                } catch (Throwable ignored) {
                }
                JSONObject subJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_ACT, "browse::" + taskId,
                        () -> AntMemberRpcCall.completeGameCenterBrowseTask(
                                data.optString("sceneId", "xlyy_WJCNJT"), ext));
                if (!MessageUtil.checkSuccess(TAG, subJo)) {
                    Log.i(TAG, "游戏中心积分试玩提交未成功[" + title + "]，下轮再试");
                    return;
                }
                Status.flagToday(flag);
                gameCenterPause(1500);
                // 回读首页确认该签名任务项已消失或更换
                JSONObject checkJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "home", AntMemberRpcCall::gameCenterHomePage);
                boolean confirmed = false;
                if (MessageUtil.checkSuccess(TAG, checkJo)) {
                    JSONObject checkData = checkJo.optJSONObject("data");
                    JSONObject cur = checkData == null ? null : checkData.optJSONObject("browseTaskVO");
                    if (cur == null) {
                        confirmed = true;
                    } else {
                        String curExt = cur.optString("sceneExtInfo", "");
                        String curId = cur.optString("taskId", "");
                        confirmed = (!curExt.isEmpty() && !curExt.equals(ext))
                                || (!taskId.isEmpty() && !curId.isEmpty() && !curId.equals(taskId));
                    }
                }
                if (!confirmed) {
                    Log.other("会员游戏中心⚠️未完成[" + title + "]，本次未确认完成");
                    return;
                }
                if (amount > 0) {
                    Log.other("会员游戏中心🎖️完成[" + title + "]#获得[" + amount + "积分]");
                } else {
                    Log.other("会员游戏中心🎖️完成[" + title + "]");
                }
                gameCenterPause(800);
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleGameCenterBrowseTask err:", t);
        } finally {
            if (candidateChanged) {
                AntMemberTaskListMap.save();
            }
        }
    }

    /**
     * 游戏中心宝箱开启：一次批量开全部待开宝箱可能出现部分失败，需循环回读直至全部开启；
     * 宝箱当日 23:59:59 失效，即使已达 30 个获取上限也必须把未开的开掉。
     */

    /**
     * 游戏中心宝箱开启：一次批量开全部待开宝箱可能出现部分失败，需循环回读直至全部开启；
     * 宝箱当日 23:59:59 失效，即使已达 30 个获取上限也必须把未开的开掉。
     */
    public void gameCenterTaskPrize() {
        try {
            int openedTotal = 0, prevNeedCnt = -1, stuckRounds = 0;
            boolean remain = false, attempted = false;
            for (int pass = 0; pass < 6; pass++) {
                JSONObject homeJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "home", AntMemberRpcCall::gameCenterHomePage);
                if (!MessageUtil.checkSuccess(TAG, homeJo)) {
                    Log.i(TAG, "游戏中心首页查询失败，宝箱留待下轮开启");
                    return;
                }
                JSONObject homeData = homeJo.optJSONObject("data");
                JSONObject taskModule = homeData == null ? null : homeData.optJSONObject("taskModule");
                if (taskModule == null) {
                    return;
                }
                int beforeCnt = taskModule.optInt("needReceiveTaskCertCnt", 0);
                boolean needReceive = homeData.has("taskPrizePopup") || taskModule.optBoolean("needReceive", false)
                        || beforeCnt > 0;
                if (prevNeedCnt >= 0) {
                    int delta = prevNeedCnt - beforeCnt;
                    if (delta > 0) {
                        openedTotal += delta;
                        stuckRounds = 0;
                    } else if (needReceive) {
                        stuckRounds++;
                    }
                }
                prevNeedCnt = beforeCnt;
                if (!needReceive) {
                    remain = false;
                    break;
                }
                remain = true;
                if (pass >= 2 && stuckRounds >= 2) {
                    break;
                }
                attempted = true;
                JSONObject receiveJo = gameCenterRpc(MemberActionBudget.CAT_GAME_PRIZE, "batchPrize", AntMemberRpcCall::batchReceiveTaskPrize);
                if (!MessageUtil.checkSuccess(TAG, receiveJo)) {
                    Log.i(TAG, "游戏中心宝箱批量开启本次未成功，准备重试");
                }
                gameCenterPause(1500);
            }
            if (remain && prevNeedCnt >= 0) {
                // 循环耗尽时再回读一次，拿最新剩余待开数修正开启个数
                JSONObject endJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "home", AntMemberRpcCall::gameCenterHomePage);
                if (MessageUtil.checkSuccess(TAG, endJo)) {
                    JSONObject data = endJo.optJSONObject("data");
                    JSONObject tm = data == null ? null : data.optJSONObject("taskModule");
                    if (tm != null) {
                        int endCnt = tm.optInt("needReceiveTaskCertCnt", 0);
                        if (prevNeedCnt > endCnt) {
                            openedTotal += (prevNeedCnt - endCnt);
                        }
                        remain = data.has("taskPrizePopup") || tm.optBoolean("needReceive", false) || endCnt > 0;
                    }
                }
            }
            if (openedTotal > 0) {
                Log.other("游戏中心🎁开启宝箱[" + openedTotal + "个]" + (remain ? "，部分暂未开启" : ""));
            } else if (remain && attempted) {
                Log.other("游戏中心⚠️未完成宝箱开启，本次暂未开启");
            }
        } catch (Throwable t) {
            Log.err(TAG, "gameCenterTaskPrize err:", t);
        }
    }


    private static final String GC_WAR_SCENE = "xlyy_WJCNJT";
    private static final String GC_WAR_SOURCE = "zfbhy_mc_xhtwte45";

    /**
     * 游戏中心战令宝箱任务：只处理主阶梯中的 GAME_ACTION（充值 GAME_PAY 一律不做）。
     * 必须先上报本场景游玩会话再逐次发厂商动作码（缺会话会卡末格），每次间隔后回读组件进度确认推进与完成；
     * 满每日宝箱上限即停推进（规则满额后继续做无收益），推进超时预算保护会员主流程。
     */
    private void handleGameCenterWarOrderTasks() {
        try {
            if (gameCenterChestLimitReached()) {
                Log.i(TAG, "游戏中心宝箱已达今日上限，跳过战令任务推进");
                return;
            }
            List<JSONObject> candidates = collectGameCenterWarCandidates();
            if (candidates.isEmpty()) {
                Log.i(TAG, "游戏中心本轮未取到带宝箱战令的候选游戏");
                return;
            }
            // 已收录厂商映射的游戏排前，确保最快推进已验证可达满宝箱的游戏
            List<JSONObject> ordered = new ArrayList<>();
            for (JSONObject c : candidates) {
                if (GameTask.matchAppId(c.optString("appId")) != null) {
                    ordered.add(c);
                }
            }
            for (JSONObject c : candidates) {
                if (GameTask.matchAppId(c.optString("appId")) == null) {
                    ordered.add(c);
                }
            }

            long deadline = System.currentTimeMillis() + 4 * 60_000L;
            Set<String> loggedDone = new HashSet<>();
            Set<String> blackSet = AntMemberTaskList.getValue();

            for (JSONObject cand : ordered) {
                if (Thread.currentThread().isInterrupted() || System.currentTimeMillis() >= deadline) {
                    break;
                }
                if (gameCenterChestLimitReached()) {
                    Log.i(TAG, "游戏中心宝箱已达今日获取上限，停止推进战令任务");
                    break;
                }
                String appId = cand.optString("appId", "");
                String gameName = cand.optString("name", appId);
                if (appId.isEmpty() || Status.hasFlagToday("member::gcWoNoVendor::" + appId)) {
                    continue;
                }
                if (blackSet != null && blackSet.contains(gameName)) {
                    Log.i(TAG, "游戏中心战令游戏[" + gameName + "]按黑名单跳过");
                    continue;
                }
                JSONArray mainTasks = queryGameCenterMainTasks(appId);
                if (mainTasks == null || mainTasks.length() == 0) {
                    continue;
                }

                LinkedHashMap<String, List<JSONObject>> groups = new LinkedHashMap<>();
                Map<String, String> rewardByTaskId = new LinkedHashMap<>();
                for (int i = 0; i < mainTasks.length(); i++) {
                    JSONObject t = mainTasks.optJSONObject(i);
                    if (t == null || !"GAME_ACTION".equals(t.optString("taskType"))) {
                        continue;
                    }
                    String tName = t.optString("taskName", "");
                    String tDesc = t.optString("taskDesc", "");
                    if (tName.contains("充值") || tName.contains("支付") || tDesc.contains("充值")) {
                        continue;
                    }
                    if (blackSet != null && blackSet.contains(gameName + "·" + tName)) {
                        continue;
                    }
                    String taskId = t.optString("taskId", "");
                    int hash = taskId.indexOf('#');
                    String baseAction = hash > 0 ? taskId.substring(0, hash) : taskId;
                    if (baseAction.isEmpty()) {
                        continue;
                    }
                    List<JSONObject> list = groups.get(baseAction);
                    if (list == null) {
                        list = new ArrayList<>();
                        groups.put(baseAction, list);
                    }
                    list.add(t);
                    rewardByTaskId.put(taskId, formatGameCenterWarReward(t));
                }
                if (groups.isEmpty()) {
                    continue;
                }

                claimGameCenterUnreceivedPrizes(appId, mainTasks);

                boolean stopAll = false;
                boolean earnedAny = false;
                for (Map.Entry<String, List<JSONObject>> entry : groups.entrySet()) {
                    if (Thread.currentThread().isInterrupted() || System.currentTimeMillis() >= deadline - 15_000L) {
                        stopAll = true;
                        break;
                    }
                    if (gameCenterChestLimitReached()) {
                        Log.i(TAG, "游戏中心宝箱已达今日获取上限，停止推进战令任务");
                        stopAll = true;
                        break;
                    }
                    String baseAction = entry.getKey();
                    if (Status.hasFlagToday("member::gcWoStall::" + appId + "::" + baseAction)) {
                        continue;
                    }
                    List<JSONObject> groupTasks = entry.getValue();
                    if (isGameCenterGroupDone(groupTasks)) {
                        continue;
                    }

                    GameTask game = GameTask.matchAppId(appId);
                    if (game == null) {
                        game = GameTask.resolveAny(appId, GC_WAR_SCENE, baseAction, gameName);
                        if (game == null) {
                            // 首次取码依赖容器桥接写回，稍等重试一次再放弃
                            gameCenterPause(3000);
                            game = GameTask.resolveAny(appId, GC_WAR_SCENE, baseAction, gameName);
                        }
                        if (game == null) {
                            Status.flagToday("member::gcWoNoVendor::" + appId);
                            Log.i(TAG, "游戏中心⏭️[" + gameName + "]未识别可代报厂商协议，本轮跳过");
                            break;
                        }
                    }

                    int targetMax = 1;
                    for (JSONObject t : groupTasks) {
                        JSONObject pv = t.optJSONObject("taskProgressVO");
                        int total = pv == null ? 1 : pv.optInt("totalProgress", 1);
                        if (total > targetMax) {
                            targetMax = total;
                        }
                    }
                    GameEventReporter.reportScenePlaySession(appId, GC_WAR_SCENE, GC_WAR_SOURCE, game.getVersion());

                    int maxIter = Math.min(targetMax + 8, 40);
                    int lastCur = -1, stall = 0, pollFail = 0;
                    boolean groupDone = false;
                    for (int iter = 0; iter < maxIter; iter++) {
                        if (Thread.currentThread().isInterrupted() || System.currentTimeMillis() >= deadline) {
                            stopAll = true;
                            break;
                        }
                        if (iter % 4 == 3 && gameCenterChestLimitReached()) {
                            Log.i(TAG, "游戏中心宝箱已达今日获取上限，停止推进战令任务");
                            stopAll = true;
                            break;
                        }
                        if (!GameTask.reportSingleAction(game, GC_WAR_SCENE, baseAction)
                                && GameTask.isReportBudgetExhausted(appId)) {
                            // 上报额度用尽后原逻辑仍每 3.5 秒空转一次，日志刷屏且推进不了
                            Log.i(TAG, "游戏中心⏭️[" + gameName + "]上报额度已用尽，停止推进战令");
                            stopAll = true;
                            break;
                        }
                        gameCenterPause(3500);

                        JSONArray freshAll = queryGameCenterMainTasks(appId);
                        if (freshAll == null) {
                            // 轮询额度耗尽时 gameCenterRpc 返回空对象，这里原来直接 continue，会一直等到 maxIter
                            if (++pollFail >= 2) {
                                Log.i(TAG, "游戏中心⏭️[" + gameName + "]进度查询不可用（额度或熔断），结束该动作");
                                break;
                            }
                            gameCenterPause(1000);
                            continue;
                        }
                        pollFail = 0;
                        mainTasks = freshAll;
                        List<JSONObject> freshGroup = new ArrayList<>();
                        for (int j = 0; j < freshAll.length(); j++) {
                            JSONObject tj = freshAll.optJSONObject(j);
                            if (tj == null || !"GAME_ACTION".equals(tj.optString("taskType"))) {
                                continue;
                            }
                            String tid = tj.optString("taskId", "");
                            int hi = tid.indexOf('#');
                            String bAct = hi > 0 ? tid.substring(0, hi) : tid;
                            if (baseAction.equals(bAct)) {
                                freshGroup.add(tj);
                            }
                        }
                        int maxCur = 0;
                        for (JSONObject tj : freshGroup) {
                            JSONObject pv = tj.optJSONObject("taskProgressVO");
                            int cur = pv == null ? 0 : pv.optInt("currentProgress", 0);
                            if (cur > maxCur) {
                                maxCur = cur;
                            }
                            if (isGameCenterTaskDone(tj) && loggedDone.add(appId + "::" + tj.optString("taskId"))) {
                                logGameCenterWarTaskDone(gameName, tj, rewardByTaskId.get(tj.optString("taskId", "")));
                                earnedAny = true;
                            }
                        }
                        if (isGameCenterGroupDone(freshGroup)) {
                            groupDone = true;
                            break;
                        }
                        if (maxCur > lastCur) {
                            lastCur = maxCur;
                            stall = 0;
                        } else {
                            stall++;
                            // 会话失效或动作未被接收时会原地踏步，补一次游玩会话再观察
                            if (stall == 3) {
                                GameEventReporter.reportScenePlaySession(appId, GC_WAR_SCENE, GC_WAR_SOURCE, game.getVersion());
                                gameCenterPause(1000);
                            } else if (stall >= 6) {
                                Status.flagToday("member::gcWoStall::" + appId + "::" + baseAction);
                                Log.i(TAG, "游戏中心⏭️[" + gameName + "]动作多次上报进度未推进，今日暂停该动作");
                                break;
                            }
                        }
                    }
                    if (groupDone) {
                        // 组完成后立即回读首页宝箱数，若已满上限后续组不再跑
                        if (gameCenterChestLimitReached()) {
                            Log.i(TAG, "游戏中心宝箱已达今日获取上限，停止推进战令任务");
                            stopAll = true;
                            break;
                        }
                    }
                    gameCenterPause(600);
                }

                claimGameCenterUnreceivedPrizes(appId, mainTasks);
                if (earnedAny) {
                    gameCenterTaskPrize();
                }
                if (stopAll) {
                    break;
                }            }
        } catch (Throwable t) {
            Log.err(TAG, "handleGameCenterWarOrderTasks err:", t);
        }
    }

    private boolean gameCenterChestLimitReached() {
        try {
            JSONObject homeJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "home", AntMemberRpcCall::gameCenterHomePage);
            if (!MessageUtil.checkSuccess(TAG, homeJo)) {
                return false;
            }
            JSONObject data = homeJo.optJSONObject("data");
            JSONObject tm = data == null ? null : data.optJSONObject("taskModule");
            if (tm == null) {
                return false;
            }
            int upper = tm.optInt("dailyTaskCertCntUpperLimit", GAME_CENTER_CERT_LIMIT);
            if (upper <= 0) {
                upper = GAME_CENTER_CERT_LIMIT;
            }
            return tm.optBoolean("reachTaskCertLimit", false)
                    || tm.optInt("dailyTaskCertCnt", 0) >= upper;
        } catch (Throwable t) {
            Log.i(TAG, "游戏中心宝箱上限查询异常:" + t);
            return false;
        }
    }

    private List<JSONObject> collectGameCenterWarCandidates() {
        List<JSONObject> list = new ArrayList<>();
        Set<String> seenApp = new HashSet<>();
        Set<String> seenFilterId = new HashSet<>();
        JSONArray filterIds = new JSONArray();
        try {
            JSONObject recJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "recommend", AntMemberRpcCall::gameCenterRecommendGames);
            JSONObject recData = MessageUtil.checkSuccess(TAG, recJo) ? recJo.optJSONObject("data") : null;
            JSONObject todayVo = recData == null ? null : recData.optJSONObject("todayRecommendVO");
            JSONArray todayList = todayVo == null ? null : todayVo.optJSONArray("gameList");
            if (todayList != null) {
                for (int i = 0; i < todayList.length(); i++) {
                    JSONObject g = todayList.optJSONObject(i);
                    if (g == null) {
                        continue;
                    }
                    String gid = g.optString("gameId", "");
                    if (!gid.isEmpty() && seenFilterId.add(gid)) {
                        filterIds.put(gid);
                    }
                    if (g.optBoolean("needDisplayTag", false)) {
                        addWarCandidate(list, seenApp, g.optString("appId"), gid, g.optString("gameName", ""));
                    }
                }
            }
            JSONObject recentVo = recData == null ? null : recData.optJSONObject("recentPlayGameVO");
            JSONArray recentList = recentVo == null ? null : recentVo.optJSONArray("gameList");
            if (recentList != null) {
                for (int i = 0; i < recentList.length(); i++) {
                    JSONObject g = recentList.optJSONObject(i);
                    if (g != null && g.optBoolean("needDisplayTag", false)) {
                        addWarCandidate(list, seenApp, g.optString("appId"), g.optString("gameId", ""), g.optString("gameName", ""));
                    }
                }
            }
        } catch (Throwable t) {
            Log.i(TAG, "游戏中心推荐游戏读取异常:" + t);
        }

        for (int page = 0; page < 3; page++) {
            try {
                final int feedPage = page;
                JSONObject feedJo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "feeds::" + feedPage,
                        () -> AntMemberRpcCall.gameCenterGameFeedsTask(feedPage, filterIds.toString()));
                if (!MessageUtil.checkSuccess(TAG, feedJo)) {
                    break;
                }
                JSONObject data = feedJo.optJSONObject("data");
                JSONArray feeds = data == null ? null : data.optJSONArray("feedsList");
                if (feeds == null || feeds.length() == 0) {
                    break;
                }
                for (int i = 0; i < feeds.length(); i++) {
                    JSONObject f = feeds.optJSONObject(i);
                    if (f == null) {
                        continue;
                    }
                    String gid = f.optString("gameId", "");
                    if (!gid.isEmpty() && seenFilterId.add(gid)) {
                        filterIds.put(gid);
                    }
                    String tag = f.optString("taskTagText", "");
                    String taskDesc = f.optString("taskDesc", "");
                    if ("玩游戏得".equals(tag) && !taskDesc.contains("充值")) {
                        addWarCandidate(list, seenApp, f.optString("appId"), gid, f.optString("mainTitle", ""));
                    }
                }
                if (data == null || !data.optBoolean("haveNextPage", false)) {
                    break;
                }
                gameCenterPause(400);
            } catch (Throwable t) {
                Log.i(TAG, "游戏中心游戏流读取异常:" + t);
                break;
            }
        }
        return list;
    }

    private static void addWarCandidate(List<JSONObject> list, Set<String> seenApp, String appId, String gameId, String name) {
        if (appId == null || appId.length() < 12 || !seenApp.add(appId)) {
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("appId", appId);
            o.put("gameId", gameId == null ? "" : gameId);
            o.put("name", name == null || name.isEmpty() ? appId : name);
            list.add(o);
        } catch (Throwable ignored) {
        }
    }

    private JSONArray queryGameCenterMainTasks(String appId) {
        try {
            JSONObject jo = gameCenterRpc(MemberActionBudget.CAT_GAME_P2E_POLL, "component::" + appId,
                        () -> AntMemberRpcCall.queryGameCenterComponent(appId));
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return null;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject vo = data == null ? null : data.optJSONObject("externalGameCenterTaskComponentVO");
            return vo == null ? null : vo.optJSONArray("mainTaskList");
        } catch (Throwable t) {
            Log.i(TAG, "游戏中心战令面板查询异常:" + t);
            return null;
        }
    }

    private static boolean isGameCenterTaskDone(JSONObject t) {
        String st = t.optString("taskStatus", "");
        if ("COMPLETED".equals(st) || "RECEIVED".equals(st)) {
            return true;
        }
        JSONObject pv = t.optJSONObject("taskProgressVO");
        if (pv == null) {
            return false;
        }
        int total = pv.optInt("totalProgress", 0);
        return total > 0 && pv.optInt("currentProgress", 0) >= total;
    }

    private static boolean isGameCenterGroupDone(List<JSONObject> group) {
        if (group == null || group.isEmpty()) {
            return true;
        }
        for (JSONObject t : group) {
            if (!isGameCenterTaskDone(t)) {
                return false;
            }
        }
        return true;
    }

    /** 主任务奖励多数完成即自动发放（receivedPrize 直接为 true），仅对已完成但未发放成功的奖品手动补领 */
    private void claimGameCenterUnreceivedPrizes(String appId, JSONArray mainTasks) {
        if (mainTasks == null) {
            return;
        }
        for (int i = 0; i < mainTasks.length(); i++) {
            JSONObject t = mainTasks.optJSONObject(i);
            if (t == null || !"GAME_ACTION".equals(t.optString("taskType"))
                    || !"COMPLETED".equals(t.optString("taskStatus"))) {
                continue;
            }
            JSONArray prizes = t.optJSONArray("fixedPrizeList");
            if (prizes == null) {
                continue;
            }
            String activityId = t.optString("activityId", "");
            int taskIndex = t.optInt("taskIndex", 0);
            if (activityId.isEmpty() || taskIndex <= 0) {
                continue;
            }
            for (int j = 0; j < prizes.length(); j++) {
                JSONObject p = prizes.optJSONObject(j);
                if (p == null || p.optBoolean("receivedPrize", false)
                        || !p.optBoolean("rewardUnLocked", true)) {
                    continue;
                }
                String prizeId = p.optString("prizeId", "");
                if (prizeId.isEmpty()) {
                    continue;
                }
                try {
                    gameCenterRpc(MemberActionBudget.CAT_GAME_PRIZE,
                            "warPrize::" + appId + "/" + taskIndex + "/" + prizeId,
                            () -> AntMemberRpcCall.receiveGameCenterTaskPrize(activityId, appId, taskIndex, prizeId));
                    gameCenterPause(800);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void logGameCenterWarTaskDone(String gameName, JSONObject t, String rewardSnapshot) {
        String reward = rewardSnapshot != null ? rewardSnapshot : formatGameCenterWarReward(t);
        String title = gameName + "-" + t.optString("taskName", t.optString("taskId", ""));
        Log.other("游戏中心🎖️完成[" + title + "]" + (reward.isEmpty() ? "" : "#获得[" + reward + "]"));
    }

    /** 任务完成后服务端会移除奖品数量字段，奖励文案须在推进前按下发值解析 */
    private static String formatGameCenterWarReward(JSONObject t) {
        int boxCnt = 0, pointCnt = 0;
        JSONArray prizes = t.optJSONArray("fixedPrizeList");
        if (prizes != null) {
            for (int i = 0; i < prizes.length(); i++) {
                JSONObject p = prizes.optJSONObject(i);
                if (p == null) {
                    continue;
                }
                String provider = p.optString("prizeProviderType", "");
                String pName = p.optString("prizeName", "");
                int num = parsePrizeNumber(p.optString("prizeAmount", "0"));
                if ("GAME_CERTIFICATE_ASSET".equals(provider) || pName.contains("宝箱")) {
                    boxCnt += num;
                } else if ("PROMO_CAMP".equals(provider) || "积分".equals(pName)) {
                    pointCnt += num;
                }
            }
        }
        String reward = boxCnt > 0 ? boxCnt + "宝箱" : "";
        if (pointCnt > 0) {
            reward = reward.isEmpty() ? pointCnt + "积分" : reward + "+" + pointCnt + "积分";
        }
        return reward;
    }

    private static int parsePrizeNumber(String amount) {
        try {
            String digits = amount.replaceAll("[^0-9]", "");
            return digits.isEmpty() ? 0 : Integer.parseInt(digits);
        } catch (Throwable t) {
            return 0;
        }
    }

    
    /**
     * 查询玩乐豆小球列表，有则领取
     */
    public static void queryPointBallList() {
        try {
            if (!consumeBudget(MemberActionBudget.CAT_GAME_POINT_BALL)) {
                return;
            }
            JSONObject jsonObject = parseQuiet(AntMemberRpcCall.queryPointBallList());
            if (jsonObject == null) {
                recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                paceSleep();
                return;
            }
            MemberResultPolicy.Outcome outcome = MemberResultPolicy.classify(jsonObject);
            recordOutcome(outcome);
            paceSleep();
            if (MemberResultPolicy.isSuccessLike(outcome)) {
                JSONObject data = jsonObject.optJSONObject("data");
                JSONArray pointBallList = data == null ? null : data.optJSONArray("pointBallList");
                if (pointBallList != null && pointBallList.length() > 0) {
                    batchReceivePointBall();
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "queryPointBallList err:", t);
        }
    }
    
    /**
     * 检查并执行签到
     */
    public static void checkAndDoSignIn() {
        if (hasFlag("gameCenterSignIn")) {
            return;
        }
        
        try {
            // 积分球列表轮内复用：签到后失效，下一轮重新取
            String str = pointBallListStr();
            if (str == null || str.isEmpty()) {
                return;
            }
            JSONObject jsonObject = new JSONObject(str);
            // 风控/异常时响应可能无 data 字段，用 optJSONObject 避免 JSONException
            if (MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jsonObject))) {
                JSONObject dataObj = jsonObject.optJSONObject("data");
                if (dataObj != null && dataObj.has("signInBallModule")) {
                    JSONObject signInModule = dataObj.optJSONObject("signInBallModule");
                    if (signInModule != null && !signInModule.optBoolean("signInStatus")) {
                        if (dailySignIn()) {
                            memberCache.invalidate(MemberHomeCache.KEY_POINT_BALL_LIST);
                            flagDay("gameCenterSignIn");
                        }
                    }
                }
            }
        }
        catch (Throwable t) {
            Log.err(TAG, "querySignInBall err:", t);
        }
    }
    
    /*
    private void enableGameCenter() {
        try {
            try {
                String str = AntMemberRpcCall.querySignInBall();
                JSONObject jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    Log.i(TAG + ".signIn.querySignInBall", jsonObject.optString("resultDesc"));
                    return;
                }
                str = JsonUtil.getValueByPath(jsonObject, "data.signInBallModule.signInStatus");
                if (String.valueOf(true).equals(str)) {
                    return;
                }
                str = AntMemberRpcCall.continueSignIn();
                gameCenterPause(300);
                jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    Log.i(TAG + ".signIn.continueSignIn", jsonObject.optString("resultDesc"));
                    return;
                }
                Log.other("游戏中心🎮签到成功");
            }
            catch (Throwable th) {
                Log.err(TAG, "signIn err:", th);
            }
            try {
                String str = AntMemberRpcCall.queryPointBallList();
                JSONObject jsonObject = new JSONObject(str);
                if (!jsonObject.optBoolean("success")) {
                    Log.i(TAG + ".batchReceive.queryPointBallList", jsonObject.optString("resultDesc"));
                    return;
                }
                JSONArray jsonArray = (JSONArray) JsonUtil.getValueByPathObject(jsonObject, "data.pointBallList");
                if (jsonArray == null || jsonArray.length() == 0) {
                    return;
                }
                str = AntMemberRpcCall.batchReceivePointBall();
                gameCenterPause(300);
                jsonObject = new JSONObject(str);
                if (jsonObject.optBoolean("success")) {
                    Log.other("游戏中心🎮全部领取成功[" + JsonUtil.getValueByPath(jsonObject, "data.totalAmount") + "]乐豆");
                }
                else {
                    Log.i(TAG + ".batchReceive.batchReceivePointBall", jsonObject.optString("resultDesc"));
                }
            }
            catch (Throwable th) {
                Log.err(TAG, "batchReceive err:", th);
            }
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }
    */
    // 会员积分兑换 - 每天刷新一次权益库（兑换动作只在整点秒杀里发生）
    private boolean refreshPointBenefitLibrary() {
        try {
            AntMemberExchange.fetchDynamicBenefits();
            return true;
        }
        catch (Throwable t) {
            Log.err(TAG, "refreshPointBenefitLibrary err:", t);
            return false;
        }
    }

    private void collectSesame() {
        try {
            JSONObject jo = memberHome();
            if (jo == null || !MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(jo))) {
                return;
            }
            JSONObject entrance = jo.getJSONObject("entrance");
            if (!entrance.optBoolean("openApp")) {
                Log.other("芝麻信用💌未开通");
                return;
            }
            
            jo = new JSONObject(AntMemberRpcCall.CreditAccumulateStrategyRpcManager());
            recordOutcome(MemberResultPolicy.classify(jo));
            paceSleep();
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (!jo.has("data")) {
                return;
            }
            JSONObject data = jo.getJSONObject("data");
            if (!data.has("toCompleteVOS")) {
                return;
            }
            JSONArray toCompleteVOS = data.getJSONArray("toCompleteVOS");
            // 本轮已上报的任务（templateId → 标题）及上报前完成度，用于回读校验
            LinkedHashMap<String, String> reported = new LinkedHashMap<>();
            LinkedHashMap<String, Integer> beforeComplete = new LinkedHashMap<>();
            Set<String> countdownTids = new HashSet<>();
            for (int i = 0; i < toCompleteVOS.length(); i++) {
                JSONObject toCompleteVO = toCompleteVOS.getJSONObject(i);
                String taskTitle = toCompleteVO.has("title") ? toCompleteVO.getString("title") : "未知任务";
                //黑名单任务跳过（游戏/跳转第三方任务由 TaskAlternative 执行一次后跳过）
                if (MemberCreditSesameTaskList.getValue().contains(taskTitle)) {
                    TaskAlternative.handleGameTask(new io.github.daqinshihuang.sesame.model.task.antGame.TaskAlternative.GameTask("MemberCreditSesameTaskList",
                            taskTitle, toCompleteVO.optString("desc", ""),
                            TaskAlternative.firstNonEmpty(toCompleteVO.optString("targetUrl"),
                                    toCompleteVO.optString("taskJumpUrl"), toCompleteVO.optString("link")),
                            toCompleteVO.optBoolean("finishFlag", false) ? "FINISHED" : "TODO")
                            .bizKey(toCompleteVO.optString("templateId"))
                            .taskPlayType(toCompleteVO.optString("taskPlayType", toCompleteVO.optString("taskProdPlayType")))
                            .taskMode(toCompleteVO.optString("taskMode"))
                            .taskSceneCode("zml")
                            .scene("zml", "seasameList")
                            .version("new"));
                    continue;
                }
                
                boolean finishFlag = toCompleteVO.optBoolean("finishFlag", false);
                String actionText = toCompleteVO.optString("actionText", "");
                
                // 检查任务是否已完成
                if (finishFlag || "已完成".equals(actionText)) {
                    continue;
                }
                
                if (!toCompleteVO.has("templateId")) {
                    continue;
                }
                
                String taskTemplateId = toCompleteVO.getString("templateId");
                if ("COUNT_DOWN".equals(toCompleteVO.optString("taskType", ""))) { countdownTids.add(taskTemplateId); }
                int needCompleteNum = toCompleteVO.has("needCompleteNum") ? toCompleteVO.getInt("needCompleteNum") : 1;
                int completedNum = toCompleteVO.optInt("completedNum", 0);
                // 今日已上报且回读确认状态没推进：不再重复上报（次日再试），避免每轮刷同一批
                if (hasFlag("AntMember::sesame::" + taskTitle)) {
                    continue;
                }
                if (!GUARD.claim("sesameTask", taskTemplateId)) {
                    continue;
                }
                if (!consumeBudget(MemberActionBudget.CAT_SESAME_TASK)) {
                    break;
                }
                
                // 上报被受理 ≠ 任务完成：无论走到哪一步都登记回读，真实状态一律以回读为准
                String recordId = activeSesameRecordId(data, taskTemplateId);
                boolean submitted;
                if (isSesameDurationGameTask(toCompleteVO)) {
                    // 时长游戏由服务端信任倒计时结束 push 完结记录，极速完成，不走动作码
                    submitted = recordId != null
                            && reportSesameTask(taskTitle, taskTemplateId, recordId);
                } else if (GameTask.isGameTaskTitle(taskTitle) || GameTask.isGenericGameHubTitle(taskTitle)) {
                    // 任务/转化类游戏（如「去玩挪了个箭」）push 需 promiseActivityExtCheck 校验，改走统一游戏上报，
                    // 不走 reportSesameTask 的伪 push（否则 ILLEGAL_ARGUMENT 会被误当真实外跳永久拉黑）
                    submitted = reportSesameGameTask(taskTitle, taskTemplateId,
                            extractSesameJumpUrl(toCompleteVO), toCompleteVO);
                } else {
                    submitted = recordId != null
                            && reportSesameTask(taskTitle, taskTemplateId, recordId);
                }
                if (!submitted) {
                    continue;
                }
                reported.put(taskTemplateId, taskTitle);
                beforeComplete.put(taskTemplateId, completedNum);
                
                jo = new JSONObject(AntMemberRpcCall.queryCreditFeedback());
                recordOutcome(MemberResultPolicy.classify(jo));
                paceSleep();
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    return;
                }
                JSONArray ja = jo.getJSONArray("creditFeedbackVOS");
                for (int j = 0; j < ja.length(); j++) {
                    jo = ja.getJSONObject(j);
                    if (!"UNCLAIMED".equals(jo.getString("status"))) {
                        continue;
                    }
                    //String title = jo.getString("title");
                    String creditFeedbackId = jo.getString("creditFeedbackId");
                    String potentialSize = jo.getString("potentialSize");
                    if (!consumeBudget(MemberActionBudget.CAT_SESAME_CLAIM)) {
                        continue;
                    }
                    jo = new JSONObject(AntMemberRpcCall.collectCreditFeedback(creditFeedbackId));
                    recordOutcome(MemberResultPolicy.classify(jo));
                    paceSleep();
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        Log.other("收芝麻粒🙇🏻‍♂️领取[" + taskTitle + "]奖励[芝麻粒*" + potentialSize + "]");
                    }
                }
            }
            
            // 回读校验：上报被受理不等于任务完成，按服务端最新完成度判定，日志只写真实结果
            if (!reported.isEmpty()) {
                paceSleep();
                JSONObject freshJo = new JSONObject(AntMemberRpcCall.CreditAccumulateStrategyRpcManager());
                recordOutcome(MemberResultPolicy.classify(freshJo));
                LinkedHashMap<String, String> freshProgress = new LinkedHashMap<>();
                boolean freshOk = false;
                if (MessageUtil.checkResultCode(TAG, freshJo) && freshJo.has("data")) {
                    JSONArray freshList = freshJo.getJSONObject("data").optJSONArray("toCompleteVOS");
                    freshOk = true;
                    if (freshList != null) {
                        for (int k = 0; k < freshList.length(); k++) {
                            JSONObject vo = freshList.getJSONObject(k);
                            String tid = vo.optString("templateId", "");
                            if (tid.isEmpty()) {
                                continue;
                            }
                            int need = vo.has("needCompleteNum") ? vo.getInt("needCompleteNum") : 1;
                            if (vo.optBoolean("finishFlag", false) || "已完成".equals(vo.optString("actionText", ""))) {
                                freshProgress.put(tid, "DONE");
                            } else {
                                freshProgress.put(tid, vo.optInt("completedNum", 0) + "/" + need);
                            }
                        }
                    }
                }
                for (Map.Entry<String, String> entry : reported.entrySet()) {
                    String tid = entry.getKey();
                    String title = entry.getValue();
                    Integer before = beforeComplete.get(tid);
                    int beforeNum = before == null ? 0 : before;
                    if (!freshOk) {
                        Log.other("芝麻信用💳[" + title + "]已上报，回读校验未执行");
                        continue;
                    }
                    String progress = freshProgress.get(tid);
                    if (progress == null) {
                        Log.other("芝麻信用💳完成任务[" + title + "]#已不在待完成列表");
                        continue;
                    }
                    if ("DONE".equals(progress)) {
                        Log.other("芝麻信用💳完成任务[" + title + "]#已标记完成");
                        continue;
                    }
                    int slash = progress.indexOf('/');
                    int nowNum = slash <= 0 ? 0 : Integer.parseInt(progress.substring(0, slash));
                    int needNum = slash <= 0 ? 1 : Integer.parseInt(progress.substring(slash + 1));
                    if (nowNum <= beforeNum) {
                        if (countdownTids.contains(tid)) {
                            // 时长类多次任务单次未落状态可能只是延迟：限轮重试，不置整天停试、不累计自动拉黑确认
                            String retryKey = "AntMember::sesameCdRetry::" + tid;
                            int tries = Status.getIntFlagToday(retryKey);
                            if (tries < 3) {
                                Status.setIntFlagToday(retryKey, tries + 1);
                                Log.other("芝麻信用💳[" + title + "]本轮剩余次数暂未推进#当前(" + progress + ")，下轮再试");
                            } else {
                                Log.other("芝麻信用💳[" + title + "]多次尝试暂未推进#仍为(" + progress + ")，今日不再重试");
                                Status.flagToday("AntMember::sesame::" + title);
                            }
                        } else {
                            Log.other("芝麻信用💳[" + title + "]上报未生效#仍为(" + progress + "天)，今日不再重试");
                            Status.flagToday("AntMember::sesame::" + title);
                            if (AutoMemberCreditSesameTaskList.getValue()) {
                                MessageUtil.MarkTaskBlackListConfirm("AntMember", "MemberCreditSesameTaskList", "芝麻粒任务", title);
                            }                        }
                    } else if (nowNum >= needNum) {
                        Log.other("芝麻信用💳完成任务[" + title + "]#(" + progress + "天)");
                    } else {
                        // 多天任务：今天只推进一份，剩下的留给次日
                        Log.other("芝麻信用💳完成任务[" + title + "]#(" + progress + "天)，剩余次日继续");
                        flagDay("AntMember::sesame::" + title);
                    }
                }
            }
            jo = new JSONObject(AntMemberRpcCall.queryCreditFeedback());
            recordOutcome(MemberResultPolicy.classify(jo));
            paceSleep();
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray creditFeedbackVOS = jo.getJSONArray("creditFeedbackVOS");
            if (creditFeedbackVOS.length() != 0) {
                if (!consumeBudget(MemberActionBudget.CAT_SESAME_CLAIM)) {
                    return;
                }
                jo = new JSONObject(AntMemberRpcCall.collectAllCreditFeedback());
                recordOutcome(MemberResultPolicy.classify(jo));
                paceSleep();
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    String resultCode = jo.optString("resultCode");
                    Log.other("收芝麻粒🙇🏻‍♂️[一键收取]" + resultCode);
                }
            }
            
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }
    
    /** 芝麻时长游戏（如「玩60秒xx」）：服务端按倒计时结束 push 完结记录判定，无需真实等满 vstTime；区别于 zhuanhua 转化任务。 */
    private static boolean isSesameDurationGameTask(JSONObject vo) {
        return vo != null
                && "COUNT_DOWN".equals(vo.optString("taskType", ""))
                && "shichang".equals(vo.optString("gameTaskType", ""));
    }

    /** 芝麻粒里的任务/转化类游戏任务：走统一游戏上报，只当日防重；仅服务端计数类推不动时交常规自动拉黑。 */
    private boolean reportSesameGameTask(String taskTitle, String taskTemplateId, String jumpUrl,
                                         JSONObject vo) {
        String hint = GameTask.buildTaskHint(taskTitle, vo);
        GameTask.GameReportOutcome outcome = GameTask.handleTargetUrlTask(
                jumpUrl, "zmxyzmlrw", taskTemplateId, taskTitle, hint,
                () -> probeSesameTaskDone(taskTemplateId), 0,
                new GameTask.BlacklistTarget("MemberCreditSesameTaskList", taskTitle));
        // 无论本次列表是否已确认完成，当日都不再对同一任务重复动作（避免每轮重刷）
        Status.flagToday("AntMember::sesame::" + taskTitle);
        return outcome == GameTask.GameReportOutcome.COMPLETED;
    }

    /** 芝麻粒任务列表探针：对应 templateId 标记已完成、或已不在 toCompleteVOS 待完成列表视为完成。 */
    private static boolean probeSesameTaskDone(String taskTemplateId) {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.CreditAccumulateStrategyRpcManager());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            if (data == null) {
                return false;
            }
            org.json.JSONArray list = data.optJSONArray("toCompleteVOS");
            if (list == null) {
                return false;
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject vo = list.optJSONObject(i);
                if (vo == null || !taskTemplateId.equals(vo.optString("templateId", ""))) {
                    continue;
                }
                return vo.optBoolean("finishFlag", false)
                        || "已完成".equals(vo.optString("actionText", ""));
            }
            return true;
        } catch (Throwable t) {
            Log.i(TAG, "probeSesameTaskDone err:" + t.getMessage());
            return false;
        }
    }

    /** 从芝麻粒任务对象里提取跳转链接或 appId（供统一游戏上报解析游戏 appId）。 */
    private static String extractSesameJumpUrl(JSONObject vo) {
        if (vo == null) {
            return "";
        }
        for (String key : new String[]{"targetUrl", "jumpUrl", "url", "actionUrl", "linkUrl", "schemeUrl"}) {
            String u = vo.optString(key, "");
            if (!u.isEmpty() && GameTask.extractGameAppId(u) != null) {
                return u;
            }
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("appId(?:%3D|=|\"\\s*:\\s*\")(\\d{12,})").matcher(vo.toString());
        if (m.find()) {
            return "alipays://platformapi/startapp?appId=" + m.group(1);
        }
        return "";
    }

    /**
     * 芝麻粒任务上报：joinActivity → taskFeedback → pushActivity 须依次全部发送；
     * join 因"存在进行中的记录"被拒时，刷新列表取本任务那条记录继续推完。
     * <p>返回是否走到 push；未发送 push 的不计失败，也不登记回读。
     *
     * @param recordId 任务列表已给出的进行中记录，为空时才发 join
     */
    private boolean reportSesameTask(String taskTitle, String taskTemplateId, String recordId) {
        try {
            if (StringUtil.isEmpty(recordId)) {
                JSONObject joinJo = new JSONObject(AntMemberRpcCall.joinSesameTask(taskTemplateId));
                recordOutcome(MemberResultPolicy.classify(joinJo));
                paceSleep();
                if (MessageUtil.checkResultCode(TAG, joinJo)) {
                    JSONObject joinData = joinJo.optJSONObject("data");
                    recordId = joinData == null ? "" : joinData.optString("recordId", "");
                } else {
                    // 全局只允许一条进行中记录：刷新列表取本任务那条，取不到再回落到最近操作记录
                    if ("PROMISE_HAS_PROCESSING_TEMPLATE".equals(joinJo.optString("resultCode"))) {
                        JSONObject fresh = new JSONObject(AntMemberRpcCall.queryAvailableSesameTask());
                        recordOutcome(MemberResultPolicy.classify(fresh));
                        paceSleep();
                        if (MessageUtil.checkResultCode(TAG, fresh) && fresh.optJSONObject("data") != null) {
                            recordId = activeSesameRecordId(fresh.optJSONObject("data"), taskTemplateId);
                            if (recordId == null) {
                                return false;
                            }
                        }
                    }
                    if (StringUtil.isEmpty(recordId)) {
                        recordId = lastOperateRecordId(taskTemplateId);
                    }
                    if (!StringUtil.isEmpty(recordId)) {
                        Log.other("芝麻信用💳[" + taskTitle + "]沿用进行中的记录");
                    }
                }
            }
            if (StringUtil.isEmpty(recordId)) {
                Log.other("芝麻信用💳上报[" + taskTitle + "]无可用记录#未发送反馈与push，不计失败");
                return false;
            }
            
            JSONObject feedbackJo = new JSONObject(AntMemberRpcCall.feedBackSesameTaskNew(taskTemplateId));
            recordOutcome(MemberResultPolicy.classify(feedbackJo));
            paceSleep();
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("MemberCreditSesameTaskList", taskTitle, feedbackJo);
            if (!MessageUtil.checkResultCode(TAG, feedbackJo)) {
                Log.other("芝麻信用💳上报[" + taskTitle + "]未受理#未发送push");
                return false;
            }
            
            JSONObject pushJo = new JSONObject(AntMemberRpcCall.finishSesameTask(recordId, ""));
            recordOutcome(MemberResultPolicy.classify(pushJo));
            paceSleep();
            if ("ILLEGAL_ARGUMENT".equals(pushJo.optString("resultCode"))) {
                if (GameTask.isGameTaskTitle(taskTitle) || GameTask.isGenericGameHubTitle(taskTitle)) {
                    Status.flagToday("AntMember::sesame::" + taskTitle);
                    return false;
                }
                // 真实跳转类任务不可能自动完成，服务端固定拒 push：一次即永久拉黑，该错误不再打印
                if (AutoMemberCreditSesameTaskList.getValue()) {
                    MessageUtil.MarkTaskBlackListPermanent("AntMember", "MemberCreditSesameTaskList", "芝麻粒任务", taskTitle);
                    Log.other("芝麻信用💳[" + taskTitle + "]#真实跳转类，无法自动完成，已加入永久黑名单");
                } else {
                    Log.other("芝麻信用💳[" + taskTitle + "]#真实跳转类，无法自动完成");
                }
                return false;
            }
            if (!MessageUtil.checkResultCode(TAG, pushJo)) {
                Log.other("芝麻信用💳[" + taskTitle + "]push被拒#不影响完成判定");
            }
            return true;
            
        } catch (Throwable t) {
            Log.err(TAG, "reportSesameTask err:", t);
        }
        return false;
    }
    
    /**
     * 取回「最近一次操作任务」的 recordId：仅当它就是本任务且仍在进行中（finishFlag=false）时返回，否则 null。
     * <p>用途见 {@link #reportSesameTask}：join 被「存在进行中的生活记录」拒绝时，必须用原记录的 recordId 才能推完它。
     */
    private String lastOperateRecordId(String taskTemplateId) {
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.queryLastOperateTask());
            recordOutcome(MemberResultPolicy.classify(jo));
            paceSleep();
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return null;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject vo = data == null ? null : data.optJSONObject("lastOperateTaskVO");
            if (vo == null || !taskTemplateId.equals(vo.optString("templateId", ""))) {
                return null;
            }
            if (vo.optBoolean("finishFlag", false)) {
                return null;
            }
            String recordId = vo.optString("recordId", "");
            return StringUtil.isEmpty(recordId) ? null : recordId;
        } catch (Throwable t) {
            Log.err(TAG, "lastOperateRecordId err:", t);
        }
        return null;
    }
    
    /**
     * 从任务列表取本任务进行中的记录：recordId 须为字符串且仍在进行中，同一任务出现多条不一致记录时返回 null。
     *
     * @return 进行中的 recordId；空串表示列表无本任务记录，null 表示列表数据可疑
     */
    private String activeSesameRecordId(JSONObject data, String taskTemplateId) {
        JSONObject daily = data.optJSONObject("dailyTaskListVO");
        JSONArray[] lists = {data.optJSONArray("toCompleteVOS"),
                daily == null ? null : daily.optJSONArray("waitCompleteTaskVOS"),
                daily == null ? null : daily.optJSONArray("waitJoinTaskVOS")};
        String recordId = "";
        for (JSONArray list : lists) {
            for (int i = 0; list != null && i < list.length(); i++) {
                JSONObject task = list.optJSONObject(i);
                if (task == null || !taskTemplateId.equals(task.optString("templateId", ""))) {
                    continue;
                }
                Object value = task.opt("recordId");
                if (value == null || JSONObject.NULL.equals(value) || "".equals(value)) {
                    continue;
                }
                boolean valid = value instanceof String && !((String) value).trim().isEmpty()
                        && Boolean.FALSE.equals(task.opt("finishFlag"))
                        && task.optInt("completedNum", 0) < task.optInt("needCompleteNum", 1)
                        && (recordId.isEmpty() || recordId.equals(value));
                if (!valid) {
                    Log.other("芝麻信用💳记录校验未通过#[" + taskTemplateId + "]跳过");
                    return null;
                }
                recordId = (String) value;
            }
        }
        return recordId;
    }
    
    private void CheckInTaskRpcManager() {
        if (hasFlag("AntMember::zmlCheckIn")) {
            return;
        }
        if (!consumeBudget(MemberActionBudget.CAT_SESAME_SIGN)) {
            flagDay("AntMember::zmlCheckIn");
            return;
        }
        // 默认失败：查询异常/失败/未知都不写当日标记，留给下一轮重试（否则当天不再重试 → 漏领）
        boolean claimFailed = true;
        try {
            
            String checkInRes = AntMemberRpcCall.alchemyQueryCheckIn("zml");
            JSONObject checkInJo = parseQuiet(checkInRes);
            MemberResultPolicy.Outcome queryOutcome = MemberResultPolicy.classify(checkInJo);
            recordOutcome(queryOutcome);
            paceSleep();
            if (!MemberResultPolicy.isSuccessLike(queryOutcome)) {
                Log.i(TAG, "芝麻粒签到状态查询未成功: " + queryOutcome);
            } else {
                JSONObject data = checkInJo.optJSONObject("data");
                if (data != null) {
                    JSONObject currentDay = data.optJSONObject("currentDateCheckInTaskVO");
                    if (currentDay == null) {
                        claimFailed = false; // 无需签到
                    } else {
                        String status = currentDay.optString("status");
                        String checkInDate = currentDay.optString("checkInDate");
                        if ("CAN_COMPLETE".equals(status) && !checkInDate.isEmpty()) {
                            String completeRes = AntMemberRpcCall.zmCheckInCompleteTask(checkInDate, "zml");
                            JSONObject completeJo = parseQuiet(completeRes);
                            MemberResultPolicy.Outcome completeOutcome = MemberResultPolicy.classify(completeJo);
                            recordOutcome(completeOutcome);
                            paceSleep();
                            if (MemberResultPolicy.isSuccessLike(completeOutcome)) {
                                claimFailed = false;
                                JSONObject prize = completeJo.optJSONObject("data");
                                int num = 0;
                                if (prize != null) {
                                    num = prize.optInt("zmlNum", prize.optJSONObject("prize") != null ? prize.optJSONObject("prize").optInt("num", 0) : 0);
                                }
                                Log.other("收芝麻粒🙇🏻‍♂️领取[每日签到成功]#获得" + num + "粒");
                            }
                            else {
                                Log.error(".doSesameAlchemy#" + "签到失败:" + completeRes);
                            }
                        } else if (!"CAN_COMPLETE".equals(status)) {
                            claimFailed = false; // 已签到/已完成，无需领取
                        }
                    }
                }
            }
            if (claimFailed) {
                Log.other("收芝麻粒🙇🏻‍♂️签到领取失败#本轮不置今日标记，稍后重试");
            }
            else {
                flagDay("AntMember::zmlCheckIn");
            }
        }
        catch (Throwable t) {
            Log.printStackTrace(TAG + ".doSesameZmlCheckIn", t);
        }
    }
    
    // 我的快递任务
    private void RecommendTask() {
        try {
            // 调用 AntMemberRpcCall.queryRecommendTask() 获取 JSON 数据
            String response = AntMemberRpcCall.queryRecommendTask();
            JSONObject jsonResponse = parseQuiet(response);
            if (jsonResponse == null) {
                return;
            }
            // 获取 taskDetailList 数组
            JSONArray taskDetailList = jsonResponse.optJSONArray("taskDetailList");
            if (taskDetailList == null) {
                return;
            }
            // 遍历 taskDetailList
            for (int i = 0; i < taskDetailList.length(); i++) {
                JSONObject taskDetail = taskDetailList.optJSONObject(i);
                if (taskDetail == null) {
                    continue;
                }
                // 检查 "canAccess" 的值是否为 true
                boolean canAccess = taskDetail.optBoolean("canAccess", false);
                if (!canAccess) {
                    // 如果 "canAccess" 不为 true，跳过
                    continue;
                }
                // 获取 taskMaterial 对象（可能缺失：先判空再取 taskCode，避免 NPE 中断整轮）
                JSONObject taskMaterial = taskDetail.optJSONObject("taskMaterial");
                if (taskMaterial == null) {
                    continue;
                }
                // 获取 taskBaseInfo 对象
                JSONObject taskBaseInfo = taskDetail.optJSONObject("taskBaseInfo");
                // 获取 taskCode
                String taskCode = taskMaterial.optString("taskCode", "");
                // 根据 taskCode 执行不同的操作
                if ("WELFARE_PLUS_ANT_FOREST".equals(taskCode) || "WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                    // 福利加任务每日只做一次：服务端在完成后仍把该条目留在列表里（状态不翻），
                    // 不做标记会每轮重复调用触发与领奖接口
                    String welfareFlag = "AntMember::welfarePlus::" + taskCode;
                    if (hasFlag(welfareFlag)) {
                        continue;
                    }
                    // 只有成功后写当日标记：失败留到下一轮，避免整天丢弃
                    boolean welfareOk = false;
                    if (!consumeBudget(MemberActionBudget.CAT_EXPRESS_TASK)) {
                        break;
                    }
                    if ("WELFARE_PLUS_ANT_FOREST".equals(taskCode)) {
                        String forestTaskResponse = AntMemberRpcCall.forestTask();
                        recordOutcome(MemberResultPolicy.classify(parseQuiet(forestTaskResponse)));
                        paceSleep();
                        String forestreceiveTaskAward = AntMemberRpcCall.forestreceiveTaskAward();
                        recordOutcome(MemberResultPolicy.classify(parseQuiet(forestreceiveTaskAward)));
                        welfareOk = MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(
                                parseQuiet(forestreceiveTaskAward != null ? forestreceiveTaskAward : forestTaskResponse)));
                    }
                    else if ("WELFARE_PLUS_ANT_OCEAN".equals(taskCode)) {
                        String oceanTaskResponse = AntMemberRpcCall.oceanTask();
                        recordOutcome(MemberResultPolicy.classify(parseQuiet(oceanTaskResponse)));
                        paceSleep();
                        String oceanreceiveTaskAward = AntMemberRpcCall.oceanreceiveTaskAward();
                        recordOutcome(MemberResultPolicy.classify(parseQuiet(oceanreceiveTaskAward)));
                        welfareOk = MemberResultPolicy.isSuccessLike(MemberResultPolicy.classify(
                                parseQuiet(oceanreceiveTaskAward != null ? oceanreceiveTaskAward : oceanTaskResponse)));
                    }
                    if (welfareOk) {
                        flagDay(welfareFlag);
                        if (taskBaseInfo != null) {
                            String appletName = taskBaseInfo.optString("appletName", "Unknown Applet");
                            Log.other("我的快递💌完成[" + appletName + "]");
                        }
                    } else {
                        Log.i(TAG, "我的快递福利任务未成功，下一轮重试: " + taskCode);
                    }
                }
                if (!taskMaterial.has("taskId")) {
                    // 不包含 taskId，跳过
                    continue;
                }
                // 获取 taskId
                String taskId = taskMaterial.optString("taskId", "");
                if (taskId.isEmpty()) {
                    continue;
                }
                if (!GUARD.claim("expressRecommend", taskId)) {
                    continue;
                }
                if (!GUARD.tryRequest("expressRecommend", taskId)) {
                    continue;
                }
                if (!consumeBudget(MemberActionBudget.CAT_EXPRESS_TASK)) {
                    break;
                }
                // 调用 trigger 方法
                JSONObject triggerResult = parseQuiet(AntMemberRpcCall.trigger(taskId));
                recordOutcome(MemberResultPolicy.classify(triggerResult));
                paceSleep();
                // 检查 success 字段（缺字段不抛异常）
                if (triggerResult != null && triggerResult.optBoolean("success", false)) {
                    // 从 triggerResponse 中获取 prizeSendInfo 数组
                    JSONArray prizeSendInfo = triggerResult.optJSONArray("prizeSendInfo");
                    if (prizeSendInfo != null && prizeSendInfo.length() > 0) {
                        JSONObject prizeInfo = prizeSendInfo.optJSONObject(0);
                        JSONObject extInfo = prizeInfo == null ? null : prizeInfo.optJSONObject("extInfo");
                        // 获取 promoCampName
                        String promoCampName = extInfo == null ? "Unknown Promo Campaign"
                                : extInfo.optString("promoCampName", "Unknown Promo Campaign");
                        // 输出日志信息
                        Log.other("我的快递💌完成[" + promoCampName + "]");
                    }
                }
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "RecommendTask err:", th);
        }
    }
    
    private void OrdinaryTask() {
        try {
            // 调用 AntMemberRpcCall.queryOrdinaryTask() 获取 JSON 数据
            JSONObject jsonResponse = parseQuiet(AntMemberRpcCall.queryOrdinaryTask());
            if (jsonResponse == null) {
                return;
            }
            // 检查是否请求成功
            if (jsonResponse.optBoolean("success", false)) {
                // 获取任务详细列表
                JSONArray taskDetailList = jsonResponse.optJSONArray("taskDetailList");
                if (taskDetailList == null) {
                    return;
                }
                // 遍历任务详细列表
                for (int i = 0; i < taskDetailList.length(); i++) {
                    // 获取当前任务对象
                    JSONObject task = taskDetailList.optJSONObject(i);
                    if (task == null) {
                        continue;
                    }
                    // 提取任务 ID、处理状态和触发类型
                    String taskId = task.optString("taskId");
                    String taskProcessStatus = task.optString("taskProcessStatus");
                    String sendCampTriggerType = task.optString("sendCampTriggerType");
                    // 检查任务状态和触发类型，执行触发操作
                    if (!"RECEIVE_SUCCESS".equals(taskProcessStatus) && !"EVENT_TRIGGER".equals(sendCampTriggerType)) {
                        if (!GUARD.claim("expressOrdinary", taskId)) {
                            continue;
                        }
                        if (!GUARD.tryRequest("expressOrdinary", taskId)) {
                            continue;
                        }
                        if (!consumeBudget(MemberActionBudget.CAT_EXPRESS_TASK)) {
                            break;
                        }
                        // 调用 signuptrigger 方法
                        AntMemberRpcCall.signuptrigger(taskId);
                        // 调用 sendtrigger 方法
                        JSONObject sendTriggerJson = parseQuiet(AntMemberRpcCall.sendtrigger(taskId));
                        recordOutcome(MemberResultPolicy.classify(sendTriggerJson));
                        // 判断任务是否成功（缺字段不抛异常）
                        if (sendTriggerJson != null && sendTriggerJson.optBoolean("success", false)) {
                            // 从 sendtriggerResponse 中获取 prizeSendInfo 数组
                            JSONArray prizeSendInfo = sendTriggerJson.optJSONArray("prizeSendInfo");
                            if (prizeSendInfo != null && prizeSendInfo.length() > 0) {
                                JSONObject prizeInfo = prizeSendInfo.optJSONObject(0);
                                String prizeName = prizeInfo == null ? "" : prizeInfo.optString("prizeName", "");
                                Log.other("我的快递💌完成[" + prizeName + "]");
                            }
                        }
                        else {
                            Log.i(TAG, "sendtrigger failed for taskId: " + taskId);
                        }
                        paceSleep();
                    }
                }
            }
        }
        catch (Throwable th) {
            Log.err(TAG, "OrdinaryTask err:", th);
        }
    }

    // ===== Sesame-F 融合补回（GR 能力，byff 未包含） =====

    public SelectModelField getMemberPointExchangeExtraList() {
        return memberPointExchangeExtraList;
    }

    // ===== Sesame-F 融合补回（GR 能力，byff 未包含） =====

    public BooleanModelField getMemberPointExchangeSecKill() {
        return memberPointExchangeSecKill;
    }

    // ===== Sesame-F 融合补回（GR 能力，byff 未包含） =====

    public StringModelField getMemberPointExchangeSecKillTimes() {
        return memberPointExchangeSecKillTimes;
    }

    public StringModelField getMemberPointExchangeStockRefresh() {
        return memberPointExchangeStockRefresh;
    }

    public BooleanModelField getMemberSecKillAtTen() {
        return memberSecKillAtTen;
    }

    public BooleanModelField getMemberSecKillAtTwenty() {
        return memberSecKillAtTwenty;
    }

    public BooleanModelField getMemberSecKillBurstYield() {
        return memberSecKillBurstYield;
    }

    public BooleanModelField getMemberSecKillSuccessNotify() {
        return memberSecKillSuccessNotify;
    }

    /** 权益列表：勾选顺序即整点秒杀顺序 */
    public SelectModelField getMemberPointExchangeBenefitList() {
        return memberPointExchangeBenefitList;
    }

    /** 许愿链路统一走会员闸门：节拍、轮内同 key 上限、每日预算与结果分级（102/终态由中央策略判定）。 */
    private static String wishCampRpc(String key, java.util.function.Supplier<String> rpc) {
        if (PACER.isStopped() || !GUARD.tryRequest("wishCamp", key, 24)
                || !consumeBudget(MemberActionBudget.CAT_MEMBER_WISH)) {
            Log.i(TAG, "积分许愿：请求被闸门拦下[" + key + "]，本轮结束");
            return "";
        }
        String resp;
        try {
            resp = rpc.get();
        } catch (Throwable t) {
            recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
            paceSleep();
            Log.err(TAG, "wishCampRpc err[" + key + "]:", t);
            return "";
        }
        try {
            recordOutcome(MemberResultPolicy.classify(new JSONObject(resp)));
        } catch (Throwable t) {
            recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
        }
        paceSleep();
        return resp;
    }

    /**
     * 支付宝会员 · 积分许愿（wishCamp）。
     * 抓包链路：batchDecide → playId；wishCampConsult → remainWishCount / wishPointCost / mainOrderId；
     * 每次 wishCampWishMake 扣 30 积分、remainWishCount -1；每天 7 次（7→0）。
     *
     * <p>★ 该活动<b>不是所有账号都有</b>：没活动的账号 batchDecide 返回里没有 playId
     * （或直接无 resultData）。这种情况按「今日无此活动」记 done 静默跳过，<b>不能</b>当作失败
     * 反复重试，也不能因此打日志吓人。
     */
    private void runWishCamp() {
        try {
            if (Status.hasFlagToday("wishCamp::done")) {
                return;
            }
            String playId;
            String decideResp = wishCampRpc("batchDecide", AntMemberRpcCall::wishCampBatchDecide);
            if (decideResp == null || decideResp.isEmpty()) {
                // 无响应/超时属暂时故障，不能记 done，否则当天再不重试
                Log.i(TAG, "积分许愿：batchDecide 无响应（网络/超时），本轮跳过，下一轮再试");
                return;
            }
            {
                JSONObject decideJo = new JSONObject(decideResp);
                JSONObject rd = decideJo.optJSONObject("resultData");
                playId = rd == null ? "" : rd.optString("playId", "");
            }
            if (playId == null || playId.isEmpty()) {
                // 该账号没有积分许愿活动：记 done，当天不再探
                Log.i(TAG, "积分许愿：当前账号无此活动（batchDecide 没拿到 playId），跳过");
                Status.flagToday("wishCamp::done");
                return;
            }
            boolean finished = false;
            for (int i = 0; i < 8; i++) {
                String consultResp = wishCampRpc("consult", () -> AntMemberRpcCall.wishCampConsult(playId));
                if (consultResp == null || consultResp.isEmpty()) {
                    Log.i(TAG, "积分许愿：consult 无响应（网络/超时），本轮结束，下一轮再试");
                    break;
                }
                JSONObject consultJo = new JSONObject(consultResp);
                JSONObject rd = consultJo.optJSONObject("resultData");
                if (rd == null) {
                    Log.i(TAG, "积分许愿：consult 无 resultData，结束");
                    break;
                }
                int remain = rd.optInt("remainWishCount", 0);
                JSONObject benefit = rd.optJSONObject("currentBenefitModel");
                int costPoint = benefit == null ? 30 : benefit.optInt("wishPointCost", 30);
                String mainOrderId = rd.optString("mainOrderId", "");
                String benefitName = benefit == null ? "" : benefit.optString("benefitName", "");
                if (remain <= 0) {
                    Log.i(TAG, "积分许愿：今日次数已用完（remainWishCount=0）");
                    finished = true;
                    break;
                }
                if (mainOrderId.isEmpty()) {
                    Log.i(TAG, "积分许愿：没有 mainOrderId，跳过");
                    break;
                }
                String makeResp = wishCampRpc("wishMake", () -> AntMemberRpcCall.wishCampMake(playId, mainOrderId, costPoint));
                if (makeResp == null || makeResp.isEmpty()) {
                    Log.i(TAG, "积分许愿：wishCampWishMake 无响应（网络/超时），本轮结束，下一轮再试");
                    break;
                }
                JSONObject makeJo = new JSONObject(makeResp);
                JSONObject mrd = makeJo.optJSONObject("resultData");
                boolean ok = "SUCCESS".equals(makeJo.optString("resultCode"));
                if (ok && mrd != null) {
                    int cur = mrd.optInt("currentWishCount", -1);
                    int rm = mrd.optInt("remainWishCount", -1);
                    Log.i(TAG, "积分许愿✅第" + (i + 1) + "次（扣" + costPoint + "积分，当前许愿数 " + cur + "，目标 " + benefitName + "）");
                    if (rm == 0) {
                        finished = true;
                    }
                } else {
                    String desc = makeJo.optString("resultDesc", "");
                    Log.i(TAG, "积分许愿❌ " + desc);
                    break;
                }
                int interval = wishCampInterval == null ? 3000 : wishCampInterval.getValue();
                if (interval < 2000) {
                    interval = 2000;
                }
                TimeUtil.sleep(RandomUtil.nextInt(interval, interval + 1500));
            }
            if (finished) {
                Status.flagToday("wishCamp::done");
            } else {
                Log.i(TAG, "积分许愿：本轮未确认做完（可能有失败/超时），下一轮会继续尝试");
            }
        } catch (Throwable th) {
            Log.err(TAG, "runWishCamp err:", th);
        }
    }
}
