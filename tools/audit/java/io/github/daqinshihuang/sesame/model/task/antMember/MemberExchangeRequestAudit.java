package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员积分兑换（{@code AntMemberExchange}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberExchangeRequestAudit <repoRoot>}
 *
 * <p>检查 13 项：三闸门拆分（普通 / 库存刷新 / 秒杀枪）、6 类每日预算、统一 rpc 门控与单品结果映射、
 * 拉库/搜索/详情/余额/兑换全部走闸门、秒杀枪不等待但受预算与熔断约束、毫秒级计时逻辑保留、
 * 固定 sleep 清零、库存刷新调度等待保留、测试资产。未改基线应 0/13。
 */
public final class MemberExchangeRequestAudit {

    private MemberExchangeRequestAudit() {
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
    private static final String EXCHANGE = J + "AntMemberExchange.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = T + "MemberExchangeRequestAuditTest.java";

    private static final String[] NEW_CATS = {
            "CAT_EXCHANGE_BROWSE", "CAT_EXCHANGE_DETAIL", "CAT_EXCHANGE_SEARCH",
            "CAT_EXCHANGE_BALANCE", "CAT_EXCHANGE_ACTION", "CAT_EXCHANGE_SECKILL"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String exchange = read(repoRoot, EXCHANGE);
        String code = stripComments(exchange);

        boolean allCats = true;
        for (String c : NEW_CATS) {
            if (!budget.contains("String " + c + " = ")
                    || !budget.contains("m.put(" + c + ",")
                    || !budget.contains("if (" + c + ".equals(cat))")) {
                allCats = false;
                break;
            }
        }
        out.add(new Check("每日预算新增 6 类兑换/秒杀分类并配上限与中文标签",
                allCats,
                "MemberActionBudget 未覆盖兑换拉库/详情/搜索/余额/兑换/秒杀的每日上限或标签"));

        int budgetInjects = count(exchange, "BaseAntMember::consumeBudget");
        out.add(new Check("普通 / 库存刷新 / 秒杀枪三闸门拆分并各自注入共享每日预算",
                exchange.contains("private static final MemberRequestGate GATE = new MemberRequestGate(\"memberExchange\"")
                        && exchange.contains("private static final MemberRequestGate STOCK_GATE = new MemberRequestGate(\"memberExchangeStock\"")
                        && exchange.contains("private static final MemberRequestGate SECKILL_GATE = new MemberRequestGate(\"memberExchangeSecKill\"")
                        && budgetInjects >= 3
                        && exchange.contains("new MemberActionPacer(400, 0L, 0L, 6)"),
                "兑换模块仍只有一张全局闸门或秒杀枪带节拍间隔，三种生命周期未分开"));

        int stopAt = exchange.indexOf("if (GATE.isStopped())");
        int budgetAt = exchange.indexOf("if (!GATE.consumeBudget(category))");
        int callAt = budgetAt < 0 ? -1 : exchange.indexOf("raw = call.get();", budgetAt);
        out.add(new Check("普通 rpc 统一门控：先熔断 / 尝试上限 / 预算，再发 RPC，最后登记与节拍等待",
                exchange.contains("private static String rpc(String category, String key, int maxAttempts,\n"
                        + "                              boolean pace, boolean itemAction, Supplier<String> call)")
                        && stopAt >= 0 && budgetAt > stopAt && callAt > budgetAt
                        && exchange.contains("GATE.record(MemberResultPolicy.Outcome.RETRYABLE);")
                        && exchange.contains("GATE.sleep();\n        }\n        return raw;"),
                "普通路径请求未统一走闸门：预算/尝试上限晚于 RPC、失败未登记或未节拍等待"));

        out.add(new Check("兑换类单品结果映射：无货 / 下架 / 限购不熔断整轮，风控与繁忙照常熔断",
                exchange.contains("private static String rpcItem(String category, String key, int maxAttempts, Supplier<String> call)")
                        && exchange.contains("case QUOTA_LIMIT:\n            case TERMINAL:\n            case UNSUPPORTED:\n                gate.record(MemberResultPolicy.Outcome.ALREADY_DONE);")
                        && exchange.contains("if (itemAction) {\n            recordItemOutcome(GATE, jo);\n        } else {\n            GATE.record(jo);\n        }")
                        && exchange.contains("rpcItem(actionCategory,"),
                "兑换结果直接 record 导致单品无货熔断整个模块，或漏掉 rpcItem 映射"));

        out.add(new Check("拉库全流程走闸门：导航 / 专区 / 区间流 / 闪蝶 / 热门 / 详情 / 搜索分类预算且可熔断",
                exchange.contains("public static void fetchDynamicBenefits() {\n        try {\n            GATE.beginRound();")
                        && exchange.contains("rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE, \"naviFlow\", 4,")
                        && exchange.contains("rpc(MemberActionBudget.CAT_EXCHANGE_BROWSE,\n                                        \"zone:\" + deliveryId, 4,")
                        && exchange.contains("\"shandie:\" + deliveryId + \":\" + pageNum, 4,")
                        && exchange.contains("rpc(MemberActionBudget.CAT_EXCHANGE_SEARCH,")
                        && exchange.contains("for (String benefitId : HOT_BENEFIT_IDS) {\n                if (GATE.isStopped()) {\n                    break;\n                }")
                        && exchange.contains("for (String keyword : SEARCH_KEYWORDS) {\n                if (GATE.isStopped()) {\n                    break;\n                }"),
                "动态拉库仍直接 new JSONObject(RPC) 或固定 sleep：无预算/节拍/熔断，循环不退出"));

        out.add(new Check("闪蝶专区翻页独立成闸门化子流程并限制单页尝试次数",
                exchange.contains("public static int crawlShandieZoneByDeliveryId(String deliveryId, int pages) {")
                        && exchange.contains("\"shandie:\" + deliveryId + \":\" + pageNum, 4,")
                        && exchange.contains("if (jo == null || !jo.optBoolean(\"success\", false)) {\n                    break;\n                }"),
                "闪蝶翻页未走 rpc 或失败后未跳出，每页 120ms 固定 sleep 残留"));

        out.add(new Check("单项兑换 / 混合支付 / 积分余额：走 rpc 或 rpcItem，余额查询独立分类且支持免等待",
                exchange.contains("public static int exchangeSingleTarget(String name, int pointBalance, int executeInterval) {\n        try {\n            GATE.beginRound();")
                        && exchange.contains("String actionCategory = Boolean.TRUE.equals(MANUAL_ROUND.get())\n                    ? MemberActionBudget.CAT_EXCHANGE_MANUAL : MemberActionBudget.CAT_EXCHANGE_ACTION;")
                        && exchange.contains("rpcItem(actionCategory,\n                    \"exchange:\" + exchangeBenefitId, 3,")
                        && exchange.contains("rpcItem(actionCategory,\n                        \"exchangeFallback:\" + exchangeBenefitId, 3,")
                        && exchange.contains("String raw = pace\n                    ? rpc(MemberActionBudget.CAT_EXCHANGE_BALANCE, \"balance\", 60, AntMemberRpcCall::queryMemberInfo)\n                    : rpcUrgent(MemberActionBudget.CAT_EXCHANGE_BALANCE, AntMemberRpcCall::queryMemberInfo);")
                        && exchange.contains("\"mixedDetail:\" + benefitId, 3,"),
                "兑换/混合支付/余额查询仍直接发 RPC：无预算、无尝试上限、无熔断"));

        out.add(new Check("自检 / 手动搜索 / 立即兑换入口按轮重置并复用带预算的自检与校时",
                exchange.contains("public static void selfTest() {\n        try {\n            GATE.beginRound();")
                        && exchange.contains("public static void searchBenefitByName(String keyword) {\n        try {\n            if (keyword == null || keyword.trim().isEmpty()) {\n                return;\n            }\n            GATE.beginRound();")
                        && exchange.contains("private static boolean confirmGranted(String label, int point, int beforeBalance, JSONObject jo,\n                                          boolean pace)")
                        && exchange.contains("rpc(MemberActionBudget.CAT_EXCHANGE_BALANCE, \"calibrate\", 30,"),
                "自检/搜索入口未重置轮次，或校时/回查积分未走闸门"));

        out.add(new Check("秒杀枪专用 secKillRpc：0 等待，只受预算 / 单品尝试上限 / 熔断约束并映射单品结果",
                exchange.contains("private static JSONObject secKillRpc(SecKillCandidate candidate, String strategyType) {")
                        && exchange.contains("!SECKILL_GATE.tryRequest(\"shot:\" + candidate.benefitId, SECKILL_MAX_ATTEMPTS_PER_TARGET)")
                        && exchange.contains("!SECKILL_GATE.consumeBudget(MemberActionBudget.CAT_EXCHANGE_SECKILL))")
                        && exchange.contains("recordItemOutcome(SECKILL_GATE, jo);")
                        && exchange.contains("JSONObject jo = secKillRpc(candidate, candidate.strategyType);")
                        && exchange.contains("JSONObject jo2 = secKillRpc(candidate, \"POINT_CASH_PAY\");")
                        && !code.contains("SECKILL_GATE.sleep"),
                "秒杀枪兑换串回普通路径或未接预算/尝试上限，或误加节拍等待拖慢整点"));

        out.add(new Check("秒杀每整点一轮：并发首枪与 15 档补枪共用轮次，熔断后剩余尝试退出",
                exchange.contains("private static void beginSecKillRound(int hour) {")
                        && exchange.contains("SECKILL_GATE.beginRound();")
                        && exchange.contains("private static void doBurstExchange(int hour, long offsetMs) {\n        try {\n            boolean finalPass = offsetMs >= SEC_KILL_RETRY_WINDOW_MS;\n            beginSecKillRound(hour);")
                        && exchange.contains("secKillPointBalance = queryPointBalance(false);")
                        && exchange.contains("if (offsetMs == 0 && todo.size() > 1 && !SECKILL_GATE.isStopped()) {")
                        && exchange.contains("if (secKillRiskHour == hour || SECKILL_GATE.isStopped()) {"),
                "秒杀未按整点重置轮次，或熔断后仍继续循环发枪，或补查余额仍带节拍等待"));

        out.add(new Check("整点毫秒级时序保持不动：spinUntil 自旋对齐、校时后 fire 时间不变，且全文件无 TimeUtil.sleep",
                exchange.contains("private static void spinUntil(long targetMillis) {")
                        && exchange.contains("Thread.sleep(remain - 20);")
                        && exchange.contains("Thread.yield();")
                        && exchange.contains("long fireLocal = ServerClockSync.localFireMillis(execTime, serverOffsetMs,")
                        && exchange.contains("spinUntil(fireLocal);")
                        && !code.contains("TimeUtil.sleep")
                        && !exchange.contains("import io.github.daqinshihuang.sesame.util.TimeUtil"),
                "秒杀对齐逻辑被改坏，或文件仍残留 TimeUtil 固定等待"));

        out.add(new Check("库存刷新线程走 STOCK_GATE 每轮重置，详情查询有预算/尝试上限，仅保留调度等待",
                exchange.contains("private static int refreshStockForHour(int hour) {\n        int done = 0;\n        try {\n            STOCK_GATE.beginRound();")
                        && exchange.contains("String raw = stockRpc(\"detail:\" + benefitId, 2,")
                        && exchange.contains("for (String benefitId : ids) {\n                if (STOCK_GATE.isStopped()) {\n                    break;\n                }")
                        && exchange.contains("Thread.sleep(Math.min(interval, left));")
                        && exchange.contains("Thread.sleep(wait);"),
                "库存刷新未接独立闸门或删掉了轮间调度等待（配置的采样周期属业务调度，不是请求节拍）"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile();
        boolean coversCats = false;
        String budgetTest = read(repoRoot, BUDGET_TEST);
        if (hasTests) {
            coversCats = true;
            for (String c : NEW_CATS) {
                if (!budgetTest.contains("MemberActionBudget." + c)) {
                    coversCats = false;
                    break;
                }
            }
        }
        out.add(new Check("预算测试覆盖 6 类新分类并具备审计测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类，或缺少 MemberExchangeRequestAuditTest"));

        return out;
    }

    private static int count(String text, String needle) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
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
            System.out.println("用法：MemberExchangeRequestAudit <repoRoot>");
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
