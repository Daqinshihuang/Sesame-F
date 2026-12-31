package io.github.daqinshihuang.sesame.model.base;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 遗留直连请求审计：把全盘扫描发现的最后两条无闸门路径（金豆 RPC 封装、动物运动会 MTOP 直连）
 * 纳入统一治理后，固定检查项防止回退。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.base.ResidualRequestAudit <repoRoot>}
 *
 * <p>覆盖：
 * <ul>
 *   <li>{@code GoldenBeanRpcCall}：14 个 {@code com.alipay.goldenbean.*} / 金豆乐园接口统一走
 *       {@code GoldenBeansRequestGate}（每日预算 {@code gb.*}、500ms+300ms 节拍、同 key 上限、连续失败 3 次熔断）；</li>
 *   <li>{@code GoldenBean} / {@code SesameAlchemy}：每轮 {@code beginRound}，固定休眠改统一 pause；</li>
 *   <li>{@code AnimalSportsRpc}：动物猜 7 个 mtop 接口统一走 {@code AnimalGuessRequestGate}；</li>
 *   <li>{@code AnimalGuessBudget}：按 uid + 业务日落盘 {@code animalguess_daily_budget.json}；</li>
 *   <li>{@code AntAnimalGuess}：每轮重置、固定等待清零、熔断后退出领奖循环。</li>
 * </ul>
 * 检查 9 项，未接入时应 0/9。
 */
public final class ResidualRequestAudit {

    private ResidualRequestAudit() {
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

    private static final String H = "app/src/main/java/io/github/daqinshihuang/sesame/hook/";
    private static final String AO = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antOrchard/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String AGU = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antAnimalGuess/";
    private static final String GB = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/goldenbeans/";

    private static final String GB_RPC = AO + "GoldenBeanRpcCall.java";
    private static final String GB_MAIN = AO + "GoldenBean.java";
    private static final String ALCHEMY = AM + "SesameAlchemy.java";
    private static final String AGR_RPC = H + "AnimalSportsRpc.java";
    private static final String AGR_GATE = AGU + "AnimalGuessRequestGate.java";
    private static final String AGR_BUDGET = AGU + "AnimalGuessBudget.java";
    private static final String AGR_MAIN = AGU + "AntAnimalGuess.java";
    private static final String GB_GATE = GB + "GoldenBeansRequestGate.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String gbRpc = read(repoRoot, GB_RPC);
        String gbMain = read(repoRoot, GB_MAIN);
        String alchemy = read(repoRoot, ALCHEMY);
        String agrRpc = read(repoRoot, AGR_RPC);
        String agrGate = read(repoRoot, AGR_GATE);
        String agrBudget = read(repoRoot, AGR_BUDGET);
        String agrMain = read(repoRoot, AGR_MAIN);

        out.add(new Check("金豆 RPC 封装统一入口：先门控、异常/空响应登记、节拍等待",
                gbRpc.contains("private static String call(String api, String body, String key, String category)")
                        && gbRpc.contains("GoldenBeansRequestGate.allow(key, category)")
                        && gbRpc.contains("GoldenBeansRequestGate.recordFailure()")
                        && gbRpc.contains("GoldenBeansRequestGate.record(resp)")
                        && gbRpc.contains("GoldenBeansRequestGate.sleep()"),
                "GoldenBeanRpcCall 未统一走金豆闸门，14 个接口可绕过预算与熔断"));

        out.add(new Check("金豆 RPC 全部改走 call，仅 call 内保留一处 requestString",
                count(gbRpc, "return call(") >= 14
                        && count(gbRpc, "ApplicationHook.requestString(") == 1
                        && count(gbRpc, "return ApplicationHook.requestString(") == 0,
                "仍有方法直接 requestString，绕过每日预算与节拍"));

        out.add(new Check("金豆主流程每轮开启轮次，固定休眠清零",
                gbMain.contains("GoldenBeansRequestGate.beginRound()")
                        && !gbMain.contains("TimeUtil.sleep(")
                        && gbMain.contains("GoldenBeansRequestGate.pause("),
                "GoldenBean 未重置轮次或仍有固定休眠，长挂机会按旧节奏空打"));

        out.add(new Check("炼金入口同步开启金豆轮次（仅跑炼金时不累计误熔断）",
                alchemy.contains("GoldenBeansRequestGate.beginRound()")
                        && count(alchemy, "GoldenBeansRequestGate.beginRound()") >= 2,
                "炼金单独运行未开启金豆轮次，单轮请求数会跨轮累计后误熔断"));

        out.add(new Check("动物猜 MTOP 直连统一门控：请求前 allow、异常与空响应登记、节拍等待",
                agrRpc.contains("AnimalGuessRequestGate.allow(\"animalguess|\" + api)")
                        && agrRpc.contains("AnimalGuessRequestGate.record(resp)")
                        && agrRpc.contains("AnimalGuessRequestGate.recordFailure()")
                        && agrRpc.contains("AnimalGuessRequestGate.sleep()"),
                "AnimalSportsRpc 直连 mtop，活动结束后仍会按固定节奏空打"));

        out.add(new Check("动物猜闸门参数明确：单轮 40 次、800ms + 200ms 抖动、连续失败 3 次、同 key 6 次",
                agrGate.contains("MAX_ROUND_REQUESTS = 40")
                        && agrGate.contains("MIN_INTERVAL_MS = 800L")
                        && agrGate.contains("JITTER_MS = 200L")
                        && agrGate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && agrGate.contains("MAX_ATTEMPTS_PER_KEY = 6")
                        && agrGate.contains("GATE.consumeBudget(MemberActionBudget.CAT_SPORTS_OTHER)"),
                "闸门参数缺失或未接入每日预算"));

        out.add(new Check("动物猜每日预算按 uid + 业务日落盘独立文件",
                agrBudget.contains("animalguess_daily_budget.json")
                        && agrBudget.contains("MemberActionBudget.Store")
                        && agrBudget.contains("tryConsume(category")
                        && agrBudget.contains("roll(System.currentTimeMillis())"),
                "每日预算未落盘，重启或切号后计数丢失"));

        out.add(new Check("动物猜每轮重置、固定等待清零、熔断后退出领奖",
                agrMain.contains("AnimalGuessRequestGate.beginRound()")
                        && !agrMain.contains("TimeUtil.sleep(")
                        && agrMain.contains("AnimalGuessRequestGate.pause(400)")
                        && agrMain.contains("AnimalGuessRequestGate.isStopped()")
                        && agrMain.contains("break;"),
                "AntAnimalGuess 未接轮次/节拍，熔断后仍继续领奖循环"));

        out.add(new Check("金豆闸门提供 allow/record/sleep/pause 供封装复用",
                read(repoRoot, GB_GATE).contains("public static boolean allow(String key, String category)")
                        && read(repoRoot, GB_GATE).contains("public static void pause(int interval)"),
                "金豆闸门接口不完整，GoldenBeanRpcCall 无法复用统一治理"));

        return out;
    }

    /** 命令行入口：{@code java ...ResidualRequestAudit <repoRoot>}，有失败时退出码 1。 */
    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int passed = 0;
        for (Check c : checks) {
            System.out.println((c.pass ? "[PASS] " : "[FAIL] ") + c.name
                    + (c.pass ? "" : "  -> " + c.detail));
            if (c.pass) {
                passed++;
            }
        }
        System.out.println(passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }

    private static int count(String text, String token) {        int n = 0;
        int i = 0;
        while ((i = text.indexOf(token, i)) >= 0) {
            n++;
            i += token.length();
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
}
