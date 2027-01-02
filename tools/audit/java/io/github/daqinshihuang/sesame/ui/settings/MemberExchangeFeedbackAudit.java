package io.github.daqinshihuang.sesame.ui.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员积分兑换反馈增强审计（CI 可跑）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.ui.settings.MemberExchangeFeedbackAudit <repoRoot>}
 *
 * <p>固化：兑换状态存储（含订单号脱敏）、兑换链路各分支回写、权益页卡片展示与防重复兑换、
 * 顶部六项筛选与「实时记录」面板，防止后续回归。
 */
public final class MemberExchangeFeedbackAudit {

    private MemberExchangeFeedbackAudit() {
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
    private static final String STORE = J + "model/task/antMember/MemberExchangeStatusStore.java";
    private static final String EXCHANGE = J + "model/task/antMember/AntMemberExchange.java";
    private static final String SELECTION = J + "ui/miuix/MiuixSelectionEditActivity.kt";
    private static final String POLICY = J + "ui/settings/SelectionPagePolicy.java";
    private static final String BUDGET = J + "model/task/antMember/MemberActionBudget.java";
    private static final String FILEUTIL = J + "util/FileUtil.java";

    private static String read(Path root, String rel) {
        try {
            return new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public static List<Check> run(String rootPath) {
        Path root = java.nio.file.Paths.get(rootPath);
        String store = read(root, STORE);
        String exchange = read(root, EXCHANGE);
        String selection = read(root, SELECTION);
        String policy = read(root, POLICY);
        String fileUtil = read(root, FILEUTIL);
        String budget = read(root, BUDGET);
        List<Check> out = new ArrayList<>();

        out.add(new Check("兑换状态存储：商品级状态 + 100 条历史上限",
                store.contains("MAX_HISTORY = 100")
                        && store.contains("MAX_ITEMS = 300")
                        && store.contains("public static final class Status"),
                "按商品保存最近一次结果并保留最近 100 条兑换记录"));

        out.add(new Check("兑换状态存储：写盘走 WriteResultPolicy 且失败有日志",
                store.contains("WriteResultPolicy.isSaved(")
                        && store.contains("WriteResultPolicy.failedText(")
                        && store.contains("getMemberExchangeStatusFile("),
                "不丢弃写盘结果，避免状态默默丢失"));

        out.add(new Check("兑换状态存储：去重窗口与落盘节流",
                store.contains("DEDUP_WINDOW_MS = 1_500L")
                        && store.contains("PERSIST_MIN_INTERVAL_MS = 2_000L")
                        && store.contains("static boolean isDuplicate("),
                "秒杀高频失败不刷屏、不反复写盘"));

        out.add(new Check("兑换状态存储：订单号提取覆盖多字段并脱敏到后四位",
                store.contains("for (String key : new String[]{\"orderId\", \"bizOrderNo\", \"tradeNo\", \"orderNo\", \"bizNo\"})")
                        && store.contains("extractTradeNo(data)")
                        && store.contains("public static final int TRADE_NO_TAIL = 4;")
                        && store.contains("public static String maskTradeNo(")
                        && store.contains("substring(value.length() - TRADE_NO_TAIL)"),
                "状态文件在跨进程共享目录，只留后四位可核对又不泄露完整单号"));

        out.add(new Check("兑换状态存储：卡片今日文案与记录列表文案",
                store.contains("public static String describeToday(")
                        && store.contains("public static String describeRecord(")
                        && store.contains("今日已兑换")
                        && store.contains("!todayKey().equals(status.day)")
                        && store.contains("recent(int limit)"),
                "跨天不展示旧结果，记录列表含时间/商品/结果/单号"));

        out.add(new Check("兑换状态存储：「有货」判定只排除已兑换与售罄类终态",
                store.contains("public static boolean looksAvailable(Status status)")
                        && store.contains("SOLD_OUT_HINTS")
                        && store.contains("超出限购"),
                "没有记录或只是瞬时失败的商品仍算有货，不会把没打过的商品提前隐藏"));

        out.add(new Check("权益页入口：当前账号状态文件定位",
                fileUtil.contains("getMemberExchangeStatusFile")
                        && fileUtil.contains("memberExchangeStatus.json"),
                "宿主写、App 权益页读同一份文件"));

        out.add(new Check("手动兑换前置防重：今日已兑换直接跳过并写 skipped",
                exchange.contains("if (!Status.canMemberPointExchangeBenefitToday(benefitId)) {")
                        && exchange.contains("STATE_SKIPPED, \"今日已兑换\""),
                "与秒杀共用每商品每日一次的结果，避免重复请求与白占名额"));

        out.add(new Check("手动兑换链路：排队/成功/失败/待付款/未到点均有状态回写",
                exchange.contains("STATE_QUEUED, \"正在提交兑换\"")
                        && exchange.contains("STATE_SUCCESS, \"消耗 \" + point + \" 积分\"")
                        && exchange.contains("extractTradeNo(jo)")
                        && exchange.contains("STATE_PENDING, \"已转混合支付，待付款\"")
                        && exchange.contains("\"点开抢，未到时间\"")
                        && exchange.contains("\"积分不足：需\""),
                "商品级反馈的核心节点在宿主链路全部落状态"));

        out.add(new Check("混合支付分支：调起成功待付款/失败原因可区分",
                exchange.contains("\"收银台已调起，待付款\"")
                        && exchange.contains("\"收银台调起失败\"")
                        && exchange.contains("\"混合支付详情获取失败\""),
                "混合支付商品的状态不再等同失败"));

        out.add(new Check("整点秒杀链路：成功/风控/失败/未核实回写并收尾 flush",
                exchange.contains("STATE_SUCCESS, \"秒杀消耗 \" + candidate.point + \" 积分\"")
                        && exchange.contains("\"命中风控验证\"")
                        && exchange.contains("MemberExchangeStatusStore.flush()")
                        && exchange.contains("\"本轮没抢到（请求被限流或空回包）\""),
                "秒杀结果与手动兑换共用同一套卡片状态"));

        out.add(new Check("权益页卡片：展示今日状态并按结果着色",
                selection.contains("import io.github.daqinshihuang.sesame.model.task.antMember.MemberExchangeStatusStore")
                        && selection.contains("status = exchangeStatus[opt.id]")
                        && selection.contains("MemberExchangeStatusStore.describeToday(status)")
                        && selection.contains("MemberExchangeStatusStore.STATE_SUCCESS -> scheme.primary")
                        && selection.contains("MemberExchangeStatusStore.STATE_FAILED -> scheme.error"),
                "商品卡片直接显示已兑换/失败原因/待付款"));

        out.add(new Check("权益页：点击兑换后拦截已兑换，并在 IO 线程轮询宿主写回的状态",
                selection.contains("if (MemberExchangeStatusStore.isSuccessToday(exchangeStatus[opt.id])) {")
                        && selection.contains("今日已兑换「$displayName」，无需重复兑换")
                        && selection.contains("MemberExchangeStatusStore.reload(userId ?: \"\")")
                        && selection.contains("withContext(Dispatchers.IO) {")
                        && selection.contains("exchangePulse++"),
                "结果回到卡片，读盘不占主线程；判定只看宿主写回的状态文件"));

        out.add(new Check("权益页顶部筛选：10点/20点带实时商品数，另有纯积分/积分加钱/有货/全部",
                selection.contains("\"10点\" to \"10点($ten)\"")
                        && selection.contains("\"20点\" to \"20点($twenty)\"")
                        && selection.contains("\"纯积分\" to \"纯积分\"")
                        && selection.contains("\"积分加钱\" to \"积分加钱\"")
                        && selection.contains("\"有货\" to \"有货\"")
                        && selection.contains("\"全部\" to \"全部\"")
                        && selection.contains("BenefitChips(benefitFilters, category)"),
                "筛选顺序与计数按整库实时计算"));

        out.add(new Check("权益页顶部筛选：10点/20点与有货的匹配规则",
                selection.contains("\"10点\" -> MemberGrabRules.parseHours(benefitHoursRaw(id)).contains(10)")
                        && selection.contains("\"20点\" -> MemberGrabRules.parseHours(benefitHoursRaw(id)).contains(20)")
                        && selection.contains("\"有货\" -> MemberExchangeStatusStore.looksAvailable(exchangeStatus[id])")
                        && selection.contains("\"纯积分\" -> benefitPointsOf(id) > 0"),
                "筛选口径集中在 matchesBenefitFilter，便于核对"));

        out.add(new Check("权益页实时记录面板：可展开收起且只展示最近 40 条",
                selection.contains("private const val BENEFIT_RECORD_LIMIT = 40")
                        && selection.contains("MemberExchangeStatusStore.recent(BENEFIT_RECORD_LIMIT)")
                        && selection.contains("BenefitExchangePanel(")
                        && selection.contains("onToggle = { recordPanelExpanded = !recordPanelExpanded }")
                        && selection.contains("if (expanded) \"收起\" else \"展开\"")
                        && selection.contains("MemberExchangeStatusStore.describeRecord(record)"),
                "沿用页面自身的卡片样式，不再引一套控制台外观"));

        out.add(new Check("手动兑换独立预算：不再和后台任务抢 20 次额度",
                budget.contains("public static final String CAT_EXCHANGE_MANUAL = \"exchange.manual\";")
                        && budget.contains("m.put(CAT_EXCHANGE_MANUAL, 20);")
                        && exchange.contains("MemberActionBudget.CAT_EXCHANGE_MANUAL")
                        && exchange.contains("MANUAL_ROUND.set(Boolean.TRUE)")
                        && exchange.contains("MANUAL_ROUND.remove()"),
                "后台一轮批量兑换吃掉 exchange.action 后，用户手动点击仍能发出去"));

        out.add(new Check("门控拒绝改为可读原因，不再把内部术语写进卡片",
                exchange.contains("lastBlockReason = MemberActionBudget.label(category) + \"已达今日上限\"")
                        && exchange.contains("reason.isEmpty() ? \"服务端未返回结果，稍后可重试\" : reason")
                        && !exchange.contains("本地门控拦截或空回包"),
                "预算用完 / 熔断 / 空回包分别有自己的说法"));

        out.add(new Check("混合支付无规格：可打开商品页但不算「已调起」",
                exchange.contains("boolean hasSku = !skuId.isEmpty();")
                        && exchange.contains("已打开商品页（详情未给规格），请在页面内选规格下单")
                        && exchange.indexOf("if (!hasSku) {")
                        < exchange.indexOf("mixedCheckoutOpened.put(benefitId, now)"),
                "空白商品页不再占用当日标记与 30 分钟静默，用户随时可再点"));

        out.add(new Check("兑换提示文案指向卡片状态",
                policy.contains("结果显示在商品卡片上"),
                "不再让用户以为结果只写进日志"));

        out.add(new Check("状态存储与权益页不含外部来源注释",
                !store.contains("SesameX")
                        && !store.contains("上游")
                        && !store.contains("借鉴")
                        && !selection.contains("SesameX")
                        && !selection.contains("借鉴"),
                "实现按本仓库架构自成一套，不残留来源标注"));

        return out;
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int passed = 0;
        for (Check c : checks) {
            boolean ok = c.pass;
            if (ok) passed++;
            System.out.println((ok ? "PASS " : "FAIL ") + c.name + " | " + c.detail);
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }
}
