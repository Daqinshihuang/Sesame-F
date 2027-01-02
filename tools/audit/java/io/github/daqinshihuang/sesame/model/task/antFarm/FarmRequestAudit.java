package io.github.daqinshihuang.sesame.model.task.antFarm;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 蚂蚁庄园（{@code antFarm/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antFarm.FarmRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类庄园每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（memo=SUCCESS / 上限不熔断整轮）、暂停语义、RPC 统一入口与分类映射、
 * 固定休眠清零、主轮重置与步骤熔断退出、循环守卫、拒绝返回空对象的空安全兼容、测试资产。
 * 未改基线应 0/12。
 */
public final class FarmRequestAudit {

    private FarmRequestAudit() {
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

    private static final String F = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antFarm/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TF = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antFarm/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String FARM_BUDGET = F + "FarmBudget.java";
    private static final String GATE = F + "FarmRequestGate.java";
    private static final String RPC = F + "AntFarmRpcCall.java";
    private static final String MAIN = F + "AntFarm.java";
    private static final String KITCHEN = F + "AntKitchen.java";
    private static final String CHICKEN = F + "ChickenKitchen.java";
    private static final String KITCHEN_RPC = F + "AntKitchenRpcCall.java";
    private static final String DAILY_RPC = F + "DadaDailyRpcCall.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TF + "FarmRequestAuditTest.java";
    private static final String GATE_TEST = TF + "FarmRequestGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_FARM_HOME", "CAT_FARM_FEED", "CAT_FARM_FRIEND", "CAT_FARM_TASK", "CAT_FARM_HARVEST",
            "CAT_FARM_KITCHEN", "CAT_FARM_CHICKEN", "CAT_FARM_GAME", "CAT_FARM_DONATE", "CAT_FARM_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String farmBudget = read(repoRoot, FARM_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String kitchen = read(repoRoot, KITCHEN);
        String kitchenCode = stripComments(kitchen);
        String chicken = read(repoRoot, CHICKEN);
        String chickenCode = stripComments(chicken);
        String kitchenRpcCode = stripComments(read(repoRoot, KITCHEN_RPC));
        String dailyRpcCode = stripComments(read(repoRoot, DAILY_RPC));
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
        out.add(new Check("每日预算新增 10 类庄园分类并配上限与中文标签",
                allCats && budget.contains("CAT_FARM_HOME = \"farm.home\""),
                "MemberActionBudget 未覆盖庄园主页/投喂/好友/任务/收成/厨房/家庭/乐园/捐蛋/其它分类的限额与标签"));

        out.add(new Check("庄园每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                farmBudget.contains("farm_daily_budget.json")
                        && farmBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && farmBudget.contains("new MemberActionBudget(")
                        && farmBudget.contains("public static boolean consume(String category)")
                        && farmBudget.contains("farm::budget::")
                        && farmBudget.contains("MemberClock.dayScoped(")
                        && gate.contains("FarmBudget::consume")
                        && farmBudget.contains("public static void roll()"),
                "庄园预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 600 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 600")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_FARM_GAME.equals(category)) {\n            return 100;")
                        && gate.contains("if (MemberActionBudget.CAT_FARM_FEED.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_FARM_FRIEND.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_FARM_TASK.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_FARM_KITCHEN.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_FARM_HARVEST.equals(category)) {\n            return 20;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（乐园与投喂/好友循环会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；memo=SUCCESS 判成功，上限类按收尾不熔断整轮",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("if (\"SUCCESS\".equalsIgnoreCase(jo.optString(\"memo\", \"\").trim())) {\n            return true;\n        }")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (all.contains(\"1009\")")
                        && gate.contains("if (MemberResultPolicy.codeEquals(jo, \"102\")")
                        && gate.contains("if (all.contains(\"400000040\")")
                        && gate.contains("if (all.contains(\"1004\")")
                        && gate.contains("all.contains(\"已领取\") || all.contains(\"已领完\")")
                        && gate.contains("all.contains(\"今日上限\")")
                        && gate.contains("return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        FarmBudget.roll();\n    }"),
                "allow 顺序不对；或「已领取/今日上限」被误判为熔断整轮（会连带阻断同一轮的任务/好友/家庭步骤）"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重任务停留/抽奖间隔，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与结果都登记并节拍等待，拒绝返回空对象；仅存一处 requestString",
                rpcCode.contains("if (!FarmRequestGate.allow(requestKey(api, detail), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, args, tryCount, retryInterval);")
                        && rpcCode.contains("FarmRequestGate.recordFailure();")
                        && rpcCode.contains("FarmRequestGate.record(resp);")
                        && rpcCode.contains("FarmRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("TaskAlternative.request(bizKey, taskSceneCode, VERSION)"),
                "call() 未门控 / 异常未登记 / 结果未分级 / 未节拍等待，或仍有 requestString 绕过 call"));

        out.add(new Check("方法→分类映射完整：主页/投喂/好友/任务/收成/厨房/家庭/乐园/捐蛋 + categoryOf 与 requestKey",
                rpc.contains(".antfarm.listFarmTask")
                        && rpc.contains(".antfarm.doFarmTask")
                        && rpc.contains(".antfarm.enterFarm")
                        && rpc.contains(".antfarm.feedAnimal")
                        && rpc.contains(".antfarm.feedFriendAnimal")
                        && rpc.contains(".antfarm.harvestProduce")
                        && rpc.contains(".antfarm.enterKitchen")
                        && rpc.contains(".antfarm.enterFamily")
                        && rpc.contains(".antfarm.drawMachine")
                        && rpc.contains(".charitygamecenter.getMallHome")
                        && rpc.contains(".antfarm.getCharityAccount")
                        && rpc.contains(".antfarm.donation")
                        && rpc.contains("AI_KITCHEN")
                        && rpc.contains("DRAW_MACHINE")
                        && rpc.contains("FAMILY_TASK")
                        && rpc.contains("static String categoryOf(String api, String args)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺接口族或场景码分流，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：主类/厨房/大厨 50 处 sleep 全改 pause，子 RPC 也走统一入口",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !kitchenCode.contains("TimeUtil.sleep")
                        && !kitchenCode.contains("Thread.sleep")
                        && !chickenCode.contains("TimeUtil.sleep")
                        && !chickenCode.contains("Thread.sleep")
                        && mainCode.contains("FarmRequestGate.pause(")
                        && count(mainCode, "FarmRequestGate.pause(") >= 30
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !kitchenRpcCode.contains("ApplicationHook.requestString")
                        && !dailyRpcCode.contains("ApplicationHook.requestString")
                        && kitchenRpcCode.contains("AntFarmRpcCall.call(")
                        && dailyRpcCode.contains("AntFarmRpcCall.call("),
                "主类/厨房仍残留固定 sleep 或子 RPC 绕过统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，进园/任务/厨房/家庭/睡觉按 checkStopped 收敛",
                main.contains("FarmRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!FarmRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (checkStopped(\"进入庄园\")) {")
                        && mainCode.contains("if (checkStopped(\"饲料任务\")) {")
                        && mainCode.contains("if (checkStopped(\"小鸡厨房\")) {")
                        && mainCode.contains("if (checkStopped(\"小鸡大厨\")) {")
                        && mainCode.contains("if (checkStopped(\"亲密家庭\")) {")
                        && mainCode.contains("if (checkStopped(\"小鸡睡觉起床\")) {")
                        && count(mainCode, "checkStopped(") >= 20,
                "主流程未每轮重置闸门，或进园/任务/厨房/家庭等步骤未在熔断后收敛"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：任务逐条/喂鸡帮喂/拜访好友/抽抽乐/乐园开箱/家庭任务/大厨做菜循环均在熔断后退出",
                count(mainCode, "if (FarmRequestGate.isStopped()) {") >= 40
                        && mainFlat.contains("for(Map.Entry<String,Integer>entry:feedFriendAnimalMap.entrySet()){if(FarmRequestGate.isStopped()){break;}")
                        && mainFlat.contains("while(Status.canVisitFriendToday(userId,countLimit)&&foodStock>=10){if(FarmRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(intround=0;round<2;round++){if(FarmRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<tasks.length();i++){if(FarmRequestGate.isStopped()){break;}")
                        && count(kitchenCode, "if (FarmRequestGate.isStopped()) {") >= 4
                        && count(chickenCode, "if (FarmRequestGate.isStopped()) {") >= 8,
                "循环守卫数量不足，或帮喂/拜访/抽抽乐/家庭任务等关键循环未在熔断后退出"));

        out.add(new Check("拒绝返回空对象的空安全兼容：闸门拒绝返回 {}，调用方 new JSONObject 不 NPE/不误记失败",
                rpcCode.contains("return \"{}\";")
                        && !rpcCode.contains("return null;")
                        && mainCode.contains("if (MessageUtil.checkMemo(TAG, jo)) {")
                        && kitchenRpcCode.contains("AntFarmRpcCall.call(")
                        && dailyRpcCode.contains("AntFarmRpcCall.call("),
                "闸门拒绝未返回空对象或 RPC 仍有 null 返回，调用方会出现 NPE / JSONException 被误记失败"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile()
                && new File(repoRoot, GATE_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(243, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("预算测试覆盖 10 类新分类并具备庄园审计与闸门测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(243)，或缺少 FarmRequestAuditTest / FarmRequestGateTest"));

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
            System.out.println("用法：FarmRequestAudit <repoRoot>");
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
