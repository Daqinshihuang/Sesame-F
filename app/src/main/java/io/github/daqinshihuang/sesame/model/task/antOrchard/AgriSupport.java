package io.github.daqinshihuang.sesame.model.task.antOrchard;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.RandomUtil;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.TimeUtil;

/**
 * 百县百品助农行动（芭芭农场 · 好农货抽抽乐 + 助农成就）。
 *
 * <p>由 {@link AntOrchard} 的「助农行动」开关调用。链路参考 Sesame-Wao 抓包（2026-11-25）：
 * <ol>
 *     <li>查进度 {@code com.alipay.antorchard.querySupportAgriActivity}；</li>
 *     <li>逐档领取可领成就 {@code com.alipay.antorchard.claimSupportAgriReward}；</li>
 *     <li>连抽好农货 {@code com.alipay.antiepdrawprod.batchDrawantorchard}，抽奖会推高助农值；</li>
 *     <li>再查一次并补领刚解锁的档位。</li>
 * </ol>
 * 日志只出结果行：领取成功一档一行、抽奖一轮一行、结尾汇总一行。
 */
public final class AgriSupport {

    private static final String TAG = "AgriSupport";

    /** 期次标识（昭通苹果）；换期后服务端会回新的 periodId，这里仅作请求参数 */
    private static final String PERIOD_ID = "ZHAOTONG_APPLE";
    private static final String DEFAULT_ACTIVITY_ID = "20261117";
    private static final String DEFAULT_SCENE_CODE = "ORCHARD_GOODS_DRAW";

    /** 连抽一次最多 5 次 */
    private static final int BATCH_MAX = 5;
    /** 单轮最多连抽 3 轮，防死循环 */
    private static final int MAX_BATCH_ROUND = 3;

    private static final String FLAG_SUMMARY = "AgriSupport::summary";

    /** 同一档位当天最多尝试领取次数：超过即视为服务端硬拒，当天不再打这个接口 */
    private static final int MAX_CLAIM_FAIL = 3;

    private static String claimFailKey(String stageId) {
        return "AgriSupport::claimFail::" + stageId;
    }

    private AgriSupport() {
    }

    /** 完整跑一遍：查 → 领 → 抽 → 再查 → 补领。 */
    public static void execute() {
        try {
            JSONObject first = query();
            if (first == null) {
                return;
            }
            int valueBefore = personalInt(first, "supportAgriValue");
            int claimedBefore = claimAll(first);

            int[] drawResult = draw(first);
            int drawnTimes = drawResult[0];
            int drawnManure = drawResult[1];

            JSONObject last = first;
            int claimedAfter = 0;
            if (drawnTimes > 0 || claimedBefore > 0) {
                JSONObject again = query();
                if (again != null) {
                    last = again;
                    claimedAfter = claimAll(again);
                }
            }

            boolean acted = drawnTimes > 0 || claimedBefore > 0 || claimedAfter > 0;
            if (acted || !Status.hasFlagToday(FLAG_SUMMARY)) {
                Status.flagToday(FLAG_SUMMARY);
                int valueAfter = personalInt(last, "supportAgriValue");
                String stage = personalString(last, "currentStageId");
                int available = personalInt(last, "availableDrawTimes");
                StringBuilder sb = new StringBuilder("芭芭农场🤝助农[值").append(valueBefore);
                if (valueAfter != valueBefore) {
                    sb.append("→").append(valueAfter);
                }
                sb.append("][阶段").append(stageLabel(stage)).append("]");
                if (drawnTimes > 0) {
                    sb.append("#抽奖[").append(drawnTimes).append("次]");
                    if (drawnManure > 0) {
                        sb.append("#获肥[").append(drawnManure).append("g]");
                    }
                }
                sb.append("#剩余[").append(available).append("]");
                Log.farm(sb.toString());
            }
        } catch (Throwable t) {
            Log.err(TAG, "execute err:", t);
        }
    }

    /** 查询进度；失败只报当日首次，避免每轮都刷 */
    private static JSONObject query() {
        try {
            String res = AntOrchardRpcCall.querySupportAgriActivity(PERIOD_ID);
            if (res == null || res.isEmpty()) {
                if (!Status.hasFlagToday("AgriSupport::queryNull")) {
                    Status.flagToday("AgriSupport::queryNull");
                    Log.error("助农行动查询失败：无返回");
                }
                return null;
            }
            JSONObject jo = new JSONObject(res);
            JSONObject info = jo.optJSONObject("supportAgriInfo");
            if (info == null) {
                info = jo;
            }
            if (info.optJSONObject("activity") == null && info.optJSONObject("personal") == null) {
                if (!Status.hasFlagToday("AgriSupport::queryFail")) {
                    Status.flagToday("AgriSupport::queryFail");
                    Log.error("助农行动查询失败：" + brief(res));
                }
                return null;
            }
            return info;
        } catch (Throwable t) {
            Log.err(TAG, "query err:", t);
            return null;
        }
    }

    /** 逐档领取，服务端一次只认一个 stageId，按返回顺序撸 */
    private static int claimAll(JSONObject res) {
        int claimed = 0;
        try {
            JSONObject personal = res.optJSONObject("personal");
            if (personal == null) {
                return 0;
            }
            JSONArray stages = personal.optJSONArray("stages");
            if (stages == null) {
                return 0;
            }
            for (int i = 0; i < stages.length(); i++) {
                if (OrchardRequestGate.isStopped()) {
                    break;
                }
                JSONObject stage = stages.optJSONObject(i);
                if (stage == null || !stage.optBoolean("claimable")) {
                    continue;
                }
                String stageId = stage.optString("stageId");
                if (stageId.isEmpty()) {
                    continue;
                }
                // 服务端连续硬拒（如 400000051「领取失败，请联系客服处理~」）的档位当天不再试：
                // 阶段状态不刷新，每小时一轮会把同几个失败请求重复打十几次
                if (Status.getIntFlagToday(claimFailKey(stageId)) >= MAX_CLAIM_FAIL) {
                    continue;
                }
                if (claimOne(stageId, stageRewardName(stage))) {
                    claimed++;
                }
                OrchardRequestGate.pause(RandomUtil.nextInt(1200, 2600));
            }
        } catch (Throwable t) {
            Log.err(TAG, "claimAll err:", t);
        }
        return claimed;
    }

    private static boolean claimOne(String stageId, String prizeName) {
        try {
            String res = AntOrchardRpcCall.claimSupportAgriReward(PERIOD_ID, stageId);
            if (res == null || res.isEmpty()) {
                return false;
            }
            JSONObject jo = new JSONObject(res);
            if (!jo.optBoolean("success")) {
                String failKey = claimFailKey(stageId);
                int fails = Status.getIntFlagToday(failKey) + 1;
                Status.setIntFlagToday(failKey, fails);
                // 同一档只在本日第一次失败时留一条，后面由调用方按次数上限停掉
                if (fails == 1) {
                    Log.i(TAG, "claim " + stageId + " 未成功：" + brief(res));
                }
                return false;
            }
            boolean received = false;
            JSONArray receipts = jo.optJSONArray("itemReceipts");
            if (receipts != null && receipts.length() > 0) {
                JSONObject receipt = receipts.optJSONObject(0);
                received = receipt != null && receipt.optBoolean("completed");
            }
            if (received) {
                Log.farm("芭芭农场🤝助农[领取][" + stageLabel(stageId) + "][" + prizeName + "]");
            }
            return received;
        } catch (Throwable t) {
            Log.err(TAG, "claimOne err:", t);
            return false;
        }
    }

    /** 抽奖：按响应里的剩余次数决定连抽几轮 */
    private static int[] draw(JSONObject res) {
        int times = 0;
        int manure = 0;
        try {
            int available = personalInt(res, "availableDrawTimes");
            if (available <= 0) {
                Log.i(TAG, "助农行动本轮无抽奖次数，跳过刮卡");
                return new int[]{0, 0};
            }
            String activityId = DEFAULT_ACTIVITY_ID;
            String sceneCode = DEFAULT_SCENE_CODE;
            JSONObject activity = res.optJSONObject("activity");
            if (activity != null) {
                String id = activity.optString("drawActivityId");
                String scene = activity.optString("drawScene");
                if (!id.isEmpty()) {
                    activityId = id;
                }
                if (!scene.isEmpty()) {
                    sceneCode = scene;
                }
            }

            int round = 0;
            while (available > 0 && round < MAX_BATCH_ROUND) {
                if (OrchardRequestGate.isStopped()) {
                    break;
                }
                round++;
                int batch = Math.min(available, BATCH_MAX);
                String batchRes = AntOrchardRpcCall.batchDrawAgriGoods(activityId, sceneCode, batch);
                if (batchRes == null || batchRes.isEmpty()) {
                    break;
                }
                JSONObject jo = new JSONObject(batchRes);
                if (!"100000000".equals(jo.optString("code"))) {
                    Log.i(TAG, "batchDraw 未成功：" + brief(batchRes));
                    break;
                }
                int okCount = 0;
                int roundManure = 0;
                StringBuilder prizeLine = new StringBuilder();
                JSONArray list = jo.optJSONArray("drawResultList");
                if (list != null) {
                    for (int i = 0; i < list.length(); i++) {
                        if (OrchardRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject item = list.optJSONObject(i);
                        if (item == null) {
                            continue;
                        }
                        JSONObject prize = item.optJSONObject("prizeVO");
                        if (prize == null) {
                            continue;
                        }
                        okCount++;
                        roundManure += prizeManure(prize);
                        String label = prizeLabel(prize);
                        if (!label.isEmpty()) {
                            if (prizeLine.length() > 0) {
                                prizeLine.append("+");
                            }
                            prizeLine.append(label);
                        }
                    }
                }
                times += okCount;
                manure += roundManure;
                if (okCount > 0) {
                    String head = okCount > 1 ? okCount + "连抽" : "抽奖";
                    Log.farm("芭芭农场🤝助农[" + head + "][" + (prizeLine.length() > 0 ? prizeLine : "未知奖品") + "]");
                }
                int balance = drawBalance(jo);
                if (balance >= 0) {
                    available = balance;
                } else {
                    available -= okCount;
                }
                if (okCount == 0) {
                    break;
                }
                OrchardRequestGate.pause(RandomUtil.nextInt(2500, 4500));
            }
        } catch (Throwable t) {
            Log.err(TAG, "draw err:", t);
        }
        return new int[]{times, manure};
    }

    private static int drawBalance(JSONObject jo) {
        JSONObject asset = jo.optJSONObject("drawAsset");
        if (asset != null) {
            if (asset.has("blance")) {
                return asset.optInt("blance", -1);
            }
            if (asset.has("balance")) {
                return asset.optInt("balance", -1);
            }
        }
        return -1;
    }

    private static int prizeManure(JSONObject prize) {
        int count = toInt(prize.optString("decideAwardCount"), 0);
        if (count > 1) {
            return count;
        }
        if (count == 1 && prize.optString("prizeName").contains("肥")) {
            return count;
        }
        return 0;
    }

    private static String prizeLabel(JSONObject prize) {
        String name = prize.optString("prizeName");
        if (name.isEmpty()) {
            return "";
        }
        int count = toInt(prize.optString("decideAwardCount"), 0);
        String label = count > 0 && !name.matches(".*\\d.*") ? name + count : name;
        return label.replaceAll("^肥料(\\d+)$", "$1g").replaceAll("(肥料|肥)$", "g");
    }

    private static String stageRewardName(JSONObject stage) {
        try {
            JSONArray prizes = stage.optJSONArray("prizes");
            if (prizes != null && prizes.length() > 0) {
                JSONObject prize = prizes.optJSONObject(0);
                if (prize != null && prize.optInt("amount", 0) > 0) {
                    return prize.optInt("amount") + "克肥料";
                }
            }
            JSONObject badge = stage.optJSONObject("badge");
            if (badge != null) {
                JSONObject info = badge.optJSONObject("badgeDisplayInfo");
                if (info != null && !info.optString("rewardManureAmount").isEmpty()) {
                    return info.optString("rewardManureAmount") + "克肥料";
                }
            }
        } catch (Throwable ignored) {
        }
        return "成就奖励";
    }

    private static String stageLabel(String stageId) {
        if (stageId == null || stageId.isEmpty()) {
            return "-";
        }
        int idx = stageId.lastIndexOf('_');
        if (idx >= 0 && idx + 1 < stageId.length()) {
            return "Lv." + stageId.substring(idx + 1);
        }
        return stageId;
    }

    private static int personalInt(JSONObject res, String key) {
        JSONObject personal = res.optJSONObject("personal");
        if (personal == null) {
            return 0;
        }
        return personal.optInt(key, 0);
    }

    private static String personalString(JSONObject res, String key) {
        JSONObject personal = res.optJSONObject("personal");
        if (personal == null) {
            return "";
        }
        return personal.optString(key);
    }

    private static int toInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static String brief(String res) {
        if (res == null) {
            return "null";
        }
        return res.length() > 200 ? res.substring(0, 200) + "…" : res;
    }
}
