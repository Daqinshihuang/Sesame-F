package io.github.daqinshihuang.sesame.model.task.antSports;

import java.io.File;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 运动中心（antSports）每日请求预算：按「uid + 北京业务日」落盘到
 * {@code config/<uid>/antsports_daily_budget.json}。
 *
 * <p>复用 {@link MemberActionBudget} 的分类限额、业务日滚动与持久化实现；与会员积分预算
 * （member_daily_budget.json）、金豆夺宝预算（goldenbeans_daily_budget.json）、蚂蚁新村预算
 * （antstall_daily_budget.json）、神奇海洋预算（antocean_daily_budget.json）、神奇物种预算
 * （antdodo_daily_budget.json）各存独立文件，切号按 uid 重建、跨重启保留当日计数、跨北京 0 点自动清零。
 *
 * <p>运动中心原先只有一堆「当日完成/今日风控/今日步数走完」布尔标记（{@code sport::walkLimit}、
 * {@code sport::treasureBoxLimit}、{@code sports::risk1009}、{@code NeverLand::SIGN} …）与
 * {@link SportsHomeCache} 的轮内快照，没有任何跨轮、跨重启的请求上限：行走路线循环、宝箱开箱、
 * 俱乐部训练/抢购、健康岛能量泵与建岛、碎片兑换目录抓取会按轮次反复打接口，多轮调度/多账号下
 * 请求量被放大，一旦触发 1009 连只读查询都会被拦。
 */
public final class SportsBudget {

    /** 每日预算文件名（落在 config/<uid>/ 下） */
    private static final String BUDGET_FILE = "antsports_daily_budget.json";
    /** 预算超限日志的当日去重前缀（按业务日隔离）。 */
    private static final String BUDGET_FLAG_PREFIX = "antSports::budget::";

    private static volatile MemberActionBudget budget;
    private static volatile String budgetUid;

    private SportsBudget() {
    }

    /** 当前 uid 对应的每日预算；切号时按新 uid 重建（落盘目录随 uid 切换）。 */
    public static MemberActionBudget current() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = budget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (SportsBudget.class) {
            if (budget == null || !key.equals(budgetUid)) {
                budgetUid = key;
                final File dir = key.isEmpty() ? null : FileUtil.getUserConfigDirectoryFile(key);
                final File file = dir == null ? null : new File(dir, BUDGET_FILE);
                budget = new MemberActionBudget(new MemberActionBudget.Store() {
                    @Override
                    public String read() {
                        return file == null ? "" : FileUtil.readFromFile(file);
                    }

                    @Override
                    public void write(String content) {
                        if (file != null) {
                            if (!FileUtil.write2File(content, file)) {
                                io.github.daqinshihuang.sesame.util.Log.error("写盘失败: " + file.getAbsolutePath());
                            }
                        }
                    }
                }, key, System.currentTimeMillis());
            }
            return budget;
        }
    }

    /** 占用一次每日额度；超限按分类只记一次日志，避免每轮刷屏。 */
    public static boolean consume(String category) {
        MemberActionBudget b = current();
        long now = System.currentTimeMillis();
        boolean ok = b.tryConsume(category, now);
        if (!ok) {
            String flag = SportsClock.dayScoped(BUDGET_FLAG_PREFIX + category, now);
            if (!Status.hasFlagToday(flag)) {
                Status.flagToday(flag);
                Log.record("运动中心⏭️今日请求已达上限[" + MemberActionBudget.label(category) + "/"
                        + b.limit(category) + "]，跳过");
            }
        }
        return ok;
    }

    /** 业务日切换时对齐（每轮开头由请求闸门调用）。 */
    public static void roll() {
        current().roll(System.currentTimeMillis());
    }
}
