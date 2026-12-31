package io.github.daqinshihuang.sesame.model.task.antDodo;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.daqinshihuang.sesame.data.ConfigV2;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.data.task.TaskAttemptPolicy;
import io.github.daqinshihuang.sesame.data.task.TaskAward;
import io.github.daqinshihuang.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.daqinshihuang.sesame.entity.AlipayAntDodoTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayAntDodoTaskList;
import io.github.daqinshihuang.sesame.entity.AlipayUser;
import io.github.daqinshihuang.sesame.entity.CustomOption;
import io.github.daqinshihuang.sesame.model.base.TaskCommon;
import io.github.daqinshihuang.sesame.model.base.TaskAlternative;
import io.github.daqinshihuang.sesame.model.task.TaskRewardPolicy;
import io.github.daqinshihuang.sesame.model.task.antFarm.AntFarm.TaskStatus;
import io.github.daqinshihuang.sesame.model.task.antGame.GameTask;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestV2;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.AntDodoTaskListMap;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class AntDodo extends ModelTask {
    private static final String TAG = AntDodo.class.getSimpleName();
    /** 单轮首页快照：dodoInfo/抽卡/刮卡/赠卡/结束日期共用一份，写操作后 invalidate */
    private final DodoHomeCache homeCache = new DodoHomeCache();
    /** 上次成功解析到的图鉴结束时间（内存 + 按 uid 落盘），接口失败时沿用 */
    private long lastKnownEndDateTime;
    private String lastKnownEndDateUid = "";

    /** 解析 RPC 响应：闸门拒绝返回 null 时直接得到 null（调用方须判空后跳过该项动作）。 */
    private static JSONObject parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            Log.i(TAG, "物种响应解析失败: " + t.getMessage());
            return null;
        }
    }

    /** 单轮首页快照（唯一直调 homePage 的地方）；加载或解析失败返回 null，由调用方决定跳过 */
    private JSONObject home() {
        String raw = homeCache.get(AntDodoRpcCall::homePage, System.currentTimeMillis());
        if (raw == null) {
            return null;
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            Log.err(TAG, "homePage parse err:", t);
            return null;
        }
    }

    private static java.io.File endDateFile(String safeUid) {
        return new java.io.File(FileUtil.MAIN_DIRECTORY_FILE, "dodo_enddate_" + safeUid + ".txt");
    }

    /** 当日赠卡预算：按账号缓存，文件按 uid 独立存放，key 含北京时间业务日 */
    private String giftBudgetUid;
    private DodoGiftBudget giftBudget;

    private DodoGiftBudget giftBudget() {
        String uid = UserIdMap.getCurrentUid();
        final String safeUid = (uid == null || uid.isEmpty()) ? "default" : uid;
        if (giftBudget != null && safeUid.equals(giftBudgetUid)) {
            return giftBudget;
        }
        final java.io.File file = new java.io.File(FileUtil.MAIN_DIRECTORY_FILE,
                "dodo_gift_budget_" + safeUid + ".json");
        DodoGiftBudget.Store store = new DodoGiftBudget.Store() {
            @Override
            public String read() {
                return FileUtil.readFromFile(file);
            }

            @Override
            public void write(String content) {
                if (!FileUtil.write2File(content, file)) {
                    Log.record("神奇物种⚠️礼包预算缓存写入失败，本轮按剩余额度继续");
                }
            }
        };
        giftBudgetUid = safeUid;
        giftBudget = new DodoGiftBudget(store, safeUid, System.currentTimeMillis());
        return giftBudget;
    }

    @Override
    public String getName() {
        return "物种";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.SPECIES;
    }

    private BooleanModelField dodoTaskList;
    private BooleanModelField AutoAntDodoTaskList;
    private SelectModelField AntDodoTaskList;
    private BooleanModelField useProp;
    private BooleanModelField useUniversalCardBookCollectedhasCollected;
    private SelectModelField usePropList;
    private ChoiceModelField useCollectTimingType;
    private ChoiceModelField useUniversalCardBookStatusType;
    private ChoiceModelField useUniversalCardBookCollectedStatusType;
    private ChoiceModelField useUniversalCardMedalGenerationStatusType;
    private ChoiceModelField useUniversalCardFantasticLevelType;
    private BooleanModelField scratchCard;
    private BooleanModelField bookMedal;
    private SelectModelField bookMedalOptions;
    private ChoiceModelField collectToFriendType;
    private SelectModelField collectToFriendList;
    private BooleanModelField giftToFriend;
    private ChoiceModelField giftToFriendBookStatusType;
    private ChoiceModelField giftToFriendBookCollectedStatusType;
    private ChoiceModelField giftToFriendMedalGenerationStatusType;
    private ChoiceModelField giftToFriendFantasticLevelType;
    private SelectModelField giftToFriendList;
    private BooleanModelField comboRevealEnergy;

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(dodoTaskList = new BooleanModelField("dodoTaskList", "物种任务", false));
        modelFields.addField(AutoAntDodoTaskList = new BooleanModelField("AutoAntDodoTaskList", "物种任务 | 自动黑名单", true).setDependsOn("dodoTaskList"));
        modelFields.addField(AntDodoTaskList = new SelectModelField("AntDodoTaskList", "物种任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntDodoTaskList::getList).setDependsOn("AutoAntDodoTaskList"));
        modelFields.addField(useProp = new BooleanModelField("useProp", "使用道具 | 开启", false));
        modelFields.addField(usePropList = new SelectModelField("usePropList", "使用道具 | 道具列表", new LinkedHashSet<>(), CustomOption::getAntDodoPropList).setDependsOn("useProp"));
        modelFields.addField(useCollectTimingType = new ChoiceModelField("useCollectTimingType", "抽卡道具 | 使用时机", TimingType.EVERY_DAY, TimingType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookStatusType = new ChoiceModelField("useUniversalCardBookStatusType", "万能卡片 | 图鉴状态类型", BookStatusType.END, BookStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookCollectedStatusType = new ChoiceModelField("useUniversalCardBookCollectedStatusType", "万能卡片 | 图鉴收集状态", BookCollectedStatusType.ALL, BookCollectedStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookCollectedhasCollected = new BooleanModelField("useUniversalCardBookCollectedhasCollected", "万能卡片 | 优先兑换未获得状态卡片", false).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardMedalGenerationStatusType = new ChoiceModelField("useUniversalCardMedalGenerationStatusType", "万能卡片 | 勋章合成状态", MedalGenerationStatusType.ALL, MedalGenerationStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardFantasticLevelType = new ChoiceModelField("useUniversalCardFantasticLevelType", "万能卡片 | 最低等级", FantasticLevelType.MAGIC, FantasticLevelType.nickNames).setDependsOn("useProp"));
        modelFields.addField(scratchCard = new BooleanModelField("scratchCard", "自动刮卡 | 开启", false));
        modelFields.addField(bookMedal = new BooleanModelField("bookMedal", "图鉴勋章 | 开启", false));
        modelFields.addField(bookMedalOptions = new SelectModelField("bookMedalOptions", "图鉴勋章 | 选项", new LinkedHashSet<>(), CustomOption::getAntDodoBookMedalOptions).setDependsOn("bookMedal"));
        modelFields.addField(collectToFriendType = new ChoiceModelField("collectToFriendType", "帮抽卡片 | 动作", CollectToFriendType.NONE, CollectToFriendType.nickNames));
        modelFields.addField(collectToFriendList = new SelectModelField("collectToFriendList", "帮抽卡片 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("collectToFriendType"));
        modelFields.addField(giftToFriend = new BooleanModelField("giftToFriend", "赠送卡片 | 开启", false));
        modelFields.addField(giftToFriendBookStatusType = new ChoiceModelField("giftToFriendBookStatusType", "赠送卡片 | " + "图鉴状态类型", BookStatusType.ALL, BookStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendBookCollectedStatusType = new ChoiceModelField("giftToFriendBookCollectedStatusType", "赠送卡片 | 图鉴收集状态", BookCollectedStatusType.ALL, BookCollectedStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendMedalGenerationStatusType = new ChoiceModelField("giftToFriendMedalGenerationStatusType", "赠送卡片 | 勋章合成状态", MedalGenerationStatusType.ALL, MedalGenerationStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendFantasticLevelType = new ChoiceModelField("giftToFriendFantasticLevelType", "赠送卡片 | 最低等级", FantasticLevelType.COMMON, FantasticLevelType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendList = new SelectModelField("giftToFriendList", "赠送卡片 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList, "会赠送所有满足条件的卡片给已选择的好友").setDependsOn("giftToFriend"));
        modelFields.addField(comboRevealEnergy = new BooleanModelField("comboRevealEnergy", "开奖能量 | 开启", false));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️神奇物种:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    /**
     * 神奇物种信息记录(信息记录): 当前图鉴/抽卡余量/收集成就/勋章等级, 读不到的字段以空格占位, 随物种模块执行
     *
     * @return false 表示宿主会话不可用（接口返回空应答），此时后续接口也必然失败，调用方应整模块跳过
     */
    private boolean dodoInfo() {
        String bookName = "";
        String endDate = "";
        Integer totalCount = null;
        Integer magicCount = null;
        Integer rareCount = null;
        Integer commonCount = null;
        Integer leftFreeQuota = null;
        Integer collectedCount = null;
        Integer allMedalCount = null;
        Integer bookMedalCount = null;
        String medalName = "";
        Integer expPoint = null;
        Integer totalExp = null;
        try {
            String homeRes = homeCache.get(AntDodoRpcCall::homePage, System.currentTimeMillis());
            // 宿主会话不可用（未授权/换 token 失败）时接口返回空串：
            // 继续逐个调用只会刷一串 err，这里直接判定整模块本轮跳过
            if (homeRes == null || homeRes.trim().isEmpty()) {
                return false;
            }
            JSONObject jo = new JSONObject(homeRes);
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.getJSONObject("data");
                JSONObject animalBook = data.optJSONObject("animalBook");
                if (animalBook != null) {
                    bookName = animalBook.optString("name", "");
                    endDate = animalBook.optString("endDate", "");
                    if (animalBook.has("totalCount")) {
                        totalCount = animalBook.optInt("totalCount");
                    }
                    if (animalBook.has("magicCount")) {
                        magicCount = animalBook.optInt("magicCount");
                    }
                    if (animalBook.has("rareCount")) {
                        rareCount = animalBook.optInt("rareCount");
                    }
                    if (animalBook.has("commonCount")) {
                        commonCount = animalBook.optInt("commonCount");
                    }
                }
                JSONArray limitList = data.optJSONArray("limit");
                if (limitList != null) {
                    for (int i = 0; i < limitList.length(); i++) {
                        JSONObject limit = limitList.optJSONObject(i);
                        if (limit != null && "DAILY_COLLECT".equals(limit.optString("actionCode"))) {
                            if (limit.has("leftFreeQuota")) {
                                leftFreeQuota = limit.optInt("leftFreeQuota");
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            // 主页应答都解析不了，说明会话/网关已经不可用，后面的接口不必再打
            Log.error(TAG, "dodoInfo homePage err:");
            Log.printStackTrace(TAG, t);
            return false;
        }
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryMyAchievement());
            if (jo != null && MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.getJSONObject("data");
                if (data.has("collectedDisAnimalCount")) {
                    collectedCount = data.optInt("collectedDisAnimalCount");
                }
                if (data.has("allMedalCount")) {
                    allMedalCount = data.optInt("allMedalCount");
                }
                if (data.has("bookMedalCount")) {
                    bookMedalCount = data.optInt("bookMedalCount");
                }
            }
        } catch (Throwable t) {
            Log.error(TAG, "dodoInfo queryMyAchievement err:");
            Log.printStackTrace(TAG, t);
        }
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryMedalAndConfig());
            if (jo != null && MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.getJSONObject("data");
                JSONObject medal = data.optJSONObject("medal");
                if (medal != null) {
                    medalName = medal.optString("name", "");
                    if (medal.has("expPoint")) {
                        expPoint = medal.optInt("expPoint");
                    }
                }
                if (data.has("totalExp")) {
                    totalExp = data.optInt("totalExp");
                }
            }
        } catch (Throwable t) {
            Log.error(TAG, "dodoInfo queryMedalAndConfig err:");
            Log.printStackTrace(TAG, t);
        }
        // 当前图鉴收集进度: queryBookList data.bookForUserList[]取bookStatus=DOING(缺省第一个)的collectProgress(格式"9/10")
        String collectProgress = "";
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryBookList());
            // 服务端偶发SYSTEM_ERROR(retryable)属临时故障，本轮静默跳过
            if (jo != null && !isTransientSystemError(jo) && MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.optJSONObject("data");
                JSONArray bookList = data == null ? null : data.optJSONArray("bookForUserList");
                if (bookList != null) {
                    JSONObject target = null;
                    for (int i = 0; i < bookList.length(); i++) {
                        JSONObject book = bookList.optJSONObject(i);
                        if (book != null && "DOING".equals(book.optString("bookStatus"))) {
                            target = book;
                            break;
                        }
                    }
                    if (target == null) {
                        target = bookList.optJSONObject(0);
                    }
                    if (target != null) {
                        collectProgress = target.optString("collectProgress", "");
                    }
                }
            }
        } catch (Throwable t) {
            Log.error(TAG, "dodoInfo queryBookList err:");
            Log.printStackTrace(TAG, t);
        }
        // 当前图鉴卡片持有总张数(含重复): 每日只统计一次并写入status缓存, 当日后续轮次直接复用, 减少图鉴全量翻页请求
        String cardTotalCacheKey = "dodoInfo::cardTotalNum::" + Log.getFormatDate();
        Integer cardTotalNum = null;
        if (Status.hasFlagToday(cardTotalCacheKey)) {
            cardTotalNum = Status.getCountToday(cardTotalCacheKey);
        } else {
            try {
                int sum = 0;
                int pageStart = 0;
                boolean hasMore = false;
                boolean scanFailed = false;
                int page = 0;
                do {
                    if (DodoRequestGate.isStopped()) {
                        break;
                    }
                    JSONObject jo = parse(AntDodoRpcCall.queryBookAnimalList(18, pageStart));
                    if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                        scanFailed = true;
                        break;
                    }
                    JSONObject data = jo.optJSONObject("data");
                    if (data == null) {
                        scanFailed = true;
                        break;
                    }
                    JSONArray animalList = data.optJSONArray("animalForUserList");
                    if (animalList != null) {
                        for (int i = 0; i < animalList.length(); i++) {
                            JSONObject item = animalList.optJSONObject(i);
                            JSONObject collectDetail = item == null ? null : item.optJSONObject("collectDetail");
                            if (collectDetail != null) {
                                sum += collectDetail.optInt("count", 0);
                            }
                        }
                    }
                    hasMore = data.optBoolean("hasMore", false);
                    if (hasMore) {
                        try {
                            pageStart = Integer.parseInt(data.optString("nextPageStart", "0"));
                        } catch (NumberFormatException e) {
                            scanFailed = true;
                            hasMore = false;
                        }
                    }
                } while (hasMore && ++page < 20);
                cardTotalNum = sum;
                // 仅在完整统计(自然翻页结束或达到20页防御上限)后写入当日缓存; 失败轮次沿用原逻辑显示, 下轮重试
                if (!scanFailed) {
                    Status.setCountToday(cardTotalCacheKey, sum);
                    Status.flagToday(cardTotalCacheKey);
                    Log.i(TAG, "神奇物种持卡总数已统计并写入status缓存: " + sum);
                }
            } catch (Throwable t) {
                Log.error(TAG, "dodoInfo queryBookAnimalList err:");
                Log.printStackTrace(TAG, t);
            }
        }
        Log.info("神奇物种🦕[" + UserIdMap.getShowName(UserIdMap.getCurrentUid()) + "]图鉴[" + bookName + "](" + endDate + "止)卡片" + Log.n(totalCount) + "(神奇" + Log.n(magicCount) + "/稀有" + Log.n(rareCount) + "/普通" + Log.n(commonCount) + ")已集" + (collectProgress.isEmpty() ? " " : collectProgress) + "持卡共" + Log.n(cardTotalNum) + "张今日剩余抽卡" + Log.n(leftFreeQuota) + ";累计收集" + Log.n(collectedCount) + "勋章" + Log.n(allMedalCount) + "(图鉴" + Log.n(bookMedalCount) + ");[" + medalName + "]经验" + Log.n(expPoint) + "/" + Log.n(totalExp) + ";");
        return true;
    }

    // 图鉴列表分页查询：服务器偶发SYSTEM_ERROR(retryable=true)，逐次退避最多重试3次
    private static String queryBookListWithRetry(int pageSize, int pageStart) {
        String res = AntDodoRpcCall.queryBookList(pageSize, pageStart);
        for (int attempt = 1; attempt <= 3; attempt++) {
            JSONObject jo = parse(res);
            if (jo == null) {
                // 闸门拒绝 / 解析失败：不再重试
                break;
            }
            if (!jo.optBoolean("success", false) && jo.optBoolean("retryable", false)) {
                Log.i(TAG, "图鉴分页查询[" + pageStart + "]系统异常，第" + attempt + "次重试");
                // 失败退避：统一走物种请求闸门节拍，熔断后 pause 立即可返回
                DodoRequestGate.pause(1500L * attempt);
                res = AntDodoRpcCall.queryBookList(pageSize, pageStart);
                continue;
            }
            break;
        }
        return res;
    }

    /* 图鉴查询等接口偶发SYSTEM_ERROR(retryable=true)属服务端临时故障，重试无效时本轮静默跳过，不打错误日志 */
    private static boolean isTransientSystemError(JSONObject jo) {
        return !jo.optBoolean("success", false)
                && "SYSTEM_ERROR".equals(jo.optString("resultCode"))
                && jo.optBoolean("retryable", false);
    }

    @Override
    public void run() {
        try {
            // 统一请求闸门：每轮重置节拍与循环守卫，并按北京业务日滚动每日预算
            DodoRequestGate.beginRound();
            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntDodo")) {
                initAntDodoTaskListMap(AutoAntDodoTaskList.getValue(), dodoTaskList.getValue());
                Status.flagToday("BlackList::initAntDodo");
            }
            if (DodoRequestGate.isStopped()) {
                Log.record("神奇物种⏹️本轮请求已熔断提前结束：" + DodoRequestGate.stopDetail());
                return;
            }

            // 会话探活 + 信息记录：会话不可用时整模块跳过，只留一条结果，不再逐个接口刷 err
            if (!dodoInfo()) {
                if (DodoRequestGate.isStopped()) {
                    Log.record("神奇物种⏹️本轮请求已熔断提前结束：" + DodoRequestGate.stopDetail());
                } else {
                    Log.record("神奇物种⚠️宿主会话不可用，本轮跳过");
                }
                return;
            }
            if (DodoRequestGate.isStopped()) {
                Log.record("神奇物种⏹️本轮请求已熔断提前结束：" + DodoRequestGate.stopDetail());
                return;
            }
            collect();
            if (DodoRequestGate.isStopped()) {
                return;
            }
            if (dodoTaskList.getValue()) {
                taskList();
            }
            if (DodoRequestGate.isStopped()) {
                return;
            }
            if (useProp.getValue()) {
                propList();
            }
            if (DodoRequestGate.isStopped()) {
                return;
            }
            if (collectToFriendType.getValue() != CollectToFriendType.NONE) {
                collectToFriend();
            }
            if (DodoRequestGate.isStopped()) {
                return;
            }
            if (bookMedal.getValue()) {
                generateBookMedal();
            }
            if (DodoRequestGate.isStopped()) {
                return;
            }
            if (giftToFriend.getValue()) {
                giftToFriend();
            }
            if (DodoRequestGate.isStopped()) {
                return;
            }
            // 刮卡开关在方法内自行判断：关闭时仍要探测待刮卡并提示，否则能量只能靠手动刮取
            scratchAnimalCard();
            if (comboRevealEnergy.getValue()) {
                claimComboRevealEnergy();
            }
        } catch (Throwable t) {
            Log.err(TAG, "AntoDodo.start.run err:", t);
        }
    }

    public void initAntDodoTaskListMap(boolean AutoAntDodoTaskList, boolean dodoTaskList) {
        try {
            //初始化AntDodoTaskListMap
            AntDodoTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntDodo", "AntDodoTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntDodoTaskListMap.add(task, task);
            }

            if (dodoTaskList) {
                JSONObject jo = parse(AntDodoRpcCall.taskList());
                if (jo != null && MessageUtil.checkResultCode(TAG, jo)) {
                    jo = jo.getJSONObject("data");
                    JSONArray taskGroupInfoList = jo.optJSONArray("taskGroupInfoList");
                    if (taskGroupInfoList != null) {
                        for (int i = 0; i < taskGroupInfoList.length(); i++) {
                            JSONObject antDodoTask = taskGroupInfoList.getJSONObject(i);
                            JSONArray taskInfoList = antDodoTask.getJSONArray("taskInfoList");
                            for (int j = 0; j < taskInfoList.length(); j++) {
                                JSONObject taskInfo = taskInfoList.getJSONObject(j);
                                JSONObject taskBaseInfo = taskInfo.getJSONObject("taskBaseInfo");
                                JSONObject bizInfo = new JSONObject(taskBaseInfo.getString("bizInfo"));
                                String taskTitle = bizInfo.getString("taskTitle");
                                AntDodoTaskListMap.add(taskTitle, taskTitle);
                            }
                        }
                    }
                }

                //保存任务到配置文件
                AntDodoTaskListMap.save();
                Log.record("同步任务🉑神奇物种任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntDodoTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntDodo = config.getModelFieldsMap().get("AntDodo");
                    SelectModelField AntDodoTaskList = (SelectModelField) AntDodo.get("AntDodoTaskList");
                    if (AntDodoTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("神奇物种任务", "AntDodoTaskList", blackList, whiteList, AntDodoTaskList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntDodoTaskListMap err:", t);
        }
    }


    /*
     * 神奇物种
     */
    /**
     * 图鉴结束时间戳：严格解析，失败时沿用本账号上次成功解析的值。
     * <p>旧实现走 Log.timeToStamp：解析失败回退成「当前时间」、请求异常返回 0，
     * 两者代入 isLastDay() 都恒真，会把「最后一天才用道具」变成「立即用」。
     */
    private long getEndDateTime() {
        String uid = UserIdMap.getCurrentUid();
        final String safeUid = (uid == null || uid.isEmpty()) ? "default" : uid;
        try {
            JSONObject jo = home();
            if (jo != null && MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.optJSONObject("data");
                JSONObject animalBook = data == null ? null : data.optJSONObject("animalBook");
                String endDate = animalBook == null ? "" : animalBook.optString("endDate", "");
                long parsed = DodoClock.parseEndDate(endDate);
                if (parsed > 0) {
                    lastKnownEndDateTime = parsed;
                    lastKnownEndDateUid = safeUid;
                    if (!FileUtil.write2File(String.valueOf(parsed), endDateFile(safeUid))) {
                        Log.record("神奇物种⚠️结束日期缓存写入失败，下次启动重新查询");
                    }
                    return parsed;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "getEndDateTime err:", t);
        }
        // 失败兜底：先用内存里本账号的上次成功值，没有再读落盘副本；从未成功过返回 0
        if (Objects.equals(lastKnownEndDateUid, safeUid) && lastKnownEndDateTime > 0) {
            return lastKnownEndDateTime;
        }
        try {
            String cached = FileUtil.readFromFile(endDateFile(safeUid));
            long v = (cached == null || cached.trim().isEmpty()) ? 0L : Long.parseLong(cached.trim());
            if (v > 0) {
                lastKnownEndDateUid = safeUid;
                lastKnownEndDateTime = v;
                return v;
            }
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    private boolean isLastDay() {
        long end = getEndDateTime();
        // 拿不到结束日期时不当最后一天：宁可暂时不用道具，也不能把「最后一天才用」误判成立即用
        return end > 0 && end - TimeUnit.DAYS.toMillis(1) < System.currentTimeMillis();
    }

    private void collect() {
        if (Status.hasFlagToday("dodo::collect")) {
            return;
        }
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryAnimalStatus());
            if (jo != null && MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.getJSONObject("data");
                if (data.getBoolean("collect")) {
                    Log.forest("神奇物种卡片今日收集完成！");
                } else {
                    collectAnimalCard();
                }
                Status.flagToday("dodo::collect");
            }
        } catch (Throwable t) {
            Log.err(TAG, "collect err:", t);
        }
    }

    private void collectAnimalCard() {
        try {
            JSONObject jo = home();
            if (jo == null) {
                return;
            }
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.optJSONObject("data");
                JSONArray ja = data == null ? null : data.optJSONArray("limit");
                int index = -1;
                if (ja != null) {
                    for (int i = 0; i < ja.length(); i++) {
                        jo = ja.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        if ("DAILY_COLLECT".equals(jo.optString("actionCode", ""))) {
                            index = i;
                            break;
                        }
                    }
                }
                if (index >= 0 && jo != null) {
                    int leftFreeQuota = jo.optInt("leftFreeQuota", 0);
                    for (int j = 0; j < leftFreeQuota; j++) {
                        if (DodoRequestGate.isStopped()) {
                            break;
                        }
                        jo = parse(AntDodoRpcCall.collect());
                        if (jo == null) {
                            break;
                        }
                        if (MessageUtil.checkResultCode(TAG, jo)) {
                            // 抽卡会改 limit/curCollection，旧快照不能再用
                            homeCache.invalidate();
                            data = jo.getJSONObject("data");
                            JSONObject animal = data.getJSONObject("animal");
                            Log.forest("神奇物种🦕[每日抽卡]" + getAnimalInfo(animal));
                            checkAnimalAndGiftToFriend(animal);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectAnimalCard err:", t);
        }
    }

    private void taskList() {
        try {
            JSONObject jo = parse(AntDodoRpcCall.taskList());
            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONArray taskGroupInfoList = data == null ? null : data.optJSONArray("taskGroupInfoList");
            if (taskGroupInfoList == null) {
                return;
            }
            for (int i = 0; i < taskGroupInfoList.length(); i++) {
                if (DodoRequestGate.isStopped()) {
                    return;
                }
                JSONObject antDodoTask = taskGroupInfoList.optJSONObject(i);
                if (antDodoTask == null) {
                    continue;
                }
                JSONArray taskInfoList = antDodoTask.optJSONArray("taskInfoList");
                if (taskInfoList == null) {
                    continue;
                }
                for (int j = 0; j < taskInfoList.length(); j++) {
                    if (DodoRequestGate.isStopped()) {
                        return;
                    }
                    try {
                        JSONObject taskInfo = taskInfoList.optJSONObject(j);
                        if (taskInfo == null) {
                            continue;
                        }
                        JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                        if (taskBaseInfo == null) {
                            continue;
                        }
                        String taskStatus = taskBaseInfo.optString("taskStatus", "");
                        // 已领取/过期等终态跳过；TO_RECEIVE 别名由策略归一为待领
                        if (TaskRewardPolicy.isTerminal(taskStatus)) {
                            continue;
                        }
                        String sceneCode = taskBaseInfo.optString("sceneCode", "").trim();
                        String taskType = taskBaseInfo.optString("taskType", "").trim();
                        if (sceneCode.isEmpty() || taskType.isEmpty()) {
                            continue;
                        }
                        JSONObject bizInfo = TaskRewardPolicy.parseObject(taskBaseInfo.optString("bizInfo", "{}"));
                        if (bizInfo == null) {
                            Log.i(TAG, "神奇物种任务 bizInfo 无法解析，跳过一项");
                            continue;
                        }
                        String taskTitle = TaskRewardPolicy.displayTitle(bizInfo.optString("taskTitle", ""), taskType);
                        String flagKey = TaskRewardPolicy.claimFlag("dodo", sceneCode + "/" + taskType);
                        if (TaskRewardPolicy.isClaimable(taskStatus)) {
                            if (!Status.hasFlagToday(flagKey)) {
                                if (receiveTaskAward(sceneCode, taskType, taskTitle)) {
                                    Status.flagToday(flagKey);
                                }
                            }
                            continue;
                        }
                        if (!TaskRewardPolicy.isTodo(taskStatus)) {
                            continue;
                        }
                        JSONObject taskRights = taskInfo.optJSONObject("taskRights");
                        int rightsTimes = taskRights == null ? 0 : taskRights.optInt("rightsTimes", 0);
                        int rightsTimesLimit = taskRights == null ? 1 : taskRights.optInt("rightsTimesLimit", 1);
                        // 周期/持续型任务：由真实行为推进、常驻列表且无 RPC 可完成，跳过（不尝试、不拉黑）
                        if (TaskAttemptPolicy.isCyclicTask(taskBaseInfo)) {
                            continue;
                        }
// 链接字段不同接口名字不同：targetUrl / taskJumpUrl / link 逐级回落（兼容空串）
                        String jumpUrl = TaskAlternative.firstNonEmpty(bizInfo.optString("targetUrl"),
                                bizInfo.optString("taskJumpUrl"), bizInfo.optString("link"));
                        String hint = GameTask.buildTaskHint(taskTitle, bizInfo);
                        java.util.function.BooleanSupplier verifyDone =
                                () -> TaskAttemptPolicy.isDone(probeDodoStatus(sceneCode, taskType));
                        GameTask.GameReportOutcome gameOutcome = GameTask.isFloatBallDurationTask(taskBaseInfo)
                                ? GameTask.finishDurationTaskFast(
                                        "dodo::" + sceneCode + "/" + taskType, verifyDone,
                                        () -> AntDodoRpcCall.finishTask(sceneCode, taskType))
                                : GameTask.handleTargetUrlTask(
                                        jumpUrl, "af-biodiversity", taskType, taskTitle, hint, verifyDone,
                                        0, new GameTask.BlacklistTarget("AntDodoTaskList", taskTitle));
                        if (gameOutcome != GameTask.GameReportOutcome.NOT_GAME) {
                            if (gameOutcome == GameTask.GameReportOutcome.COMPLETED) {
                                receiveTaskAward(sceneCode, taskType, taskTitle);
                            }
                            continue;
                        }
                        // 游戏类任务剩余档数=taskRequire-taskProgress（如「完成10个居民订单」=5档，每档2单）
                        int taskRemain = Math.max(0, taskBaseInfo.optInt("taskRequire", 0)
                                - taskBaseInfo.optInt("taskProgress", 0));
                        if (finishTask(sceneCode, taskType, taskTitle, jumpUrl,
                                taskBaseInfo.optString("taskMode"),
                                taskBaseInfo.optString("taskPlayType", taskBaseInfo.optString("taskProdPlayType")),
                                rightsTimes, rightsTimesLimit, taskRemain,
                                bizInfo.optString("taskDesc"))) {
                            if (!Status.hasFlagToday(flagKey) && receiveTaskAward(sceneCode, taskType, taskTitle)) {
                                Status.flagToday(flagKey);
                            }                        }
                    } catch (Throwable itemErr) {
                        // 单条坏任务不拖停整组任务与领奖
                        Log.i(TAG, "taskList item err: " + itemErr.getMessage());
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "taskList err:", t);
        }
    }

    private Boolean finishTask(String sceneCode, String taskType, String taskTitle, String targetUrl,
                                String taskMode, String taskPlayType, int rightsTimes, int rightsTimesLimit,
                                int taskRemain, String taskDesc) {
        //第1步：黑名单任务跳过（游戏/跳转第三方任务由 TaskAlternative 执行一次后跳过）
        if (AntDodoTaskList.getValue().contains(taskTitle)) {
            Log.forest("神奇物种🦕跳过[" + taskTitle + "]#已在任务黑名单，可在配置里取消勾选");
            TaskAlternative.handleGameTask(new io.github.daqinshihuang.sesame.model.task.antGame.TaskAlternative.GameTask("AntDodoTaskList",
                    taskTitle, taskDesc, targetUrl, "TODO")
                    .bizKey(taskType)
                    .rights(rightsTimes, rightsTimesLimit)
                    .taskRemain(taskRemain)
                    .taskPlayType(taskPlayType)
                    .taskMode(taskMode)
                    .taskSceneCode(sceneCode)
                    .scene(sceneCode, "af-biodiversity")
                    .version(AntDodoRpcCall.VERSION));
            return false;
        }
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        Outcome outcome = TaskAttemptPolicy.handle("dodo::" + sceneCode + "/" + taskType, taskTitle, null,
                () -> attemptFinishTask(sceneCode, taskType, taskTitle), Log::forest,
                new TaskAttemptPolicy.Site("AntDodoTaskList", "神奇物种", taskType, sceneCode,
                        (k) -> probeDodoStatus(sceneCode, taskType))
                        // 本家值：任务场景 + af-biodiversity
                        .withScene(sceneCode).withSource("af-biodiversity"));
        if (outcome == Outcome.DONE || outcome == Outcome.TRIGGERED) {
            return true;
        }
        // 新任务/改版任务：RPC 完成不了但带真实跳转链接时，补一次链接模拟兜底
        if (outcome == Outcome.UNABLE && targetUrl != null && !targetUrl.isEmpty()) {
            boolean triggered = TaskAlternative.handleGameTask(new io.github.daqinshihuang.sesame.model.task.antGame.TaskAlternative.GameTask("AntDodoTaskList",
                    taskTitle, taskDesc, targetUrl, "TODO")
                    .bizKey(taskType)
                    .rights(rightsTimes, rightsTimesLimit)
                    .taskRemain(taskRemain)
                    .taskPlayType(taskPlayType)
                    .taskMode(taskMode)
                    .taskSceneCode(sceneCode)
                    .scene(sceneCode, "af-biodiversity")
                    .version(AntDodoRpcCall.VERSION));
            if (triggered) {
                Log.forest("神奇物种🦕链接模拟[" + taskTitle + "]");
                return true;
            }
        }
        return false;
    }

    /** 完成上报：做不了只记一行、不拉黑；物种暂无游戏类任务，TaskAlternative 属同型兜底 */
    private Outcome attemptFinishTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = parse(AntDodoRpcCall.finishTask(sceneCode, taskType));
            if (jo == null) {
                return Outcome.RETRY;
            }
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntDodoTaskList", taskTitle, jo);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.forest("神奇物种🦕完成[" + taskTitle + "]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "finishTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉神奇物种任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private TaskAttemptPolicy.ProbeResult probeDodoStatus(String sceneCode, String taskType) {
        // 结构为 data.taskGroupInfoList[].taskInfoList[].taskBaseInfo：
        // 用分组数组作为"列表"，statusOf 里再向下找匹配的 taskBaseInfo
        return TaskAttemptPolicy.probeByNestedList(TAG, AntDodoRpcCall::taskList,
                jo -> MessageUtil.checkResultCode(TAG, jo),
                jo -> {
                    JSONObject data = jo.optJSONObject("data");
                    return data == null ? null : data.optJSONArray("taskGroupInfoList");
                },
                group -> {
                    JSONArray taskInfoList = group.optJSONArray("taskInfoList");
                    if (taskInfoList == null) {
                        return null;
                    }
                    for (int j = 0; j < taskInfoList.length(); j++) {
                        if (DodoRequestGate.isStopped()) {
                            return null;
                        }
                        JSONObject taskInfo = taskInfoList.optJSONObject(j);
                        JSONObject taskBaseInfo = taskInfo == null ? null : taskInfo.optJSONObject("taskBaseInfo");
                        if (taskBaseInfo == null
                                || !sceneCode.equals(taskBaseInfo.optString("sceneCode"))
                                || !taskType.equals(taskBaseInfo.optString("taskType"))) {
                            continue;
                        }
                        return taskBaseInfo.optString("taskStatus");
                    }
                    return null;
                });
    }

    private boolean receiveTaskAward(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = parse(AntDodoRpcCall.receiveTaskAward(sceneCode, taskType));
            if (jo == null) {
                return false;
            }
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.forest("神奇物种🦕领取[" + taskTitle + "]奖励");
                return true;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            DodoRequestGate.pause(800);
            return TaskAward.confirmReceivedOrBlackList("神奇物种🦕领取",
                    k -> probeDodoStatus(sceneCode, taskType), taskTitle, taskTitle,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntDodoTaskList", taskTitle, jo),
                    msg -> Log.forest(msg));
        } catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
            return false;
        }
    }

    private void propList() {
        // 整表重拉守卫：轮次上限 + 请求预算 + 无进展熔断，服务端 holdsNum 不下降时不再死循环
        DodoLoopGuard guard = new DodoLoopGuard();
        // 最后一天只判定一次：原来每个道具都调 isLastDay()，等于每道具再拉一次 homePage
        final boolean lastDay = isLastDay();
        try {
            th:
            do {
                if (DodoRequestGate.isStopped()) {
                    break;
                }
                if (!guard.beginRound() || !guard.tryRequest()) {
                    Log.record("神奇物种⏹️道具循环提前结束：" + guard.stopReason());
                    break;
                }
                JSONObject jo = parse(AntDodoRpcCall.propList());
                if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                JSONObject data = jo.optJSONObject("data");
                JSONArray propList = data == null ? null : data.optJSONArray("propList");
                if (propList == null) {
                    break;
                }
                for (int i = 0; i < propList.length(); i++) {
                    if (DodoRequestGate.isStopped()) {
                        break;
                    }
                    JSONObject prop = propList.optJSONObject(i);
                    if (prop == null) {
                        continue;
                    }
                    String propType = prop.optString("propType", "");
                    JSONObject propConfig = prop.optJSONObject("propConfig");
                    String propGroup = propConfig == null ? "" : propConfig.optString("propGroup", "");
                    JSONArray propIdList = prop.optJSONArray("propIdList");
                    String propId = propIdList == null || propIdList.length() == 0 ? "" : propIdList.optString(0, "");
                    if (propType.isEmpty() || propGroup.isEmpty() || propId.isEmpty()) {
                        continue;
                    }
                    // 永久道具服务端不下发 recentExpireTime：按「不会自然过期」处理，避免整段解析被中断
                    boolean willExpireSoon = prop.has("recentExpireTime")
                            && prop.optLong("recentExpireTime") - TimeUnit.DAYS.toMillis(1) < System.currentTimeMillis();
                    boolean isUseProp = usePropList.getValue().contains(propType);
                    if (!isUseProp && !willExpireSoon) {
                        continue;
                    }
                    if (PropGroup.UNIVERSAL_CARD.name().equals(propGroup)) {
                        if (!usePropUniversalCard(propId, propType)) {
                            continue;
                        }
                        homeCache.invalidate();
                    } else {
                        if (PropGroup.COLLECT_ANIMAL.name().equals(propGroup) && !willExpireSoon && useCollectTimingType.getValue() == TimingType.LAST_DAY && !lastDay) {
                            continue;
                        }
                        if (!consumeProp(propId, propType)) {
                            continue;
                        }
                        homeCache.invalidate();
                    }
                    if (prop.optInt("holdsNum", 1) > 1) {
                        // 摘要（道具类型+剩余数量）连续多轮不变即无进展，防止一直重拉整表
                        if (!guard.noteIteration(propType + ":" + prop.optInt("holdsNum", 0))) {
                            Log.record("神奇物种⏹️道具数量未下降，本轮停止：" + propType);
                            break;
                        }
                        continue th;
                    }
                }
                break;
            } while (true);
        } catch (Throwable th) {
            Log.err(TAG, "propList err:", th);
        }
    }

    // 使用万能卡
    private Boolean usePropUniversalCard(String propId, String propType) {
        try {
            boolean hasMore;
            int pageStart = 0;
            int page = 0;
            JSONObject animal = null;
            do {
                JSONObject jo = parse(queryBookListWithRetry(9, pageStart));
                // 重试后仍是临时 SYSTEM_ERROR 时跳过本轮，不打错误日志。
                if (isTransientSystemError(jo)) {
                    break;
                }
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    if (DodoRequestGate.isStopped()) {
                        break;
                    }
                    jo = bookForUserList.getJSONObject(i);
                    if (isQueryBookInfo(jo, 0)) {
                        JSONObject animalBookResult = jo.getJSONObject("animalBookResult");
                        String bookId = animalBookResult.getString("bookId");
                        animal = queryUniversalAnimal(bookId, animal);
                    }
                }
                // 分页硬上限：hasMore 字段异常时不再无限翻页
            } while (hasMore && ++page < 20);
            if (animal != null && consumeProp(propId, propType, animal.getString("animalId"))) {
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "usePropUniversalCard err:", t);
        }
        return false;
    }

    private Boolean isQueryBookInfo(JSONObject bookForUser, int type) {
        int statusType = type == 0 ? useUniversalCardBookStatusType.getValue() : giftToFriendBookStatusType.getValue();
        String bookStatus = bookForUser.optString("bookStatus");
        if (!BookStatus.valueOf(bookStatus).match(BookStatusType.types[statusType])) {
            return false;
        }

        int bookCollectedStatusType = type == 0 ? useUniversalCardBookCollectedStatusType.getValue() : giftToFriendBookCollectedStatusType.getValue();
        String bookCollectedStatus = bookForUser.optString("bookCollectedStatus");
        if (!BookCollectedStatus.valueOf(bookCollectedStatus).match(BookCollectedStatusType.types[bookCollectedStatusType])) {
            return false;
        }

        int medalGenerationStatusType = type == 0 ? useUniversalCardMedalGenerationStatusType.getValue() : giftToFriendMedalGenerationStatusType.getValue();
        String medalGenerationStatus = bookForUser.optString("medalGenerationStatus");
        return MedalGenerationStatus.valueOf(medalGenerationStatus).match(MedalGenerationStatusType.types[medalGenerationStatusType]);
    }

    private JSONObject queryUniversalAnimal(String bookId, JSONObject animal) {
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryBookInfo(bookId));
            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                return animal;
            }
            // data: animalBookResult{}
            // data: animalForUserList[]
            JSONArray animalForUserList = jo.getJSONObject("data").getJSONArray("animalForUserList");
            for (int i = 0; i < animalForUserList.length(); i++) {
                if (DodoRequestGate.isStopped()) {
                    return animal;
                }
                jo = animalForUserList.getJSONObject(i);
                int star = jo.getInt("star");
                if (star < FantasticLevelType.stars[useUniversalCardFantasticLevelType.getValue()]) {
                    break;
                }
                JSONObject collectDetail = jo.getJSONObject("collectDetail");
                int count = collectDetail.optInt("count", 1 << 30);
                boolean hasCollected = collectDetail.optBoolean("hasCollected", false);
                //hasCollected=true(曾经获取);hasCollected=false(未获取)
                boolean isbetteranimal = false;
                //animal为空直接选该animal
                if (animal == null) {
                    isbetteranimal = true;
                }
                //开启优先搜集“未获取”
                else if (useUniversalCardBookCollectedhasCollected.getValue()) {
                    // 规则1: 如果之前的最优是“已收集”，而当前是“未收集”，则当前更好
                    if (animal.optBoolean("hasCollected", true) && !hasCollected) {
                        isbetteranimal = true;
                    }
                    // 规则2: 如果两者状态相同（都已收集或都未收集），则比较数量和星级
                    if (animal.optBoolean("hasCollected", true) == hasCollected) {
                        if (count < animal.getInt("count") || (count == animal.getInt("count") && star > animal.getInt("star"))) {
                            isbetteranimal = true;
                        }
                    }
                }
                //对比搜集数量和星级，优先选数量少的，数量相同选星级高的
                else {
                    if (count < animal.getInt("count") || (count == animal.getInt("count") && star > animal.getInt("star"))) {
                        isbetteranimal = true;
                    }
                }
                if (isbetteranimal) {
                    animal = jo.getJSONObject("animal");
                    animal.put("star", star);
                    animal.put("count", count);
                    animal.put("hasCollected", hasCollected);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryUniversalAnimal err:", t);
        }
        return animal;
    }

    private Boolean consumeProp(String propId, String propType) {
        try {
            JSONObject jo = parse(AntDodoRpcCall.consumeProp(propId, propType));
            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }

            jo = jo.getJSONObject("data");
            String propName = jo.getJSONObject("propConfig").getString("propName");

            JSONObject animal = jo.getJSONObject("useResult").optJSONObject("animal");
            Log.forest("使用道具🎭[" + propName + "]" + getAnimalInfo(animal));
            checkAnimalAndGiftToFriend(animal);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "consumeProp err:", t);
        }
        return false;
    }

    private Boolean consumeProp(String propId, String propType, String animalId) {
        try {
            JSONObject jo = parse(AntDodoRpcCall.consumeProp(propId, propType, animalId));
            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            jo = jo.getJSONObject("data");
            String propName = jo.getJSONObject("propConfig").getString("propName");
            JSONObject animal = jo.getJSONObject("useResult").optJSONObject("animal");
            Log.forest("使用道具🎭[" + propName + "]" + getAnimalInfo(animal));
            checkAnimalAndGiftToFriend(animal);
            return true;
        } catch (Throwable th) {
            Log.err(TAG, "consumeProp err:", th);
        }
        return false;
    }

    private void collectToFriend() {
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryFriend());
            if (jo == null) {
                return;
            }
            if (MessageUtil.checkResultCode(TAG, jo)) {
                int count = 0;
                JSONObject dodoData = jo.optJSONObject("data");
                JSONObject extend = dodoData == null ? null : dodoData.optJSONObject("extend");
                JSONArray limitList = extend == null ? null : extend.optJSONArray("limit");
                if (limitList != null) {
                    for (int i = 0; i < limitList.length(); i++) {
                        JSONObject limit = limitList.optJSONObject(i);
                        if (limit == null) {
                            continue;
                        }
                        if ("COLLECT_TO_FRIEND".equals(limit.optString("actionCode", ""))) {
                            if (limit.optLong("startTime", 0L) > System.currentTimeMillis()) {
                                return;
                            }
                            count = limit.optInt("leftLimit", 0);
                            break;
                        }

                    }
                }
                JSONArray friendList = dodoData == null ? null : dodoData.optJSONArray("friends");
                if (friendList == null) {
                    return;
                }
                for (int i = 0; i < friendList.length() && count > 0; i++) {
                    if (DodoRequestGate.isStopped()) {
                        return;
                    }
                    JSONObject friend = friendList.optJSONObject(i);
                    if (friend == null) {
                        continue;
                    }
                    if (friend.optBoolean("dailyCollect", false)) {
                        continue;
                    }
                    String useId = friend.optString("userId", "");
                    if (useId.isEmpty()) {
                        continue;
                    }
                    boolean isCollectToFriend = collectToFriendList.getValue().contains(useId);
                    if (collectToFriendType.getValue() != CollectToFriendType.COLLECT) {
                        isCollectToFriend = !isCollectToFriend;
                    }
                    if (!isCollectToFriend) {
                        continue;
                    }
                    jo = parse(AntDodoRpcCall.collect(useId));
                    if (jo == null) {
                        break;
                    }
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        String userName = UserIdMap.getMaskName(useId);
                        JSONObject animal = jo.getJSONObject("data").optJSONObject("animal");
                        Log.forest("帮抽卡片🦕[" + userName + "]" + getAnimalInfo(animal));
                        count--;
                    }
                }

            }
        } catch (Throwable t) {
            Log.err(TAG, "collectHelpFriend err:", t);
        }
    }

    private void generateBookMedal() {
        // 图鉴合成状态 合成 可以合成 不能合成
        // medalGenerationStatus: GENERATED CAN_GENERATE CAN_NOT_GENERATE

        // 卡片收集情况 完成 未完成
        // bookCollectedStatus: COMPLETED NOT_COMPLETED

        // 卡片收集进度
        // collectProgress 10/10 2/10
        try {
            boolean hasMore;
            int pageStart = 0;
            int page = 0;
            do {
                if (DodoRequestGate.isStopped()) {
                    break;
                }
                JSONObject jo = parse(queryBookListWithRetry(9, pageStart));
                if (jo == null) {
                    break;
                }
                // 重试后仍是临时 SYSTEM_ERROR 时跳过本轮，不打错误日志。
                if (isTransientSystemError(jo)) {
                    break;
                }
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    if (DodoRequestGate.isStopped()) {
                        break;
                    }
                    jo = bookForUserList.getJSONObject(i);
                    MedalGenerationStatus medalGenerationStatus = MedalGenerationStatus.valueOf(jo.optString("medalGenerationStatus"));
                    if (medalGenerationStatus == MedalGenerationStatus.CAN_GENERATE) {
                        if (bookMedalOptions.getValue().contains("generateBookMedal")) {
                            JSONObject animalBookResult = jo.getJSONObject("animalBookResult");
                            String bookId = animalBookResult.getString("bookId");
                            String ecosystem = animalBookResult.getString("ecosystem");
                            jo = parse(AntDodoRpcCall.generateBookMedal(bookId));
                            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                                // 合成失败连同外层翻页一起停：原逻辑只 break 内层，会继续翻页打接口
                                hasMore = false;
                                break;
                            }
                            Log.forest("神奇物种🦕合成勋章[" + ecosystem + "]");
                        }
                    } else if (medalGenerationStatus == MedalGenerationStatus.CAN_NOT_GENERATE) {
                        if (bookMedalOptions.getValue().contains("collectHistoryAnimal") && Objects.equals("END", jo.optString("bookStatus")) && usePropList.getValue().contains("COLLECT_HISTORY_ANIMAL_7_DAYS") && useProp.getValue()) {
                            //if (Status.canVitalityExchangeBenefitToday("SK20230518000062", 1)) {
                            //AntForestV2.exchangeBenefit("SP20230518000022", "SK20230518000062", "神奇物种抽历史卡机会");
                            //}
                        }
                    }
                }
            } while (hasMore && ++page < 20);
        } catch (Throwable t) {
            Log.err(TAG, "generateBookMedal err:", t);
        }
    }

    /**
     * 刮开待刮卡（刮卡即得森林能量）。
     * <p>待刮卡以卡片自身的 scratchable/scratched 为准：showSpeciesV2=false 的账号同样会下发
     * 待刮卡，旧逻辑按 showSpeciesV2 直接跳过，导致这些账号永远刮不到卡、能量只能手动领。
     * <p>刮卡开关关闭时也探测一次，有待刮卡就在运行日志里提示开启，避免「能量为什么不自动收」。
     */
    private void scratchAnimalCard() {
        try {
            JSONObject jo = home();
            if (jo == null) {
                return;
            }
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            if (data == null) {
                return;
            }
            JSONArray curCollection = data.optJSONArray("curCollection");
            if (curCollection == null) {
                return;
            }
            int pending = countScratchable(curCollection);
            if (pending <= 0) {
                return;
            }
            if (!scratchCard.getValue()) {
                if (!Status.hasFlagToday("dodo::scratchOffHint")) {
                    Status.flagToday("dodo::scratchOffHint");
                    Log.record("神奇物种🎴有" + pending + "张待刮卡#刮卡可得能量，开启[自动刮卡]后自动刮取");
                }
                return;
            }
            for (int i = 0; i < curCollection.length(); i++) {
                if (DodoRequestGate.isStopped()) {
                    break;
                }
                JSONObject collection = curCollection.optJSONObject(i);
                if (collection == null) {
                    continue;
                }
                scratchNewCard(collection);
            }
        } catch (Throwable t) {
            Log.i(TAG, "scratchAnimalCard err:");
            Log.printStackTrace(TAG, t);
        }
    }

    /** 统计待刮卡数量：scratchable=true 且 scratched=false。 */
    private static int countScratchable(JSONArray collectionList) {
        int count = 0;
        for (int i = 0; i < collectionList.length(); i++) {
            JSONObject collection = collectionList.optJSONObject(i);
            JSONObject collectDetail = collection == null ? null : collection.optJSONObject("collectDetail");
            JSONArray cardList = collectDetail == null ? null : collectDetail.optJSONArray("cardList");
            if (cardList == null) {
                continue;
            }
            for (int j = 0; j < cardList.length(); j++) {
                JSONObject card = cardList.optJSONObject(j);
                if (card != null && card.optBoolean("scratchable", false) && !card.optBoolean("scratched", false)) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 领取物种开奖能量（comboRevealEnergy）：首页 combination.revealStatus 为 CLAIMABLE 时调用 provideEnergy。
     * 能量入口在「物种」，到账记录显示在森林。
     */
    private void claimComboRevealEnergy() {
        if (Status.hasFlagToday("dodo::comboRevealEnergy")) {
            return;
        }
        try {
            JSONObject jo = parse(AntDodoRpcCall.homePage());
            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject combination = data == null ? null : data.optJSONObject("combination");
            if (combination == null || !"CLAIMABLE".equals(combination.optString("revealStatus"))) {
                return;
            }
            String userId = UserIdMap.getCurrentUid();
            if (userId == null || userId.isEmpty()) {
                return;
            }
            jo = parse(AntDodoRpcCall.provideEnergy(userId));
            if (jo == null) {
                return;
            }
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject result = jo.optJSONObject("data");
                int energyValue = result == null ? 0 : result.optInt("energyValue", 0);
                if (energyValue > 0) {
                    Log.forest("神奇物种🦕开奖能量获得" + energyValue + "g能量");
                }
                Status.flagToday("dodo::comboRevealEnergy");
            } else if (MessageUtil.isAlreadyDone(jo)) {
                Status.flagToday("dodo::comboRevealEnergy");
            }
        } catch (Throwable t) {
            Log.err(TAG, "claimComboRevealEnergy err:", t);
        }
    }

    /**
     * 刮开单次获卡响应中待刮的新卡（每日抽卡 collect / 道具 consumeProp / 帮抽交换 exchange 返回体同构）：
     * 节点内含 animal 与 collectDetail.cardList[]，仅刮 scratchable=true 且 scratched=false 的卡。
     * 旧版账号响应无 scratchable 字段，optBoolean 默认 false，不会发起任何刮卡调用。
     */
    private void scratchNewCard(JSONObject cardData) {
        try {
            if (cardData == null) {
                return;
            }
            JSONObject animal = cardData.optJSONObject("animal");
            JSONObject collectDetail = cardData.optJSONObject("collectDetail");
            JSONArray cardList = collectDetail == null ? null : collectDetail.optJSONArray("cardList");
            if (animal == null || cardList == null) {
                return;
            }
            String animalId = animal.optString("animalId");
            String bookId = animal.optString("bookId");
            for (int i = 0; i < cardList.length(); i++) {
                if (DodoRequestGate.isStopped()) {
                    break;
                }
                JSONObject card = cardList.optJSONObject(i);
                if (card == null || !card.optBoolean("scratchable", false) || card.optBoolean("scratched", false)) {
                    continue;
                }
                String cardInstanceId = card.optString("cardInstanceId");
                if (cardInstanceId.isEmpty()) {
                    continue;
                }
                JSONObject res = parse(AntDodoRpcCall.scratchCard(animalId, bookId, cardInstanceId));
                if (res != null && MessageUtil.checkResultCode(TAG, res)) {
                    JSONObject resData = res.optJSONObject("data");
                    int energyGram = resData == null ? 0 : resData.optInt("energyGram");
                    Log.forest("神奇物种🦕刮刮卡" + getAnimalInfo(animal) + "获得" + energyGram + "g能量");
                    DodoRequestGate.pause(500L);
                }
            }
        } catch (Throwable t) {
            Log.i(TAG, "scratchNewCard err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static String getAnimalInfo(JSONObject animal) {
        if (animal == null) {
            return "";
        }
        String ecosystem = animal.optString("ecosystem", "未知专辑");
        String name = animal.optString("name", "未知动物");
        String fantasticLevel = animal.optString("fantasticLevel", "Unknown");
        return "#[" + ecosystem + "]" + name + "[" + FantasticLevel.valueOf(fantasticLevel).nickName() + "]";
    }

    private void checkAnimalAndGiftToFriend(JSONObject animal) {
        if (animal == null || !giftToFriend.getValue() || useCollectTimingType.getValue() != TimingType.LAST_DAY) {
            return;
        }
        String targetUserId = getGiftToFriendTargetUserId();
        if (targetUserId == null) {
            return;
        }
        try {
            if (!FantasticLevel.MAGIC.name().equals(animal.getString("fantasticLevel"))) {
                return;
            }
            String bookId = animal.getString("bookId");
            JSONObject jo = home();
            if (jo == null) {
                return;
            }
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data").getJSONObject("animalBook");
            if (!bookId.equals(jo.getString("bookId"))) {
                return;
            }
            DodoGiftBudget budget = giftBudget();
            if (!budget.canGift(targetUserId, System.currentTimeMillis())) {
                return;
            }
            if (Boolean.TRUE.equals(giftToFriend(animal, targetUserId))) {
                budget.markGift(targetUserId, System.currentTimeMillis());
            }
        } catch (Throwable t) {
            Log.err(TAG, "checkAnimalAndGiftToFriend err:", t);
        }
    }

    private String getGiftToFriendTargetUserId() {
        Set<String> set = giftToFriendList.getValue();
        if (set.isEmpty()) {
            return null;
        }
        for (String userId : set) {
            if (UserIdMap.getCurrentUid() == null || Objects.equals(UserIdMap.getCurrentUid(), userId)) {
                continue;
            }
            return userId;
        }
        return null;
    }

    private void giftToFriend() {
        String targetUserId = getGiftToFriendTargetUserId();
        if (targetUserId == null) {
            return;
        }
        giftToFriend(targetUserId);
    }

    private void giftToFriend(String targetUserId) {
        try {
            boolean hasMore;
            int pageStart = 0;
            DodoGiftBudget budget = giftBudget();
            do {
                if (DodoRequestGate.isStopped()) {
                    break;
                }
                JSONObject jo = parse(queryBookListWithRetry(9, pageStart));
                if (jo == null) {
                    break;
                }
                // 重试后仍是临时 SYSTEM_ERROR 时跳过本轮，不打错误日志。
                if (isTransientSystemError(jo)) {
                    break;
                }
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    if (DodoRequestGate.isStopped()) {
                        return;
                    }
                    jo = bookForUserList.getJSONObject(i);
                    String collectProgress = jo.getString("collectProgress");
                    if (collectProgress.startsWith("0/") || !isQueryBookInfo(jo, 1)) {
                        continue;
                    }
                    if (!budget.canGift(targetUserId, System.currentTimeMillis())) {
                        Log.record("赠送卡片⏹️今日已达赠卡上限：" + budget.totalToday(System.currentTimeMillis())
                                + "/" + budget.dailyLimit());
                        return;
                    }
                    String bookId = jo.getJSONObject("animalBookResult").getString("bookId");
                    giftToFriend(bookId, targetUserId);
                }
            } while (hasMore);
        } catch (Throwable t) {
            Log.err(TAG, "giftToFriend err:", t);
        }
    }

    private void giftToFriend(String bookId, String targetUserId) {
        try {
            JSONObject jo = parse(AntDodoRpcCall.queryBookInfo(bookId));
            if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray animalForUserList = jo.getJSONObject("data").optJSONArray("animalForUserList");
            if (animalForUserList == null) {
                return;
            }
            int star = FantasticLevelType.stars[giftToFriendFantasticLevelType.getValue()];
            DodoGiftBudget budget = giftBudget();
            for (int i = 0; i < animalForUserList.length(); i++) {
                if (DodoRequestGate.isStopped()) {
                    return;
                }
                JSONObject animalForUser = animalForUserList.getJSONObject(i);
                if (animalForUser.optInt("star") < star) {
                    continue;
                }
                int count = animalForUser.getJSONObject("collectDetail").optInt("count");
                if (count <= 0) {
                    continue;
                }
                JSONObject animal = animalForUser.getJSONObject("animal");
                for (int j = 0; j < count; j++) {
                    if (DodoRequestGate.isStopped()) {
                        return;
                    }
                    // 重复卡多时一轮可能上百次 social，按每日总量 + 单好友上限收口
                    if (!budget.canGift(targetUserId, System.currentTimeMillis())) {
                        return;
                    }
                    if (!giftToFriend(animal, targetUserId)) {
                        return;
                    }
                    budget.markGift(targetUserId, System.currentTimeMillis());
                    DodoRequestGate.pause(500L);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "giftToFriend err:", th);
        }
    }

    private Boolean giftToFriend(JSONObject animal, String targetUserId) {
        try {
            String animalId = animal.getString("animalId");
            if (targetUserId.equals(UserIdMap.getCurrentUid())) {
                return false;
            }
            ;
            JSONObject jo = parse(AntDodoRpcCall.social(animalId, targetUserId));
            if (jo != null && MessageUtil.checkResultCode(TAG, jo)) {
                Log.forest("赠送卡片🦕[" + UserIdMap.getMaskName(targetUserId) + "]" + getAnimalInfo(animal));
                return true;
            }
        } catch (Throwable th) {
            Log.err(TAG, "giftToFriend err:", th);
        }
        return false;
    }

    public enum PropGroup {
        COLLECT_ANIMAL, COLLECT_HISTORY_ANIMAL, ADD_COLLECT_TO_FRIEND_LIMIT, UNIVERSAL_CARD;

        public final String[] nickNames = {"抽卡道具", "历史图鉴随机卡道具", "抽好友卡道具", "万能卡道具"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }

    public enum BookStatus {
        NOT_START, DOING, END;

        public final String[] nickNames = {"未开启", "进行中", "已结束"};

        public String nickName() {
            return nickNames[ordinal()];
        }

        public Boolean match(String status) {
            if (name().equals(NOT_START.name())) {
                return false;
            }
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum BookCollectedStatus {
        NOT_COMPLETED, COMPLETED;

        public Boolean match(String status) {
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum MedalGenerationStatus {
        CAN_NOT_GENERATE, CAN_GENERATE, GENERATED;

        public final String[] nickNames = {"收集中", "已集齐", "已合成"};

        public String nickName() {
            return nickNames[ordinal()];
        }

        public Boolean match(String status) {
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum FantasticLevel {
        COMMON, RARE, MAGIC;

        public final String[] nickNames = {"普通", "稀有", "神奇"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }

    public interface TimingType {
        int EVERY_DAY = 0;
        int LAST_DAY = 1;

        String[] nickNames = {"每天使用", "专辑最后一天"};
    }

    public interface CollectToFriendType {

        int NONE = 0;
        int COLLECT = 1;
        int NOT_COLLECT = 2;

        String[] nickNames = {"不帮抽", "帮抽已选好友", "帮抽未选好友"};

    }

    public interface BookStatusType {
        int ALL = 0;
        int END = 1;
        int DOING = 2;

        String[] nickNames = {"全部图鉴", "往期图鉴", "本期图鉴"};
        String[] types = {"ALL", "END", "DOING"};
    }

    public interface BookCollectedStatusType {
        int ALL = 0;
        int NOT_COMPLETED = 1;
        int COMPLETED = 2;

        String[] nickNames = {"全部状态", "未完成收集", "已完成收集"};
        String[] types = {"ALL", "NOT_COMPLETED", "COMPLETED"};
    }

    public interface MedalGenerationStatusType {
        int ALL = 0;
        int CAN_NOT_GENERATE = 1;
        int CAN_GENERATE = 2;
        int GENERATED = 3;

        String[] nickNames = {"全部类型", "未能合成", "可以合成", "已经合成"};
        String[] types = {"ALL", "CAN_NOT_GENERATE", "CAN_GENERATE", "GENERATED"};
    }

    public interface FantasticLevelType {
        int COMMON = 0;
        int RARE = 1;
        int MAGIC = 2;

        String[] nickNames = {"普通", "稀有", "神奇"};
        int[] stars = {1, 2, 3};
    }
}
