/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.sesameDog;

import android.content.Context;

import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.hook.MtopSender;
import io.github.daqinshihuang.sesame.hook.SesameDogAuth;
import io.github.daqinshihuang.sesame.model.base.TaskCommon;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.TimeUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 芝麻粒乐游记(芝麻狗)自动任务。
 *
 * <p>能力: 直接复用宿主会话拿 alisports 授权(无需授权码), 对每个已参与的城市游玩记录
 * 「前进」到当日上限; 一个城市刷满(接口返回 SESAME_DOG_DAILY_LIMIT)后自动切换下一个城市记录继续刷,
 * 直到所有城市记录都到上限 / 活动积分耗尽。
 *
 * <p>机制(真机抓包确认): 每次前进 +5 站点进度、消耗 5 活动积分(singleConsumePoints);
 * 每日前进次数按「游玩记录(playingId)」独立计数, 所以切换记录能绕开当前记录的满额,
 * 但积分是全局共用的, 积分不足时会自然停下。
 *
 * <p>线程约定: 由 ModelTask 的任务线程调用, 内部全是阻塞式 MTOP 调用。
 */
public class SesameDog extends ModelTask {

    private static final String TAG = SesameDog.class.getSimpleName();

    private static final String FLAG_DEBUG_WRITTEN = "sesameDog::debug";

    /**
     * 单城市前进次数的默认保护上限。真正的当日上限由服务端返回
     * {@code SESAME_DOG_DAILY_LIMIT} 决定——真机实测单记录当日上限为 25 / 50 次,
     * 这里留一倍余量; 若某记录刷到本地上限却没收到服务端上限, 说明真实上限更大,
     * 调大「单城市前进次数上限」即可继续刷。
     */
    private static final int DEFAULT_FORWARD_LIMIT = 100;
    /** 保护上限的硬顶, 避免误填导致长时间连续请求 */
    private static final int HARD_FORWARD_LIMIT = 500;
    private static final int MAX_RECORDS_PER_ROUND = 40;
    private static final int MAX_DEBUG_CHARS = 20000;
    private static final long SWITCH_INTERVAL_MS = 600L;
    /** 前进之间的随机间隔, 放慢避免风控 */
    private static final long FORWARD_INTERVAL_MIN_MS = 1200L;
    private static final long FORWARD_INTERVAL_MAX_MS = 2600L;

    /** 自动切换城市, 把每个记录都刷到当日上限 */
    private BooleanModelField autoSwitchCity;
    /** 自动完成前进途中弹出的浏览/点击类活动任务 */
    private BooleanModelField autoDoTask;
    /** 单城市前进次数上限保护 */
    private IntegerModelField maxForwardPerCity;

    private StringBuilder debugDump;
    private int debugWarnCount;

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public String getName() {
        return "芝麻粒乐游记";
    }

    public SesameDog() {
        autoSwitchCity = new BooleanModelField("autoSwitchCity", "自动切换城市刷到上限", true);
        autoDoTask = new BooleanModelField("autoDoTask", "自动完成活动任务弹窗(浏览/点击类)", true);
        maxForwardPerCity = new IntegerModelField("maxForwardPerCity", "单城市前进次数上限(保护)",
                DEFAULT_FORWARD_LIMIT, 1, HARD_FORWARD_LIMIT);
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(autoSwitchCity);
        modelFields.addField(autoDoTask);
        modelFields.addField(maxForwardPerCity);
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.other("任务暂停⏸️芝麻粒乐游记:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            // 任务对象跨轮复用, 排障缓冲区必须每轮重置, 否则第二轮起会被 MAX_DEBUG_CHARS 掐掉
            debugDump = null;
            debugWarnCount = 0;
            Log.record("芝麻粒乐游记: 开始 | " + MtopSender.stateText() + " " + SesameDogAuth.stateText());
            debug("base", MtopSender.stateText() + " " + SesameDogAuth.stateText());

            // 基座未就绪短路: 实例未捕获且 MtopService 不可用时, 首个 MTOP 请求只会挂死线程
            // (3.9.0 卡死闪退的触发点), 直接跳过本轮, 等基座恢复后自动继续
            if (!MtopSender.readyForSend()) {
                Log.error("芝麻粒乐游记⏸️ MTOP基座未就绪(实例未捕获且MtopService不可用), 本轮跳过#防止请求挂死");
                Log.record("芝麻粒乐游记⏸️ MTOP基座未就绪, 本轮跳过(下一轮自动恢复)");
                flushDebug(0, 0);
                return;
            }

            // 0) 路由探测: 活动改版/下线就别刷了
            MtopSender.Result pageroute = SesameDogRpcCall.pageroute();
            debug("pageroute", describeRaw(pageroute));
            if (pageroute == null) {
                Log.record("芝麻粒乐游记⏸️ 活动探测失败: 无可用的授权 token");
                flushDebug(0, 0);
                return;
            }
            if (!pageroute.ok) {
                warn("pageroute", pageroute);
                Log.record("芝麻粒乐游记⏸️ 活动探测失败: " + pageroute.brief() + " | " + pageroute.note);
                flushDebug(0, 0);
                return;
            }
            JSONObject routeBody = pageroute.body();
            String route = routeBody == null ? "" : routeBody.optString("routeRedirectType");
            if (!StringUtil.isEmpty(route) && !"DOG_HOME".equals(route) && !"APPLET_HOME".equals(route)) {
                Log.record("芝麻粒乐游记⏸️ 活动路由=" + route + "(非 DOG_HOME/APPLET_HOME), 本次不执行");
                flushDebug(0, 0);
                return;
            }

            // 1) 首页: 当前城市/记录/节点状态/活动积分
            MtopSender.Result index = SesameDogRpcCall.index();
            debug("index", describeRaw(index));
            if (index == null) {
                Log.record("芝麻粒乐游记⏸️ 未取到 alisports 授权 token, 本轮无法前进");
                flushDebug(0, 0);
                return;
            }
            if (!index.ok) {
                warn("index", index);
                Log.record("芝麻粒乐游记⏸️ 首页返回失败: " + index.brief() + " | " + index.note);
                flushDebug(0, 0);
                return;
            }
            JSONObject indexBody = index.body();
            JSONObject playing = indexBody == null ? null : indexBody.optJSONObject("playingIndexResult");
            String nodeState = indexBody == null ? "" : indexBody.optString("nodeState");
            String playingId = playing == null ? "" : playing.optString("playingId");
            String cityName = "";
            JSONObject city = playing == null ? null : playing.optJSONObject("playingCity");
            if (city != null) {
                cityName = city.optString("cityName");
            }
            int points = pointsOf(indexBody);
            int unit = singleConsumeOf(indexBody);
            Log.record("芝麻粒乐游记: 当前城市=" + (StringUtil.isEmpty(cityName) ? "?" : cityName)
                    + " 记录=" + playingId + " 状态=" + nodeState
                    + " 活动积分=" + (points < 0 ? "?" : String.valueOf(points))
                    + " 单次消耗=" + unit);
            if (!"PLAYING".equals(nodeState)) {
                if ("INITIALIZE".equals(nodeState)) {
                    Log.record("芝麻粒乐游记: 当前节点状态=" + nodeState + "，该账号还没有开始玩，"
                            + "请先在支付宝打开芝麻粒乐游记玩一次(走到第一站)再执行本任务");
                } else {
                    Log.record("芝麻粒乐游记⏸️ 当前节点状态=" + nodeState + ", 本次不前进");
                }
                flushDebug(0, 0);
                return;
            }
            if (points >= 0 && points < unit) {
                Log.record("芝麻粒乐游记⏸️ 活动积分不足(" + points + " < " + unit + "), 无法前进");
                flushDebug(0, 0);
                return;
            }

            // 2) 参与记录: 每个记录独立计数, 从这里挑还能刷的城市
            List<Record> records = listRecords();
            if (records.isEmpty()) {
                if (StringUtil.isEmpty(playingId)) {
                    Log.record("芝麻粒乐游记⏸️ 没有可用的游玩记录");
                    flushDebug(0, 0);
                    return;
                }
                records.add(new Record(playingId, cityName, "", -1, ""));
            }
            logRecords(records, maxForwardPerCity.getValue());

            int ceiling = maxForwardPerCity.getValue();
            int currentIndex = indexOf(records, playingId);
            List<Record> order = rotateFrom(records, currentIndex);
            if (!autoSwitchCity.getValue()) {
                // 用户关掉自动切换: 只刷当前记录
                order = new ArrayList<>();
                if (currentIndex >= 0) {
                    order.add(records.get(currentIndex));
                } else if (!records.isEmpty()) {
                    order.add(records.get(0));
                }
                Log.record("芝麻粒乐游记: 自动切换城市已关闭, 只刷当前记录");
            }

            String currentId = playingId;
            int totalForward = 0;
            int switched = 0;
            int consecutiveFail = 0;
            for (Record rec : order) {
                int remain = rec.remain(ceiling);
                if (remain <= 0) {
                    Log.record("芝麻粒乐游记: 跳过 " + rec.label() + "(今日已前进 "
                            + Math.max(0, rec.todayCount) + " 次, 已达上限)");
                    continue;
                }
                if (!rec.playingId.equals(currentId)) {
                    MtopSender.Result change = SesameDogRpcCall.changeRecord(rec.playingId);
                    debug("change:" + rec.playingId, describeRaw(change));
                    if (change == null || !change.ok) {
                        warn("change", change);
                        Log.record("芝麻粒乐游记⚠️ 切换到 " + rec.label() + " 失败: "
                                + (change == null ? "无响应" : change.brief()));
                        continue;
                    }
                    currentId = rec.playingId;
                    switched++;
                    Log.record("芝麻粒乐游记: 已切换城市记录 → " + rec.label() + "(待刷 " + remain + " 次)");
                    TimeUtil.sleep(SWITCH_INTERVAL_MS);
                }
                DrainResult drain = drain(rec, remain, unit);
                totalForward += drain.done;
                if (drain.stopByPoints) {
                    Log.record("芝麻粒乐游记: 活动积分耗尽, 本轮结束");
                    break;
                }
                if (drain.hardFail) {
                    if (++consecutiveFail >= 2) {
                        Log.record("芝麻粒乐游记⏸️ 接口连续失败, 本轮提前结束");
                        break;
                    }
                } else {
                    consecutiveFail = 0;
                }
            }

            // 3) 刷完后切回用户原来的当前记录, 免得活动页停在最后一个被刷的城市
            if (autoSwitchCity.getValue() && !StringUtil.isEmpty(playingId) && !playingId.equals(currentId)) {
                MtopSender.Result back = SesameDogRpcCall.changeRecord(playingId);
                debug("restore:" + playingId, describeRaw(back));
                if (back != null && back.ok) {
                    Log.record("芝麻粒乐游记: 已切回原当前记录 " + playingId);
                }
            }

            // 4) 汇总
            if (totalForward == 0 && switched == 0) {
                Log.record("芝麻粒乐游记: 所有城市记录均已达上限(或积分不足), 无需要前进的城市");
            } else {
                Log.record("芝麻粒乐游记: 本轮完成 | 切换城市 " + switched + " 个 | 前进 " + totalForward
                        + " 次 | 消耗活动积分约 " + totalForward * unit);
                Log.record("芝麻粒乐游记: 记录情况 " + remainText(records, ceiling));
            }
            flushDebug(totalForward, switched);
        } catch (Throwable t) {
            Log.err(TAG, "run err:", t);
            debug("exception", String.valueOf(t));
            flushDebug(-1, -1);
        }
    }

    // ═══════════════════════════ 前进 ═══════════════════════════

    /** 把一条游玩记录刷到服务端上限(或安全上限)。 */
    private DrainResult drain(Record rec, int remain, int unit) {
        DrainResult out = new DrainResult();
        Set<String> handledTasks = new HashSet<>();
        for (int i = 0; i < remain; i++) {
            MtopSender.Result r = SesameDogRpcCall.forward(rec.playingId);
            if (r == null) {
                out.hardFail = true;
                Log.record("芝麻粒乐游记⚠️ " + rec.label() + " 前进失败: 无响应(授权 token 不可用)");
                break;
            }
            if (r.ok) {
                out.done++;
                rec.drained++;
                JSONObject forwardBody = r.body();
                handleForwardPopups(forwardBody, handledTasks, out);
                String state = progressOf(forwardBody);
                if (!StringUtil.isEmpty(state)) {
                    out.lastState = state;
                }
                debug("forward:" + rec.playingId, describeRaw(r));
            } else if (r.isDailyLimit()) {
                out.reachedLimit = true;
                rec.full = true;
                Log.record("芝麻粒乐游记: " + rec.label() + " 已刷到今日上限(本次前进 " + out.done + " 次)");
                debug("forward:limit:" + rec.playingId, describeRaw(r));
                break;
            } else if (r.isPointsNotEnough()) {
                out.stopByPoints = true;
                Log.record("芝麻粒乐游记: " + rec.label() + " 前进被拒(活动积分不足): " + r.brief());
                debug("forward:points:" + rec.playingId, describeRaw(r));
                break;
            } else {
                out.hardFail = true;
                warn("forward", r);
                Log.record("芝麻粒乐游记⚠️ " + rec.label() + " 前进失败: " + r.brief() + " | " + r.note);
                debug("forward:fail:" + rec.playingId, describeRaw(r));
                break;
            }
            if (i + 1 < remain) {
                TimeUtil.sleep(randomDelay());
            }
        }
        if (out.done > 0) {
            Log.record("芝麻粒乐游记: " + rec.label() + " 前进 " + out.done + " 次(站点进度 +"
                    + out.done * 5 + ", 活动积分 -" + out.done * unit + ")"
                    + (out.tasksDone > 0 ? ", 自动完成任务 " + out.tasksDone + " 个" : "")
                    + (StringUtil.isEmpty(out.lastState) ? "" : " | " + out.lastState));
        }
        if (!out.reachedLimit && !out.stopByPoints && !out.hardFail && out.done >= remain && remain > 0) {
            Log.record("芝麻粒乐游记⚠️ " + rec.label() + " 已达本地保护上限(" + remain
                    + " 次)但服务端未报上限; 该记录真实上限更大, 需要继续请调大「单城市前进次数上限」");
        }
        return out;
    }

    /**
     * 处理 forward 返回里的任务弹窗/关卡事件。
     *
     * <p>真机现场: 走到「通行证」节点时 forward 仍返回成功, 但同时带出
     * {@code showTaskPopup=true + taskPopupInfo(taskType=BROWSE_PAGE)}。
     * 这里仅自动处理已验证支持的浏览/点击任务, 完成后继续下一次前进。
     */
    private void handleForwardPopups(JSONObject body, Set<String> handled, DrainResult out) {
        if (body == null || !autoDoTask.getValue()) {
            return;
        }
        JSONObject event = body.optJSONObject("eventInfo");
        String eventId = event == null ? "" : event.optString("eventId");
        if (!StringUtil.isEmpty(eventId)) {
            // 卡片/关卡事件由活动页自行结算, 不走任务中心的 preDone/done, 这里只记录
            Log.record("芝麻粒乐游记: 关卡事件 " + eventId + " " + event.optString("eventType"));
        }
        JSONObject popup = body.optJSONObject("taskPopupInfo");
        if (popup == null) {
            return;
        }
        String taskId = popup.optString("taskId");
        if (StringUtil.isEmpty(taskId) || !handled.add("task:" + taskId)) {
            return;
        }
        String type = popup.optString("taskType");
        String title = popup.optString("taskTitle");
        if (!"BROWSE_PAGE".equals(type) && !"LINK_CLICK".equals(type)) {
            Log.record("芝麻粒乐游记: 跳过不支持自动处理的任务弹窗 " + title
                    + "(" + type + ", 任务 " + taskId + ")");
            return;
        }
        long waitMs = waitMsOf(title, type);
        Log.record("芝麻粒乐游记: 发现任务弹窗: " + title + "(" + type + ", 任务 " + taskId
                + "), 自动完成并继续前进");
        MtopSender.Result pre = SesameDogRpcCall.preDoneTask(taskId);
        debug("preDone:" + taskId, describeRaw(pre));
        if (pre == null || !pre.ok) {
            Log.record("芝麻粒乐游记: 任务开始上报失败(" + title + "): "
                    + (pre == null ? "无响应" : pre.brief() + " | " + pre.note) + ", 跳过完成上报");
            return;
        }
        // 与上游 completeTask 一样限制单次停留上限, 避免异常标题造成长时间阻塞
        TimeUtil.sleep(Math.max(0L, Math.min(waitMs, 20000L)));
        MtopSender.Result done = SesameDogRpcCall.doneTask(taskId);
        debug("done:" + taskId, describeRaw(done));
        if (done != null && done.ok) {
            out.tasksDone++;
            Log.record("芝麻粒乐游记: 任务已完成: " + title + "(" + taskId + ")");
        } else {
            Log.record("芝麻粒乐游记: 任务未完成: " + title + "(" + taskId + "): "
                    + (done == null ? "无响应" : done.brief() + " | " + done.note));
        }
    }

    /** 从「浏览商品5秒」这类标题里取停留时长; 解析不到按 5 秒处理。 */
    private static long waitMsOf(String title, String type) {
        int seconds = 5;
        if (!StringUtil.isEmpty(title)) {
            StringBuilder digits = new StringBuilder();
            for (int i = 0; i < title.length(); i++) {
                char c = title.charAt(i);
                if (c >= '0' && c <= '9') {
                    digits.append(c);
                } else if (digits.length() > 0) {
                    break;
                }
            }
            if (digits.length() > 0) {
                try {
                    seconds = Integer.parseInt(digits.toString());
                } catch (Throwable ignored) {
                }
            }
        }
        if (seconds <= 0) {
            seconds = 5;
        }
        // 服务端按 preDone/done 的时间差判定, 多留 0.8s 避免临界失败
        return seconds * 1000L + 800L;
    }

    private List<Record> listRecords() {
        List<Record> list = new ArrayList<>();
        MtopSender.Result r = SesameDogRpcCall.listRecords();
        debug("listRecords", describeRaw(r));
        if (r == null || !r.ok) {
            warn("listRecords", r);
            Log.record("芝麻粒乐游记⚠️ 参与记录拉取失败: " + (r == null ? "无响应" : r.brief()));
            return list;
        }
        JSONObject body = r.body();
        JSONArray array = body == null ? null : body.optJSONArray("result");
        if (array == null) {
            return list;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) {
                continue;
            }
            String id = o.optString("playingId");
            if (StringUtil.isEmpty(id)) {
                continue;
            }
            JSONObject extend = o.optJSONObject("extend");
            String today = today();
            int count = 0;
            String lastDate = "";
            if (extend != null) {
                count = StringUtil.parseIntOrDefault(extend.optString("todayForwardCount"), 0);
                lastDate = extend.optString("lastPlayingForwardDate");
            }
            if (!today.equals(lastDate)) {
                // 昨天及更早的次数不算今天
                count = 0;
            }
            list.add(new Record(id, o.optString("cityName"), o.optString("currentSiteName"), count, lastDate));
        }
        return list;
    }

    // ═══════════════════════════ 展示/工具 ═══════════════════════════

    private void logRecords(List<Record> records, int ceiling) {
        Log.record("芝麻粒乐游记: 参与记录 " + records.size() + " 条 | " + remainText(records, ceiling));
        for (Record rec : records) {
            Log.debug("[" + TAG + "] record " + rec.playingId + " " + rec.cityName + "/" + rec.siteName
                    + " today=" + rec.todayCount + " last=" + rec.lastDate + " remain=" + rec.remain(ceiling));
        }
    }

    private static String remainText(List<Record> records, int ceiling) {
        StringBuilder sb = new StringBuilder();
        for (Record rec : records) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(rec.label()).append("(剩").append(rec.remainAfterRound(ceiling)).append(")");
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    private static String progressOf(JSONObject body) {
        if (body == null) {
            return "";
        }
        JSONObject p = body.optJSONObject("playingIndexResult");
        if (p != null) {
            body = p;
        }
        StringBuilder sb = new StringBuilder();
        String nodeState = body.optString("nodeState");
        if (!StringUtil.isEmpty(nodeState)) {
            sb.append("状态=").append(nodeState);
        }
        String progress = body.optString("currentSiteProgress");
        if (!StringUtil.isEmpty(progress)) {
            append(sb, "站点进度=" + progress);
        }
        String siteId = body.optString("currentSiteId");
        if (!StringUtil.isEmpty(siteId)) {
            append(sb, "站点=" + siteId);
        }
        String siteName = body.optString("currentSiteName");
        if (!StringUtil.isEmpty(siteName)) {
            append(sb, "站点名=" + siteName);
        }
        String forwardNode = body.optString("forwardNode");
        if (!StringUtil.isEmpty(forwardNode)) {
            append(sb, "节点=" + forwardNode);
        }
        return sb.toString();
    }

    private static void append(StringBuilder sb, String text) {
        if (sb.length() > 0) {
            sb.append(" ");
        }
        sb.append(text);
    }

    /** 活动积分: data.userPointsInfo.points(字符串)。 */
    private static int pointsOf(JSONObject indexBody) {
        if (indexBody == null) {
            return -1;
        }
        JSONObject info = indexBody.optJSONObject("userPointsInfo");
        if (info == null) {
            return -1;
        }
        return StringUtil.parseIntOrDefault(info.optString("points"), -1);
    }

    /** 单次前进消耗的活动积分: data.userPointsInfo.singleConsumePoints, 缺省 5。 */
    private static int singleConsumeOf(JSONObject indexBody) {
        if (indexBody == null) {
            return 5;
        }
        JSONObject info = indexBody.optJSONObject("userPointsInfo");
        if (info == null) {
            return 5;
        }
        int unit = StringUtil.parseIntOrDefault(info.optString("singleConsumePoints"), 5);
        return unit <= 0 ? 5 : unit;
    }

    private static int indexOf(List<Record> records, String playingId) {
        if (StringUtil.isEmpty(playingId)) {
            return -1;
        }
        for (int i = 0; i < records.size(); i++) {
            if (playingId.equals(records.get(i).playingId)) {
                return i;
            }
        }
        return -1;
    }

    /** 以当前记录为起点做环形排序, 保证先刷当前城市再依次切换。 */
    private static List<Record> rotateFrom(List<Record> records, int index) {
        List<Record> out = new ArrayList<>();
        if (records.isEmpty()) {
            return out;
        }
        int start = index >= 0 ? index : 0;
        for (int i = 0; i < records.size(); i++) {
            out.add(records.get((start + i) % records.size()));
        }
        if (out.size() > MAX_RECORDS_PER_ROUND) {
            return new ArrayList<>(out.subList(0, MAX_RECORDS_PER_ROUND));
        }
        return out;
    }

    private static long randomDelay() {
        long span = FORWARD_INTERVAL_MAX_MS - FORWARD_INTERVAL_MIN_MS;
        return FORWARD_INTERVAL_MIN_MS + (long) (Math.random() * span);
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }


    // ═══════════════════════════ 排障转储 ═══════════════════════════

    private void debug(String label, String text) {
        if (debugDump == null) {
            debugDump = new StringBuilder();
        }
        if (debugDump.length() >= MAX_DEBUG_CHARS) {
            return;
        }
        debugDump.append("\n[").append(label).append("] ").append(truncate(text, 900));
    }

    private void warn(String where, MtopSender.Result r) {
        debugWarnCount++;
        debug("warn:" + where, describeRaw(r));
    }

    private static String describeRaw(MtopSender.Result r) {
        if (r == null) {
            return "null";
        }
        return "ok=" + r.ok + " ret=" + r.retText + " code=" + r.retCode
                + " reason=" + r.failReason + " note=" + r.note
                + " data=" + truncate(String.valueOf(r.data), 700);
    }

    /**
     * 把本轮请求参数/响应/反射落点转储到文件, 便于真机定位(尤其是 wua/asac 是否被宿主自动注入)。
     * 有异常时才在模块日志里提示文件位置, 正常轮次静默落盘。
     */
    private void flushDebug(int totalForward, int switched) {
        if (debugDump == null || debugDump.length() == 0) {
            return;
        }
        try {
            File dir = logDir();
            if (dir == null) {
                return;
            }
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            File file = new File(dir, "sesame_dog_debug.log");
            StringBuilder sb = new StringBuilder();
            sb.append("\n===== ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                    .append(" 芝麻粒乐游记 | 前进=").append(totalForward).append(" 切换=").append(switched)
                    .append(" 开关[autoSwitchCity=").append(autoSwitchCity.getValue())
                    .append(", cap=").append(maxForwardPerCity.getValue()).append("] =====");
            sb.append(debugDump);
            FileOutputStream fos = new FileOutputStream(file, true);
            try {
                OutputStreamWriter writer = new OutputStreamWriter(fos, "UTF-8");
                writer.write(sb.toString());
                writer.flush();
            } finally {
                fos.close();
            }
            if (debugWarnCount > 0) {
                Log.record("芝麻粒乐游记: 本轮有 " + debugWarnCount + " 处异常, 排障转储 → " + file.getAbsolutePath());
            }
        } catch (Throwable t) {
            Log.err(TAG, "flushDebug err:", t);
        }
    }

    /** 优先写到模块日志目录, 拿不到时退化到应用私有目录。 */
    private static File logDir() {
        try {
            File dir = FileUtil.LOG_DIRECTORY_FILE;
            if (dir != null) {
                return dir;
            }
        } catch (Throwable ignore) {
        }
        Context ctx = ApplicationHook.getContext();
        if (ctx == null) {
            return null;
        }
        File dir = ctx.getExternalFilesDir(null);
        if (dir == null) {
            dir = ctx.getFilesDir();
        }
        return dir;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "..." : text;
    }

    // ═══════════════════════════ 内部数据结构 ═══════════════════════════

    /** 一条「我参与过」的城市游玩记录。 */
    private static final class Record {

        final String playingId;
        final String cityName;
        final String siteName;
        final int todayCount;
        final String lastDate;
        /** 本轮已经前进的次数(用于汇总展示) */
        int drained;
        /** 本轮已收到服务端上限, 该记录今日不用再刷 */
        boolean full;

        Record(String playingId, String cityName, String siteName, int todayCount, String lastDate) {
            this.playingId = playingId;
            this.cityName = StringUtil.isEmpty(cityName) ? "?" : cityName;
            this.siteName = StringUtil.isEmpty(siteName) ? "?" : siteName;
            this.todayCount = todayCount;
            this.lastDate = lastDate == null ? "" : lastDate;
        }

        int remain(int ceiling) {
            int used = Math.max(0, todayCount);
            return Math.max(0, ceiling - used);
        }

        /** 本轮跑完后的剩余次数: 已收到服务端上限则为 0, 否则扣掉本轮已刷的次数。 */
        int remainAfterRound(int ceiling) {
            if (full) {
                return 0;
            }
            return Math.max(0, remain(ceiling) - drained);
        }

        String label() {
            return cityName + "·" + siteName + "(" + playingId + ")";
        }
    }

    /** 单条记录的前进结果。 */
    private static final class DrainResult {

        int done;
        int tasksDone;
        boolean reachedLimit;
        boolean stopByPoints;
        boolean hardFail;
        String lastState = "";
    }
}
