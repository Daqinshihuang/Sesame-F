package io.github.daqinshihuang.sesame.model.task.plantingFlowers;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 种花大作战（{@code plantingFlowers/PlantingFlowers}）请求治理接入复核。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.plantingFlowers.PlantingFlowersRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：4 类种花大作战每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义、暂停语义、HTTP 统一入口收口（requestRaw）、URL→分类/key 映射、
 * 主流程开轮与熔断退出、固定休眠清零、既有业务守卫保留、测试资产与分类数 241 同步。
 * 未改基线应 0/12。
 */
public final class PlantingFlowersRequestAudit {

    private PlantingFlowersRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/plantingFlowers/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/plantingFlowers/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "PlantingFlowersBudget.java";
    private static final String GATE = P + "PlantingFlowersRequestGate.java";
    private static final String RPC = P + "PlantingFlowersRpcCall.java";
    private static final String MAIN = P + "PlantingFlowers.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "PlantingFlowersRequestAuditTest.java";
    private static final String GATE_TEST = TP + "PlantingFlowersGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_PLANTING_AUTH", "CAT_PLANTING_QUERY", "CAT_PLANTING_ACTION", "CAT_PLANTING_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String pfBudget = read(repoRoot, T_BUDGET);
        String gate = stripComments(read(repoRoot, GATE));
        String rpcCode = stripComments(read(repoRoot, RPC));
        String mainCode = stripComments(read(repoRoot, MAIN));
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
        out.add(new Check("每日预算新增 4 类种花大作战分类并配上限与中文标签",
                allCats
                        && budget.contains("CAT_PLANTING_AUTH = \"planting.auth\"")
                        && budget.contains("CAT_PLANTING_QUERY = \"planting.query\"")
                        && budget.contains("CAT_PLANTING_ACTION = \"planting.action\"")
                        && budget.contains("CAT_PLANTING_OTHER = \"planting.other\"")
                        && budget.contains("种花大作战登录")
                        && budget.contains("种花大作战查询")
                        && budget.contains("种花大作战动作")
                        && budget.contains("种花大作战其它"),
                "MemberActionBudget 未覆盖种花登录/查询/动作/其它分类或缺少中文标签"));

        out.add(new Check("种花大作战每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                pfBudget.contains("planting_flowers_daily_budget.json")
                        && pfBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && pfBudget.contains("new MemberActionBudget(")
                        && pfBudget.contains("public static boolean consume(String category)")
                        && pfBudget.contains("planting::budget::")
                        && pfBudget.contains("MemberClock.dayScoped(")
                        && pfBudget.contains("种花大作战⏭️今日请求已达上限[")
                        && pfBudget.contains("public static void roll()")
                        && gate.contains("PlantingFlowersBudget::consume"),
                "种花大作战预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 120 次、800ms + 200ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 120")
                        && gate.contains("MIN_INTERVAL_MS = 800L")
                        && gate.contains("JITTER_MS = 200L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("PlantingFlowersBudget::consume")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_PLANTING_AUTH.equals(category)) {\n            return 2;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_PLANTING_QUERY.equals(category)) {\n            return 4;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_PLANTING_ACTION.equals(category)) {\n            return 4;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限"));

        out.add(new Check("门控与分级语义：200/data.code 成功、非法访问风控、token 失效终态、上限降级、回放豁免、非 JSON 成功收尾",
                gate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gate.contains("return GATE.tryRequest(key, maxAttemptsFor(category)) && GATE.consumeBudget(category);")
                        && gate.contains("if (code == 200 || dataCode == 200) {\n            return MemberResultPolicy.Outcome.SUCCESS;\n        }")
                        && gate.contains("if (msg.contains(\"非法访问\") || msg.contains(\"风控\") || msg.contains(\"频繁\")) {\n            return MemberResultPolicy.Outcome.RISK_CONTROL;\n        }")
                        && gate.contains("if (msg.contains(\"token\") || msg.contains(\"Token\") || msg.contains(\"登录\")")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.UNKNOWN) {")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (raw.contains(\"立即停止任何形式的非法访问\")) {\n            return MemberResultPolicy.Outcome.RISK_CONTROL;\n        }")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("return MemberResultPolicy.Outcome.SUCCESS;"),
                "门控顺序不对；或 200 判定/非法访问风控/token 终态/上限降级/非 JSON 收尾缺失"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        PlantingFlowersBudget.roll();\n    }"),
                "pause 未走统一节拍或熔断后仍空等 / 开轮未重置预算"));

        out.add(new Check("HTTP 统一入口收口：requestRaw 先 allow 再建连接，非法访问/成功响应登记并节拍，网络异常登记重试并节拍，拒绝返回 null",
                rpcCode.contains("if (!PlantingFlowersRequestGate.allow(requestKey(url, method, body), category)) {")
                        && rpcCode.contains("PlantingFlowersRequestGate.record(text);")
                        && count(rpcCode, "PlantingFlowersRequestGate.recordFailure();") == 2
                        && count(rpcCode, "PlantingFlowersRequestGate.sleep();") == 4
                        && count(rpcCode, "HttpURLConnection conn = null;") == 1
                        && count(rpcCode, "target.openConnection()") == 1
                        && rpcCode.contains("if (resStr == null || resStr.isEmpty()) {\n            return null;\n        }")
                        && rpcCode.contains("if (isIllegalStopped()) {\n            return null;\n        }")
                        && rpcCode.contains("if (!PlantingFlowersRequestGate.allow(requestKey(url, method, body), category)) {\n            Log.i(TAG, \"种花大作战请求被闸门拦截[\" + method + \" \" + url + \"]\");\n            return null;\n        }"),
                "requestRaw 未先门控 / 异常未登记 / 缺少统一节拍 / 调用方未处理 null"));

        out.add(new Check("URL→分类与 key 映射：登录/查询/动作/口令池其它，key 为方法 + 路径 + 请求体前 80 字",
                rpcCode.contains("static String categoryOf(String url, String method, String body)")
                        && rpcCode.contains("if (u.contains(\"/apiLogin/\") || u.toLowerCase().contains(\"login\")) {\n            return MemberActionBudget.CAT_PLANTING_AUTH;\n        }")
                        && rpcCode.contains("if (u.startsWith(\"http\") && !u.contains(\"zhisanzhao.com\")) {\n            return MemberActionBudget.CAT_PLANTING_OTHER;\n        }")
                        && rpcCode.contains("if (\"GET\".equals(m) && (low.contains(\"query\") || low.contains(\"info\")")
                        && rpcCode.contains("if (\"POST\".equals(m) || low.contains(\"reward\") || low.contains(\"finish\")")
                        && rpcCode.contains("static String requestKey(String url, String method, String body)")
                        && rpcCode.contains("String base = m + \" \" + u;")
                        && rpcCode.contains("static String pathOf(String url)"),
                "缺少 URL 分类映射或 key 约定"));

        out.add(new Check("主流程接入：run 入口 beginRound，13 个阶段按非法访问或 isStopped 熔断退出",
                mainCode.contains("PlantingFlowersRequestGate.beginRound();")
                        && count(mainCode, "if (PlantingFlowersRpcCall.isIllegalStopped() || PlantingFlowersRequestGate.isStopped()) { stoppedByGuard(); return; }") == 13
                        && mainCode.contains("private void stoppedByGuard() {")
                        && mainCode.contains("Log.other(DISPLAY_NAME + \" 请求闸门已熔断，停止后续任务（\" + PlantingFlowersRequestGate.stopDetail() + \"）\");"),
                "run 未开轮或阶段未按 isStopped 熔断退出"));

        out.add(new Check("固定休眠清零：主类 8 处 TimeUtil.sleep 全部改为 Gate.pause，无 Thread.sleep 残留",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && count(mainCode, "PlantingFlowersRequestGate.pause(") == 8
                        && mainCode.contains("PlantingFlowersRequestGate.pause(1000);")
                        && mainCode.contains("PlantingFlowersRequestGate.pause(600);")
                        && mainCode.contains("PlantingFlowersRequestGate.pause(Math.min(visitSec, 3) * 1000L);")
                        && mainCode.contains("PlantingFlowersRequestGate.pause(800);")
                        && mainCode.contains("PlantingFlowersRequestGate.pause(1500);")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "主类仍残留固定 sleep 或 8 处业务等待未改为统一 pause"));

        out.add(new Check("既有业务守卫保留：非法访问当日停止标记、登录失败/空 uid 处理、20+ 接口路径与响应工具",
                mainCode.contains("if (PlantingFlowersRpcCall.isIllegalStopped()) {")
                        && mainCode.contains("private void stoppedByIllegal() {")
                        && mainCode.contains("if (session == null) {\n                Log.other(DISPLAY_NAME + \" 登录失败，跳过本轮\");\n                return;\n            }")
                        && rpcCode.contains("Status.flagToday(FLAG_ILLEGAL_ACCESS);")
                        && rpcCode.contains("ILLEGAL_ACCESS_TEXT = \"立即停止任何形式的非法访问\"")
                        && rpcCode.contains("public static boolean isOk(JSONObject res) {")
                        && rpcCode.contains("public static JSONObject requestApi(String urlPath, String method, JSONObject data, String token, String uid) {")
                        && mainCode.contains("\"/plantingFlowers/api/signTask/finish2\"")
                        && mainCode.contains("\"/plantingFlowers/api/water/coffeeTree\""),
                "非法访问标记/登录失败处理/接口路径/响应工具等既有业务守卫被破坏"));

        out.add(new Check("RPC 空安全：requestRaw 拒绝返回 null，requestApi 与各调用方保持原有 null 判定",
                rpcCode.contains("return null;")
                        && rpcCode.contains("if (resStr == null || resStr.isEmpty()) {\n            return null;\n        }")
                        && rpcCode.contains("return new JSONObject(resStr);")
                        && mainCode.contains("PlantingFlowersRpcCall.isOk(res)")
                        && rpcCode.contains("if (res == null) {\n            return false;\n        }"),
                "requestRaw/requestApi 空安全语义被破坏"));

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
        out.add(new Check("预算测试覆盖 4 类新分类且具备种花大作战审计与闸门测试资产",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 PlantingFlowersRequestAuditTest / PlantingFlowersGateTest"));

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
            System.out.println("用法：PlantingFlowersRequestAudit <repoRoot>");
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
