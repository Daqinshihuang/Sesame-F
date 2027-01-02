package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员积分「10/20 点限量抢购」商品抓取审计（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberBenefitCrawlAudit <repoRoot>}
 *
 * <p>固化限时抢购抓取链路的约束：独立拉库闸门、导航全量下钻、深翻页、
 * 定向搜索、场次识别合并、场次前补拉与刷新结果反馈，防止列表退回「固定商品」。
 */
public final class MemberBenefitCrawlAudit {

    private MemberBenefitCrawlAudit() {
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
    private static final String EXCHANGE = J + "model/task/antMember/AntMemberExchange.java";
    private static final String POLICY = J + "model/task/antMember/MemberCrawlPolicy.java";
    private static final String MAP = J + "util/idMap/MemberBenefitIdMap.java";
    private static final String ANT_MEMBER = J + "model/task/antMember/AntMember.java";
    private static final String UI = J + "ui/miuix/MiuixSelectionEditActivity.kt";

    private static String read(String root, String rel) {
        try {
            return new String(Files.readAllBytes(new File(root, rel).toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    public static List<Check> run(String root) {
        List<Check> out = new ArrayList<>();
        String exchange = read(root, EXCHANGE);
        String policy = read(root, POLICY);
        String map = read(root, MAP);
        String member = read(root, ANT_MEMBER);
        String ui = read(root, UI);

        out.add(new Check("独立拉库闸门与放宽的连续失败阈值",
                exchange.contains("new MemberActionPacer(240, 350L, 250L, 12)")
                        && exchange.contains("new MemberLoopGuard(240, 12, 6, 12, 5)")
                        && exchange.contains("private static final MemberRequestGate CRAWL_GATE")
                        && exchange.contains("CRAWL_GATE.beginRound();")
                        && exchange.contains("private static String crawlRpc("),
                "一次拉库不再因连续 5 次空响应熔断，跳过后续活动/搜索补充"));

        out.add(new Check("导航全量下钻 topIds 活动位并识别限时抢购渠道",
                exchange.contains("JSONArray topIds = navi.optJSONArray(\"topIds\");")
                        && exchange.contains("queryShandieEntityList(\n                                                null, null, topIdList, 1, 50)")
                        && exchange.contains("MemberCrawlPolicy.isLimitedSaleText(naviTitle)")
                        && exchange.contains("stampActivityHours(entity, naviHours)"),
                "限时活动位不只在 deliveryIdList 与常规分类流里"));

        out.add(new Check("分类流/区间流/闪蝶翻页深度提升",
                exchange.contains("page <= MemberCrawlPolicy.crawlPages(\"flow\")")
                        && exchange.contains("int maxPages = MemberCrawlPolicy.crawlPages(\"filter\");")
                        && exchange.contains("MemberCrawlPolicy.crawlPages(\"shandie\")")
                        && policy.contains("case \"shandie\":")
                        && policy.contains("return 8;"),
                "限量商品常被推荐排序挤到前 2 页之后"));

        out.add(new Check("限时抢购定向搜索补充与场次识别",
                exchange.contains("for (String keyword : MemberCrawlPolicy.limitedSaleKeywords())")
                        && exchange.contains("\"limitedSearch:\" + keyword")
                        && exchange.contains("MemberCrawlPolicy.parseHoursFromText(name)")
                        && policy.contains("list.add(\"限量抢购\")")
                        && policy.contains("list.add(\"限时抢购\")"),
                "活动商品常只在搜索/活动频道出现，且名称里带 10点/20点场次"));

        out.add(new Check("场次合并保留已有整点且不误把价格当场次",
                map.contains("public static void mergeGrabHours(String benefitId, String detectedHours)")
                && policy.contains("Pattern.compile(\"(?<!\\\\d)([1-9]|1\\\\d|2[0-3])\\\\s*(?:点|时|[:：]\\\\s*00)\")")
                        && policy.contains("public static String mergeHours(String existing, String detected)"),
                "新识别场次与已有场次合并，满 100 减 20 之类文案不会误标 20 点"));

        out.add(new Check("10/20 点场次前自动补拉权益库",
                member.contains("refreshLimitedSaleLibraryBeforeHour(10)")
                        && member.contains("refreshLimitedSaleLibraryBeforeHour(20)")
                        && member.contains("MemberCrawlPolicy.inRefreshWindow(nowHour, hour)")
                        && member.contains("MemberTask::memberPointExchangeLimitedCrawl:"),
                "避免每天只拉一次、活动还没上架就整天错过"));

        out.add(new Check("手动刷新反馈新增数量与失败原因",
                exchange.contains("\"会员兑换📋商品列表已刷新#新增\" + added + \"件#累计\"")
                        && ui.contains("权益库已更新：新增 $added 件")
                        && ui.contains("本轮未拉到新权益（可能限流或未到活动放量时间）"),
                "不再 0 新增也提示成功，或熔断后静默空等 12 秒"));

        return out;
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int fail = 0;
        for (Check c : checks) {
            System.out.println((c.pass ? "[PASS] " : "[FAIL] ") + c.name + " — " + c.detail);
            if (!c.pass) {
                fail++;
            }
        }
        System.out.println("总计 " + checks.size() + " 项，失败 " + fail + " 项");
        if (fail > 0) {
            System.exit(1);
        }
    }
}
