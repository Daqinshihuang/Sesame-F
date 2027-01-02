package io.github.daqinshihuang.sesame.model.task.antOcean;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 神奇海洋（{@code antOcean/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antOcean.OceanRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：9 类海洋每日预算、海洋预算落盘与闸门注入、请求闸门参数、门控与结果分级语义、
 * 暂停语义、RPC 统一入口与分类映射、固定休眠清零、主轮重置与循环守卫、熔断退出点、
 * 响应解析空安全、测试资产。未改基线应 0/12。
 */
public final class OceanRequestAudit {

    private OceanRequestAudit() {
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

    private static final String S = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antOcean/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AT = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antOcean/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String OCEAN_BUDGET = S + "OceanBudget.java";
    private static final String GATE = S + "OceanRequestGate.java";
    private static final String RPC = S + "AntOceanRpcCall.java";
    private static final String MAIN = S + "AntOcean.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = AT + "OceanRequestAuditTest.java";

    private static final String[] NEW_CATS = {
            "CAT_OCEAN_HOME", "CAT_OCEAN_FRIEND", "CAT_OCEAN_TASK", "CAT_OCEAN_REPLICA",
            "CAT_OCEAN_PROP", "CAT_OCEAN_ANSWER", "CAT_OCEAN_ANTFISH", "CAT_OCEAN_ANTFISH_TASK",
            "CAT_OCEAN_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String oceanBudget = read(repoRoot, OCEAN_BUDGET);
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
        out.add(new Check("每日预算新增 9 类海洋分类并配上限与中文标签",
                allCats && budget.contains("CAT_OCEAN_HOME = \"ocean.home\""),
                "MemberActionBudget 未覆盖海洋主页/好友/任务/复刻/拼图/答题/摸鱼/摸鱼任务/其它分类的限额与标签"));

        out.add(new Check("海洋每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                oceanBudget.contains("antocean_daily_budget.json")
                        && oceanBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && oceanBudget.contains("new MemberActionBudget(")
                        && oceanBudget.contains("public static boolean consume(String category)")
                        && oceanBudget.contains("antocean::budget::")
                        && oceanBudget.contains("OceanClock.dayScoped(")
                        && gate.contains("OceanBudget::consume")
                        && oceanBudget.contains("public static void roll()"),
                "海洋预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 360 次、350ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 360")
                        && gate.contains("MIN_INTERVAL_MS = 350L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_OCEAN_TASK.equals(category)\n                || MemberActionBudget.CAT_OCEAN_REPLICA.equals(category)\n                || MemberActionBudget.CAT_OCEAN_ANTFISH_TASK.equals(category)) {\n            return 24;")
                        && gate.contains("if (MemberActionBudget.CAT_OCEAN_FRIEND.equals(category)) {\n            return 30;")
                        && gate.contains("if (MemberActionBudget.CAT_OCEAN_PROP.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_OCEAN_ANTFISH.equals(category)) {\n            return 220;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（任务探针重拉、清理循环与摸鱼循环会被误熔断）"));

        out.add(new Check("门控语义：熔断优先、同 key 尝试上限、分类预算，结果按海洋分级登记",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && (GATE.isCore(key, category) || GATE.consumeBudget(category));")
                        && gate.contains("GATE.record(toMemberOutcome(OceanResultPolicy.classify(new JSONObject(raw))));")
                        && gate.contains("case ALREADY_DONE:\n                return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        OceanBudget.roll();\n    }"),
                "allow 顺序不是 熔断→尝试上限→预算，或结果登记未走海洋分级/业务日滚动"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重原有业务间隔，或熔断后仍等待"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与响应都登记并节拍等待，拒绝时返回 null",
                rpcCode.contains("if (!OceanRequestGate.allow(requestKey(api, detail), category)) {\n            return null;\n        }")
                        && rpcCode.contains("OceanRequestGate.recordFailure();")
                        && rpcCode.contains("OceanRequestGate.record(raw);")
                        && rpcCode.contains("OceanRequestGate.sleep();")
                        && rpcCode.contains("raw = ApplicationHook.requestString(api, args);"),
                "call() 未门控 / 异常未登记 / 响应未分级 / 未节拍等待，或绕过 call 直接发 RPC"));

        out.add(new Check("方法→分类映射完整：主页 / 好友 / 任务 / 复刻 / 拼图 / 答题 / 摸鱼 / 摸鱼任务",
                rpc.contains("alipay.antocean.ocean.h5.queryOceanStatus")
                        && rpc.contains("alipay.antocean.ocean.h5.queryUserRanking")
                        && rpc.contains("alipay.antocean.ocean.h5.cleanFriendOcean")
                        && rpc.contains("alipay.antocean.ocean.h5.queryTaskList")
                        && rpc.contains("alipay.antocean.ocean.h5.queryReplicaHome")
                        && rpc.contains("alipay.antocean.ocean.h5.collectReplicaAsset")
                        && rpc.contains("alipay.antocean.ocean.h5.unLockReplicaPhase")
                        && rpc.contains("alipay.antocean.ocean.h5.queryFishList")
                        && rpc.contains("alipay.antocean.ocean.h5.usePropByType")
                        && rpc.contains("alipay.antocean.ocean.h5.exchangeProp")
                        && rpc.contains("com.alipay.reading.game.dada.openDailyAnswer.getQuestion")
                        && rpc.contains("com.alipay.reading.game.dada.openDailyAnswer.submitAnswer")
                        && rpc.contains("alipay.antaifish.h5.touchfish")
                        && rpc.contains("alipay.antaifish.h5.fishAppraise")
                        && rpc.contains("com.alipay.antieptask.listTaskopengreen")
                        && rpc.contains("com.alipay.antieptask.receiveTaskAwardopengreen")
                        && rpc.contains("ANTAIFISH")
                        && rpc.contains("ANTOCEAN_AVATAR_TASK")
                        && rpc.contains("static String categoryOf(String api, String args)")
                        && rpc.contains("static String requestKey(String api, String detail)"),
                "分类映射缺方法，或缺少 categoryOf / requestKey 统一入口"));

        out.add(new Check("固定休眠清零：海洋 RPC 只保留 call 内一处 requestString，主类不再 sleep / TaskRateLimiter / 直达请求",
                count(rpcCode, "ApplicationHook.requestString(") == 1
                        && !rpcCode.contains("TimeUtil.sleep")
                        && !rpcCode.contains("Thread.sleep")
                        && !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && !mainCode.contains("TaskRateLimiter")
                        && !mainCode.contains("ApplicationHook.requestString")
                        && mainCode.contains("OceanRequestGate.pause("),
                "海洋包仍残留固定 sleep / TaskRateLimiter / 绕过闸门的 requestString，或未接入 pause"));

        out.add(new Check("主轮重置与熔断退出：每轮 beginRound，主流程与摸鱼流程步骤之间按 isStopped 收敛",
                main.contains("OceanRequestGate.beginRound();")
                        && main.contains("if (!queryOceanStatus() || OceanRequestGate.isStopped()) {")
                        && main.contains("if (!antfishQueryStatus() || OceanRequestGate.isStopped()) {")
                        && count(mainCode, "if (OceanRequestGate.isStopped()) {") >= 16,
                "主流程未每轮重置闸门，或主流程/摸鱼流程各步骤未在熔断后收敛"));

        out.add(new Check("循环守卫覆盖：收能量 / 清理海域 / 排行翻页 / 任务遍历 / 拼图翻页 / 点赞 / 摸鱼循环均在熔断后退出",
                mainCode.contains("for (int i = 0; i < bubbleVOList.length(); i++) {\n                if (OceanRequestGate.isStopped()) {\n                    return;")
                        && mainCode.contains("for (int i = 0; i < rubbishNumber; i++) {\n                if (OceanRequestGate.isStopped()) {\n                    break;")
                        && mainCode.contains("for (int i = 0; i < canCollectAssetNum; i++) {\n                if (OceanRequestGate.isStopped()) {\n                    break;")
                        && mainCode.contains("while (pos < allRankingList.length()) {\n                if (OceanRequestGate.isStopped()) {\n                    return;")
                        && mainCode.contains("for (int cnt = 0; cnt < remain; cnt++) {\n                if (OceanRequestGate.isStopped()) {\n                    break;")
                        && mainCode.contains("while (duplicatePieceNum >= 10) {\n                if (OceanRequestGate.isStopped()) {\n                    return;")
                        && mainCode.contains("while (holdsNum > 0 && hasMore && pageNum < 50 && !PROP_NOT_ENOUGH.get()) {\n                    if (OceanRequestGate.isStopped()) {\n                        return;")
                        && mainCode.contains("while (count < MAX_APPRAISE) {\n                if (OceanRequestGate.isStopped()) {\n                    break;")
                        && mainCode.contains("for (int i = 0; i < taskInfoList.length(); i++) {\n                if (OceanRequestGate.isStopped()) {\n                    return;")
                        && mainCode.contains("while (remainTouchChance > 0 && touchGuard < MAX_TOUCH) {\n                if (OceanRequestGate.isStopped()) {\n                    break;"),
                "至少一个 RPC 循环在熔断后仍继续空转（收能量/清理海域/排行翻页/任务遍历/拼图翻页/点赞/摸鱼）"));

        out.add(new Check("响应解析空安全：闸门拒绝返回 null 时不再 new JSONObject(null)，成功/领奖路径先判空",
                mainCode.contains("private static JSONObject parse(String raw) {")
                        && mainCode.contains("if (raw == null || raw.trim().isEmpty()) {")
                        && !mainCode.contains("new JSONObject(AntOceanRpcCall.")
                        && mainCode.contains("if (jo == null) {\n                return false;\n            }\n            if (MessageUtil.checkSuccess(TAG, jo)) {")
                        && mainCode.contains("if (jo == null) {\n                    break;\n                }")
                        && mainCode.contains("if (jo == null) {\n                return Outcome.RETRY;\n            }"),
                "存在 new JSONObject(AntOceanRpcCall.*) 未经 parse 保护，或领奖/循环路径未判空"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(243, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("预算测试覆盖 9 类新分类并具备海洋审计测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(79)，或缺少 OceanRequestAuditTest"));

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
            System.out.println("用法：OceanRequestAudit <repoRoot>");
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
