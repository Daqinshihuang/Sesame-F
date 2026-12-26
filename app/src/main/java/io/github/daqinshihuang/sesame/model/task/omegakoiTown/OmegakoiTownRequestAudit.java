package io.github.daqinshihuang.sesame.model.task.omegakoiTown;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 小镇（{@code omegakoiTown/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.omegakoiTown.OmegakoiTownRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类小镇每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（复用共享分级 + 配额降级为已完成 + ServerGuard 回放豁免）、暂停语义、
 * RPC 统一入口与分类映射、主轮重置与步骤熔断退出、固定休眠清零、循环守卫、
 * 既有业务语义保留、测试资产与分类数同步。
 * 未改基线应 0/12。
 */
public final class OmegakoiTownRequestAudit {

    private OmegakoiTownRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/omegakoiTown/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/omegakoiTown/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String P_BUDGET = P + "OmegakoiTownBudget.java";
    private static final String GATE = P + "OmegakoiTownRequestGate.java";
    private static final String RPC = P + "OmegakoiTownRpcCall.java";
    private static final String MAIN = P + "OmegakoiTown.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "OmegakoiTownRequestAuditTest.java";
    private static final String GATE_TEST = TP + "OmegakoiTownGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_TOWN_HOME", "CAT_TOWN_TASK", "CAT_TOWN_SIGN", "CAT_TOWN_COLLECT", "CAT_TOWN_BUILD",
            "CAT_TOWN_QUEST", "CAT_TOWN_USER", "CAT_TOWN_CROWD", "CAT_TOWN_CONFIG", "CAT_TOWN_OTHER"};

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
        out.add(new Check("每日预算新增 10 类小镇分类并配上限与中文标签",
                allCats && budget.contains("CAT_TOWN_HOME = \"town.home\"")
                        && budget.contains("CAT_TOWN_TASK = \"town.task\"")
                        && budget.contains("CAT_TOWN_SIGN = \"town.sign\"")
                        && budget.contains("CAT_TOWN_COLLECT = \"town.collect\"")
                        && budget.contains("CAT_TOWN_BUILD = \"town.build\"")
                        && budget.contains("CAT_TOWN_QUEST = \"town.quest\"")
                        && budget.contains("CAT_TOWN_USER = \"town.user\"")
                        && budget.contains("CAT_TOWN_CROWD = \"town.crowd\"")
                        && budget.contains("CAT_TOWN_CONFIG = \"town.config\"")
                        && budget.contains("CAT_TOWN_OTHER = \"town.other\""),
                "MemberActionBudget 未覆盖小镇首页/任务/签到/收金/建造/场景/用户/人群/配置/其它分类的限额与标签"));

        out.add(new Check("小镇每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                pBudget.contains("town_daily_budget.json")
                        && pBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && pBudget.contains("new MemberActionBudget(")
                        && pBudget.contains("public static boolean consume(String category)")
                        && pBudget.contains("town::budget::")
                        && pBudget.contains("MemberClock.dayScoped(")
                        && pBudget.contains("小镇⏭️今日请求已达上限[")
                        && gate.contains("OmegakoiTownBudget::consume")
                        && pBudget.contains("public static void roll()"),
                "小镇预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 300 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 300")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_TOWN_COLLECT.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_TOWN_HOME.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_TOWN_TASK.equals(category)) {\n            return 20;")
                        && gate.contains("if (MemberActionBudget.CAT_TOWN_BUILD.equals(category)) {\n            return 12;")
                        && gate.contains("if (MemberActionBudget.CAT_TOWN_QUEST.equals(category)) {\n            return 12;")
                        && gate.contains("if (MemberActionBudget.CAT_TOWN_USER.equals(category)) {\n            return 12;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（逐房屋收金与任务领奖会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；复用共享分级、配额降级为已完成、豁免 ServerGuard 回放",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        OmegakoiTownBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级未复用共享分级 / 未将配额降级为已完成 / 未豁免回放"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足更大停留，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：20 个接口全部走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空对象",
                rpcCode.contains("if (!OmegakoiTownRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("OmegakoiTownRequestGate.recordFailure();")
                        && rpcCode.contains("OmegakoiTownRequestGate.record(resp);")
                        && rpcCode.contains("OmegakoiTownRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && count(rpcCode, "return call(\"") == 20,
                "call() 未门控 / 异常未登记 / 结果未分级 / 仍有 requestString 绕过 call，或 20 个接口未全部收口"));

        out.add(new Check("接口→分类映射完整：任务/签到/收金/气球/建造/场景/用户/人群/配置/首页 + categoryOf 与 requestKey",
                rpc.contains(".task.getusertasks")
                        && rpc.contains(".task.triggertaskreward")
                        && rpc.contains(".signin.getsigninstatus")
                        && rpc.contains(".signin.signin")
                        && rpc.contains(".house.collect")
                        && rpc.contains(".balloon.getballoonsreadytocollect")
                        && rpc.contains(".balloon.getcurrentballoonsbytarget")
                        && rpc.contains(".house.build")
                        && rpc.contains(".ground.buy")
                        && rpc.contains(".scenario.getuserquests")
                        && rpc.contains(".scenario.completequest")
                        && rpc.contains(".user.getuserscore")
                        && rpc.contains(".user.getshareid")
                        && rpc.contains(".user.getfengdiedata")
                        && rpc.contains(".common.user.matchcrowd")
                        && rpc.contains("lower.equals(\"alipay.mappconfig.queryappinfo\")")
                        && rpc.contains(".house.product")
                        && rpc.contains(".house.getuserhouses")
                        && rpc.contains(".ground.getusergrounds")
                        && rpc.contains(".shop.getproduct")
                        && rpc.contains("static String categoryOf(String api, String data)")
                        && rpc.contains("static String requestKey(String api, String data)")
                        && rpc.contains("private static String detailOf(String data)"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，任务/签到/收金按 checkStopped 收敛",
                main.contains("OmegakoiTownRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!OmegakoiTownRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"任务\")) {")
                        && mainCode.contains("if (checkStopped(\"签到\")) {")
                        && mainCode.contains("if (checkStopped(\"收金\")) {")
                        && count(mainCode, "checkStopped(") >= 4,
                "主流程未每轮重置闸门，或任务/签到/收金步骤未在熔断后收敛"));

        out.add(new Check("固定休眠清零：主类与 RPC 无残留固定 sleep，闸门 pause 补齐统一节拍",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "小镇主类/RPC 仍残留固定 sleep，或闸门缺少 pause 统一节拍"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：任务逐条领奖与房屋逐栋收金均在熔断后退出",
                count(mainCode, "OmegakoiTownRequestGate.isStopped()") >= 3
                        && mainFlat.contains("for(inti=0;i<tasks.length();i++){if(OmegakoiTownRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<userHouses.length();i++){if(OmegakoiTownRequestGate.isStopped()){break;}"),
                "循环守卫数量不足，或任务/房屋循环未在熔断后退出"));

        out.add(new Check("既有业务语义保留：繁忙/可重试提前结束领奖、空响应跳过、领奖与收金日志口径不变",
                main.contains("else if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {")
                        && main.contains("小镇任务⏸服务端繁忙，本轮停止领取剩余奖励")
                        && main.contains("if (s == null || s.isEmpty()) {")
                        && main.contains("if (amount < 500)")
                        && mainCode.contains("OmegakoiTownRequestGate.isStopped()")
                        && count(main, "OmegakoiTownRpcCall.") == 6,
                "既有繁忙提前结束/空响应保护/收金阈值或日志口径被破坏"));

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
        out.add(new Check("拒绝返回空对象的空安全兼容，预算测试覆盖 10 类新分类且具备小镇审计与闸门测试资产",
                rpcCode.contains("return \"{}\";")
                        && hasTests && coversCats,
                "闸门拒绝未返回空对象，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 OmegakoiTownRequestAuditTest / OmegakoiTownGateTest"));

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
            System.out.println("用法：OmegakoiTownRequestAudit <repoRoot>");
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
