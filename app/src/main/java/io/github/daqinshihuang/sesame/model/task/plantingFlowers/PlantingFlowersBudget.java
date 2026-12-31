package io.github.daqinshihuang.sesame.model.task.plantingFlowers;

import java.io.File;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberClock;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.Status;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 种花大作战（{@code plantingFlowers/PlantingFlowers}）每日请求预算：
 * 按「uid + 北京业务日」落盘到 {@code config/<uid>/planting_flowers_daily_budget.json}。
 *
 * <p>复用 {@link MemberActionBudget} 的分类限额、业务日滚动与持久化实现；与其它模块预算分文件。
 * 种花大作战是第三方小程序直连 HTTP（{@code PlantingFlowersRpcCall.requestRaw}）：登录会话、
 * 任务/活动查询、签到/领奖/浇水/助力等 20+ 个接口此前只有「非法访问」当日停止标记与 8 处固定
 * {@code TimeUtil.sleep}，没有统一每日预算、节拍、同 key 上限与连续失败/风控熔断。
 */
public final class PlantingFlowersBudget {

    /** 每日预算文件名（落在 config/<uid>/ 下）。 */
    private static final String BUDGET_FILE = "planting_flowers_daily_budget.json";
    /** 预算超限日志的当日去重前缀（按业务日隔离）。 */
    private static final String BUDGET_FLAG_PREFIX = "planting::budget::";

    private static volatile MemberActionBudget budget;
    private static volatile String budgetUid;

    private PlantingFlowersBudget() {
    }

    /** 当前 uid 对应的每日预算；切号时按新 uid 重建（落盘目录随 uid 切换）。 */
    public static MemberActionBudget current() {
        String uid = UserIdMap.getCurrentUid();
        String key = uid == null ? "" : uid.trim();
        MemberActionBudget b = budget;
        if (b != null && key.equals(budgetUid)) {
            return b;
        }
        synchronized (PlantingFlowersBudget.class) {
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
                Log.record("种花大作战⏭️今日请求已达上限[" + MemberActionBudget.label(category) + "/"
                        + b.limit(category) + "]，跳过");
            }
        }
        return ok;
    }

    /** 业务日滚动（新的一天重置配额）。 */
    public static void roll() {
        current().roll(System.currentTimeMillis());
    }
}
