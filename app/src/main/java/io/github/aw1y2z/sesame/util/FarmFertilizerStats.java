package io.github.aw1y2z.sesame.util;

import io.github.aw1y2z.sesame.util.idMap.UserIdMap;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 农场肥料收益汇总：按账号累计「本轮」获得的肥料（克），整轮任务结束时输出一行汇总。
 * <p>为什么单独记：肥料来源很散（签到、礼包、任务、砸蛋、刮刮乐、庄园小鸡、新村…），
 * 各自散落在分类日志里；一轮跑完想知道「这个账号这一轮一共拿到多少肥料」，
 * 只能翻十几行日志心算，故集中累计、轮末汇总。
 * <p>只统计收益，不统计施肥消耗（消耗是支出，与「获取」无关）。
 * <p>按账号简称分桶：多账号轮转时各自算各自的，轮末一次输出全部账号。
 */
public final class FarmFertilizerStats {

    /** 账号简称 → [累计克数, 获得次数] */
    private static final Map<String, int[]> ROUND_GAINS = new LinkedHashMap<>();

    private FarmFertilizerStats() {
    }

    /**
     * 收益归属的账号标签。
     * <p>必须用全局当前账号而不是 {@code Log.currentAccountLabel()}：那是线程级标签，
     * 收益记在任务线程、汇总在农场模块线程，两个线程的标签不一致时桶会记错账号、
     * 汇总 remove 不到——表现为只有碰巧标签对上的账号有汇总，其余账号收益凭空消失。
     * 任务串行执行、汇总也在同账号的模块里发生，全局当前账号两边取值一致。
     */
    private static String accountLabel() {
        String label = UserIdMap.getCurrentMaskName();
        return StringUtil.isEmpty(label) ? "当前账号" : label;
    }

    /** 记一笔肥料收益（克）；非正数忽略 */
    public static synchronized void add(int grams) {
        if (grams <= 0) {
            return;
        }
        String label = accountLabel();
        int[] gain = ROUND_GAINS.get(label);
        if (gain == null) {
            gain = new int[2];
            ROUND_GAINS.put(label, gain);
        }
        gain[0] += grams;
        gain[1]++;
    }

    /**
     * 从奖品结构里取肥料克数并记一笔：奖品名含「肥」且带 {@code decideAwardCount} 时才记。
     * <p>抽奖类奖品结构不统一（有的只有 prizeNum），取不到就跳过，不猜。
     */
    public static void addFromPrize(JSONObject prizeVO) {
        try {
            if (prizeVO == null) {
                return;
            }
            String prizeName = prizeVO.optString("prizeName", "");
            if (!prizeName.contains("肥")) {
                return;
            }
            String decided = prizeVO.optString("decideAwardCount", "");
            if (decided.isEmpty()) {
                return;
            }
            add(Integer.parseInt(decided.trim()));
        } catch (Throwable ignored) {
            // 数量不是纯数字时跳过，不影响主流程
        }
    }

    /**
     * 当前账号的农场模块结束时：输出该账号本轮肥料汇总并清零。
     * <p>庄园小鸡、蚂蚁新村等来源也并入同一账号的桶，只要农场模块跑过就会一并输出；
     * 没有收益时不输出。
     */
    public static synchronized void logAccountSummary() {
        String label = accountLabel();
        int[] gain = ROUND_GAINS.remove(label);
        if (gain == null) {
            return;
        }
        String text = "农场肥料汇总📊[" + label + "本轮获得:" + gain[0] + "g/" + gain[1] + "次]";
        // 运行日志与农场分类日志各写一份：轮末汇总要看全貌时不必切分类页
        Log.record(text);
        Log.farm(text);
    }
}
