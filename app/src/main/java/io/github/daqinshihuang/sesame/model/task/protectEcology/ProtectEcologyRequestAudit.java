package io.github.daqinshihuang.sesame.model.task.protectEcology;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 保护生态（{@code protectEcology/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.protectEcology.ProtectEcologyRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类保护生态每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（委托 ProtectResultPolicy + 共享兜底 + ServerGuard 回放豁免）、暂停语义、
 * RPC 统一入口与分类映射、主轮重置与步骤熔断退出、固定休眠清零、循环守卫、
 * 既有条目守卫与保护地配额保留、测试资产。
 * 未改基线应 0/12。
 */
public final class ProtectEcologyRequestAudit {

    private ProtectEcologyRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/protectEcology/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/protectEcology/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String P_BUDGET = P + "ProtectEcologyBudget.java";
    private static final String GATE = P + "ProtectEcologyRequestGate.java";
    private static final String RPC = P + "ProtectEcologyRpcCall.java";
    private static final String TREE_RPC = P + "ProtectTreeRpcCall.java";
    private static final String COOP_RPC = P + "CooperateRpcCall.java";
    private static final String OCEAN_RPC = P + "ProtectOceanRpcCall.java";
    private static final String MAIN = P + "ProtectEcology.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "ProtectEcologyRequestAuditTest.java";
    private static final String GATE_TEST = TP + "ProtectEcologyGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_PROTECT_HOME", "CAT_PROTECT_COOP", "CAT_PROTECT_COOPWATER", "CAT_PROTECT_TREE",
            "CAT_PROTECT_EXCHANGE", "CAT_PROTECT_CARBON", "CAT_PROTECT_PK", "CAT_PROTECT_OCEAN",
            "CAT_PROTECT_OCEANEX", "CAT_PROTECT_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String pBudget = read(repoRoot, P_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String treeRpc = stripComments(read(repoRoot, TREE_RPC));
        String coopRpc = stripComments(read(repoRoot, COOP_RPC));
        String oceanRpc = stripComments(read(repoRoot, OCEAN_RPC));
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
        out.add(new Check("每日预算新增 10 类保护生态分类并配上限与中文标签",
                allCats && budget.contains("CAT_PROTECT_HOME = \"protect.home\"")
                        && budget.contains("CAT_PROTECT_COOP = \"protect.coop\"")
                        && budget.contains("CAT_PROTECT_COOPWATER = \"protect.coopwater\"")
                        && budget.contains("CAT_PROTECT_TREE = \"protect.tree\"")
                        && budget.contains("CAT_PROTECT_EXCHANGE = \"protect.exchange\"")
                        && budget.contains("CAT_PROTECT_CARBON = \"protect.carbon\"")
                        && budget.contains("CAT_PROTECT_PK = \"protect.pk\"")
                        && budget.contains("CAT_PROTECT_OCEAN = \"protect.ocean\"")
                        && budget.contains("CAT_PROTECT_OCEANEX = \"protect.oceanex\"")
                        && budget.contains("CAT_PROTECT_OTHER = \"protect.other\""),
                "MemberActionBudget 未覆盖合种/森林/兑换/碳中和/PK/海洋/其它分类的限额与标签"));

        out.add(new Check("保护生态每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                pBudget.contains("protect_daily_budget.json")
                        && pBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && pBudget.contains("new MemberActionBudget(")
                        && pBudget.contains("public static boolean consume(String category)")
                        && pBudget.contains("protect::budget::")
                        && pBudget.contains("MemberClock.dayScoped(")
                        && pBudget.contains("生态保护⏭️今日请求已达上限[")
                        && gate.contains("ProtectEcologyBudget::consume")
                        && pBudget.contains("public static void roll()"),
                "保护生态预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 600 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 600")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_EXCHANGE.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_TREE.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_OCEAN.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_OCEANEX.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_COOP.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_COOPWATER.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_CARBON.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_PK.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_PROTECT_HOME.equals(category)) {\n            return 20;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（逐项目兑换与查询会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托保护结果策略并兜底共享分级、豁免 ServerGuard 回放",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("ProtectResultPolicy.Outcome policy = ProtectResultPolicy.classify(jo);")
                        && gate.contains("MemberResultPolicy.Outcome mapped = toShared(policy);")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("case QUOTA_FULL:\n            case ENERGY_LACK:\n                return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("case RISK_CONTROL:\n                return MemberResultPolicy.Outcome.RISK_CONTROL;")
                        && gate.contains("case SERVER_BUSY:\n                return MemberResultPolicy.Outcome.SERVER_BUSY;")
                        && gate.contains("case RETRYABLE:\n                return MemberResultPolicy.Outcome.RETRYABLE;")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        ProtectEcologyBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级未委托 ProtectResultPolicy / 未兜底共享 / 未豁免回放"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足 300/500ms 停留，或熔断后仍空等"));

        String allRpc = rpcCode + treeRpc + coopRpc + oceanRpc;
        out.add(new Check("RPC 统一入口：15 个接口全部走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空对象",
                rpcCode.contains("if (!ProtectEcologyRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("ProtectEcologyRequestGate.recordFailure();")
                        && rpcCode.contains("ProtectEcologyRequestGate.record(resp);")
                        && rpcCode.contains("ProtectEcologyRequestGate.sleep();")
                        && count(allRpc, "ApplicationHook.requestString(") == 1
                        && count(treeRpc, "ProtectEcologyRpcCall.call(") == 8
                        && count(coopRpc, "ProtectEcologyRpcCall.call(") == 4
                        && count(oceanRpc, "ProtectEcologyRpcCall.call(") == 3,
                "call() 未门控 / 异常未登记 / 结果未分级 / 仍有 requestString 绕过 call，或 15 个接口未全部收口"));

        out.add(new Check("接口→分类映射完整：合种/森林/兑换/点亮/碳中和/PK/海洋 + categoryOf 与 requestKey",
                rpc.contains(".cooperatewater")
                        && rpc.contains(".querycooperaterank")
                        && rpc.contains(".queryusercooperateplantlist")
                        && rpc.contains(".querycooperateplant")
                        && rpc.contains("alipay.antocean.ocean.h5.")
                        && rpc.contains(".exchangetree")
                        && rpc.contains("alipay.antforest.forest.h5.activity.dorubickactivity")
                        && rpc.contains("charityactivity.rubick.rpc.h5.dorubickactivity")
                        && rpc.contains("arg.contains(\"pkseason\")")
                        && rpc.contains(".applygoldanimalcert")
                        && rpc.contains(".querytreeforexchange")
                        && rpc.contains(".queryareatrees")
                        && rpc.contains(".querytreeitemsforexchange")
                        && rpc.contains("static String categoryOf(String api, String data)")
                        && rpc.contains("static String requestKey(String api, String data)")
                        && rpc.contains("private static String detailOf(String data)"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，合种/碳中和/森林/保护地/海洋/PK 按 checkStopped 收敛",
                main.contains("ProtectEcologyRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!ProtectEcologyRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"合种列表\")) {")
                        && mainCode.contains("if (checkStopped(\"合种浇水\")) {")
                        && mainCode.contains("if (checkStopped(\"碳中和\")) {")
                        && mainCode.contains("if (checkStopped(\"保护森林\")) {")
                        && mainCode.contains("if (checkStopped(\"保护地\")) {")
                        && mainCode.contains("if (checkStopped(\"护林员\")) {")
                        && mainCode.contains("if (checkStopped(\"保护海洋\")) {")
                        && mainCode.contains("if (checkStopped(\"PK古树\")) {")
                        && count(mainCode, "checkStopped(") >= 11,
                "主流程未每轮重置闸门，或合种/碳中和/森林/保护地/海洋/PK 步骤未在熔断后收敛"));

        out.add(new Check("固定休眠清零：保护生态 8 处 sleep 全改 pause，模块内无残留固定休眠",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && count(mainCode, "ProtectEcologyRequestGate.pause(") == 8
                        && !allRpc.contains("TimeUtil.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "保护生态主类仍残留固定 sleep，或 pause 改写数量与 8 处不符"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：PK逐级/合种/碳中和/保护地/护林员/海洋兑换均在熔断后退出",
                count(mainCode, "ProtectEcologyRequestGate.isStopped()") >= 16
                        && count(mainFlat, "if(ProtectEcologyRequestGate.isStopped()){break;}") >= 10
                        && mainFlat.contains("for(inti=0;i<levelProtectList.length();i++){if(ProtectEcologyRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<cooperatePlants.length();i++){if(ProtectEcologyRequestGate.isStopped()){break;}")
                        && mainFlat.contains("while(exchangeableTree.canExchange&&exchangeableTree.certCount<count&&!ProtectEcologyRequestGate.isStopped()&&guard().tryAttempt(\"TREE:\"+id,Math.max(1,count))){")
                        && mainFlat.contains("while(quota().canDo(ProtectDailyQuota.SCOPE_RESERVE,id,count,System.currentTimeMillis())&&!ProtectEcologyRequestGate.isStopped()&&guard().tryAttempt(\"RESERVE:\"+id,Math.max(1,count))){")
                        && mainFlat.contains("while(exchangeableTree.canExchange&&!ProtectEcologyRequestGate.isStopped()&&guard().tryAttempt(\"ANIMAL:\"+s,30)){")
                        && mainFlat.contains("while(protectBeachNum>certNum&&!ProtectEcologyRequestGate.isStopped()&&guard().tryAttempt(\"BEACH:\"+cultivationCode,Math.max(1,protectBeachNum))){")
                        && mainFlat.contains("while(count>certNum&&!ProtectEcologyRequestGate.isStopped()&&guard().tryAttempt(\"BEACH:\"+cultivationCode,Math.max(1,count))){"),
                "循环守卫数量不足，或逐级/逐保护地/逐海滩循环未在熔断后退出"));

        out.add(new Check("既有条目守卫与保护地配额保留：ProtectLoopGuard 去重/尝试上限 + ProtectDailyQuota 次数仍生效，外部刷新入口独立重置",
                main.contains("roundGuard = new ProtectLoopGuard();")
                        && main.contains("guard().claim(ProtectDailyQuota.SCOPE_TREE,")
                        && main.contains("guard().tryAttempt(\"TREE:\" + id, Math.max(1, count))")
                        && main.contains("quota().record(ProtectDailyQuota.SCOPE_RESERVE,")
                        && main.contains("ProtectDailyQuota.SCOPE_BEACH")
                        && main.contains("new ProtectDailyQuota(")
                        && count(main, "ProtectEcologyRequestGate.beginRound();") >= 4
                        && gate.contains("ProtectResultPolicy.classify(jo);"),
                "条目守卫/保护地配额被破坏，或设置页/启动刷新入口未独立重置闸门"));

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
        out.add(new Check("拒绝返回空对象的空安全兼容，预算测试覆盖 10 类新分类且具备保护生态审计与闸门测试资产",
                rpcCode.contains("return \"{}\";")
                        && mainCode.contains("\"{}\".equals(waterRes)")
                        && hasTests && coversCats,
                "闸门拒绝未返回空对象 / PK 浇水未空安全跳过，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 ProtectEcologyRequestAuditTest / ProtectEcologyGateTest"));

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
            System.out.println("用法：ProtectEcologyRequestAudit <repoRoot>");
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
