package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员（antMember）周边子模块（福利金 / 商家服务 / 蚂蚁保障 / 青春特权 / 包裹游历）
 * 请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberPeripheralRequestAudit <repoRoot>}
 *
 * <p>检查 13 项：五个模块共用闸门与预算注入、13 类新增每日预算、统一请求封装（先预算后 RPC、
 * 结果登记、节拍等待）、循环守卫与熔断退出、固定等待清除（保留业务落账等待）。未改基线应 0/13。
 */
public final class MemberPeripheralRequestAudit {

    private MemberPeripheralRequestAudit() {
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

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String BUDGET = J + "MemberActionBudget.java";
    private static final String WELFARE = J + "WelfareFund.java";
    private static final String MERCHANT = J + "MerchantService.java";
    private static final String INSURANCE = J + "AntInsurance.java";
    private static final String YOUTH = J + "YouthPrivilege.java";
    private static final String PARCEL = J + "ParcelJourney.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = T + "MemberPeripheralRequestAuditTest.java";

    private static final String[] NEW_CATS = {
            "CAT_WELFARE_SIGN", "CAT_WELFARE_QUERY", "CAT_WELFARE_TASK",
            "CAT_MERCHANT_CHECK", "CAT_MERCHANT_SIGN", "CAT_MERCHANT_QUERY", "CAT_MERCHANT_ACTION",
            "CAT_INSURANCE_QUERY", "CAT_INSURANCE_ACTION",
            "CAT_YOUTH_QUERY", "CAT_YOUTH_ACTION",
            "CAT_PARCEL_QUERY", "CAT_PARCEL_ACTION"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String welfare = read(repoRoot, WELFARE);
        String merchant = read(repoRoot, MERCHANT);
        String insurance = read(repoRoot, INSURANCE);
        String youth = read(repoRoot, YOUTH);
        String parcel = read(repoRoot, PARCEL);
        String welfareCode = stripComments(welfare);
        String merchantCode = stripComments(merchant);
        String insuranceCode = stripComments(insurance);
        String youthCode = stripComments(youth);
        String parcelCode = stripComments(parcel);

        boolean allCats = true;
        for (String c : NEW_CATS) {
            if (!budget.contains("String " + c + " = ")
                    || !budget.contains("m.put(" + c + ",")
                    || !budget.contains("if (" + c + ".equals(cat))")) {
                allCats = false;
                break;
            }
        }
        out.add(new Check("每日预算新增 13 类周边模块动作并配上限与中文标签",
                allCats,
                "MemberActionBudget 未覆盖福利金/商家服务/蚂蚁保障/青春特权/包裹游历的每日上限或标签"));

        out.add(new Check("五个周边子模块均接入请求闸门并注入共享每日预算",
                welfare.contains("private static final MemberRequestGate GATE")
                        && welfare.contains("new MemberRequestGate(\"welfareFund\"")
                        && welfare.contains("BaseAntMember::consumeBudget")
                        && welfare.contains("GATE.beginRound();")
                        && merchant.contains("new MemberRequestGate(\"merchantService\"")
                        && merchant.contains("BaseAntMember::consumeBudget")
                        && merchant.contains("GATE.beginRound();")
                        && merchant.contains("GATE.beginDayIfNeeded();")
                        && insurance.contains("new MemberRequestGate(\"insurance\"")
                        && insurance.contains("BaseAntMember::consumeBudget")
                        && insurance.contains("GATE.beginRound();")
                        && youth.contains("new MemberRequestGate(\"youthPrivilege\"")
                        && youth.contains("BaseAntMember::consumeBudget")
                        && youth.contains("GATE.beginRound();")
                        && parcel.contains("new MemberRequestGate(\"parcelJourney\"")
                        && parcel.contains("BaseAntMember::consumeBudget")
                        && parcel.contains("GATE.beginRound();"),
                "模块仍以固定 sleep 串行发请求：无节拍/熔断/每日预算，或与会员主轮共用状态"));

        out.add(new Check("福利金：签到 / 任务查询 / 任务触发均先扣预算与尝试上限再发 RPC",
                welfare.contains("GATE.tryRequest(\"signIn\", 2)")
                        && welfare.contains("GATE.consumeBudget(MemberActionBudget.CAT_WELFARE_SIGN)")
                        && welfare.contains("GATE.tryRequest(\"taskQuery\", 2)")
                        && welfare.contains("GATE.consumeBudget(MemberActionBudget.CAT_WELFARE_QUERY)")
                        && welfare.contains("GATE.tryRequest(\"task:\" + appletId + \":\" + stageCode, 2)")
                        && welfare.contains("GATE.consumeBudget(MemberActionBudget.CAT_WELFARE_TASK)")
                        && welfare.contains("GATE.record(jo);")
                        && welfare.contains("GATE.sleep();")
                        && welfare.contains("GATE.isStopped()"),
                "福利金签到/查询/触发仍直接发 RPC：无预算上限、无尝试上限、失败不熔断"));

        out.add(new Check("福利金：任务循环受熔断约束且清除 500ms 固定等待",
                welfare.contains("syncCandidates(list);\n            for (int i = 0; i < list.length(); i++) {\n                if (GATE.isStopped()) {")
                        && welfare.contains("if (GATE.isStopped()) {\n                    break;\n                }")
                        && welfare.contains("if (!GATE.isStopped()) {\n                    triggerTask(appletId, \"send\", title);")
                        && !welfareCode.contains("TimeUtil.sleep(500)"),
                "福利金任务循环未在熔断后退出，或仍保留 500ms 固定等待"));

        out.add(new Check("商家服务：统一 rpc 封装先预算/尝试上限再发请求并登记结果",
                merchant.contains("private static JSONObject rpc(String category, String key, int maxAttempts,\n"
                        + "                                  Supplier<String> call)")
                        && merchant.indexOf("GATE.isStopped() || !GATE.tryRequest(key, maxAttempts)")
                        < merchant.indexOf("String raw = call.get();")
                        && merchant.contains("GATE.consumeBudget(category)) {\n            return null;\n        }\n        JSONObject jo = null;")
                        && merchant.contains("GATE.record(jo);\n        GATE.sleep();")
                        && merchant.contains("MemberActionBudget.CAT_MERCHANT_CHECK")
                        && merchant.contains("MemberActionBudget.CAT_MERCHANT_SIGN")
                        && merchant.contains("MemberActionBudget.CAT_MERCHANT_QUERY")
                        && merchant.contains("MemberActionBudget.CAT_MERCHANT_ACTION"),
                "商家服务请求未统一走闸门：预算扣减晚于 RPC、结果未登记或漏掉分类"));

        out.add(new Check("商家服务：任务/动作/乐豆循环受熔断与尝试上限约束，清除 5000/500ms 固定等待",
                merchant.contains("String actionCode = getActionCode(task);")
                        && merchant.contains("\"taskFinish:\" + bizId, 2")
                        && merchant.contains("\"taskReceive:\" + taskCode, 2")
                        && merchant.contains("\"produce:\" + actionCode, 12")
                        && merchant.contains("\"ballReceive:\" + ballId, 1")
                        && merchant.contains("\"kmdkSignUpQuery\", 5")
                        && merchant.contains("if (GATE.isStopped()) {\n                    break;\n                }")
                        && !merchantCode.contains("TimeUtil.sleep(5000)")
                        && !merchantCode.contains("TimeUtil.sleep(500)"),
                "商家服务任务完成/领取/开门打卡无尝试上限或仍保留 5000ms/500ms 固定等待"));

        out.add(new Check("蚂蚁保障：统一 call 封装保留限流退避并接入闸门/预算/分类",
                insurance.contains("private static JSONObject call(String category, String key, int maxAttempts,\n"
                        + "                                   ThrottleRetry.RawCall raw)")
                        && insurance.indexOf("GATE.isStopped() || !GATE.tryRequest(key, maxAttempts)")
                        < insurance.indexOf("ThrottleRetry.call(TAG + \" \" + key, raw)")
                        && insurance.contains("GATE.consumeBudget(category)) {\n            return null;\n        }")
                        && insurance.contains("GATE.record(jo);\n        GATE.sleep();")
                        && insurance.contains("MemberActionBudget.CAT_INSURANCE_QUERY")
                        && insurance.contains("MemberActionBudget.CAT_INSURANCE_ACTION"),
                "蚂蚁保障 RPC 仍直接 new JSONObject 发包：无预算、无节拍、无分级熔断"));

        out.add(new Check("蚂蚁保障：保障金 / 安心豆循环受熔断约束且保留 ThrottleRetry",
                insurance.contains("\"gainList\", 2")
                        && insurance.contains("\"gain\", 30")
                        && insurance.contains("\"lotteryNum\", 2")
                        && insurance.contains("\"beanSignQuery\", 2")
                        && insurance.contains("\"beanAccount\", 4")
                        && insurance.contains("\"beanDetail:\" + str, 2")
                        && insurance.contains("\"beanExchange:\" + str, 2")
                        && insurance.contains("while (itKeys.hasNext()) {\n                    if (GATE.isStopped()) {\n                        break;\n                    }")
                        && insurance.contains("for (int i = 0; i < jSONArray.length(); i++) {\n                            if (GATE.isStopped()) {\n                                break;\n                            }")
                        && insuranceCode.contains("ThrottleRetry.call(TAG + \" \" + key, raw)"),
                "保障金列表逐项领取无熔断退出，或丢失 ThrottleRetry 限流退避保护"));

        out.add(new Check("青春特权：rpc 统一门控、按 query/动作分预算、结果登记与熔断",
                youth.contains("private static final MemberRequestGate GATE")
                        && youth.contains("GATE.isStopped() || !GATE.tryRequest(method, maxAttemptsFor(method))")
                        && youth.contains("GATE.consumeBudget(categoryOf(method))")
                        && youth.contains("method.startsWith(\"query\")")
                        && youth.contains("MemberActionBudget.CAT_YOUTH_QUERY")
                        && youth.contains("MemberActionBudget.CAT_YOUTH_ACTION")
                        && youth.contains("GATE.record(result);\n        GATE.sleep();")
                        && youth.contains("MemberResultPolicy.Outcome.RETRYABLE")
                        && youth.contains("runCheckInOnly() {\n        GATE.beginRound();")
                        && youth.contains("runInternal(boolean checkIn, boolean tasks, boolean draw) {\n        GATE.beginRound();"),
                "青春特权 rpc 未经过闸门/预算分类，或入口未重置轮次"));

        out.add(new Check("青春特权：任务/签到/十连抽受熔断约束，清除 800/300ms 固定等待",
                youth.contains("for (int round = 1; round <= 3; round++) {\n            if (GATE.isStopped()) {\n                break;\n            }")
                        && youth.contains("for (JSONObject task : tasks) {\n                if (GATE.isStopped()) {\n                    break;\n                }")
                        && youth.contains("if (!GATE.isStopped() && handleFeeds(response))")
                        && youth.contains("private void doCheckIn() {\n        if (GATE.isStopped()) {")
                        && youth.contains("if (GATE.isStopped()) {\n            return;\n        }\n        Status.flagToday(FLAG_MULTI_DRAWS);")
                        && youth.contains("if (\"queryTaskModel\".equals(method)")
                        && !youthCode.contains("TimeUtil.sleep(800)")
                        && !youthCode.contains("TimeUtil.sleep(300)"),
                "青春特权循环未在熔断时退出，十连抽可能在未发请求时误标记，或仍保留 800/300ms 固定等待"));

        out.add(new Check("包裹游历：rpc 统一门控、按查询/动作分预算、结果登记与分类尝试上限",
                parcel.contains("private static final MemberRequestGate GATE")
                        && parcel.contains("GATE.isStopped() || !GATE.tryRequest(method, maxAttemptsFor(method))")
                        && parcel.contains("GATE.consumeBudget(categoryOf(method))")
                        && parcel.contains("MemberActionBudget.CAT_PARCEL_QUERY")
                        && parcel.contains("MemberActionBudget.CAT_PARCEL_ACTION")
                        && parcel.contains("GATE.record(response);\n        GATE.sleep();")
                        && parcel.contains("MemberResultPolicy.Outcome.RETRYABLE")
                        && parcel.contains("RPC_BOARD_QUERY_LATEST.equals(method) || RPC_BOARD_ROLL.equals(method)")
                        && parcel.contains("return 24;")
                        && parcel.contains("return 40;")
                        && parcel.contains("private void runInternal() {\n        GATE.beginRound();"),
                "包裹游历 rpc 未经过闸门/预算分类，棋盘循环尝试上限缺失或入口未重置轮次"));

        out.add(new Check("包裹游历：棋盘/任务循环受熔断约束，清除 800/500/1000/STAGE_INTERVAL 固定等待",
                parcel.contains("for (int round = 0; round < 20; round++) {\n            if (GATE.isStopped()) {\n                break;\n            }")
                        && parcel.contains("if (GATE.isStopped()) {\n                break;\n            }\n            JSONObject task = list.optJSONObject(i);")
                        && parcel.contains("if (GATE.isStopped()) {\n                break;\n            }\n            int pendingAfter = queryPendingTaskRewardAmount();")
                        && parcel.contains("private boolean signupBestRedPacket(Set<String> handledTaskIds) {\n        if (GATE.isStopped()) {")
                        && parcel.contains("private boolean grantBoardReward(String orderId) {\n        if (GATE.isStopped()) {")
                        && !parcelCode.contains("TimeUtil.sleep(800L)")
                        && !parcelCode.contains("TimeUtil.sleep(STAGE_INTERVAL)")
                        && !parcelCode.contains("TimeUtil.sleep(completedTasks ? 1000L : 500L)")
                        && !parcel.contains("\"STAGE_INTERVAL\"") && !parcel.contains("long STAGE_INTERVAL")
                        && parcelCode.contains("TimeUtil.sleep(REWARD_SETTLE_WAIT)"),
                "包裹游历循环未在熔断后退出，或仍保留 800/500/1000ms 固定等待 / 误删 1500ms 落账等待"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile();
        boolean coversCats = true;
        String budgetTest = read(repoRoot, BUDGET_TEST);
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("预算测试覆盖 13 类新分类并具备审计测试资产（可进 CI）",
                hasTests && coversCats,
                "MemberActionBudgetTest 未覆盖新分类，或缺少 MemberPeripheralRequestAuditTest"));

        return out;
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
            System.out.println("用法：MemberPeripheralRequestAudit <repoRoot>");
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
