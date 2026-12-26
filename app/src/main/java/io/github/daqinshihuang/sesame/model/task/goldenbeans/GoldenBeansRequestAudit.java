package io.github.daqinshihuang.sesame.model.task.goldenbeans;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 金豆夺宝（{@code goldenbeans/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.goldenbeans.GoldenBeansRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：9 类金豆每日预算、金豆预算落盘与闸门注入、统一请求闸门参数与暂停语义、
 * RPC 统一入口与分类映射、伪申报走闸门、固定休眠清零、两入口轮次重置与循环守卫、
 * 乐园 / 商城 / 矿工 / 换豆熔断退出、测试资产。未改基线应 0/12。
 */
public final class GoldenBeansRequestAudit {

    private GoldenBeansRequestAudit() {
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

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/goldenbeans/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String GB_BUDGET = J + "GoldenBeansBudget.java";
    private static final String GATE = J + "GoldenBeansRequestGate.java";
    private static final String RPC = J + "goldenbeansRpcCall.java";
    private static final String SUPPORT = J + "GoldenBeansSupport.java";
    private static final String MAIN = J + "goldenbeans.java";
    private static final String TASKS = J + "GoldenBeansTasks.java";
    private static final String GAME = J + "GoldenBeansGameCenter.java";
    private static final String MALL = J + "GoldenBeansMall.java";
    private static final String MINER = J + "GoldenBeansMiner.java";
    private static final String EXCHANGE = J + "GoldenBeansExchange.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST =
            "app/src/test/java/io/github/daqinshihuang/sesame/model/task/goldenbeans/GoldenBeansRequestAuditTest.java";

    private static final String[] NEW_CATS = {
            "CAT_GB_HOME", "CAT_GB_SIGN", "CAT_GB_POPUP", "CAT_GB_TASK", "CAT_GB_GAME",
            "CAT_GB_MINER", "CAT_GB_EXCHANGE", "CAT_GB_MALL_QUERY", "CAT_GB_MALL_ACTION"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String gbBudget = read(repoRoot, GB_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String support = read(repoRoot, SUPPORT);
        String supportCode = stripComments(support);
        String main = read(repoRoot, MAIN);
        String tasks = read(repoRoot, TASKS);
        String game = read(repoRoot, GAME);
        String mall = read(repoRoot, MALL);
        String miner = read(repoRoot, MINER);
        String exchange = read(repoRoot, EXCHANGE);

        boolean allCats = true;
        for (String c : NEW_CATS) {
            if (!budget.contains("String " + c + " = ")
                    || !budget.contains("m.put(" + c + ",")
                    || !budget.contains("if (" + c + ".equals(cat))")) {
                allCats = false;
                break;
            }
        }
        out.add(new Check("每日预算新增 9 类金豆分类并配上限与中文标签",
                allCats && budget.contains("CAT_GB_MALL_ACTION = \"gb.mall.action\""),
                "MemberActionBudget 未覆盖金豆主页/签到/弹窗/任务/乐园/矿工/换豆/商城查询/兑换的限额与标签"));

        out.add(new Check("金豆每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                gbBudget.contains("goldenbeans_daily_budget.json")
                        && gbBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && gbBudget.contains("new MemberActionBudget(")
                        && gbBudget.contains("public static boolean consume(String category)")
                        && gbBudget.contains("goldenBeans::budget::")
                        && gate.contains("GoldenBeansBudget::consume")
                        && gbBudget.contains("public static void roll()"),
                "金豆预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 120 次、500ms + 300ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 120")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 300L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 8")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 12, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_GB_HOME.equals(category)) {\n            return MAX_ROUND_REQUESTS;")
                        && gate.contains("if (MemberActionBudget.CAT_GB_MALL_ACTION.equals(category)) {\n            return 16;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（会误熔断探针/多档任务）"));

        out.add(new Check("门控语义：熔断优先、同 key 尝试上限、分类预算，请求结果按分级登记",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("GATE.recordText(raw);")
                        && gate.contains("GATE.record(MemberResultPolicy.Outcome.RETRYABLE);")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        GoldenBeansBudget.roll();\n    }"),
                "allow 顺序不是 熔断→尝试上限→预算，或结果登记未走分级/业务日滚动"));

        out.add(new Check("暂停语义：先走统一节拍，再补足用户配置的更大间隔；熔断后不再等待",
                gate.contains("public static void pause(int interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, 500);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重用户更大间隔，或熔断后仍等待"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与响应都登记并节拍等待，拒绝时返回 null",
                rpcCode.contains("if (!GoldenBeansRequestGate.allow(requestKey(method, data), category)) {\n            return null;\n        }")
                        && rpcCode.contains("GoldenBeansRequestGate.recordFailure();")
                        && rpcCode.contains("GoldenBeansRequestGate.record(raw);")
                        && rpcCode.contains("GoldenBeansRequestGate.sleep();")
                        && rpcCode.contains("raw = ApplicationHook.requestString("),
                "request() 仍直接发 RPC：无门控、异常未登记、响应未分级或未节拍等待"));

        out.add(new Check("方法→分类映射完整：签到 / 弹窗 / 任务 / 乐园 / 矿工 / 换豆 / 商城 / 主页同步",
                rpc.contains("com.alipay.goldenbean.sign")
                        && rpc.contains("com.alipay.goldenbean.trigger")
                        && rpc.contains("com.alipay.antieptask.finishTaskantorchard")
                        && rpc.contains("com.alipay.antieptask.receiveTaskAwardantorchard")
                        && rpc.contains("com.alipay.charitygamecenter.queryGameList")
                        && rpc.contains("com.alipay.charitygamecenter.drawGameCenterAward")
                        && rpc.contains("com.alipay.goldenbean.miner.index")
                        && rpc.contains("com.alipay.goldenbean.miner.grab")
                        && rpc.contains("com.alipay.goldenbean.manureExchange")
                        && rpc.contains("com.alipay.antiep.itemList")
                        && rpc.contains("com.alipay.antcommonweal.exchange.h5.queryExchangeOrders")
                        && rpc.contains("com.alipay.antcommonweal.exchange.h5.exchangeBenefit")
                        && rpc.contains("static String requestKey(String method, JSONObject data)")
                        && rpc.contains("data.optString(\"taskId\", \"\")")
                        && rpc.contains("data.optString(\"spuId\", \"\")")
                        && rpc.contains("data.optJSONArray(\"syncTypeList\")"),
                "分类映射缺方法，或 requestKey 未按 taskId / signKey / spuId / grabResult 区分同轮尝试"));

        out.add(new Check("任务伪申报 doFarmTask 同走闸门（任务预算 + 结果登记 + 节拍）",
                rpc.contains("public static String doFarmTask(String bizKey, String taskSceneCode) throws Exception {")
                        && rpc.contains("GoldenBeansRequestGate.allow(\"doFarmTask:\" + bizKey, MemberActionBudget.CAT_GB_TASK)")
                        && rpc.contains("raw = TaskAlternative.request(bizKey, taskSceneCode, VERSION, taskSceneCode);")
                        && rpc.contains("GoldenBeansRequestGate.record(raw);\n        GoldenBeansRequestGate.sleep();"),
                "doFarmTask 绕过闸门直接调 TaskAlternative.request"));

        out.add(new Check("固定休眠清零：Support.pause 走闸门，其余金豆文件不再有 Thread.sleep / TimeUtil.sleep",
                supportCode.contains("public static void pause(int interval) {\n        GoldenBeansRequestGate.pause(interval);\n    }")
                        && !supportCode.contains("Thread.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && !main.contains("Thread.sleep")
                        && !tasks.contains("Thread.sleep")
                        && !game.contains("Thread.sleep")
                        && !mall.contains("Thread.sleep")
                        && !miner.contains("Thread.sleep")
                        && !exchange.contains("Thread.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent);"),
                "金豆包仍残留固定 Thread.sleep，或 Support.pause 未委托闸门"));

        out.add(new Check("主轮重置与任务循环守卫：每轮 beginRound，任务遍历 / 多档提交在熔断后退出",
                main.contains("GoldenBeansRequestGate.beginRound();")
                        && tasks.contains("if (GoldenBeansRequestGate.isStopped()) {\n                    // 风控 / 上限 / 连续失败 / 单轮预算耗尽")
                        && tasks.contains("unresolved = true;\n                    break;")
                        && tasks.contains("for (int cnt = 0; cnt < remain; cnt++) {\n                        if (GoldenBeansRequestGate.isStopped()) {")
                        && tasks.contains("for (GoldenBeansEntry entry : GoldenBeansEntry.ALL) {\n                if (GoldenBeansRequestGate.isStopped()) {\n                    break;\n                }"),
                "主流程未每轮重置闸门，或任务列表/多档提交/列表同步循环在熔断后继续空转"));

        out.add(new Check("乐园 / 商城 / 矿工 / 换豆循环在熔断后及时退出",
                game.contains("for (int round = 0; round < MAX_ROUND; round++) {\n                if (GoldenBeansRequestGate.isStopped()) {")
                        && mall.contains("if (GoldenBeansRequestGate.isStopped()) {\n                    Log.record(\"金豆商城⏸️请求闸门熔断")
                        && miner.contains("while (canGrab && remainingTimes > 0 && !GoldenBeansRequestGate.isStopped())")
                        && exchange.contains("public static void exchangeManure(int interval, int dailyLimit) {\n        try {\n            if (GoldenBeansRequestGate.isStopped()) {")
                        && exchange.contains("public static void exchangeSesame(int interval, int dailyBeanLimit, int reserveManure) {\n        try {\n            if (GoldenBeansRequestGate.isStopped()) {"),
                "乐园/商城/矿工/换豆循环无 isStopped 退出，熔断后仍继续推进"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile();
        boolean coversCats = false;
        String budgetTest = read(repoRoot, BUDGET_TEST);
        if (hasTests) {
            coversCats = budgetTest.contains("assertEquals(241, m.size());");
            for (String c : NEW_CATS) {
                if (!budgetTest.contains("MemberActionBudget." + c)) {
                    coversCats = false;
                    break;
                }
            }
        }
        out.add(new Check("预算测试覆盖 9 类新分类并具备金豆审计测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数，或缺少 GoldenBeansRequestAuditTest"));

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
            System.out.println("用法：GoldenBeansRequestAudit <repoRoot>");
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
