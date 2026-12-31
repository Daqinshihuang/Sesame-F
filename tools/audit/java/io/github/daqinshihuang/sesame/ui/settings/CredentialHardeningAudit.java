package io.github.daqinshihuang.sesame.ui.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 自动更新接口凭证加强复核（CI 可跑）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.ui.settings.CredentialHardeningAudit <repoRoot>}
 *
 * <p>检查 12 项是否已接入。未改基线应 1/12（仅 Z4 回归项）；按补丁接入后 12/12。
 */
public final class CredentialHardeningAudit {

    private CredentialHardeningAudit() {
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
    private static final String POLICY = J + "ui/settings/CredentialPolicy.java";
    private static final String CAPTURE = J + "util/CredentialCapture.java";
    private static final String LOG = J + "util/Log.java";
    private static final String APP = J + "hook/ApplicationHook.java";

    private static String read(Path root, String rel) {
        try {
            return new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public static List<Check> run(String rootPath) {
        Path root = Path.of(rootPath);
        String policy = read(root, POLICY);
        String capture = read(root, CAPTURE);
        String log = read(root, LOG);
        String app = read(root, APP);
        List<Check> out = new ArrayList<>();

        out.add(new Check("新增 CredentialPolicy 策略类（校验/脱敏/文案）",
                !policy.isEmpty() && policy.contains("public final class CredentialPolicy"),
                "集中目标规格、域名命中、格式校验、脱敏与新鲜度判定"));

        out.add(new Check("凭证域名命中与请求头查找委托策略类",
                capture.contains("CredentialPolicy.isHostMatch(")
                        && capture.contains("CredentialPolicy.header("),
                "统一大小写不敏感匹配，避免裸 url.contains"));

        out.add(new Check("凭证采纳前做格式校验与配对校验",
                capture.contains("CredentialPolicy.isValidValue(")
                        && capture.contains("CredentialPolicy.isValidPair("),
                "拒绝脏值与半套凭证，避免覆盖已存有效凭证"));

        out.add(new Check("原生通道支持 JSONObject（修复关键漏抓）",
                capture.contains("import org.json.JSONObject;")
                        && capture.contains("raw instanceof JSONObject")
                        && capture.contains("jo.optString(\"url\"")
                        && capture.contains("collectHeaders(jo.opt(\"headers\")")
                        && capture.contains("map.get(\"headers\")"),
                "handleRequest(Page, JSONObject, long) 与嵌套 headers 字段均不再漏抓"));

        out.add(new Check("覆盖五条只读采集通道",
                capture.contains("shouldInterceptRequest")
                        && capture.contains("\"loadUrl\"")
                        && capture.contains("CRVRequestProxy")
                        && capture.contains("CRVNetworkProxy")
                        && capture.contains("H5NetworkManager"),
                "WebViewClient / loadUrl extraHeaders / 原生代理 / H5 传输层"));

        out.add(new Check("安装 loadClass 观察以补挂晚加载目标类",
                capture.contains("installDeferredClassObserver(")
                        && capture.contains("TARGET_CLASSES.contains(")
                        && capture.contains("\"loadClass\""),
                "目标类晚于模块加载时也能自动补挂，且独立于抓包开关"));

        out.add(new Check("写盘结果经 WriteResultPolicy 校验",
                capture.contains("WriteResultPolicy.isSaved(")
                        && capture.contains("TokenConfig.save()"),
                "写盘失败不再误报「已自动更新」"));

        out.add(new Check("写盘失败保留待抓取状态并留痕",
                capture.contains("CredentialPolicy.failedSaveText(")
                        && capture.contains("pendingDay.remove(target.id)")
                        && capture.contains("expiredAtMs = 0L"),
                "失败时不清 pendingDay/expiredAtMs，下个请求继续重试"));

        out.add(new Check("更新日志带通道与脱敏指纹",
                capture.contains("CredentialPolicy.updatedText(")
                        && policy.contains("public static String mask("),
                "不落完整凭证明文，便于定位来源通道与核对是否更新"));

        out.add(new Check("失效提示与恢复提示文案策略化",
                capture.contains("CredentialPolicy.expiredText(")
                        && capture.contains("CredentialPolicy.restoredText(")
                        && policy.contains("alreadyPromptedToday("),
                "失效当天只提示一次，恢复时给出明确结论"));

        out.add(new Check("记录更新时间与累计更新次数",
                capture.contains("lastUpdateMs = System.currentTimeMillis()")
                        && capture.contains("updateCount++")
                        && policy.contains("isFresh("),
                "支持新鲜度判定与运行期观测"));

        out.add(new Check("Z4 回归：抓包开关仍由 CapturePolicy 统一判定",
                log.contains("CapturePolicy.enabled(")
                        && app.contains("CapturePolicy.enabled("),
                "保持前序抓包加强不被破坏"));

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
