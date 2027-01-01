package io.github.daqinshihuang.sesame.model.task.antForest;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.daqinshihuang.sesame.data.RuntimeInfo;
import io.github.daqinshihuang.sesame.data.task.ModelTask.ChildModelTask;
import io.github.daqinshihuang.sesame.entity.CollectEnergyEntity;
import io.github.daqinshihuang.sesame.entity.FriendWatch;
import io.github.daqinshihuang.sesame.entity.RpcEntity;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.hook.Toast;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.util.JankTrace;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.NotificationUtil;
import io.github.daqinshihuang.sesame.util.RandomUtil;
import io.github.daqinshihuang.sesame.util.Statistics;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.TodayLedger;
import io.github.daqinshihuang.sesame.util.XHelpers;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 蚂蚁森林 | 能量收取。
 * <p>承载首页/好友页查询、能量球收取（批量、双击、炸弹卡判定）、蹲点收取、
 * 礼盒与复活回赠、倍卡额外能量，以及医疗健康能量产出与收割。
 * <p>配置项与运行态由宿主 {@link AntForestV2} 持有（同包直读），本类只做流程编排。
 */
final class AntForestEnergy {

    private static final String TAG = AntForestEnergy.class.getSimpleName();

    private final AntForestV2 host;

    /**
     * 本轮收能量被跳过的首个原因（空串表示没有跳过）。
     * <p>收能量各入口的 return 分支很多，过去全靠 `Log.i` 写调试日志，运行日志里等于静默：
     * 首页异常包、好友榜失败、闸门拦截都只表现为「本轮完成」却一克没收到。
     * 这里统一记下第一条原因，由宿主在收尾时打一条明确结论。
     */
    private static volatile String firstSkipReason = "";

    /** 本轮是否已打过「收取请求被闸门拦下」的日志，避免几十个好友刷屏。 */
    private static volatile boolean gateDeniedLogged = false;

    /** 记录一条跳过原因（只保留本轮第一条），供收尾小结使用。 */
    static void noteSkipReason(String reason) {
        if (reason == null || reason.trim().isEmpty() || !firstSkipReason.isEmpty()) {
            return;
        }
        firstSkipReason = reason.trim();
    }

    /** 本轮跳过原因：没有跳过时返回空串。 */
    static String skipReason() {
        return firstSkipReason;
    }

    /** 每轮开头清空跳过原因。 */
    static void resetSkipReason() {
        firstSkipReason = "";
        gateDeniedLogged = false;
    }

    /** 抢点时段（蹲点集中触发）临时放开的森林子任务并发上限，与 SystemChildTaskExecutor 对齐 */
    private static final int BOOST_CHILD_TASK_THREADS =
            io.github.daqinshihuang.sesame.data.task.SystemChildTaskExecutor.BOOST_CHILD_TASK_THREADS;
    /** 抢点并发放开的持续窗口（毫秒）：覆盖蹲点集中触发到收取完成 */
    private static final long BOOST_CONCURRENCY_WINDOW_MS = 60_000L;

    /** 并发收取的整体等待上限（分钟）：超时说明线程被阻塞，直接放弃剩余好友，避免拖住整轮 */
    private static final long PARALLEL_COLLECT_TIMEOUT_MINUTES = 10L;

    AntForestEnergy(AntForestV2 host) {
        this.host = host;
    }

    /**
     * 只按「本次回包」判断是否命中森林限制提示：命中时置本轮标记、计入受限统计并写日志。
     *
     * <p>不读取历史标记——主页数据本身与「能否收取」是两件事：已经受限后拿到的有效主页
     * 仍要供打地鼠、受赠道具、倍卡、合种等步骤使用，不能因为旧标记把新数据一并丢掉。
     */
    private boolean detectForestRestriction(String response) {
        String notice = response;
        if (response != null && !response.isEmpty()) {
            try {
                String resultDesc = new JSONObject(response).optString("resultDesc");
                if (!resultDesc.isEmpty()) {
                    notice = resultDesc;
                }
            } catch (Throwable ignored) {
                // 非 JSON 文本也允许直接按关键字检测
            }
        }
        if (notice != null && notice.contains(io.github.daqinshihuang.sesame.model.base.TaskCommon.FOREST_RESTRICT_NOTICE)) {
            AntForestV2.hasErrorWait = true;
            io.github.daqinshihuang.sesame.model.base.TaskCommon.checkForestRestrict(notice);
            return true;
        }
        return false;
    }

    /** 原始回包直接识别封禁，同时设置本模块本轮停止标记，避免仅靠全局状态被并发穿透。 */
    private boolean blockForestCollectIfBanned(String response) {
        detectForestRestriction(response);
        return AntForestV2.hasErrorWait || io.github.daqinshihuang.sesame.model.base.TaskCommon.isForestRestricted();
    }

    /** 能量总览：数量、活力值、榜单与今日得失 */
    void forestEnergyInfo() {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.queryHomePage());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray bubbles = jo.getJSONArray("bubbles");
            int bubblesNumber = bubbles.length();

            if (!jo.has("userBaseInfo")) {
                return;
            }
            JSONObject userBaseInfo = jo.getJSONObject("userBaseInfo");
            int currentEnergy = userBaseInfo.optInt("currentEnergy", 0);
            int totalCertCount = userBaseInfo.optInt("totalCertCount", 0);
            if (!jo.has("userVitalityInfo")) {
                return;
            }
            JSONObject userVitalityInfo = jo.getJSONObject("userVitalityInfo");
            int totalVitalityAmount = userVitalityInfo.optInt("totalVitalityAmount", 0);

            jo = new JSONObject(AntForestRpcCall.queryDynamicsIndex());
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            if (!jo.has("todayEnergySummary")) {
                return;
            }
            JSONObject todayEnergySummary = jo.getJSONObject("todayEnergySummary");
            int obtainTotal = todayEnergySummary.optInt("obtainTotal", 0);
            int robbedTotal = todayEnergySummary.optInt("robbedTotal", 0);
            TodayLedger.snapshot("能量余额", currentEnergy + "g");
            TodayLedger.snapshot("首页气泡", bubblesNumber + "个");
            TodayLedger.snapshot("服务端今日收取", obtainTotal + "g（含非本模块来源）");

            //获取能量日榜top
            jo = new JSONObject(AntForestRpcCall.queryTopEnergyRanking("energyRank", "day"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (!jo.has("myself")) {
                return;
            }
            JSONObject myself = jo.getJSONObject("myself");
            int dayenergySummation = myself.optInt("energySummation", 0);
            int dayrank = myself.optInt("rank", 0);

            //获取能量周榜top
            jo = new JSONObject(AntForestRpcCall.queryTopEnergyRanking("energyRank", "week"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (!jo.has("myself")) {
                return;
            }
            myself = jo.getJSONObject("myself");
            int weekenergySummation = myself.optInt("energySummation", 0);
            int weekrank = myself.optInt("rank", 0);

            //获取能量总榜top
            jo = new JSONObject(AntForestRpcCall.queryTopEnergyRanking("energyRank", "total"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (!jo.has("myself")) {
                return;
            }
            myself = jo.getJSONObject("myself");
            int totalenergySummation = myself.optInt("energySummation", 0);
            int totalrank = myself.optInt("rank", 0);

            //获取偷我日榜top
            String dayenergySummationtop3 = "偷我日榜top3:";
            String userId;
            int energySummation;
            jo = new JSONObject(AntForestRpcCall.queryTopEnergyRanking("robRank", "day"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (!jo.has("friendRanking")) {
                return;
            }
            JSONArray friendRankings = jo.getJSONArray("friendRanking");
            for (int i = 0; i < (Math.max(friendRankings.length(), 3)); i++) {
                if (ForestRequestGate.isStopped()) {
                    break;
                }
                JSONObject friendRanking = friendRankings.getJSONObject(i);
                energySummation = friendRanking.optInt("energySummation", 0);
                if (energySummation == 0) {
                    break;
                }
                userId = friendRanking.optString("userId", null);
                dayenergySummationtop3 = dayenergySummationtop3 + "[" + UserIdMap.getShowName(userId) + "]" + energySummation + "g;";
            }

            //获取偷我周榜top
            String weekenergySummationtop3 = "偷我周榜top3:";
            jo = new JSONObject(AntForestRpcCall.queryTopEnergyRanking("robRank", "week"));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            if (!jo.has("friendRanking")) {
                return;
            }
            friendRankings = jo.getJSONArray("friendRanking");
            for (int i = 0; i < (Math.max(friendRankings.length(), 3)); i++) {
                if (ForestRequestGate.isStopped()) {
                    break;
                }
                JSONObject friendRanking = friendRankings.getJSONObject(i);
                energySummation = friendRanking.optInt("energySummation", 0);
                if (energySummation == 0) {
                    break;
                }
                userId = friendRanking.optString("userId", null);
                weekenergySummationtop3 = weekenergySummationtop3 + "[" + UserIdMap.getShowName(userId) + "]" + energySummation + "g;";
            }
            String ForestInfo = "森林榜单🌳收取" + obtainTotal + "g;被收" + robbedTotal + "g;能量球" + bubblesNumber + "个;活力值" + totalVitalityAmount + ";当前能量" + currentEnergy + "g;证书" + totalCertCount + ";😡" + dayenergySummationtop3 + weekenergySummationtop3 + "😁日榜第" + dayrank + "名:" + dayenergySummation + "g;周榜第" + weekrank + "名:" + weekenergySummation + "g;总榜第" + totalrank + "名:" + totalenergySummation + "g;";
            Log.info(ForestInfo);

        } catch (Throwable th) {
            Log.err(TAG, "forestEnergyInfo err:", th);
        }
    }

    /** 1V1 能量挑战收取 */
    void collectPkEnergy() {
        if (io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量")) {
            return;
        }
        try {
            JSONObject pkObject = new JSONObject(AntForestRpcCall.queryTopEnergyChallengeRanking());
            if (!MessageUtil.checkResultCode(TAG + "获取PK排行榜失败:", pkObject)) {
                Log.error("获取PK排行榜失败: " + pkObject.optString("resultDesc"));
            } else {
                if (!"JOIN".equals(pkObject.optString("rankMemberStatus"))) {
                    Log.record("未加入PK排行榜");
                    return;
                }
                collectFriendsEnergy(pkObject, "PK");
                //继续处理靠后的PK好友
                JSONArray totalData = pkObject.optJSONArray("totalData");
                if (totalData == null || totalData.length() == 0) {
                    Log.record("PK好友排行榜为空，跳过");
                    return;
                }
                List<String> pkIdList = new ArrayList<>();
                for (int pos = 20; pos < totalData.length(); pos++) {
                    if (ForestRequestGate.isStopped()) {
                        break;
                    }
                    if (io.github.daqinshihuang.sesame.model.base.TaskCommon.isForestRestricted()) {
                        break;
                    }
                    JSONObject pkFriend = totalData.getJSONObject(pos);
                    String userId = pkFriend.getString("userId");
                    if (Objects.equals(userId, host.selfId)) {
                        continue; //如果是自己则跳过
                    }
                    pkIdList.add(userId);
                    if (pkIdList.size() == 20) {
                        collectFriendsEnergy(pkIdList, "PK");
                        pkIdList.clear();
                    }
                }
                if (!pkIdList.isEmpty()) {
                    collectFriendsEnergy(pkIdList, "PK");
                }
                Log.forest("收取PK能量🧾完成！");
            }
        } catch (Exception e) {
            Log.printStackTrace(TAG, e);
        }
    }

    /** 异步收取子任务结束回调：计数归零后唤醒宿主 run() 的等待 */
    void notifyMain() {
        if (host.taskCount.decrementAndGet() < 1) {
            synchronized (host) {
                host.notifyAll();
            }
        }
    }

    JSONObject querySelfHome() {
        JSONObject userHomeObject = null;
        try {
            long start = System.currentTimeMillis();
            String response = AntForestRpcCall.queryHomePage();
            // 只看本次回包是否受限：已受限时拿到的有效主页仍要留给其它森林步骤用，
            // 不能因为 hasErrorWait/forestRestricted 已置位就把这份数据丢掉。
            if (detectForestRestriction(response)) {
                return null;
            }
            userHomeObject = new JSONObject(response);
            long end = System.currentTimeMillis();
            long serverTime = userHomeObject.optLong("now", 0);
            // 异常响应可能缺少 now，仅在拿到有效服务端时间时校准。
            if (serverTime > 0) {
                AntForestV2.offsetTimeMath.nextInteger((int) ((start + end) / 2 - serverTime));
            }
            //兼容组队模式
            if (AntForestTeam.isTeam(userHomeObject)) {
                JSONObject teamHomeResult = userHomeObject.optJSONObject("teamHomeResult");
                JSONObject mainMember = teamHomeResult != null ? teamHomeResult.optJSONObject("mainMember") : null;
                //取出组队模式下的selfHomeObject
                if (mainMember != null) {
                    Iterator<String> keyIterator = mainMember.keys();
                    while (keyIterator.hasNext()) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        String key = keyIterator.next();
                        Object value = mainMember.get(key);
                        //将道具卡详情存为一般森林主页格式，以便统一解析
                        if (key.equals("usingUserProps")) {
                            key = "usingUserPropsNew";
                        }
                        userHomeObject.put(key, value);
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
            // 网络错误包没有 now 字段:返回 null 让调用方跳过,
            // 否则错误对象会被当主页继续解析,错误级联到下游
            if (userHomeObject == null || !userHomeObject.has("now")) {
                return null;
            }
        }
        return userHomeObject;
    }

    JSONObject queryFriendHome(String userId) {
        JSONObject userHomeObject = null;
        try {
            long start = System.currentTimeMillis();
            String response = AntForestRpcCall.queryFriendHomePage(userId);
            if (blockForestCollectIfBanned(response)) {
                return null;
            }
            userHomeObject = new JSONObject(response);
            long end = System.currentTimeMillis();
            long serverTime = userHomeObject.optLong("now", 0);
            if (serverTime > 0) {
                AntForestV2.offsetTimeMath.nextInteger((int) ((start + end) / 2 - serverTime));
            }
            // 对时偏差喂给 offsetTimeMath 即可，不写日志
        } catch (Throwable t) {
            Log.printStackTrace(t);
            // 同 querySelfHome:缺 now 视为无效响应,返回 null
            if (userHomeObject == null || !userHomeObject.has("now")) {
                return null;
            }
        }
        return userHomeObject;
    }

    JSONObject collectSelfEnergy() {
        try {
            JSONObject selfHomeObject = querySelfHome();
            // 空对象/缺 now 都是异常应答（闸门拦截、RPC 降级或网络错误包）：未熔断时重试一次，
            // 否则一个异常包就会让本轮自己能量静默漏收
            if (!isUsableHome(selfHomeObject) && !ForestRequestGate.isStopped()) {
                // 这次空值是「受限被拦下」而不是无响应：重试只会再撞一次限制，直接收口。
                // 只看「是否受限」——判错（hasErrorWait）仍按原逻辑重试一次，
                // 因为主页字段还要供打地鼠、受赠道具等其它森林任务使用，不能连带丢掉。
                if (io.github.daqinshihuang.sesame.model.base.TaskCommon.isForestRestricted()) {
                    io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量");
                    noteSkipReason("森林封禁");
                    return null;
                }
                Log.record("收取自己能量⚠️首页应答异常[" + describeHome(selfHomeObject) + "]#重试一次");
                selfHomeObject = querySelfHome();
            }
            if (selfHomeObject != null) {
                if (AntForestGame.isWhackMoleClosed()) {
                    JSONObject propertiesObject = selfHomeObject.optJSONObject("properties");
                    if (propertiesObject != null) {
                        if (Objects.equals("Y", propertiesObject.optString("whackMole"))) {
                            if (WhackMole.closeWhackMole()) {
                                Log.forest("6秒拼手速🧾关闭成功");
                            } else {
                                Log.forest("6秒拼手速⚠️关闭失败");
                            }
                        }
                    }
                }
                String nextAction = selfHomeObject.optString("nextAction");
                if ("WhackMole".equalsIgnoreCase(nextAction)) {
                    Log.record("检测到6秒拼手速强制弹窗，先执行拼手速");
                    AntForestGame.checkAndHandleWhackMole();
                }
                return collectUserEnergy(UserIdMap.getCurrentUid(), selfHomeObject, "ordinary");
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        // 两次都没能拿到有效首页：必须写进运行日志，不能只留一句「本轮完成」
        Log.record("收取自己能量⚠️未能拿到有效首页#本轮自己能量未收取");
        noteSkipReason("自己首页查询失败");
        return null;
    }

    /** 首页应答是否有效（可用于读取主页字段）：null 或缺少 now 都算异常应答。 */
    static boolean isUsableHome(JSONObject home) {
        return home != null && home.has("now");
    }

    /** 首页应答的简短描述：用于区分空响应（闸门/降级）、带错误码的业务失败与字段缺失。 */
    private static String describeHome(JSONObject home) {
        if (home == null) {
            return "无响应";
        }
        if (home.length() == 0) {
            return "空响应(请求可能被本地闸门拦下)";
        }
        String code = home.optString("resultCode", home.optString("code", ""));
        String memo = home.optString("memo", home.optString("desc", home.optString("resultDesc", "")));
        if (!code.isEmpty() || !memo.isEmpty()) {
            return code + "/" + memo;
        }
        return "缺少now与resultCode";
    }

    /** 今天是否已确认被森林处罚（USER_HAS_BEEN_PUNISHED）：处罚期间收取/浇水都必然失败 */
    static boolean isPunishedToday() {
        return Status.hasFlagToday("forest::punished");
    }

    /** 记录处罚状态：只在首次写日志，避免每个好友都刷一条；当天标记过期后自动恢复 */
    static void markPunishedToday(String resultDesc) {
        if (Status.hasFlagToday("forest::punished")) {
            return;
        }
        Status.flagToday("forest::punished");
        Log.forest("账号被蚂蚁森林限制⛔" + resultDesc + "#今日暂停收取与浇水，解封后自动恢复");
    }

    JSONObject collectFriendEnergy(String userId, String getType) {
        if (AntForestV2.hasErrorWait || io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量")) {
            return null;
        }
        // 处罚期间不再逐个好友发请求：每次都是同一个处罚应答，空耗且可能加重处罚
        if (isPunishedToday()) {
            return null;
        }
        if (Status.hasFlagToday("forest::notFriend::" + userId)) {
            return null;
        }
        // 能量罩未过期：当日已看过该好友主页，跳过重复请求，等保护罩到期后再收
        if (Status.getFriendShieldUntil(userId) > System.currentTimeMillis()) {
            return null;
        }
        try {
            JSONObject userHomeObject = queryFriendHome(userId);
            if (userHomeObject != null) {
                return collectUserEnergy(userId, userHomeObject, getType);
            }
        } catch (Throwable t) {
            Log.printStackTrace(t);
        }
        return null;
    }

    JSONObject collectUserEnergy(String userId, JSONObject userHomeObject, String getType) {
        if (ForestCollectPolicy.shouldSkipCollect(AntForestV2.hasErrorWait,
                io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量"),
                isPunishedToday())) {
            // 三种跳过原因（本轮已判错 / 森林封禁 / 已确认处罚）必须落到小结里，不能让调用方以为收过了
            noteSkipReason(AntForestV2.hasErrorWait ? "本轮已判错停止收能量"
                    : (isPunishedToday() ? "账号已被森林处罚" : "森林封禁"));
            return userHomeObject;
        }
        try {
            if (!MessageUtil.checkResultCode(TAG, userHomeObject)) {
                String code = userHomeObject.optString("resultCode", "");
                String memo = userHomeObject.optString("memo", "");
                if ("USER_HAS_BEEN_PUNISHED".equals(code)) {
                    markPunishedToday(userHomeObject.optString("resultDesc", memo));
                    noteSkipReason("账号已被森林处罚");
                    return userHomeObject;
                }
                if ("302".equals(code) || "NOT_FRIEND".equals(code) || "非好友".equals(memo)) {
                    if (!Status.hasFlagToday("forest::notFriend::" + userId)) {
                        Status.flagToday("forest::notFriend::" + userId);
                        Log.forest("[" + UserIdMap.getMaskName(userId) + "]已不是好友，今日不再尝试收取");
                    }
                    return userHomeObject;
                }
                // 以前这里只有 Log.i（调试日志）：运行日志里完全静默，用户只看到「本轮完成」却没收到能量。
                // 空对象=请求被本地闸门拦下（根本没发出去），其它=服务端业务失败
                noteSkipReason("主页响应异常[" + describeHome(userHomeObject) + "]");
                if (Objects.equals(userId, host.selfId)) {
                    Log.forest("收取自己能量⚠️主页响应异常[" + describeHome(userHomeObject)
                            + "]#本轮自己能量未收取");
                }
                return userHomeObject;
            }

            long serverTime = userHomeObject.optLong("now", -1);
            if (!ForestCollectPolicy.isUsableServerTime(serverTime)) {
                if (Objects.equals(userId, host.selfId)) {
                    Log.forest("收取自己能量⚠️自己主页无有效时间戳，本轮跳过自己能量");
                    noteSkipReason("自己主页无有效时间戳");
                } else {
                    Log.forest("[" + UserIdMap.getMaskName(userId) + "]好友主页无有效时间戳，本轮跳过");
                }
                return null;
            }
            boolean isSelf = Objects.equals(userId, host.selfId);
            String userName;
            boolean isCollectEnergy;
            //默认收炸弹能量
            boolean isBombCollectenergy = true;
            if (getType.equals("PK")) {
                // PK 森友大多不是好友，userBaseInfo 可能不下发；缺字段直接抛异常会把该森友整条跳过
                JSONObject userBaseInfo = userHomeObject.optJSONObject("userBaseInfo");
                String displayName = userBaseInfo == null ? "" : userBaseInfo.optString("displayName");
                userName = (StringUtil.isEmpty(displayName) ? UserIdMap.getMaskName(userId) : displayName)
                        + "(PK森友)";
                isCollectEnergy = true;
            } else {
                userName = UserIdMap.getMaskName(userId);
                isCollectEnergy = host.collectEnergy.getValue() && !host.dontCollectMap.contains(userId);
            }

            if (isSelf) {
                Log.record("进入[" + userName + "]的蚂蚁森林");
                updateUsingPropsEndTime(userHomeObject);
            } else {
                if (isCollectEnergy) {
                    JSONArray jaProps = userHomeObject.optJSONArray("usingUserPropsNew");
                    if (jaProps == null) {
                        jaProps = userHomeObject.optJSONArray("usingUserProps");
                    }
                    if (jaProps == null) {
                        // 没有道具字段不代表有保护罩：按无罩处理，继续走收取
                        jaProps = new JSONArray();
                    }
                    for (int i = 0; i < jaProps.length(); i++) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject joProp = jaProps.optJSONObject(i);
                        if (joProp == null) {
                            continue;
                        }
                        String propGroup = joProp.optString("propGroup", "");
                        if (Objects.equals("shield", propGroup)) {
                            long shieldEndTime = joProp.optLong("endTime", 0L);
                            if (shieldEndTime > serverTime) {
                                long shieldRemain = shieldEndTime - serverTime;
                                long localShieldUntil = System.currentTimeMillis() + shieldRemain;
                                Status.setFriendShieldUntil(userId, localShieldUntil);
                                Log.record("[" + userName + "]能量罩保护到[" + TimeUtil.getCommonDateS(shieldEndTime)
                                        + "]#到期前不再重复扫描");
                                isCollectEnergy = false;
                                JSONArray jaBubbles = userHomeObject.optJSONArray("bubbles");
                                for (int ii = 0; jaBubbles != null && ii < jaBubbles.length(); ii++) {
                                    if (ForestRequestGate.isStopped()) {
                                        break;
                                    }
                                    JSONObject canbubble = jaBubbles.optJSONObject(ii);
                                    if (canbubble == null) {
                                        continue;
                                    }
                                    String shieldBubbleStatus = canbubble.optString("collectStatus", "");
                                    if (!ForestCollectPolicy.isKnownCollectStatus(shieldBubbleStatus)) {
                                        continue;
                                    }
                                    long bubbleId = canbubble.optLong("id", 0L);
                                    switch (AntForestV2.CollectStatus.valueOf(shieldBubbleStatus)) {
                                        case AVAILABLE:
                                            break;
                                        case WAITING:
                                            long produceTime = canbubble.optLong("produceTime", 0L);
                                            //如果保护罩不能覆盖能量成熟时间
                                            if (produceTime < shieldEndTime) {
                                                break;
                                            }
                                            if (host.checkIntervalInt + host.checkIntervalInt / 2 > produceTime - serverTime) {
                                                if (host.hasChildTask(getBubbleTimerTid(userId, bubbleId))) {
                                                    break;
                                                }
                                                host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName));
                                                Log.record("[" + userName + "]能量保护罩时间[" + TimeUtil.getCommonDate(shieldEndTime) + "]#未覆盖能量球成熟时间[" + TimeUtil.getCommonDate(produceTime) + "]");
                                                Log.record("添加蹲点收取🪂[" + userName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                            } else {
                                                Log.i("用户[" + userName + "]能量成熟时间: " + TimeUtil.getCommonDate(produceTime));
                                            }
                                            break;
                                    }
                                }
                                break;
                            }
                        }
                        if (Objects.equals("energyBombCard", propGroup)) {
                            if (joProp.optLong("endTime", 0L) > serverTime) {
                                Log.record("[" + userName + "]使用了炸弹卡");
                                if (userHomeObject.has("bubbles")) {
                                    JSONArray jaBubbles = userHomeObject.optJSONArray("bubbles");
                                    for (int ii = 0; jaBubbles != null && ii < jaBubbles.length(); ii++) {
                                        if (ForestRequestGate.isStopped()) {
                                            break;
                                        }
                                        JSONObject Bombubble = jaBubbles.optJSONObject(ii);
                                        if (Bombubble == null) {
                                            continue;
                                        }
                                        int remainEnergy = Bombubble.optInt("remainEnergy");
                                        //存在小于预设值
                                        if (remainEnergy < host.CollectBombEnergyLimit.getValue()) {
                                            isBombCollectenergy = false;
                                        } else {
                                            Log.record("[" + userName + "]炸弹能量[" + remainEnergy + "g]>设定值[" + host.CollectBombEnergyLimit.getValue() + "g]");
                                            isBombCollectenergy = true;
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!isBombCollectenergy) {
                isCollectEnergy = false;
            }

            if (isCollectEnergy) {
                JSONArray jaBubbles = userHomeObject.optJSONArray("bubbles");
                if (jaBubbles == null) {
                    // 主页缺 bubbles 字段：记原因，避免「没收到」被当成「没有能量」
                    noteSkipReason("主页缺少bubbles字段[" + UserIdMap.getMaskName(userId) + "]");
                    if (Objects.equals(userId, host.selfId)) {
                        Log.forest("收取自己能量⚠️自己主页缺少bubbles字段#本轮自己能量未收取");
                    }
                    return userHomeObject;
                }
                List<Long> bubbleIdList = new ArrayList<>();
                for (int i = 0; i < jaBubbles.length(); i++) {
                    if (ForestRequestGate.isStopped()) {
                        break;
                    }
                    JSONObject bubble = jaBubbles.optJSONObject(i);
                    if (bubble == null) {
                        continue;
                    }
                    int remainEnergy = bubble.optInt("remainEnergy", 0);
                    long bubbleId = bubble.optLong("id", 0L);
                    String bubbleStatus = bubble.optString("collectStatus", "");
                    if (!ForestCollectPolicy.isKnownCollectStatus(bubbleStatus)) {
                        continue;
                    }
                    switch (AntForestV2.CollectStatus.valueOf(bubbleStatus)) {
                        case AVAILABLE:
                            //用阈值判断单个能量球需收取情况
                            if (host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.ALL) {
                                bubbleIdList.add(bubbleId);
                            } else if ((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.OVER_THRESHOLD) && (remainEnergy >= host.CollectSelfEnergyThreshold.getValue())) {
                                bubbleIdList.add(bubbleId);
                            } else if (((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.BELOW_THRESHOLD) && (remainEnergy <= host.CollectSelfEnergyThreshold.getValue()))) {
                                bubbleIdList.add(bubbleId);
                            }
                            break;
                        case WAITING:
                            long produceTime = bubble.optLong("produceTime", 0L);
                            if (host.checkIntervalInt + host.checkIntervalInt / 2 > produceTime - serverTime) {
                                if (host.hasChildTask(getBubbleTimerTid(userId, bubbleId))) {
                                    break;
                                }
                                if (host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.ALL) {
                                    host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName));
                                    Log.record("添加蹲点收取🪂[" + userName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                } else if ((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.OVER_THRESHOLD) && (remainEnergy >= host.CollectSelfEnergyThreshold.getValue())) {
                                    host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName));
                                    Log.record("添加蹲点收取🪂[" + userName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                } else if (((host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.BELOW_THRESHOLD) && (remainEnergy <= host.CollectSelfEnergyThreshold.getValue()))) {
                                    host.addChildTask(new BubbleTimerTask(userId, bubbleId, produceTime, userName));
                                    Log.record("添加蹲点收取🪂[" + userName + "]在[" + TimeUtil.getCommonDate(produceTime) + "]执行");
                                }
                            } else {
                                Log.i("用户[" + userName + "]能量成熟时间: " + TimeUtil.getCommonDate(produceTime));
                            }
                            break;
                    }
                }
                if (!bubbleIdList.isEmpty()) {
                    int estimatedEnergy = 0;
                    for (int i = 0; i < jaBubbles.length(); i++) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject bubble = jaBubbles.optJSONObject(i);
                        if (bubble != null && bubbleIdList.contains(bubble.optLong("id"))
                                && "AVAILABLE".equals(bubble.optString("collectStatus"))) {
                            estimatedEnergy += bubble.optInt("remainEnergy", 0);
                        }
                    }
                    TodayLedger.estimate("[" + userName + "]可收" + bubbleIdList.size()
                            + "个气泡，页面剩余能量合计" + estimatedEnergy + "g；以收取回包为准");
                }
                // 组队模式下走逐个收取，避免批量收取在合种场景下异常；
                // 直接复用已查询的 userHomeObject 判定组队状态，不再额外请求首页。
                if (host.batchRobEnergy.getValue() && (host.CollectSelfEnergyType.getValue() == AntForestV2.CollectSelfType.ALL) && !AntForestTeam.isTeam(userHomeObject)) {
                    Iterator<Long> iterator = bubbleIdList.iterator();
                    List<Long> batchBubbleIdList = new ArrayList<>();
                    int batchLimit = ForestCollectPolicy.clampBatchSize(ForestCollectThrottle.batchLimit(host.selfId));
                    while (iterator.hasNext()) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        batchBubbleIdList.add(iterator.next());
                        if (batchBubbleIdList.size() >= batchLimit) {
                            collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectBatchEnergyRpcEntity(userId, batchBubbleIdList)), userName);
                            batchBubbleIdList = new ArrayList<>();
                        }
                    }
                    int size = batchBubbleIdList.size();
                    if (size > 0) {
                        if (size == 1) {
                            collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectEnergyRpcEntity(null, userId, batchBubbleIdList.get(0))), userName);
                        } else {
                            collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectBatchEnergyRpcEntity(userId, batchBubbleIdList)), userName);
                        }
                    }
                } else {
                    for (Long bubbleId : bubbleIdList) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        collectEnergy(new CollectEnergyEntity(userId, userHomeObject, AntForestRpcCall.getCollectEnergyRpcEntity(null, userId, bubbleId)), userName);
                    }
                }
            }

            return userHomeObject;
        } catch (Throwable t) {
            Log.err(TAG, "collectUserEnergy err:", t);
        }
        return null;
    }

    void collectFriendsEnergy(List<String> idList, String getType) {
        if (io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量")) {
            noteSkipReason("森林封禁");
            return;
        }
        try {
            if (AntForestV2.hasErrorWait) {
                noteSkipReason("本轮已判错停止收能量");
                return;
            }
            collectFriendsEnergy(new JSONObject(AntForestRpcCall.fillUserRobFlag(new JSONArray(idList).toString())), getType);
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    void collectFriendsEnergy(JSONObject friendsObject, String getType) {
        if (AntForestV2.hasErrorWait || io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量")) {
            noteSkipReason(AntForestV2.hasErrorWait ? "本轮已判错停止收能量" : "森林封禁");
            return;
        }
        try {
            JSONArray jaFriendRanking = friendsObject.optJSONArray("friendRanking");
            if (jaFriendRanking == null) {
                // 好友榜缺 friendRanking：和「没有好友能量」不是一回事，必须记下来
                noteSkipReason("好友榜缺少friendRanking字段");
                return;
            }
            // 并发条数由宿主持有：开关打开、正处只收能量窗口、未降档三个条件同时满足才会大于 1
            int parallelLines = host.parallelCollectLines();
            if (parallelLines > 1) {
                collectFriendsEnergyParallel(jaFriendRanking, getType, parallelLines);
                return;
            }
            for (int i = 0, len = jaFriendRanking.length(); i < len; i++) {
                if (ForestRequestGate.isStopped()) {
                    break;
                }
                if (io.github.daqinshihuang.sesame.model.base.TaskCommon.isForestRestricted()) {
                    break;
                }
                // 降档到 L2 起不再访问剩余好友：继续串门本身就是风控最敏感的行为
                if (ForestCollectThrottle.shouldSkipRemainingFriends(host.selfId)) {
                    Log.record("森林降档🛑 本轮跳过剩余好友，已收能量不受影响");
                    break;
                }
                try {
                    // 卡顿归因：让卡顿日志能落到具体好友，开关关闭时是空方法
                    JankTrace.mark("收取[第" + (i + 1) + "好友]");
                    collectFriendHomeEnergy(jaFriendRanking.optJSONObject(i), getType);
                } catch (Exception t) {
                    Log.err(TAG, "collectFriendEnergy err:", t);
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * 并发收取好友能量：多条线程共用一条好友队列，收完一个取下一个。
     * <p>只有宿主判定「开关打开 + 处于只收能量时间 + 档位为 L0」时才会走到这里，串行分支保持原样。
     * 每条线程取号前仍做熔断、封禁、降档检查；一旦有好友抛异常或档位被抬高，
     * 立刻恢复原节流且只留触发降级的那条线程把剩余好友按原节拍收完，避免并发把一次异常放大成整轮失败。
     */
    private void collectFriendsEnergyParallel(JSONArray jaFriendRanking, String getType, int lines) {
        List<JSONObject> targets = new ArrayList<>();
        for (int i = 0, len = jaFriendRanking.length(); i < len; i++) {
            JSONObject friendObject = jaFriendRanking.optJSONObject(i);
            if (friendObject == null) {
                continue;
            }
            String userId = friendObject.optString("userId", "");
            // 自己与能量罩未过期的好友先剔掉，省得每条线程重复判断
            if (userId.isEmpty() || Objects.equals(userId, host.selfId)) {
                continue;
            }
            if (Status.getFriendShieldUntil(userId) > System.currentTimeMillis()) {
                continue;
            }
            targets.add(friendObject);
        }
        if (targets.isEmpty()) {
            return;
        }
        final int threads = Math.min(lines, targets.size());
        final AtomicInteger cursor = new AtomicInteger(0);
        final AtomicBoolean degraded = new AtomicBoolean(false);
        final AtomicReference<Thread> degradeOwner = new AtomicReference<>();
        host.applyParallelSpeedup(threads);
        Log.record("并发收取⚡本次开" + threads + "条线程，待收好友[" + targets.size() + "]位（仅限只收能量时间）");
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread thread = new Thread(r, "forest-parallel-collect");
            thread.setDaemon(true);
            return thread;
        });
        try {
            for (int t = 0; t < threads; t++) {
                pool.execute(() -> {
                    while (true) {
                        // 降级后只留触发降级的那条线程继续跑，其余立即退出
                        if (degraded.get() && degradeOwner.get() != Thread.currentThread()) {
                            return;
                        }
                        if (ForestRequestGate.isStopped()
                                || io.github.daqinshihuang.sesame.model.base.TaskCommon.isForestRestricted()
                                || ForestCollectThrottle.shouldSkipRemainingFriends(host.selfId)) {
                            return;
                        }
                        if (ForestCollectThrottle.level(host.selfId) > 0 && degraded.compareAndSet(false, true)) {
                            // 档位被抬高＝已经踩到风控边缘：先退回串行节拍，再把剩余好友收完
                            degradeOwner.set(Thread.currentThread());
                            host.clearParallelSpeedup();
                        }
                        int index = cursor.getAndIncrement();
                        if (index >= targets.size()) {
                            return;
                        }
                        try {
                            JankTrace.mark("收取[第" + (index + 1) + "好友]");
                            collectFriendHomeEnergy(targets.get(index), getType);
                        } catch (Throwable th) {
                            Log.err(TAG, "并发收取好友异常，本轮转串行:", th);
                            if (degraded.compareAndSet(false, true)) {
                                degradeOwner.set(Thread.currentThread());
                                host.clearParallelSpeedup();
                            }
                        }
                    }
                });
            }
            pool.shutdown();
            if (!pool.awaitTermination(PARALLEL_COLLECT_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                Log.record("并发收取⏱等待超时，剩余好友本轮放弃");
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        } finally {
            host.clearParallelSpeedup();
        }
        if (degraded.get()) {
            Log.record("并发收取⚠️本轮退回单线程节拍，剩余好友继续收取");
        }
    }

    /**
     * 处理单个好友：收能量 + 复活保护 + 礼盒。
     * <p>串行与并发两条路径共用，熔断/降档判断由调用方负责；原来循环里的 continue 在这里改为 return。
     */
    private void collectFriendHomeEnergy(JSONObject friendObject, String getType) {
        String userId = friendObject == null ? "" : friendObject.optString("userId", "");
        if (userId.isEmpty() || Objects.equals(userId, host.selfId)) {
            return;
        }
        // 好友能量罩未过期：整段跳过（含帮收保护/礼盒），避免每次启动重复进主页
        if (Status.getFriendShieldUntil(userId) > System.currentTimeMillis()) {
            return;
        }
        JSONObject userHomeObject = null;
        if (getType.equals("PK")) {
            boolean collectEnergy = true;
            if (!friendObject.optBoolean("canCollectEnergy")) {
                long canCollectLaterTime = friendObject.optLong("canCollectLaterTime", 0);
                if (canCollectLaterTime <= 0 || (canCollectLaterTime - System.currentTimeMillis() > host.checkIntervalInt)) {
                    collectEnergy = false;
                }
            }
            if (collectEnergy) {
                userHomeObject = collectFriendEnergy(userId, getType);
            }
        } else {
            if (host.collectEnergy.getValue() && !host.dontCollectMap.contains(userId)) {
                boolean collectEnergy = true;
                if (!friendObject.optBoolean("canCollectEnergy")) {
                    long canCollectLaterTime = friendObject.optLong("canCollectLaterTime", 0);
                    if (canCollectLaterTime <= 0 || (canCollectLaterTime - System.currentTimeMillis() > host.checkIntervalInt)) {
                        collectEnergy = false;
                    }
                }
                if (collectEnergy) {
                    userHomeObject = collectFriendEnergy(userId, getType);
                }
            }

            if (host.helpFriendCollectType.getValue() != AntForestV2.HelpFriendCollectType.NONE && friendObject.optBoolean("canProtectBubble") && !Status.hasFlagToday("forest::protectBubble")) {
                boolean isHelpCollect = host.helpFriendCollectList.getValue().contains(userId);
                if (host.helpFriendCollectType.getValue() != AntForestV2.HelpFriendCollectType.HELP) {
                    isHelpCollect = !isHelpCollect;
                }
                if (isHelpCollect) {
                    if (userHomeObject == null) {
                        userHomeObject = queryFriendHome(userId);
                    }
                    if (userHomeObject != null) {
                        protectFriendEnergy(userHomeObject);
                    }
                }
            }
            if (host.collectGiftBox.getValue() && friendObject.optBoolean("canCollectGiftBox", false)) {
                if (userHomeObject == null) {
                    userHomeObject = queryFriendHome(userId);
                }
                if (userHomeObject != null) {
                    collectGiftBox(userHomeObject);
                }
            }
        }
    }

    void collectGiftBox(JSONObject userHomeObject) {
        try {
            JSONObject giftBoxInfo = userHomeObject.optJSONObject("giftBoxInfo");
            JSONObject userEnergy = userHomeObject.optJSONObject("userEnergy");
            String userId = userEnergy == null ? UserIdMap.getCurrentUid() : userEnergy.optString("userId");
            if (giftBoxInfo != null) {
                JSONArray giftBoxList = giftBoxInfo.optJSONArray("giftBoxList");
                if (giftBoxList != null && giftBoxList.length() > 0) {
                    for (int ii = 0; ii < giftBoxList.length(); ii++) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        try {
                            JSONObject giftBox = giftBoxList.optJSONObject(ii);
                            String giftBoxId = giftBox == null ? "" : giftBox.optString("giftBoxId", "");
                            if (giftBoxId.isEmpty()) {
                                continue;
                            }
                            String title = giftBox.optString("title", giftBoxId);
                            JSONObject giftBoxResult = new JSONObject(AntForestRpcCall.collectFriendGiftBox(giftBoxId, userId));
                            if (!MessageUtil.checkResultCode(TAG, giftBoxResult)) {
                                continue;
                            }
                            int energy = giftBoxResult.optInt("energy", 0);
                            Log.forest("礼盒能量🎁[" + UserIdMap.getMaskName(userId) + "-" + title + "]#" + energy + "g");
                            Statistics.addData(Statistics.DataType.COLLECTED, energy);
                        } catch (Throwable t) {
                            // 单个礼盒解析/回包异常不影响后续礼盒
                            Log.printStackTrace(t);
                        } finally {
                            ForestRequestGate.pause(500);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    void protectFriendEnergy(JSONObject userHomeObject) {
        try {
            JSONArray wateringBubbles = userHomeObject.optJSONArray("wateringBubbles");
            JSONObject userEnergy = userHomeObject.optJSONObject("userEnergy");
            String userId = userEnergy == null ? UserIdMap.getCurrentUid() : userEnergy.optString("userId");
            if (wateringBubbles != null && wateringBubbles.length() > 0) {
                for (int j = 0; j < wateringBubbles.length(); j++) {
                    if (ForestRequestGate.isStopped()) {
                        break;
                    }
                    try {
                        JSONObject wateringBubble = wateringBubbles.optJSONObject(j);
                        if (wateringBubble == null
                                || !Objects.equals("fuhuo", wateringBubble.optString("bizType", ""))) {
                            continue;
                        }
                        JSONObject extInfo = wateringBubble.optJSONObject("extInfo");
                        if (extInfo != null && extInfo.optInt("restTimes", 0) == 0) {
                            Status.flagToday("forest::protectBubble");
                        }
                        if (!wateringBubble.optBoolean("canProtect", false)) {
                            continue;
                        }
                        int fullEnergy = wateringBubble.optInt("fullEnergy", 0);
                        if (fullEnergy < host.helpFriendCollectListLimit.getValue()) {
                            continue;
                        }
                        JSONObject joProtect = new JSONObject(AntForestRpcCall.protectBubble(userId));
                        if (!MessageUtil.checkResultCode(TAG, joProtect)) {
                            continue;
                        }
                        int vitalityAmount = joProtect.optInt("vitalityAmount", 0);

                        String str = "复活能量🧾[" + UserIdMap.getMaskName(userId) + "-" + fullEnergy + "g]" + (vitalityAmount > 0 ? "#活力值+" + vitalityAmount : "");
                        Log.forest(str);
                        AntForestV2.totalHelpCollected += fullEnergy;
                        Statistics.addData(Statistics.DataType.HELPED, fullEnergy);

                        break;
                    } catch (Throwable t) {
                        // 单条保护能量数据异常不中断其余记录
                        Log.printStackTrace(t);
                    } finally {
                        ForestRequestGate.pause(500);
                    }
                }
            }
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }

    /**
     * L3 降档：结束本轮收能量并冷却。
     * <p>服务端已经在提示「操作异常」，继续点只会把账号推向验证码甚至临时限制，
     * 这里复用已有的异常暂停机制收尾，等冷却结束再跑下一轮。
     */
    private void applyHeavyThrottle() {
        long until = ForestCollectThrottle.heavyPauseUntil(host.selfId);
        if (until <= System.currentTimeMillis()) {
            until = System.currentTimeMillis() + 12 * 60_000L;
        }
        RuntimeInfo.getInstance().put(RuntimeInfo.RuntimeInfoKey.ForestPauseTime, until);
        NotificationUtil.updateStatusText("异常");
        AntForestV2.hasErrorWait = true;
        Log.record("森林降档⛔ 本轮收能量已停止，冷却至 " + TimeUtil.getCommonDate(until));
    }

    void collectEnergy(CollectEnergyEntity collectEnergyEntity, String username) {
        collectEnergy(collectEnergyEntity, false, username);
    }

    void collectEnergy(CollectEnergyEntity collectEnergyEntity, Boolean joinThread, String username) {
        if (ForestCollectPolicy.shouldSkipCollect(AntForestV2.hasErrorWait,
                io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("收能量"),
                isPunishedToday())) {
            return;
        }
        Runnable runnable = () -> {
            try {
                String userId = collectEnergyEntity.getUserId();
                RpcEntity rpcEntity = collectEnergyEntity.getRpcEntity();
                boolean needDouble = collectEnergyEntity.getNeedDouble();
                boolean needRetry = collectEnergyEntity.getNeedRetry();
                int tryCount = collectEnergyEntity.addTryCount();
                int collected = 0;
                long startTime;
                // 入口先判封禁：有封禁直接退出，不进间隔门控、不发请求（对齐 Lovesky/M/Xu/byff 的安全模型）。
                if (blockForestCollectIfBanned(null)) {
                    return;
                }
                String reqMethod = rpcEntity.getRequestMethod();
                String reqData = rpcEntity.getRequestData();
                if (!ForestRequestGate.allow(AntForestRpcCall.requestKey(reqMethod, reqData),
                        AntForestRpcCall.categoryOf(reqMethod, reqData))) {
                    // 收取请求被闸门拦下（熔断/预算/同 key 超限）时请求根本没发出：
                    // 记原因并每轮打一条，避免整轮「0 收取却显示完成」
                    String why = "收取请求被闸门拦下" + (ForestRequestGate.isStopped()
                            ? "（" + ForestRequestGate.stopDetail() + "）" : "（当日预算或同key上限）");
                    noteSkipReason(why);
                    if (!gateDeniedLogged) {
                        gateDeniedLogged = true;
                        Log.record("收取能量⏸" + why + "#请求未发出");
                    }
                    return;
                }
                // 命中风控后按账号整体降档：放慢间隔并叠加抖动，避免固定节拍继续撞同一个频率模型
                double throttleFactor = ForestCollectThrottle.intervalFactor(host.selfId);
                synchronized (host.collectEnergyLockLimit) {
                    long sleep;
                    if (needDouble) {
                        collectEnergyEntity.unsetNeedDouble();
                        sleep = host.doubleCollectIntervalEntity.getInterval() - System.currentTimeMillis() + host.collectEnergyLockLimit.get();
                    } else if (needRetry) {
                        collectEnergyEntity.unsetNeedRetry();
                        sleep = host.retryIntervalInt - System.currentTimeMillis() + host.collectEnergyLockLimit.get();
                    } else {
                        sleep = host.collectIntervalEntity.getInterval() - System.currentTimeMillis() + host.collectEnergyLockLimit.get();
                    }
                    if (sleep > 0) {
                        if (throttleFactor > 1.0d) {
                            long jitter = Math.max(1L, (long) (sleep * 0.3d));
                            sleep = (long) (sleep * throttleFactor)
                                    + RandomUtil.nextInt((int) -jitter, (int) jitter);
                            sleep = Math.max(1L, sleep);
                        }
                        ForestRequestGate.pause(sleep);
                    }
                    startTime = System.currentTimeMillis();
                    host.collectEnergyLockLimit.setForce(startTime);
                }
                // 间隔门控后并发发出收取请求（不再全局串行）：首个封禁回包会置 hasErrorWait，
                // 后续线程在方法入口 / 这里的二次检查直接退出，仅极少量在途请求可能漏出（与竞品一致）。
                ApplicationHook.requestObject(rpcEntity, 0, 0);
                if (rpcEntity.getHasError()) {
                    ForestRequestGate.recordFailure();
                } else {
                    ForestRequestGate.record(rpcEntity.getResponseString());
                }
                ForestRequestGate.sleep();
                if (blockForestCollectIfBanned(rpcEntity.getResponseString())) {
                    return;
                }
                long spendTime = System.currentTimeMillis() - startTime;
                if (host.balanceNetworkDelay.getValue()) {
                    host.delayTimeMath.nextInteger((int) (spendTime / 3));
                }
                if (rpcEntity.getHasError()) {
                    String errorCode = (String) XHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                    if (Objects.equals("1004", errorCode)) {
                        // 1004 是服务端最高频的软拒绝：计入降档，档位够高就放弃这批气泡
                        int throttleLevel = ForestCollectThrottle.onRiskHit(host.selfId, "collectEnergy:1004");
                        if (throttleLevel >= ForestCollectThrottle.LEVEL_HEAVY) {
                            applyHeavyThrottle();
                            return;
                        }
                        if (throttleLevel >= ForestCollectThrottle.LEVEL_MODERATE) {
                            // L2：本批不再重试，剩余好友也由降档挡掉；只在用户接受等待时给一次短冷却
                            long pause = ForestCollectThrottle.softRejectPauseMs(
                                    host.selfId, BaseModel.getWaitWhenException().getValue());
                            if (pause > 0) {
                                long until = System.currentTimeMillis() + pause;
                                RuntimeInfo.getInstance().put(RuntimeInfo.RuntimeInfoKey.ForestPauseTime, until);
                                NotificationUtil.updateStatusText("异常");
                                Log.record("系统繁忙[1004]#档位L" + throttleLevel
                                        + "，森林冷却至 " + TimeUtil.getCommonDate(until));
                                AntForestV2.hasErrorWait = true;
                            }
                            return;
                        }
                        // L1：只放慢节奏，**不停整模块**。以前这里按「异常等待时间」(默认 60 分钟)
                        // 把森林锁死，一次 1004 就让整段收能量窗口没人收，好友能量全被偷。
                        ForestRequestGate.pause(600 + RandomUtil.delay());
                    }
                    if (tryCount < ForestCollectThrottle.retryLimit(host.selfId, host.tryCountInt)) {
                        collectEnergyEntity.setNeedRetry();
                        collectEnergy(collectEnergyEntity, username);
                    }
                    return;
                }
                JSONObject jo = new JSONObject(rpcEntity.getResponseString());
                String resultCode = jo.optString("resultCode", "");
                if (!"SUCCESS".equalsIgnoreCase(resultCode)) {
                    if ("USER_HAS_BEEN_PUNISHED".equals(resultCode)) {
                        // 账号被处罚（"暂时无法使用蚂蚁森林，请6天后再试"）：当天停收且不重试
                        markPunishedToday(jo.optString("resultDesc", ""));
                        return;
                    }
                    if ("PARAM_ILLEGAL2".equals(resultCode)) {
                        Log.forest("[" + username + "]" + "能量已被收取,取消重试 错误:" + jo.optString("resultDesc", ""));
                        return;
                    }
                    String resultDesc = jo.optString("resultDesc", "");
                    if (resultDesc.contains("手速") || resultDesc.contains("太频繁") || resultDesc.contains("稍后再试")
                            || resultDesc.contains("操作异常") || resultDesc.contains("存在异常")) {
                        int throttleLevel = ForestCollectThrottle.onRiskHit(host.selfId,
                                "collectEnergy:" + resultCode);
                        if (throttleLevel >= ForestCollectThrottle.LEVEL_HEAVY) {
                            applyHeavyThrottle();
                            return;
                        }
                        if (throttleLevel >= ForestCollectThrottle.LEVEL_MODERATE) {
                            Log.forest("[" + username + "]限流[" + resultDesc
                                    + "]#已降档L" + throttleLevel + "，这批气泡留到下一轮");
                            return;
                        }
                        long coolDown = TimeUtil.isEnergyPeakTime()
                                ? 4500L + RandomUtil.nextInt(0, 3000)
                                : 2500L + RandomUtil.nextInt(0, 2000);
                        Log.forest("[" + username + "]限流提示[" + resultDesc + "]#冷却" + (coolDown / 1000) + "秒后重试");
                        ForestRequestGate.pause(coolDown);
                    }
                    Log.forest("[" + username + "]" + resultDesc);
                    if (tryCount < ForestCollectThrottle.retryLimit(host.selfId, host.tryCountInt)) {
                        collectEnergyEntity.setNeedRetry();
                        collectEnergy(collectEnergyEntity, username);
                    }
                    return;
                }

                JSONArray jaBubbles = jo.optJSONArray("bubbles");
                if (jaBubbles == null) {
                    Log.forest("[" + username + "]收取回包缺少气泡列表，跳过本次结果");
                    return;
                }
                // 干净回包：降档后的恢复按实际正常请求累计，不必干等 10 分钟衰减
                ForestCollectThrottle.onCleanCollect(host.selfId);

                int jaBubbleLength = jaBubbles.length();
                if (jaBubbleLength > 1) {
                    List<Long> newBubbleIdList = new ArrayList<>();
                    int collectedBubbles = 0;
                    for (int i = 0; i < jaBubbleLength; i++) {
                        if (ForestRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject bubble = jaBubbles.optJSONObject(i);
                        if (bubble == null) {
                            continue;
                        }
                        if (bubble.optBoolean("canBeRobbedAgain", false)) {
                            long robBubbleId = bubble.optLong("id", 0L);
                            if (robBubbleId > 0) {
                                newBubbleIdList.add(robBubbleId);
                            }
                        }
                        int bubbleEnergy = bubble.optInt("collectedEnergy", 0);
                        collected += bubbleEnergy;
                        if (bubbleEnergy > 0) {
                            collectedBubbles++;
                        }
                    }
                    if (collected > 0) {
                        TodayLedger.actual("收取能量", collected, "g", "[" + username + "]实收"
                                + collected + "g，" + collectedBubbles + "个气泡，耗时" + spendTime + "ms");
                        TodayLedger.actual("收取气泡", collectedBubbles, "个", null);
                        FriendWatch.friendWatch(userId, collected);
                        String str;
                        JSONObject bombCardEffect = jo.optJSONObject("bombCardEffect");
                        if (bombCardEffect != null) {
                            int explodeEnergy = bombCardEffect.optInt("explodeEnergy", 0);
                            str = "一键收取🪂[" + username + "]#" + collected + "g被炸" + explodeEnergy + "g";
                        } else {
                            str = "一键收取🪂[" + username + "]#" + collected + "g";
                        }
                        if (needDouble) {
                            Log.forest(str + "[双击]");
                            Log.i("收取耗时[" + spendTime + "]ms[双击]");
                            Toast.show(str + "[双击]");
                        } else {
                            Log.forest(str);
                            Log.i("收取耗时[" + spendTime + "]ms");
                            Toast.show(str);
                        }
                        host.addRoundCollected(collected);
                        Statistics.addData(Statistics.DataType.COLLECTED, collected);
                    } else {
                        Log.forest("一键收取[" + username + "]的能量失败，好友：" + userId + "，气泡：" + newBubbleIdList);
                    }
                    if (!newBubbleIdList.isEmpty()) {
                        if (ForestCollectPolicy.canRobAgain(collectEnergyEntity.getCollectCount())) {
                            collectEnergyEntity.setRpcEntity(AntForestRpcCall.getCollectBatchEnergyRpcEntity(userId, newBubbleIdList));
                            collectEnergyEntity.setNeedDouble();
                            collectEnergyEntity.resetTryCount();
                            collectEnergy(collectEnergyEntity, username);
                        } else {
                            Log.forest("一键收取[" + username + "]#连续补收已达上限"
                                    + ForestCollectPolicy.MAX_ROB_ROUNDS + "轮，停止");
                        }
                    }
                } else if (jaBubbleLength == 1) {
                    JSONObject bubble = jaBubbles.optJSONObject(0);
                    if (bubble == null) {
                        return;
                    }
                    collected += bubble.optInt("collectedEnergy", 0);
                    FriendWatch.friendWatch(userId, collected);
                    if (collected > 0) {
                        TodayLedger.actual("收取能量", collected, "g", "[" + username + "]实收"
                                + collected + "g，1个气泡，耗时" + spendTime + "ms");
                        TodayLedger.actual("收取气泡", 1, "个", null);
                        String str;
                        JSONObject bombCardEffect = jo.optJSONObject("bombCardEffect");
                        if (bombCardEffect != null) {
                            int explodeEnergy = bombCardEffect.optInt("explodeEnergy", 0);
                            str = "收取能量🪂[" + username + "]#" + collected + "g被炸" + explodeEnergy + "g";
                        } else {
                            str = "收取能量🪂[" + username + "]#" + collected + "g";
                        }

                        if (needDouble) {
                            Log.forest(str + "[双击]");
                            Log.i("收取耗时[" + spendTime + "]ms[双击]");
                            Toast.show(str + "[双击]");
                        } else {
                            Log.forest(str);
                            Log.i("收取耗时[" + spendTime + "]ms");
                            Toast.show(str);
                        }
                        host.addRoundCollected(collected);
                        Statistics.addData(Statistics.DataType.COLLECTED, collected);
                    } else {
                        Log.forest("收取[" + username + "]的能量失败");
                        Log.i(TAG, "收取失败详情: UserID=" + userId + ", BubbleId=" + bubble.optLong("id", 0L));
                    }
                    if (bubble.optBoolean("canBeRobbedAgain", false)) {
                        if (ForestCollectPolicy.canRobAgain(collectEnergyEntity.getCollectCount())) {
                            collectEnergyEntity.setNeedDouble();
                            collectEnergyEntity.resetTryCount();
                            collectEnergy(collectEnergyEntity, username);
                        } else {
                            Log.forest("收取[" + username + "]#连续补收已达上限"
                                    + ForestCollectPolicy.MAX_ROB_ROUNDS + "轮，停止");
                        }
                        return;
                    }
                    JSONObject userHome = collectEnergyEntity.getUserHome();
                    if (userHome == null) {
                        return;
                    }
                    String bizNo = userHome.optString("bizNo");
                    if (bizNo.isEmpty()) {
                        return;
                    }
                    if (host.returnWater.getValue()) {
                        int returnCount = 0;
                        if (collected >= host.returnWater33.getValue()) {
                            returnCount = 33;
                        } else if (collected >= host.returnWater18.getValue()) {
                            returnCount = 18;
                        } else if (collected >= host.returnWater10.getValue()) {
                            returnCount = 10;
                        }
                        if (returnCount > 0) {
                            host.water.returnFriendWater(userId, bizNo, 1, returnCount);
                        }
                    }
                }
            } catch (Exception e) {
                Log.err(TAG, "collectEnergy err:", e);
            } finally {
                Statistics.save();
                notifyMain();
            }
        };
        host.taskCount.incrementAndGet();
        if (joinThread) {
            runnable.run();
        } else {
            host.addChildTask(new ChildModelTask("CE|" + collectEnergyEntity.getUserId() + "|" + runnable.hashCode(), "CE", runnable));
        }
    }

    void updateUsingPropsEndTime() throws JSONException {
        JSONObject joHomePage = new JSONObject(AntForestRpcCall.queryHomePage());
        ForestRequestGate.pause(100);
        updateUsingPropsEndTime(joHomePage);
    }

    void updateUsingPropsEndTime(JSONObject joHomePage) {
        try {
            JSONArray ja = joHomePage.getJSONArray("loginUserUsingPropNew");
            if (ja.length() == 0) {
                ja = joHomePage.getJSONArray("usingUserPropsNew");
            }
            for (int i = 0; i < ja.length(); i++) {
                if (ForestRequestGate.isStopped()) {
                    break;
                }
                JSONObject jo = ja.getJSONObject(i);
                AntForestV2.usingProps.put(jo.getString("propGroup"), jo.getLong("endTime"));
            }
            host.forestExtensions();
        } catch (Throwable th) {
            Log.err(TAG, "updateUsingPropsEndTime err:", th);
        }
    }

    /**
     * 收取倍卡额外能量（本轮收尾调用）。倍卡额度是本轮收取行为累积出来的，
     * 先收只能收到上一轮攒下的部分，本轮领到的要等到下一轮；且好友能量是异步收取，
     * 必须等子任务跑完再查，否则查到的仍是未累积的旧值。
     */
    void collectRobExpandEnergy() {
        if (!host.collectRobExpandEnergyEnable.getValue()) {
            return;
        }
        try {
            // 复用 querySelfHome：组队版个人数据在 teamHomeResult.mainMember 下，直读根对象取不到道具
            JSONObject joHomePage = querySelfHome();
            if (joHomePage != null) {
                collectRobExpandEnergy(joHomePage);
            }
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
        }
    }

    /** 从首页响应里取出在用的倍卡并收取 */
    void collectRobExpandEnergy(JSONObject joHomePage) {
        try {
            // 组队版首页把在用道具放在 usingUserProps（个人版在 loginUserUsingPropNew），三个字段都取
            JSONArray ja = joHomePage.optJSONArray("loginUserUsingPropNew");
            if (ja == null || ja.length() == 0) {
                ja = joHomePage.optJSONArray("usingUserPropsNew");
            }
            if (ja == null || ja.length() == 0) {
                ja = joHomePage.optJSONArray("usingUserProps");
            }
            if (ja == null) {
                Log.i(TAG, "额外能量⏭️未在使用倍卡");
                return;
            }
            for (int i = 0; i < ja.length(); i++) {
                if (ForestRequestGate.isStopped()) {
                    break;
                }
                // 单个道具结构异常不能中断整轮扫描：逐项兜住，取不到字段按跳过处理
                try {
                    JSONObject jo = ja.optJSONObject(i);
                    if (jo == null || !AntForestV2.PropGroup.robExpandCard.name().equals(jo.optString("propGroup"))) {
                        continue;
                    }
                    collectRobExpandEnergy(jo.optString("extInfo"), jo.optString("propId"), jo.optString("propType"));
                } catch (Throwable th) {
                    Log.err(TAG, "collectRobExpandEnergy item err:", th);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
        }
    }

    void collectRobExpandEnergy(String extInfo, String propId, String propType) {
        if (extInfo.isEmpty()) {
            return;
        }
        // 关闭"倍卡额外能量"开关：不收取额外能量
        if (!host.collectRobExpandEnergyEnable.getValue()) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(extInfo);
            double leftEnergy = jo.optDouble("leftEnergy", 0);
            int threshold = host.collectRobExpandEnergy.getValue();
            // 开关开启：受数值限制，只有大于"倍卡额外能量"阈值才收取
            if (leftEnergy > threshold) {
                collectRobExpandEnergy(propId, propType);
            } else {
                // 被阈值拦下不是服务端行为，留过程日志便于区分"没进分支"与"服务端拒绝"
                Log.i(TAG, "额外能量⏭️剩余[" + leftEnergy + "g]未超过阈值[" + threshold + "g]");
            }
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
        }
    }

    void collectRobExpandEnergy(String propId, String propType) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.collectRobExpandEnergy(propId, propType));
            if ("SUCCESS".equalsIgnoreCase(jo.optString("resultCode"))) {
                int collectEnergy = jo.optInt("collectEnergy");
                Log.forest("额外能量🎄收取[" + collectEnergy + "g]");
                host.addRoundCollected(collectEnergy);
                Statistics.addData(Statistics.DataType.COLLECTED, collectEnergy);
                return;
            }
            // 额外能量不足整数部分是服务端正常提示，非异常：按结果类记录，不打原始响应
            Log.forest("额外能量⏭️" + jo.optString("resultDesc"));
        } catch (Throwable th) {
            Log.err(TAG, "collectRobExpandEnergy err:", th);
        }
    }

    /** 医疗健康 / 电子小票：产出并收割绿色能量 */
    void queryForestEnergy(String scene) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.queryForestEnergy(scene));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject response = data == null ? null : data.optJSONObject("response");
            if (response == null) {
                return;
            }
            JSONArray ja = response.optJSONArray("energyGeneratedList");
            if (ja == null) {
                ja = new JSONArray();
            }
            if (ja.length() > 0) {
                harvestForestEnergy(scene, ja);
            }
            int remainBubble = Math.max(0, response.optInt("remainBubble", 0));
            for (int i = 0; i < remainBubble; i++) {
                if (ForestRequestGate.isStopped()) {
                    break;
                }
                ja = produceForestEnergy(scene);
                if (ja.length() == 0 || !harvestForestEnergy(scene, ja)) {
                    return;
                }
                ForestRequestGate.pause(1000);
            }
        } catch (Throwable th) {
            Log.err(TAG, "queryForestEnergy err:", th);
        }
    }

    JSONArray produceForestEnergy(String scene) {
        JSONArray energyGeneratedList = new JSONArray();
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.produceForestEnergy(scene));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject response = jo.optJSONObject("data") == null
                        ? null : jo.getJSONObject("data").optJSONObject("response");
                if (response != null) {
                    energyGeneratedList = response.optJSONArray("energyGeneratedList");
                    if (energyGeneratedList == null) {
                        energyGeneratedList = new JSONArray();
                    }
                    if (energyGeneratedList.length() > 0) {
                        String title = scene.equals("FEEDS") ? "绿色医疗" : "电子小票";
                        int cumulativeEnergy = response.optInt("cumulativeEnergy", 0);
                        Log.forest("医疗健康🧾完成[" + title + "]#产生[" + cumulativeEnergy + "g能量]");
                    }
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "produceForestEnergy err:", th);
        }
        return energyGeneratedList;
    }

    Boolean harvestForestEnergy(String scene, JSONArray bubbles) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.harvestForestEnergy(scene, bubbles));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject response = data == null ? null : data.optJSONObject("response");
            if (response == null) {
                return false;
            }
            int collectedEnergy = response.optInt("collectedEnergy", 0);
            if (collectedEnergy > 0) {
                String title = scene.equals("FEEDS") ? "绿色医疗" : "电子小票";
                Log.forest("医疗健康🧾收取[" + title + "]#获得[" + collectedEnergy + "g能量]");
                host.addRoundCollected(collectedEnergy);
                Statistics.addData(Statistics.DataType.COLLECTED, collectedEnergy);
                return true;
            }
        } catch (Throwable th) {
            Log.err(TAG, "harvestForestEnergy err:", th);
        }
        return false;
    }

    /** 蹲点抢点触发：临时放开 CE 组（蹲点+收取同组）并发，窗口过后自动恢复。重复调用只刷新窗口。 */
    private void boostCollectConcurrency() {
        host.boostChildConcurrency("CE", BOOST_CHILD_TASK_THREADS, BOOST_CONCURRENCY_WINDOW_MS);
    }

    /** 能量球成熟前的蹲点收取任务：按服务端成熟时间提前 {@code advanceTimeInt} 触发 */
    class BubbleTimerTask extends ChildModelTask {

        private final String userId;

        private final long bubbleId;

        private final long produceTime;
        private final String userName;

        BubbleTimerTask(String ui, long bi, long pt, String un) {
            // 蹲点归入 "CE" 组（与收取同组），便于抢点时统一放开并发，且不污染全局 DEFAULT 组
            super(getBubbleTimerTid(ui, bi), "CE", (Runnable) null, pt - host.advanceTimeInt);
            userId = ui;
            bubbleId = bi;
            produceTime = pt;
            userName = un;
        }

        @Override
        public Runnable setRunnable() {
            return () -> {
                //String userName = UserIdMap.getMaskName(userId);
                int averageInteger = AntForestV2.offsetTimeMath.getAverageInteger();
                long readyTime = produceTime - host.advanceTimeInt + averageInteger - host.delayTimeMath.getAverageInteger() - System.currentTimeMillis() + 70;
                if (readyTime > 0) {
                    ForestRequestGate.pause(readyTime);
                    if (ForestRequestGate.isStopped()) {
                        Log.i("终止[" + userName + "]蹲点收取任务, 任务ID[" + getId() + "]");
                        return;
                    }
                }
                if (io.github.daqinshihuang.sesame.model.base.TaskCommon.skipForestActionIfRestricted("蹲点收取")) {
                    return;
                }
                // 处罚期间蹲点必然失败：直接跳过，避免闹钟拉起宿主后仍空发请求
                if (isPunishedToday()) {
                    return;
                }
                // 抢点放开并发：蹲点集中触发时临时提升 CE 组上限，窗口过后自动恢复
                boostCollectConcurrency();
                Log.record("执行蹲点收取[" + userName + "]" + "时差[" + averageInteger + "]ms" + "提前[" + host.advanceTimeInt + "]ms");
                collectEnergy(new CollectEnergyEntity(userId, null, AntForestRpcCall.getCollectEnergyRpcEntity(null, userId, bubbleId)), userName);
            };
        }
    }

    static String getBubbleTimerTid(String ui, long bi) {
        return "BT|" + ui + "|" + bi;
    }
}
