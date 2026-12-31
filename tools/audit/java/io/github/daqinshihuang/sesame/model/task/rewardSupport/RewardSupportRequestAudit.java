package io.github.daqinshihuang.sesame.model.task.rewardSupport;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 奖励任务（{@code rewardSupport/IsolatedRewardTask}、{@code dailyCash/DailyCash}）请求治理接入复核。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.rewardSupport.RewardSupportRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：7 类奖励任务每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义、暂停语义、RPC 统一入口与分类映射、主轮重置与熔断退出、固定休眠清零、
 * 循环守卫、既有业务守卫保留、测试资产与分类数 242 同步。未改基线应 0/12。
 */
public final class RewardSupportRequestAudit {

    private RewardSupportRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/rewardSupport/";
    private static final String D = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/dailyCash/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/rewardSupport/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "RewardSupportBudget.java";
    private static final String GATE = P + "RewardSupportRequestGate.java";
    private static final String RPC = P + "RewardSupportRpcCall.java";
    private static final String MAIN = P + "IsolatedRewardTask.java";
    private static final String CASH = D + "DailyCash.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "RewardSupportRequestAuditTest.java";
    private static final String GATE_TEST = TP + "RewardSupportGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_REWARD_QUERY", "CAT_REWARD_CASH_STATUS", "CAT_REWARD_CASH_BENEFIT",
            "CAT_REWARD_CASH_SIGN", "CAT_REWARD_CASH_RECEIVE", "CAT_REWARD_CASH_PROBE",
            "CAT_REWARD_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String rsBudget = read(repoRoot, T_BUDGET);
        String gate = stripComments(read(repoRoot, GATE));
        String rpcCode = stripComments(read(repoRoot, RPC));
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String cashMain = read(repoRoot, CASH);
        String cashCode = stripComments(cashMain);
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
        out.add(new Check("每日预算新增 7 类奖励任务分类并配上限与中文标签",
                allCats && budget.contains("CAT_REWARD_QUERY = \"reward.query\"")
                        && budget.contains("CAT_REWARD_CASH_STATUS = \"reward.cash.status\"")
                        && budget.contains("CAT_REWARD_CASH_BENEFIT = \"reward.cash.benefit\"")
                        && budget.contains("CAT_REWARD_CASH_SIGN = \"reward.cash.sign\"")
                        && budget.contains("CAT_REWARD_CASH_RECEIVE = \"reward.cash.receive\"")
                        && budget.contains("CAT_REWARD_CASH_PROBE = \"reward.cash.probe\"")
                        && budget.contains("CAT_REWARD_OTHER = \"reward.other\""),
                "MemberActionBudget 未覆盖奖励任务查询/签到日历/累计收益/签到/领取/探针/其它分类"));

        out.add(new Check("奖励任务每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                rsBudget.contains("reward_support_daily_budget.json")
                        && rsBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && rsBudget.contains("new MemberActionBudget(")
                        && rsBudget.contains("public static boolean consume(String category)")
                        && rsBudget.contains("reward::budget::")
                        && rsBudget.contains("MemberClock.dayScoped(")
                        && rsBudget.contains("奖励任务⏭️今日请求已达上限[")
                        && gate.contains("RewardSupportBudget::consume")
                        && rsBudget.contains("public static void roll()"),
                "奖励任务预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 30 次、800ms + 200ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 30")
                        && gate.contains("MIN_INTERVAL_MS = 800L")
                        && gate.contains("JITTER_MS = 200L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 12, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_REWARD_QUERY.equals(category)) {\n            return 12;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_REWARD_CASH_PROBE.equals(category)) {\n            return 4;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_REWARD_CASH_STATUS.equals(category)\n                || MemberActionBudget.CAT_REWARD_CASH_BENEFIT.equals(category)) {\n            return 6;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_REWARD_CASH_SIGN.equals(category)\n                || MemberActionBudget.CAT_REWARD_CASH_RECEIVE.equals(category)) {\n            return 3;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托共享分级、豁免回放、单点上限不熔断整轮",
                gate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gate.contains("return GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (jo.optString(\"errorMessage\", \"\").contains(\"访问被拒绝\")) {\n            return MemberResultPolicy.Outcome.RISK_CONTROL;\n        }")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("\"CAPTCHA_BLOCK\".equalsIgnoreCase(jo.optString(\"resultCode\", \"\").trim())")
                        && gate.contains("return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }\n        return shared;")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        RewardSupportBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级未委托共享策略 / 未豁免回放 / CAPTCHA_BLOCK 被误当整轮风控"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足业务停留间隔，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：奖励查询与天天赚现金全部走 call，先门控再发请求，异常与结果登记并节拍",
                rpcCode.contains("if (!RewardSupportRequestGate.allow(requestKey(api, data), category)) {\n            return \"\";\n        }")
                        && count(rpcCode, "ApplicationHook.requestString(") == 2
                        && count(rpcCode, "RewardSupportRequestGate.recordFailure();") == 2
                        && count(rpcCode, "RewardSupportRequestGate.record(resp);") == 2
                        && count(rpcCode, "RewardSupportRequestGate.sleep();") == 4
                        && mainCode.contains("RewardSupportRpcCall.call(str, str2, 1, -1)")
                        && mainCode.contains("RewardSupportRequestGate.pause(jNanoTime)")
                        && cashCode.contains("RewardSupportRpcCall.call(PREFIX + method, QUERY, 1, -1)")
                        && cashCode.contains("RewardSupportRpcCall.call(\n                    PREFIX + \"doSign\"")
                        && !cashCode.contains("ApplicationHook.requestString"),
                "call() 未门控 / 异常未登记 / 结果未分级，或主类仍直连 requestString"));

        out.add(new Check("接口→分类映射完整：通用查询/签到日历/累计收益/签到/领取/探针 + categoryOf 与 requestKey",
                rpcCode.contains("signStatusQuery")
                        && rpcCode.contains("benefitInfosQuery")
                        && rpcCode.contains("doSign")
                        && rpcCode.contains("receiveCash")
                        && rpcCode.contains("return MemberActionBudget.CAT_REWARD_CASH_PROBE;")
                        && rpcCode.contains("return MemberActionBudget.CAT_REWARD_QUERY;")
                        && rpcCode.contains("return MemberActionBudget.CAT_REWARD_OTHER;")
                        && rpcCode.contains("static String categoryOf(String api, String data)")
                        && rpcCode.contains("static String requestKey(String api, String data)")
                        && rpcCode.contains("static String detailOf(String data)")
                        && rpcCode.contains("\"activityId\", \"taskCode\", \"taskId\", \"sceneId\", \"outBizId\""),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与熔断退出：run 开头 beginRound，查询前后与天天赚现金各步骤按 isStopped 收敛",
                mainCode.contains("RewardSupportRequestGate.beginRound();")
                        && mainCode.contains("if (this.requests >= 6 || RewardSupportRequestGate.isStopped()) {\n                throw new Stopped();\n            }")
                        && cashCode.contains("if (RewardSupportRequestGate.isStopped()) {\n            Log.record(getName() + \"：本轮已熔断，跳过\");\n            return;\n        }")
                        && cashCode.contains("if (RewardSupportRequestGate.isStopped()) {\n            Log.record(getName() + \"：本轮已熔断，跳过收益查询\");\n            return;\n        }")
                        && count(cashCode, "RewardSupportRequestGate.isStopped()") >= 5,
                "主流程未每轮重置闸门，或查询/签到/收益/探针步骤未在熔断后收敛"));

        out.add(new Check("固定休眠清零：原 1500ms 自控改 pause，模块内无残留 Thread.sleep",
                !mainCode.contains("Thread.sleep")
                        && !cashCode.contains("Thread.sleep")
                        && count(mainCode, "RewardSupportRequestGate.pause(") == 1
                        && mainCode.contains("long jNanoTime = 1500 - ((System.nanoTime() - this.lastCallNanos) / 1000000);")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "主类仍残留固定 sleep，或 1500ms 补足逻辑被删"));

        String cashFlat = cashCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：探针查询与探针领取两个循环均在熔断后退出",
                count(cashFlat, "if(RewardSupportRequestGate.isStopped()){break;}") >= 2
                        && cashCode.contains("for (String method : methods) {\n            if (RewardSupportRequestGate.isStopped()) {\n                break;\n            }")
                        && cashCode.contains("for (String method : receiveMethods) {\n            if (RewardSupportRequestGate.isStopped()) {\n                break;\n            }"),
                "探针查询/领取循环未在熔断后退出"));

        out.add(new Check("既有业务守卫保留：每轮 6 次、1500ms 间隔、1009 暂停 24 小时、onceToday、CAPTCHA 延后与 5 元门槛",
                mainCode.contains("if (this.requests >= 6")
                        && mainCode.contains("1500 - ((System.nanoTime() - this.lastCallNanos) / 1000000)")
                        && mainCode.contains("optInt(\"error\", 0) == 1009")
                        && mainCode.contains("postponeOneDay()")
                        && mainCode.contains("this.state.put(str5, str4)")
                        && mainCode.contains("RewardRunPolicy.mayAttempt(")
                        && cashCode.contains("\"CAPTCHA_BLOCK\".equals(code)")
                        && cashCode.contains("new BigDecimal(\"5\")")
                        && cashCode.contains("this.receiveCash.getValue().booleanValue()")
                        && cashCode.contains("this.checkIn.getValue().booleanValue()")
                        && cashCode.contains("getEnableDebugLog()"),
                "每轮 6 次 / 1500ms / 1009 暂停 / onceToday / CAPTCHA 延后 / 5 元门槛等既有业务守卫被破坏"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile()
                && new File(repoRoot, GATE_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(242, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("拒绝返回空串的空安全兼容，预算测试覆盖 7 类新分类且具备奖励任务审计与闸门测试资产",
                rpcCode.contains("return \"\";")
                        && mainCode.contains("if (strRequestString == null || strRequestString.isEmpty())")
                        && hasTests && coversCats,
                "闸门拒绝未返回空串 / 调用方未空安全解析，或 MemberActionBudgetTest 未覆盖新分类/分类数(242)，或缺少 RewardSupportRequestAuditTest / RewardSupportGateTest"));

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
            System.out.println("用法：RewardSupportRequestAudit <repoRoot>");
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
