package io.github.daqinshihuang.sesame.model.normal.answerAI;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 「AI答」请求治理接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.normal.answerAI.AnswerAIRequestAudit <repoRoot>}
 *
 * <p>检查每日预算、通道熔断、结果分级回报、日志脱敏与埋点是否已接入。
 * 未接入基线应 0/8；按本轮接入后 8/8。
 */
public final class AnswerAIRequestAudit {

    private AnswerAIRequestAudit() {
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

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/normal/answerAI/";
    private static final String BUDGET = J + "AnswerAIBudget.java";
    private static final String ROUTER = J + "AnswerAIProviderRouter.java";
    private static final String METRICS = J + "AnswerAIMetrics.java";
    private static final String ANSWER = J + "AnswerAI.java";
    private static final String INTERFACE = J + "AnswerAIInterface.java";
    private static final String CUSTOM = J + "CustomAI.java";
    private static final String TONGYI = J + "TongyiAI.java";
    private static final String GEMINI = J + "GeminiAI.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String router = read(repoRoot, ROUTER);
        String metrics = read(repoRoot, METRICS);
        String answer = read(repoRoot, ANSWER);
        String iface = read(repoRoot, INTERFACE);
        String custom = read(repoRoot, CUSTOM);
        String tongyi = read(repoRoot, TONGYI);
        String gemini = read(repoRoot, GEMINI);

        out.add(new Check("每日预算类存在且覆盖 AI/百度/命令五类额度",
                budget.contains("CAT_AI_CUSTOM") && budget.contains("CAT_AI_TONGYI")
                        && budget.contains("CAT_AI_GEMINI") && budget.contains("CAT_BAIDU")
                        && budget.contains("CAT_COMMAND")
                        && budget.contains("public synchronized boolean tryConsume("),
                "AI/百度/命令无按业务日的调用上限与最小间隔，重试/多任务会把额度放大"));

        out.add(new Check("预算按全局作用域落盘 answer_ai_budget.json",
                answer.contains("new File(FileUtil.MAIN_DIRECTORY_FILE, \"answer_ai_budget.json\")")
                        && answer.contains("AnswerAIBudget.Store")
                        && answer.contains("private static AnswerAIBudget budget()"),
                "预算只存在内存或未落盘，进程重启后额度从零重来"));

        out.add(new Check("AI 与百度请求前扣减预算并补足最小间隔",
                count(answer, "budget().tryConsume(") >= 2
                        && count(answer, "budget().delayBefore(") >= 2
                        && count(answer, "budget().markRequest(") >= 2,
                "答题通道请求前未扣配额/未等待，连续失败会无节制打上游"));

        out.add(new Check("命令解释通道单独扣减每日预算",
                answer.contains("budget().tryConsume(AnswerAIBudget.CAT_COMMAND")
                        && answer.contains("CAT_COMMAND"),
                "自然语言命令解释未限额，反复试错会放大 token 消耗"));

        out.add(new Check("通道路由统一由 AnswerAIProviderRouter.plan 生成",
                router.contains("public static List<Channel> plan(")
                        && answer.contains("AnswerAIProviderRouter.plan(libraryHit, cacheHit, aiUsable, true)")
                        && answer.contains("AnswerAIProviderRouter.Channel channel"),
                "getAnswer 仍为固定 if-else 顺序，题库/缓存/AI/百度无法按条件编排"));

        out.add(new Check("AI 通道失败按 provider 熔断，冷却后半开试探",
                router.contains("public synchronized boolean allows(String provider, long nowMillis)")
                        && router.contains("public synchronized void record(String provider")
                        && answer.contains("router.allows(provider, now)")
                        && count(answer, "router.record(provider,") >= 3
                        && answer.contains("router.resetAll()"),
                "AI 令牌错/持续超时后每题仍等满 180s 再降级，没有熔断与半开恢复"));

        out.add(new Check("提供商回报 lastOutcome 并按 ResultPolicy 分类重试/脱敏",
                iface.contains("default AnswerAIResultPolicy.Outcome lastOutcome()")
                        && custom.contains("AnswerAIResultPolicy.isRetryable(outcome)")
                        && custom.contains("AnswerAIResultPolicy.retryDelayMs(attempt, outcome)")
                        && custom.contains("AnswerAIResultPolicy.safeLog(")
                        && tongyi.contains("lastOutcome = AnswerAIResultPolicy.classifyHttp(")
                        && gemini.contains("lastOutcome = AnswerAIResultPolicy.classifyHttp("),
                "三家提供商结果分级各自为政，401/429/5xx 重试策略与日志脱敏不一致"));

        out.add(new Check("通道埋点记录成功/失败/跳过与耗时并输出汇总",
                metrics.contains("public synchronized String summary()")
                        && answer.contains("metrics.record(\"ai\"")
                        && answer.contains("metrics.skip(\"ai\", \"circuit\")")
                        && answer.contains("metrics.skip(\"ai\", \"budget\")")
                        && answer.contains("metrics.skip(\"baidu\", \"budget\")")
                        && answer.contains("metrics.skip(\"command\", \"budget\")")
                        && answer.contains("Log.record(metrics.summary())"),
                "缺统一埋点，无法确认降级/熔断/限额是否真的生效"));

        out.add(new Check("熔断与预算跳过不写缓存、不误记成功",
                answer.contains("if (!answerStr.isEmpty()) {\n                answerCache.put(question, answerList, answerStr, now);")
                        && answer.contains("return \"\";"),
                "预算或熔断跳过仍写入缓存会固化错误答案"));

        return out;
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

    private static int count(String text, String needle) {
        if (text == null || needle == null || needle.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (true) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) {
                return count;
            }
            count++;
            from = idx + needle.length();
        }
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int passed = 0;
        for (Check c : checks) {
            if (c.pass) passed++;
            System.out.println((c.pass ? "PASS " : "FAIL ") + c.name + (c.pass ? "" : " :: " + c.detail));
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
    }
}
