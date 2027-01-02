package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员积分兑换成功率与界面高效化审计（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberExchangeSuccessAudit <repoRoot>}
 *
 * <p>固化本次修复的约束：宿主受控通道频控对齐、按商品防重、成功口径统一、
 * 到账核实三态、订单号扩展、请求防碰撞、点击前拦截、动态按钮、
 * 轮询提前终止与成本摘要，防止后续回归到「点了没反应 / 一次也没成功」。
 */
public final class MemberExchangeSuccessAudit {

    private MemberExchangeSuccessAudit() {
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

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/";
    private static final String HOOK = J + "hook/ApplicationHook.java";
    private static final String EXCHANGE = J + "model/task/antMember/AntMemberExchange.java";
    private static final String RPC = J + "model/task/antMember/AntMemberRpcCall.java";
    private static final String BUILDER = J + "model/task/antMember/MemberExchangeRequestBuilder.java";
    private static final String POLICY = J + "model/task/antMember/MemberResultPolicy.java";
    private static final String BUDGET = J + "model/task/antMember/MemberActionBudget.java";
    private static final String STORE = J + "model/task/antMember/MemberExchangeStatusStore.java";
    private static final String UI_POLICY = J + "ui/settings/SelectionPagePolicy.java";
    private static final String UI = J + "ui/miuix/MiuixSelectionEditActivity.kt";
    private static final String TEST = T + "ui/settings/SelectionPagePolicySuccessTest.java";

    public static List<Check> run(String root) {
        String hook = read(root, HOOK);
        String exchange = read(root, EXCHANGE);
        String rpc = read(root, RPC);
        String builder = read(root, BUILDER);
        String policy = read(root, POLICY);
        String budget = read(root, BUDGET);
        String store = read(root, STORE);
        String uiPolicy = read(root, UI_POLICY);
        String ui = read(root, UI);
        String test = read(root, TEST);
        List<Check> out = new ArrayList<>();

        out.add(new Check("宿主兑换控制窗口与 App 冷却对齐",
                hook.contains("CONTROL_MIN_INTERVAL_MEMBER_EXCHANGE = 1_000L")
                        && hook.contains("case \"memberExchange\":\n                return CONTROL_MIN_INTERVAL_MEMBER_EXCHANGE;"),
                "避免 10 秒默认窗口吞掉 3 秒冷却内的第 2、3 次点击"));

        out.add(new Check("宿主按商品防重窗口与过期清理",
                hook.contains("MEMBER_EXCHANGE_GRAB_DEDUP_MS = 3_000L")
                        && hook.contains("lastMemberGrabAt.compute(")
                        && hook.contains("lastMemberGrabAt.entrySet().removeIf("),
                "放开 op 窗口后仍精确挡住同商品连点与兜底重发，且不无限增长"));

        out.add(new Check("兑换与余额统一会员侧成功口径",
                policy.contains("public static boolean isExchangeSuccess(JSONObject jo)")
                        && policy.contains("looksLikeFailureText(")
                        && exchange.contains("if (!MemberResultPolicy.isExchangeSuccess(jo)) {")
                        && exchange.contains("if (MemberResultPolicy.isExchangeSuccess(jo)) {")
                        && !exchange.contains("MessageUtil.checkResultCode(TAG, jo)) {\n                if (!confirmGranted"),
                "不再要求通用 checkResultCode 的 desc=处理成功 / resultCode=200"));

        out.add(new Check("余额解析兼容多字段与嵌套结构",
                exchange.contains("private static int firstBalance(JSONObject jo, int fallback)")
                        && exchange.contains("\"availablePoint\", \"balance\", \"point\", \"points\"")
                        && exchange.contains("JSONObject result = data.optJSONObject(\"result\")"),
                "余额查询成功是 confirmGranted 能核实扣减的前提"));

        out.add(new Check("到账核实返回三态，无法核实时不写成失败",
                exchange.contains("private enum GrantOutcome {")
                        && exchange.contains("UNVERIFIED")
                        && exchange.contains("verifyGrant(")
                        && exchange.contains("MemberExchangeStatusStore.STATE_PENDING, \"回执成功，待核实到账\"")
                        && exchange.contains("MemberResultPolicy.isAlreadyExchanged(jo)"),
                "订单号/积分扣减/幂等已兑换三种证据确认成功；余额查询失败记待核实而不是失败"));

        out.add(new Check("订单号证据扩展并与状态存储一致",
                exchange.contains("\"subOrderId\", \"orderIdStr\", \"exchangeOrderId\"")
                        && exchange.contains("jo.optJSONObject(\"result\")")
                        && store.contains("\"subOrderId\", \"orderIdStr\", \"exchangeOrderId\"")
                        && store.contains("JSONObject result = jo.optJSONObject(\"result\")"),
                "核实到订单时卡片也能拿到脱敏单号"));

        int exchangeRpcAt = rpc.indexOf("public static String exchangeMemberBenefit(");
        int nextRpcAt = rpc.indexOf("public static String queryDeliveryZoneDetail(", Math.max(0, exchangeRpcAt));
        String exchangeRpc = exchangeRpcAt >= 0 && nextRpcAt > exchangeRpcAt
                ? rpc.substring(exchangeRpcAt, nextRpcAt) : "";
        out.add(new Check("兑换 RPC 的 requestId 防碰撞与 JSON 安全构造",
                exchangeRpc.contains("MemberExchangeRequestBuilder.buildExchangeArgs(")
                        && builder.contains("public static String buildExchangeArgs(")
                        && builder.contains("String requestId = \"requestId\" + nowMillis + safeToken(benefitId) + safeToken(nonce);")
                        && builder.contains("public static String safeToken(String raw)")
                        && builder.contains("new JSONArray().put(body).toString()")
                        && !exchangeRpc.contains("String requestId = \"requestId\" + System.currentTimeMillis();"),
                "整点首枪并发时不同商品/不同请求不会撞同一毫秒 requestId 被幂等去重"));

        out.add(new Check("手动兑换余额读账本缓存且走独立预算",
                exchange.contains("int pointBalance = MemberPointLedger.cachedBalance(UserIdMap.getCurrentUid());")
                        && exchange.contains("exchangeSingleTarget(name, pointBalance, 100)")
                        && exchange.contains("MemberActionBudget.CAT_EXCHANGE_MANUAL")
                        && budget.contains("CAT_EXCHANGE_MANUAL = \"exchange.manual\"")
                        && budget.contains("m.put(CAT_EXCHANGE_MANUAL, 20);"),
                "手动点击不再为余额基线多发 RPC，且走独立额度不与后台领取抢 exchange.action"));

        out.add(new Check("兑换失败回退分支同样使用统一口径",
                exchange.contains("String resultCode = MemberResultPolicy.codeOf(jo);")
                        && exchange.contains("if (jo2 != null && MemberResultPolicy.isExchangeSuccess(jo2))"),
                "PARAM_ILLEGAL/SYSTEM_ERROR 回退不再因 desc 文案漏判成功"));

        out.add(new Check("秒杀回执与手动回执口径一致",
                exchange.contains("if (MemberResultPolicy.isExchangeSuccess(joRetry))")
                        && exchange.contains("GrantOutcome granted = verifyGrant(candidate.name")
                        && exchange.contains("granted == GrantOutcome.UNVERIFIED"),
                "整点补枪不会因为成功口径过严漏记成功"));

        out.add(new Check("权益页点击前统一前置判定",
                ui.contains("SelectionPagePolicy.exchangeBlockReason(")
                        && uiPolicy.contains("public static String exchangeBlockReason(")
                        && uiPolicy.contains("if (grabHour > 0 && nowHour >= 0 && nowHour < grabHour)")
                        && uiPolicy.contains("if (isCoolingDown(lastAt, now))")
                        && uiPolicy.contains("if (point > 0 && pointBalance > 0 && point > pointBalance)"),
                "未到点/积分不足/已兑换/提交中/待确认/冷却在点击时就给出可行动原因"));

        out.add(new Check("权益页动态按钮文案与禁用态",
                uiPolicy.contains("public static String exchangeButtonText(")
                        && uiPolicy.contains("public static boolean isExchangeEnabled(")
                        && ui.contains("SelectionPagePolicy.exchangeButtonText(")
                        && ui.contains("SelectionPagePolicy.isExchangeEnabled(")
                        && ui.contains("if (buttonEnabled) scheme.primary.copy(alpha = 0.12f)"),
                "卡片按钮直接显示已兑换/提交中/待确认/未到点/缺积分/不可兑/重试，不再永远是「兑换」"));

        out.add(new Check("混合支付点击前告知与提交文案不误导",
                uiPolicy.contains("public static String mixedPayNotice(")
                        && ui.contains("SelectionPagePolicy.mixedPayNotice(point, yuan)")
                        && uiPolicy.contains("已提交「")
                        && uiPolicy.contains("结果显示在商品卡片上"),
                "混合支付提前说明需收银台付款；纯积分提示指向卡片状态"));

        out.add(new Check("兑换轮询在终态后提前退出",
                ui.contains("var trackedExchangeIds by remember { mutableStateOf<Set<String>>(emptySet()) }")
                        && ui.contains("trackedExchangeIds = trackedExchangeIds + opt.id")
                        && ui.contains("SelectionPagePolicy.allTrackedSettled(")
                        && uiPolicy.contains("public static boolean allTrackedSettled(")
                        && ui.contains("break"),
                "成功/失败/跳过/待确认后不再空转读盘 10 秒"));

        out.add(new Check("页头预计积分与现金成本摘要",
                uiPolicy.contains("public static String costSummary(")
                        && ui.contains("val selectedCost = remember(isMemberBenefitList, sel, options)")
                        && ui.contains("SelectionPagePolicy.costSummary(points, cash)"),
                "勾选后一眼看到预计支出，只统计已勾选项不遍历整库"));

        out.add(new Check("成功率纯逻辑单测资产存在",
                new File(root, TEST).isFile()
                        && test.contains("isExchangeSuccess")
                        && test.contains("exchangeBlockReason")
                        && test.contains("buildExchangeArgs"),
                "统一口径、前置拦截与 requestId 防碰撞均有可调单测覆盖"));

        return out;
    }

    private static String read(String root, String relative) {
        try {
            return new String(Files.readAllBytes(new File(root, relative).toPath()), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int passed = 0;
        for (Check c : checks) {
            if (c.pass) passed++;
            System.out.println((c.pass ? "[PASS] " : "[FAIL] ") + c.name + (c.pass ? "" : " | " + c.detail));
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }
}
