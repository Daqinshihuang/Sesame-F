package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员（antMember）剩余子模块（炼金 / 金豆夺宝 / 游戏中心 / 小游戏上报）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberRemainingRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：子模块共用闸门、17 类新增每日预算、炼金/金豆、游戏中心与 P2E 主循环、
 * 小游戏厂商上报的节拍/熔断/去重/固定等待清除。未改基线应 0/12；按本轮接入后 12/12。
 */
public final class MemberRemainingRequestAudit {

    private MemberRemainingRequestAudit() {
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

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String BUDGET = J + "MemberActionBudget.java";
    private static final String GATE = J + "MemberRequestGate.java";
    private static final String ALCHEMY = J + "SesameAlchemy.java";
    private static final String GAME = J + "GameCenter.java";
    private static final String REPORTER = J + "GameCenterMiniGameReporter.java";
    private static final String GATE_TEST = T + "MemberRequestGateTest.java";
    private static final String AUDIT_TEST = T + "MemberRemainingRequestAuditTest.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String gate = read(repoRoot, GATE);
        String budget = read(repoRoot, BUDGET);
        String alchemy = read(repoRoot, ALCHEMY);
        String game = read(repoRoot, GAME);
        String reporter = read(repoRoot, REPORTER);
        String alchemyCode = stripComments(alchemy);
        String gameCode = stripComments(game);
        String reporterCode = stripComments(reporter);

        out.add(new Check("子模块共用请求闸门封装（节拍+守卫+跨天重置+预算注入）",
                gate.contains("public interface BudgetGate")
                        && gate.contains("public synchronized boolean consumeBudget(String category)")
                        && gate.contains("public synchronized void beginRound()")
                        && gate.contains("public synchronized void beginDayIfNeeded(long nowMillis)")
                        && gate.contains("MemberActionPacer")
                        && gate.contains("MemberLoopGuard")
                        && gate.contains("MemberResultPolicy.classify(jo)")
                        && gate.contains("TimeUtil.sleep(wait)"),
                "缺少 MemberRequestGate：子模块各自管理节拍/守卫会与主轮状态互相干扰"));

        boolean allCats = true;
        String[] cats = {"CAT_ALCHEMY_SIGN", "CAT_ALCHEMY_QUERY", "CAT_ALCHEMY_ACTION", "CAT_POINT_BOX",
                "CAT_BEAN_INDEX", "CAT_BEAN_SIGN", "CAT_BEAN_TASK", "CAT_BEAN_EXCHANGE",
                "CAT_GAME_SIGN", "CAT_GAME_POINT_BALL", "CAT_GAME_P2E_POLL", "CAT_GAME_P2E_ACT",
                "CAT_GAME_P2E_SIGN", "CAT_GAME_P2E_DRAW", "CAT_GAME_CASH", "CAT_GAME_MINIGAME",
                "CAT_GAME_EXPOSED"};
        for (String c : cats) {
            if (!budget.contains("String " + c + " = ")
                    || !budget.contains("m.put(" + c + ",")
                    || !budget.contains("if (" + c + ".equals(cat))")) {
                allCats = false;
                break;
            }
        }
        out.add(new Check("每日预算新增 17 类炼金/金豆/游戏中心动作并配上限与标签",
                allCats,
                "MemberActionBudget 未覆盖炼金/金豆/游戏中心/小游戏上报的每日上限与中文标签"));

        out.add(new Check("芝麻炼金/主页宝箱接入闸门、预算与结果登记",
                alchemy.contains("private static final MemberRequestGate GATE")
                        && alchemy.contains("BaseAntMember::consumeBudget")
                        && alchemy.contains("GATE.beginRound();")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_ALCHEMY_SIGN)")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_ALCHEMY_QUERY)")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_ALCHEMY_ACTION)")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_POINT_BOX)")
                        && alchemy.contains("GATE.record(")
                        && alchemy.contains("GATE.sleep();")
                        && alchemy.contains("GATE.isStopped()"),
                "炼金链路仍按固定 sleep 连续请求：签到/炼金/限时补贴/道具/阶段奖励/宝箱无预算与熔断"));

        out.add(new Check("炼金循环与道具/阶段奖励受轮内守卫与去重约束",
                alchemy.contains("while (remaining > 0 && guard-- > 0) {\n                if (GATE.isStopped() || !GATE.tryRequest()")
                        && alchemy.contains("GATE.claim(\"useItem\", itemId)")
                        && alchemy.contains("GATE.claim(\"stageAward\")")
                        && alchemy.contains("GATE.tryRequest(\"zhimaPoll:\" + taskType, 3)"),
                "炼金 while 循环无单轮预算/尝试上限，道具与阶段奖励无轮内去重"));

        out.add(new Check("炼金金豆夺宝预算/去重/回查熔断",
                alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_BEAN_INDEX)")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_BEAN_SIGN)")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_BEAN_TASK)")
                        && alchemy.contains("GATE.consumeBudget(MemberActionBudget.CAT_BEAN_EXCHANGE)")
                        && alchemy.contains("GATE.claim(\"beanTask\", taskType)")
                        && alchemy.contains("GATE.claim(\"beanFinish\", taskType")
                        && alchemy.contains("pollAndReceiveZhimaGame")
                        && alchemy.contains("GATE.record(jo);\n            if (GATE.isStopped()) {\n                return;"),
                "金豆夺宝 index 回查/签到/任务/兑换仍无每日预算、轮内去重与回查熔断"));

        out.add(new Check("炼金链路清除固定等待（仅保留 2000ms 落账回查间隔）",
                !alchemyCode.contains("TimeUtil.sleep(300)")
                        && !alchemyCode.contains("TimeUtil.sleep(500)")
                        && !alchemyCode.contains("TimeUtil.sleep(800)")
                        && !alchemyCode.contains("TimeUtil.sleep(600)")
                        && alchemyCode.contains("TimeUtil.sleep(2000)"),
                "芝麻炼金仍保留 300/500/800ms 固定等待，节奏机械且无抖动"));

        out.add(new Check("游戏中心接入闸门与八类每日预算",
                game.contains("private static final MemberRequestGate GATE")
                        && game.contains("BaseAntMember::consumeBudget")
                        && game.contains("GATE.beginRound();")
                        && game.contains("MemberActionBudget.CAT_GAME_SIGN")
                        && game.contains("MemberActionBudget.CAT_GAME_POINT_BALL")
                        && game.contains("MemberActionBudget.CAT_GAME_P2E_POLL")
                        && game.contains("MemberActionBudget.CAT_GAME_P2E_ACT")
                        && game.contains("MemberActionBudget.CAT_GAME_P2E_SIGN")
                        && game.contains("MemberActionBudget.CAT_GAME_P2E_DRAW")
                        && game.contains("MemberActionBudget.CAT_GAME_CASH")
                        && game.contains("MemberActionBudget.CAT_GAME_EXPOSED"),
                "游戏中心签到/乐豆/赚现金/提现/曝光上报无每日预算，手动与零点入口无闸门重置"));

        out.add(new Check("游戏中心统一请求封装：先扣预算再发 RPC、按响应分级登记",
                game.contains("private static JSONObject call(String category")
                        && game.contains("private static JSONObject callSoft(String category")
                        && game.indexOf("GATE.isStopped() || !GATE.tryRequest() || !GATE.consumeBudget(category)")
                        < game.indexOf("text = rpc.get();")
                        && game.indexOf("GATE.consumeBudget(category)")
                        < game.indexOf("json(rpc.get())")
                        && game.contains("GATE.record(jo);")
                        && game.contains("MemberResultPolicy.Outcome.RETRYABLE")
                        && game.contains("call(MemberActionBudget.CAT_GAME_P2E_POLL, GameCenterRpcCall::queryP2eHomePage)"),
                "请求未统一走预算门控，或预算扣减晚于 RPC/结果未登记，熔断失效"));

        out.add(new Check("P2E 主循环受轮次/尝试/去重/熔断约束",
                game.contains("GATE.isStopped() || !GATE.tryNextRound()")
                        && game.contains("GATE.claim(\"p2eReceive\", taskId)")
                        && game.contains("GATE.claim(\"p2eSignup\", taskId)")
                        && game.contains("GATE.tryRequest(\"p2eSend:\" + taskId, 2)")
                        && game.contains("GATE.tryRequest(\"p2eVendor:\" + taskId)")
                        && game.contains("GATE.tryRequest(\"p2eFloat:\" + taskId, 2)")
                        && game.contains("if (ack == null || ack.has(\"errorCode\"))"),
                "P2E 24 轮循环无轮次上限/单任务尝试上限/同任务跨路径去重，浮球时长上报空响应未中断"));

        out.add(new Check("游戏中心固定等待改为节拍（保留轮间随机退避与 2500ms 落账等待）",
                !gameCode.contains("TimeUtil.sleep(waitMs)")
                        && !gameCode.contains("TimeUtil.sleep(600)")
                        && !gameCode.contains("TimeUtil.sleep(1000)")
                        && gameCode.contains("GATE.sleep();")
                        && gameCode.contains("TimeUtil.sleep(500 + (long) (Math.random() * 1500))")
                        && gameCode.contains("TimeUtil.sleep(2500)"),
                "游戏中心仍保留 waitMs/600ms 固定等待，或误删了服务端落账所需的退避等待"));

        out.add(new Check("小游戏厂商上报按天熔断、预算门控、清除固定等待",
                reporter.contains("private static final MemberRequestGate GATE")
                        && reporter.contains("BaseAntMember::consumeBudget")
                        && reporter.contains("GATE.beginDayIfNeeded()")
                        && reporter.contains("GATE.tryRequest(\"report:\" + spec.appId, 6)")
                        && reporter.contains("MemberActionBudget.CAT_GAME_MINIGAME")
                        && reporter.contains("if (GATE.isStopped()) {\n            // 闸门熔断/预算耗尽")
                        && reporter.contains("GATE.record(done > 0 ? MemberResultPolicy.Outcome.SUCCESS")
                        && !reporterCode.contains("TimeUtil.sleep(1200)")
                        && !reporterCode.contains("TimeUtil.sleep(400)")
                        && !reporterCode.contains("TimeUtil.sleep(700)")
                        && !reporterCode.contains("TimeUtil.sleep(900)"),
                "厂商上报 1200/700/900/400ms 固定等待未改为节拍，跨调用无熔断与每日预算"));

        boolean hasTests = new File(repoRoot, GATE_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile()
                && gate.contains("public synchronized void beginDayIfNeeded(long nowMillis)");
        out.add(new Check("闸门单测与审计测试资产齐备（可进 CI）",
                hasTests,
                "缺少 MemberRequestGateTest / MemberRemainingRequestAuditTest，改动无法在 CI 回归"));

        return out;
    }

    /** 去掉 Java 行注释与块注释，避免注释里的旧 sleep 文本造成误判。 */
    static String stripComments(String src) {
        StringBuilder sb = new StringBuilder(src.length());
        int n = src.length();
        int i = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(src.charAt(i) == '*' && src.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    private static String read(String root, String relative) {
        try {
            byte[] bytes = Files.readAllBytes(new File(root, relative).toPath());
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("用法：MemberRemainingRequestAudit <repoRoot>");
            return;
        }
        List<Check> checks = run(args[0]);
        int passed = 0;
        for (Check check : checks) {
            System.out.println((check.pass ? "[PASS] " : "[FAIL] ") + check.name);
            if (!check.pass) {
                System.out.println("       " + check.detail);
            }
            if (check.pass) {
                passed++;
            }
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }
}
