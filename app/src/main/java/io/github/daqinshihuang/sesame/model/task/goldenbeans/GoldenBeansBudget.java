package io.github.daqinshihuang.sesame.model.task.goldenbeans;

import java.io.File;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 金豆夺宝每日请求预算：按「uid + 北京业务日」落盘到 {@code config/<uid>/goldenbeans_daily_budget.json}。
 *
 * <p>复用 {@link MemberActionBudget} 的分类限额、业务日滚动与持久化实现；与会员积分预算分开存文件，
 * 切号按 uid 重建、跨重启保留当日计数，跨北京 0 点自动清零。
 *
 * <p>金豆夺宝原先只有当日布尔标记，没有跨轮/跨重启的请求上限：任务失败、乐园状态回环、
 * 商城未落单重试时，同一批接口会按调度轮次重新累计请求，多账号与长时间挂机时请求量被放大。
 */
public final class GoldenBeansBudget {

    /** 每日预算文件名（落在 config/<uid>/ 下） */
    private static final String BUDGET_FILE = "goldenbeans_daily_budget.json";

    private static volatile MemberActionBudget budget;
    private static volatile String budgetUid;

    private GoldenBeansBudget() {
    }

    /** 当前 uid 对应的每日预算；切号时按新 uid 重建（落盘目录随 uid 切换）。 */
    public static MemberActionBudget current() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = budget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (GoldenBeansBudget.class) {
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
        boolean ok = b.tryConsume(category, System.currentTimeMillis());
        if (!ok && !GoldenBeansSupport.hasFlagToday("goldenBeans::budget::" + category)) {
            GoldenBeansSupport.flagToday("goldenBeans::budget::" + category);
            Log.record("金豆⏭️今日请求已达上限[" + MemberActionBudget.label(category) + "/"
                    + b.limit(category) + "]，跳过");
        }
        return ok;
    }

    /** 业务日切换时对齐（每轮开头由请求闸门调用）。 */
    public static void roll() {
        current().roll(System.currentTimeMillis());
    }
}
