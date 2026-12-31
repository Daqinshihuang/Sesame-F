/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Xu (Sure-Xu)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.sesameSports;

import android.content.Context;
import android.content.Intent;

import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.hook.MtopSender;
import io.github.daqinshihuang.sesame.hook.SesameDogAuth;
import io.github.daqinshihuang.sesame.hook.WebViewBridge;
import io.github.daqinshihuang.sesame.model.base.TaskCommon;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.StringUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 体育乐游记(alisports「dog」活动)自动任务。
 *
 * <p>与上一轮芝麻粒乐游记(芝麻狗)的关键差异:
 * <ol>
 *   <li>接口前缀从 {@code mtop.alisports.play.sesamedog.*} 换成 {@code mtop.alisports.play.dog.common.*};</li>
 *   <li>前进消耗的是**体力**(抓包: singleConsumePoints=2000, 每次前进 forwardPoints=2000),
 *       体力由活动任务中心的任务发放(benefitHSFAddress=1.0.0-DOG_POINT);</li>
 *   <li>因此本任务按用户要求先「领体力」再跑: 跑前调 {@code dog.common.refreshPoints} 做一次
 *       刷新/结算(抓包里活动页点体力条就是这个接口), 再自动完成支持的任务并领取任务中心体力;</li>
 *   <li>新增前置判断 {@code dog.common.obtainPlayState}, 只有 PLAYING 才前进。</li>
 * </ol>
 *
 * <p>线程约定: 由 ModelTask 的任务线程调用, 内部全是阻塞式 MTOP 调用。
 */
public class SesameSports extends ModelTask {

    private static final String TAG = SesameSports.class.getSimpleName();

    private static final String FLAG_DEBUG_FILE = "sesame_sports_debug.log";
    /** 单轮前进次数的默认保护上限(每 1.2~2.6s 一次请求, 200 次约 6~8 分钟)。 */
    private static final int DEFAULT_FORWARD_LIMIT = 200;
    /** 保护上限的硬顶, 避免误填导致长时间连续请求 */
    private static final int HARD_FORWARD_LIMIT = 2000;
    private static final int MAX_RECORDS_PER_ROUND = 20;
    private static final int MAX_DEBUG_CHARS = 20000;
    /** 每前进 N 次拉一次 index, 校准体力余额并判断该城市是否走完(省请求) */
    private static final int CALIBRATE_EVERY = 5;
    private static final long SWITCH_INTERVAL_MS = 800L;
    /** 前进之间的随机间隔, 放慢避免风控 */
    private static final long FORWARD_INTERVAL_MIN_MS = 1200L;
    private static final long FORWARD_INTERVAL_MAX_MS = 2600L;
    /** 体育乐游记活动页(跳转类任务跑完回到这里) */
    private static final String ACTIVITY_PAGE_URL =
            "alipays://platformapi/startapp?appId=2018073060792690";
    /**
     * 跳转类 / 页面内点击类任务每件每天最多打开几次页面。
     * <p>任务一直不计完成时（服务端延迟记账或活动已下线），原来每轮都会重新拉起任务页与活动页，
     * 用户体感就是「一直弹页」。3 次足够覆盖正常延迟，又不会整天反复打断。
     */
    private static final int MAX_JUMP_ATTEMPTS_PER_TASK_DAY = 3;
    private static final String JUMP_ATTEMPT_FLAG_PREFIX = "sports::jump::";
    private static final String H5_ATTEMPT_FLAG_PREFIX = "sports::h5::";

    /**
     * 体力获取总开关: 跑前 {@code refreshPoints} 刷新结算 + 任务中心里已完成任务的一键领取。
     * <p>原来拆成「跑前先领体力」「自动领取任务奖励」两个开关，实际是同一个目的（把体力拿到手），
     * 关掉任意一个都跑不动，故合并为一个。
     */
    private BooleanModelField autoGainPoints;
    /**
     * 自动完成任务: 纯接口类(BROWSE_PAGE/LINK_CLICK)走 preDone，外部页类(BROWSE_EXTERNAL_PAGE)
     * 走「真 Nebula 容器 + 窗口隐形」（服务端只认 H5 自己发起的打开，后台不可见 WebView 不计数），
     * 顺带做天天开蚌/天天挖矿/刮刮乐这类纯接口小玩法。全程不切前台。
     */
    private BooleanModelField autoDoTasks;
    /** 单轮最多自动完成几个任务, 避免一次跑太久 */
    private IntegerModelField maxTaskPerRun;
    /** 体力还有时自动切换到其他城市记录继续跑 */
    private BooleanModelField autoSwitchRecord;
    /** 单轮前进次数上限保护 */
    private IntegerModelField maxForwardPerRun;

    private StringBuilder debugDump;
    private int debugWarnCount;

    @Override
    public ModelGroup getGroup() {
        // 放在「运动」组: 体育乐游记和运动/步数强相关, 用户按"体育"去找时也在这一栏,
        // 免得混在「其他」的二十多个卡片里翻不到。
        return ModelGroup.SPORTS;
    }

    @Override
    public String getName() {
        return "体育乐游记";
    }

    public SesameSports() {
        autoGainPoints = new BooleanModelField("autoGainPoints", "自动领体力(跑前结算+任务奖励)", true);
        autoDoTasks = new BooleanModelField("autoDoTasks", "自动完成任务(后台静默, 不切前台)", true);
        autoSwitchRecord = new BooleanModelField("autoSwitchRecord", "体力富余时自动换城市继续跑", true);
        maxTaskPerRun = new IntegerModelField("maxTaskPerRun", "保护 | 单轮最多完成任务数", 30, 1, 40);
        maxForwardPerRun = new IntegerModelField("maxForwardPerRun", "保护 | 单轮前进次数上限",
                DEFAULT_FORWARD_LIMIT, 1, HARD_FORWARD_LIMIT);
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(autoGainPoints);
        modelFields.addField(autoDoTasks);
        modelFields.addField(autoSwitchRecord);
        modelFields.addField(maxTaskPerRun);
        modelFields.addField(maxForwardPerRun);
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.other("任务暂停⏸️体育乐游记:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    /** 步骤守卫：闸门熔断后跳过剩余步骤并记录阶段，返回是否已停。 */
    private static boolean checkStopped(String stage) {
        if (!SesameSportsRequestGate.isStopped()) {
            return false;
        }
        Log.record("体育乐游记⏹️[" + stage + "]请求已熔断提前结束：" + SesameSportsRequestGate.stopDetail());
        return true;
    }

    @Override
    public void run() {
        try {
            // 每轮重置请求闸门（节拍/同 key 计数/熔断）并对齐当日预算
            SesameSportsRequestGate.beginRound();
            // 任务对象跨轮复用, 排障缓冲区必须每轮重置, 否则第二轮起会被 MAX_DEBUG_CHARS 掐掉
            debugDump = null;
            debugWarnCount = 0;
            Log.record("体育乐游记: 开始 | " + MtopSender.stateText() + " " + SesameDogAuth.stateText());
            debug("base", MtopSender.stateText() + " " + SesameDogAuth.stateText());

            // 基座未就绪短路: 实例未捕获且 MtopService 不可用时, 首个 MTOP 请求只会挂死线程
            // (3.9.0 卡死闪退的触发点), 直接跳过本轮, 等基座恢复后自动继续
            if (!MtopSender.readyForSend()) {
                Log.error("体育乐游记⏸️ MTOP基座未就绪(实例未捕获且MtopService不可用), 本轮跳过#防止请求挂死");
                Log.record("体育乐游记⏸️ MTOP基座未就绪, 本轮跳过(下一轮自动恢复)");
                flushDebug(0, 0, -1);
                return;
            }

            // 0) 路由探测: 活动改版/下线就别跑了
            MtopSender.Result pageroute = SesameSportsRpcCall.pageroute();
            debug("pageroute", describeRaw(pageroute));
            if (pageroute == null) {
                Log.record("体育乐游记⏸️ 活动探测失败: 无可用的授权 token");
                flushDebug(0, 0, -1);
                return;
            }
            if (!pageroute.ok) {
                warn("pageroute", pageroute);
                Log.record("体育乐游记⏸️ 活动探测失败: " + pageroute.brief() + " | " + pageroute.note);
                flushDebug(0, 0, -1);
                return;
            }
            JSONObject routeBody = pageroute.body();
            String route = routeBody == null ? "" : routeBody.optString("routeRedirectType");
            if (!StringUtil.isEmpty(route) && !"DOG_HOME".equals(route) && !"APPLET_HOME".equals(route)) {
                Log.record("体育乐游记⏸️ 活动路由=" + route + "(非 DOG_HOME/APPLET_HOME), 本次不执行");
                flushDebug(0, 0, -1);
                return;
            }

            // 1) 活动状态: 体育乐游记特有前置, 非 PLAYING 不前进
            MtopSender.Result stateResult = SesameSportsRpcCall.playState();
            debug("playState", describeRaw(stateResult));
            String playState = playStateOf(stateResult);
            if (StringUtil.isEmpty(playState)) {
                warn("playState", stateResult);
                Log.record("体育乐游记⏸️ 活动状态读取失败: "
                        + (stateResult == null ? "无响应" : stateResult.brief() + " | " + stateResult.note));
                flushDebug(0, 0, -1);
                return;
            }
            if (!"PLAYING".equals(playState)) {
                if ("INITIALIZE".equals(playState)) {
                    Log.record("体育乐游记: 活动状态=" + playState + "，该账号还没有开始玩，"
                            + "请先在支付宝打开体育乐游记玩一次(走到第一站)再执行本任务");
                } else {
                    Log.record("体育乐游记⏸️ 活动状态=" + playState + "(非 PLAYING), 本次不前进");
                }
                flushDebug(0, 0, -1);
                return;
            }

            // 2) 首页: 当前城市/记录/节点状态/体力
            MtopSender.Result index = SesameSportsRpcCall.index();
            debug("index", describeRaw(index));
            if (index == null) {
                Log.record("体育乐游记⏸️ 未取到 alisports 授权 token, 本轮无法前进");
                flushDebug(0, 0, -1);
                return;
            }
            if (!index.ok) {
                warn("index", index);
                Log.record("体育乐游记⏸️ 首页返回失败: " + index.brief() + " | " + index.note);
                flushDebug(0, 0, -1);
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
            double currentProgress = playing == null ? -1 : playing.optDouble("progress", -1);
            int points = pointsOf(indexBody);
            int unit = singleConsumeOf(indexBody);
            int pointsBefore = points;
            Log.record("体育乐游记: 当前城市=" + (StringUtil.isEmpty(cityName) ? "?" : cityName)
                    + " 记录=" + playingId + " 状态=" + nodeState
                    + " 体力=" + (points < 0 ? "?" : String.valueOf(points))
                    + " 单次消耗=" + unit
                    + (currentProgress < 0 ? "" : " 城市进度=" + percent(currentProgress)));
            if (!"PLAYING".equals(nodeState)) {
                if ("INITIALIZE".equals(nodeState)) {
                    Log.record("体育乐游记: 当前节点状态=" + nodeState + "，该账号还没有开始玩，"
                            + "请先在支付宝打开体育乐游记玩一次(走到第一站)再执行本任务");
                } else {
                    Log.record("体育乐游记⏸️ 当前节点状态=" + nodeState + ", 本次不前进");
                }
                flushDebug(0, 0, points);
                return;
            }

            // 2.5) 天天开蚌 / 天天挖矿: 纯服务端接口玩法, 请求体只有 chn / 空对象, 不依赖页面曝光,
            //      每天各做一次即可, 不影响前台。
            if (autoDoTasks.getValue() && !checkStopped("天天开蚌/挖矿/刮刮乐")) {
                playClam();
                if (!checkStopped("天天挖矿")) {
                    playMining();
                }
                if (!checkStopped("刮刮乐")) {
                    probeScratch();
                }
            }

            // 3) 先领体力: 刷新结算 + 任务中心盘点(可选领取)
            if (autoGainPoints.getValue() && !checkStopped("跑前补给体力")) {
                int supplied = supplyPoints(points, unit);
                if (supplied >= 0) {
                    points = supplied;
                }
            }
            if (points >= 0 && points < unit) {
                Log.record("体育乐游记⏸️ 体力不足(" + points + " < " + unit + "), 请先在活动页完成任务并在"
                        + "任务中心领取体力, 领取后重跑本任务");
                flushDebug(0, 0, points);
                return;
            }

            // 4) 参与记录: 一个记录=一个城市
            if (checkStopped("游玩记录")) {
                flushDebug(0, 0, points);
                return;
            }
            List<Record> records = listRecords(playingId, cityName);
            if (records.isEmpty()) {
                Log.record("体育乐游记⏸️ 没有可用的游玩记录");
                flushDebug(0, 0, points);
                return;
            }
            logRecords(records);

            int ceiling = maxForwardPerRun.getValue();
            int currentIndex = indexOf(records, playingId);
            List<Record> order;
            if (autoSwitchRecord.getValue()) {
                order = rotateFrom(records, currentIndex);
            } else {
                order = new ArrayList<>();
                if (currentIndex >= 0) {
                    order.add(records.get(currentIndex));
                } else {
                    order.add(records.get(0));
                }
                Log.record("体育乐游记: 自动换城市已关闭, 只跑当前城市记录");
            }

            String currentId = playingId;
            int totalForward = 0;
            int switched = 0;
            int consecutiveFail = 0;
            for (Record rec : order) {
                if (SesameSportsRequestGate.isStopped()) {
                    break;
                }
                if (totalForward >= ceiling) {
                    Log.record("体育乐游记: 已达单轮前进保护上限(" + ceiling + " 次), 本轮结束");
                    break;
                }
                if (rec.finished) {
                    Log.record("体育乐游记: 跳过 " + rec.label() + "(该城市已走完)");
                    continue;
                }
                if (!rec.playingId.equals(currentId)) {
                    MtopSender.Result change = SesameSportsRpcCall.changeRecord(rec.playingId);
                    debug("change:" + rec.playingId, describeRaw(change));
                    if (change == null || !change.ok) {
                        warn("change", change);
                        Log.record("体育乐游记⚠️ 切换到 " + rec.label() + " 失败: "
                                + (change == null ? "无响应" : change.brief()));
                        continue;
                    }
                    currentId = rec.playingId;
                    switched++;
                    Log.record("体育乐游记: 已切换城市 → " + rec.label());
                    SesameSportsRequestGate.pause(SWITCH_INTERVAL_MS);
                }
                DrainResult dr = drain(rec, ceiling - totalForward, unit, points);
                points = dr.balance;
                totalForward += dr.done;
                if (dr.stopByPoints) {
                    Log.record("体育乐游记: 体力耗尽, 本轮结束");
                    break;
                }
                if (dr.hardFail) {
                    if (++consecutiveFail >= 2) {
                        Log.record("体育乐游记⏸️ 接口连续失败, 本轮提前结束");
                        break;
                    }
                } else {
                    consecutiveFail = 0;
                }
            }

            // 5) 跑完切回用户原来的当前城市, 免得活动页停在最后一个被刷的城市
            if (autoSwitchRecord.getValue() && !StringUtil.isEmpty(playingId) && !playingId.equals(currentId)
                    && !checkStopped("恢复原城市")) {
                MtopSender.Result back = SesameSportsRpcCall.changeRecord(playingId);
                debug("restore:" + playingId, describeRaw(back));
                if (back != null && back.ok) {
                    Log.record("体育乐游记: 已切回原当前城市记录 " + playingId);
                }
            }

            // 6) 汇总
            if (totalForward == 0 && switched == 0) {
                Log.record("体育乐游记: 没有可前进的城市记录(体力不足或城市均已走完)");
            } else {
                Log.record("体育乐游记: 本轮完成 | 切换城市 " + switched + " 个 | 前进 " + totalForward
                        + " 次 | 体力 " + (pointsBefore < 0 ? "?" : String.valueOf(pointsBefore))
                        + " → " + (points < 0 ? "?" : String.valueOf(points)));
                Log.record("体育乐游记: 记录情况 " + remainText(records));
            }
            flushDebug(totalForward, switched, points);
        } catch (Throwable t) {
            Log.err(TAG, "run err:", t);
            debug("exception", String.valueOf(t));
            flushDebug(-1, -1, -1);
        }
    }

    // ═══════════════════════════ 领体力 ═══════════════════════════

    /**
     * 跑前补给: ①调 refreshPoints 刷新/结算体力; ②任务中心先自动完成支持的浏览/点击任务,
     * 刷新后视开关领取奖励, 领完再结算一次。返回结算后的体力(取不到返回 -1)。
     */
    private int supplyPoints(int points, int unit) {
        Log.record("体育乐游记: 跑前补给体力(签到+刷新结算) | 当前体力=" + (points < 0 ? "?" : String.valueOf(points)));
        int result = -1;
        // ① 每日签到领体力: 2026-12-13 抓包实测, 活动页「签到领体力」= play.dog.common.sign,
        //    一次 +10000(次日还有前进加成)。一天只能一次, 已签过服务端会直接返回当前体力/忽略。
        MtopSender.Result s = SesameSportsRpcCall.sign();
        debug("sign", describeRaw(s));
        if (s == null) {
            Log.record("体育乐游记: 签到无响应(继续用现有体力)");
        } else if (!s.ok) {
            debug("sign:notok", s.brief() + " | " + s.note);
            Log.record("体育乐游记: 今日签到已完成或不可用(" + s.brief() + ")");
        } else {
            JSONObject sb = s.body();
            // 注意: sign 返回的 points 是「今日签到累计获得」(basePoints + 前进加成), 不是当前余额,
            // 拿它当余额会虚高(signStatus=SIGNED 时余额根本没变)。余额一律以 refreshPoints 为准。
            int base = sb == null ? -1 : StringUtil.parseIntOrDefault(sb.optString("basePoints"), -1);
            String signStatus = sb == null ? "" : sb.optString("signStatus");
            if (base >= 0) {
                Log.record("体育乐游记: 每日签到 " + ("SIGNED".equals(signStatus) ? "已签到" : "完成")
                        + " | 签到体力 +" + base + (base > 0 ? "(今日已签过则不重复加)" : ""));
            } else {
                Log.record("体育乐游记: 每日签到已处理");
            }
        }
        // ② 连签组件(每日领体力, 类似蚂蚁庄园领饲料): 一天一次, 连签 7 天档位递增。
        claimDailySignPit();
        MtopSender.Result r = SesameSportsRpcCall.refreshPoints();
        debug("refreshPoints", describeRaw(r));
        if (r == null) {
            Log.record("体育乐游记⚠️ 刷新体力无响应(授权 token 不可用)");
        } else if (!r.ok) {
            warn("refreshPoints", r);
            Log.record("体育乐游记⚠️ 刷新体力失败: " + r.brief() + " | " + r.note);
        } else {
            JSONObject body = r.body();
            int p = pointsOf(body);
            int u = body == null ? unit : StringUtil.parseIntOrDefault(body.optString("singleConsumePoints"), unit);
            if (p >= 0) {
                result = p;
            }
            Log.record("体育乐游记: 刷新结算后 体力=" + (p < 0 ? "?" : String.valueOf(p))
                    + " 单次消耗=" + u
                    + (points >= 0 && p >= 0 ? "(本次结算 " + (p - points) + ")" : ""));
        }
        int afterTask = supplyByTaskCenter(result >= 0 ? result : points);
        if (afterTask >= 0) {
            result = afterTask;
        }
        return result;
    }

    /**
     * 连签组件每日签到(2026-12-13 02:27 抓包实录)。
     *
     * <p>这是活动里独立于 {@code dog.common.sign} 的第二个签到: 「连签 7 天」组件, 每天奖励递增
     * (第 1 天 +300)。宿主步骤: 先 {@code messi.sign.getUserSignPits{activityId}} 拿 periodId 和
     * 今日签位状态, 再 {@code messi.sign.sign{activityId, periodId}} 落签。今天没签才签, 已签直接跳过。
     */
    private void claimDailySignPit() {
        final int activityId = StringUtil.parseIntOrDefault(SesameSportsRpcCall.SIGN_ACTIVITY_DOG, -1);
        if (activityId <= 0) {
            return;
        }
        MtopSender.Result r = SesameSportsRpcCall.signPits(SesameSportsRpcCall.SIGN_ACTIVITY_DOG);
        debug("signPits", describeRaw(r));
        if (r == null || !r.ok) {
            Log.record("体育乐游记: 连签状态读取失败(" + (r == null ? "无响应" : r.brief()) + "), 跳过");
            return;
        }
        JSONObject d = r.body();
        if (d == null) {
            return;
        }
        int periodId = d.optInt("periodId", -1);
        if (periodId <= 0) {
            Log.record("体育乐游记: 连签未取到 periodId, 跳过");
            return;
        }
        boolean todaySigned = false;
        String todayTitle = "";
        JSONArray pits = d.optJSONArray("signPits");
        if (pits != null) {
            for (int i = 0; i < pits.length(); i++) {
                JSONObject p = pits.optJSONObject(i);
                if (p != null && p.optBoolean("isTodayPit", false)) {
                    todaySigned = p.optBoolean("signed", false);
                    todayTitle = p.optString("title", "");
                    break;
                }
            }
        }
        if (todaySigned) {
            Log.record("体育乐游记: 连签今日已签 | " + d.optString("periodName", "")
                    + " 已签 " + d.optString("signCount", "?") + " 天");
            return;
        }
        MtopSender.Result s = SesameSportsRpcCall.doSign(activityId, periodId);
        debug("signDo", describeRaw(s));
        if (s != null && s.ok) {
            JSONObject sd = s.body();
            String got = "";
            if (sd != null) {
                JSONObject benefit = sd.optJSONObject("signBenefit");
                if (benefit != null) {
                    got = benefit.optString("title", "");
                }
            }
            Log.record("体育乐游记: 连签成功 " + (got.isEmpty() ? (todayTitle.isEmpty() ? "" : todayTitle) : got)
                    + " | " + d.optString("periodName", "") + " 第 " + (d.optInt("signCount", 0) + 1) + " 天");
        } else {
            Log.record("体育乐游记: 连签失败(" + (s == null ? "无响应" : s.brief() + " | " + s.note) + ")");
        }
    }

    /** 任务中心盘点 + 自动完成支持的任务 + 领取奖励; 返回领取后的体力, 取不到 -1。 */
    private int supplyByTaskCenter(int beforePoints) {
        MtopSender.Result r = SesameSportsRpcCall.taskModuleInfo();
        debug("taskModuleInfo", describeRaw(r));
        if (r == null || !r.ok) {
            warn("taskModuleInfo", r);
            Log.record("体育乐游记: 任务中心读取失败("
                    + (r == null ? "无响应" : r.brief() + " | " + r.note) + "), 跳过任务体力盘点");
            return -1;
        }
        List<SesameSportsRpcCall.TaskItem> tasks = SesameSportsRpcCall.parseTasks(r);
        if (tasks.isEmpty()) {
            Log.record("体育乐游记: 任务中心暂无任务");
            return -1;
        }
        logTaskInventory(r, tasks, "任务中心");
        // 行动前快照: 只用于跑完后核对「服务端到底认没认」, 不参与决策
        List<SesameSportsRpcCall.TaskItem> beforeTasks = new ArrayList<>(tasks);

        // 3.1) 未完成的任务, 两条路分开做:
        //   a) 纯接口类(BROWSE_PAGE/LINK_CLICK): preDone 即可, 不跳页;
        //   b) 外部页类(BROWSE_EXTERNAL_PAGE): 2026-12-13 01:46 实证 —— 用户点「去完成」后宿主只发
        //      preDone(带 extendParams: chn + dis-point), 然后真的把目标小程序打开让页面加载,
        //      服务端据此判完成; 纯接口补不上。所以要真打开 + 停够秒数 + 自动返回。
        int completedByApi = 0;
        int completedByJump = 0;
        if (autoDoTasks.getValue()) {
            completedByApi = completeBrowsableTasks(tasks);
        }
        // 外部页类任务统一走「真 Nebula 容器 + 窗口隐形」。
        // 2026-12-13 实测结论: 这是目前唯一能被服务端计数的打开方式, 同时因为窗口全屏透明 +
        // 不挡触摸, 用户看不到也不用切前台。旧的 startActivity 抢前台、后台不可见 WebView
        // 两条路都已证伪(后者 8 个版本 20+ 任务服务端计数 0), 相关开关已从配置页移除。
        if (autoDoTasks.getValue()) {
            completedByJump = completeExternalByCombo(tasks, maxTaskPerRun.getValue());
        }
        if (completedByApi + completedByJump > 0) {
            // 服务端落库有延迟: 刚做完立刻刷新经常还是"未完成", 导致当轮领不到体力。
            // 这里等一会儿再拉, 让完成状态先落库, 再进领奖流程。
            SesameSportsRequestGate.pause(15000L);
            MtopSender.Result refreshed = SesameSportsRpcCall.taskModuleInfo();
            debug("taskModuleInfo:afterDone", describeRaw(refreshed));
            if (refreshed != null && refreshed.ok) {
                r = refreshed;
                tasks = SesameSportsRpcCall.parseTasks(r);
                logTaskInventory(r, tasks, "完成任务后刷新");
                logServerVerdict(beforeTasks, tasks);
            }
        }

        List<SesameSportsRpcCall.TaskItem> claimable = new ArrayList<>();
        int pending = 0;
        int pendingPoints = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (task.claimable()) {
                pending++;
                pendingPoints += task.reward;
                claimable.add(task);
            }
        }
        if (claimable.isEmpty()) {
            return -1;
        }
        if (!autoGainPoints.getValue()) {
            Log.record("体育乐游记: 有 " + pending + " 个任务已完成但未领取(约" + pendingPoints
                    + "体力), 请在活动页/任务中心点「领取」, 领取后重跑本任务即可用掉这些体力");
            return -1;
        }
        int gotPoints = 0;
        int gotKabi = 0;
        int failed = 0;
        for (SesameSportsRpcCall.TaskItem task : claimable) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            MtopSender.Result claim = SesameSportsRpcCall.claimTaskReward(task.taskId);
            debug("claim:" + task.taskId, describeRaw(claim));
            if (claim != null && claim.ok) {
                int p = SesameSportsRpcCall.claimedPoints(claim);
                int k = SesameSportsRpcCall.claimedKabi(claim);
                if (p > 0) {
                    gotPoints += p;
                }
                if (k > 0) {
                    gotKabi += k;
                }
                Log.record("体育乐游记: 已领取任务奖励 " + (p >= 0 ? p + "体力" : "?")
                        + (k > 0 ? " + " + k + "卡币" : "") + "(" + task.title + ", 任务卡面额 "
                        + task.reward + "体力; 连续任务按档发放)");
                SesameSportsRequestGate.pause(1500L);
            } else if (SesameSportsRpcCall.isAlreadyClaimed(claim)) {
                Log.record("体育乐游记: 任务已领取过, 跳过(" + task.title + ")");
            } else {
                failed++;
                warn("claim", claim);
                Log.record("体育乐游记⚠️ 领取任务奖励失败(" + task.title + "): "
                        + (claim == null ? "无响应" : claim.brief() + " | " + claim.note));
            }
        }
        if (claimable.size() > 1) {
            Log.record("体育乐游记: 本轮领奖合计 " + gotPoints + "体力"
                    + (gotKabi > 0 ? " + " + gotKabi + "卡币" : "")
                    + (failed > 0 ? ", 失败 " + failed + " 个(详见模块日志)" : ""));
        }
        MtopSender.Result again = SesameSportsRpcCall.refreshPoints();
        debug("refreshPoints2", describeRaw(again));
        if (again != null && again.ok) {
            int p = pointsOf(again.body());
            if (p >= 0) {
                Log.record("体育乐游记: 领取后再结算 体力=" + p);
                return p;
            }
        }
        if (beforePoints >= 0 && gotPoints > 0) {
            int estimated = beforePoints + gotPoints;
            Log.record("体育乐游记: 领取后再结算接口未返回体力, 按 领前" + beforePoints + "+领取"
                    + gotPoints + " 估算为 " + estimated);
            return estimated;
        }
        return -1;
    }

    /**
     * 服务端裁决: 对比跑之前/跑之后的 finishCount, 只把服务端真的记了数的算完成。
     *
     * <p>为什么必须有这一步: 浏览类任务的 done 接口会返回 SUCCESS, 但外部跳转/后台访问这类
     * 「动作做了、服务端没认」的情况也常见, 日志里一味打「✅ 完成」会让人以为做了实际没做。
     * 这里如实区分「接口报告成功」和「服务端已计数」。
     */
    private void logServerVerdict(List<SesameSportsRpcCall.TaskItem> before,
                                  List<SesameSportsRpcCall.TaskItem> after) {
        if (before == null || after == null || before.isEmpty()) {
            return;
        }
        java.util.Map<String, SesameSportsRpcCall.TaskItem> now = new java.util.HashMap<>();
        for (SesameSportsRpcCall.TaskItem t : after) {
            now.put(t.taskId, t);
        }
        int counted = 0;
        StringBuilder list = new StringBuilder();
        for (SesameSportsRpcCall.TaskItem old : before) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (old.done() || old.claimed()) {
                continue;
            }
            SesameSportsRpcCall.TaskItem cur = now.get(old.taskId);
            if (cur == null) {
                continue;
            }
            boolean gained = cur.finishCount > old.finishCount || cur.done();
            if (gained) {
                counted++;
                if (list.length() < 300) {
                    list.append(list.length() > 0 ? "、" : "").append(old.title);
                }
            }
        }
        if (counted > 0) {
            Log.record("体育乐游记: 服务端已计数 " + counted + " 个任务(" + list + ")");
        } else {
            Log.record("体育乐游记: 本次没有任务被服务端计数(接口成功≠已计数, 任务中心仍全部未完成)");
        }
    }

    /** 打印任务中心盘点, 便于真机核对任务类型与待领取数量。 */
    private void logTaskInventory(MtopSender.Result r, List<SesameSportsRpcCall.TaskItem> tasks, String prefix) {
        int pending = 0;
        int pendingPoints = 0;
        int claimed = 0;
        int todo = 0;
        int todoPoints = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (task.claimed()) {
                claimed++;
            } else if (task.done()) {
                pending++;
                pendingPoints += task.reward;
            } else {
                todo++;
                todoPoints += task.reward;
            }
        }
        Log.record("体育乐游记: " + prefix + " " + tasks.size() + " 个任务(今日已完成 "
                + SesameSportsRpcCall.finishedToday(r) + " 个) | 已完成待领取 " + pending + " 个(约"
                + pendingPoints + "体力) | 已领取 " + claimed + " 个 | 未完成 " + todo + " 个(约"
                + todoPoints + "体力)");
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            Log.debug("[" + TAG + "] task " + task + " url=" + task.jumpUrl());
            Log.debug("[" + TAG + "] taskData " + task.taskId + " => " + truncate(task.rawData, 600));
            Log.debug("[" + TAG + "] taskRaw " + task.taskId + " => " + truncate(task.rawTask, 1200));
        }
    }

    /**
     * 自动完成浏览/点击/回首页类任务。
     *
     * <p>真机任务中心的任务类型: BROWSE_PAGE(浏览商品 5/15s)、BROWSE_EXTERNAL_PAGE(外部页面 3s)、
     * LINK_CLICK(点击 3s)、MINI_APP_INDEX_VISIT(从支付宝首页回来)。这些任务都是
     * 「preDone → 停留 → done」模型; 下单类和多日游玩类不碰。
     */
    /**
     * 自动完成外部页类任务(BROWSE_EXTERNAL_PAGE)。
     *
     * <p>2026-12-13 01:46 真机实证: 用户在任务面板点「去完成」时, 宿主只做两件事 ——
     * 发 {@code preDone}(带 extendParams: chn + dis-point), 然后真的把 notFinishLink 拉起让页面加载。
     * 之后服务端就认了(37227/38956 当场变已完成, 模块随后 grant 领奖成功)。宿主全程不调 done。
     *
     * <p>所以这里照抄宿主: preDone → 拉起链接 → 停够秒数 → 自动返回。
     * 注意会短暂切前台, 是这类任务唯一被服务端认可的方式。
     */
    private int completeExternalByCombo(List<SesameSportsRpcCall.TaskItem> tasks, int maxCount) {
        // 整个流程期间打开的所有 H5 容器都隐形(全屏透明 + 不挡触摸), 流程结束立即恢复,
        // 用户之后自己开页面不受影响。
        SesameSportsWindow.setRunning(true);
        try {
            return completeExternalByComboInner(tasks, maxCount);
        } finally {
            SesameSportsWindow.setRunning(false);
        }
    }

    private int completeExternalByComboInner(List<SesameSportsRpcCall.TaskItem> tasks, int maxCount) {
        int attempted = 0;
        int reported = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (attempted >= maxCount) {
                break;
            }
            if (!task.online || task.done() || task.claimed()) {
                continue;
            }
            if (!canJumpComplete(task)) {
                continue;
            }
            List<String> urls = jumpTargets(task);
            if (urls.isEmpty()) {
                continue;
            }
            attempted++;
            Log.record("体育乐游记🎯 打开任务页: " + task.title + "(任务 " + task.taskId + ")"
                    + (urls.size() > 1 ? " 共 " + urls.size() + " 个链接" : ""));
            MtopSender.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
            debug("preDone:jump:" + task.taskId, describeRaw(pre));
            if (pre == null || !pre.ok) {
                Log.record("体育乐游记⚠️ 任务开始上报失败(" + task.title + "), 跳过打开");
                continue;
            }
            // 关键第二步: 带 backwardTaskId 拉一次任务中心, 给服务端打上「正在做这条任务」的归因标记。
            // 抓包实录里宿主 preDone 之后紧跟着就发这一条, 少了它页面打开了也不算。
            MtopSender.Result mark = SesameSportsRpcCall.taskModuleInfoBackward(task.taskId);
            debug("backward:" + task.taskId, describeRaw(mark));
            // 关键第三步(2026-12-13 抓包实证): done 只对 BROWSE_PAGE 类型放行
            // (34080/37059 SUCCESS, 其余类型一律 NOT_SUPPORT_CURRENT_REQUEST)。
            // BROWSE_PAGE 不需要打开页面、不需要曝光埋点, 直接静默 done 就计数。
            // 之前按 jumpUrl 判断 browseRewards 是错的, 会漏掉 light.m.taobao.com 等同类任务。
            if ("BROWSE_PAGE".equals(task.type)) {
                int apiWait = (task.browseTime > 0 ? task.browseTime : 3) * 1000 + 600;
                SesameSportsRequestGate.pause(apiWait);
                MtopSender.Result done = SesameSportsRpcCall.doneTaskWithSpm(task.taskId);
                debug("done:" + task.taskId, describeRaw(done));
                if (done != null && done.ok) {
                    reported++;
                    Log.record("体育乐游记✅ 静默完成(未跳页): " + task.title + "(任务 " + task.taskId + ")");
                    SesameSportsRequestGate.pause(700L);
                    continue;
                }
                Log.record("体育乐游记: 静默完成未通过(" + (done == null ? "无响应" : done.brief())
                        + "), 回退打开页面: " + task.title);
            }
            // 「从支付宝首页回来」(MINI_APP_INDEX_VISIT): 有专门的静默接口,
            // 服务端直接据此计数, 不需要真做「活动页→首页→活动页」三段往返。
            if ("MINI_APP_INDEX_VISIT".equals(task.type)) {
                MtopSender.Result visit = SesameSportsRpcCall.miniAppIndexVisit();
                debug("visit:" + task.taskId, describeRaw(visit));
                if (visit != null && visit.ok) {
                    reported++;
                    Log.record("体育乐游记✅ 静默完成(首页返回): " + task.title + "(任务 " + task.taskId + ")");
                } else {
                    Log.record("体育乐游记⚠️ 首页返回静默失败: " + task.title);
                }
                SesameSportsRequestGate.pause(800L);
                continue;
            }
            // 点商品类(ITEM_CLICK_TASK): 靠 itemclick 逐件上报累计 hasClickItemNum,
            // 不需要真打开商品页。2026-12-14 抓包: goodsad.getAds(moduleId=505) 拿商品,
            // 再逐件 itemclick(strItemId), 直到 needClickItemNum 或商品耗尽。
            if ("ITEM_CLICK_TASK".equals(task.type)) {
                reported += completeItemClickTask(task);
                continue;
            }
            // 其余浏览/点击类任务(2026-12-13 用户指定): 放弃真实跳转,
            // 纯后台模拟「点击→等待→返回」的 mtop 时序, 不再启动任何页面。
            // preDone 和第一次 backward 已在上方发过, 这里等够 browseTime 后补一次 backward(返回),
            // 再拉任务中心确认服务端是否计数。
            int silentWait = (task.browseTime > 0 ? task.browseTime : 3) * 1000 + 2500;
            SesameSportsRequestGate.pause(silentWait);
            SesameSportsRpcCall.taskModuleInfoBackward(task.taskId);
            SesameSportsRequestGate.pause(900L);
            if (isTaskCounted(task.taskId)) {
                reported++;
                Log.record("体育乐游记✅ 静默完成(模拟点击等待返回): " + task.title + "(任务 " + task.taskId + ")");
            } else {
                Log.record("体育乐游记⚠️ 静默模拟未计数: " + task.title + "(任务 " + task.taskId + ")");
            }
        }
        if (attempted > 0) {
            Log.record("体育乐游记: 本轮打开任务页 " + attempted + " 个 | 成功打开 " + reported + " 个");
        }
        return reported;
    }

    /**
     * 点商品类任务(ITEM_CLICK_TASK)的静默完成: 拉购物车商品列表 → 逐件
     * report.click(埋点) + itemclick(任务上报), 服务端按 hasClickItemNum 累计。
     * 全程不打开任何页面。
     */
    private int completeItemClickTask(SesameSportsRpcCall.TaskItem task) {
        int need = 5;
        try {
            JSONObject data = StringUtil.isEmpty(task.rawData) ? null : new JSONObject(task.rawData);
            int n = data == null ? 0 : data.optInt("onceDoneTaskNeedClickItemNum", 0);
            if (n > 0) {
                need = n;
            }
        } catch (Throwable ignore) {
        }
        JSONObject body = SesameSportsRpcCall.goodsAdBody();
        JSONArray items = body == null ? null : body.optJSONArray("goodsAdItems");
        if (items == null || items.length() == 0) {
            Log.record("体育乐游记⚠️ 点商品拿不到商品列表: " + task.title + "(任务 " + task.taskId + ")");
            return 0;
        }
        String tabId = "";
        JSONObject tabList = body.optJSONObject("tabList");
        if (tabList != null) {
            tabId = tabList.optString("tabId", "");
        }
        // 抓包: 每次点击都是 report.click → itemclick 配对, 间隔约 2 秒。
        int clicked = 0;
        for (int i = 0; i < items.length() && clicked < need; i++) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            JSONObject item = items.optJSONObject(i);
            String itemId = item == null ? "" : item.optString("strItemId", "");
            if (StringUtil.isEmpty(itemId)) {
                continue;
            }
            MtopSender.Result rc = SesameSportsRpcCall.goodsAdReportClick(
                    task.taskId, item, "505", tabId, "a21i0.47045326", i + 3);
            debug("report.click:" + task.taskId, describeRaw(rc));
            MtopSender.Result r = SesameSportsRpcCall.itemClickTask(task.taskId, itemId, "CPS");
            debug("itemclick:" + task.taskId, describeRaw(r));
            if (r != null && r.ok) {
                clicked++;
                Log.record("体育乐游记🎯 点商品 " + clicked + "/" + need + ": " + task.title
                        + "(任务 " + task.taskId + ")");
                SesameSportsRequestGate.pause(2200L);
            } else {
                Log.record("体育乐游记⚠️ 点商品失败(" + (r == null ? "无响应" : r.brief())
                        + "): " + task.title);
            }
        }
        SesameSportsRequestGate.pause(900L);
        if (isTaskCounted(task.taskId)) {
            Log.record("体育乐游记✅ 静默完成(点商品): " + task.title + "(任务 " + task.taskId + ")");
            return 1;
        }
        Log.record("体育乐游记⚠️ 点商品未计数: " + task.title + "(任务 " + task.taskId
                + ", 点 " + clicked + "/" + need + ")");
        return 0;
    }

    /** 静默打开详情后, 重新拉任务中心看该任务 finishCount 是否已达标。 */
    private boolean isTaskCounted(String taskId) {
        MtopSender.Result r = SesameSportsRpcCall.taskModuleInfo();
        for (SesameSportsRpcCall.TaskItem t : SesameSportsRpcCall.parseTasks(r)) {
            if (taskId.equals(t.taskId)) {
                return t.done();
            }
        }
        return false;
    }

    /** 哪些任务必须真打开页面才会被服务端计数: 外部页 / 站内浏览页 / 点商品类 / 往返首页类。 */
    private boolean canJumpComplete(SesameSportsRpcCall.TaskItem task) {
        if (!task.online || task.done() || task.claimed()) {
            return false;
        }
        switch (task.type) {
            case "BROWSE_EXTERNAL_PAGE":
            case "BROWSE_PAGE":
            case "ITEM_CLICK_TASK":
            case "MINI_APP_INDEX_VISIT":
                return true;
            default:
                return false;
        }
    }

    /**
     * 这条任务要打开的链接。
     *
     * <p>点商品类(ITEM_CLICK_TASK)没有单一落地页, 要依次打开 taskData.cartClickShops 里的 5 个商品页,
     * 服务端按 hasClickItemNum 记进度; 其余类型直接用 notFinishLink。
     */
    private List<String> jumpTargets(SesameSportsRpcCall.TaskItem task) {
        List<String> out = new ArrayList<>();
        if ("ITEM_CLICK_TASK".equals(task.type)) {
            try {
                JSONObject data = StringUtil.isEmpty(task.rawData) ? null : new JSONObject(task.rawData);
                JSONArray shops = data == null ? null : data.optJSONArray("cartClickShops");
                if (shops != null) {
                    for (int i = 0; i < shops.length(); i++) {
                        if (SesameSportsRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject shop = shops.optJSONObject(i);
                        String u = shop == null ? "" : shop.optString("shopUrl", "");
                        if (!StringUtil.isEmpty(u)) {
                            out.add(u);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.err(TAG, "jumpTargets err", t);
            }
            return out;
        }
        String url = task.jumpUrl();
        if (!StringUtil.isEmpty(url)) {
            out.add(decorateTaskUrl(url, task));
        }
        return out;
    }

    /**
     * 给任务链接补齐归因参数。
     *
     * <p>2026-12-13 05:47 抓包对照(关键):
     * <ul>
     *   <li>能计数的 37059, 链接自带 {@code &asTaskId=37059&asTaskType=BROWSE_PAGE
     *       &spm=a21i0.28763914.tasklist.37059&chn=alipay.zfbsy.gg}, 页面发出 595 条
     *       {@code wgo.mmstat.com/alisports.game.browse-play} 曝光;</li>
     *   <li>不计数的 34080, 链接只有 {@code ?wh_ttid=phone&activityCode=...}, 上面四个参数全缺,
     *       页面发出的埋点里根本没有任务号, 服务端无从归因(该任务埋点抓到 0 条)。</li>
     * </ul>
     * 所以打开前按宿主同样的格式补上, 让页面自己把任务号带进埋点。
     */
    private String decorateTaskUrl(String url, SesameSportsRpcCall.TaskItem task) {
        if (StringUtil.isEmpty(url) || !url.startsWith("http")) {
            return url;
        }
        if (url.contains("asTaskId=")) {
            return url;
        }
        String sep = url.contains("?") ? "&" : "?";
        return url + sep
                + "asTaskId=" + task.taskId
                + "&asTaskType=" + task.type
                + "&spm=a21i0.28763914.tasklist." + task.taskId
                + "&chn=" + SesameSportsRpcCall.CHN;
    }

    /** 上报支持的 BROWSE_PAGE / LINK_CLICK 任务, 单任务失败不影响后续任务。 */
    private int completeBrowsableTasks(List<SesameSportsRpcCall.TaskItem> tasks) {
        int max = maxTaskPerRun.getValue();
        int attempted = 0;
        int reported = 0;
        int hardFailed = 0;
        int skipped = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (!task.autoCompletable()) {
                if (task.online && !task.done() && !task.claimed()) {
                    skipped++;
                }
                continue;
            }
            if (attempted >= max) {
                Log.record("体育乐游记: 已达单轮任务保护上限(" + max + " 个), 剩余任务下次继续");
                break;
            }
            attempted++;
            Log.record("体育乐游记🎯 上报任务: " + task.title + "(" + task.type + ", 浏览"
                    + (task.browseTime > 0 ? task.browseTime : 3) + "秒, 任务 " + task.taskId + ")");
            // 2026-12-13 01:26 抓包定论: 宿主点「去完成」时只发 preDone(带 extendParams: chn + dis-point),
            // **不发 done**; 之后靠 dis-point 埋点计时由服务端判定完成。done 无论哪个前缀都必失败, 属噪音, 去掉。
            MtopSender.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
            debug("preDone:" + task.taskId, describeRaw(pre));
            if (pre != null && pre.ok) {
                reported++;
                Log.record("体育乐游记: 已上报 " + task.title + "(" + task.taskId + "), 已开始计时");
            } else {
                hardFailed++;
                Log.record("体育乐游记: 任务开始上报失败(" + task.title + "): "
                        + (pre == null ? "无响应" : pre.brief() + " | " + pre.note) + ", 跳过本次计时");
                SesameSportsRequestGate.pause(700L);
                continue;
            }
            SesameSportsRequestGate.pause(task.browseWaitMs());
            SesameSportsRequestGate.pause(700L);
        }
        if (attempted > 0) {
            Log.record("体育乐游记: 本轮上报 " + attempted + " 个任务 | 开始计时 " + reported
                    + " 个" + (hardFailed > 0 ? " | 上报失败 " + hardFailed + " 个" : "")
                    + " | 服务端判定结果见下");
        }
        if (skipped > 0) {
            Log.record("体育乐游记: 跳过 " + skipped + " 个需真实下单/连续多日游玩的任务");
        }
        return reported;
    }

    // ═══════════════════════ 天天开蚌 / 天天挖矿 ═══════════════════════

    /**
     * 天天开蚌: signInfo 只是看今天还有没有蚌可开, 真正的动作是 sign(签到) + autoopen(开蚌)。
     *
     * <p>这两个接口 2026-12-13 抓包确认: 请求体只有 {@code {"chn":"alipay.zfbsy.gg"}},
     * 不带任何页面曝光参数, 纯服务端会话, 因此可以完全不碰前台。
     */
    private void playClam() {
        try {
            MtopSender.Result info = SesameSportsRpcCall.clamSignInfo();
            debug("clamSignInfo", describeRaw(info));
            MtopSender.Result sign = SesameSportsRpcCall.clamSign();
            debug("clamSign", describeRaw(sign));
            SesameSportsRequestGate.pause(900L);
            MtopSender.Result open = SesameSportsRpcCall.clamAutoOpen();
            debug("clamAutoOpen", describeRaw(open));
            Log.record("体育乐游记🦪 天天开蚌: 签到=" + signNote(sign) + " | 开蚌=" + resultNote(open));
            SesameSportsRequestGate.pause(900L);
        } catch (Throwable t) {
            Log.err(TAG, "playClam err", t);
        }
    }

    /**
     * 天天挖矿: index 取矿场状态 → sign 签到 → realtimeinfo 收矿。
     *
     * <p>三个接口请求体都是 {@code {}}, 同样不依赖页面曝光。
     */
    private void playMining() {
        try {
            MtopSender.Result idx = SesameSportsRpcCall.miningIndex();
            debug("miningIndex", describeRaw(idx));
            MtopSender.Result sign = SesameSportsRpcCall.miningSign();
            debug("miningSign", describeRaw(sign));
            SesameSportsRequestGate.pause(900L);
            MtopSender.Result real = SesameSportsRpcCall.miningRealtime();
            debug("miningRealtime", describeRaw(real));
            Log.record("体育乐游记⛏️ 天天挖矿: 签到=" + signNote(sign) + " | 收矿=" + resultNote(real));
            SesameSportsRequestGate.pause(900L);
        } catch (Throwable t) {
            Log.err(TAG, "playMining err", t);
        }
    }

    /**
     * 周周刮刮乐: 先只做状态探测。
     *
     * <p>这个活动在乐游记左侧入口, 任务不挂在主任务中心的 groups 里, 所以之前一直没被遍历到。
     * 接口名已从抓包确认存在, 但返回结构还没拿到, 先把原始返回打到模块日志, 下一步再接领取逻辑。
     */
    private void probeScratch() {
        try {
            MtopSender.Result idx = SesameSportsRpcCall.scratchIndex();
            debug("scratchIndex", describeRaw(idx));
            if (idx == null) {
                Log.record("体育乐游记🎰 周周刮刮乐: 无响应");
                return;
            }
            if (!idx.ok) {
                Log.record("体育乐游记🎰 周周刮刮乐: " + idx.brief() + " | " + idx.note);
                return;
            }
            JSONObject body = idx.body();
            String text = body == null ? "{}" : body.toString();
            Log.record("体育乐游记🎰 周周刮刮乐状态: "
                    + (text.length() > 600 ? text.substring(0, 600) + "…" : text));
        } catch (Throwable t) {
            Log.err(TAG, "probeScratch err", t);
        }
    }

    private static String resultNote(MtopSender.Result r) {
        if (r == null) {
            return "无响应";
        }
        return r.ok ? "成功" : r.brief();
    }

    /**
     * 签到类接口的结果说明。
     *
     * <p>2026-12-13 实测: 当天已签过时服务端返回 {@code ret=["SIGNED::明日再来"]},
     * 这不是失败, 是"今天已经签过了", 不能记成失败误导排查。
     */
    private static String signNote(MtopSender.Result r) {
        if (r == null) {
            return "无响应";
        }
        if (r.ok) {
            return "成功";
        }
        String brief = r.brief();
        if (brief != null && (brief.contains("SIGNED") || brief.contains("明日再来")
                || brief.contains("已签"))) {
            return "今日已签";
        }
        return brief;
    }

    // ═══════════════════════════ 跳转类任务 ═══════════════════════════

    /**
     * 自动打开任务页完成「必须真实跳转」的任务。
     *
     * <p>抓包实证(2026-12-10, 真机): 任务中心每条 task 自带 notFinishLink/finishLink,
     * 就是活动页「去完成」按钮的真实跳转地址。BROWSE_EXTERNAL_PAGE(外部页面浏览3秒)、
     * MINI_APP_INDEX_VISIT(从支付宝首页回来)、LINK_CLICK(点击类) 这三类不认 preDone/done
     * 上报, 必须真机把目标页打开并停留, 页面自己上报后 status 才变。
     *
     * <p>因此这里逐条: 拉起 notFinishLink → 停留 浏览秒数+2.5s → 回到活动页(首页类先回首页),
     * 全部跑完再让调用方刷新任务中心确认并领奖。
     */
    private int completeJumpTasks(List<SesameSportsRpcCall.TaskItem> tasks) {
        int max = maxTaskPerRun.getValue();
        int attempted = 0;
        int completed = 0;
        int failed = 0;
        int noLink = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (!jumpCompletable(task)) {
                continue;
            }
            String url = task.jumpUrl();
            if (StringUtil.isEmpty(url)) {
                noLink++;
                continue;
            }
            if (attempted >= max) {
                Log.record("体育乐游记: 已达单轮任务保护上限(" + max + " 个), 剩余跳转任务下次继续");
                break;
            }
            // 任务一直不计完成时，不能每轮都重新打开页面：每件每天最多跳 3 次，避免反复弹页打断用户
            String jumpFlag = JUMP_ATTEMPT_FLAG_PREFIX + task.taskId;
            int jumped = Status.getIntFlagToday(jumpFlag);
            if (jumped >= MAX_JUMP_ATTEMPTS_PER_TASK_DAY) {
                Log.i(TAG, "体育乐游记: 任务[" + task.title + "]今日已打开" + jumped + "次页面仍未计完成，跳过");
                continue;
            }
            Status.setIntFlagToday(jumpFlag, jumped + 1);
            attempted++;
            int waitSec = (task.browseTime > 0 ? task.browseTime : 3) + 8;
            if ("MINI_APP_INDEX_VISIT".equals(task.type)) {
                // 「从支付宝首页回来」这类不认 notFinishLink(那个淘宝链接点开不计数),
                // 服务端只认"支付宝首页 -> 活动页"这个动作序列, 所以直接走首页再回活动页
                Log.record("体育乐游记🎯 回支付宝首页再回活动页完成任务: " + task.title + "(停留约"
                        + waitSec + "秒, 任务 " + task.taskId + ")");
                if (!openAlipayHome()) {
                    failed++;
                    Log.record("体育乐游记⚠️ 打开支付宝首页失败(无可用上下文): " + task.title);
                    continue;
                }
                SesameSportsRequestGate.pause(waitSec * 1000L);
                openUrl(ACTIVITY_PAGE_URL, "活动页回退");
                SesameSportsRequestGate.pause(2500L);
                completed++;
                Log.record("体育乐游记✅ 已从首页回到活动页: " + task.title + "(任务 " + task.taskId + ")");
                continue;
            }
            Log.record("体育乐游记🎯 打开任务页完成任务: " + task.title + "(" + task.type + ", 停留约"
                    + waitSec + "秒, 任务 " + task.taskId + ")");
            if (!openUrl(url, "任务页")) {
                failed++;
                Log.record("体育乐游记⚠️ 打开任务页失败(无可用上下文): " + task.title);
                continue;
            }
            SesameSportsRequestGate.pause(waitSec * 1000L);
            openUrl(ACTIVITY_PAGE_URL, "活动页回退");
            SesameSportsRequestGate.pause(1500L);
            completed++;
            Log.record("体育乐游记✅ 任务页已停留并返回: " + task.title + "(任务 " + task.taskId + ")");
        }
        if (attempted > 0) {
            Log.record("体育乐游记: 跳转类任务处理 " + attempted + " 个 | 已打开 " + completed
                    + " 个" + (failed > 0 ? " | 打开失败 " + failed + " 个" : "")
                    + (noLink > 0 ? " | 无跳转地址跳过 " + noLink + " 个" : "")
                    + " (是否计数以任务中心刷新为准)");
        }
        return completed;
    }

    // ═══════════════ 在乐游记页面内注入点击(唯一实测有效的方式) ═══════════════

    /**
     * 打开乐游记活动页, 在它自己的 WebView 里按任务标题点「去完成」。
     *
     * <p>2026-12-10 真机对照: 同一个 notFinishLink, 用户在面板点「去完成」算完成,
     * 模块从外部 startActivity 或后台 WebView 加载都不算 —— 服务端认的是 H5 自己发起的跳转。
     * 所以这里让页面自己点按钮, 点完目标页会短暂出现, 之后再拉回活动页。
     */
    private int completeH5ClickTasks(List<SesameSportsRpcCall.TaskItem> tasks) {
        int max = Math.min(6, maxTaskPerRun.getValue());
        List<SesameSportsRpcCall.TaskItem> todo = new ArrayList<>();
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (h5Clickable(task)) {
                todo.add(task);
            }
        }
        if (todo.isEmpty()) {
            return 0;
        }
        int ok = 0;
        for (int i = 0; i < todo.size(); i++) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (i >= max) {
                Log.record("体育乐游记: 页面内点击已达单轮上限(" + max + " 个), 剩余下次继续");
                break;
            }
            SesameSportsRpcCall.TaskItem task = todo.get(i);
            // 同一任务页面内点击同样按天限次：一直不计完成时不再每轮反复打开活动页
            String clickFlag = H5_ATTEMPT_FLAG_PREFIX + task.taskId;
            int clicked = Status.getIntFlagToday(clickFlag);
            if (clicked >= MAX_JUMP_ATTEMPTS_PER_TASK_DAY) {
                Log.i(TAG, "体育乐游记: 任务[" + task.title + "]今日已页面内点击" + clicked + "次仍未计完成，跳过");
                continue;
            }
            Status.setIntFlagToday(clickFlag, clicked + 1);
            Log.record("体育乐游记🖱️ 页面内点「去完成」: " + task.title + "(" + task.type + ", 任务 "
                    + task.taskId + ")");
            if (!openUrl(ACTIVITY_PAGE_URL, "活动页")) {
                Log.record("体育乐游记⚠️ 打开活动页失败, 停止页面内点击");
                break;
            }
            SesameSportsRequestGate.pause(9000L);
            Object webView = findActivityWebView();
            if (webView == null) {
                // 容器首次启动慢, 再等一会儿重试一次
                SesameSportsRequestGate.pause(7000L);
                webView = findActivityWebView();
            }
            if (webView == null) {
                Log.record("体育乐游记⚠️ 没拿到活动页 WebView, 停止页面内点击");
                Log.record("体育乐游记: 当前登记的页面 " + WebViewBridge.dumpUrls());
                break;
            }
            final String pageUrl = WebViewBridge.pageUrl(webView);
            Log.record("体育乐游记: 注入页面 " + (pageUrl.isEmpty() ? "?" : pageUrl));
            // 先用一个同步探针确认脚本通道可用, 顺便把页面信息带回来
            WebViewBridge.evaluate(webView, PROBE_JS, value ->
                    Log.record("体育乐游记: 页面探针 " + value));
            SesameSportsRequestGate.pause(1500L);
            boolean submitted = WebViewBridge.evaluate(webView, buildClickJs(task.title), value ->
                    Log.record("体育乐游记: 点击回执 " + value));
            if (!submitted) {
                Log.record("体育乐游记⚠️ 注入失败: " + task.title);
                continue;
            }
            // 留出「展开面板(2.2s) + 点击 + 目标页加载 + H5 上报」的时间
            SesameSportsRequestGate.pause(15000L);
            WebViewBridge.evaluate(webView, "String(window.__sesameResult||'none')", value ->
                    Log.record("体育乐游记: 点击结果 " + value));
            SesameSportsRequestGate.pause(1200L);
            ok++;
            Log.record("体育乐游记✅ 已注入点击并等待返回: " + task.title);
        }
        if (ok > 0) {
            Log.record("体育乐游记: 页面内点击 " + ok + " 个任务(是否计数以任务中心刷新为准)");
        }
        return ok;
    }

    /** 页面内点击适合的任务: 外部页/首页回来/点击类。点商品类和下单类不在这里做。 */
    private boolean h5Clickable(SesameSportsRpcCall.TaskItem task) {
        if (!task.online || task.done() || task.claimed()) {
            return false;
        }
        switch (task.type) {
            case "BROWSE_EXTERNAL_PAGE":
            case "MINI_APP_INDEX_VISIT":
            case "LINK_CLICK":
                return true;
            default:
                return false;
        }
    }

    /** 找活动页那个 WebView: 按活动 appId 优先匹配, 再退到活动域名, 避免命中小程序容器首页。 */
    private Object findActivityWebView() {
        Object webView = WebViewBridge.find(
                "2018073060792690", "alisports", "hybrid.alipay-eco.com");
        if (webView == null) {
            // 活动页可能把地址换成了中转域名, 退一步: 取非小程序容器的新页面
            webView = WebViewBridge.find("hybrid", "h5app", "nebula");
        }
        if (webView == null) {
            webView = WebViewBridge.find();
        }
        Log.debug("[" + TAG + "] 活动页 WebView=" + (webView == null ? "null" : webView.getClass().getSimpleName())
                + " 登记页面=" + WebViewBridge.dumpUrls());
        return webView;
    }

    /**
     * 探针: evaluateJavascript 的同步返回值, 用来确认脚本通道是通的、以及当前是哪一页。
     * 支付宝的 H5 容器会吞 console.log, 只能靠返回值当回执。
     */
    private static final String PROBE_JS = "(function(){try{"
            + "return [location.href,(document.title||''),"
            + "(document.body?document.body.innerText.length:0),"
            + "(document.querySelectorAll('*').length)].join('~')"
            + "}catch(e){return 'ERR:'+e}})()";

    /**
     * 生成点击脚本: 先展开「做任务加体力」面板, 2.2 秒后按标题定位卡片里的「去完成」并点。
     * 回执统一打 console 的 __SESAME_TASK__ 前缀, 由抓包 hook 落到模块日志里。
     */
    private String buildClickJs(String title) {
        String safeTitle = title == null ? "" : title.replace("\\", "\\\\").replace("'", "\\'");
        return "(function(){"
                + "var S='__SESAME_TASK__';"
                + "var L=function(o){try{window.__sesameResult=JSON.stringify(o)}catch(e){};try{console.log(S+JSON.stringify(o))}catch(e){}};"
                + "var T='" + safeTitle + "';"
                + "var tx=function(el){try{return (el.textContent||'').trim()}catch(e){return ''}};"
                + "var CK=function(el){try{el.scrollIntoView({block:'center'})}catch(e){}"
                + "var ts=['pointerdown','mousedown','pointerup','mouseup','click'];"
                + "for(var i=0;i<ts.length;i++){try{var e=new MouseEvent(ts[i],{bubbles:true,cancelable:true,view:window});el.dispatchEvent(e)}catch(x){}}"
                + "try{el.click()}catch(x){}};"
                + "var A=document.querySelectorAll('*');"
                + "var opened=false;"
                + "for(var i=0;i<A.length;i++){var el=A[i];if(el.children.length===0){var t=tx(el);if(t==='做任务加体力'||t==='做任务'||t==='任务'){CK(el);opened=true;break}}}"
                + "L({s:'panel',ok:opened});"
                + "if(!opened){setTimeout(function(){try{var h=document.querySelector('.task-panel,.taskList,[class*=task-list]');if(h){CK(h)}}catch(e){}},300)}"
                + "setTimeout(function(){"
                + "var best=null,bl=1e9,B=document.querySelectorAll('*');"
                + "for(var j=0;j<B.length;j++){var e2=B[j];var t2=tx(e2);if(t2&&t2.indexOf(T)>=0&&t2.length<bl){bl=t2.length;best=e2}}"
                + "if(!best){L({s:'title',ok:false});return}"
                + "var box=best;for(var k=0;k<7&&box.parentElement;k++){box=box.parentElement}"
                + "var btns=box.querySelectorAll('*');var labels=['去完成','去领','立即领取','去逛','去下单','去玩'];var btn=null;"
                + "for(var m=0;m<btns.length;m++){var q=btns[m];var t3=tx(q);if(q.children.length===0&&labels.indexOf(t3)>=0){btn=q;break}}"
                + "if(!btn){L({s:'btn',ok:false});return}"
                + "CK(btn);L({s:'click',ok:true,label:tx(btn)});"
                + "},2200);"
                + "})();";
    }

    // ═══════════════ 后台静默访问(不切前台) ═══════════════

    /**
     * 后台静默把任务目标页访问一遍: 建一个不可见的 WebView 加载链接, 停留后销毁。
     *
     * <p>为什么不用 startActivity: 2026-12-10 真机验证, 同一个 notFinishLink 从模块外部拉起
     * 两次都不计数, 用户在乐游记面板点「去完成」一次就计数。差别在于谁来发起。这里换成
     * 支付宝进程内的 WebView, 带上同一份登录态/UA/Cookie 去访问, 让服务端能记录这次访问,
     * 同时不把任何界面切到前台。
     */
    private int completeSilentVisits(List<SesameSportsRpcCall.TaskItem> tasks) {
        int max = maxTaskPerRun.getValue();
        int attempted = 0;
        int ok = 0;
        int failed = 0;
        int miniAppSkipped = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (!silentVisitable(task)) {
                continue;
            }
            List<String> urls = silentUrls(task);
            if (urls.isEmpty()) {
                miniAppSkipped++;
                continue;
            }
            if (attempted >= max) {
                Log.record("体育乐游记: 已达单轮任务保护上限(" + max + " 个), 剩余后台访问任务下次继续");
                break;
            }
            attempted++;
            int waitSec = (task.browseTime > 0 ? task.browseTime : 3) + 14;
            Log.record("体育乐游记🕶️ 后台静默访问: " + task.title + "(" + task.type + ", "
                    + urls.size() + " 个链接, 每个约" + waitSec + "秒, 不切前台)");
            boolean all = true;
            for (String u : urls) {
                if (SesameSportsRequestGate.isStopped()) {
                    break;
                }
                if (!silentVisit(u, waitSec)) {
                    all = false;
                }
                SesameSportsRequestGate.pause(1200L);
            }
            if (all) {
                ok++;
                Log.record("体育乐游记✅ 后台访问完成: " + task.title + "(任务 " + task.taskId + ")");
            } else {
                failed++;
                Log.record("体育乐游记⚠️ 后台访问失败: " + task.title + "(任务 " + task.taskId + ")");
            }
        }
        if (attempted > 0) {
            Log.record("体育乐游记: 后台静默访问 " + attempted + " 个任务 | 成功 " + ok
                    + " 个" + (failed > 0 ? " | 失败 " + failed + " 个" : "")
                    + " (是否计数以任务中心刷新为准)");
        }
        if (miniAppSkipped > 0) {
            Log.record("体育乐游记: " + miniAppSkipped + " 个任务是小程序链接(alipays://), "
                    + "后台访问做不到, 需要真机打开才会计数, 已跳过(不抢前台)");
        }
        return ok;
    }

    /** 哪些任务适合走后台访问: 外部页/首页回来/点击类/点商品类, 且未完成未领取。 */
    private boolean silentVisitable(SesameSportsRpcCall.TaskItem task) {
        if (!task.online || task.done() || task.claimed()) {
            return false;
        }
        switch (task.type) {
            case "BROWSE_PAGE":
            case "BROWSE_EXTERNAL_PAGE":
            case "MINI_APP_INDEX_VISIT":
            case "LINK_CLICK":
            case "ITEM_CLICK_TASK":
                return true;
            default:
                return false;
        }
    }

    /** 取这条任务要访问的链接: 点商品类取 taskData.cartClickShops 里的 5 个商品链接。 */
    private List<String> silentUrls(SesameSportsRpcCall.TaskItem task) {
        List<String> out = new ArrayList<>();
        if ("ITEM_CLICK_TASK".equals(task.type)) {
            try {
                JSONObject data = StringUtil.isEmpty(task.rawData) ? null
                        : new JSONObject(task.rawData);
                JSONArray shops = data == null ? null : data.optJSONArray("cartClickShops");
                if (shops != null) {
                    for (int i = 0; i < shops.length(); i++) {
                        if (SesameSportsRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject shop = shops.optJSONObject(i);
                        String url = shop == null ? null : shop.optString("shopUrl", "");
                        if (!StringUtil.isEmpty(url)) {
                            out.add(url);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.err(TAG, "silentUrls err", t);
            }
            return out;
        }
        String url = task.jumpUrl();
        if (!StringUtil.isEmpty(url)) {
            String low = url.toLowerCase(java.util.Locale.ROOT);
            // 2026-12-13 04:36 实况: BROWSE_EXTERNAL_PAGE 的 notFinishLink 绝大多数是
            // alipays://platformapi/startapp?... 这种小程序链接。WebView 处理不了这个 scheme,
            // 只能交给系统拉起小程序, 每一条都把支付宝闪到前台。这类任务后台做不到, 直接跳过。
            if (low.startsWith("http://") || low.startsWith("https://")) {
                out.add(url);
            }
        }
        return out;
    }

    /** 只允许 http/https 在 WebView 内部加载, 其它 scheme 一律拦掉, 避免抢前台。 */
    private static boolean allowInsideWebView(String u) {
        if (StringUtil.isEmpty(u)) {
            return false;
        }
        String low = u.toLowerCase(java.util.Locale.ROOT);
        return low.startsWith("http://") || low.startsWith("https://") || low.startsWith("about:");
    }

    /** 授信域名判定委托策略类：防止任意第三方页面借 SesameNative.mtopCall 调宿主接口。 */
    static boolean allowBridgeHost(String u) {
        return SportsBridgePolicy.allowBridgeHost(u);
    }

    /** WebViewClient 回调: true 表示由我们处理(即拦下), false 表示 WebView 内部继续。 */
    private static boolean interceptScheme(String u) {
        if (allowInsideWebView(u)) {
            return false;
        }
        Log.debug("[Sports] 拦截外部跳转: " + u);
        return true;
    }

    /** 用一个不可见 WebView 在后台加载 url, 停留 waitSec 秒后销毁。返回是否成功发起加载。 */
    private boolean silentVisit(final String url, final int waitSec) {
        if (StringUtil.isEmpty(url)) {
            return false;
        }
        Context ctx = ApplicationHook.getContext();
        if (ctx == null) {
            return false;
        }
        final Context appCtx = ctx.getApplicationContext() == null ? ctx : ctx.getApplicationContext();
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        final boolean[] started = {false};
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        handler.post(new Runnable() {
            @Override
            public void run() {
                android.webkit.WebView webView = null;
                android.view.ViewGroup hostView = null;
                android.view.WindowManager wm = null;
                try {
                    final boolean trustedHost = allowBridgeHost(url);
                    if (!trustedHost) {
                        Log.record("体育乐游记⚠️ 非授信域名不挂载 native 桥接: " + url);
                    }
                    android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
                    cm.setAcceptCookie(true);
                    webView = new android.webkit.WebView(appCtx);
                    android.webkit.WebSettings settings = webView.getSettings();
                    settings.setJavaScriptEnabled(true);
                    settings.setDomStorageEnabled(true);
                    if (trustedHost) {
                        try {
                            webView.addJavascriptInterface(new SesameSportsNative(), "SesameNative");
                        } catch (Throwable t) {
                            Log.record("体育乐游记⚠️ native 通道挂载失败: " + t.getClass().getSimpleName());
                        }
                    }
                    settings.setDatabaseEnabled(true);
                    settings.setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);
                    settings.setUseWideViewPort(true);
                    settings.setLoadWithOverviewMode(true);
                    settings.setMediaPlaybackRequiresUserGesture(false);
                    settings.setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
                    settings.setUserAgentString(silentUserAgent(settings));
                    final String suUa = settings.getUserAgentString();
                    try {
                        cm.setAcceptThirdPartyCookies(webView, false);
                    } catch (Throwable ignored) {
                    }
                    // 拦死一切非 http(s) 与非授信域名跳转：避免 alipays:// / intent:// 抢前台，
                    // 也避免第三方页面借 SesameNative.mtopCall 以宿主身份请求 mtop 接口。
                    final String bridgeJs = SesameSportsBridge.js(ApplicationHook.getUserId());
                    final String bridgeTag = "<script>" + bridgeJs + "</script>";
                    webView.setWebViewClient(new android.webkit.WebViewClient() {
                        @Override
                        public boolean shouldOverrideUrlLoading(android.webkit.WebView view,
                                                                android.webkit.WebResourceRequest request) {
                            String u = request == null || request.getUrl() == null
                                    ? "" : request.getUrl().toString();
                            return interceptScheme(u);
                        }

                        @Override
                        public boolean shouldOverrideUrlLoading(android.webkit.WebView view, String u) {
                            return interceptScheme(u);
                        }

                        @Override
                        public android.webkit.WebResourceResponse shouldInterceptRequest(
                                android.webkit.WebView view, android.webkit.WebResourceRequest request) {
                            try {
                                if (trustedHost && request != null && request.isForMainFrame()
                                        && request.getUrl() != null
                                        && allowBridgeHost(request.getUrl().toString())) {
                                    String reqUrl = request.getUrl().toString();
                                    String html = fetchHtml(reqUrl, suUa);
                                    if (html != null) {
                                        String inj = injectIntoHead(html, bridgeTag);
                                        Log.record("体育乐游记🕶️ 已注入 AlipayJSBridge (页面 "
                                                + html.length() + " 字)");
                                        return new android.webkit.WebResourceResponse("text/html", "utf-8",
                                                new java.io.ByteArrayInputStream(inj.getBytes("UTF-8")));
                                    }
                                }
                            } catch (Throwable t) {
                                Log.record("体育乐游记⚠️ Bridge 注入失败: " + t.getClass().getSimpleName());
                            }
                            return null;
                        }

                        @Override
                        public void onPageStarted(android.webkit.WebView view, String u,
                                                  android.graphics.Bitmap favicon) {
                            super.onPageStarted(view, u, favicon);
                            try {
                                view.evaluateJavascript(bridgeJs, null);
                            } catch (Throwable ignored) {
                            }
                        }

                        @Override
                        public void onPageFinished(android.webkit.WebView view, String u) {
                            super.onPageFinished(view, u);
                            try {
                                view.evaluateJavascript(
                                        "(function(){return !!(window.AlipayJSBridge&&window.__sesameBridgeReady)})()",
                                        new android.webkit.ValueCallback<String>() {
                                            @Override
                                            public void onReceiveValue(String v) {
                                                Log.record("体育乐游记🕶️ Bridge 就绪=" + v);
                                            }
                                        });
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                    // 关键: 未挂 window 的 WebView 宽高为 0, 页面的 IntersectionObserver /
                    // getBoundingClientRect 全部判成"未曝光", aplus 不会发埋点。这里挂一个
                    // 1x1 全透明、不可聚焦的浮窗, 再把 WebView 手动布局成真实手机尺寸。
                    hostView = new android.widget.FrameLayout(appCtx);
                    hostView.addView(webView, new android.widget.FrameLayout.LayoutParams(1080, 1920));
                    wm = (android.view.WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
                    android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
                            1, 1,
                            android.os.Build.VERSION.SDK_INT >= 26
                                    ? android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                    : android.view.WindowManager.LayoutParams.TYPE_PHONE,
                            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                    | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                            android.graphics.PixelFormat.TRANSLUCENT);
                    lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
                    lp.alpha = 0f;
                    boolean attached = false;
                    try {
                        wm.addView(hostView, lp);
                        attached = true;
                    } catch (Throwable t) {
                        // 支付宝没拿到悬浮窗权限时降级: 不挂窗, 只跑手动布局
                        Log.record("体育乐游记⚠️ 后台浮窗挂载失败(" + t.getClass().getSimpleName()
                                + "), 降级为无窗口加载");
                        wm = null;
                    }
                    final int w = 1080;
                    final int h = 1920;
                    webView.measure(android.view.View.MeasureSpec.makeMeasureSpec(w,
                                    android.view.View.MeasureSpec.EXACTLY),
                            android.view.View.MeasureSpec.makeMeasureSpec(h,
                                    android.view.View.MeasureSpec.EXACTLY));
                    webView.layout(0, 0, w, h);
                    webView.loadUrl(url);
                    started[0] = true;
                    Log.debug("[" + TAG + "] silentVisit => " + url);
                    String cookie = "";
                    try {
                        cookie = cm.getCookie(url);
                    } catch (Throwable ignored) {
                    }
                    Log.record("体育乐游记🕶️ 后台加载(挂窗=" + (attached ? "是" : "否") + "): "
                            + (url.length() > 110 ? url.substring(0, 110) + "…" : url)
                            + " | 站点Cookie " + (cookie == null ? 0 : cookie.length()) + " 字");
                    // 加载完做一次自检: 页面标题/最终地址/正文首句, 用来判断是不是被踢到登录页
                    final android.webkit.WebView wv = webView;
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                wv.evaluateJavascript(
                                        "(function(){try{"
                                                + "var ck=-1;try{ck=(document.cookie||'').length}catch(e){}"
                                                + "return JSON.stringify({t:document.title,"
                                                + "u:location.href,"
                                                + "n:document.querySelectorAll('*').length,"
                                                + "hl:document.body?document.body.innerHTML.length:0,"
                                                + "b:!!window.AlipayJSBridge,ck:ck,"
                                                + "sn:(typeof window.SesameNative),"
                                                + "mc:(window.__sesameMtopCalls||0),"
                                                + "la:(window.__sesameLastApi||''),"
                                                + "er:(window.__sesameErrs||[]).slice(0,3).join('|'),"
                                                + "tx:(document.body&&document.body.innerText?"
                                                + "document.body.innerText.replace(/\\s+/g,' ').slice(0,120):'')});"
                                                + "}catch(e){return 'ERR:'+e}})()",
                                        new android.webkit.ValueCallback<String>() {
                                            @Override
                                            public void onReceiveValue(String v) {
                                                Log.record("体育乐游记🕶️ 页面自检: " + v);
                                            }
                                        });
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 12000L);
                } catch (Throwable t) {
                    Log.err(TAG, "silentVisit create err:" + url, t);
                    Log.record("体育乐游记⚠️ 后台窗口创建失败: " + t.getClass().getSimpleName()
                            + " " + t.getMessage());
                    latch.countDown();
                    return;
                }
                final android.webkit.WebView target = webView;
                final android.view.ViewGroup host = hostView;
                final android.view.WindowManager wmRef = wm;
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            target.stopLoading();
                            target.loadUrl("about:blank");
                            if (wmRef != null && host != null) {
                                wmRef.removeViewImmediate(host);
                            }
                            target.removeAllViews();
                            target.destroy();
                        } catch (Throwable ignored) {
                        }
                        latch.countDown();
                    }
                }, waitSec * 1000L);
            }
        });
        try {
            latch.await(waitSec + 25L, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return started[0];
    }

    /** 后台 WebView 的 UA: 尽量贴支付宝客户端, 服务端对 UA 有校验时也能过。 */
    private String silentUserAgent(android.webkit.WebSettings settings) {
        try {
            String base = android.webkit.WebSettings.getDefaultUserAgent(ApplicationHook.getContext());
            if (StringUtil.isEmpty(base)) {
                base = "Mozilla/5.0 (Linux; Android 16; Mobile) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Version/4.0 Chrome/120.0 Mobile Safari/537.36";
            }
            String ver = "12.12.50.8000";
            return base + " AliApp(AP/" + ver + ") AlipayClient/" + ver
                    + " Language/zh-Hans NebulaClient/Nebula";
        } catch (Throwable t) {
            return null;
        }
    }

    /** 自己把主文档拉下来, 用于注入 bridge; 失败返回 null 交给 WebView 原生加载。 */
    private static String fetchHtml(String url, String ua) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(true);
            if (ua != null) {
                c.setRequestProperty("User-Agent", ua);
            }
            c.setRequestProperty("Accept",
                    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            try {
                String ck = android.webkit.CookieManager.getInstance().getCookie(url);
                if (ck != null && ck.length() > 0) {
                    c.setRequestProperty("Cookie", ck);
                }
            } catch (Throwable ignored) {
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 400) {
                return null;
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 4 * 1024 * 1024) {
                    break;
                }
            }
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            Log.debug("[Sports] fetchHtml err: " + t);
            return null;
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 把一段 script 插到 head 最前面; 没有 head 就插到 html 之后或文档开头。 */
    private static String injectIntoHead(String html, String tag) {
        if (html == null) {
            return tag;
        }
        html = addCrossOrigin(html);
        int headIdx = indexOfIgnoreCase(html, "<head");
        if (headIdx >= 0) {
            int gt = html.indexOf('>', headIdx);
            if (gt > 0) {
                return html.substring(0, gt + 1) + tag + html.substring(gt + 1);
            }
        }
        int htmlIdx = indexOfIgnoreCase(html, "<html");
        if (htmlIdx >= 0) {
            int gt = html.indexOf('>', htmlIdx);
            if (gt > 0) {
                return html.substring(0, gt + 1) + "<head>" + tag + "</head>" + html.substring(gt + 1);
            }
        }
        int doctype = indexOfIgnoreCase(html, "<!doctype");
        if (doctype >= 0) {
            int gt = html.indexOf('>', doctype);
            if (gt > 0) {
                return html.substring(0, gt + 1) + tag + html.substring(gt + 1);
            }
        }
        return tag + html;
    }

    /** 给所有外链 script 补 crossorigin, 否则跨域脚本报错只剩 "Script error."。 */
    private static String addCrossOrigin(String html) {
        try {
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                    "<script([^>]*?\\ssrc\\s*=\\s*[\"'][^\"']*[\"'][^>]*?)>",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
            java.util.regex.Matcher m = p.matcher(html);
            StringBuffer sb = new StringBuffer(html.length() + 256);
            int n = 0;
            while (m.find()) {
                String all = m.group(0);
                String attrs = m.group(1);
                if (attrs.toLowerCase(Locale.ROOT).contains("crossorigin")) {
                    m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(all));
                } else {
                    m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(
                            "<script" + attrs + " crossorigin=\"anonymous\">"));
                    n++;
                }
            }
            m.appendTail(sb);
            if (n > 0) {
                Log.record("体育乐游记🕶️ HTML 补 crossorigin: " + n + " 个外链脚本");
            }
            return sb.toString();
        } catch (Throwable t) {
            return html;
        }
    }

    private static int indexOfIgnoreCase(String s, String key) {
        return s.toLowerCase(Locale.ROOT).indexOf(key);
    }

    /** 这条任务能否靠「打开任务页+停留」完成。下单类/多日游玩类不做。 */
    private boolean jumpCompletable(SesameSportsRpcCall.TaskItem task) {
        if (!task.online || task.done() || task.claimed()) {
            return false;
        }
        switch (task.type) {
            case "BROWSE_EXTERNAL_PAGE":
            case "MINI_APP_INDEX_VISIT":
            case "LINK_CLICK":
                return true;
            default:
                return false;
        }
    }

    /**
     * 用 alipays:// 或 https:// 链接拉起目标页。
     *
     * <p>2026-12-13 05:37 实测: 直接把 https 链接丢给 {@code ACTION_VIEW}, 会被系统浏览器接管,
     * 页面没有支付宝登录态, aplus 埋点算不出有效曝光, 服务端不计数(34080 / 40188 都栽在这)。
     * 宿主自己的写法是包一层 {@code alipays://platformapi/startapp?appId=20000067&url=<encoded>},
     * 走支付宝内置 H5 容器, 这样 cookie / cna / aliuid 都是当前账号的。
     */
    private boolean openUrl(String url, String what) {
        if (StringUtil.isEmpty(url)) {
            return false;
        }
        try {
            Context ctx = ApplicationHook.getContext();
            if (ctx == null) {
                return false;
            }
            String target = url;
            if (url.startsWith("http://") || url.startsWith("https://")) {
                target = "alipays://platformapi/startapp?appId=20000067&url="
                        + android.net.Uri.encode(url);
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(target));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // 声明「接下来这个容器请隐形」: 容器 onResume 之前会把窗口改成全屏透明 + 不挡触摸
            SesameSportsWindow.arm();
            ctx.startActivity(intent);
            Log.debug("[" + TAG + "] open " + what + " => " + target);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "openUrl err:" + url, t);
            return false;
        }
    }

    /** 模拟返回键: 优先 root(su), 退回普通 shell。失败也不影响后续任务(下次打开会覆盖当前页)。 */
    private void pressBack() {
        String[][] cmds = {
                {"su", "-c", "input keyevent 4"},
                {"sh", "-c", "input keyevent 4"},
                {"input", "keyevent", "4"}
        };
        for (String[] c : cmds) {
            try {
                Process p = Runtime.getRuntime().exec(c);
                p.waitFor();
                if (p.exitValue() == 0) {
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        Log.debug("[" + TAG + "] 返回键未成功, 交给下一次打开覆盖");
    }

    /** 回到支付宝首页(供「从支付宝首页回来」类任务用)。 */
    private boolean openAlipayHome() {
        try {
            Context ctx = ApplicationHook.getContext();
            if (ctx == null) {
                return false;
            }
            Intent intent = ctx.getPackageManager().getLaunchIntentForPackage(
                    "com.eg.android.AlipayGphone");
            if (intent == null) {
                return false;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            Log.debug("[" + TAG + "] open 支付宝首页");
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "openAlipayHome err:", t);
            return false;
        }
    }

    // ═══════════════════════════ 前进 ═══════════════════════════

    /** 把一条城市记录跑到体力不足 / 城市走完 / 打满安全上限。 */
    private DrainResult drain(Record rec, int budget, int unit, int startBalance) {
        DrainResult out = new DrainResult();
        int balance = startBalance;
        for (int i = 0; i < budget; i++) {
            if (SesameSportsRequestGate.isStopped()) {
                break;
            }
            if (balance >= 0 && balance < unit) {
                out.stopByPoints = true;
                Log.record("体育乐游记: 体力不足(" + balance + " < " + unit + "), 停止前进");
                break;
            }
            MtopSender.Result r = SesameSportsRpcCall.forward(rec.playingId);
            if (r == null) {
                out.hardFail = true;
                Log.record("体育乐游记⚠️ " + rec.label() + " 前进失败: 无响应(授权 token 不可用)");
                break;
            }
            if (r.ok) {
                out.done++;
                rec.drained++;
                JSONObject body = r.body();
                JSONObject info = body == null ? null : body.optJSONObject("userPointsInfo");
                if (info != null) {
                    // 抓包实测: forward 返回的 points 是「本次消耗前」的余额, 所以要再扣一次 unit
                    int before = StringUtil.parseIntOrDefault(info.optString("points"), -1);
                    if (before >= 0) {
                        balance = before - unit;
                    } else if (balance >= 0) {
                        balance -= unit;
                    }
                    String forwardPoints = info.optString("forwardPoints");
                    if (!StringUtil.isEmpty(forwardPoints)) {
                        out.lastState = "站点进度+" + forwardPoints;
                    }
                } else if (balance >= 0) {
                    balance -= unit;
                }
                debug("forward:" + rec.playingId, describeRaw(r));
                if (out.done % CALIBRATE_EVERY == 0) {
                    // 周期性校准: 体力余额以服务端为准, 顺带看该城市是否走完
                    MtopSender.Result cal = SesameSportsRpcCall.index();
                    debug("calibrate", describeRaw(cal));
                    if (cal != null && cal.ok) {
                        int p = pointsOf(cal.body());
                        if (p >= 0) {
                            balance = p;
                            out.calibrated = true;
                        }
                        JSONObject calPlaying = cal.body() == null ? null
                                : cal.body().optJSONObject("playingIndexResult");
                        double progress = calPlaying == null ? -1 : calPlaying.optDouble("progress", -1);
                        String site = calPlaying == null ? "" : calPlaying.optString("currentSiteName");
                        out.lastState = "体力=" + (p < 0 ? "?" : String.valueOf(p))
                                + (StringUtil.isEmpty(site) ? "" : " 站点=" + site)
                                + (progress < 0 ? "" : " 进度=" + percent(progress));
                        if (progress >= 1.0d) {
                            rec.finished = true;
                            out.recordFinished = true;
                            Log.record("体育乐游记: " + rec.label() + " 已走完全程");
                            break;
                        }
                    }
                }
            } else if (r.isDailyLimit()) {
                out.reachedLimit = true;
                rec.finished = true;
                Log.record("体育乐游记: " + rec.label() + " 已达服务端上限(本次前进 " + out.done + " 次)");
                debug("forward:limit:" + rec.playingId, describeRaw(r));
                break;
            } else if (r.isPointsNotEnough()) {
                out.stopByPoints = true;
                Log.record("体育乐游记: " + rec.label() + " 前进被拒(体力不足): " + r.brief());
                debug("forward:points:" + rec.playingId, describeRaw(r));
                break;
            } else {
                out.hardFail = true;
                warn("forward", r);
                Log.record("体育乐游记⚠️ " + rec.label() + " 前进失败: " + r.brief() + " | " + r.note);
                debug("forward:fail:" + rec.playingId, describeRaw(r));
                break;
            }
            if (i + 1 < budget) {
                SesameSportsRequestGate.pause(randomDelay());
            }
        }
        out.balance = balance;
        if (out.done > 0) {
            Log.record("体育乐游记: " + rec.label() + " 前进 " + out.done + " 次(消耗体力 " + out.done * unit
                    + ", 剩余体力约 " + (balance < 0 ? "?" : String.valueOf(balance)) + ")"
                    + (StringUtil.isEmpty(out.lastState) ? "" : " | " + out.lastState));
        }
        if (!out.reachedLimit && !out.stopByPoints && !out.hardFail && !out.recordFinished
                && out.done >= budget && budget > 0) {
            Log.record("体育乐游记⚠️ " + rec.label() + " 已达单轮保护上限(" + budget
                    + " 次)但未报上限; 需要继续请调大「单轮前进次数上限」");
        }
        return out;
    }

    // ═══════════════════════════ 记录 ═══════════════════════════

    private List<Record> listRecords(String fallbackId, String fallbackCity) {
        List<Record> list = new ArrayList<>();
        MtopSender.Result r = SesameSportsRpcCall.listRecords();
        debug("listRecords", describeRaw(r));
        if (r == null || !r.ok) {
            warn("listRecords", r);
            Log.record("体育乐游记⚠️ 城市记录拉取失败: "
                    + (r == null ? "无响应" : r.brief() + " | " + r.note));
        } else {
            JSONObject body = r.body();
            JSONArray array = body == null ? null : body.optJSONArray("result");
            if (array != null) {
                for (int i = 0; i < array.length() && list.size() < MAX_RECORDS_PER_ROUND; i++) {
                    if (SesameSportsRequestGate.isStopped()) {
                        break;
                    }
                    JSONObject o = array.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    String id = o.optString("playingId");
                    if (StringUtil.isEmpty(id)) {
                        continue;
                    }
                    String siteName = o.optString("currentSiteName");
                    if (StringUtil.isEmpty(siteName)) {
                        siteName = lastSiteName(o.optJSONArray("siteConfig"));
                    }
                    Record rec = new Record(id, o.optString("cityName"), siteName,
                            o.optDouble("progress", -1), toLong(o.optString("usedPoints"), -1),
                            toLong(o.optString("unlockPoints"), -1), o.optBoolean("selectFlag", false));
                    list.add(rec);
                }
            }
        }
        if (list.isEmpty() && !StringUtil.isEmpty(fallbackId)) {
            // 列表拿不到时用首页的当前城市兜底, 至少还能跑当前记录
            list.add(new Record(fallbackId, fallbackCity, "", -1, -1, -1, true));
        }
        return list;
    }

    private void logRecords(List<Record> records) {
        Log.record("体育乐游记: 城市记录 " + records.size() + " 条 | " + remainText(records));
        for (Record rec : records) {
            Log.debug("[" + TAG + "] record " + rec.playingId + " " + rec.cityName + "/" + rec.siteName
                    + " progress=" + rec.progress + " used=" + rec.usedPoints + " unlock=" + rec.unlockPoints
                    + " current=" + rec.selectFlag + " finished=" + rec.finished);
        }
    }

    private static String remainText(List<Record> records) {
        StringBuilder sb = new StringBuilder();
        for (Record rec : records) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(rec.label());
            if (rec.finished) {
                sb.append("(已走完)");
            } else if (rec.progress >= 0) {
                sb.append("(").append(percent(rec.progress)).append(")");
            }
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    private static String lastSiteName(JSONArray siteConfig) {
        if (siteConfig == null) {
            return "";
        }
        for (int i = siteConfig.length() - 1; i >= 0; i--) {
            JSONObject site = siteConfig.optJSONObject(i);
            if (site == null) {
                continue;
            }
            if (site.optBoolean("reachEndpoint", false)) {
                continue;
            }
            String name = site.optString("siteName");
            if (!StringUtil.isEmpty(name)) {
                return name;
            }
        }
        JSONObject first = siteConfig.optJSONObject(0);
        return first == null ? "" : first.optString("siteName");
    }

    private static int indexOf(List<Record> records, String playingId) {
        if (StringUtil.isEmpty(playingId)) {
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).selectFlag) {
                    return i;
                }
            }
            return records.isEmpty() ? -1 : 0;
        }
        for (int i = 0; i < records.size(); i++) {
            if (playingId.equals(records.get(i).playingId)) {
                return i;
            }
        }
        return records.isEmpty() ? -1 : 0;
    }

    private static List<Record> rotateFrom(List<Record> records, int start) {
        List<Record> out = new ArrayList<>();
        if (records.isEmpty()) {
            return out;
        }
        int size = records.size();
        int index = start < 0 ? 0 : start;
        for (int i = 0; i < size; i++) {
            out.add(records.get((index + i) % size));
        }
        return out;
    }

    // ═══════════════════════════ 取值工具 ═══════════════════════════

    /** 活动状态: 抓包 data 直接是字符串 "PLAYING"。 */
    private static String playStateOf(MtopSender.Result result) {
        if (result == null || !result.ok) {
            return "";
        }
        JSONObject body = result.body();
        if (body == null) {
            return "";
        }
        Object data = body.opt("data");
        if (data instanceof String) {
            return (String) data;
        }
        String text = body.optString("data");
        if (StringUtil.isEmpty(text)) {
            text = body.optString("playState");
        }
        if (StringUtil.isEmpty(text)) {
            text = body.optString("state");
        }
        return text;
    }

    /**
     * 体力: 优先 data.userPointsInfo.points, 其次 data.points。
     *
     * <p>2026-12-13 抓包修正: refreshPoints / sign 返回的是顶层 {@code {"points":"10800","singleConsumePoints":"2000"}},
     * 没有 userPointsInfo, 旧实现只认 userPointsInfo 才导致日志里一直是「体力=?」。
     */
    private static int pointsOf(JSONObject body) {
        if (body == null) {
            return -1;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        if (info != null) {
            int p = StringUtil.parseIntOrDefault(info.optString("points"), -1);
            if (p >= 0) {
                return p;
            }
        }
        return StringUtil.parseIntOrDefault(body.optString("points"), -1);
    }

    /** 单次前进消耗的体力: data.userPointsInfo.singleConsumePoints, 缺省 2000(抓包实测)。 */
    private static int singleConsumeOf(JSONObject body) {
        if (body == null) {
            return 2000;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        if (info == null) {
            return 2000;
        }
        int unit = StringUtil.parseIntOrDefault(info.optString("singleConsumePoints"), 2000);
        return unit <= 0 ? 2000 : unit;
    }


    private static long toLong(String text, long def) {
        if (StringUtil.isEmpty(text)) {
            return def;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    private static String percent(double ratio) {
        if (ratio < 0) {
            return "?";
        }
        return String.format(java.util.Locale.CHINA, "%.0f%%", ratio * 100);
    }

    /** 0~1 的随机比例, 用于把前进间隔打散 */
    private static double random() {
        return Math.random();
    }

    private static long randomDelay() {
        return FORWARD_INTERVAL_MIN_MS
                + (long) (random() * (FORWARD_INTERVAL_MAX_MS - FORWARD_INTERVAL_MIN_MS));
    }

    // ═══════════════════════════ 调试落盘 ═══════════════════════════

    private void debug(String label, String text) {
        if (debugDump == null) {
            debugDump = new StringBuilder();
        }
        if (debugDump.length() >= MAX_DEBUG_CHARS) {
            return;
        }
        debugDump.append("\n[").append(label).append("] ").append(truncate(text, 900));
    }

    private void warn(String label, MtopSender.Result result) {
        debugWarnCount++;
        debug("warn:" + label, describeRaw(result));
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
     * 把本轮请求参数/响应/反射落点转储到文件, 便于真机定位(尤其是 wua/asac 是否被宿主自动注入、
     * 以及任务体力领取接口是否可用)。有异常时才在模块日志里提示文件位置, 正常轮次静默落盘。
     */
    private void flushDebug(int totalForward, int switched, int points) {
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
            File file = new File(dir, FLAG_DEBUG_FILE);
            StringBuilder sb = new StringBuilder();
            sb.append("\n===== ")
                    .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                    .append(" 体育乐游记 | 前进=").append(totalForward).append(" 切换城市=").append(switched)
                    .append(" 剩余体力=").append(points)
                    .append(" 开关[自动领体力=").append(autoGainPoints.getValue())
                    .append(", 自动做任务=").append(autoDoTasks.getValue())
                    .append(", 自动换城市=").append(autoSwitchRecord.getValue())
                    .append(", 单轮上限=").append(maxForwardPerRun.getValue()).append("] =====");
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
                Log.record("体育乐游记: 本轮有 " + debugWarnCount + " 处异常, 排障转储 → " + file.getAbsolutePath());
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

    // ═══════════════════════════ 内部模型 ═══════════════════════════

    /** 一条城市游玩记录。 */
    private static final class Record {

        final String playingId;
        final String cityName;
        final String siteName;
        /** 0~1, 抓包字段 progress; <0 表示未知 */
        final double progress;
        final long usedPoints;
        final long unlockPoints;
        final boolean selectFlag;

        int drained;
        /** 已走完 / 已达服务端上限 */
        boolean finished;

        Record(String playingId, String cityName, String siteName, double progress, long usedPoints,
               long unlockPoints, boolean selectFlag) {
            this.playingId = playingId;
            this.cityName = cityName;
            this.siteName = siteName;
            this.progress = progress;
            this.usedPoints = usedPoints;
            this.unlockPoints = unlockPoints;
            this.selectFlag = selectFlag;
            this.finished = progress >= 1.0d || (unlockPoints > 0 && usedPoints >= unlockPoints);
        }

        String label() {
            String city = StringUtil.isEmpty(cityName) ? "未知城市" : cityName;
            return StringUtil.isEmpty(siteName) ? city + "(" + playingId + ")"
                    : city + "·" + siteName + "(" + playingId + ")";
        }
    }

    /** 一次 drain 的结果。 */
    private static final class DrainResult {
        int done;
        int balance = -1;
        boolean reachedLimit;
        boolean stopByPoints;
        boolean hardFail;
        boolean recordFinished;
        boolean calibrated;
        String lastState = "";
    }
}
