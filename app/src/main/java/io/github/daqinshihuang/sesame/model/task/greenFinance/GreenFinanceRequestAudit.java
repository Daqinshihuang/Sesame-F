package io.github.daqinshihuang.sesame.model.task.greenFinance;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 绿色经营（{@code greenFinance/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.greenFinance.GreenFinanceRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类经营每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（委托 GreenFinanceResultPolicy + ServerGuard 回放豁免）、暂停语义、
 * RPC 统一入口与分类映射、公共推广任务基类收口、固定休眠清零、主轮重置与步骤熔断退出、
 * 循环守卫、拒绝返回空对象的空安全兼容、测试资产。
 * 未改基线应 0/12。
 */
public final class GreenFinanceRequestAudit {

    private GreenFinanceRequestAudit() {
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

    private static final String G = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/greenFinance/";
    private static final String C = "app/src/main/java/io/github/daqinshihuang/sesame/model/common/rpcCall/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TG = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/greenFinance/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String GF_BUDGET = G + "GreenFinanceBudget.java";
    private static final String GATE = G + "GreenFinanceRequestGate.java";
    private static final String RPC = G + "GreenFinanceRpcCall.java";
    private static final String MAIN = G + "GreenFinance.java";
    private static final String BASE = C + "BasePromoTaskRpcCall.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TG + "GreenFinanceRequestAuditTest.java";
    private static final String GATE_TEST = TG + "GreenFinanceGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_GF_HOME", "CAT_GF_COLLECT", "CAT_GF_STEAL", "CAT_GF_SIGN", "CAT_GF_TICK",
            "CAT_GF_DONATE", "CAT_GF_TASK", "CAT_GF_CAMP", "CAT_GF_PROVE", "CAT_GF_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String gfBudget = read(repoRoot, GF_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String base = read(repoRoot, BASE);
        String baseCode = stripComments(base);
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
        out.add(new Check("每日预算新增 10 类经营分类并配上限与中文标签",
                allCats && budget.contains("CAT_GF_HOME = \"gf.home\"")
                        && budget.contains("CAT_GF_STEAL = \"gf.steal\"")
                        && budget.contains("CAT_GF_DONATE = \"gf.donate\""),
                "MemberActionBudget 未覆盖经营主页/收取/巡查/签到/打卡/捐助/任务/活动/评级/其它分类的限额与标签"));

        out.add(new Check("经营每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                gfBudget.contains("green_finance_daily_budget.json")
                        && gfBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && gfBudget.contains("new MemberActionBudget(")
                        && gfBudget.contains("public static boolean consume(String category)")
                        && gfBudget.contains("greenFinance::budget::")
                        && gfBudget.contains("MemberClock.dayScoped(")
                        && gfBudget.contains("绿色经营⏭️今日请求已达上限[")
                        && gate.contains("GreenFinanceBudget::consume")
                        && gfBudget.contains("public static void roll()"),
                "经营预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 600 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 600")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 24, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_GF_STEAL.equals(category)) {\n            return 120;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_COLLECT.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_TASK.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_TICK.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_SIGN.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_DONATE.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_CAMP.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_PROVE.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_GF_HOME.equals(category)) {\n            return 30;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（好友巡查分页/批量收取会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托经营结果策略并豁免 ServerGuard 本地回放",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("return toShared(GreenFinanceResultPolicy.classify(jo));")
                        && gate.contains("case SUCCESS:\n                return MemberResultPolicy.Outcome.SUCCESS;")
                        && gate.contains("case ALREADY_DONE:\n                return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("case QUOTA_LIMIT:\n                return MemberResultPolicy.Outcome.QUOTA_LIMIT;")
                        && gate.contains("case RISK_CONTROL:\n                return MemberResultPolicy.Outcome.RISK_CONTROL;")
                        && gate.contains("case SERVER_BUSY:\n                return MemberResultPolicy.Outcome.SERVER_BUSY;")
                        && gate.contains("case TERMINAL:\n                return MemberResultPolicy.Outcome.TERMINAL;")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        GreenFinanceBudget.roll();\n    }"),
                "allow 顺序不对；或经营结果分级未委托 GreenFinanceResultPolicy / 未映射共享 Outcome / 未豁免回放"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重签到/打卡/捐助间隔，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与结果都登记并节拍等待，拒绝返回空对象；仅存一处 requestString",
                rpcCode.contains("if (!GreenFinanceRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("GreenFinanceRequestGate.recordFailure();")
                        && rpcCode.contains("GreenFinanceRequestGate.record(resp);")
                        && rpcCode.contains("GreenFinanceRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("public static String call(String api, String data)"),
                "call() 未门控 / 异常未登记 / 结果未分级 / 未节拍等待，或仍有 requestString 绕过 call"));

        out.add(new Check("方法→分类映射完整：主页/收取/巡查/签到/打卡/捐助/任务/活动/评级 + categoryOf 与 requestKey",
                rpc.contains("greenfinancepagequeryservice.indexv2")
                        && rpc.contains("greenfinancepointcollectservice.batchselfcollect")
                        && rpc.contains("greenfinanceuserinteractionqueryservice")
                        && rpc.contains("greenfinancepointcollectservice.batchsteal")
                        && rpc.contains("loanpromoweb.promo.signin.")
                        && rpc.contains("loanpromoweb.promo.task.")
                        && rpc.contains("loanpromoweb.promo.camp.")
                        && rpc.contains("greenfinancetickservice.")
                        && rpc.contains("greenfinancedonationservice.")
                        && rpc.contains("greenfinancepagequeryservice.queryexpiremcapoint")
                        && rpc.contains("greenfinanceprovetaskservice.")
                        && rpc.contains("static String categoryOf(String api, String data)")
                        && rpc.contains("static String requestKey(String api, String data)")
                        && rpc.contains("private static String detailOf(String data)"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("公共推广任务基类收口：taskQuery/taskTrigger/signInTrigger 全走经营入口并带循环守卫",
                baseCode.contains("return GreenFinanceRpcCall.call(\"com.alipay.loanpromoweb.promo.task.taskQuery\",")
                        && baseCode.contains("return GreenFinanceRpcCall.call(\"com.alipay.loanpromoweb.promo.task.taskTrigger\",")
                        && baseCode.contains("return GreenFinanceRpcCall.call(\"com.alipay.loanpromoweb.promo.signin.trigger\",")
                        && count(baseCode, "ApplicationHook.requestString(") == 0
                        && baseCode.contains("public static void doTask(String appletId, String tag, String name) {\n        if (appletId == null || appletId.trim().isEmpty()) {\n            return;\n        }\n        if (GreenFinanceRequestGate.isStopped()) {\n            return;\n        }")
                        && count(baseCode, "GreenFinanceRequestGate.isStopped()") >= 6,
                "公共推广任务基类仍有 requestString 绕过经营入口，或任务循环未接闸门守卫"));

        out.add(new Check("固定休眠清零：经营主类 19 处 sleep 全改 pause，模块内无残留固定休眠",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && count(mainCode, "GreenFinanceRequestGate.pause(") == 19
                        && !stripComments(read(repoRoot, RPC)).contains("TimeUtil.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "经营主类仍残留固定 sleep，或 pause 改写数量与 19 处不符"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，首页/签到/打卡/巡查/捐助/任务按 checkStopped 收敛",
                main.contains("GreenFinanceRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!GreenFinanceRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"首页与收集\")) {")
                        && mainCode.contains("if (checkStopped(\"签到\")) {")
                        && mainCode.contains("if (checkStopped(\"行为打卡\")) {")
                        && mainCode.contains("if (checkStopped(\"好友金币巡查\")) {")
                        && mainCode.contains("if (checkStopped(\"公益捐助\")) {")
                        && mainCode.contains("if (checkStopped(\"推广任务\")) {")
                        && count(mainCode, "checkStopped(") >= 8,
                "主流程未每轮重置闸门，或首页/签到/打卡/巡查/捐助/任务步骤未在熔断后收敛"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：收集/打卡/验证回读/捐助轮与项目/活动奖品/巡查分页与好友循环均在熔断后退出",
                count(mainCode, "GreenFinanceRequestGate.isStopped()") >= 16
                        && mainFlat.contains("for(inti=0;i<greenLeafList.length();i++){if(GreenFinanceRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;jsonArray!=null&&i<jsonArray.length();i++){if(GreenFinanceRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<verifiedArray.length();i++){if(GreenFinanceRequestGate.isStopped()){return;}")
                        && mainFlat.contains("for(intround=0;round<MAX_DEADLINE_DONATION_ROUNDS&&remaining>0;round++){if(GreenFinanceRequestGate.isStopped()){return;}")
                        && mainFlat.contains("for(inti=0;result!=null&&i<result.length();i++){if(GreenFinanceRequestGate.isStopped()){returnfalse;}")
                        && mainFlat.contains("for(inti=0;i<r[0];i++){if(GreenFinanceRequestGate.isStopped()){returnfalse;}")
                        && mainFlat.contains("while(true){if(GreenFinanceRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;list!=null&&i<list.length();i++){if(GreenFinanceRequestGate.isStopped()){return;}")
                        && mainFlat.contains("for(intj=0;j<points.length();j++){if(GreenFinanceRequestGate.isStopped()){return;}")
                        && count(baseCode, "GreenFinanceRequestGate.isStopped()") >= 6,
                "循环守卫数量不足，或收集/打卡/捐助/巡查等关键循环未在熔断后退出"));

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
        out.add(new Check("拒绝返回空对象的空安全兼容，预算测试覆盖 10 类新分类且具备经营审计与闸门测试资产",
                rpcCode.contains("return \"{}\";")
                        && mainCode.contains("new JSONObject(s)")
                        && mainCode.contains("GreenFinanceResultPolicy.classify(jo)")
                        && hasTests && coversCats,
                "闸门拒绝未返回空对象，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 GreenFinanceRequestAuditTest / GreenFinanceGateTest"));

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
            System.out.println("用法：GreenFinanceRequestAudit <repoRoot>");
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
