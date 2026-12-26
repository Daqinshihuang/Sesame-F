package io.github.daqinshihuang.sesame.model.base;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 复核补漏（第 69 步）请求治理接入审计。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.base.ReviewSupplementAudit <repoRoot>}
 *
 * <p>补上全盘复核发现的三条无闸门请求路径：
 * <ul>
 *   <li>{@code GameTaskCompleter}：黑名单任务补做 4~5 个接口，原来直连 requestString；</li>
 *   <li>{@code SesameSportsNative}：WebView JS 桥接 mtopCall，绕过乐游记统一入口；</li>
 *   <li>{@code MemberPointLedger}：积分流水同步最多 50 次请求，无预算/节拍/熔断；</li>
 * </ul>
 * 并清理 {@code AntMember.queryPointBallList} 遗留直连；同时把厂商上报（MiniGameVendorReporter）
 * 接入 GameTask 共享的 game_report_budget.json 与 PACER。检查 13 项，未改基线应 0/13。
 */
public final class ReviewSupplementAudit {

    private ReviewSupplementAudit() {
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

    private static final String P = "app/src/main/java/io/github/daqinshihuang/sesame/model/base/";
    private static final String SP = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/sesameSports/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TP = "app/src/test/java/io/github/daqinshihuang/sesame/model/base/";
    private static final String TA = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AG = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antGame/";

    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String GTC_BUDGET = P + "GameTaskCompleterBudget.java";
    private static final String GTC_GATE = P + "GameTaskCompleterRequestGate.java";
    private static final String GTC_RPC = P + "GameTaskCompleterRpcCall.java";
    private static final String GTC_MAIN = P + "GameTaskCompleter.java";
    private static final String SS_RPC = SP + "SesameSportsRpcCall.java";
    private static final String SS_NATIVE = SP + "SesameSportsNative.java";
    private static final String MPL_GATE = AM + "MemberPointLedgerRequestGate.java";
    private static final String MPL_RPC = AM + "MemberPointLedgerRpcCall.java";
    private static final String MPL_MAIN = AM + "MemberPointLedger.java";
    private static final String AM_MAIN = AM + "AntMember.java";
    private static final String BUDGET_TEST = TA + "MemberActionBudgetTest.java";
    private static final String GTC_GATE_TEST = TP + "GameTaskCompleterGateTest.java";
    private static final String AUDIT_TEST = TP + "ReviewSupplementAuditTest.java";
    private static final String GAME_TASK = AG + "GameTask.java";
    private static final String VENDOR_REPORTER = AG + "MiniGameVendorReporter.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String gtcBudget = read(repoRoot, GTC_BUDGET);
        String gtcGate = stripComments(read(repoRoot, GTC_GATE));
        String gtcRpc = stripComments(read(repoRoot, GTC_RPC));
        String gtcMain = stripComments(read(repoRoot, GTC_MAIN));
        String ssRpc = stripComments(read(repoRoot, SS_RPC));
        String ssNative = stripComments(read(repoRoot, SS_NATIVE));
        String mplGate = stripComments(read(repoRoot, MPL_GATE));
        String mplRpc = stripComments(read(repoRoot, MPL_RPC));
        String mplMain = stripComments(read(repoRoot, MPL_MAIN));
        String amMain = stripComments(read(repoRoot, AM_MAIN));
        String budgetTest = read(repoRoot, BUDGET_TEST);
        String gameTask = stripComments(read(repoRoot, GAME_TASK));
        String vendorReporter = stripComments(read(repoRoot, VENDOR_REPORTER));

        out.add(new Check("每日预算新增 4 类复核补漏分类并配上限与中文标签",
                budget.contains("CAT_GAMECOMPLETE_QUERY = \"gamecomplete.query\"")
                        && budget.contains("CAT_GAMECOMPLETE_ACTION = \"gamecomplete.action\"")
                        && budget.contains("CAT_GAMECOMPLETE_THIRD = \"gamecomplete.third\"")
                        && budget.contains("CAT_POINT_LEDGER = \"point.ledger\"")
                        && budget.contains("m.put(CAT_GAMECOMPLETE_QUERY, 30);")
                        && budget.contains("m.put(CAT_GAMECOMPLETE_ACTION, 60);")
                        && budget.contains("m.put(CAT_GAMECOMPLETE_THIRD, 20);")
                        && budget.contains("m.put(CAT_POINT_LEDGER, 80);")
                        && budget.contains("return \"游戏补做查询\";")
                        && budget.contains("return \"游戏补做动作\";")
                        && budget.contains("return \"跳转任务补做\";")
                        && budget.contains("return \"会员积分流水\";"),
                "4 类新分类/上限/中文标签缺失，日志无法区分接口族"));

        out.add(new Check("游戏补做每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                gtcBudget.contains("game_task_completer_daily_budget.json")
                        && gtcBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && gtcBudget.contains("new MemberActionBudget(")
                        && gtcBudget.contains("public static boolean consume(String category)")
                        && gtcBudget.contains("gamecompleter::budget::")
                        && gtcBudget.contains("MemberClock.dayScoped(")
                        && gtcBudget.contains("public static void roll()")
                        && gtcGate.contains("GameTaskCompleterBudget::consume"),
                "补做预算未按 uid 落盘/隔离，或闸门未注入 consume/roll"));

        out.add(new Check("游戏补做闸门参数明确：单轮 120 次、800ms + 200ms 抖动、失败 3 次、同 key 按分类限次",
                gtcGate.contains("MAX_ROUND_REQUESTS = 120")
                        && gtcGate.contains("MIN_INTERVAL_MS = 800L")
                        && gtcGate.contains("JITTER_MS = 200L")
                        && gtcGate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gtcGate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gtcGate.contains("ROUND_IDLE_RESET_MS = 60_000L")
                        && gtcGate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gtcGate.contains("static int maxAttemptsFor(String category)")
                        && gtcGate.contains("if (MemberActionBudget.CAT_GAMECOMPLETE_QUERY.equals(category)) {\n            return 4;")
                        && gtcGate.contains("if (MemberActionBudget.CAT_GAMECOMPLETE_ACTION.equals(category)) {\n            return 3;"),
                "补做闸门节拍/预算/尝试上限参数缺失，或分类上限未收紧"));

        out.add(new Check("游戏补做门控语义与结果分级：熔断优先、success/回放/共享策略承接",
                gtcGate.contains("if (GATE.isStopped()) {\n            return false;\n        }")
                        && gtcGate.contains("GATE.tryRequest(key, maxAttemptsFor(category))")
                        && gtcGate.contains("GATE.consumeBudget(category)")
                        && gtcGate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gtcGate.contains("if (jo.optBoolean(\"success\", false)) {\n            return MemberResultPolicy.Outcome.SUCCESS;\n        }")
                        && gtcGate.contains("MemberResultPolicy.Outcome shared = MemberResultPolicy.classify(jo);")
                        && gtcGate.contains("public static void recordFailure() {\n        GATE.record(MemberResultPolicy.Outcome.RETRYABLE);\n    }")
                        && gtcGate.contains("public static void beginRoundIfIdle()"),
                "补做门控顺序/结果分级/空闲自动开轮不完整，失败不会熔断或回放会误熔断"));

        out.add(new Check("游戏补做 RPC 统一入口：门控 → 请求 → 结果登记 → 节拍，拒绝返回 null/空串",
                gtcRpc.contains("GameTaskCompleterRequestGate.allow(requestKey(api, data), category)")
                        && gtcRpc.contains("ApplicationHook.requestString(api, data)")
                        && gtcRpc.contains("GameTaskCompleterRequestGate.recordFailure();")
                        && gtcRpc.contains("GameTaskCompleterRequestGate.record(resp);")
                        && gtcRpc.contains("GameTaskCompleterRequestGate.sleep();")
                        && gtcRpc.contains("static String categoryOf(String api, String data)")
                        && gtcRpc.contains("static String requestKey(String api, String data)"),
                "补做请求未收口到 RpcCall/未先门控/异常与响应未登记"));

        out.add(new Check("游戏补做主流程接入闸门：入口开轮、各请求后熔断收敛、无固定 sleep/直连",
                gtcMain.contains("GameTaskCompleterRequestGate.beginRoundIfIdle();")
                        && gtcMain.contains("if (GameTaskCompleterRequestGate.isStopped()) {")
                        && count(gtcMain, "GameTaskCompleterRequestGate.isStopped()") >= 5
                        && gtcMain.contains("GameTaskCompleterRpcCall.call(api, data);")
                        && !gtcMain.contains("ApplicationHook")
                        && !gtcMain.contains("Thread.sleep")
                        && gtcMain.contains("TaskAlternative.hasExecuteQuota(listTitle, title, desc)"),
                "补做主流程仍可绕过熔断，或直连 requestString/固定 sleep 残留"));

        out.add(new Check("WebView native 桥接接入乐游记统一入口并保留原始 JSON 返回语义",
                ssNative.contains("SesameSportsRpcCall.rawJsonCall(api, data)")
                        && ssNative.contains("gate-blocked")
                        && !ssNative.contains("ApplicationHook")
                        && ssRpc.contains("public static String rawJsonCall(String api, String dataText)")
                        && ssRpc.contains("SesameSportsRequestGate.allow(requestKey(name, \"\"), category)")
                        && ssRpc.contains("SesameSportsRequestGate.classify(retCode, retMsg, raw, \"\")")
                        && ssRpc.contains("SesameSportsRequestGate.record(SesameSportsRequestGate.classify(")
                        && ssRpc.contains("SesameSportsRequestGate.sleep();"),
                "native 桥接绕过乐游记闸门，或 rawJsonCall 未完成门控/分级/节拍"));

        out.add(new Check("会员积分流水同步接入统一入口：无 ApplicationHook/Thread.sleep 残留",
                !mplMain.contains("ApplicationHook")
                        && !mplMain.contains("Thread.sleep")
                        && mplMain.contains("MemberPointLedgerRequestGate.beginDay();")
                        && mplMain.contains("MemberPointLedgerRequestGate.isStopped()")
                        && mplMain.contains("MemberPointLedgerRpcCall.call(RPC_POINT_INFO")
                        && mplMain.contains("MemberPointLedgerRpcCall.call(RPC_POINT_RECORD")
                        && mplMain.contains("\"pointRecord|\" + type + \"|\" + page"),
                "积分流水仍直连 requestString 或翻页固定 sleep 未改闸门"));

        out.add(new Check("积分流水闸门：每日 80 次、300ms + 150ms 节拍、同 key 2 次、接共享预算",
                mplGate.contains("MAX_DAY_REQUESTS = 80")
                        && mplGate.contains("MIN_INTERVAL_MS = 300L")
                        && mplGate.contains("JITTER_MS = 150L")
                        && mplGate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && mplGate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 2")
                        && mplGate.contains("BaseAntMember::consumeBudget")
                        && mplGate.contains("MemberActionBudget.CAT_POINT_LEDGER")
                        && mplGate.contains("GATE.beginDayIfNeeded()")
                        && mplGate.contains("GATE.tryRequest(key, Math.max(1, maxAttempts))")
                        && mplGate.contains("GATE.consumeBudget(MemberActionBudget.CAT_POINT_LEDGER)"),
                "积分流水闸门参数缺失/未跨天重置/未接共享预算"));

        out.add(new Check("积分流水 RPC 入口：先门控再请求、空响应与异常按可重试登记并节拍",
                mplRpc.contains("MemberPointLedgerRequestGate.allow(key, maxAttempts)")
                        && mplRpc.contains("ApplicationHook.requestString(api, data, 1, 0)")
                        && mplRpc.contains("MemberPointLedgerRequestGate.recordFailure();")
                        && mplRpc.contains("MemberPointLedgerRequestGate.record(new JSONObject(raw));")
                        && mplRpc.contains("MemberPointLedgerRequestGate.sleep();")
                        && mplRpc.contains("API_POINT_INFO")
                        && mplRpc.contains("API_POINT_RECORD"),
                "积分流水 RPC 入口未门控或异常/空响应未登记"));

        out.add(new Check("遗留积分球查询直连清理：走会员入口并受预算/结果登记/节拍约束",
                !amMain.contains("ApplicationHook.requestString(\"com.alipay.gamecenteruprod.biz.rpc.v3.queryPointBallList\"")
                        && amMain.contains("consumeBudget(MemberActionBudget.CAT_GAME_POINT_BALL)")
                        && amMain.contains("AntMemberRpcCall.queryPointBallList()")
                        && amMain.contains("recordOutcome(outcome)")
                        && amMain.contains("paceSleep()"),
                "AntMember.queryPointBallList 仍绕过会员预算与统一入口"));

        out.add(new Check("第三方厂商上报接入共享预算与熔断：report 入口预算/最小间隔/熔断，内部实现不可绕过",
                gameTask.contains("static boolean beforeVendorReport(String appId)")
                        && gameTask.contains("budget().tryConsume(key, now)")
                        && gameTask.contains("PACER.allows(key, now)")
                        && gameTask.contains("budget().delayBefore(key, now)")
                        && gameTask.contains("budget().markRequest(key, System.currentTimeMillis())")
                        && gameTask.contains("static void afterVendorReport(String appId, boolean ok)")
                        && gameTask.contains("GameReportResultPolicy.Outcome.UNKNOWN")
                        && vendorReporter.contains("GameTask.beforeVendorReport(appId)")
                        && vendorReporter.contains("GameTask.afterVendorReport(appId, ok)")
                        && vendorReporter.contains("private static boolean reportInternal(")
                        && !vendorReporter.contains("public static boolean reportInternal("),
                "MiniGameVendorReporter 仍绕过 game_report_budget.json 与 PACER 熔断（任务循环可连续登录/上报）"));

        boolean hasTests = new File(repoRoot, GTC_GATE_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(241, m.size());")
                && budgetTest.contains("MemberActionBudget.CAT_MEMBER_WISH")
                && budgetTest.contains("MemberActionBudget.CAT_GAMECOMPLETE_QUERY")
                && budgetTest.contains("MemberActionBudget.CAT_GAMECOMPLETE_ACTION")
                && budgetTest.contains("MemberActionBudget.CAT_GAMECOMPLETE_THIRD")
                && budgetTest.contains("MemberActionBudget.CAT_POINT_LEDGER");
        out.add(new Check("复核补漏测试资产与分类数 241 同步（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类/分类数(241)，或缺少闸门/审计测试"));

        return out;
    }

    private static int count(String text, String sub) {
        if (text == null || sub == null || sub.isEmpty()) {
            return 0;
        }
        int n = 0;
        int idx = 0;
        while ((idx = text.indexOf(sub, idx)) >= 0) {
            n++;
            idx += sub.length();
        }
        return n;
    }

    private static String read(String repoRoot, String relative) {
        try {
            File f = new File(repoRoot, relative);
            if (!f.isFile()) {
                return "";
            }
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static String stripComments(String src) {
        if (src == null || src.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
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
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("用法：ReviewSupplementAudit <repoRoot>");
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
    }
}
