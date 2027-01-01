package io.github.daqinshihuang.sesame.model.task.antForest;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 蚂蚁森林（{@code antForest/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antForest.ForestRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类森林每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（成功口径 / 上限不熔断整轮）、暂停语义、RPC 统一入口与分类映射、
 * 子流程收口（绿色行动/生态生活/绿植浏览/批量收取）、固定休眠清零、主轮重置与步骤熔断退出、
 * 循环守卫、拒绝返回空对象的空安全兼容、测试资产。
 * 未改基线应 0/12。
 */
public final class ForestRequestAudit {

    private ForestRequestAudit() {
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

    private static final String F = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antForest/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TF = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antForest/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String FOREST_BUDGET = F + "ForestBudget.java";
    private static final String GATE = F + "ForestRequestGate.java";
    private static final String RPC = F + "AntForestRpcCall.java";
    private static final String MAIN = F + "AntForestV2.java";
    private static final String ENERGY = F + "AntForestEnergy.java";
    private static final String GREEN_LIFE = F + "GreenLifeRpcCall.java";
    private static final String ECO_LIFE = F + "EcoLifeRpcCall.java";
    private static final String BROWSE = F + "GreenPlantBrowse.java";
    private static final String READ_RPC = F + "ReadForestRpcCall.java";
    private static final String READ_TASK = F + "ReadForestTask.java";
    private static final String FRIEND_CLEANUP = F + "FriendCleanup.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TF + "ForestRequestAuditTest.java";
    private static final String GATE_TEST = TF + "ForestRequestGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_FOREST_HOME", "CAT_FOREST_COLLECT", "CAT_FOREST_TASK", "CAT_FOREST_GAME",
            "CAT_FOREST_PROP", "CAT_FOREST_TEAM", "CAT_FOREST_PATROL", "CAT_FOREST_MONOPOLY",
            "CAT_FOREST_MALL", "CAT_FOREST_OTHER"};

    /** 固定休眠改造涉及的 16 个主流程/子流程类（滑窗判断零残留）。 */
    private static final String[] SLEEP_FILES = {
            "AntForestEcoLife.java", "AntForestEnergy.java", "AntForestGame.java",
            "AntForestGreenLife.java", "AntForestPatrol.java", "AntForestProp.java",
            "AntForestPvp.java", "AntForestTask.java", "AntForestV2.java", "AntForestWater.java",
            "ForestChouChouLe.java", "FriendCleanup.java", "GreenPlantBrowse.java",
            "MultiplierCardPlanner.java", "ReadForestTask.java", "WhackMole.java"};

    /** 循环守卫统计范围：21 个含循环的流程类。 */
    private static final String[] ALL_GUARD_FILES = {
            "AntForestDress.java", "AntForestEcoLife.java", "AntForestEnergy.java",
            "AntForestEnergyLog.java", "AntForestGame.java", "AntForestGreenLife.java",
            "AntForestMall.java", "AntForestPatrol.java", "AntForestProp.java",
            "AntForestPvp.java", "AntForestTask.java", "AntForestTeam.java",
            "AntForestV2.java", "AntForestWater.java", "ForestChouChouLe.java",
            "FriendCleanup.java", "GreenPlantBrowse.java", "MultiplierCardPlanner.java",
            "Privilege.java", "ReadForestTask.java", "WhackMole.java"};

    /** 循环守卫分布的关键类（各文件至少达到的守卫数）。 */
    private static final String[][] GUARD_FILES = {
            {"AntForestTask.java", "20"}, {"AntForestGame.java", "12"},
            {"AntForestEnergyLog.java", "9"}, {"AntForestPatrol.java", "12"},
            {"AntForestProp.java", "10"}, {"MultiplierCardPlanner.java", "20"},
            {"AntForestV2.java", "11"}, {"FriendCleanup.java", "10"},
            {"AntForestEnergy.java", "15"}, {"AntForestDress.java", "3"}};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String forestBudget = read(repoRoot, FOREST_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String secKill = stripComments(read(repoRoot, F + "ForestVitalitySecKill.java"));
        // 零等待通道只允许秒杀专用类消费：其它森林类出现 Ungated( 即视为绕过统一闸门
        boolean ungatedOnlyInSecKill = true;
        String[] siblings = new File(repoRoot, F).list();
        if (siblings != null) {
            for (String name : siblings) {
                if (!name.endsWith(".java") || "AntForestRpcCall.java".equals(name)
                        || "ForestVitalitySecKill.java".equals(name)
                        || name.contains("Audit")) {
                    continue;
                }
                if (stripComments(read(repoRoot, F + name)).contains("Ungated(")) {
                    ungatedOnlyInSecKill = false;
                    break;
                }
            }
        }
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String energy = stripComments(read(repoRoot, ENERGY));
        String greenLife = stripComments(read(repoRoot, GREEN_LIFE));
        String ecoLife = stripComments(read(repoRoot, ECO_LIFE));
        String browse = stripComments(read(repoRoot, BROWSE));
        String readRpc = stripComments(read(repoRoot, READ_RPC));
        String readTask = stripComments(read(repoRoot, READ_TASK));
        String friendCleanup = stripComments(read(repoRoot, FRIEND_CLEANUP));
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
        out.add(new Check("每日预算新增 10 类森林分类并配上限与中文标签",
                allCats && budget.contains("CAT_FOREST_HOME = \"forest.home\"")
                        && budget.contains("CAT_FOREST_COLLECT = \"forest.collect\"")
                        && budget.contains("CAT_FOREST_MONOPOLY = \"forest.monopoly\""),
                "MemberActionBudget 未覆盖森林主页/收能量/任务/游戏/道具/合种/巡护/大富翁/商城/其它分类的限额与标签"));

        out.add(new Check("森林每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                forestBudget.contains("forest_daily_budget.json")
                        && forestBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && forestBudget.contains("new MemberActionBudget(")
                        && forestBudget.contains("public static boolean consume(String category)")
                        && forestBudget.contains("forest::budget::")
                        && forestBudget.contains("MemberClock.dayScoped(")
                        && forestBudget.contains("蚂蚁森林⏭️今日请求已达上限[")
                        && gate.contains("ForestBudget::consume")
                        && forestBudget.contains("public static void roll()"),
                "森林预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 1000 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 1000")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_COLLECT.equals(category)) {\n            return 240;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_GAME.equals(category)) {\n            return 120;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_TASK.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_MONOPOLY.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_PROP.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_TEAM.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_PATROL.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_HOME.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_FOREST_MALL.equals(category)) {\n            return 40;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（好友批量收能量/能量雨/打地鼠循环会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算（收取主链路不吃预算、拦截原因可观测）；成功口径与上限类按收尾不熔断整轮",
                gate.contains("if (GATE.isStopped()) {")
                        && gate.contains("if (!GATE.tryRequest(key, maxAttemptsFor(category))) {")
                        && gate.contains("GovernanceDiagnostics.record(")
                        && gate.contains("if (isCoreApi(key)) {")
                        && gate.contains("return GATE.consumeBudget(category);")
                        && gate.contains("private static final Set<String> CORE_APIS")
                        && gate.contains("\"alipay.antforest.forest.h5.queryHomePage\"")
                        && gate.contains("\"alipay.antforest.forest.h5.queryFriendHomePage\"")
                        && gate.contains("\"alipay.antmember.forest.h5.collectEnergy\"")
                        && gate.contains("if (jo.optBoolean(\"success\", false) || jo.optBoolean(\"isSuccess\", false)) {")
                        && gate.contains("if (\"100\".equals(resultCode) || \"SUCCESS\".equalsIgnoreCase(resultCode)) {")
                        && gate.contains("if (\"SUCCESS\".equalsIgnoreCase(jo.optString(\"memo\", \"\").trim())) {")
                        && gate.contains("if (\"100000000\".equals(jo.optString(\"code\", \"\").trim())) {")
                        && gate.contains("if (\"0\".equals(jo.optString(\"errCode\", \"\").trim())) {")
                        && gate.contains("ret.optString(0, \"\").toUpperCase(Locale.ROOT).contains(\"SUCCESS\")")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("all.contains(\"1009\")")
                        && gate.contains("all.contains(\"CHEATING TRAFFIC\")")
                        && gate.contains("hasCode(jo, \"102\")")
                        && gate.contains("all.contains(\"400000040\")")
                        && gate.contains("all.contains(\"1004\")")
                        && gate.contains("all.contains(\"已领取\") || all.contains(\"已领完\")")
                        && gate.contains("all.contains(\"今日上限\")")
                        && gate.contains("all.contains(\"H54\") || all.contains(\"602\")")
                        && gate.contains("all.contains(\"已收取\") || all.contains(\"已收完\")")
                        && gate.contains("all.contains(\"已浇水\") || all.contains(\"已浇\")")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        ForestBudget.roll();\n    }"),
                "allow 顺序不对；或「已领取/今日上限/已收取/已浇水」被误判为熔断整轮（会连带阻断同一轮的其他好友/任务/游戏步骤）"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重任务停留/收取间隔，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与结果都登记并节拍等待，拒绝返回空对象；requestString 仅存 call 与秒杀专用 callUngated",
                rpcCode.contains("if (!ForestRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data, headers, tryCount, retryInterval);")
                        && rpcCode.contains("ForestRequestGate.recordFailure();")
                        && rpcCode.contains("ForestRequestGate.record(resp);")
                        && rpcCode.contains("ForestRequestGate.sleep();")
                        && rpcCode.contains("static String call(RpcEntity entity) {\n        if (entity == null) {\n            return \"{}\";\n        }")
                        && count(rpcCode, "ApplicationHook.requestString(") == 2
                        && rpcCode.contains("private static String call(String api, String data, String headers, int tryCount, int retryInterval)")
                        && rpcCode.contains("static String callUngated(String api, String data) {\n        return ApplicationHook.requestString(api, data, null, 1, -1);\n    }")
                        && secKill.contains("AntForestRpcCall.exchangeBenefitUngated(")
                        && secKill.contains("AntForestRpcCall.itemListUngated(")
                        && secKill.contains("MemberRequestGate GATE")
                        && ungatedOnlyInSecKill,
                "call() 未门控 / 异常未登记 / 结果未分级 / 未节拍等待，或零等待通道被秒杀类以外的代码使用"));

        out.add(new Check("方法→分类映射完整：大富翁/巡护/合种/游戏/道具/收能量/任务/商城/主页 + categoryOf 与 requestKey",
                rpc.contains("lower.startsWith(\"alipay.antisle.monopoly.\")")
                        && rpc.contains(".queryuserpatrol")
                        && rpc.contains(".patrolgo")
                        && rpc.contains(".teamwater")
                        && rpc.contains("alipay.greenmatrix.rpc.h5.love.")
                        && rpc.contains(".exchangetree")
                        && rpc.contains("energyrain")
                        && rpc.contains("whackmole")
                        && rpc.contains("com.alipay.charitygamecenter.")
                        && rpc.contains("com.alipay.antiepdrawprod.")
                        && rpc.contains(".collectenergy")
                        && rpc.contains(".forfriendcollectenergy")
                        && rpc.contains(".protectbubble")
                        && rpc.contains("com.alipay.antieptask.")
                        && rpc.contains("alipay.membertangram.")
                        && rpc.contains("com.alipay.creditapollon.")
                        && rpc.contains("alipay.ecolife.rpc.")
                        && rpc.contains(".queryhomepage")
                        && rpc.contains("static String categoryOf(String api, String data)")
                        && rpc.contains("static String requestKey(String api, String data)")
                        && rpc.contains("private static String detailOf(String data)"),
                "分类映射缺接口族或顺序有误，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("子入口收口与空对象安全：绿色行动/生态生活/绿植浏览/批量收取接入统一闸门，阅读 HTTP 不走支付宝 RPC，拒绝返回 {}",
                count(greenLife, "AntForestRpcCall.call(") == 5
                        && !greenLife.contains("ApplicationHook.requestString")
                        && count(ecoLife, "AntForestRpcCall.call(") == 5
                        && !ecoLife.contains("ApplicationHook.requestString")
                        && browse.contains("AntForestRpcCall.call(")
                        && !browse.contains("ApplicationHook.requestString")
                        && energy.contains("ApplicationHook.requestObject(rpcEntity, 0, 0);")
                        && energy.contains("if (!ForestRequestGate.allow(AntForestRpcCall.requestKey(reqMethod, reqData),")
                        && energy.contains("noteSkipReason(why);")
                        && energy.contains("收取能量⏸")
                        && energy.contains("ForestRequestGate.recordFailure();")
                        && energy.contains("ForestRequestGate.record(rpcEntity.getResponseString());")
                        && energy.contains("ForestRequestGate.sleep();")
                        && read(repoRoot, READ_RPC).contains("m.zhangwenwh.com")
                        && count(readRpc, "ApplicationHook.requestString(") == 0
                        && rpcCode.contains("return \"{}\";")
                        && mainCode.contains("MessageUtil.checkResultCode(TAG,")
                        && !mainCode.contains("return null;"),
                "子 RPC 类仍有 requestString 绕过 call，或批量收取 requestObject 未门控/未登记，或拒绝/异常路径未返回空对象"));

        boolean noFixedSleep = true;
        int pauseCount = 0;
        for (String name : SLEEP_FILES) {
            String src = stripComments(read(repoRoot, F + name));
            if (src.contains("TimeUtil.sleep") || src.contains("Thread.sleep")) {
                noFixedSleep = false;
                break;
            }
            pauseCount += count(src, "ForestRequestGate.pause(");
        }
        out.add(new Check("固定休眠清零：16 个主流程/子流程类共 83 处 sleep 全改 pause",
                noFixedSleep && pauseCount >= 83 && gate.contains("TimeUtil.sleep(min - spent)"),
                "主流程/子流程仍残留固定 sleep，或 pause 改写数量与 83 处不符"));

        out.add(new Check("主轮重置与步骤熔断退出：run/manual 入口 beginRound，24 个步骤阶段按 checkStopped 收敛，独立入口同样重置",
                count(mainCode, "ForestRequestGate.beginRound();") == 3
                        && mainCode.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!ForestRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"组队模式切换\")) {")
                        && mainCode.contains("if (checkStopped(\"先浇水\")) {")
                        && mainCode.contains("if (checkStopped(\"能量雨\")) {")
                        && mainCode.contains("if (checkStopped(\"绿色行动\")) {")
                        && mainCode.contains("if (checkStopped(\"收取自己能量\")) {")
                        && mainCode.contains("if (checkStopped(\"收取好友能量\")) {")
                        && mainCode.contains("if (checkStopped(\"好友浇水\")) {")
                        && mainCode.contains("if (checkStopped(\"PK能量\")) {")
                        && mainCode.contains("if (checkStopped(\"任务列表与领奖\")) {")
                        && mainCode.contains("if (checkStopped(\"森林集市\")) {")
                        && mainCode.contains("if (checkStopped(\"1V1能量挑战\")) {")
                        && count(mainCode, "checkStopped(") >= 25
                        && readTask.contains("ForestRequestGate.beginRound();")
                        && friendCleanup.contains("ForestRequestGate.beginRound();"),
                "主流程未每轮重置闸门，或任务/游戏/收能量/浇水/道具/集市/步骤未在熔断后收敛"));

        int guardTotal = 0;
        boolean guardsPerFile = true;
        for (String name : ALL_GUARD_FILES) {
            guardTotal += count(stripComments(read(repoRoot, F + name)), "if (ForestRequestGate.isStopped()) {");
        }
        for (String[] pair : GUARD_FILES) {
            int n = count(stripComments(read(repoRoot, F + pair[0])), "if (ForestRequestGate.isStopped()) {");
            if (n < Integer.parseInt(pair[1])) {
                guardsPerFile = false;
                break;
            }
        }
        String gameFlat = stripComments(read(repoRoot, F + "AntForestGame.java")).replaceAll("\\s+", "");
        String taskFlat = stripComments(read(repoRoot, F + "AntForestTask.java")).replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：任务逐条/好友能量/能量雨/打地鼠/道具/大富翁/巡护/好友清理循环均在熔断后退出",
                guardTotal >= 186
                        && guardsPerFile
                        && gameFlat.contains("for(")
                        && gameFlat.contains("if(ForestRequestGate.isStopped()){break;}")
                        && taskFlat.contains("if(ForestRequestGate.isStopped()){break;}")
                        && count(stripComments(read(repoRoot, F + "MultiplierCardPlanner.java")), "if (ForestRequestGate.isStopped()) {") >= 20,
                "循环守卫数量不足（应 >=186，实际 186：活力值普通兑换下线后减少 2 处），或关键循环未在熔断后退出"));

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
        out.add(new Check("预算测试覆盖 10 类新分类并具备森林审计与闸门测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(242)，或缺少 ForestRequestAuditTest / ForestRequestGateTest"));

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
            System.out.println("用法：ForestRequestAudit <repoRoot>");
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
