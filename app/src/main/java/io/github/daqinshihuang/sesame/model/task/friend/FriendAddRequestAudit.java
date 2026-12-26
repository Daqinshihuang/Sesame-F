package io.github.daqinshihuang.sesame.model.task.friend;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 自动加好友（{@code friend/FriendAddRunner}、{@code FriendRecommendRpcCall}）请求治理接入复核。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.friend.FriendAddRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：4 类自动加好友每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义、暂停语义、RPC 统一入口与分类映射、推荐好友接入、主流程熔断退出、
 * 固定休眠清零、既有业务守卫保留、测试资产与分类数 241 同步。未改基线应 0/12。
 */
public final class FriendAddRequestAudit {

    private FriendAddRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/friend/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/friend/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "FriendAddBudget.java";
    private static final String GATE = P + "FriendAddRequestGate.java";
    private static final String RPC = P + "FriendAddRpcCall.java";
    private static final String RECOMMEND = P + "FriendRecommendRpcCall.java";
    private static final String MAIN = P + "FriendAddRunner.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "FriendAddRequestAuditTest.java";
    private static final String GATE_TEST = TP + "FriendAddGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_FRIEND_ADD", "CAT_FRIEND_RECOMMEND", "CAT_FRIEND_RANK", "CAT_FRIEND_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String addBudget = read(repoRoot, T_BUDGET);
        String gate = stripComments(read(repoRoot, GATE));
        String rpcCode = stripComments(read(repoRoot, RPC));
        String recommendCode = stripComments(read(repoRoot, RECOMMEND));
        String mainCode = stripComments(read(repoRoot, MAIN));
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
        out.add(new Check("每日预算新增 4 类自动加好友分类并配上限与中文标签",
                allCats
                        && budget.contains("CAT_FRIEND_ADD = \"friend.add\"")
                        && budget.contains("CAT_FRIEND_RECOMMEND = \"friend.recommend\"")
                        && budget.contains("CAT_FRIEND_RANK = \"friend.rank\"")
                        && budget.contains("CAT_FRIEND_OTHER = \"friend.other\"")
                        && budget.contains("发送好友申请")
                        && budget.contains("推荐好友列表")
                        && budget.contains("甜品大战排行")
                        && budget.contains("自动加好友其它"),
                "MemberActionBudget 未覆盖好友申请/推荐好友/甜品排行/其它分类或缺少中文标签"));

        out.add(new Check("自动加好友每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                addBudget.contains("friend_add_daily_budget.json")
                        && addBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && addBudget.contains("new MemberActionBudget(")
                        && addBudget.contains("public static boolean consume(String category)")
                        && addBudget.contains("friend::budget::")
                        && addBudget.contains("MemberClock.dayScoped(")
                        && addBudget.contains("自动加好友⏭️今日请求已达上限[")
                        && addBudget.contains("public static void roll()")
                        && gate.contains("FriendAddBudget::consume"),
                "自动加好友预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 200 次、800ms + 200ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 200")
                        && gate.contains("MIN_INTERVAL_MS = 800L")
                        && gate.contains("JITTER_MS = 200L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("FriendAddBudget::consume")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_FRIEND_ADD.equals(category)) {\n            return 2;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_FRIEND_RECOMMEND.equals(category)")
                        && gate.contains("return 4;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；返回码分级、回放豁免、单点上限不熔断整轮",
                gate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gate.contains("return GATE.tryRequest(key, maxAttemptsFor(category)) && GATE.consumeBudget(category);")
                        && gate.contains("public static void record(String raw)")
                        && gate.contains("if (raw == null || raw.trim().isEmpty()) {\n            GATE.record(MemberResultPolicy.Outcome.RETRYABLE);\n            return;\n        }")
                        && gate.contains("public static void recordCode(int code, String desc)")
                        && gate.contains("public static void recordCode(Object codeObj, String desc)")
                        && gate.contains("static MemberResultPolicy.Outcome classifyCode(int code, String desc)")
                        && gate.contains("if (code == 342 || code == 306 || code == 0 || code == 1) {\n            return MemberResultPolicy.Outcome.SUCCESS;\n        }")
                        && gate.contains("if (code == 1009 || d.contains(\"风控\") || d.contains(\"设备可能\")) {\n            return MemberResultPolicy.Outcome.RISK_CONTROL;\n        }")
                        && gate.contains("if (code == 201 || d.contains(\"人气太旺\") || d.contains(\"请求已失败\")")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }"),
                "allow 顺序不对；或返回码分级缺失 / 未豁免回放 / 单点上限未降级"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：甜品大战排行全走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空串",
                rpcCode.contains("if (!FriendAddRequestGate.allow(requestKey(api, data), category)) {\n            return \"\";\n        }")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("FriendAddRequestGate.recordFailure();")
                        && rpcCode.contains("FriendAddRequestGate.record(resp);")
                        && rpcCode.contains("FriendAddRequestGate.sleep();")
                        && !mainCode.contains("ApplicationHook.requestString")
                        && mainCode.contains("FriendAddRpcCall.call(")
                        && mainCode.contains("if (raw == null || raw.isEmpty()) {\n                return;\n            }"),
                "call() 未门控 / 异常未登记 / 结果未分级，或主类仍直连 requestString"));

        out.add(new Check("接口→分类映射完整：甜品排行/推荐好友/发送申请/其它 + categoryOf 与 requestKey",
                rpcCode.contains("queryDessertBattleRankInfo")
                        && rpcCode.contains("getRecommendList")
                        && rpcCode.contains("addFriendRequest")
                        && rpcCode.contains("static String categoryOf(String api, String data)")
                        && rpcCode.contains("static String requestKey(String api, String data)")
                        && rpcCode.contains("static String detailOf(String data)")
                        && rpcCode.contains("\"targetUserId\", \"source\", \"userId\""),
                "分类映射缺接口，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("推荐好友接入：getRecommendList 先 allow 再反射调用，异常/空响应登记失败，返回码登记并节拍",
                recommendCode.contains("if (!FriendAddRequestGate.allow(\"getRecommendList\",\n                    MemberActionBudget.CAT_FRIEND_RECOMMEND)) {")
                        && recommendCode.contains("result = XHelpers.callMethod(proxy, \"getRecommendList\", req);")
                        && recommendCode.contains("FriendAddRequestGate.recordFailure();")
                        && count(recommendCode, "FriendAddRequestGate.sleep();") == 3
                        && recommendCode.contains("FriendAddRequestGate.recordCode(code, desc == null ? \"\" : String.valueOf(desc));")
                        && recommendCode.contains("import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;"),
                "推荐好友 RPC 未接入统一闸门 / 未登记返回码 / 被拦后仍返回列表"));

        out.add(new Check("主流程接入：run 入口 beginRound，循环头部按 isStopped 熔断退出，发送申请前门控并登记返回码",
                mainCode.contains("FriendAddRequestGate.beginRound();")
                        && mainCode.contains("if (FriendAddRequestGate.isStopped()) {\n                    Log.record(\"自动加好友⏹请求闸门已熔断，停止后续申请（\" + FriendAddRequestGate.stopDetail() + \"）\");\n                    break;\n                }")
                        && mainCode.contains("if (!FriendAddRequestGate.allow(\"friend.add|\" + c.userId,")
                        && mainCode.contains("MemberActionBudget.CAT_FRIEND_ADD)) {\n                return AddResult.fail(\"请求闸门已停\");\n            }")
                        && mainCode.contains("FriendAddRequestGate.recordFailure();\n                return AddResult.fail(\"返回为空\");")
                        && mainCode.contains("FriendAddRequestGate.recordCode(code, desc);"),
                "主流程未开轮 / 循环未熔断退出 / 发送申请未门控登记"));

        out.add(new Check("固定休眠清零：主类与推荐 RPC 无 TimeUtil.sleep / Thread.sleep 残留，3 处改为 Gate.pause",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !recommendCode.contains("TimeUtil.sleep")
                        && !recommendCode.contains("Thread.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)")
                        && mainCode.contains("FriendAddRequestGate.pause(pauseMin * 60_000L);")
                        && mainCode.contains("FriendAddRequestGate.pause(wait);")
                        && mainCode.contains("FriendAddRequestGate.pause(CONTACT_SEARCH_GAP_MS);"),
                "主类/推荐 RPC 仍残留固定 sleep，或 3 处业务等待未改为统一 pause"));

        out.add(new Check("既有业务守卫保留： dailyLimit / failLimit / 删除互斥 / 342-306-100 判定 / 失败计数落盘",
                mainCode.contains("int dailyLimit = Math.max(1, Math.min(200, options.dailyLimit));")
                        && mainCode.contains("if (state.optInt(STATE_FAILED, 0) >= failLimit) {")
                        && mainCode.contains("if (FriendOperationBus.hasDeletionSince(roundStartId)) {")
                        && mainCode.contains("if (code == RESULT_REQUEST_SENT) {")
                        && mainCode.contains("if (code == RESULT_ALREADY_FRIEND) {")
                        && mainCode.contains("if (code == RESULT_SUCCESS || Boolean.TRUE.equals(success)) {")
                        && mainCode.contains("saveState(state);")
                        && mainCode.contains("TimeUtil.getDateStr()"),
                "既有业务守卫（每日上限/失败上限/删除互斥/返回码判定/时间工具）被破坏"));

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
        out.add(new Check("拒绝返回空串与调用方空安全，预算测试覆盖 4 类新分类且具备自动加好友审计与闸门测试资产",
                rpcCode.contains("return \"\";")
                        && hasTests && coversCats,
                "闸门拒绝未返回空串 / 调用方未空安全，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 FriendAddRequestAuditTest / FriendAddGateTest"));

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
            System.out.println("用法：FriendAddRequestAudit <repoRoot>");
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
