package io.github.daqinshihuang.sesame.model.task.consumeGold;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 消费金（{@code consumeGold/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.consumeGold.ConsumeGoldRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类消费金每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（复用共享分级 + 配额降级为已完成 + ServerGuard 回放豁免）、暂停语义、
 * RPC 统一入口与分类映射、主轮重置与步骤熔断退出、固定休眠清零（报名 1000ms 改 pause）、
 * 循环守卫、既有风控拦截与节流语义保留、测试资产与分类数同步。
 * 未改基线应 0/12。
 */
public final class ConsumeGoldRequestAudit {

    private ConsumeGoldRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/consumeGold/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/consumeGold/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String P_BUDGET = P + "ConsumeGoldBudget.java";
    private static final String GATE = P + "ConsumeGoldRequestGate.java";
    private static final String RPC = P + "ConsumeGoldRpcCall.java";
    private static final String MAIN = P + "ConsumeGold.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "ConsumeGoldRequestAuditTest.java";
    private static final String GATE_TEST = TP + "ConsumeGoldGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_CG_INDEX", "CAT_CG_TASK", "CAT_CG_SIGNUP", "CAT_CG_SEND", "CAT_CG_RECEIVE",
            "CAT_CG_SIGN", "CAT_CG_BOX", "CAT_CG_PROMO", "CAT_CG_ADS", "CAT_CG_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String pBudget = read(repoRoot, P_BUDGET);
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
        out.add(new Check("每日预算新增 10 类消费金分类并配上限与中文标签",
                allCats && budget.contains("CAT_CG_INDEX = \"cg.index\"")
                        && budget.contains("CAT_CG_TASK = \"cg.task\"")
                        && budget.contains("CAT_CG_SIGNUP = \"cg.signup\"")
                        && budget.contains("CAT_CG_SEND = \"cg.send\"")
                        && budget.contains("CAT_CG_RECEIVE = \"cg.receive\"")
                        && budget.contains("CAT_CG_SIGN = \"cg.sign\"")
                        && budget.contains("CAT_CG_BOX = \"cg.box\"")
                        && budget.contains("CAT_CG_PROMO = \"cg.promo\"")
                        && budget.contains("CAT_CG_ADS = \"cg.ads\"")
                        && budget.contains("CAT_CG_OTHER = \"cg.other\""),
                "MemberActionBudget 未覆盖消费金首页/任务/报名/提交/领奖/签到/开箱/抽奖/广告/其它分类的限额与标签"));

        out.add(new Check("消费金每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                pBudget.contains("consume_gold_daily_budget.json")
                        && pBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && pBudget.contains("new MemberActionBudget(")
                        && pBudget.contains("public static boolean consume(String category)")
                        && pBudget.contains("cgbudget::")
                        && pBudget.contains("MemberClock.dayScoped(")
                        && pBudget.contains("消费金⏭️今日请求已达上限[")
                        && gate.contains("ConsumeGoldBudget::consume")
                        && pBudget.contains("public static void roll()"),
                "消费金预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 300 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 300")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_CG_PROMO.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_CG_TASK.equals(category)) {\n            return 12;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（20 连投币抽奖与任务复核列表会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；复用共享分级、配额降级为已完成、豁免 ServerGuard 回放",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        ConsumeGoldBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级未复用共享分级 / 未将配额降级为已完成 / 未豁免回放"));

        out.add(new Check("暂停语义：先走统一节拍，再补足报名后 1000ms 停留；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足 1000ms 停留，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：9 个请求方法全部走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空对象",
                rpcCode.contains("if (!ConsumeGoldRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("ConsumeGoldRequestGate.recordFailure();")
                        && rpcCode.contains("ConsumeGoldRequestGate.record(resp);")
                        && rpcCode.contains("ConsumeGoldRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && count(rpcCode, "return call(\"") == 9,
                "call() 未门控 / 异常未登记 / 结果未分级 / 仍有 requestString 绕过 call，或 9 个请求方法未全部收口"));

        out.add(new Check("接口→分类映射完整：任务列表/三种触发/签到/开箱/首页/投币/广告 + categoryOf 与 requestKey",
                rpc.contains(".taskv2.index")
                        && rpc.contains(".taskv2.trigger")
                        && rpc.contains("\\\"triggeraction\\\":\\\"sign_up\\\"")
                        && rpc.contains("\\\"triggeraction\\\":\\\"send\\\"")
                        && rpc.contains("\\\"triggeraction\\\":\\\"receive\\\"")
                        && rpc.contains(".task.signin.calendar")
                        && rpc.contains(".task.openboxaward")
                        && rpc.contains(".index.promo.trigger")
                        && rpc.contains(".send.promo.advertisement")
                        && rpc.contains(".consume.gold.index")
                        && rpc.contains("static String categoryOf(String api, String data)")
                        && rpc.contains("static String requestKey(String api, String data)")
                        && rpc.contains("private static String detailOf(String data)")
                        && rpc.contains("\"taskSceneCode\", \"taskId\", \"outBizNo\""),
                "分类映射缺接口族/触发动作，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，签到/五个任务场景/首页按 checkStopped 收敛",
                main.contains("ConsumeGoldRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!ConsumeGoldRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (riskBlocked || checkStopped(\"签到\")) {")
                        && mainCode.contains("if (riskBlocked || checkStopped(\"任务列表\")) {")
                        && mainCode.contains("if (riskBlocked || checkStopped(\"首页导航任务\")) {")
                        && mainCode.contains("if (riskBlocked || checkStopped(\"签到广告任务\")) {")
                        && mainCode.contains("if (riskBlocked || checkStopped(\"惊喜任务\")) {")
                        && mainCode.contains("if (riskBlocked || checkStopped(\"浏览广告任务\")) {")
                        && count(mainCode, "checkStopped(") >= 7,
                "主流程未每轮重置闸门，或签到/任务场景/首页步骤未在熔断后收敛"));

        out.add(new Check("固定休眠清零：报名后 1000ms 固定 sleep 改 pause，主类与 RPC 无残留固定休眠",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && count(mainCode, "ConsumeGoldRequestGate.pause(") == 1
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "消费金主类/RPC 仍残留固定 sleep，或报名后 pause 改写数量与 1 处不符"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：任务逐条报名/提交/领奖与投币抽奖循环均在熔断后退出",
                count(mainCode, "ConsumeGoldRequestGate.isStopped()") >= 4
                        && mainFlat.contains("for(inti=0;i<taskList.length();i++){if(ConsumeGoldRequestGate.isStopped()){break;}")
                        && mainFlat.contains("if(riskBlocked||ConsumeGoldRequestGate.isStopped()){return;}")
                        && mainFlat.contains("for(intj=0;j<loop;j++){if(ConsumeGoldRequestGate.isStopped()){break;}"),
                "循环守卫数量不足，或任务列表/投币抽奖循环未在熔断后退出"));

        out.add(new Check("既有风控拦截与节流语义保留：riskBlocked 提前结束、1009 提示、跑完才按 6 小时节流、熔断/异常缩短到 1 小时、投币与复核上限不变",
                main.contains("private boolean checkRiskBlocked(JSONObject jo, String scene)")
                        && main.contains("消费金⛔需要二次验证/被风控拦截（")
                        && main.contains("MAX_PROMO_LOOP = 20")
                        && main.contains("MAX_TASK_PASS = 2")
                        && main.contains("RISK_RETRY_DELAY_MS = 3600000L")
                        && main.contains("boolean finished = false;")
                        && main.contains("finished = true;")
                        && main.contains("long delay = (riskBlocked || !finished) ? RISK_RETRY_DELAY_MS : RUN_INTERVAL_MS;")
                        && mainCode.contains("checkStopped(")
                        && count(main, "ConsumeGoldRpcCall.") == 9,
                "既有风控拦截/重试节流/投币与复核上限被破坏"));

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
        out.add(new Check("拒绝返回空对象的空安全兼容，预算测试覆盖 10 类新分类且具备消费金审计与闸门测试资产",
                rpcCode.contains("return \"{}\";")
                        && hasTests && coversCats,
                "闸门拒绝未返回空对象，或 MemberActionBudgetTest 未覆盖新分类/分类数(242)，或缺少 ConsumeGoldRequestAuditTest / ConsumeGoldGateTest"));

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
            System.out.println("用法：ConsumeGoldRequestAudit <repoRoot>");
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
