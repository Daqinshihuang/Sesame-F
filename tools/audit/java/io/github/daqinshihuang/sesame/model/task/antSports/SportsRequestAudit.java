package io.github.daqinshihuang.sesame.model.task.antSports;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 运动中心（{@code antSports/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antSports.SportsRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：9 类运动每日预算、运动预算落盘与闸门注入、请求闸门参数、门控与结果分级语义、
 * 暂停语义、RPC 统一入口与分类映射、固定休眠清零、主轮重置与熔断退出、循环守卫、响应解析空安全、
 * 测试资产。未改基线应 0/12。
 */
public final class SportsRequestAudit {

    private SportsRequestAudit() {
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

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antSports/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antSports/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String SPORTS_BUDGET = S + "SportsBudget.java";
    private static final String GATE = S + "SportsRequestGate.java";
    private static final String RPC = S + "AntSportsRpcCall.java";
    private static final String MAIN = S + "AntSports.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = AT + "SportsRequestAuditTest.java";
    private static final String GATE_TEST = AT + "SportsRequestGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_SPORTS_HOME", "CAT_SPORTS_TASK", "CAT_SPORTS_WALK", "CAT_SPORTS_DONATE", "CAT_SPORTS_MAP",
            "CAT_SPORTS_CLUB", "CAT_SPORTS_ITEM", "CAT_SPORTS_ISLAND", "CAT_SPORTS_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String sportsBudget = read(repoRoot, SPORTS_BUDGET);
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
        out.add(new Check("每日预算新增 9 类运动分类并配上限与中文标签",
                allCats && budget.contains("CAT_SPORTS_HOME = \"sports.home\""),
                "MemberActionBudget 未覆盖运动主页/任务/行走/公益/文体/俱乐部/兑好礼/健康岛/其它分类的限额与标签"));

        out.add(new Check("运动每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                sportsBudget.contains("antsports_daily_budget.json")
                        && sportsBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && sportsBudget.contains("new MemberActionBudget(")
                        && sportsBudget.contains("public static boolean consume(String category)")
                        && sportsBudget.contains("antSports::budget::")
                        && sportsBudget.contains("SportsClock.dayScoped(")
                        && gate.contains("SportsBudget::consume")
                        && sportsBudget.contains("public static void roll()"),
                "运动预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 220 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 220")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_SPORTS_TASK.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_SPORTS_CLUB.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_SPORTS_ISLAND.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_SPORTS_WALK.equals(category)) {\n            return 12;")
                        && gate.contains("if (MemberActionBudget.CAT_SPORTS_HOME.equals(category)) {\n            return 8;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（任务复核、俱乐部成员循环、健康岛建岛会被误熔断）"));

        out.add(new Check("门控语义：熔断优先、同 key 尝试上限、分类预算，结果按运动分级登记",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("GATE.record(toMemberOutcome(SportsResultPolicy.classify(new JSONObject(raw))));")
                        && gate.contains("case ALREADY_DONE:\n                return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("case QUOTA_LIMIT:\n                return MemberResultPolicy.Outcome.QUOTA_LIMIT;")
                        && gate.contains("case UNSUPPORTED:\n                return MemberResultPolicy.Outcome.UNSUPPORTED;")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        SportsBudget.roll();\n    }"),
                "allow 顺序不是 熔断→尝试上限→预算，或结果登记未走运动分级/业务日滚动"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的间隔；熔断后不再等待；步频分片等待独立",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static void waitSlice(long slice) {\n        if (slice > 0) {\n            TimeUtil.sleep(slice);\n        }\n    }")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重原有业务间隔，或步频分片等待/熔断原因缺失"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与响应都登记并节拍等待，拒绝时返回 null",
                rpcCode.contains("if (!SportsRequestGate.allow(requestKey(api, detail), category)) {\n            return null;\n        }")
                        && rpcCode.contains("SportsRequestGate.recordFailure();")
                        && rpcCode.contains("SportsRequestGate.record(raw);")
                        && rpcCode.contains("SportsRequestGate.sleep();")
                        && rpcCode.contains("raw = ApplicationHook.requestString(api, args);"),
                "call() 未门控 / 异常未登记 / 响应未分级 / 未节拍等待，或绕过 call 直接发 RPC"));

        out.add(new Check("方法→分类映射完整：主页 / 任务 / 行走 / 公益 / 文体 / 俱乐部 / 兑好礼 / 健康岛 / 其它",
                rpc.contains("SportsHealthCoinTaskRpc")
                        && rpc.contains("sportsHealthHomeRpc")
                        && rpc.contains("SportsHealthItemCenterRpc")
                        && rpc.contains("walk.charity.")
                        && rpc.contains("charity.mobile.donate.")
                        && rpc.contains("alipay.tiyubiz.")
                        && rpc.contains("alipay.antsports.club.")
                        && rpc.contains("com.alipay.neverland.biz.rpc.")
                        && rpc.contains("com.alipay.sportsplay.biz.rpc.walk.")
                        && rpc.contains("alipay.antsports.steps.query")
                        && rpc.contains(".queryMailList")
                        && rpc.contains("static String categoryOf(String api, String args)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺方法，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：运动 RPC 只保留 call 内一处 requestString，主类不再 sleep / TaskRateLimiter / 直达请求",
                count(rpcCode, "ApplicationHook.requestString(") == 1
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !mainCode.contains("TaskRateLimiter")
                        && !mainCode.contains("ApplicationHook.requestString")
                        && mainCode.contains("SportsRequestGate.pause(")
                        && mainCode.contains("SportsRequestGate.waitSlice("),
                "运动包仍残留固定 sleep / TaskRateLimiter / 绕过闸门的 requestString，或未接入 pause/waitSlice"));

        out.add(new Check("主轮重置与熔断退出：每轮 beginRound，主流程与健康岛子流程各步骤按 checkStopped 收敛",
                main.contains("SportsRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!SportsRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (!checkStopped(\"行走路线\") && walk.getValue())")
                        && mainCode.contains("if (!checkStopped(\"健康岛基础任务\")) {\n                queryBaseInfoAndProcess();")
                        && count(mainCode, "checkStopped(") >= 20,
                "主流程未每轮重置闸门，或主流程/健康岛子流程步骤未在熔断后收敛"));

        out.add(new Check("循环守卫覆盖：行走/任务/捐步/文体/俱乐部/兑好礼/健康岛循环均在熔断后退出",
                count(mainCode, "if (SportsRequestGate.isStopped()) {") >= 45
                        && mainCode.contains("do {\n            if (SportsRequestGate.isStopped()) {\n                break;\n            }")
                        && mainCode.contains("for (int i = 0; i < taskList.length(); i++) {\n                if (SportsRequestGate.isStopped()) {\n                    break;\n                }")
                        && mainCode.contains("for (int i = 0; i < roomList.length(); i++) {\n                    if (SportsRequestGate.isStopped()) {\n                        break;\n                    }")
                        && mainCode.contains("for (int i = 0; i < prizes.length(); i++) {\n                if (SportsRequestGate.isStopped()) {\n                    break;\n                }")
                        && mainCode.contains("while (walkGrid(branchId, mapId, mapName)) {"),
                "循环守卫数量不足，或行走/任务/俱乐部/健康岛奖励等关键循环未在熔断后退出"));

        out.add(new Check("响应解析空安全：闸门拒绝返回 null 时不再 new JSONObject(null)，关键路径先判空",
                mainCode.contains("private static JSONObject parse(String raw) {")
                        && mainCode.contains("if (raw == null || raw.trim().isEmpty()) {\n                return null;\n            }")
                        && !mainCode.contains("new JSONObject(AntSportsRpcCall.")
                        && mainCode.contains("JSONObject jo = parse(AntSportsRpcCall.signInCoinTask());\n            if (jo == null) {\n                return;\n            }")
                        && mainCode.contains("JSONObject jo = parse(AntSportsRpcCall.walkGo(date, pathId, useStepCount));\n            if (jo == null) {\n                return false;\n            }")
                        && mainCode.contains("JSONObject jo = parse(AntSportsRpcCall.queryTaskInfo());\n            if (jo == null) {\n                return TaskAttemptPolicy.ProbeResult.UNKNOWN;\n            }")
                        && mainCode.contains("JSONObject jo = parse(s);\n            if (jo == null) {\n                return;\n            }")
                        && mainCode.contains("JSONObject queryJson = parse(queryResp);"),
                "存在 new JSONObject(AntSportsRpcCall.*) 未经 parse 保护，或关键路径未判空"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile()
                && new File(repoRoot, GATE_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(243, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("预算测试覆盖 9 类新分类并具备运动审计与闸门测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(243)，或缺少 SportsRequestAuditTest / SportsRequestGateTest"));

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
            System.out.println("用法：SportsRequestAudit <repoRoot>");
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
