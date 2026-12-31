package io.github.daqinshihuang.sesame.model.task.protectEcology;

import java.io.File;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberClock;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 保护生态（protectEcology）每日请求预算：按「uid + 北京业务日」落盘到
 * {@code config/<uid>/protect_daily_budget.json}。
 *
 * <p>复用 {@link MemberActionBudget} 的分类限额、业务日滚动与持久化实现；与会员积分、金豆夺宝、
 * 芝麻粒、蚂蚁新村、神奇海洋、神奇物种、蚂蚁运动、体育乐游记、蚂蚁庄园、芭芭农场、蚂蚁森林、
 * 绿色经营、读书听书各存独立文件，切号按 uid 重建、跨重启保留当日计数、跨北京 0 点自动清零。
 *
 * <p>保护生态原先只有条目级 {@link ProtectLoopGuard} 的 80 次轮内预算与保护地次数配额
 * {@link ProtectDailyQuota}，没有按接口族的每日上限：合种逐条查询/浇水/排行、森林与保护地
 * 逐项目 query+exchange 循环（护林员单项目最高 30 次）、碳中和与 PK 古树逐级助力和浇水、
 * 海洋逐海滩查询与兑换；多轮调度或服务端 certCount 滞后时会按轮次放大；一旦命中风控（1009），
 * 连列表查询都会被一起拦。
 */
public final class ProtectEcologyBudget {

    /** 每日预算文件名（落在 config/<uid>/ 下）。 */
    private static final String BUDGET_FILE = "protect_daily_budget.json";
    /** 预算超限日志的当日去重前缀（按业务日隔离）。 */
    private static final String BUDGET_FLAG_PREFIX = "protect::budget::";

    private static volatile MemberActionBudget budget;
    private static volatile String budgetUid;

    private ProtectEcologyBudget() {
    }

    /** 当前 uid 对应的每日预算；切号时按新 uid 重建（落盘目录随 uid 切换）。 */
    public static MemberActionBudget current() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = budget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (ProtectEcologyBudget.class) {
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
                Log.record("生态保护⏭️今日请求已达上限[" + MemberActionBudget.label(category) + "/"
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
