package io.github.daqinshihuang.sesame.model.task.antGame;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 游戏任务统一完成入口（{@code antGame/TaskAlternative}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antGame.TaskAlternativeRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类游戏任务每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（MTOP ret 分级 + 共享兜底 + ServerGuard 回放豁免）、暂停语义、
 * RPC 统一入口与分类映射、主轮自动开轮与步骤熔断退出、固定休眠清零、循环守卫、
 * 既有业务守卫保留、测试资产与分类数 242 同步。
 * 未改基线应 0/12。
 */
public final class TaskAlternativeRequestAudit {

    private TaskAlternativeRequestAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antGame/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antGame/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String T_BUDGET = P + "TaskAlternativeBudget.java";
    private static final String GATE = P + "TaskAlternativeRequestGate.java";
    private static final String RPC = P + "TaskAlternativeRpcCall.java";
    private static final String MAIN = P + "TaskAlternative.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TP + "TaskAlternativeRequestAuditTest.java";
    private static final String GATE_TEST = TP + "TaskAlternativeGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_TASKALT_COMPONENT", "CAT_TASKALT_ENTER", "CAT_TASKALT_AWARD",
            "CAT_TASKALT_BROWSE", "CAT_TASKALT_FLOATING", "CAT_TASKALT_SCHEMA",
            "CAT_TASKALT_PRIZE", "CAT_TASKALT_TAOBAO", "CAT_TASKALT_TAOLIFE",
            "CAT_TASKALT_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String altBudget = read(repoRoot, T_BUDGET);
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
        out.add(new Check("每日预算新增 10 类游戏任务分类并配上限与中文标签",
                allCats && budget.contains("CAT_TASKALT_COMPONENT = \"taskalt.component\"")
                        && budget.contains("CAT_TASKALT_ENTER = \"taskalt.enter\"")
                        && budget.contains("CAT_TASKALT_AWARD = \"taskalt.award\"")
                        && budget.contains("CAT_TASKALT_BROWSE = \"taskalt.browse\"")
                        && budget.contains("CAT_TASKALT_FLOATING = \"taskalt.floating\"")
                        && budget.contains("CAT_TASKALT_SCHEMA = \"taskalt.schema\"")
                        && budget.contains("CAT_TASKALT_PRIZE = \"taskalt.prize\"")
                        && budget.contains("CAT_TASKALT_TAOBAO = \"taskalt.taobao\"")
                        && budget.contains("CAT_TASKALT_TAOLIFE = \"taskalt.taolife\"")
                        && budget.contains("CAT_TASKALT_OTHER = \"taskalt.other\""),
                "MemberActionBudget 未覆盖组件/进入/领奖/补量/浮动球/落地链接/组件领奖/淘宝/淘宝人生/其它分类的限额与标签"));

        out.add(new Check("游戏任务每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                altBudget.contains("task_alternative_daily_budget.json")
                        && altBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && altBudget.contains("new MemberActionBudget(")
                        && altBudget.contains("public static boolean consume(String category)")
                        && altBudget.contains("taskalt::budget::")
                        && altBudget.contains("MemberClock.dayScoped(")
                        && altBudget.contains("游戏任务⏭️今日请求已达上限[")
                        && gate.contains("TaskAlternativeBudget::consume")
                        && altBudget.contains("public static void roll()"),
                "游戏任务预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 500 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 500")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 16, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_COMPONENT.equals(category)) {\n            return 40;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_ENTER.equals(category)) {\n            return 40;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_PRIZE.equals(category)) {\n            return 30;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_BROWSE.equals(category)) {\n            return 20;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_FLOATING.equals(category)) {\n            return 20;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_AWARD.equals(category)) {\n            return 10;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_SCHEMA.equals(category)) {\n            return 10;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_TAOBAO.equals(category)) {\n            return 10;\n        }")
                        && gate.contains("if (MemberActionBudget.CAT_TASKALT_TAOLIFE.equals(category)) {\n            return 10;\n        }"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（同一游戏多档任务会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；MTOP ret 分级并兜底共享分级、豁免 ServerGuard 回放",
                gate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gate.contains("if (!GATE.tryRequest(key, maxAttemptsFor(category))\n                || (!GATE.isCore(key, category) && !GATE.consumeBudget(category))) {\n            return false;\n        }")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("MemberResultPolicy.Outcome byRet = classifyRet(jo);")
                        && gate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gate.contains("if (shared == MemberResultPolicy.Outcome.QUOTA_LIMIT) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (upper.startsWith(\"SUCCESS\")) {\n            return MemberResultPolicy.Outcome.SUCCESS;\n        }")
                        && gate.contains("MemberResultPolicy.classify(\"\", msg)")
                        && gate.contains("if (upper.contains(\"FAIL_SYS_SESSION\") || upper.contains(\"SESSION_EXPIRED\")) {\n            return MemberResultPolicy.Outcome.TERMINAL;\n        }")
                        && gate.contains("if (upper.contains(\"FAIL_SYS\") || upper.contains(\"FAIL_BIZ\")) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        TaskAlternativeBudget.roll();\n        lastRequestAt = System.currentTimeMillis();\n    }")
                        && gate.contains("ROUND_IDLE_RESET_MS = 60_000L")
                        && gate.contains("public static void beginRoundIfIdle() {"),
                "allow 顺序不对；或结果分级未识别 MTOP ret / 未兜底共享 / 未豁免回放；或未实现自动开轮"));

        out.add(new Check("暂停语义：先走统一节拍，再补足调用点更大的停留间隔；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未补足 300/500ms 停留，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：13 处 requestString 与 2 处 MTOP 全走 call/callMtop，异常与结果登记并节拍",
                rpcCode.contains("if (!TaskAlternativeRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("resp = MtopCaller.call(ApplicationHook.getClassLoader(), api, data, ext,")
                        && rpcCode.contains("TaskAlternativeRequestGate.recordFailure();")
                        && rpcCode.contains("TaskAlternativeRequestGate.record(resp);")
                        && rpcCode.contains("TaskAlternativeRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && count(rpcCode, "MtopCaller.call(") == 1
                        && count(mainCode, "TaskAlternativeRpcCall.callMtop(") == 2
                        && mainCode.contains("return TaskAlternativeRpcCall.call(method, data);")
                        && !mainCode.contains("ApplicationHook")
                        && !mainCode.contains("MtopCaller"),
                "call() 未门控 / 异常未登记 / 结果未分级，或主类仍直连 ApplicationHook / MtopCaller，或 MTOP 上报未全收口"));

        out.add(new Check("接口→分类映射完整：组件/进入/领奖/补量/浮动球/落地链接/组件领奖/淘宝/淘宝人生 + categoryOf 与 requestKey",
                rpcCode.contains("queryGameComponent")
                        && rpcCode.contains("submitUserAction")
                        && rpcCode.contains("submitEvent")
                        && rpcCode.contains("submitUserPlayDurationAction")
                        && rpcCode.contains("drawGameCenterAward")
                        && rpcCode.contains("queryHomePage")
                        && rpcCode.contains("completeBrowseTask")
                        && rpcCode.contains("batchReceiveTaskPrize")
                        && rpcCode.contains("queryRecommendGames")
                        && rpcCode.contains("floatingball")
                        && rpcCode.contains("queryCallAppSchema")
                        && rpcCode.contains("receiveLadderTaskPrize")
                        && rpcCode.contains("receiveZlTaskPrize")
                        && rpcCode.contains("notifyAlipayTaskFinish")
                        && rpcCode.contains("antFinishTask")
                        && rpcCode.contains("static String categoryOf(String api, String data)")
                        && rpcCode.contains("static String requestKey(String api, String data)")
                        && rpcCode.contains("static String detailOf(String data)")
                        && rpcCode.contains("\"appId\", \"gameId\", \"sceneId\", \"sceneCode\", \"activityId\"")
                        && rpcCode.contains("return MemberActionBudget.CAT_TASKALT_OTHER;"),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮自动开轮与步骤熔断退出：入口 beginRoundIfIdle，进入/跳转/领奖/浏览/推荐/浮动球按 isStopped 收敛",
                mainCode.contains("TaskAlternativeRequestGate.beginRoundIfIdle();")
                        && mainCode.contains("if (TaskAlternativeRequestGate.isStopped()) {\n            return true;\n        }")
                        && mainCode.contains("if (TaskAlternativeRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (TaskAlternativeRequestGate.isStopped()) {\n            return;\n        }")
                        && mainCode.contains("if (TaskAlternativeRequestGate.isStopped()) {\n            return \"\";\n        }")
                        && count(mainCode, "TaskAlternativeRequestGate.isStopped()") >= 12,
                "主流程未自动开轮，或进入/跳转/领奖/浏览/推荐/浮动球步骤未在熔断后收敛"));

        out.add(new Check("固定休眠清零：游戏任务 3 处 sleep 全改 pause，模块内无残留固定休眠",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && count(mainCode, "TaskAlternativeRequestGate.pause(") >= 3
                        && !rpcCode.contains("TimeUtil.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "游戏任务主类仍残留固定 sleep，或 pause 改写数量与 3 处不符"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：阶梯上报/浏览/推荐游戏/组件领奖循环均在熔断后退出",
                count(mainFlat, "if(TaskAlternativeRequestGate.isStopped()){break;}") >= 5
                        && mainFlat.contains("for(LadderActionladderAction:ladderActions){if(TaskAlternativeRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<browse.length();i++){if(TaskAlternativeRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<games.length();i++){if(TaskAlternativeRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(intj=0;j<prizes.length()&&claimed<20;j++){if(TaskAlternativeRequestGate.isStopped()){break;}"),
                "循环守卫数量不足，或阶梯/浏览/推荐游戏/组件领奖循环未在熔断后退出"));

        out.add(new Check("既有业务守卫保留：黑名单、分项接管、第三方跳转、阶梯上报、浏览/补量、组件领奖上限与配额保留",
                mainCode.contains("MiniGameTaskListMap.isBlacklisted(")
                        && mainCode.contains("allowHeartDonat")
                        && mainCode.contains("isThirdPartyJump(")
                        && mainCode.contains("isThirdPartyJumpTask(")
                        && mainCode.contains("takeSubmitQuota(")
                        && mainCode.contains("MiniGameVendorReporter.supports(appId)")
                        && mainCode.contains("MiniGameVendorReporter.report(appId")
                        && mainCode.contains("DONE_EXTRA_SCENES")
                        && mainCode.contains("TAOBAO_SELF_SCENES")
                        && mainCode.contains("claimed < 20")
                        && mainCode.contains("receiveLadderTaskPrize")
                        && mainCode.contains("receiveZlTaskPrize")
                        && mainCode.contains("completeBrowseTasks(")
                        && mainCode.contains("completeRecommendGames(")
                        && mainCode.contains("completeChannelFloatingBall("),
                "黑名单/分项接管/第三方跳转/阶梯/厂商上报/组件领奖上限等既有业务守卫被破坏"));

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
        out.add(new Check("拒绝返回空对象的空安全兼容，预算测试覆盖 10 类新分类且具备游戏任务审计与闸门测试资产",
                rpcCode.contains("return \"{}\";")
                        && mainCode.contains("return TaskAlternativeRpcCall.call(method, data);")
                        && hasTests && coversCats,
                "闸门拒绝未返回空对象 / 调用方未空安全解析，或 MemberActionBudgetTest 未覆盖新分类/分类数(243)，或缺少 TaskAlternativeRequestAuditTest / TaskAlternativeGateTest"));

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
            System.out.println("用法：TaskAlternativeRequestAudit <repoRoot>");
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
