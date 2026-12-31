package io.github.daqinshihuang.sesame.model.task.sesameSports;

import java.io.File;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberClock;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 体育乐游记（sesameSports，alisports dog 活动）每日请求预算：按「uid + 北京业务日」落盘到
 * {@code config/<uid>/sesamesports_daily_budget.json}。
 *
 * <p>复用 {@link MemberActionBudget} 的分类限额、业务日滚动与持久化实现；与会员积分预算
 * （member_daily_budget.json）、金豆夺宝、蚂蚁新村、神奇海洋、神奇物种、蚂蚁运动各存独立文件，
 * 切号按 uid 重建、跨重启保留当日计数、跨北京 0 点自动清零。
 *
 * <p>乐游记原先没有任何请求上限：单轮 {@code forward} 可循环 200 次（硬顶 2000）、任务中心
 * 逐条 preDone/backward/done/刷新、天天开蚌/挖矿/刮刮乐每轮各打一遍，多轮调度下会按轮次放大；
 * 一旦触发 alisports 侧限流，连 {@code obtainPlayState} / {@code index} 都会被一起拒。
 */
public final class SesameSportsBudget {

    /** 每日预算文件名（落在 config/<uid>/ 下）。 */
    private static final String BUDGET_FILE = "sesamesports_daily_budget.json";
    /** 预算超限日志的当日去重前缀（按业务日隔离）。 */
    private static final String BUDGET_FLAG_PREFIX = "sesameSports::budget::";

    private static volatile MemberActionBudget budget;
    private static volatile String budgetUid;

    private SesameSportsBudget() {
    }

    /** 当前 uid 对应的每日预算；切号时按新 uid 重建（落盘目录随 uid 切换）。 */
    public static MemberActionBudget current() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = budget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (SesameSportsBudget.class) {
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
            String flag = MemberClock.dayScoped(BUDGET_FLAG_PREFIX + category, now);
            if (!Status.hasFlagToday(flag)) {
                Status.flagToday(flag);
                Log.record("体育乐游记⏭️今日请求已达上限[" + MemberActionBudget.label(category) + "/"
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
