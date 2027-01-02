package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员积分兑换补强包审计（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberExchangeStrengthenAudit <repoRoot>}
 *
 * <p>固化本次 5 点补强的约束：
 * <ol>
 *   <li>权益页接入跨进程账本余额（不再恒传 -1）；</li>
 *   <li>手动兑换前置余额改读账本缓存，不再多发一次余额 RPC，查到的余额回写账本；</li>
 *   <li>{@code lastBlockReason} 改 ThreadLocal，手动/秒杀并发不串台；</li>
 *   <li>成功口径兜底 data/result 嵌套失败文案；</li>
 *   <li>终态失败与可重试失败分开处理，并过滤跨天残留状态。</li>
 * </ol>
 */
public final class MemberExchangeStrengthenAudit {

    private MemberExchangeStrengthenAudit() {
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
    private static final String EXCHANGE = J + "model/task/antMember/AntMemberExchange.java";
    private static final String LEDGER = J + "model/task/antMember/MemberPointLedger.java";
    private static final String POLICY = J + "model/task/antMember/MemberResultPolicy.java";
    private static final String UI_POLICY = J + "ui/settings/SelectionPagePolicy.java";
    private static final String UI = J + "ui/miuix/MiuixSelectionEditActivity.kt";
    private static final String TEST = T + "ui/settings/MemberExchangeStrengthenTest.java";

    public static List<Check> run(String root) {
        String exchange = read(root, EXCHANGE);
        String ledger = read(root, LEDGER);
        String policy = read(root, POLICY);
        String uiPolicy = read(root, UI_POLICY);
        String ui = read(root, UI);
        String test = read(root, TEST);
        List<Check> out = new ArrayList<>();

        out.add(new Check("P0 权益页接入跨进程账本积分余额",
                ledger.contains("public static int cachedBalance(String userId)")
                        && ui.contains("MemberPointLedger.read(userId ?: \"\")")
                        && ui.contains("var pointBalance by remember { mutableStateOf(-1) }")
                        && ui.contains("pointBalance = pointBalance")
                        && ui.contains("pointBalance = pointBalance,")
                        && ui.contains("pointBalance,") && ui.contains("todayMessage,")
                        && uiPolicy.contains("public static String balanceSummary(int balance)"),
                "卡片「缺积分」拦截与页头余额真正拿到数据，不再恒传 -1 形同虚设"));

        out.add(new Check("P1 手动兑换前置余额读缓存而非再发 RPC",
                ledger.contains("public static void updateBalance(String userId, int balance)")
                        && exchange.contains("int pointBalance = MemberPointLedger.cachedBalance(UserIdMap.getCurrentUid());")
                        && !exchange.contains("int pointBalance = queryPointBalance();")
                        && exchange.contains("MemberPointLedger.updateBalance(UserIdMap.getCurrentUid(), balance)"),
                "一次点击不再固定消耗「前置余额 + 兑换 + 回查余额」3 次 RPC 与 exchange.balance 预算"));

        out.add(new Check("P1 拦截原因线程隔离，手动/秒杀并发不串台",
                exchange.contains("ThreadLocal<String> LAST_BLOCK_REASON")
                        && exchange.contains("private static void setBlockReason(String reason)")
                        && exchange.contains("private static String blockReason()")
                        && exchange.contains("String reason = blockReason();")
                        && !exchange.contains("private static volatile String lastBlockReason"),
                "A 商品的预算/熔断原因不会被 B 商品的空回包读走"));

        out.add(new Check("P2 成功口径兜底 data/result 嵌套失败文案",
                policy.contains("private static boolean hasNestedFailureText(JSONObject jo)")
                        && policy.contains("return !hasNestedFailureText(jo) && (explicitSuccessCode")
                        && policy.contains("&& !hasNestedFailureText(jo);"),
                "顶层 success=true 但 data/result.desc 写失败的矛盾回执不再被误判成功"));

        out.add(new Check("P2 终态失败与可重试失败分开，跨天残留状态不参与拦截",
                uiPolicy.contains("public static boolean isTerminalFailure(String message)")
                        && uiPolicy.contains("public static final String BUTTON_RETRY = \"重试\"")
                        && uiPolicy.contains("public static final String BUTTON_BLOCKED = \"不可兑\"")
                        && uiPolicy.contains("\"failed\".equals(state) && isTerminalFailure(message)")
                        && ui.contains("val todayState = exchangeStatus[opt.id]?.state")
                        && ui.contains("val todayMessage = exchangeStatus[opt.id]?.message ?: \"\"")
                        && ui.contains("snapshot.first.filterValues { it.day == today }"),
                "终态失败点一次就提示不可再兑，瞬时失败可重试；昨天结果不会把今天锁死"));

        out.add(new Check("补强逻辑单测资产存在",
                new File(root, TEST).isFile()
                        && test.contains("nestedFailureTextIsRejectedEvenWithSuccessFlag")
                        && test.contains("terminalFailureBlocksAndRetryableAllows")
                        && test.contains("buttonTextAndEnabledDistinguishTerminalFromRetry")
                        && test.contains("balanceSummaryShowsOnlyKnownBalance"),
                "5 点补强均有可调单测覆盖"));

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
