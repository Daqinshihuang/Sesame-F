package io.github.daqinshihuang.sesame.model.task.antStall;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 蚂蚁新村（{@code antStall/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antStall.StallRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：9 类新村每日预算、新村预算落盘与闸门注入、请求闸门参数、门控与结果分级语义、
 * 暂停语义、RPC 统一入口与分类映射、固定休眠清零、主轮重置与循环守卫、熔断退出点、
 * RPC 解析空安全、测试资产。未改基线应 0/12。
 */
public final class StallRequestAudit {

    private StallRequestAudit() {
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

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antStall/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antStall/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String STALL_BUDGET = S + "StallBudget.java";
    private static final String GATE = S + "StallRequestGate.java";
    private static final String RPC = S + "AntStallRpcCall.java";
    private static final String MAIN = S + "AntStall.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = AT + "StallRequestAuditTest.java";

    private static final String[] NEW_CATS = {
            "CAT_STALL_HOME", "CAT_STALL_FRIEND", "CAT_STALL_TASK", "CAT_STALL_SHOP",
            "CAT_STALL_MANURE", "CAT_STALL_HELP", "CAT_STALL_PROJECT", "CAT_STALL_TICKET",
            "CAT_STALL_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String stallBudget = read(repoRoot, STALL_BUDGET);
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
        out.add(new Check("每日预算新增 9 类新村分类并配上限与中文标签",
                allCats && budget.contains("CAT_STALL_HOME = \"stall.home\""),
                "MemberActionBudget 未覆盖新村主页/好友/任务/摊位/肥料/助力/公益/罚单/其它分类的限额与标签"));

        out.add(new Check("新村每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                stallBudget.contains("antstall_daily_budget.json")
                        && stallBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && stallBudget.contains("new MemberActionBudget(")
                        && stallBudget.contains("public static boolean consume(String category)")
                        && stallBudget.contains("antstall::budget::")
                        && stallBudget.contains("StallClock.dayScoped(")
                        && gate.contains("StallBudget::consume")
                        && stallBudget.contains("public static void roll()"),
                "新村预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 160 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 160")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 4")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_STALL_TASK.equals(category)) {\n            return 24;")
                        && gate.contains("if (MemberActionBudget.CAT_STALL_FRIEND.equals(category)) {\n            return 6;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（任务探针重拉与同好友多次查询会被误熔断）"));

        out.add(new Check("门控语义：熔断优先、同 key 尝试上限、分类预算，结果按新村分级登记，未注册按成功收口",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("GATE.record(toMemberOutcome(StallResultPolicy.classify(new JSONObject(raw))));")
                        && gate.contains("case UNREGISTERED:\n                return MemberResultPolicy.Outcome.SUCCESS;")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        StallBudget.roll();\n    }"),
                "allow 顺序不是 熔断→尝试上限→预算，或结果登记未走新村分级/业务日滚动"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重原有业务间隔，或熔断后仍等待"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与响应都登记并节拍等待，拒绝时返回 null",
                rpcCode.contains("if (!StallRequestGate.allow(requestKey(api, detail), category)) {\n            return null;\n        }")
                        && rpcCode.contains("StallRequestGate.recordFailure();")
                        && rpcCode.contains("StallRequestGate.record(raw);")
                        && rpcCode.contains("StallRequestGate.sleep();")
                        && rpcCode.contains("raw = ApplicationHook.requestString(api, args);"),
                "call() 未门控 / 异常未登记 / 响应未分级 / 未节拍等待，或绕过 call 直接发 RPC"));

        out.add(new Check("方法→分类映射完整：主页 / 好友 / 任务 / 摊位 / 肥料 / 助力 / 公益 / 罚单 / 其它",
                rpc.contains("com.alipay.antstall.self.")
                        && rpc.contains("com.alipay.antstall.shop.list")
                        && rpc.contains("com.alipay.antstall.friend.home")
                        && rpc.contains("com.alipay.antstall.task.list")
                        && rpc.contains("com.alipay.antstall.sign.today")
                        && rpc.contains("com.alipay.antiep.finishTask")
                        && rpc.contains("com.alipay.antiep.receiveTaskAward")
                        && rpc.contains("com.alipay.adexchange.ad.facade.xlightPlugin")
                        && rpc.contains("com.alipay.antstall.user.shop.")
                        && rpc.contains("com.alipay.antstall.manure.")
                        && rpc.contains("com.alipay.antiep.shareP2P")
                        && rpc.contains("com.alipay.antstall.project.")
                        && rpc.contains("com.alipay.antstall.friend.nextTicketFriend")
                        && rpc.contains("com.alipay.antstall.friend.paste.ticket")
                        && rpc.contains("com.alipay.antstall.rank.coin.donate")
                        && rpc.contains("static String categoryOf(String api)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺方法，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：新村 RPC 只保留 call 内一处 requestString，主类不再 sleep / TaskRateLimiter",
                count(rpcCode, "ApplicationHook.requestString(") == 1
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !mainCode.contains("TaskRateLimiter")
                        && mainCode.contains("StallRequestGate.pause("),
                "新村包仍残留固定 sleep / TaskRateLimiter，或存在绕过 call 的 requestString"));

        out.add(new Check("主轮重置与熔断退出：每轮 beginRound，主流程步骤之间按 isStopped 收敛",
                main.contains("StallRequestGate.beginRound();")
                        && main.contains("if (selfHome == null || StallRequestGate.isStopped()) {")
                        && count(mainCode, "if (StallRequestGate.isStopped()) {") >= 10,
                "主流程未每轮重置闸门，或 selfHome 之后各步骤未在熔断后收敛"));

        out.add(new Check("循环守卫覆盖：任务遍历 / 好友摆摊 / 助力 / 贴罚单 / 邀请 / 公益 / 广告任务循环均在熔断后退出",
                mainCode.contains("for (int i = 0; i < taskModels.length(); i++) {\n                if (StallRequestGate.isStopped()) {\n                    return;\n                }")
                        && mainCode.contains("for (Seat seat : seats) {\n            if (StallRequestGate.isStopped()) {\n                return;\n            }")
                        && mainCode.contains("for (String friendUserId : friendSet) {\n                if (StallRequestGate.isStopped()) {\n                    return;\n                }")
                        && mainCode.contains("for (int i = 0; i < 50; i++) {\n                if (StallRequestGate.isStopped()) {\n                    return;\n                }")
                        && mainCode.contains("for (int i = 0; i < friendRankList.length(); i++) {\n                if (StallRequestGate.isStopped()) {\n                    return false;\n                }")
                        && mainCode.contains("for (int i = 0; i < astProjectVOS.length(); i++) {\n                if (StallRequestGate.isStopped()) {\n                    return;\n                }")
                        && mainCode.contains("for (int j = 0; j < jsonArray.length(); j++) {\n                if (StallRequestGate.isStopped()) {\n                    return Outcome.UNABLE;\n                }"),
                "至少一个 RPC 循环在熔断后仍继续空转（任务遍历/好友摆摊/助力/罚单/邀请/公益/广告任务）"));

        out.add(new Check("响应解析空安全：闸门拒绝返回 null 时不再 new JSONObject(null)，checkSuccess 前置空值判定",
                mainCode.contains("private static JSONObject parse(String raw) {")
                        && mainCode.contains("if (raw == null || raw.trim().isEmpty()) {")
                        && !mainCode.contains("new JSONObject(AntStallRpcCall.")
                        && mainCode.contains("if (jo == null || !MessageUtil.checkSuccess(TAG, jo)) {")
                        && mainCode.contains("if (jo == null) {\n                return Outcome.RETRY;\n            }"),
                "存在 new JSONObject(AntStallRpcCall.*) 未经 parse 保护，或 checkSuccess 前未判空"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(242, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("预算测试覆盖 9 类新分类并具备新村审计测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(70)，或缺少 StallRequestAuditTest"));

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
            System.out.println("用法：StallRequestAudit <repoRoot>");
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
