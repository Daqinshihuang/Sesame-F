/*
 * ===== Sesame-F 能力融合 =====
 * 本文件移植自上游：Sesame-GR (Dragon813)
 * 原包名：见对应上游仓库（已隔离）
 * 现包名：io.github.daqinshihuang.sesame
 * 说明：保留上游版权与原有能力，仅统一包名、导入与兼容接口。
 */
package io.github.daqinshihuang.sesame.model.task.antOrchard;

import android.content.Intent;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import io.github.daqinshihuang.sesame.entity.AlipayOrchardSeed;
import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.hook.Toast;
import io.github.daqinshihuang.sesame.mtop.bridge.MtopCaller;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.MessageUtil;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.TimeUtil;

/**
 * 芭芭农场自动收获+自动种植: 果树可兑换时静默拉取种成记录并兜底打开兑换页面, 随后读取种子列表按配置种植。
 * <p>移植自 GR（Dragon813/Sesame-GR）：收获走 mtop.tmall.farm.commonapi.get（plantTree.showFruitList），
 * 失败兜底拉起兑换页；种植走 com.alipay.antfarm.orchardSeedList / orchardSelectSeed。</p>
 * <p>种子来源两种（2026-12-21 新增）：
 * <ul>
 *     <li>淘宝途径（默认）：自动选种子列表里第一个有库存的种子；</li>
 *     <li>支付宝种子：按配置勾选的种子优先级种植（如苹果、梨子、柠檬…），未勾选则跳过。</li>
 * </ul>
 */
public class AntOrchardAutoHarvest {
    private static final String TAG = "AntOrchardAutoHarvest";
    private static final String LOG_TAG = "农场收获🌳";
    private static final String FLAG_TEAM_PLANT = "orchard::autoPlant::inTeam";
    /** 收获提示每天只弹一次：自动收获每轮都会拉列表，内容没变时反复弹窗等于骚扰 */
    private static final String FLAG_HARVEST_TOAST = "orchard::harvest::toast";
    /** 兜底兑换页每天最多打开一次：静默获取连续失败时，每轮都跳页会一直打断用户当前操作 */
    private static final String FLAG_EXCHANGE_PAGE_OPENED = "orchard::harvest::pageOpened";
    /** 种植提示同样每天只弹一次 */
    private static final String FLAG_PLANT_TOAST = "orchard::plant::toast";

    /** 种子来源：淘宝途径（自动第一个有库存） */
    public static final int SEED_SOURCE_TAOBAO = 0;
    /** 种子来源：支付宝种子（自选列表） */
    public static final int SEED_SOURCE_ALIPAY = 1;

    // 固定兑换链接(静默拉取失败时兜底打开)
    private static final String FIXED_EXCHANGE_URL = "https://pages-fast.m.taobao.com/wow/z/hdwk/farm-ssr/tmfarm-harvest?disableNav=YES&spm=farm";

    private static final Random RANDOM = new Random();

    /* 随机延迟2-5秒, 模拟真人操作节奏 */
    private static int getRandomDelay() {
        return 2000 + RANDOM.nextInt(3001);
    }

    /**
     * 自动收获: 静默拉取种成记录并展示, 失败兜底打开兑换页面, 随后按开关尝试种植（默认淘宝途径）
     *
     * @param enableAutoPlant 是否开启自动种植
     */
    public static boolean harvest(boolean enableAutoPlant) {
        return harvest(enableAutoPlant, SEED_SOURCE_TAOBAO, null);
    }

    /**
     * 自动收获: 静默拉取种成记录并展示, 失败兜底打开兑换页面, 随后按开关与种子来源尝试种植
     *
     * @param enableAutoPlant 是否开启自动种植
     * @param seedSource      种子来源（SEED_SOURCE_TAOBAO / SEED_SOURCE_ALIPAY）
     * @param selectedSeeds   支付宝种子模式下勾选的 seedCode 集合，可空
     */
    public static boolean harvest(boolean enableAutoPlant, int seedSource, Set<String> selectedSeeds) {
        try {
            Log.record(LOG_TAG + "开始自动收获");

            OrchardRequestGate.pause(getRandomDelay());

            Log.record(LOG_TAG + "打开种成记录(执行收获)...");
            String exchangeResp = silentFetchExchange();
            // -1=获取失败；0=没有待兑换；>0=有待兑换次数
            int pending = -1;
            if (exchangeResp != null && exchangeResp.length() > 0) {
                pending = reportExchange(exchangeResp);
            } else {
                Log.i(TAG, "获取数据为空");
            }

            if (pending > 0) {
                // 只有确实有待兑换才打开兑换页，且每天最多一次：
                // 原来静默获取一失败就跳页，一整天每轮都弹，用户体感就是「一直弹兑换页」
                if (OrchardRequestGate.isStopped()) {
                    Log.i(TAG, "闸门已熔断，不跳转兑换页");
                } else if (!Status.hasFlagToday(FLAG_EXCHANGE_PAGE_OPENED)) {
                    Status.flagToday(FLAG_EXCHANGE_PAGE_OPENED);
                    Log.farm(LOG_TAG + "有待兑换" + pending + "次[跳转前台兑换页]");
                    openUrl(FIXED_EXCHANGE_URL);
                    OrchardRequestGate.pause(getRandomDelay());
                } else {
                    Log.farm(LOG_TAG + "待兑换" + pending + "次，今日已跳转过兑换页，不再重复弹出");
                }
            } else if (pending < 0) {
                Log.farm(LOG_TAG + "静默获取失败，跳过跳转兑换页（避免反复弹页）");
            }

            if (enableAutoPlant) {
                autoPlant(seedSource, selectedSeeds);
                Log.farm(LOG_TAG + "自动收获+种植完成");
            } else {
                Log.farm(LOG_TAG + "自动收获完成");
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "harvest err:", t);
            return false;
        }
    }

    /**
     * 自动种植（默认淘宝途径）：读取种子列表, 选第一个有库存的种子种下
     */
    public static boolean autoPlant() {
        return autoPlant(SEED_SOURCE_TAOBAO, null);
    }

    /**
     * 自动种植: 按种子来源选择并种下
     *
     * @param seedSource    0=淘宝途径自动第一个有库存，1=支付宝自选种子
     * @param selectedSeeds 支付宝种子模式下勾选的 seedCode 集合
     */
    public static boolean autoPlant(int seedSource, Set<String> selectedSeeds) {
        if (Status.hasFlagToday(FLAG_TEAM_PLANT)) {
            return false;
        }
        try {
            Log.record(LOG_TAG + "开始自动种植...");

            OrchardRequestGate.pause(getRandomDelay());

            String[] selected = selectSeed(seedSource, selectedSeeds);
            if (selected == null) {
                Log.record(LOG_TAG + "无可用种子库存，跳过种植");
                return false;
            }

            String seedCode = selected[0];
            String seedName = selected[1];
            if (seedSource == SEED_SOURCE_ALIPAY) {
                Log.record(LOG_TAG + "支付宝种子选用: " + seedName);
            } else {
                Log.record(LOG_TAG + "淘宝途径默认选第一个有库存种子: " + seedName);
            }

            OrchardRequestGate.pause(getRandomDelay());

            String result = AntOrchardRpcCall.orchardSelectSeed(seedCode);
            JSONObject jo = new JSONObject(result);

            if (isAlreadyInTeam(jo)) {
                Status.flagToday(FLAG_TEAM_PLANT);
                Log.farm(LOG_TAG + "当前为合种账号，今日不再单独种植");
                return false;
            }
            if (MessageUtil.checkResultCode(TAG, jo) && jo.optBoolean("success", false)) {
                Log.farm(LOG_TAG + "种植" + seedName + "成功");
                // 同一天只提示一次：有的账号当天会多次走到这里，重复弹「已种植」很吵
                if (!Status.hasFlagToday(FLAG_PLANT_TOAST)) {
                    Status.flagToday(FLAG_PLANT_TOAST);
                    Toast.show("芭芭农场已种植: " + seedName);
                }
                return true;
            } else {
                String desc = jo.optString("resultDesc", "未知错误");
                if (desc.contains("已经领养了一个种子")) {
                    // 已经有在种的果树：不是失败，当天不再反复选种（日志里曾一天刷 55 次）
                    Status.flagToday(FLAG_PLANT_TOAST);
                    Log.farm(LOG_TAG + "已有在种种子[" + seedName + "]，今日不再重复种植");
                    return true;
                }
                Log.farm(LOG_TAG + "失败[" + seedName + "][" + desc + "]");
                return false;
            }
        } catch (Throwable t) {
            Log.err(TAG, "autoPlant err:", t);
            return false;
        }
    }

    static boolean isAlreadyInTeam(JSONObject response) {
        return "AlreadyInTeamError".equals(response.optString("orchardResultCode"))
                || "H54".equals(response.optString("resultCode"));
    }

    /**
     * 读取种子列表并按来源选种子
     *
     * @return {seedCode, seedName}, 无可用种子返回null
     */
    public static String[] selectSeed(int seedSource, Set<String> selectedSeeds) {
        try {
            String result = AntOrchardRpcCall.orchardSeedList();
            JSONObject jo = new JSONObject(result);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return null;
            }

            JSONObject taobaoData = null;
            Object tdRaw = jo.opt("taobaoData");
            if (tdRaw instanceof JSONObject) {
                taobaoData = (JSONObject) tdRaw;
            } else if (tdRaw instanceof String && !((String) tdRaw).isEmpty()) {
                // 实测服务端把 taobaoData 作为 JSON 字符串返回
                taobaoData = new JSONObject((String) tdRaw);
            }
            if (taobaoData == null) {
                Log.record(LOG_TAG + "种子列表缺少 taobaoData，跳过种植");
                return null;
            }
            JSONArray seedList = taobaoData.optJSONArray("seedList");
            JSONArray unlimitList = taobaoData.optJSONArray("unlimitSeedList");
            if (seedList == null && unlimitList == null) {
                Log.record(LOG_TAG + "种子列表为空，跳过种植");
                return null;
            }

            Map<String, JSONObject> seedMap = new HashMap<>();
            collectSeeds(seedMap, seedList);
            collectSeeds(seedMap, unlimitList);

            if (seedSource == SEED_SOURCE_ALIPAY) {
                return selectAlipaySeed(seedMap, selectedSeeds);
            }
            return selectTaobaoSeed(seedList, unlimitList);
        } catch (Throwable t) {
            Log.i(TAG, "selectSeed err:");
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    /**
     * 保留旧入口：淘宝途径自动选第一个有库存的种子
     */
    public static String[] selectFirstSeed() {
        return selectSeed(SEED_SOURCE_TAOBAO, null);
    }

    private static void collectSeeds(Map<String, JSONObject> seedMap, JSONArray list) {
        if (list == null || seedMap == null) {
            return;
        }
        for (int i = 0; i < list.length(); i++) {
            if (OrchardRequestGate.isStopped()) {
                break;
            }
            JSONObject seed = list.optJSONObject(i);
            if (seed == null) {
                continue;
            }
            String code = seed.optString("seedCode", "");
            if (!code.isEmpty() && !seedMap.containsKey(code)) {
                seedMap.put(code, seed);
            }
        }
    }

    /** 淘宝途径：先 seedList 再 unlimitSeedList，取第一个有库存的 */
    private static String[] selectTaobaoSeed(JSONArray seedList, JSONArray unlimitList) {
        List<String> options = new ArrayList<>();
        String[] first = null;
        for (JSONArray list : new JSONArray[]{seedList, unlimitList}) {
            if (OrchardRequestGate.isStopped()) {
                break;
            }
            if (list == null) {
                continue;
            }
            for (int i = 0; i < list.length(); i++) {
                if (OrchardRequestGate.isStopped()) {
                    break;
                }
                JSONObject seed = list.optJSONObject(i);
                if (seed == null || !seed.optBoolean("hasInventory", false)) {
                    continue;
                }
                String seedCode = seed.optString("seedCode");
                String seedName = seed.optString("seedTitle");
                if (seedCode == null || seedCode.length() == 0) {
                    continue;
                }
                if (!options.contains(seedName)) {
                    options.add(seedName);
                }
                if (first == null) {
                    first = new String[]{seedCode, seedName};
                }
            }
            if (first != null) {
                break;
            }
        }
        if (options.isEmpty()) {
            Log.record(LOG_TAG + "可选种子为空(均无库存)");
        } else {
            Log.record(LOG_TAG + "可选种子" + formatOptions(options));
        }
        return first;
    }

    /** 支付宝种子：按自选优先级找第一个有库存的 */
    private static String[] selectAlipaySeed(Map<String, JSONObject> seedMap, Set<String> selectedSeeds) {
        if (selectedSeeds == null || selectedSeeds.isEmpty()) {
            Log.record(LOG_TAG + "未勾选支付宝种子，跳过种植");
            return null;
        }
        List<String> available = new ArrayList<>();
        String[] picked = null;
        for (AlipayOrchardSeed seed : AlipayOrchardSeed.getList()) {
            if (OrchardRequestGate.isStopped()) {
                break;
            }
            if (!selectedSeeds.contains(seed.getId())) {
                continue;
            }
            JSONObject data = seedMap.get(seed.getId());
            if (data == null) {
                continue;
            }
            String title = data.optString("seedTitle", "");
            if (title.isEmpty()) {
                title = seed.getName();
            }
            if (!data.optBoolean("hasInventory", false)) {
                Log.i(TAG, "支付宝种子[" + title + "]无库存");
                continue;
            }
            available.add(title);
            if (picked == null) {
                picked = new String[]{seed.getId(), title};
            }
        }
        if (available.isEmpty()) {
            Log.record(LOG_TAG + "所选支付宝种子均无库存");
        } else {
            Log.record(LOG_TAG + "所勾选的支付宝种子可种" + formatOptions(available));
        }
        return picked;
    }

    private static String formatOptions(List<String> options) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < options.size(); i++) {
            if (OrchardRequestGate.isStopped()) {
                break;
            }
            if (i > 0) {
                sb.append("、");
            }
            sb.append(options.get(i));
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * 解析静默返回, 输出最新一条待兑换记录详情及累计种成/待兑换次数
     *
     * @return -1=获取失败；0=没有待兑换；>0=待兑换次数（调用方据此决定是否打开兜底兑换页）
     */
    private static int reportExchange(String resp) {
        try {
            JSONObject jo = new JSONObject(resp);
            JSONObject data = jo.optJSONObject("data");
            if (data == null || !"OK".equals(data.optString("code"))) {
                Log.record(LOG_TAG + "获取失败[code=" + (data == null ? "null" : data.optString("code"))
                        + "][desc=" + (data == null ? "" : data.optString("resultDesc")) + "]");
                return -1;
            }
            JSONObject model = data.optJSONObject("model");
            if (model == null) {
                Log.record(LOG_TAG + "获取失败[无 model]");
                return -1;
            }
            JSONObject acc = model.optJSONObject("accumulateTimes");
            JSONArray records = model.optJSONArray("grownUpRecords");
            int unExchange = 0;
            if (acc != null) {
                unExchange = Math.max(0, acc.optInt("unExchangeTimes", 0));
                String detail = "";
                if (records != null) {
                    for (int i = 0; i < records.length(); i++) {
                        if (OrchardRequestGate.isStopped()) {
                            break;
                        }
                        JSONObject r = records.optJSONObject(i);
                        if (r != null && "UNEXCHANGED".equals(r.optString("status"))) {
                            detail = r.optString("title", "") + "已种成，用时"
                                    + r.optInt("grownUpConsumeDays", -1) + "天（"
                                    + r.optString("plantTime", "") + "）；";
                            break;
                        }
                    }
                }
                String summary = detail + "累计" + acc.optInt("grownUpTimes", -1)
                        + "次，待兑换" + acc.optInt("unExchangeTimes", -1) + "次";
                Log.farm(LOG_TAG + summary);
                // 有待兑换才提示，且每天最多一次：否则每轮自动收获都会弹同一句「已种成」
                if (unExchange > 0 && !Status.hasFlagToday(FLAG_HARVEST_TOAST)) {
                    Status.flagToday(FLAG_HARVEST_TOAST);
                    Toast.show("芭芭农场已收获: " + summary);
                }
            }
            if (records != null) {
                return unExchange;
            }
            Log.record(LOG_TAG + "获取失败[无种成记录]");
            return -1;
        } catch (Throwable t) {
            Log.i(TAG, "reportExchange err: " + t);
            return -1;
        }
    }

    /**
     * 静默拉取兑换列表(不走页面, 直接 mtop), 失败返回 null
     */
    private static String silentFetchExchange() {
        // MTOP 通道同样走农场闸门：收获列表按农场分类计预算、同 key 限次、失败登记与节拍等待
        final String api = "mtop.tmall.farm.commonapi.get";
        if (!OrchardRequestGate.allow(api, io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget.CAT_ORCHARD_HARVEST)) {
            return null;
        }
        try {
            String data = "{\"bizParam\":\"{}\",\"bizType\":\"plantTree.showFruitList\"}";
            String resp = MtopCaller.call(ApplicationHook.getClassLoader(), api, data);
            OrchardRequestGate.record(resp);
            OrchardRequestGate.sleep();
            return resp;
        } catch (Throwable t) {
            OrchardRequestGate.recordFailure();
            Log.i(TAG, "silentFetchExchange err: " + t);
            OrchardRequestGate.sleep();
            return null;
        }
    }

    /**
     * 打开兑换链接, 触发收获(兜底方案)
     */
    private static void openUrl(String url) {
        try {
            if (!url.startsWith("alipays://")) {
                url = "alipays://platformapi/startapp?appId=68687599&url=" + url;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ApplicationHook.getContext().startActivity(intent);
        } catch (Throwable t) {
            Log.i(TAG, "openUrl err: " + t);
        }
    }
}
