package io.github.daqinshihuang.sesame.model.task.friendManage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 好友管理（{@code friendManage/FriendManage}）请求治理接入复核。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.friendManage.FriendManageRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：3 类好友管理每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义、暂停语义、RPC 统一入口与分类映射、主轮重置与熔断退出、固定休眠清零、
 * 循环守卫、既有业务守卫保留、测试资产与分类数 241 同步。未改基线应 0/12。
 */
public final class FriendManageRequestAudit {

    private FriendManageRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/friendManage/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/friendManage/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "FriendManageBudget.java";
    private static final String GATE = P + "FriendManageRequestGate.java";
    private static final String RPC = P + "FriendManageRpcCall.java";
    private static final String MAIN = P + "FriendManage.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "FriendManageRequestAuditTest.java";
    private static final String GATE_TEST = TP + "FriendManageGateTest.java";

    private static final String[] NEW_CATS = {"CAT_FM_DELETE", "CAT_FM_REMARK", "CAT_FM_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String fmBudget = read(repoRoot, T_BUDGET);
        String gate = stripComments(read(repoRoot, GATE));
        String rpcCode = stripComments(read(repoRoot, RPC));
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
        out.add(new Check("每日预算新增 3 类好友管理分类并配上限与中文标签",
                allCats && budget.contains("CAT_FM_DELETE = \"friendmanage.delete\"")
                        && budget.contains("CAT_FM_REMARK = \"friendmanage.remark\"")
                        && budget.contains("CAT_FM_OTHER = \"friendmanage.other\""),
                "MemberActionBudget 未覆盖删除好友/设置备注/其它分类"));

        out.add(new Check("好友管理每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                fmBudget.contains("friend_manage_daily_budget.json")
                        && fmBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && fmBudget.contains("new MemberActionBudget(")
                        && fmBudget.contains("public static boolean consume(String category)")
                        && fmBudget.contains("friendmanage::budget::")
                        && fmBudget.contains("MemberClock.dayScoped(")
                        && fmBudget.contains("好友管理⏭️今日请求已达上限[")
                        && gate.contains("FriendManageBudget::consume")
                        && fmBudget.contains("public static void roll()"),
                "好友管理预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 60 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 60")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 12, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_FM_DELETE.equals(category)\n                || MemberActionBudget.CAT_FM_REMARK.equals(category)) {\n            return 3;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（同一好友会重复删）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；委托共享分级、豁免回放、305/不是好友按已完成收尾",
                gate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gate.contains("return GATE.tryRequest(key, maxAttemptsFor(category)) && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (\"305\".equals(code) || desc.contains(\"不是好友\") || desc.contains(\"非好友\")) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        FriendManageBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级未委托共享策略 / 未豁免回放 / 305 未按已完成收尾"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足 500ms + 随机停留，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：删除与备注全走 call，先门控再发请求，异常与结果登记并节拍，拒绝返回空串",
                rpcCode.contains("if (!FriendManageRequestGate.allow(requestKey(api, data), category)) {\n            return \"\";\n        }")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("FriendManageRequestGate.recordFailure();")
                        && rpcCode.contains("FriendManageRequestGate.record(resp);")
                        && count(rpcCode, "FriendManageRequestGate.sleep();") == 2
                        && rpcCode.contains("return call(API_DELETE, args);")
                        && rpcCode.contains("return call(API_REMARK, args);")
                        && !mainCode.contains("ApplicationHook.requestString"),
                "call() 未门控 / 异常未登记 / 结果未分级，或主类仍直连 requestString"));

        out.add(new Check("接口→分类映射完整：删除/备注/其它 + categoryOf 与 requestKey",
                rpcCode.contains("handleFriendship")
                        && rpcCode.contains("setRemark")
                        && rpcCode.contains("return MemberActionBudget.CAT_FM_OTHER;")
                        && rpcCode.contains("static String categoryOf(String api, String data)")
                        && rpcCode.contains("static String requestKey(String api, String data)")
                        && rpcCode.contains("static String detailOf(String data)")
                        && rpcCode.contains("\"targetUserId\", \"userId\", \"alipayAccount\", \"remarkName\""),
                "分类映射缺接口，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与熔断退出：run 开头 beginRound，删除循环按 isStopped 退出并对空响应止损",
                mainCode.contains("FriendManageRequestGate.beginRound();")
                        && mainCode.contains("if (FriendManageRequestGate.isStopped()) {\n                Log.record(TAG + \"：本轮已熔断，停止继续删除")
                        && mainCode.contains("if (res == null || res.isEmpty()) {\n                    Log.record(TAG + \"：删除请求被闸门拒绝或空响应，停止本轮\");\n                    break;\n                }")
                        && mainCode.contains("FriendManageRequestGate.isStopped()"),
                "主流程未每轮重置闸门，或删除循环未在熔断/空响应后退出"));

        out.add(new Check("固定休眠清零：原删除间隔 Thread.sleep 改 pause，模块内无残留固定休眠",
                !mainCode.contains("Thread.sleep")
                        && !mainCode.contains("TimeUtil.sleep")
                        && count(mainCode, "FriendManageRequestGate.pause(") == 1
                        && mainCode.contains("FriendManageRequestGate.pause(500 + (long) (Math.random() * 500));"),
                "主类仍残留 Thread.sleep，或删除间隔 pause 改写数量与 1 处不符"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：待删好友循环在熔断后退出",
                count(mainFlat, "for(UserEntityue:toDelete){if(FriendManageRequestGate.isStopped())") >= 1
                        && mainCode.contains("for (UserEntity ue : toDelete) {\n            if (FriendManageRequestGate.isStopped()) {"),
                "删除循环未在熔断后退出"));

        out.add(new Check("既有业务守卫保留：白名单/今日已删/keepMin/共享配额/每日限 2 次/批次与缓存清理",
                mainCode.contains("FriendOperationBus.isWhitelisted(ue.getUserId())")
                        && mainCode.contains("FriendOperationBus.isDeletedToday(selfId, ue.getUserId())")
                        && mainCode.contains("FriendOperationBus.getKeepMin()")
                        && mainCode.contains("FriendOperationBus.remainingQuota(selfId, maxPerDay)")
                        && mainCode.contains("todayCount >= 2")
                        && mainCode.contains("detectGraceDays")
                        && mainCode.contains("FriendOperationBus.onRealDeletion(")
                        && mainCode.contains("FriendOperationBus.removeLocalFriendCache(ue.getUserId())")
                        && mainCode.contains("errObj instanceof Number && ((Number) errObj).intValue() == 100")
                        && mainCode.contains("MessageUtil.checkResultCode(TAG, jo)")
                        && mainCode.contains("DELETE_LOG_FILE"),
                "白名单/今日已删/keepMin/共享配额/每日限次/缓存清理等既有业务守卫被破坏"));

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
        out.add(new Check("拒绝返回空串的空安全兼容，预算测试覆盖 3 类新分类且具备好友管理审计与闸门测试资产",
                rpcCode.contains("return \"\";")
                        && mainCode.contains("if (res == null || res.isEmpty())")
                        && hasTests && coversCats,
                "闸门拒绝未返回空串 / 调用方未空安全，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少 FriendManageRequestAuditTest / FriendManageGateTest"));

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
            System.out.println("用法：FriendManageRequestAudit <repoRoot>");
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
