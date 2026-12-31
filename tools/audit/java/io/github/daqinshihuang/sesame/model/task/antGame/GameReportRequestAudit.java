package io.github.daqinshihuang.sesame.model.task.antGame;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 外网游戏上报请求治理接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antGame.GameReportRequestAudit <repoRoot>}
 *
 * <p>检查每日上报预算、按 appId 熔断、随机源收敛、抓包重放与平台行为事件入口是否已接入。
 * 未接入基线应 0/8；按本轮接入后 8/8。
 */
public final class GameReportRequestAudit {

    private GameReportRequestAudit() {
    }

    public static final class Check {
        public final String name;
        public final boolean pass;
        public final String detail;

        Check(String name, boolean pass, String detail) {
            this.name = name;
            this.pass = pass;
            this.detail = detail;
        }
    }

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antGame/";
    private static final String BUDGET = J + "GameReportBudget.java";
    private static final String PACER = J + "GameReportPacer.java";
    private static final String TASK = J + "GameTask.java";
    private static final String PLAYER = J + "GameSpecPlayer.java";
    private static final String EVENT = "app/src/main/java/io/github/daqinshihuang/sesame/util/GameEventReporter.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String pacer = read(repoRoot, PACER);
        String task = read(repoRoot, TASK);
        String player = read(repoRoot, PLAYER);
        String event = read(repoRoot, EVENT);

        out.add(new Check("每日上报预算类存在（单游戏/全局上限与最小间隔）",
                budget.contains("DEFAULT_PER_GAME_DAILY") && budget.contains("DEFAULT_GLOBAL_DAILY")
                        && budget.contains("DEFAULT_MIN_INTERVAL_MS")
                        && budget.contains("public synchronized boolean tryConsume(")
                        && budget.contains("public synchronized long delayBefore(")
                        && budget.contains("public synchronized void markRequest("),
                "上报只受本次 eggCount 约束，重跑/切号/重启后从零再打外部游戏服"));

        out.add(new Check("预算按账号落盘 game_report_budget.json，切号重建",
                task.contains("game_report_budget.json")
                        && task.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && task.contains("private static GameReportBudget budget()")
                        && task.contains("key.equals(budgetUid)"),
                "预算未按 uid 落盘/隔离，进程重启或切号会串用计数"));

        out.add(new Check("异步 report 与同步 reportSync 均在请求前扣预算",
                count(task, "budget().tryConsume(appId, now)") >= 2
                        && count(task, "budget().delayBefore(appId, now)") >= 2
                        && count(task, "budget().markRequest(appId,") >= 2,
                "两条上报链路未统一限额，异步入口会绕过预算"));

        out.add(new Check("按 appId 连续失败熔断，冷却后半开试探",
                pacer.contains("public synchronized boolean allows(")
                        && pacer.contains("public synchronized void record(")
                        && count(task, "PACER.allows(appId,") >= 2
                        && count(task, "PACER.record(appId,") >= 2,
                "外部游戏服故障/风控后每轮仍继续登录上报，没有熔断"));

        out.add(new Check("抓包重放入口同样接入预算与熔断",
                player.contains("private static final GameReportPacer PACER")
                        && player.contains("PACER.allows(spec.appId,")
                        && player.contains("PACER.record(spec.appId,")
                        && player.contains("budget().tryConsume(spec.appId, now)")
                        && player.contains("budget().delayBefore(spec.appId, now)")
                        && player.contains("budget().markRequest(spec.appId,"),
                "GameSpecPlayer 绕过预算与熔断，抓包重放会成为无限上报后门"));

        out.add(new Check("随机源收敛为静态 RANDOM 且延时统一走 Pacer 口径",
                task.contains("private static final Random RANDOM = new Random()")
                        && task.contains("GameReportPacer.randomDelayMs(RANDOM, 1000, 3000)")
                        && count(task, "new Random()") == 1
                        && player.contains("private static final Random RANDOM = new Random()")
                        && count(player, "new Random()") == 1,
                "循环内反复 new Random()，且固定 1–3s 延时与熔断退避口径不统一"));

        out.add(new Check("预算与熔断失败不吞异常、日志可观测上限触发",
                task.contains("今日上报已达上限")
                        && task.contains("连续失败熔断中")
                        && player.contains("今日上报已达上限")
                        && player.contains("连续失败熔断中")
                        && budget.contains("public synchronized void roll(long nowMillis)"),
                "限额/熔断触发无日志，线上无法确认是预算还是风控导致提前结束"));

        out.add(new Check("平台行为事件复用同一游戏预算、节拍与熔断",
                task.contains("public static GameReportResultPolicy.Outcome reportGameEventRpc(")
                        && event.contains("GameTask.reportGameEventRpc(appId, method,")
                        && !event.contains("ApplicationHook.requestString("),
                "GameEventReporter 直接调用 ApplicationHook，行为事件序列可绕过预算、最小间隔与连续失败熔断"));

        return out;
    }

    private static String read(String repoRoot, String relative) {
        try {
            File f = new File(repoRoot, relative);
            if (!f.isFile()) {
                return "";
            }
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static int count(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) {
                return count;
            }
            count++;
            from = idx + needle.length();
        }
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int passed = 0;
        for (Check c : checks) {
            if (c.pass) passed++;
            System.out.println((c.pass ? "PASS " : "FAIL ") + c.name + (c.pass ? "" : " :: " + c.detail));
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
    }
}
