package io.github.daqinshihuang.sesame.model.task.sesameSports;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 体育乐游记（{@code sesameSports/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.sesameSports.SesameSportsRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：9 类乐游记每日预算、预算落盘与闸门注入、请求闸门参数、门控与结果分级语义、
 * 暂停语义、RPC 统一入口与分类映射、固定休眠清零、主轮重置与步骤熔断退出、循环守卫、
 * 拒绝返回 null 的空安全兼容、测试资产。未改基线应 0/12。
 */
public final class SesameSportsRequestAudit {

    private SesameSportsRequestAudit() {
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

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/sesameSports/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String ST = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/sesameSports/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String SPORTS_BUDGET = S + "SesameSportsBudget.java";
    private static final String GATE = S + "SesameSportsRequestGate.java";
    private static final String RPC = S + "SesameSportsRpcCall.java";
    private static final String MAIN = S + "SesameSports.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = ST + "SesameSportsRequestAuditTest.java";
    private static final String GATE_TEST = ST + "SesameSportsRequestGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_DOGSPORT_HOME", "CAT_DOGSPORT_SIGN", "CAT_DOGSPORT_TASK", "CAT_DOGSPORT_FORWARD",
            "CAT_DOGSPORT_RECORD", "CAT_DOGSPORT_CLAM", "CAT_DOGSPORT_MINING", "CAT_DOGSPORT_SCRATCH",
            "CAT_DOGSPORT_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String sesameBudget = read(repoRoot, SPORTS_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String budgetTest = read(repoRoot, BUDGET_TEST);

        boolean allCats = true;
        for (String c : NEW_CATS) {
            if (!budget.contains("String " + c + " = ")
                    || !budget.contains("m.put(" + c + ",")
                    || !budget.contains("if (" + c + ".equals(cat))")) {
                allCats = false;
                break;
            }
        }
        out.add(new Check("每日预算新增 9 类乐游记分类并配上限与中文标签",
                allCats && budget.contains("CAT_DOGSPORT_HOME = \"dogsport.home\""),
                "MemberActionBudget 未覆盖乐游记主页/签到/任务/前进/记录/开蚌/挖矿/刮刮乐/其它分类的限额与标签"));

        out.add(new Check("乐游记每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                sesameBudget.contains("sesamesports_daily_budget.json")
                        && sesameBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && sesameBudget.contains("new MemberActionBudget(")
                        && sesameBudget.contains("public static boolean consume(String category)")
                        && sesameBudget.contains("sesameSports::budget::")
                        && sesameBudget.contains("MemberClock.dayScoped(")
                        && gate.contains("SesameSportsBudget::consume")
                        && sesameBudget.contains("public static void roll()"),
                "乐游记预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 520 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 520")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_FORWARD.equals(category)) {\n            return 260;")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_TASK.equals(category)) {\n            return 120;")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_HOME.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_RECORD.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_SIGN.equals(category)) {\n            return 8;")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_CLAM.equals(category)) {\n            return 8;")
                        && gate.contains("if (MemberActionBudget.CAT_DOGSPORT_SCRATCH.equals(category)) {\n            return 4;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（前进循环、任务逐条上报、首页校准会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；每日上限/体力不足按收尾不熔断，鉴权失败终态停轮",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (r.isDailyLimit() || r.isPointsNotEnough()) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (r.isAuthExpired()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("if (r.isSecurityFail()) {")
                        && gate.contains("public static void record(MtopSender.Result r) {\n        GATE.record(classify(r));\n    }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        SesameSportsBudget.roll();\n    }"),
                "allow 顺序不对；或「单条记录今日上限/体力不足」被误判为熔断（会连带阻断切城市与恢复原城市）"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重任务停留/前进间隔，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：先门控再发 MTOP，异常与结果都登记并节拍等待，拒绝时返回 null；仅存一处 send",
                rpcCode.contains("if (!SesameSportsRequestGate.allow(requestKey(api, detail), category)) {\n            return null;\n        }")
                        && rpcCode.contains("r = MtopSender.send(api, version, dataText, needWua, headers);")
                        && rpcCode.contains("SesameSportsRequestGate.recordFailure();")
                        && rpcCode.contains("SesameSportsRequestGate.record(r);")
                        && rpcCode.contains("SesameSportsRequestGate.sleep();")
                        && count(rpcCode, "MtopSender.send(") == 1,
                "call() 未门控 / 异常未登记 / 结果未分级 / 未节拍等待，或仍有 MtopSender.send 绕过 call"));

        out.add(new Check("方法→分类映射完整：开蚌/挖矿/刮刮乐/签到/前进/记录/任务/主页 + categoryOf 与 requestKey",
                rpc.contains(".play.clam.")
                        && rpc.contains(".play.mining.")
                        && rpc.contains(".play.scratch.")
                        && rpc.contains(".dog.common.sign")
                        && rpc.contains(".messi.sign.")
                        && rpc.contains(".dog.common.forward")
                        && rpc.contains("playingrecord")
                        && rpc.contains(".queryAward")
                        && rpc.contains(".chooseAwardPlay")
                        && rpc.contains("taskcenter")
                        && rpc.contains(".task.done")
                        && rpc.contains(".quest.miniAppIndexVisit")
                        && rpc.contains("goodsad.getAds")
                        && rpc.contains("goodsad.report.click")
                        && rpc.contains(".common.pageroute")
                        && rpc.contains(".obtainPlayState")
                        && rpc.contains(".dog.common.index")
                        && rpc.contains(".dog.common.refreshPoints")
                        && rpc.contains("static String categoryOf(String api)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：主类 28 处 sleep 全改 pause，主类不再直连 MtopSender，RPC 仅保留 call 内一处请求",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !mainCode.contains("MtopSender.send")
                        && mainCode.contains("SesameSportsRequestGate.pause(")
                        && count(mainCode, "SesameSportsRequestGate.pause(") >= 20
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && count(rpcCode, "MtopSender.send(") == 1,
                "主类仍残留固定 sleep 或直连 MtopSender.send，或未改用闸门 pause"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，小玩法/领体力/记录/恢复原城市按 checkStopped 收敛",
                main.contains("SesameSportsRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!SesameSportsRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (autoDoTasks.getValue() && !checkStopped(\"天天开蚌/挖矿/刮刮乐\")) {")
                        && mainCode.contains("if (autoGainPoints.getValue() && !checkStopped(\"跑前补给体力\")) {")
                        && mainCode.contains("if (checkStopped(\"游玩记录\")) {")
                        && mainCode.contains("&& !checkStopped(\"恢复原城市\")) {")
                        && count(mainCode, "checkStopped(") >= 6,
                "主流程未每轮重置闸门，或小玩法/领体力/记录/恢复步骤未在熔断后收敛"));

        out.add(new Check("循环守卫覆盖：前进/切换城市/任务逐条/点商品/页面点击/后台访问/记录抓取循环均在熔断后退出",
                count(mainCode, "if (SesameSportsRequestGate.isStopped()) {") >= 15
                        && mainCode.contains("for (Record rec : order) {\n                if (SesameSportsRequestGate.isStopped()) {")
                        && mainCode.contains("for (int i = 0; i < budget; i++) {\n            if (SesameSportsRequestGate.isStopped()) {")
                        && mainCode.contains("for (int i = 0; i < items.length() && clicked < need; i++) {\n            if (SesameSportsRequestGate.isStopped()) {")
                        && mainCode.contains("for (int i = 0; i < todo.size(); i++) {\n            if (SesameSportsRequestGate.isStopped()) {")
                        && mainCode.contains("for (String u : urls) {\n                if (SesameSportsRequestGate.isStopped()) {")
                        && mainCode.contains("for (int i = 0; i < array.length() && list.size() < MAX_RECORDS_PER_ROUND; i++) {"),
                "循环守卫数量不足，或前进/点商品/页面点击/后台访问/记录抓取等关键循环未在熔断后退出"));

        out.add(new Check("拒绝返回 null 的空安全兼容：主类关键结果先判空，RPC 辅助方法对 null Result 安全",
                mainCode.contains("if (pageroute == null) {")
                        && mainCode.contains("if (index == null) {")
                        && mainCode.contains("if (change == null || !change.ok) {")
                        && mainCode.contains("if (r == null || !r.ok) {")
                        && mainCode.contains("if (pre != null && pre.ok) {")
                        && mainCode.contains("if (done != null && done.ok) {")
                        && mainCode.contains("if (s == null) {\n            Log.record(\"体育乐游记: 签到无响应")
                        && rpcCode.contains("if (result == null || !result.ok) {\n            return list;\n        }")
                        && rpcCode.contains("if (r == null || !r.ok) {\n            Log.record(\"体育乐游记: 购物车商品列表拉取失败")
                        && rpcCode.contains("if (last == null || last.ok || !last.isAuthExpired()) {"),
                "闸门拒绝返回 null 后存在直接解引用或未判空分支（会被误记为接口失败）"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile()
                && new File(repoRoot, GATE_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(241, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("预算测试覆盖 9 类新分类并具备乐游记审计与闸门测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 SesameSportsRequestAuditTest / SesameSportsRequestGateTest"));

        return out;
    }

    private static int count(String text, String sub) {
        if (text == null || sub == null || sub.isEmpty()) {
            return 0;
        }
        int n = 0;
        int from = 0;
        while (true) {
            int i = text.indexOf(sub, from);
            if (i < 0) {
                return n;
            }
            n++;
            from = i + sub.length();
        }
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
            System.out.println("用法：SesameSportsRequestAudit <repoRoot>");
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
