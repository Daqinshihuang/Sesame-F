package io.github.daqinshihuang.sesame.model.normal.base;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 基础配置（{@code normal/base/BaseModel} 自主 RPC 列表）请求治理接入复核。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.normal.base.BaseModelRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：自主 RPC 每日预算分类、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义、暂停语义、RPC 统一入口与 key 约定、主流程自动开轮与熔断退出、
 * 空响应收敛、固定休眠清零、既有业务守卫保留、测试资产与分类数 241 同步。未改基线应 0/12。
 */
public final class BaseModelRequestAudit {

    private BaseModelRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/normal/base/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/normal/base/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "BaseModelBudget.java";
    private static final String GATE = P + "BaseModelRequestGate.java";
    private static final String RPC = P + "BaseModelRpcCall.java";
    private static final String MAIN = P + "BaseModel.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "BaseModelRequestAuditTest.java";
    private static final String GATE_TEST = TP + "BaseModelGateTest.java";

    private static final String[] NEW_CATS = {"CAT_BASE_RPC"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String baseBudget = read(repoRoot, T_BUDGET);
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
        out.add(new Check("每日预算新增自主调用 RPC 分类并配上限与中文标签",
                allCats
                        && budget.contains("CAT_BASE_RPC = \"base.rpc\"")
                        && budget.contains("m.put(CAT_BASE_RPC, 100);")
                        && budget.contains("自主调用RPC"),
                "MemberActionBudget 未覆盖自主调用 RPC 分类或缺少上限/中文标签"));

        out.add(new Check("自主 RPC 每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                baseBudget.contains("base_model_daily_budget.json")
                        && baseBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && baseBudget.contains("new MemberActionBudget(")
                        && baseBudget.contains("public static boolean consume(String category)")
                        && baseBudget.contains("basemodel::budget::")
                        && baseBudget.contains("MemberClock.dayScoped(")
                        && baseBudget.contains("基础配置⏭️今日请求已达上限[")
                        && baseBudget.contains("public static void roll()")
                        && gate.contains("BaseModelBudget::consume"),
                "基础配置预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 100 次、800ms + 200ms 抖动、连续失败 3 次、同 key 限 3 次、60 秒自动开轮",
                gate.contains("MAX_ROUND_REQUESTS = 100")
                        && gate.contains("MIN_INTERVAL_MS = 800L")
                        && gate.contains("JITTER_MS = 200L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 3")
                        && gate.contains("ROUND_IDLE_RESET_MS = 60_000L")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("BaseModelBudget::consume")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_BASE_RPC.equals(category)) {\n            return 3;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托共享分级、回放豁免、单点上限不熔断整轮",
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
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        BaseModelBudget.roll();\n        lastRequestAt = System.currentTimeMillis();\n    }"),
                "allow 顺序不对；或结果分级未委托共享策略 / 未豁免回放 / 自动开轮缺失"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：自主 RPC 全走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空串",
                rpcCode.contains("if (!BaseModelRequestGate.allow(requestKey(methodName, requestData), category)) {\n            return \"\";\n        }")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("BaseModelRequestGate.recordFailure();")
                        && rpcCode.contains("BaseModelRequestGate.record(resp);")
                        && count(rpcCode, "BaseModelRequestGate.sleep();") == 2
                        && rpcCode.contains("return resp == null ? \"\" : resp;")
                        && !mainCode.contains("ApplicationHook.requestString"),
                "call() 未门控 / 异常未登记 / 结果未分级，或主类仍直连 requestString"));

        out.add(new Check("接口→分类映射与 key 约定：统一映射 CAT_BASE_RPC，key 为方法名 + 请求体",
                rpcCode.contains("static String categoryOf(String methodName, String requestData)")
                        && rpcCode.contains("return MemberActionBudget.CAT_BASE_RPC;")
                        && rpcCode.contains("static String requestKey(String methodName, String requestData)")
                        && rpcCode.contains("return data.isEmpty() ? name : name + \"|\" + data;"),
                "分类映射或 key 生成缺失"));

        out.add(new Check("主流程接入：taskRpcRequest 入口 beginRoundIfIdle，循环头部 isStopped 熔断退出，调用改走统一入口",
                mainCode.contains("BaseModelRequestGate.beginRoundIfIdle();")
                        && mainCode.contains("if (BaseModelRequestGate.isStopped()) {\n                Log.record(\"自主调用⏹请求闸门已熔断，停止后续自主 RPC（\"\n                        + BaseModelRequestGate.stopDetail() + \"）\");\n                break;\n            }")
                        && mainCode.contains("String taskRpcResult = BaseModelRpcCall.call(methodName, requestData);"),
                "主流程未自动开轮 / 循环未熔断退出 / 请求未改走统一入口"));

        out.add(new Check("空响应收敛：闸门拒绝或空响应跳过后续解析日志，不误当成功继续",
                mainCode.contains("if (taskRpcResult == null || taskRpcResult.isEmpty()) {\n                    Log.debug(\"自主调用⏹RPC[\" + taskRpcName + \"]被闸门拒绝或空响应\");\n                    continue;\n                }"),
                "主流程未对空响应做收敛"));

        out.add(new Check("固定休眠清零：BaseModel 无 TimeUtil.sleep / Thread.sleep 残留，启动等待改为 Gate.pause",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)")
                        && mainCode.contains("BaseModelRequestGate.pause(5000);"),
                "BaseModel 仍残留固定 sleep 或启动等待未改为统一 pause"));

        out.add(new Check("既有业务守卫保留：空列表返回、用户次数判定、先计数后请求、JSON 解析异常出口、示例条目维护",
                mainCode.contains("if (taskRpcList == null || taskRpcList.isEmpty()) {")
                        && mainCode.contains("if (taskRpcNameTodayCount >= taskRpcCount) {\n                continue;\n            }")
                        && mainCode.contains("Status.rpcRequestListToday(taskRpcName, taskRpcNameTodayCount+1);")
                        && mainCode.contains("if (taskRpcRequestMethodAndData == null || taskRpcRequestMethodAndData.isEmpty()) {\n                    continue;")
                        && mainCode.contains("catch (JSONException e) {")
                        && mainCode.contains("rpcRequestMap.add(")
                        && mainCode.contains("public static void initRpcRequest()"),
                "既有业务守卫（空判断/每日次数/先计数/解析异常/示例配置）被破坏"));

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
        out.add(new Check("拒绝返回空串与调用方空安全，预算测试覆盖新分类且具备基础配置审计与闸门测试资产",
                rpcCode.contains("return \"\";")
                        && mainCode.contains("if (taskRpcResult == null || taskRpcResult.isEmpty())")
                        && hasTests && coversCats,
                "闸门拒绝未返回空串 / 调用方未空安全，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 BaseModelRequestAuditTest / BaseModelGateTest"));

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
            System.out.println("用法：BaseModelRequestAudit <repoRoot>");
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
