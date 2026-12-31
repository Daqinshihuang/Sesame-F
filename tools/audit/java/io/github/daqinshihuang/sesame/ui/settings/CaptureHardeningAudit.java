package io.github.daqinshihuang.sesame.ui.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 抓包功能加强复核（CI 可跑）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.ui.settings.CaptureHardeningAudit <repoRoot>}
 *
 * <p>检查 12 项是否已接入。未改基线应 1/12（仅 Z2 裸调回归项）；按补丁接入后 12/12。
 */
public final class CaptureHardeningAudit {

    private CaptureHardeningAudit() {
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
    private static final String POLICY = J + "ui/settings/CapturePolicy.java";
    private static final String CAPTURE = J + "hook/MiniProgramCaptureHook.java";
    private static final String LOG = J + "util/Log.java";
    private static final String APP = J + "hook/ApplicationHook.java";

    private static final Pattern BARE_WRITE = Pattern.compile(
            "(?m)^\\s*(?:[\\w.]+\\.)?FileUtil\\.write2File(?:Bytes)?\\(.*\\);\\s*$");

    private static String read(Path root, String rel) {
        try {
            return new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static int count(String s, String needle) {
        int n = 0;
        int idx = 0;
        while ((idx = s.indexOf(needle, idx)) >= 0) {
            n++;
            idx += needle.length();
        }
        return n;
    }

    private static int bareWriteCalls(Path root) {
        int total = 0;
        try (Stream<Path> stream = Files.walk(root.resolve("app/src/main/java"))) {
            List<Path> files = stream.filter(x -> x.toString().endsWith(".java"))
                    .collect(java.util.stream.Collectors.toList());
            for (Path p : files) {
                String s;
                try {
                    s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    continue;
                }
                java.util.regex.Matcher m = BARE_WRITE.matcher(s);
                while (m.find()) {
                    total++;
                }
            }
        } catch (IOException e) {
            return -1;
        }
        return total;
    }

    public static List<Check> run(String rootPath) {
        Path root = Path.of(rootPath);
        String policy = read(root, POLICY);
        String capture = read(root, CAPTURE);
        String log = read(root, LOG);
        String app = read(root, APP);
        List<Check> out = new ArrayList<>();

        out.add(new Check("新增 CapturePolicy 策略类（单一数据源）",
                !policy.isEmpty() && policy.contains("public final class CapturePolicy"),
                "策略类集中开关、URL 过滤、脱敏、限流、TTL 与 JSON 预算"));

        out.add(new Check("Log.capture 采用 CapturePolicy.enabled 统一开关",
                log.contains("CapturePolicy.enabled("),
                "避免与 ApplicationHook.miniDebugEnabled 各自手写判定"));

        out.add(new Check("ApplicationHook.miniDebugEnabled 采用 CapturePolicy.enabled",
                app.contains("CapturePolicy.enabled("),
                "抓包开关与日志落盘开关完全一致"));

        out.add(new Check("MiniProgramCaptureHook URL 过滤委托 CapturePolicy",
                capture.contains("CapturePolicy.isHttpUrl(")
                        && capture.contains("CapturePolicy.isWsUrl(")
                        && capture.contains("CapturePolicy.isAnyUrl("),
                "isGameHttpUrl/isGameWsUrl/isGameAnyUrl 均收敛"));

        out.add(new Check("Java 侧不再重复维护黑名单与静态后缀",
                !capture.contains("private static final String[] HOST_BLACKLIST")
                        && !capture.contains("private static final String[] STATIC_SUFFIX")
                        && policy.contains("String[] BLACKLIST_HOSTS")
                        && policy.contains("String[] STATIC_SUFFIXES"),
                "黑名单/静态后缀仅存于 CapturePolicy"));

        out.add(new Check("JS 抓包脚本由 CapturePolicy 动态生成且覆盖 sendBeacon",
                capture.contains("JS_NET_HOOK = CapturePolicy.jsNetHook();")
                        && policy.contains("navigator.sendBeacon"),
                "消除 Java/JS 两套手工同步清单，补 sendBeacon 采集"));

        out.add(new Check("敏感凭证头脱敏后再写入抓包记录",
                count(capture, "CapturePolicy.maskSensitiveHeader(") >= 2,
                "OkHttp 与支付宝原生 H5 两个请求头提取点均脱敏"));

        out.add(new Check("抓包记录速率与总量限流 + 统一裁剪",
                capture.contains("new CapturePolicy.RateLimiter(")
                        && capture.contains("RECORD_LIMITER.tryAcquire(")
                        && capture.contains("CapturePolicy.clipRecord("),
                "防止高频请求刷爆调试日志"));

        out.add(new Check("请求/响应配对队列带 TTL 过期清理",
                count(capture, "CapturePolicy.isPendingExpired(") >= 2,
                "enqueuePending 与 pollPending 均清理超时残留"));

        out.add(new Check("深层 JSON 解析带深度与节点预算",
                capture.contains("CapturePolicy.canParseJson("),
                "deepParseJson 不再无界递归"));

        out.add(new Check("安装失败日志去重并输出汇总",
                !capture.contains("Log.debug(\"增强抓包hook安装失败[")
                        && capture.contains("CapturePolicy.installFailureText(")
                        && capture.contains("CapturePolicy.installSummaryText("),
                "修复原来同一行重复打印，增加成功/失败通道汇总"));

        out.add(new Check("Z2 回归：全仓无丢弃返回值的裸调 write2File",
                bareWriteCalls(root) == 0,
                "保留前序全仓写盘返回值覆盖"));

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
