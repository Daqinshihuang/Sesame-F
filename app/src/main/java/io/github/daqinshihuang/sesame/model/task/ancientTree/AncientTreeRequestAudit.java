package io.github.daqinshihuang.sesame.model.task.ancientTree;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 古树保护（{@code ancientTree/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.ancientTree.AncientTreeRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：6 类古树每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（委托 AncientTreeResultPolicy + 共享兜底 + ServerGuard 回放豁免）、暂停语义、
 * RPC 统一入口与分类映射、主轮重置与步骤熔断退出、固定休眠清零、循环守卫、
 * 既有每日标记与能量/配额判断保留、测试资产与分类数 241 同步。
 * 未改基线应 0/12。
 */
public final class AncientTreeRequestAudit {

    private AncientTreeRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/ancientTree/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/ancientTree/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "AncientTreeBudget.java";
    private static final String POLICY = P + "AncientTreeResultPolicy.java";
    private static final String GATE = P + "AncientTreeRequestGate.java";
    private static final String RPC = P + "AncientTreeRpcCall.java";
    private static final String MAIN = P + "AncientTree.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "AncientTreeRequestAuditTest.java";
    private static final String GATE_TEST = TP + "AncientTreeGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_TREE_HOME", "CAT_TREE_DISTRICT", "CAT_TREE_PROJECT",
            "CAT_TREE_PROTECT", "CAT_TREE_EXCHANGE", "CAT_TREE_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String treeBudget = read(repoRoot, T_BUDGET);
        String policy = stripComments(read(repoRoot, POLICY));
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
        out.add(new Check("每日预算新增 6 类古树保护分类并配上限与中文标签",
                allCats && budget.contains("CAT_TREE_HOME = \"tree.home\"")
                        && budget.contains("CAT_TREE_DISTRICT = \"tree.district\"")
                        && budget.contains("CAT_TREE_PROJECT = \"tree.project\"")
                        && budget.contains("CAT_TREE_PROTECT = \"tree.protect\"")
                        && budget.contains("CAT_TREE_EXCHANGE = \"tree.exchange\"")
                        && budget.contains("CAT_TREE_OTHER = \"tree.other\""),
                "MemberActionBudget 未覆盖首页/区县/项目/保护/兑换/其它分类的限额与标签"));

        out.add(new Check("古树每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                treeBudget.contains("ancient_tree_daily_budget.json")
                        && treeBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && treeBudget.contains("new MemberActionBudget(")
                        && treeBudget.contains("public static boolean consume(String category)")
                        && treeBudget.contains("ancient::budget::")
                        && treeBudget.contains("MemberClock.dayScoped(")
                        && treeBudget.contains("古树保护⏭️今日请求已达上限[")
                        && gate.contains("AncientTreeBudget::consume")
                        && treeBudget.contains("public static void roll()"),
                "古树预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 300 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 300")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_TREE_PROJECT.equals(category)) {\n            return 30;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TREE_PROTECT.equals(category)) {\n            return 30;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TREE_DISTRICT.equals(category)) {\n            return 20;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TREE_HOME.equals(category)) {\n            return 10;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TREE_EXCHANGE.equals(category)) {\n            return 10;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（逐项目详情与保护会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托古树结果策略并兜底共享分级、豁免 ServerGuard 回放",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("AncientTreeResultPolicy.Outcome policy = AncientTreeResultPolicy.classify(jo);")
                        && gate.contains("MemberResultPolicy.Outcome mapped = toShared(policy);")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("case QUOTA_FULL:\n            case ENERGY_LACK:\n                return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("case RISK_CONTROL:\n                return MemberResultPolicy.Outcome.RISK_CONTROL;")
                        && gate.contains("case SERVER_BUSY:\n                return MemberResultPolicy.Outcome.SERVER_BUSY;")
                        && gate.contains("case RETRYABLE:\n                return MemberResultPolicy.Outcome.RETRYABLE;")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        AncientTreeBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级未委托 AncientTreeResultPolicy / 未兜底共享 / 未豁免回放"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足 200/500/1000ms 停留，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：5 个接口全部走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空对象",
                rpcCode.contains("if (!AncientTreeRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("AncientTreeRequestGate.recordFailure();")
                        && rpcCode.contains("AncientTreeRequestGate.record(resp);")
                        && rpcCode.contains("AncientTreeRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && count(rpcCode, "return call(\"") == 5,
                "call() 未门控 / 异常未登记 / 结果未分级 / 仍有 requestString 绕过 call，或 5 个接口未全部收口"));

        out.add(new Check("接口→分类映射完整：首页/区县/项目/保护/兑换 + categoryOf 与 requestKey",
                rpcCode.contains(".homepage")
                        && rpcCode.contains(".districtdetail")
                        && rpcCode.contains(".projectdetail")
                        && rpcCode.contains(".protect")
                        && rpcCode.contains(".querytreeitemsforexchange")
                        && rpcCode.contains("static String categoryOf(String api, String data)")
                        && rpcCode.contains("static String requestKey(String api, String data)")
                        && rpcCode.contains("private static String detailOf(String data)")
                        && rpcCode.contains("\"ancientTreeActivityId\", \"ancientTreeProjectId\", \"districtCode\"")
                        && rpcCode.contains("return MemberActionBudget.CAT_TREE_OTHER;")
                        && policy.contains("public static Outcome classify(JSONObject jo)"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，检测/首页/区县/项目/保护按 checkStopped 收敛",
                mainCode.contains("AncientTreeRequestGate.beginRound();")
                        && mainCode.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!AncientTreeRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"古树检测\")) {")
                        && mainCode.contains("if (checkStopped(\"古树首页\")) {")
                        && mainCode.contains("if (checkStopped(\"区县古树\")) {")
                        && mainCode.contains("if (checkStopped(\"古树项目\")) {")
                        && mainCode.contains("if (checkStopped(\"古树保护\")) {")
                        && count(mainCode, "checkStopped(") >= 6,
                "主流程未每轮重置闸门，或检测/首页/区县/项目/保护步骤未在熔断后收敛"));

        out.add(new Check("固定休眠清零：古树 4 处 sleep 全改 pause，模块内无残留固定休眠",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && count(mainCode, "AncientTreeRequestGate.pause(") == 4
                        && !rpcCode.contains("TimeUtil.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "古树主类仍残留固定 sleep，或 pause 改写数量与 4 处不符"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：城市/区县/古树三层循环均在熔断后退出，城市标记只在未熔断时写入",
                count(mainCode, "AncientTreeRequestGate.isStopped()") >= 5
                        && count(mainFlat, "if(AncientTreeRequestGate.isStopped()){break;}") >= 3
                        && mainFlat.contains("for(StringcityCode:ancientTreeCityCodeList){if(AncientTreeRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<districtBriefInfoList.length();i++){if(AncientTreeRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<ancientTreeList.length();i++){if(AncientTreeRequestGate.isStopped()){break;}")
                        && mainCode.contains("if (!AncientTreeRequestGate.isStopped()) {\n                Status.ancientTreeToday(cityCode);\n            }"),
                "循环守卫数量不足，或城市/区县/古树循环未在熔断后退出 / 熔断后仍写当日城市标记"));

        out.add(new Check("既有每日与业务守卫保留：城市去重、已保护与配额判断、能量不足跳过、星期开关仍生效",
                mainCode.contains("AncientTreeRequestGate.isStopped()")
                        && mainCode.contains("AncientTreeRequestGate.pause(")
                        && mainCode.contains("Status.canAncientTreeToday(cityCode)")
                        && mainCode.contains("Status.ancientTreeToday(cityCode)")
                        && count(mainCode, "MessageUtil.checkResultCode(TAG,") >= 4
                        && mainCode.contains("optBoolean(\"hasProtected\", false)")
                        && mainCode.contains("quota <= useQuota")
                        && mainCode.contains("optBoolean(\"canProtect\", false)")
                        && mainCode.contains("currentEnergy < protectExpense")
                        && mainCode.contains("ancientTreeOnlyWeek")
                        && mainCode.contains("Calendar.MONDAY")
                        && mainCode.contains("Calendar.WEDNESDAY")
                        && mainCode.contains("Calendar.FRIDAY"),
                "城市去重/已保护/配额/能量/星期开关等既有业务守卫被破坏"));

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
        out.add(new Check("拒绝返回空对象的空安全兼容，预算测试覆盖 6 类新分类且具备古树审计与闸门测试资产",
                rpcCode.contains("return \"{}\";")
                        && mainCode.contains("new JSONObject(AncientTreeRpcCall.homePage(cityCode))")
                        && hasTests && coversCats,
                "闸门拒绝未返回空对象 / 调用方未空安全解析，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 AncientTreeRequestAuditTest / AncientTreeGateTest"));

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

    /** 去掉 Java 行注释与块注释，避免注释里的旧 sleep/示例文本造成误判。 */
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
            System.out.println("用法：AncientTreeRequestAudit <repoRoot>");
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
