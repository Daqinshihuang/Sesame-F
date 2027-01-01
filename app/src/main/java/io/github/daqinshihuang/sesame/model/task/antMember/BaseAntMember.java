package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.daqinshihuang.sesame.data.PerformanceMode;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.model.base.TaskCommon;
import io.github.daqinshihuang.sesame.model.extensions.ExtensionsHandle;
import io.github.daqinshihuang.sesame.model.task.antGame.GameTask;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.TaskCancelledException;
import io.github.daqinshihuang.sesame.util.ThrottleRetry;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

import java.io.File;

/**
 * 蚂蚁会员的公共基类：会员任务统一处理赚积分主列表、限时福利浏览任务与广告任务（会员广告任务已合并）。
 * <p>两类任务共用取数缓存；每日预算、轮内循环守卫、节拍器与性能模式统一约束执行强度，
 * 普通取数失败累计到上限才写当日标记，1009 限流按连续命中次数拉长冷却。
 */
public abstract class BaseAntMember extends ModelTask {

    protected final String TAG = getClass().getSimpleName();

    /** 读取当日标记：tag 自动加北京业务日后缀（次日北京 0 点自然失效）。 */
    protected static boolean hasFlag(String tag) {
        return Status.hasFlagToday(MemberClock.dayScoped(tag, System.currentTimeMillis()));
    }

    /** 写入当日标记：tag 自动加北京业务日后缀。 */
    protected static void flagDay(String tag) {
        Status.flagToday(MemberClock.dayScoped(tag, System.currentTimeMillis()));
    }

    private static final String AUX_TAG = "BaseAntMember";
    private static final String LABEL_NEW = "会员任务（新版）";
    private static final String LABEL_LEGACY = "会员任务（旧版）";
    private static final String SOURCE_MAIN = "main";
    private static final String SOURCE_WELFARE = "welfare";

    /**
     * 当前这一轮跑的是新版还是旧版。
     * <p>两侧的日志前缀、轮内去重键、当日冷却键、自动拉黑列表都要分开，
     * 否则旧版会复用新版的「本轮已处理」「今日已确认失败」结论，两边互相误伤。
     */
    private String sideLabel = LABEL_NEW;
    private String sideKey = "memberv2";
    private String blackListField = "AntMemberTaskList";
    private String blackListTitle = LABEL_NEW;
    /** true 表示本轮走旧版接口（signPageTaskList / queryAllStatusTaskList） */
    private boolean legacySide;

    /** 列表结果进程内缓存：主列表与限时福利共享同一次取数 */
    private static final long CACHE_TTL_MS = 60_000L;
    /** 空列表后的短冷却：避免每轮空刷，但不整天锁死 */
    private static final long EMPTY_COOLDOWN_SEC = 600L;
    /** 限时福利列表失败后的短冷却 */
    private static final long WELFARE_COOLDOWN_SEC = 600L;
    /** 单任务失败或待确认后的冷却 */
    private static final long TASK_COOLDOWN_SEC = 1800L;
    /** 游戏任务失败或待确认后的冷却（较短，便于服务端延迟记账后复验） */
    private static final long GAME_TASK_COOLDOWN_SEC = 600L;
    private static final int MAX_TIMES_PER_TASK = 3;
    private static final int MAX_GAME_PASS_PER_TASK = 5;
    private static final int MAX_FETCH_FAILURES = 3;
    private static final int FETCH_COOLDOWN_SEC = 600;

    private static final String FLAG_LIST_RISK = "MemberTaskV2::listRiskBlocked";
    private static final String FLAG_LIST_FAILED = "MemberTaskV2::listFetchFailed";
    private static final String INT_FETCH_FAIL = "MemberTaskV2::listFetchFailCount";
    private static final String INT_FETCH_COOLDOWN = "MemberTaskV2::listCooldownUntilSec";
    private static final String INT_EMPTY_COOLDOWN = "MemberTaskV2::emptyCooldownUntilSec";
    private static final String INT_WELFARE_COOLDOWN = "MemberTaskV2::welfareCooldownUntilSec";

    /** 1009 连续命中次数：只用于计算冷却阶梯，成功后清零；不写当日失败标记 */
    private static final String INT_LIST_RISK_HITS = "MemberTaskV2::listRiskHits";
    private static final String INT_WELFARE_RISK_HITS = "MemberTaskV2::welfareRiskHits";
    private static final Pattern PASS_COUNT_PATTERN =
            Pattern.compile("(?:通过|通|过|闯)\\s*(\\d+)\\s*关");

    // 旧版（重构前的 h5 接口）取数标记：与新版各自独立，一侧被限流不会拖停另一侧
    private static final String FLAG_LIST_RISK_V1 = "MemberTaskV1::listRiskBlocked";
    private static final String FLAG_LIST_FAILED_V1 = "MemberTaskV1::listFetchFailed";
    private static final String INT_FETCH_FAIL_V1 = "MemberTaskV1::listFetchFailCount";
    private static final String INT_FETCH_COOLDOWN_V1 = "MemberTaskV1::listCooldownUntilSec";
    private static final String INT_EMPTY_COOLDOWN_V1 = "MemberTaskV1::emptyCooldownUntilSec";
    private static final String INT_WELFARE_COOLDOWN_V1 = "MemberTaskV1::welfareCooldownUntilSec";
    private static final String INT_LIST_RISK_HITS_V1 = "MemberTaskV1::listRiskHits";
    private static final String INT_WELFARE_RISK_HITS_V1 = "MemberTaskV1::welfareRiskHits";

    private static String cacheUid = "";
    private static long cacheAtMs = 0L;
    private static ListResult cachedResult;
    private static String legacyCacheUid = "";
    private static long legacyCacheAtMs = 0L;
    private static ListResult legacyCachedResult;

    /** 解析后的任务条目（兼容 taskConfigInfo 与 simpleTaskConfig 两套结构） */
    static final class TaskItem {
        String name = "";
        String configId = "";
        String awardPoint = "";
        String targetBusiness = "";
        String status = "";
        String pageMark = "";
        String source = SOURCE_MAIN;
        boolean adTask;
        boolean gameTask;
        String appId = "";
        String channel = "";
        int currentCount;
        int targetCount;
        int browseSeconds = 15;
        JSONObject lightsAdExtMap;
        boolean applyBudgetCharged;

        int remainingTimes() {
            if (targetCount > 0) {
                return Math.max(0, targetCount - currentCount);
            }
            return 1;
        }

        boolean isCountReached() {
            return targetCount > 0 && currentCount >= targetCount;
        }

        static TaskItem from(JSONObject t, boolean forceAd, String source) {
            TaskItem it = new TaskItem();
            JSONObject cfg = taskConfig(t);
            String n = cfg == null ? "" : cfg.optString("name", "");
            if (n.isEmpty() && cfg != null) {
                n = cfg.optString("title", "");
            }
            if (n.isEmpty()) {
                n = t.optString("name", "");
            }
            if (n.isEmpty()) {
                n = t.optString("title", "");
            }
            it.name = n == null ? "" : n.trim();
            String cid = cfg == null ? "" : cfg.optString("id", "");
            if (cid.isEmpty() && cfg != null) {
                cid = cfg.optString("configId", "");
            }
            if (cid.isEmpty()) {
                cid = t.optString("configId", "");
            }
            it.configId = cid == null ? "" : cid.trim();
            it.awardPoint = awardPointOf(cfg);
            it.adTask = forceAd || isAdTask(t);
            it.currentCount = parseIntValue(t.opt("currentCount"));
            it.targetCount = parseIntValue(t.opt("targetCount"));
            if (it.targetCount <= 0 && cfg != null) {
                it.targetCount = parseIntValue(cfg.opt("targetCount"));
                if (it.targetCount <= 0) {
                    JSONArray stages = cfg.optJSONArray("stageVOList");
                    if (stages != null && stages.length() > 0) {
                        JSONObject s0 = stages.optJSONObject(0);
                        if (s0 != null) {
                            it.targetCount = parseIntValue(s0.opt("stageTargetCount"));
                        }
                    }
                }
            }
            it.browseSeconds = cfg == null ? 15 : cfg.optInt("browseSeconds", 15);
            it.targetBusiness = targetBusinessOf(t, cfg);
            String st = t.optString("status", "");
            if (st.isEmpty()) {
                st = t.optString("taskStatus", "");
            }
            it.status = st == null ? "" : st.trim().toUpperCase();
            it.lightsAdExtMap = t.optJSONObject("lightsAdExtMap");
            JSONObject ext = t.optJSONObject("extInfo");
            it.pageMark = ext == null ? "" : ext.optString("pageMark", "");
            String memberTaskType = ext == null ? "" : ext.optString("memberTaskType", "");
            it.gameTask = "游戏任务".equals(memberTaskType);
            String actionUrl = cfg == null ? "" : cfg.optString("actionUrl", "");
            it.appId = extractUrlParam(actionUrl, "appId");
            it.channel = extractUrlParam(actionUrl, "channel");
            it.source = source == null ? SOURCE_MAIN : source;
            return it;
        }
    }

    static final class ListResult {
        boolean ok;
        boolean risk;
        boolean failedAllDay;
        final List<TaskItem> tasks = new ArrayList<>();
        final Set<String> seenKeys = new LinkedHashSet<>();
        final List<JSONObject> nonBrowseCategories = new ArrayList<>();
        final Set<String> historyDoneIds = new LinkedHashSet<>();
        final Set<String> historyDoneNames = new LinkedHashSet<>();

        void addTask(TaskItem item) {
            if (item == null || (item.name.isEmpty() && item.configId.isEmpty())) {
                return;
            }
            String key = item.source + "|" + (item.adTask ? "ad|" : "n|")
                    + (item.configId.isEmpty() ? item.name : item.configId);
            if (!seenKeys.add(key)) {
                return;
            }
            tasks.add(item);
        }

        TaskItem findTask(String configId, String name) {
            for (TaskItem t : tasks) {
                if (!configId.isEmpty() && configId.equals(t.configId)) {
                    return t;
                }
            }
            if (!name.isEmpty()) {
                for (TaskItem t : tasks) {
                    if (name.equals(t.name)) {
                        return t;
                    }
                }
            }
            return null;
        }

        boolean isHistoryDoneToday(String configId, String name) {
            return (!configId.isEmpty() && historyDoneIds.contains(configId))
                    || (!name.isEmpty() && historyDoneNames.contains(name));
        }
    }

    static JSONObject taskConfig(JSONObject task) {
        if (task == null) {
            return null;
        }
        JSONObject cfg = task.optJSONObject("taskConfigInfo");
        if (cfg == null) {
            cfg = task.optJSONObject("simpleTaskConfig");
        }
        return cfg;
    }

    /** 广告任务判定：adTask=true 且无 targetBusiness。 */
    static boolean isAdTask(JSONObject task) {
        if (task == null || !task.optBoolean("adTask")) {
            return false;
        }
        JSONObject cfg = taskConfig(task);
        JSONArray tb = cfg == null ? null : cfg.optJSONArray("targetBusiness");
        if (tb == null || tb.length() == 0) {
            tb = task.optJSONArray("targetBusiness");
        }
        if (tb != null && tb.length() > 0) {
            return false;
        }
        return task.optString("targetBusiness", "").isEmpty();
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i(TAG, "任务暂停⏸️" + getName() + ":当前为仅收能量时间");
            return false;
        }
        return true;
    }

    /**
     * 收集任务名候选（配置页候选用）。
     * <p>复用当前侧列表的同一轮缓存：初始化阶段不再自行请求列表接口，
     * 避免同一轮重复取数被限流（上游 3bb49065）。
     */
    protected void collectCandidates(Set<String> normalNames, Set<String> adNames) {
        if (normalNames == null || adNames == null) {
            return;
        }
        ListResult res = refetchTaskList(false);
        if (res == null || res.risk || !res.ok) {
            return;
        }
        for (TaskItem it : res.tasks) {
            if (it.name == null || it.name.isEmpty()) {
                continue;
            }
            if (it.adTask) {
                adNames.add(it.name);
            } else {
                normalNames.add(it.name);
            }
        }
        for (String name : res.historyDoneNames) {
            if (name != null && !name.isEmpty()) {
                normalNames.add(name);
            }
        }
    }

    /**
     * 新版会员任务统一入口：合并会员任务与广告任务（新接口），共用一次列表取数。
     *
     * @return 今日是否已无待做任务（供「会员任务丨新旧切换」判断是否翻到旧版）
     */
    protected boolean runMemberTaskList(Set<String> blacklist) {
        useNewSide();
        ListResult res = fetchTaskList(false);
        if (res.risk) {
            logOnceResult(sideKey + "::risk", sideLabel + "⏭️任务列表被平台限流，本轮暂停");
            return false;
        }
        if (res.failedAllDay) {
            logOnceResult(sideKey + "::failall", sideLabel + "⏭️任务列表连续获取失败，今日暂停");
            return false;
        }
        if (!res.ok) {
            return false;
        }
        try {
            return processTasks(res, blacklist);
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "runMemberTaskList err:", t);
            return false;
        }
    }

    /**
     * 旧版会员任务入口：走重构前的 signPageTaskList / queryAllStatusTaskList，
     * 沿用同一套预算、节拍、轮内守卫与黑名单，只是取数接口与黑名单列表分开。
     *
     * @return 今日是否已无待做任务（供「会员任务丨新旧切换」判断是否翻回新版）
     */
    protected boolean runLegacyMemberTaskList(Set<String> blacklist) {
        useLegacySide();
        ListResult res = fetchLegacyTaskList(false);
        if (res.risk) {
            logOnceResult(sideKey + "::risk", sideLabel + "⏭️任务列表被平台限流，本轮暂停");
            return false;
        }
        if (res.failedAllDay) {
            logOnceResult(sideKey + "::failall", sideLabel + "⏭️任务列表连续获取失败，今日暂停");
            return false;
        }
        if (!res.ok) {
            return false;
        }
        try {
            return processTasks(res, blacklist);
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "runLegacyMemberTaskList err:", t);
            return false;
        }
    }

    private void useNewSide() {
        sideLabel = LABEL_NEW;
        sideKey = "memberv2";
        blackListField = "AntMemberTaskList";
        blackListTitle = LABEL_NEW;
        legacySide = false;
    }

    private void useLegacySide() {
        sideLabel = LABEL_LEGACY;
        sideKey = "memberv1";
        blackListField = "AntMemberAdTaskList";
        blackListTitle = LABEL_LEGACY;
        legacySide = true;
    }

    /** 同一条任务在两个列表重复出现时只处理一次：去重 key 带侧别，新旧互不干扰。 */
    private String taskCooldownKey(String name) {
        return sideKey + "::taskCd::" + name;
    }

    private String adDoneKey(String name) {
        return sideKey + "::adDone::" + name;
    }

    /** @return 今日是否已无待做任务 */
    private boolean processTasks(ListResult res, Set<String> blacklist) {
        if (!res.nonBrowseCategories.isEmpty()) {
            for (JSONObject category : res.nonBrowseCategories) {
                try {
                    ExtensionsHandle.handleAlphaRequest("antMember", "doMoreTask", category);
                } catch (TaskCancelledException e) {
                    throw e;
                } catch (Throwable t) {
                    Log.err(TAG, "member doMoreTask err:", t);
                }
            }
        }
        long nowSec = System.currentTimeMillis() / 1000L;
        List<TaskItem> games = new ArrayList<>();
        List<TaskItem> ads = new ArrayList<>();
        List<TaskItem> mainBrowse = new ArrayList<>();
        List<TaskItem> welfareBrowse = new ArrayList<>();
        // 还有待做（含冷却中/本轮已处理）就说明这一侧今天没做完，不能据此切到另一侧
        boolean pending = false;
        for (TaskItem it : res.tasks) {
            if (it.name.isEmpty()) {
                continue;
            }
            if (blacklist != null && blacklist.contains(it.name)) {
                logSkipOnce(sideKey + "::black::" + it.name, sideLabel + "⏭️跳过[" + it.name + "]#在黑名单");
                continue;
            }
            if (isDoneStatus(it.status) || it.isCountReached()) {
                continue;
            }
            if (isCooling(it, nowSec)) {
                pending = true;
                continue;
            }
            String scope = it.adTask ? "adRoute" : "memberBrowse";
            if (!GUARD.claim(scope, it.name + ":" + it.configId)) {
                pending = true;
                logSkipOnce(sideKey + "::dup::" + it.name, sideLabel + "⏭️跳过[" + it.name + "]#本轮已处理");
                continue;
            }
            if (it.adTask) {
                if (Status.hasFlagToday(adDoneKey(it.name))) {
                    continue;
                }
                pending = true;
                ads.add(it);
                continue;
            }
            if (it.gameTask) {
                pending = true;
                games.add(it);
                continue;
            }
            if (!isBrowseBusiness(it.targetBusiness)) {
                logSkipOnce(sideKey + "::biz::" + it.name, sideLabel + "⏭️跳过[" + it.name + "]#非浏览类任务");
                continue;
            }
            pending = true;
            if (SOURCE_WELFARE.equals(it.source)) {
                welfareBrowse.add(it);
            } else {
                mainBrowse.add(it);
            }
        }
        List<TaskItem> gameTodo = games;
        List<TaskItem> adTodo = ads;
        List<TaskItem> welfareTodo = welfareBrowse;
        List<TaskItem> mainTodo = mainBrowse;

        for (TaskItem it : adTodo) {
            if (Thread.currentThread().isInterrupted() || PACER.isStopped()) {
                return !pending;
            }
            doAdTask(it, sideLabel);
        }
        Map<TaskItem, Integer> submitted = new LinkedHashMap<>();
        runMemberGameTasks(gameTodo, submitted, nowSec, sideLabel);
        if (!welfareTodo.isEmpty() && batchApply(welfareTodo, sideLabel)) {
            runBrowseExec(welfareTodo, submitted, nowSec, sideLabel);
        }
        if (!mainTodo.isEmpty() && applyOneByOne(mainTodo, sideLabel)) {
            runBrowseExec(mainTodo, submitted, nowSec, sideLabel);
        }
        if (!submitted.isEmpty()) {
            verifySubmitted(submitted, sideLabel);
        }
        return !pending;
    }

    private boolean isCooling(TaskItem it, long nowSec) {
        return !PerformanceMode.isCooldownOff()
                && Status.getIntFlagToday(taskCooldownKey(it.name)) > nowSec;
    }

    private void runMemberGameTasks(List<TaskItem> todo, Map<TaskItem, Integer> submitted,
                                    long nowSec, String label) {
        for (TaskItem it : todo) {
            if (Thread.currentThread().isInterrupted()
                    || (!PerformanceMode.isRiskControlOff() && Status.hasFlagToday(listRiskFlag()))) {
                return;
            }
            String channel = it.channel == null || it.channel.isEmpty() ? null : it.channel;
            GameTask game = it.appId == null || it.appId.isEmpty() ? null : GameTask.matchAppId(it.appId);
            if (game == null) {
                game = GameTask.matchByTitle(it.name);
            }
            if (game == null && it.appId != null && !it.appId.isEmpty()) {
                game = GameTask.resolveFromTitle(it.appId, channel, it.name);
            }
            if (game == null) {
                logSkipOnce(sideKey + "::gameUnknown::" + it.name, label + "⏭️跳过[" + it.name + "]#未识别游戏");
                continue;
            }
            List<String> actions = GameTask.guessActions(game, it.name);
            String action = actions != null && !actions.isEmpty() ? actions.get(0) : game.getAction();
            if (action == null || action.isEmpty()) {
                setTaskCooldown(it.name, nowSec, GAME_TASK_COOLDOWN_SEC);
                continue;
            }
            int need = parsePassCount(it.name);
            int done = 0;
            for (int i = 0; i < need; i++) {
                if (Thread.currentThread().isInterrupted()
                        || (!PerformanceMode.isRiskControlOff() && Status.hasFlagToday(listRiskFlag()))) {
                    break;
                }
                boolean ok = GameTask.reportSingleAction(game, channel, action);
                if (!ok) {
                    break;
                }
                done++;
                Log.i(TAG, label + "游戏上报已提交[" + it.name + "]#" + action + "(" + (i + 1) + "/" + need + ")");
                if (i + 1 < need) {
                    TimeUtil.sleep(1800L + (long) (Math.random() * 1200L));
                }
            }
            if (done > 0) {
                submitted.put(it, done);
            } else {
                setTaskCooldown(it.name, nowSec, GAME_TASK_COOLDOWN_SEC);
            }
        }
    }

    private void runBrowseExec(List<TaskItem> todo, Map<TaskItem, Integer> submitted,
                               long nowSec, String label) {
        for (TaskItem it : todo) {
            if (!PerformanceMode.isRiskControlOff() && Status.hasFlagToday(listRiskFlag())) {
                break;
            }
            int remaining = it.remainingTimes();
            if (remaining <= 0) {
                continue;
            }
            int times = Math.min(remaining, MAX_TIMES_PER_TASK);
            int done = 0;
            boolean aborted = false;
            for (int i = 0; i < times; i++) {
                if (Thread.currentThread().isInterrupted() || PACER.isStopped()) {
                    aborted = true;
                    break;
                }
                if (!GUARD.tryRequest()) {
                    Log.i(TAG, label + "本轮请求预算已达上限，停止[" + it.name + "]后续次数");
                    aborted = true;
                    break;
                }
                String[] spec = splitBrowseBusiness(it.targetBusiness);
                if (spec == null) {
                    Log.i(TAG, label + "⏭️跳过[" + it.name + "]#浏览参数无效");
                    break;
                }
                JSONObject jo;
                try {
                    jo = new JSONObject(AntMemberRpcCall.executeTask(spec[0], spec[1]));
                } catch (TaskCancelledException e) {
                    throw e;
                } catch (Throwable t) {
                    recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                    paceSleep();
                    Log.err(TAG, "executeTask err:", t);
                    break;
                }
                MemberResultPolicy.Outcome execOutcome = outcomeOf(jo);
                recordOutcome(execOutcome);
                paceSleep();
                if (isSuccess(jo)) {
                    done++;
                    Log.i(TAG, label + "浏览上报已提交[" + it.name + "](" + (i + 1) + "/" + times + ")");
                    continue;
                }
                if (isRiskControl(jo)) {
                    markRisk();
                    logOnceResult(sideKey + "::risk", label + "⏭️任务上报被平台限流，暂停本次上报");
                    aborted = !PerformanceMode.isRiskControlOff();
                    break;
                }
                if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                    Log.i(TAG, label + "⏭️上报暂不可用[" + it.name + "]");
                    setTaskCooldown(it.name, nowSec);
                    break;
                }
                Log.i(TAG, label + "⏭️上报未成功[" + it.name + "]#" + StringUtil.truncate(jo.toString(), 160));
                MessageUtil.checkResultCodeAndMarkTaskBlackList(blackListField, it.name, jo);
                setTaskCooldown(it.name, nowSec);
                break;
            }
            if (done > 0) {
                submitted.put(it, done);
            }
            if (aborted) {
                break;
            }
        }
    }

    private boolean batchApply(List<TaskItem> todo, String label) {
        JSONArray ids = new JSONArray();
        String pageMark = "";
        for (TaskItem it : todo) {
            if (it.configId.isEmpty()) {
                continue;
            }
            if (!consumeApplyBudget(it)) {
                todo.clear();
                return false;
            }
            ids.put(it.configId);
            if (pageMark.isEmpty() && !it.pageMark.isEmpty()) {
                pageMark = it.pageMark;
            }
        }
        if (ids.length() == 0) {
            todo.clear();
            return false;
        }
        if (!GUARD.tryRequest("batchApply", pageMark)) {
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.batchApplyTask(pageMark, ids));
            recordOutcome(outcomeOf(jo));
            paceSleep();
            if (isSuccess(jo)) {
                JSONObject resultMap = resultMapOf(jo);
                List<TaskItem> kept = new ArrayList<>();
                long nowSec = System.currentTimeMillis() / 1000L;
                for (TaskItem it : todo) {
                    if (it.configId.isEmpty()) {
                        continue;
                    }
                    String r = resultMap == null ? "SUCCESS" : resultMap.optString(it.configId, "");
                    if (resultMap == null || "SUCCESS".equalsIgnoreCase(r)) {
                        kept.add(it);
                    } else {
                        Log.i(TAG, label + "⏭️申请未成功[" + it.name + "]");
                        setTaskCooldown(it.name, nowSec);
                    }
                }
                todo.clear();
                todo.addAll(kept);
                return true;
            }
            if (isRiskControl(jo)) {
                markRisk();
                logOnceResult(sideKey + "::risk", label + "⏭️申请任务被平台限流，暂停本次申请");
                if (!PerformanceMode.isRiskControlOff()) {
                    todo.clear();
                    return false;
                }
            }
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
            paceSleep();
            Log.err(TAG, "batchApplyTask err:", t);
        }
        return applyOneByOne(todo, label);
    }

    private boolean applyOneByOne(List<TaskItem> todo, String label) {
        List<TaskItem> kept = new ArrayList<>();
        long nowSec = System.currentTimeMillis() / 1000L;
        for (TaskItem it : todo) {
            if (Thread.currentThread().isInterrupted() || PACER.isStopped()) {
                return false;
            }
            long cfgId;
            try {
                cfgId = Long.parseLong(it.configId);
            } catch (Throwable ignored) {
                Log.i(TAG, label + "⏭️跳过[" + it.name + "]#缺少任务编号");
                continue;
            }
            if (!GUARD.tryRequest()) {
                Log.i(TAG, label + "本轮请求预算已达上限，停止后续申请");
                return false;
            }
            if (!consumeApplyBudget(it)) {
                continue;
            }
            try {
                JSONObject jo = new JSONObject(AntMemberRpcCall.applyTask(it.name, cfgId));
                recordOutcome(outcomeOf(jo));
                paceSleep();
                if (isSuccess(jo)) {
                    kept.add(it);
                    continue;
                }
                if (isRiskControl(jo)) {
                    markRisk();
                    logOnceResult(sideKey + "::risk", label + "⏭️申请任务被平台限流，暂停本次申请");
                    if (!PerformanceMode.isRiskControlOff()) {
                        todo.clear();
                        return false;
                    }
                    setTaskCooldown(it.name, nowSec);
                    continue;
                }
                if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                    Log.i(TAG, label + "⏭️申请暂不可用[" + it.name + "]");
                    setTaskCooldown(it.name, nowSec);
                } else {
                    Log.i(TAG, label + "⏭️申请失败[" + it.name + "]#" + StringUtil.truncate(jo.toString(), 160));
                    MessageUtil.checkResultCodeAndMarkTaskBlackList(blackListField, it.name, jo);
                    setTaskCooldown(it.name, nowSec);
                }
            } catch (TaskCancelledException e) {
                throw e;
            } catch (Throwable t) {
                recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                paceSleep();
                Log.err(TAG, "applyTask err:", t);
                setTaskCooldown(it.name, nowSec);
            }
        }
        todo.clear();
        todo.addAll(kept);
        return true;
    }

    /** 读取接口冷却窗口；轻装上阵只解除冷却，不解除每日预算。 */
    private boolean isCoolingDown(String cooldownFlag, String label) {
        if (PerformanceMode.isCooldownOff()) {
            return false;
        }
        int until = Status.getIntFlagToday(cooldownFlag);
        if (MemberRiskCooldown.isCoolingDown(System.currentTimeMillis() / 1000L, until)) {
            Log.i(TAG, label + "限流冷却中，本轮跳过");
            return true;
        }
        return false;
    }

    /** 1009 命中：记录连续次数、拉长该接口冷却；不置当日失败标记，冷却到期自动恢复尝试 */
    private void deferAfterRisk(String hitsFlag, String cooldownFlag, String label) {
        if (PerformanceMode.isRiskControlOff()) {
            return;
        }
        int hits = MemberRiskCooldown.nextHits(Status.getIntFlagToday(hitsFlag));
        Status.setIntFlagToday(hitsFlag, hits);
        int seconds = MemberRiskCooldown.cooldownSeconds(hits);
        long deadline = MemberRiskCooldown.deadlineSeconds(System.currentTimeMillis() / 1000L, hits);
        Status.setIntFlagToday(cooldownFlag, (int) Math.min(deadline, Integer.MAX_VALUE));
        Log.record(label + "被限流(1009)，冷却" + MemberRiskCooldown.describeSeconds(seconds) + "后重试");
    }

    /** 跳过原因每日只记一次：排查「列表里有任务却一个都没做」时够用，又不至于每轮刷屏 */
    private void logSkipOnce(String flag, String message) {
        if (hasFlag(flag)) {
            return;
        }
        flagDay(flag);
        Log.i(TAG, message);
    }

    /** 每日预算文件：落在 config/<uid>/ 下，切号按新 uid 隔离、跨重启保留。 */
    private static final String BUDGET_FILE = "member_daily_budget.json";
    /** 单轮节拍器：固定等待改「最小间隔 + 稳定抖动」，并带连续失败/风控/上限熔断。 */
    protected static final MemberActionPacer PACER = new MemberActionPacer();
    /** 单轮循环守卫：轮内请求预算 + 按 key 尝试上限 + 跨列表去重。 */
    protected static final MemberLoopGuard GUARD = new MemberLoopGuard();

    private static volatile MemberActionBudget memberBudget;
    private static volatile String memberBudgetUid;

    /** 当前 uid 对应的每日预算；切号时按新 uid 重建（落盘目录随 uid 切换）。 */
    protected static MemberActionBudget budget() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = memberBudget;
        if (b != null && key.equals(memberBudgetUid)) {
            return b;
        }
        synchronized (BaseAntMember.class) {
            if (memberBudget == null || !key.equals(memberBudgetUid)) {
                memberBudgetUid = key;
                final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);
                final File budgetFile = dir == null ? null : new File(dir, BUDGET_FILE);
                memberBudget = new MemberActionBudget(new MemberActionBudget.Store() {
                    @Override
                    public String read() {
                        return budgetFile == null ? "" : FileUtil.readFromFile(budgetFile);
                    }

                    @Override
                    public void write(String content) {
                        if (budgetFile != null) {
                            if (!FileUtil.write2File(content, budgetFile)) {
                                io.github.daqinshihuang.sesame.util.Log.error("写盘失败: " + budgetFile.getAbsolutePath());
                            }
                        }
                    }
                }, key, System.currentTimeMillis());
                // 会员每轮请求可达数百次，合并落盘避免每次 consume 都整文件重写
                memberBudget.setPersistThrottle(true);
            }
            return memberBudget;
        }
    }

    /** 每轮开头重置节拍/守卫并校验业务日预算。 */
    protected static void beginMemberRound() {
        PACER.reset();
        GUARD.beginRound();
        budget().roll(System.currentTimeMillis());
    }

    /** 占用一次每日额度；超限按分类只记一次日志，返回是否允许本次请求。 */
    protected static boolean consumeBudget(String category) {
        // 两类任务列表取数是会员所有步骤的入口：额度只有 20，打满后连任务列表都读不到，
        // 整轮只剩「跳过#本轮无操作」；只读查询不占每日预算，仍受节拍、轮内尝试与风控熔断约束。
        if (MemberActionBudget.CAT_TASK_FETCH.equals(category)
                || MemberActionBudget.CAT_TASK_QUERY.equals(category)) {
            return true;
        }
        boolean ok = budget().tryConsume(category, System.currentTimeMillis());
        if (!ok) {
            io.github.daqinshihuang.sesame.util.GovernanceDiagnostics.record(
                    "会员", category, io.github.daqinshihuang.sesame.util.GovernancePolicy.Reason.BUDGET);
        }
        if (!ok && !hasFlag("antmember::budget::" + category)) {
            flagDay("antmember::budget::" + category);
            Log.record("会员⏭️今日请求已达上限[" + MemberActionBudget.label(category) + "/"
                    + budget().limit(category) + "]，跳过");
        }
        return ok;
    }

    /** 按节拍器的「最小间隔 + 抖动」等待；已熔断时不再等待。 */
    protected static void paceSleep() {
        if (PACER.isStopped()) {
            return;
        }
        long wait = PACER.delayBeforeNext(System.currentTimeMillis());
        if (wait > 0L) {
            TimeUtil.sleep(wait);
        }
    }

    /** 统一登记一次请求结果：节拍器与循环守卫同步驱动熔断。 */
    protected static boolean recordOutcome(MemberResultPolicy.Outcome outcome) {
        long now = System.currentTimeMillis();
        boolean pacerOk = PACER.record(outcome, now);
        boolean guardOk = GUARD.record(outcome);
        return pacerOk && guardOk;
    }

    /** 新版接口的 resultData/taskProcessVOList 也算成功，避免误记为连续失败。 */
    private static MemberResultPolicy.Outcome outcomeOf(JSONObject jo) {
        MemberResultPolicy.Outcome outcome = MemberResultPolicy.classify(jo);
        if (isSuccess(jo) && (outcome == MemberResultPolicy.Outcome.UNKNOWN
                || outcome == MemberResultPolicy.Outcome.RETRYABLE)) {
            return MemberResultPolicy.Outcome.SUCCESS;
        }
        return outcome;
    }

    /** 同一任务的批量申请与逐条申请兜底只计一次每日预算。 */
    private static boolean consumeApplyBudget(TaskItem it) {
        if (it.applyBudgetCharged) {
            return true;
        }
        if (!consumeBudget(MemberActionBudget.CAT_TASK_APPLY)) {
            return false;
        }
        it.applyBudgetCharged = true;
        return true;
    }

    private void verifySubmitted(Map<TaskItem, Integer> submitted, String label) {
        long nowSec = System.currentTimeMillis() / 1000L;
        if (riskBlocked()) {
            Log.i(TAG, label + "列表暂不可用，本轮上报结果留待下轮确认");
            for (TaskItem it : submitted.keySet()) {
                setTaskCooldown(it.name, nowSec, it.gameTask ? GAME_TASK_COOLDOWN_SEC : TASK_COOLDOWN_SEC);
            }
            return;
        }
        ListResult res = refetchTaskList(true);
        if (!res.ok) {
            Log.i(TAG, label + "回读列表失败，本轮上报结果留待下轮确认");
            for (TaskItem it : submitted.keySet()) {
                setTaskCooldown(it.name, nowSec, it.gameTask ? GAME_TASK_COOLDOWN_SEC : TASK_COOLDOWN_SEC);
            }
            return;
        }
        Map<TaskItem, Integer> pendingGames = new LinkedHashMap<>();
        for (Map.Entry<TaskItem, Integer> e : submitted.entrySet()) {
            TaskItem it = e.getKey();
            int times = e.getValue();
            if (isConfirmed(it, times, res)) {
                logDone(it, times, label);
            } else if (it.gameTask) {
                pendingGames.put(it, times);
            } else {
                Log.i(TAG, label + "上报待服务端确认[" + it.name + "]");
                if (res.findTask(it.configId, it.name) != null || times >= it.remainingTimes()) {
                    setTaskCooldown(it.name, nowSec, TASK_COOLDOWN_SEC);
                }
            }
        }
        if (!pendingGames.isEmpty()) {
            TimeUtil.sleep(4000L);
            ListResult late = refetchTaskList(true);
            boolean lateOk = late != null && late.ok;
            if (lateOk) {
                res = late;
            }
            for (Map.Entry<TaskItem, Integer> e : pendingGames.entrySet()) {
                TaskItem it = e.getKey();
                int times = e.getValue();
                if (lateOk && isConfirmed(it, times, res)) {
                    logDone(it, times, label);
                } else {
                    Log.i(TAG, label + "上报待服务端确认[" + it.name + "]");
                    setTaskCooldown(it.name, nowSec, GAME_TASK_COOLDOWN_SEC);
                }
            }
        }
    }

    /** 本轮休息原因：新版/旧版各自一份标记，避免一侧被限流把另一侧也停掉。 */
    private String listRiskFlag() {
        return legacySide ? FLAG_LIST_RISK_V1 : FLAG_LIST_RISK;
    }

    private boolean riskBlocked() {
        String riskFlag = listRiskFlag();
        String failFlag = legacySide ? FLAG_LIST_FAILED_V1 : FLAG_LIST_FAILED;
        return (!PerformanceMode.isRiskControlOff() && Status.hasFlagToday(riskFlag))
                || (!PerformanceMode.isCircuitBreakerOff() && Status.hasFlagToday(failFlag));
    }

    private ListResult refetchTaskList(boolean force) {
        return legacySide ? fetchLegacyTaskList(force) : fetchTaskList(force);
    }

    private boolean isConfirmed(TaskItem it, int times, ListResult res) {
        TaskItem now = res.findTask(it.configId, it.name);
        if (now != null) {
            return now.isCountReached() || isDoneStatus(now.status);
        }
        boolean allTimes = it.gameTask || times >= it.remainingTimes();
        return allTimes && (res.isHistoryDoneToday(it.configId, it.name) || !res.tasks.isEmpty());
    }

    private void logDone(TaskItem it, int times, String label) {
        String reward = it.gameTask ? it.awardPoint : multiplyAward(it.awardPoint, times);
        Log.other(label + "🎖️完成[" + it.name + "]#获得[" + reward + "积分]");
    }

    private void doAdTask(TaskItem it, String label) {
        try {
            JSONObject extMap = it.lightsAdExtMap;
            if (extMap == null) {
                Log.i(TAG, label + "⏭️跳过[" + it.name + "]#广告任务缺少扩展参数");
                MessageUtil.MarkTaskBlackListConfirm("AntMember", blackListField, blackListTitle, it.name);
                return;
            }
            String bizId = extMap.optString("bizId", "");
            String adId = extMap.optString("adId", "");
            if (bizId.isEmpty() || adId.isEmpty()) {
                Log.i(TAG, label + "⏭️跳过[" + it.name + "]#广告任务缺少必要参数");
                MessageUtil.MarkTaskBlackListConfirm("AntMember", blackListField, blackListTitle, it.name);
                return;
            }
            int awardNum = parseIntSafe(it.awardPoint);
            if (!GUARD.claim("adTask", bizId + ":" + adId)) {
                logSkipOnce("antmember::dupAd::" + it.name, label + "⏭️跳过[" + it.name + "]#本轮已处理");
                return;
            }
            if (!GUARD.tryRequest() || !consumeBudget(MemberActionBudget.CAT_AD_TASK)) {
                return;
            }
            JSONObject applyJo = new JSONObject(AntMemberRpcCall.applyAdTask(bizId, adId, awardNum, extMap));
            recordOutcome(outcomeOf(applyJo));
            if (!isSuccess(applyJo)) {
                if (isRiskControl(applyJo)) {
                    markRisk();
                    logOnceResult(sideKey + "::risk", label + "⏭️广告任务被平台限流，今日暂停");
                    return;
                }
                if (MessageUtil.isRetryable(applyJo) || MessageUtil.isServerBusy(applyJo)) {
                    Log.i(TAG, label + "⏭️广告任务申请暂不可用[" + it.name + "]");
                    setTaskCooldown(it.name, System.currentTimeMillis() / 1000L);
                    return;
                }
                Log.i(TAG, label + "⏭️广告任务申请失败[" + it.name + "]#" + StringUtil.truncate(applyJo.toString(), 160));
                MessageUtil.checkResultCodeAndMarkTaskBlackList(blackListField, it.name, applyJo);
                setTaskCooldown(it.name, System.currentTimeMillis() / 1000L);
                return;
            }
            int waitSec = Math.max(it.browseSeconds > 0 ? it.browseSeconds : 15, 15);
            Log.i(TAG, label + "广告任务等待浏览[" + it.name + "]时长" + waitSec + "秒");
            for (int s = 0; s < waitSec; s++) {
                if (Thread.currentThread().isInterrupted()) {
                    Log.i(TAG, label + "广告任务等待已中断[" + it.name + "]");
                    return;
                }
                TimeUtil.sleep(1000L);
            }
            if (!GUARD.tryRequest()) {
                return;
            }
            JSONObject finishJo = new JSONObject(AntMemberRpcCall.finishAdTask(bizId));
            recordOutcome(outcomeOf(finishJo));
            paceSleep();
            if (!isSuccess(finishJo)) {
                if (isRiskControl(finishJo)) {
                    markRisk();
                    logOnceResult(sideKey + "::risk", label + "⏭️广告任务被平台限流，今日暂停");
                    return;
                }
                Log.i(TAG, label + "⏭️广告任务完成失败[" + it.name + "]#" + StringUtil.truncate(finishJo.toString(), 160));
                MessageUtil.checkResultCodeAndMarkTaskBlackList(blackListField, it.name, finishJo);
                setTaskCooldown(it.name, System.currentTimeMillis() / 1000L);
                return;
            }
            Status.flagToday(adDoneKey(it.name));
            Log.other(label + "🎖️完成[" + it.name + "]#获得[" + awardNum + "积分]");
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "doAdTask err:", t);
        }
    }

    private ListResult fetchTaskList(boolean force) {
        String uid = UserIdMap.getCurrentUid();
        long now = System.currentTimeMillis();
        synchronized (BaseAntMember.class) {
            if (!force && cachedResult != null && Objects.equals(cacheUid, uid)
                    && now - cacheAtMs < CACHE_TTL_MS) {
                return cachedResult;
            }
            if (!PerformanceMode.isRiskControlOff() && Status.hasFlagToday(FLAG_LIST_RISK)) {
                ListResult r = new ListResult();
                r.risk = true;
                return r;
            }
            if (!PerformanceMode.isCircuitBreakerOff() && Status.hasFlagToday(FLAG_LIST_FAILED)) {
                ListResult r = new ListResult();
                r.failedAllDay = true;
                return r;
            }
            if (!force) {
                if (isCoolingDown(INT_FETCH_COOLDOWN, "会员任务列表")) {
                    return new ListResult();
                }
                long emptyUntil = Status.getIntFlagToday(INT_EMPTY_COOLDOWN);
                if (!PerformanceMode.isCooldownOff() && cachedResult != null && Objects.equals(cacheUid, uid)
                        && cachedResult.ok && cachedResult.tasks.isEmpty() && now / 1000L < emptyUntil) {
                    return cachedResult;
                }
            }
            if (!GUARD.tryRequest("taskFetch", uid) || !consumeBudget(MemberActionBudget.CAT_TASK_FETCH)) {
                return new ListResult();
            }
            JSONObject mainJo;
            try {
                mainJo = ThrottleRetry.call(TAG + " signPageTaskListV2", AntMemberRpcCall::signPageTaskListV2);
            } catch (TaskCancelledException e) {
                throw e;
            } catch (Throwable t) {
                recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                paceSleep();
                Log.err(TAG, "signPageTaskListV2 err:", t);
                return force ? new ListResult() : handleFetchFailure("请求异常");
            }
            recordOutcome(outcomeOf(mainJo));
            paceSleep();
            if (mainJo == null) {
                return force ? new ListResult() : handleFetchFailure("请求异常");
            }
            if (isRiskControl(mainJo)) {
                if (!force) {
                    deferAfterRisk(INT_LIST_RISK_HITS, INT_FETCH_COOLDOWN, "会员任务列表");
                }
                markRisk();
                ListResult r = new ListResult();
                r.risk = true;
                return r;
            }
            if (!isSuccess(mainJo)) {
                return force ? new ListResult() : handleFetchFailure("接口返回失败");
            }
            if (Status.getIntFlagToday(INT_FETCH_FAIL) > 0) {
                Status.setIntFlagToday(INT_FETCH_FAIL, 0);
            }
            if (Status.getIntFlagToday(INT_LIST_RISK_HITS) > 0) {
                Status.setIntFlagToday(INT_LIST_RISK_HITS, 0);
            }
            ListResult res = parseResult(mainJo, SOURCE_MAIN);
            // 主列表已 1009 时不打福利列表：上游 3bb49065 的「当日停止全部会员列表请求」
            if (!res.risk && !Status.hasFlagToday(FLAG_LIST_RISK)
                    && !isCoolingDown(INT_WELFARE_COOLDOWN, "限时福利列表")
                    && GUARD.tryRequest("taskQuery", uid)
                    && consumeBudget(MemberActionBudget.CAT_TASK_QUERY)) {
                try {
                    JSONObject welfareJo = ThrottleRetry.call(
                            TAG + " queryAllStatusTaskListV2", AntMemberRpcCall::queryAllStatusTaskListV2);
                    recordOutcome(outcomeOf(welfareJo));
                    paceSleep();
                    if (isRiskControl(welfareJo)) {
                        deferAfterRisk(INT_WELFARE_RISK_HITS, INT_WELFARE_COOLDOWN, "限时福利列表");
                        markRisk();
                        res.risk = true;
                        logOnceResult(sideKey + "::welfareRisk", LABEL_NEW + "⏭️限时福利列表被平台限流，今日暂停");
                    } else if (isSuccess(welfareJo)) {
                        if (Status.getIntFlagToday(INT_WELFARE_RISK_HITS) > 0) {
                            Status.setIntFlagToday(INT_WELFARE_RISK_HITS, 0);
                        }
                        ListResult welfare = parseResult(welfareJo, SOURCE_WELFARE);
                        for (TaskItem item : welfare.tasks) {
                            res.addTask(item);
                        }
                        res.nonBrowseCategories.addAll(welfare.nonBrowseCategories);
                    } else if (!PerformanceMode.isCooldownOff()) {
                        Status.setIntFlagToday(INT_WELFARE_COOLDOWN,
                                (int) (now / 1000L + WELFARE_COOLDOWN_SEC));
                    }
                } catch (TaskCancelledException e) {
                    throw e;
                } catch (Throwable t) {
                    recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                    paceSleep();
                    Log.err(TAG, "queryAllStatusTaskListV2 err:", t);
                    if (!PerformanceMode.isCooldownOff()) {
                        Status.setIntFlagToday(INT_WELFARE_COOLDOWN,
                                (int) (now / 1000L + WELFARE_COOLDOWN_SEC));
                    }
                }
            }
            if (res.risk) {
                // 任一列表接口 1009：当日不再发列表请求，也不缓存半成品结果
                res.ok = false;
                return res;
            }
            cacheUid = uid;
            cacheAtMs = now;
            cachedResult = res;
            if (res.tasks.isEmpty()) {
                Status.setIntFlagToday(INT_EMPTY_COOLDOWN, (int) (now / 1000L + EMPTY_COOLDOWN_SEC));
            }
            return res;
        }
    }

    /**
     * 旧版取数：重构前的 h5 接口（signPageTaskList / queryAllStatusTaskList）。
     * <p>标记、缓存、冷却全部独立：新版被限流时旧版仍可正常取数，反之亦然。
     */
    private ListResult fetchLegacyTaskList(boolean force) {
        String uid = UserIdMap.getCurrentUid();
        long now = System.currentTimeMillis();
        synchronized (BaseAntMember.class) {
            if (!force && legacyCachedResult != null && Objects.equals(legacyCacheUid, uid)
                    && now - legacyCacheAtMs < CACHE_TTL_MS) {
                return legacyCachedResult;
            }
            if (!PerformanceMode.isRiskControlOff() && Status.hasFlagToday(FLAG_LIST_RISK_V1)) {
                ListResult r = new ListResult();
                r.risk = true;
                return r;
            }
            if (!PerformanceMode.isCircuitBreakerOff() && Status.hasFlagToday(FLAG_LIST_FAILED_V1)) {
                ListResult r = new ListResult();
                r.failedAllDay = true;
                return r;
            }
            if (!force) {
                if (isCoolingDown(INT_FETCH_COOLDOWN_V1, LABEL_LEGACY + "任务列表")) {
                    return new ListResult();
                }
                long emptyUntil = Status.getIntFlagToday(INT_EMPTY_COOLDOWN_V1);
                if (!PerformanceMode.isCooldownOff() && legacyCachedResult != null
                        && Objects.equals(legacyCacheUid, uid)
                        && legacyCachedResult.ok && legacyCachedResult.tasks.isEmpty()
                        && now / 1000L < emptyUntil) {
                    return legacyCachedResult;
                }
            }
            if (!GUARD.tryRequest("legacyTaskFetch", uid) || !consumeBudget(MemberActionBudget.CAT_TASK_FETCH)) {
                return new ListResult();
            }
            JSONObject mainJo;
            try {
                mainJo = ThrottleRetry.call(TAG + " signPageTaskList", AntMemberRpcCall::signPageTaskList);
            } catch (TaskCancelledException e) {
                throw e;
            } catch (Throwable t) {
                recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                paceSleep();
                Log.err(TAG, "signPageTaskList err:", t);
                return force ? new ListResult() : handleLegacyFetchFailure("请求异常");
            }
            recordOutcome(outcomeOf(mainJo));
            paceSleep();
            if (mainJo == null) {
                return force ? new ListResult() : handleLegacyFetchFailure("请求异常");
            }
            if (isRiskControl(mainJo)) {
                if (!force) {
                    deferAfterRisk(INT_LIST_RISK_HITS_V1, INT_FETCH_COOLDOWN_V1, LABEL_LEGACY + "任务列表");
                }
                markRisk(true);
                ListResult r = new ListResult();
                r.risk = true;
                return r;
            }
            if (!isSuccess(mainJo)) {
                return force ? new ListResult() : handleLegacyFetchFailure("接口返回失败");
            }
            if (Status.getIntFlagToday(INT_FETCH_FAIL_V1) > 0) {
                Status.setIntFlagToday(INT_FETCH_FAIL_V1, 0);
            }
            if (Status.getIntFlagToday(INT_LIST_RISK_HITS_V1) > 0) {
                Status.setIntFlagToday(INT_LIST_RISK_HITS_V1, 0);
            }
            ListResult res = parseResult(mainJo, SOURCE_MAIN);
            if (!res.risk && !Status.hasFlagToday(FLAG_LIST_RISK_V1)
                    && !isCoolingDown(INT_WELFARE_COOLDOWN_V1, LABEL_LEGACY + "限时福利列表")
                    && GUARD.tryRequest("legacyTaskQuery", uid)
                    && consumeBudget(MemberActionBudget.CAT_TASK_QUERY)) {
                try {
                    JSONObject welfareJo = ThrottleRetry.call(
                            TAG + " queryAllStatusTaskList", AntMemberRpcCall::queryAllStatusTaskList);
                    recordOutcome(outcomeOf(welfareJo));
                    paceSleep();
                    if (isRiskControl(welfareJo)) {
                        deferAfterRisk(INT_WELFARE_RISK_HITS_V1, INT_WELFARE_COOLDOWN_V1,
                                LABEL_LEGACY + "限时福利列表");
                        markRisk(true);
                        res.risk = true;
                        logOnceResult(sideKey + "::welfareRisk", LABEL_LEGACY + "⏭️限时福利列表被平台限流，今日暂停");
                    } else if (isSuccess(welfareJo)) {
                        if (Status.getIntFlagToday(INT_WELFARE_RISK_HITS_V1) > 0) {
                            Status.setIntFlagToday(INT_WELFARE_RISK_HITS_V1, 0);
                        }
                        ListResult welfare = parseResult(welfareJo, SOURCE_WELFARE);
                        for (TaskItem item : welfare.tasks) {
                            res.addTask(item);
                        }
                        res.nonBrowseCategories.addAll(welfare.nonBrowseCategories);
                    } else if (!PerformanceMode.isCooldownOff()) {
                        Status.setIntFlagToday(INT_WELFARE_COOLDOWN_V1,
                                (int) (now / 1000L + WELFARE_COOLDOWN_SEC));
                    }
                } catch (TaskCancelledException e) {
                    throw e;
                } catch (Throwable t) {
                    recordOutcome(MemberResultPolicy.Outcome.RETRYABLE);
                    paceSleep();
                    Log.err(TAG, "queryAllStatusTaskList err:", t);
                    if (!PerformanceMode.isCooldownOff()) {
                        Status.setIntFlagToday(INT_WELFARE_COOLDOWN_V1,
                                (int) (now / 1000L + WELFARE_COOLDOWN_SEC));
                    }
                }
            }
            if (res.risk) {
                // 任一列表接口 1009：旧版同样当日停止列表请求
                res.ok = false;
                return res;
            }
            legacyCacheUid = uid;
            legacyCacheAtMs = now;
            legacyCachedResult = res;
            if (res.tasks.isEmpty()) {
                Status.setIntFlagToday(INT_EMPTY_COOLDOWN_V1, (int) (now / 1000L + EMPTY_COOLDOWN_SEC));
            }
            return res;
        }
    }

    /** 旧版取数失败：与新版同样的「连续失败才停手」，但计数与当日标记各用各的。 */
    private ListResult handleLegacyFetchFailure(String reason) {
        int failures = Status.getIntFlagToday(INT_FETCH_FAIL_V1) + 1;
        Status.setIntFlagToday(INT_FETCH_FAIL_V1, failures);
        if (!PerformanceMode.isCooldownOff()) {
            Status.setIntFlagToday(INT_FETCH_COOLDOWN_V1,
                    (int) (System.currentTimeMillis() / 1000L + FETCH_COOLDOWN_SEC));
        }
        ListResult r = new ListResult();
        if (!PerformanceMode.isCircuitBreakerOff() && failures >= MAX_FETCH_FAILURES) {
            Status.flagToday(FLAG_LIST_FAILED_V1);
            r.failedAllDay = true;
            Log.record(LABEL_LEGACY + "⏭️任务列表连续" + failures + "次获取失败(" + reason + ")，今日不再重试");
        } else if (!PerformanceMode.isCooldownOff()) {
            Log.i(TAG, LABEL_LEGACY + "任务列表获取失败(" + reason + ")，第" + failures + "/"
                    + MAX_FETCH_FAILURES + "次，冷却" + (FETCH_COOLDOWN_SEC / 60) + "分钟后重试");
        }
        return r;
    }

    private ListResult handleFetchFailure(String reason) {
        int failures = Status.getIntFlagToday(INT_FETCH_FAIL) + 1;
        Status.setIntFlagToday(INT_FETCH_FAIL, failures);
        if (!PerformanceMode.isCooldownOff()) {
            Status.setIntFlagToday(INT_FETCH_COOLDOWN,
                    (int) (System.currentTimeMillis() / 1000L + FETCH_COOLDOWN_SEC));
        }
        ListResult r = new ListResult();
        if (!PerformanceMode.isCircuitBreakerOff() && failures >= MAX_FETCH_FAILURES) {
            Status.flagToday(FLAG_LIST_FAILED);
            r.failedAllDay = true;
            Log.record("会员任务⏭️任务列表连续" + failures + "次获取失败(" + reason + ")，今日不再重试");
        } else if (PerformanceMode.isCooldownOff()) {
            Log.i(TAG, "任务列表获取失败(" + reason + ")，第" + failures + "次，立即重试");
        } else {
            Log.i(TAG, "任务列表获取失败(" + reason + ")，第" + failures + "/" + MAX_FETCH_FAILURES
                    + "次，冷却" + (FETCH_COOLDOWN_SEC / 60) + "分钟后重试");
        }
        return r;
    }

    private ListResult parseResult(JSONObject jo, String source) {
        ListResult res = new ListResult();
        res.ok = true;
        try {
            JSONObject data = jo.optJSONObject("resultData");
            JSONObject root = data == null ? jo : data;
            collectCategories(root.optJSONArray("categoryTaskList"), res, source);
            collectCategories(root.optJSONArray("categoryTaskVOList"), res, source);
            collectCategories(jo.optJSONArray("categoryTaskList"), res, source);
            collectCategories(jo.optJSONArray("categoryTaskVOList"), res, source);
            collectTaskArray(root.optJSONArray("taskProcessVOList"), res, false, source);
            collectTaskArray(jo.optJSONArray("taskProcessVOList"), res, false, source);
            collectTaskArray(root.optJSONArray("availableTaskList"), res, false, source);
            collectTaskArray(jo.optJSONArray("availableTaskList"), res, false, source);
            collectTaskArray(root.optJSONArray("adTaskList"), res, true, source);
            collectTaskArray(jo.optJSONArray("adTaskList"), res, true, source);
            collectTaskArray(root.optJSONArray("adFixedPositionList"), res, true, source);
            collectTaskArray(jo.optJSONArray("adFixedPositionList"), res, true, source);
            String today = todayPrefix();
            long dayStart = todayStartMillis(today);
            collectHistoryDone(root.optJSONArray("taskHistoryVOList"), res, today, dayStart);
            collectHistoryDone(jo.optJSONArray("taskHistoryList"), res, today, dayStart);
        } catch (Throwable t) {
            Log.err(TAG, "parseResult err:", t);
            res.ok = false;
        }
        return res;
    }

    private static void collectCategories(JSONArray cats, ListResult res, String source) {
        if (cats == null) {
            return;
        }
        for (int i = 0; i < cats.length(); i++) {
            JSONObject cat = cats.optJSONObject(i);
            if (cat == null) {
                continue;
            }
            String type = cat.optString("type", "");
            if (!type.isEmpty() && !"BROWSE".equals(type)) {
                res.nonBrowseCategories.add(cat);
            }
            collectTaskArray(cat.optJSONArray("taskProcessVOList"), res, false, source);
            collectTaskArray(cat.optJSONArray("taskList"), res, false, source);
            collectTaskArray(cat.optJSONArray("taskVOList"), res, false, source);
        }
    }

    private static void collectTaskArray(JSONArray arr, ListResult res, boolean forceAd, String source) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t == null) {
                continue;
            }
            res.addTask(TaskItem.from(t, forceAd, source));
        }
    }

    /** 从响应里收集任务名称候选：广告任务归广告候选，其余归普通候选；只提供候选项，不改黑名单。 */
    static void collectCandidateNames(JSONObject jo, Set<String> normalNames, Set<String> adNames) {
        if (jo == null || normalNames == null || adNames == null) {
            return;
        }
        try {
            JSONObject data = jo.optJSONObject("resultData");
            JSONObject root = data == null ? jo : data;
            List<JSONArray> arrays = new ArrayList<>();
            arrays.add(root.optJSONArray("taskProcessVOList"));
            arrays.add(root.optJSONArray("availableTaskList"));
            arrays.add(jo.optJSONArray("availableTaskList"));
            arrays.add(root.optJSONArray("adTaskList"));
            arrays.add(jo.optJSONArray("adTaskList"));
            arrays.add(root.optJSONArray("adFixedPositionList"));
            arrays.add(jo.optJSONArray("adFixedPositionList"));
            arrays.add(root.optJSONArray("taskHistoryVOList"));
            arrays.add(jo.optJSONArray("taskHistoryList"));
            arrays.add(root.optJSONArray("categoryTaskVOList"));
            arrays.add(root.optJSONArray("categoryTaskList"));
            arrays.add(jo.optJSONArray("categoryTaskVOList"));
            arrays.add(jo.optJSONArray("categoryTaskList"));
            for (JSONArray arr : arrays) {
                collectCandidateFromArray(arr, normalNames, adNames);
            }
        } catch (Throwable t) {
            Log.err(AUX_TAG, "collectCandidateNames err:", t);
        }
    }

    private static void collectCandidateFromArray(JSONArray arr, Set<String> normalNames, Set<String> adNames) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            if (o.has("taskList") || o.has("taskVOList")
                    || (o.has("taskProcessVOList") && taskConfig(o) == null)) {
                collectCandidateFromArray(o.optJSONArray("taskList"), normalNames, adNames);
                collectCandidateFromArray(o.optJSONArray("taskVOList"), normalNames, adNames);
                collectCandidateFromArray(o.optJSONArray("taskProcessVOList"), normalNames, adNames);
                continue;
            }
            JSONObject cfg = taskConfig(o);
            if (cfg == null) {
                continue;
            }
            String n = cfg.optString("name", "");
            if (n.isEmpty()) {
                n = cfg.optString("title", "");
            }
            n = n == null ? "" : n.trim();
            if (n.isEmpty()) {
                continue;
            }
            if (isAdTask(o)) {
                adNames.add(n);
            } else {
                normalNames.add(n);
            }
        }
    }

    private static String awardPointOf(JSONObject cfg) {
        if (cfg == null) {
            return "";
        }
        JSONObject awardParam = cfg.optJSONObject("awardParam");
        if (awardParam != null) {
            return awardParam.optString("awardParamPoint", "");
        }
        JSONArray stages = cfg.optJSONArray("stageVOList");
        if (stages != null && stages.length() > 0) {
            JSONObject stage = stages.optJSONObject(0);
            if (stage != null) {
                JSONObject p = stage.optJSONObject("awardParam");
                if (p != null) {
                    return p.optString("awardParamPoint", "");
                }
            }
        }
        return "";
    }

    private static String extractUrlParam(String url, String name) {
        if (url == null || url.isEmpty() || name == null || name.isEmpty()) {
            return "";
        }
        try {
            String decoded = java.net.URLDecoder.decode(url, "UTF-8");
            Matcher m = Pattern.compile("[?&]" + Pattern.quote(name) + "=([^&#]+)").matcher(decoded);
            if (m.find()) {
                return m.group(1).trim();
            }
            if ("channel".equals(name)) {
                m = Pattern.compile("[?&=]channel=([^&#]+)").matcher(decoded);
                if (m.find()) {
                    return m.group(1).trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String targetBusinessOf(JSONObject t, JSONObject cfg) {
        JSONArray arr = t.optJSONArray("targetBusiness");
        if (arr == null || arr.length() == 0) {
            arr = cfg == null ? null : cfg.optJSONArray("targetBusiness");
        }
        if (arr != null && arr.length() > 0) {
            return arr.optString(0, "");
        }
        String s = t.optString("targetBusiness", "");
        if (s.isEmpty() && cfg != null) {
            s = cfg.optString("targetBusiness", "");
        }
        return s == null ? "" : s;
    }

    private static int parseIntValue(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        try {
            String s = String.valueOf(v).trim();
            if (s.isEmpty()) {
                return 0;
            }
            return (int) Double.parseDouble(s);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int parsePassCount(String title) {
        if (title == null || title.isEmpty()) {
            return 1;
        }
        Matcher m = PASS_COUNT_PATTERN.matcher(title);
        if (m.find()) {
            try {
                int n = Integer.parseInt(m.group(1));
                if (n >= 1) {
                    return Math.min(n, MAX_GAME_PASS_PER_TASK);
                }
            } catch (Throwable ignored) {
            }
        }
        return 1;
    }

    private static boolean isBrowseBusiness(String tb) {
        return tb != null && tb.startsWith("BROWSE#") && tb.split("#").length >= 2;
    }

    /** 返回 {bizParam, bizSubType}，参数顺序与原浏览任务上报一致。 */
    private static String[] splitBrowseBusiness(String tb) {
        if (tb == null) {
            return null;
        }
        String[] p = tb.split("#");
        if (p.length < 2 || !"BROWSE".equals(p[0])) {
            return null;
        }
        if (p.length > 2) {
            return new String[]{p[2], p[1]};
        }
        return new String[]{p[1], p[0]};
    }

    private static boolean isDoneStatus(String status) {
        return status.endsWith("AWARDED") || status.endsWith("FINISHED") || status.endsWith("RECEIVED")
                || status.endsWith("COMPLETED") || status.endsWith("EXPIRED");
    }

    private static JSONObject resultMapOf(JSONObject jo) {
        if (jo == null) {
            return null;
        }
        JSONObject data = jo.optJSONObject("resultData");
        JSONObject map = data == null ? null : data.optJSONObject("resultMap");
        if (map == null) {
            map = jo.optJSONObject("resultMap");
        }
        return map;
    }

    static boolean isSuccess(JSONObject jo) {
        if (jo == null || isRiskControl(jo)) {
            return false;
        }
        String rc = jo.optString("resultCode", "").trim();
        if ("SUCCESS".equalsIgnoreCase(rc) || "100000000".equals(rc) || "100".equals(rc) || "200".equals(rc)) {
            return true;
        }
        if ("100000000".equals(jo.optString("code", "").trim())) {
            return true;
        }
        if (jo.optBoolean("success")) {
            return true;
        }
        if (jo.has("error") && !jo.optString("error", "").isEmpty()) {
            return false;
        }
        return jo.has("resultData")
                || jo.has("availableTaskList") || jo.has("taskProcessVOList")
                || jo.has("categoryTaskVOList") || jo.has("categoryTaskList")
                || jo.has("taskHistoryList") || jo.has("taskHistoryVOList");
    }

    static boolean isRiskControl(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        for (String field : new String[]{"error", "errorTip", "code", "resultCode", "errorCode"}) {
            if ("1009".equals(jo.optString(field, "").trim())) {
                return true;
            }
        }
        String msg = jo.optString("errorMessage", "") + jo.optString("desc", "")
                + jo.optString("resultDesc", "");
        return msg.contains("人气太旺") || msg.contains("操作频繁") || msg.contains("访问过于频繁");
    }

    private static String todayPrefix() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    private static long todayStartMillis(String today) {
        try {
            return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .parse(today).getTime();
        } catch (Throwable ignored) {
            return System.currentTimeMillis() - 86_400_000L;
        }
    }

    private static void collectHistoryDone(JSONArray arr, ListResult res, String today, long dayStart) {
        if (arr == null) {
            return;
        }
        long dayEnd = dayStart + 86_400_000L;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t == null) {
                continue;
            }
            String st = t.optString("status", "");
            if (st.isEmpty()) {
                st = t.optString("taskStatus", "");
            }
            if ("EXPIRED".equalsIgnoreCase(st == null ? "" : st.trim())) {
                continue;
            }
            boolean todayDone = false;
            JSONObject ext = t.optJSONObject("extInfo");
            String awardTime = ext == null ? "" : ext.optString("awardSuccessTime", "");
            if (!awardTime.isEmpty() && awardTime.startsWith(today)) {
                todayDone = true;
            } else if (isMillisInRange(t.opt("awardSuccessTime"), dayStart, dayEnd)
                    || isMillisInRange(t.opt("gmtFinish"), dayStart, dayEnd)) {
                todayDone = true;
            }
            if (!todayDone) {
                continue;
            }
            JSONObject cfg = taskConfig(t);
            String cid = cfg == null ? "" : cfg.optString("id", "");
            if (cid.isEmpty() && cfg != null) {
                cid = cfg.optString("configId", "");
            }
            if (cid.isEmpty()) {
                cid = t.optString("configId", "");
            }
            cid = cid == null ? "" : cid.trim();
            if (!cid.isEmpty()) {
                res.historyDoneIds.add(cid);
            }
            String n = cfg == null ? "" : cfg.optString("name", "");
            if (n.isEmpty() && cfg != null) {
                n = cfg.optString("title", "");
            }
            n = n == null ? "" : n.trim();
            if (!n.isEmpty()) {
                res.historyDoneNames.add(n);
            }
        }
    }

    private static boolean isMillisInRange(Object v, long start, long end) {
        if (v == null) {
            return false;
        }
        long ms;
        if (v instanceof Number) {
            ms = ((Number) v).longValue();
        } else {
            try {
                ms = Long.parseLong(String.valueOf(v).trim());
            } catch (Throwable ignored) {
                return false;
            }
        }
        if (ms > 0 && ms < 10_000_000_000L) {
            ms *= 1000L;
        }
        return ms >= start && ms < end;
    }

    private static void markRisk() {
        markRisk(false);
    }

    /** 任一列表接口 1009 后当日停止该侧的会员列表请求：只重试只会一直被限流。 */
    private static void markRisk(boolean legacy) {
        if (!PerformanceMode.isRiskControlOff()) {
            Status.flagToday(legacy ? FLAG_LIST_RISK_V1 : FLAG_LIST_RISK);
        }
    }

    private void setTaskCooldown(String name, long nowSec) {
        setTaskCooldown(name, nowSec, TASK_COOLDOWN_SEC);
    }

    private void setTaskCooldown(String name, long nowSec, long cooldownSec) {
        Status.setIntFlagToday(taskCooldownKey(name), (int) (nowSec + cooldownSec));
    }

    private void logOnceResult(String flag, String message) {
        if (Status.hasFlagToday(flag)) {
            return;
        }
        Status.flagToday(flag);
        Log.other(message);
    }

    private static String multiplyAward(String awardPoint, int times) {
        String base = awardPoint == null || awardPoint.isEmpty() ? "0" : awardPoint.trim();
        if (times <= 1) {
            return base;
        }
        try {
            return String.valueOf(Long.parseLong(base) * times);
        } catch (Throwable ignored) {
            return base + "*" + times;
        }
    }
}
