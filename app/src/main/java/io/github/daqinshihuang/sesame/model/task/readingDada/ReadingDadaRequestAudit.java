package io.github.daqinshihuang.sesame.model.task.readingDada;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 新村答题（{@code readingDada/ReadingDada}）请求治理接入复核。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.readingDada.ReadingDadaRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：3 类新村答题每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义、暂停语义、RPC 统一入口与分类映射、自动开轮与熔断退出、固定休眠清零、
 * 步骤熔断、既有业务守卫保留、测试资产与分类数 241 同步。未改基线应 0/12。
 */
public final class ReadingDadaRequestAudit {

    private ReadingDadaRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/readingDada/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/readingDada/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "ReadingDadaBudget.java";
    private static final String GATE = P + "ReadingDadaRequestGate.java";
    private static final String RPC = P + "ReadingDadaRpcCall.java";
    private static final String MAIN = P + "ReadingDada.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "ReadingDadaRequestAuditTest.java";
    private static final String GATE_TEST = TP + "ReadingDadaGateTest.java";

    private static final String[] NEW_CATS = {"CAT_RD_QUESTION", "CAT_RD_ANSWER", "CAT_RD_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String rdBudget = read(repoRoot, T_BUDGET);
        String gate = stripComments(read(repoRoot, GATE));
        String rpcCode = stripComments(read(repoRoot, RPC));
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
        out.add(new Check("每日预算新增 3 类新村答题分类并配上限与中文标签",
                allCats && budget.contains("CAT_RD_QUESTION = \"reading.question\"")
                        && budget.contains("CAT_RD_ANSWER = \"reading.answer\"")
                        && budget.contains("CAT_RD_OTHER = \"reading.other\""),
                "MemberActionBudget 未覆盖新村答题获取问题/提交答案/其它分类"));

        out.add(new Check("新村答题每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                rdBudget.contains("reading_dada_daily_budget.json")
                        && rdBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && rdBudget.contains("new MemberActionBudget(")
                        && rdBudget.contains("public static boolean consume(String category)")
                        && rdBudget.contains("readingdada::budget::")
                        && rdBudget.contains("MemberClock.dayScoped(")
                        && rdBudget.contains("新村答题⏭️今日请求已达上限[")
                        && gate.contains("ReadingDadaBudget::consume")
                        && rdBudget.contains("public static void roll()"),
                "新村答题预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 30 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次、60 秒自动开轮",
                gate.contains("MAX_ROUND_REQUESTS = 30")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("ROUND_IDLE_RESET_MS = 60_000L")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 12, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_RD_QUESTION.equals(category)) {\n            return 4;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_RD_ANSWER.equals(category)) {\n            return 3;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托共享分级、豁免回放、单点上限不熔断整轮",
                gate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gate.contains("if (!GATE.tryRequest(key, maxAttemptsFor(category)) || !GATE.consumeBudget(category)) {\n            return false;\n        }")
                        && gate.contains("lastRequestAt = System.currentTimeMillis();")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRoundIfIdle() {")
                        && gate.contains("if (lastRequestAt > 0L && now - lastRequestAt < ROUND_IDLE_RESET_MS) {\n            return;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        ReadingDadaBudget.roll();\n        lastRequestAt = System.currentTimeMillis();\n    }"),
                "allow 顺序不对；或结果分级未委托共享策略 / 未豁免回放 / 自动开轮缺失"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：获取问题与提交答案全走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空串",
                rpcCode.contains("if (!ReadingDadaRequestGate.allow(requestKey(api, data), category)) {\n            return \"\";\n        }")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("ReadingDadaRequestGate.recordFailure();")
                        && rpcCode.contains("ReadingDadaRequestGate.record(resp);")
                        && count(rpcCode, "ReadingDadaRequestGate.sleep();") == 2
                        && rpcCode.contains("return call(API_ANSWER, data);")
                        && rpcCode.contains("return call(API_QUESTION, data);")
                        && !mainCode.contains("ApplicationHook.requestString"),
                "call() 未门控 / 异常未登记 / 结果未分级，或主类仍直连 requestString"));

        out.add(new Check("接口→分类映射完整：获取问题/提交答案/其它 + categoryOf 与 requestKey",
                rpcCode.contains("getQuestion")
                        && rpcCode.contains("submitAnswer")
                        && rpcCode.contains("return MemberActionBudget.CAT_RD_OTHER;")
                        && rpcCode.contains("static String categoryOf(String api, String data)")
                        && rpcCode.contains("static String requestKey(String api, String data)")
                        && rpcCode.contains("static String detailOf(String data)")
                        && rpcCode.contains("\"questionId\", \"activityId\", \"outBizId\""),
                "分类映射缺接口，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("自动开轮与熔断退出：answerQuestion 入口 beginRoundIfIdle，获取/提交按 isStopped 与空响应收敛",
                mainCode.contains("ReadingDadaRequestGate.beginRoundIfIdle();")
                        && mainCode.contains("if (ReadingDadaRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (s == null || s.isEmpty()) {\n                Log.record(\"答题跳过：获取问题被闸门拒绝或空响应\");\n                return false;\n            }")
                        && mainCode.contains("if (ReadingDadaRequestGate.isStopped()) {\n                    Log.record(\"答题跳过：本轮已熔断\");\n                    return false;\n                }")
                        && mainCode.contains("if (s == null || s.isEmpty()) {\n                    Log.record(\"答题跳过：提交答案被闸门拒绝或空响应\");\n                    return false;\n                }"),
                "入口未自动开轮，或获取问题/提交答案步骤未在熔断/空响应后收敛"));

        out.add(new Check("固定休眠清零：模块内无 TimeUtil.sleep / Thread.sleep 残留",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !rpcCode.contains("TimeUtil.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "新村答题主类/RPC 仍残留固定 sleep"));

        out.add(new Check("步骤熔断：提交答案前重新检查 isStopped，避免获取问题命中拦截后仍继续作答提交",
                mainCode.contains("if (ReadingDadaRequestGate.isStopped()) {\n                    Log.record(\"答题跳过：本轮已熔断\");\n                    return false;\n                }\n                s = ReadingDadaRpcCall.submitAnswer("),
                "获取问题与提交答案之间缺少 isStopped 复核"));

        out.add(new Check("既有业务守卫保留：activityId 解析、选项/题号校验、AI 作答、200 判定与失败文案",
                mainCode.contains("StringUtil.getSubString(taskJumpUrl, \"activityId%3D\", \"%26\")")
                        && mainCode.contains("StringUtil.getSubString(taskJumpUrl, \"outBizId%3D\", \"%26\")")
                        && mainCode.contains("Log.record(\"答题跳过：选项为空\")")
                        && mainCode.contains("Log.record(\"答题跳过：缺少questionId\")")
                        && mainCode.contains("AnswerAI.getAnswer(jo.optString(\"title\"), JsonUtil.jsonArrayToList(jsonArray))")
                        && count(mainCode, "\"200\".equals(jo.optString(\"resultCode\", \"\"))") == 2
                        && mainCode.contains("Log.other(\"新村答题🧾[完成]\")")
                        && mainCode.contains("Log.other(\"新村答题⚠️[失败]\")"),
                "activityId 解析/选项与题号校验/AI 作答/200 判定等既有业务守卫被破坏"));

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
        out.add(new Check("拒绝返回空串的空安全兼容，预算测试覆盖 3 类新分类且具备新村答题审计与闸门测试资产",
                rpcCode.contains("return \"\";")
                        && mainCode.contains("if (s == null || s.isEmpty())")
                        && hasTests && coversCats,
                "闸门拒绝未返回空串 / 调用方未空安全，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 ReadingDadaRequestAuditTest / ReadingDadaGateTest"));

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

    static String stripComments(String src) {
        if (src == null) {
            return "";
        }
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
            System.out.println("用法：ReadingDadaRequestAudit <repoRoot>");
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
