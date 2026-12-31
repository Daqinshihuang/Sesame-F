package io.github.daqinshihuang.sesame.model.task.antOrchard;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 芭芭农场（{@code antOrchard/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antOrchard.OrchardRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类农场每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（成功口径 / 上限不熔断整轮）、暂停语义、RPC 统一入口与分类映射、
 * 固定休眠清零（含子流程与 MTOP 收获）、主轮重置与步骤熔断退出、循环守卫、
 * 拒绝返回空对象的空安全兼容、测试资产。
 * 未改基线应 0/12。
 */
public final class OrchardRequestAudit {

    private OrchardRequestAudit() {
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

    private static final String O = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antOrchard/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TO = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antOrchard/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String ORCHARD_BUDGET = O + "OrchardBudget.java";
    private static final String GATE = O + "OrchardRequestGate.java";
    private static final String RPC = O + "AntOrchardRpcCall.java";
    private static final String MAIN = O + "AntOrchard.java";
    private static final String AGRI = O + "AgriSupport.java";
    private static final String STAY = O + "AntOrchardGameStayTask.java";
    private static final String HARVEST = O + "AntOrchardAutoHarvest.java";
    private static final String FORGE = O + "AntOrchardDrawTaskForge.java";
    private static final String LINK = O + "FarmOrchardLink.java";
    private static final String CHANGE_SEED = O + "OrchardChangeSeed.java";
    private static final String BREAKTHROUGH = O + "OrchardBreakthrough.java";
    private static final String TEAM = O + "OrchardTeam.java";
    private static final String RABBIT = O + "OrchardRabbitGain.java";
    private static final String TEAM_INTIMACY = O + "OrchardTeamIntimacy.java";
    private static final String INTIMACY = O + "OrchardTeamIntimacy.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TO + "OrchardRequestAuditTest.java";
    private static final String GATE_TEST = TO + "OrchardRequestGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_ORCHARD_HOME", "CAT_ORCHARD_CARE", "CAT_ORCHARD_HARVEST", "CAT_ORCHARD_TASK",
            "CAT_ORCHARD_FRIEND", "CAT_ORCHARD_DRAW", "CAT_ORCHARD_ACTIVITY", "CAT_ORCHARD_AD",
            "CAT_ORCHARD_GAME", "CAT_ORCHARD_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String orchardBudget = read(repoRoot, ORCHARD_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String agri = stripComments(read(repoRoot, AGRI));
        String stay = stripComments(read(repoRoot, STAY));
        String harvest = stripComments(read(repoRoot, HARVEST));
        String forge = stripComments(read(repoRoot, FORGE));
        String link = stripComments(read(repoRoot, LINK));
        String changeSeed = stripComments(read(repoRoot, CHANGE_SEED));
        String breakthrough = stripComments(read(repoRoot, BREAKTHROUGH));
        String team = stripComments(read(repoRoot, TEAM));
        String intimacy = stripComments(read(repoRoot, INTIMACY));
        String rabbit = stripComments(read(repoRoot, RABBIT));
        String teamIntimacy = stripComments(read(repoRoot, TEAM_INTIMACY));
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
        out.add(new Check("每日预算新增 10 类农场分类并配上限与中文标签",
                allCats && budget.contains("CAT_ORCHARD_HOME = \"orchard.home\""),
                "MemberActionBudget 未覆盖农场主页/照料/收获/任务/好友/抽奖/活动/广告/游戏/其它分类的限额与标签"));

        out.add(new Check("农场每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                orchardBudget.contains("orchard_daily_budget.json")
                        && orchardBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && orchardBudget.contains("new MemberActionBudget(")
                        && orchardBudget.contains("public static boolean consume(String category)")
                        && orchardBudget.contains("orchard::budget::")
                        && orchardBudget.contains("MemberClock.dayScoped(")
                        && gate.contains("OrchardBudget::consume")
                        && orchardBudget.contains("public static void roll()"),
                "农场预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 800 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 800")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_CARE.equals(category)) {\n            return 240;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_GAME.equals(category)) {\n            return 120;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_DRAW.equals(category)) {\n            return 100;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_AD.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_TASK.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_FRIEND.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_ACTIVITY.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_HOME.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_ORCHARD_HARVEST.equals(category)) {\n            return 40;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（施肥 200 次与乐园/抽抽乐循环会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；成功口径与上限类按收尾不熔断整轮",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("if (jo.optBoolean(\"success\", false) || jo.optBoolean(\"isSuccess\", false)) {")
                        && gate.contains("if (\"100000000\".equals(jo.optString(\"code\", \"\").trim())) {")
                        && gate.contains("if (\"0\".equals(jo.optString(\"errCode\", \"\").trim())) {")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("all.contains(\"1009\")")
                        && gate.contains("all.contains(\"CHEATING TRAFFIC\")")
                        && gate.contains("MemberResultPolicy.codeEquals(jo, \"102\")")
                        && gate.contains("all.contains(\"400000040\")")
                        && gate.contains("all.contains(\"1004\")")
                        && gate.contains("all.contains(\"已领取\") || all.contains(\"已领完\")")
                        && gate.contains("all.contains(\"今日上限\")")
                        && gate.contains("all.contains(\"H54\") || all.contains(\"602\")")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        OrchardBudget.roll();\n    }"),
                "allow 顺序不对；或「已领取/今日上限」被误判为熔断整轮（会连带阻断同一轮的任务/好友/活动步骤）"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重广告/任务停留间隔，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与结果都登记并节拍等待，拒绝返回空对象；仅存一处 requestString",
                rpcCode.contains("if (!OrchardRequestGate.allow(requestKey(api, detail), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, args, tryCount, retryInterval);")
                        && rpcCode.contains("OrchardRequestGate.recordFailure();")
                        && rpcCode.contains("OrchardRequestGate.record(resp);")
                        && rpcCode.contains("OrchardRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("TaskAlternative.request(bizKey, taskSceneCode, VERSION, \"ORCHARD\")"),
                "call() 未门控 / 异常未登记 / 结果未分级 / 未节拍等待，或仍有 requestString 绕过 call"));

        out.add(new Check("方法→分类映射完整：主页/照料/收获/任务/好友/抽奖/活动/广告/游戏 + categoryOf 与 requestKey",
                rpc.contains(".antfarm.orchardIndex")
                        && rpc.contains(".antfarm.orchardSpreadManure")
                        && rpc.contains(".antfarm.orchardListTask")
                        && rpc.contains(".antfarm.doFarmTask")
                        && rpc.contains(".antfarm.orchardSelectSeed")
                        && rpc.contains(".antiepdrawprod.drawantorchard")
                        && rpc.contains(".antorchard.querySubplotsActivity")
                        && rpc.contains(".adtask.biz.mobilegw.service.interaction")
                        && rpc.contains(".antorchard.queryGameCenter")
                        && rpc.contains("static String categoryOf(String api, String args)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：主类/子流程 40 处 sleep 全改 pause，子流程与 MTOP 收获也走统一入口",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !agri.contains("TimeUtil.sleep")
                        && !agri.contains("Thread.sleep")
                        && !stay.contains("TimeUtil.sleep")
                        && !stay.contains("Thread.sleep")
                        && !harvest.contains("TimeUtil.sleep")
                        && !harvest.contains("Thread.sleep")
                        && !forge.contains("TimeUtil.sleep")
                        && !forge.contains("Thread.sleep")
                        && !link.contains("TimeUtil.sleep")
                        && !link.contains("Thread.sleep")
                        && !changeSeed.contains("TimeUtil.sleep")
                        && !changeSeed.contains("Thread.sleep")
                        && !breakthrough.contains("TimeUtil.sleep")
                        && !breakthrough.contains("Thread.sleep")
                        && mainCode.contains("OrchardRequestGate.pause(")
                        && count(mainCode, "OrchardRequestGate.pause(") >= 18
                        && !rpcCode.contains("TimeUtil.sleep")
                        && stay.contains("AntOrchardRpcCall.call(")
                        && !stay.contains("ApplicationHook.requestString")
                        && harvest.contains("OrchardRequestGate.allow(")
                        && harvest.contains("MtopCaller.call("),
                "主类/子流程仍残留固定 sleep 或子 RPC 绕过统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，开园/任务/施肥/抽抽乐/助农/广告/游戏按 checkStopped 收敛",
                main.contains("OrchardRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!OrchardRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"开园检查\")) {")
                        && mainCode.contains("if (checkStopped(\"农场任务\")) {")
                        && mainCode.contains("if (checkStopped(\"农场施肥\")) {")
                        && mainCode.contains("if (checkStopped(\"农场抽抽乐\")) {")
                        && mainCode.contains("if (checkStopped(\"助农行动\")) {")
                        && mainCode.contains("if (checkStopped(\"广告肥料\")) {")
                        && mainCode.contains("if (checkStopped(\"游戏时长\")) {")
                        && mainCode.contains("if (checkStopped(\"自动收获\")) {")
                        && mainCode.contains("if (checkStopped(\"限时挑战\")) {")
                        && count(mainCode, "checkStopped(") >= 15,
                "主流程未每轮重置闸门，或开园/任务/施肥/抽抽乐/助农/广告/游戏等步骤未在熔断后收敛"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        String agriFlat = agri.replaceAll("\\s+", "");
        String stayFlat = stay.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：任务逐条/施肥/好友助力/抽抽乐/助农刮卡/广告/游戏时长/自动收获循环均在熔断后退出",
                count(mainCode, "if (OrchardRequestGate.isStopped()) {") >= 40
                        && mainFlat.contains("for(StringfriendId:friendList){if(OrchardRequestGate.isStopped()){break;}")
                        && mainFlat.contains("while(blance>=5){if(OrchardRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<10;i++){if(OrchardRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<55;i++){if(OrchardRequestGate.isStopped()){break;}")
                        && count(agri, "if (OrchardRequestGate.isStopped()) {") >= 3
                        && agriFlat.contains("for(inti=0;i<stages.length();i++){if(OrchardRequestGate.isStopped()){break;}")
                        && count(stay, "if (OrchardRequestGate.isStopped()) {") >= 3
                        && stayFlat.contains("for(StayTaskInfotaskInfo:taskList){if(OrchardRequestGate.isStopped()){break;}")
                        && count(harvest, "if (OrchardRequestGate.isStopped()) {") >= 6
                        && count(changeSeed, "if (OrchardRequestGate.isStopped()) {") >= 6
                        && count(team, "if (OrchardRequestGate.isStopped()) {") >= 11,
                "循环守卫数量不足，或施肥/好友/抽抽乐/广告/游戏时长等关键循环未在熔断后退出"));

        out.add(new Check("拒绝返回空对象的空安全兼容：闸门拒绝返回 {}，MTOP 子流程同样经闸门登记与节拍",
                rpcCode.contains("return \"{}\";")
                        && !rpcCode.contains("return null;")
                        && mainCode.contains("MessageUtil.checkResultCode(TAG,")
                        && stay.contains("AntOrchardRpcCall.call(")
                        && harvest.contains("OrchardRequestGate.allow(")
                        && harvest.contains("MtopCaller.call(")
                        && breakthrough.contains("OrchardRequestGate.allow(")
                        && breakthrough.contains("MtopCaller.call(")
                        && changeSeed.contains("OrchardRequestGate.allow(")
                        && changeSeed.contains("MtopCaller.call(")
                        && rabbit.contains("OrchardRequestGate.allow(")
                        && rabbit.contains("MtopCaller.call(")
                        && teamIntimacy.contains("OrchardRequestGate.allow(")
                        && teamIntimacy.contains("MtopCaller.call("),
                "闸门拒绝未返回空对象或 RPC 仍有 null 返回，或有 MTOP 子流程未走统一闸门"));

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
        out.add(new Check("预算测试覆盖 10 类新分类并具备农场审计与闸门测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(242)，或缺少 OrchardRequestAuditTest / OrchardRequestGateTest"));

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
            System.out.println("用法：OrchardRequestAudit <repoRoot>");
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
