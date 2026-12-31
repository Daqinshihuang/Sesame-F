package io.github.daqinshihuang.sesame.model.task.antDodo;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 神奇物种（{@code antDodo/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antDodo.DodoRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：9 类物种每日预算、物种预算落盘与闸门注入、请求闸门参数、门控与结果分级语义、
 * 暂停语义、RPC 统一入口与分类映射、固定休眠清零、主轮重置与熔断退出、循环守卫、响应解析空安全、
 * 测试资产。未改基线应 0/12。
 */
public final class DodoRequestAudit {

    private DodoRequestAudit() {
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

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antDodo/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antDodo/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String DODO_BUDGET = S + "DodoBudget.java";
    private static final String GATE = S + "DodoRequestGate.java";
    private static final String RPC = S + "AntDodoRpcCall.java";
    private static final String MAIN = S + "AntDodo.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = AT + "DodoRequestAuditTest.java";
    private static final String GATE_TEST = AT + "DodoRequestGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_DODO_HOME", "CAT_DODO_TASK", "CAT_DODO_COLLECT", "CAT_DODO_PROP", "CAT_DODO_BOOK",
            "CAT_DODO_GIFT", "CAT_DODO_FRIEND", "CAT_DODO_CARD", "CAT_DODO_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String dodoBudget = read(repoRoot, DODO_BUDGET);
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
        out.add(new Check("每日预算新增 9 类物种分类并配上限与中文标签",
                allCats && budget.contains("CAT_DODO_HOME = \"dodo.home\""),
                "MemberActionBudget 未覆盖物种主页/任务/抽卡/道具/图鉴/赠卡/好友/刮卡/其它分类的限额与标签"));

        out.add(new Check("物种每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                dodoBudget.contains("antdodo_daily_budget.json")
                        && dodoBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && dodoBudget.contains("new MemberActionBudget(")
                        && dodoBudget.contains("public static boolean consume(String category)")
                        && dodoBudget.contains("antdodo::budget::")
                        && dodoBudget.contains("DodoClock.dayScoped(")
                        && gate.contains("DodoBudget::consume")
                        && dodoBudget.contains("public static void roll()"),
                "物种预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 300 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 300")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_DODO_TASK.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_DODO_BOOK.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_DODO_PROP.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_DODO_GIFT.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_DODO_HOME.equals(category)) {\n            return 12;")
                        && gate.contains("if (MemberActionBudget.CAT_DODO_FRIEND.equals(category)) {\n            return 4;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（任务探针重拉、图鉴翻页、赠卡与道具循环会被误熔断）"));

        out.add(new Check("门控语义：熔断优先、同 key 尝试上限、分类预算，结果按物种分级登记",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("GATE.record(toMemberOutcome(DodoResultPolicy.classify(new JSONObject(raw))));")
                        && gate.contains("case ALREADY_DONE:\n                return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("case QUOTA_FULL:\n                return MemberResultPolicy.Outcome.QUOTA_LIMIT;")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        DodoBudget.roll();\n    }"),
                "allow 顺序不是 熔断→尝试上限→预算，或结果登记未走物种分级/业务日滚动"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重原有业务间隔，或熔断后仍等待"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与响应都登记并节拍等待，拒绝时返回 null",
                rpcCode.contains("if (!DodoRequestGate.allow(requestKey(api, detail), category)) {\n            return null;\n        }")
                        && rpcCode.contains("DodoRequestGate.recordFailure();")
                        && rpcCode.contains("DodoRequestGate.record(raw);")
                        && rpcCode.contains("DodoRequestGate.sleep();")
                        && rpcCode.contains("raw = ApplicationHook.requestString(api, args);"),
                "call() 未门控 / 异常未登记 / 响应未分级 / 未节拍等待，或绕过 call 直接发 RPC"));

        out.add(new Check("方法→分类映射完整：主页 / 任务 / 抽卡 / 道具 / 图鉴 / 赠卡 / 好友 / 刮卡 / 其它",
                rpc.contains("alipay.antdodo.rpc.h5.homePage")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryAnimalStatus")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryMyAchievement")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryMedalAndConfig")
                        && rpc.contains("alipay.antdodo.rpc.h5.taskEntrance")
                        && rpc.contains("alipay.antdodo.rpc.h5.taskList")
                        && rpc.contains("com.alipay.antiep.finishTask")
                        && rpc.contains("com.alipay.antiep.receiveTaskAward")
                        && rpc.contains("alipay.antdodo.rpc.h5.propList")
                        && rpc.contains("alipay.antdodo.rpc.h5.consumeProp")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryBookList")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryBookInfo")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryBookAnimalList")
                        && rpc.contains("alipay.antdodo.rpc.h5.generateBookMedal")
                        && rpc.contains("alipay.antdodo.rpc.h5.social")
                        && rpc.contains("alipay.antdodo.rpc.h5.queryFriend")
                        && rpc.contains("alipay.antdodo.rpc.h5.scratchCard")
                        && rpc.contains("static String categoryOf(String api, String args)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺方法，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：物种 RPC 只保留 call 内一处 requestString，主类不再 sleep / TaskRateLimiter / 直达请求",
                count(rpcCode, "ApplicationHook.requestString(") == 1
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !mainCode.contains("TaskRateLimiter")
                        && !mainCode.contains("ApplicationHook.requestString")
                        && mainCode.contains("DodoRequestGate.pause("),
                "物种包仍残留固定 sleep / TaskRateLimiter / 绕过闸门的 requestString，或未接入 pause"));

        out.add(new Check("主轮重置与熔断退出：每轮 beginRound，主流程步骤之间按 isStopped 收敛",
                main.contains("DodoRequestGate.beginRound();")
                        && mainCode.contains("if (!dodoInfo()) {")
                        && mainCode.contains("if (DodoRequestGate.isStopped()) {\n                    Log.record(\"神奇物种⏹️本轮请求已熔断提前结束：\" + DodoRequestGate.stopDetail());\n                } else {")
                        && count(mainCode, "if (DodoRequestGate.isStopped()) {") >= 20,
                "主流程未每轮重置闸门，或主流程各步骤未在熔断后收敛"));

        out.add(new Check("循环守卫覆盖：抽卡 / 任务 / 道具 / 图鉴翻页 / 赠卡 / 刮卡 / 帮抽 / 持卡统计循环均在熔断后退出",
                mainCode.contains("do {\n                    if (DodoRequestGate.isStopped()) {\n                        break;\n                    }\n                    JSONObject jo = parse(AntDodoRpcCall.queryBookAnimalList(18, pageStart));")
                        && mainCode.contains("for (int j = 0; j < leftFreeQuota; j++) {\n                        if (DodoRequestGate.isStopped()) {\n                            break;\n                        }")
                        && mainCode.contains("for (int i = 0; i < taskGroupInfoList.length(); i++) {\n                if (DodoRequestGate.isStopped()) {\n                    return;")
                        && mainCode.contains("for (int j = 0; j < taskInfoList.length(); j++) {\n                    if (DodoRequestGate.isStopped()) {\n                        return;")
                        && mainCode.contains("do {\n                if (DodoRequestGate.isStopped()) {\n                    break;\n                }\n                if (!guard.beginRound() || !guard.tryRequest()) {")
                        && mainCode.contains("for (int i = 0; i < propList.length(); i++) {\n                    if (DodoRequestGate.isStopped()) {\n                        break;")
                        && mainCode.contains("for (int i = 0; i < bookForUserList.length(); i++) {\n                    if (DodoRequestGate.isStopped()) {\n                        break;")
                        && mainCode.contains("for (int i = 0; i < animalForUserList.length(); i++) {\n                if (DodoRequestGate.isStopped()) {\n                    return animal;")
                        && mainCode.contains("for (int i = 0; i < friendList.length() && count > 0; i++) {\n                    if (DodoRequestGate.isStopped()) {\n                        return;")
                        && mainCode.contains("for (int i = 0; i < curCollection.length(); i++) {\n                if (DodoRequestGate.isStopped()) {\n                    break;")
                        && mainCode.contains("for (int i = 0; i < cardList.length(); i++) {\n                if (DodoRequestGate.isStopped()) {\n                    break;")
                        && mainCode.contains("for (int j = 0; j < count; j++) {\n                    if (DodoRequestGate.isStopped()) {\n                        return;"),
                "至少一个 RPC 循环在熔断后仍继续空转（抽卡/任务/道具/图鉴翻页/赠卡/刮卡/帮抽/持卡统计）"));

        out.add(new Check("响应解析空安全：闸门拒绝返回 null 时不再 new JSONObject(null)，领奖/循环路径先判空",
                mainCode.contains("private static JSONObject parse(String raw) {")
                        && mainCode.contains("if (raw == null || raw.trim().isEmpty()) {")
                        && !mainCode.contains("new JSONObject(AntDodoRpcCall.")
                        && main.contains("JSONObject jo = parse(res);\n            if (jo == null) {\n                // 闸门拒绝 / 解析失败：不再重试\n                break;\n            }")
                        && mainCode.contains("if (jo == null) {\n                return false;\n            }\n            if (MessageUtil.checkSuccess(TAG, jo)) {")
                        && mainCode.contains("if (jo == null) {\n                return Outcome.RETRY;\n            }")
                        && mainCode.contains("jo = parse(AntDodoRpcCall.collect());\n                        if (jo == null) {\n                            break;\n                        }")
                        && mainCode.contains("if (jo == null || !MessageUtil.checkResultCode(TAG, jo)) {"),
                "存在 new JSONObject(AntDodoRpcCall.*) 未经 parse 保护，或领奖/循环路径未判空"));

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
        out.add(new Check("预算测试覆盖 9 类新分类并具备物种审计与闸门测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(242)，或缺少 DodoRequestAuditTest / DodoRequestGateTest"));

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

    /** 去掉 Java 行注释与块注释，避免注释里的旧 sleep 文本造成误判。 */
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
            System.out.println("用法：DodoRequestAudit <repoRoot>");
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
