package io.github.daqinshihuang.sesame.hook;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 「隐形游戏小程序弹到前台」修复复核（CI 可跑，纯静态扫描）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.hook.StealthHardeningAudit <repoRoot>}
 *
 * <p>固化四条 invariant：
 * <ol>
 *   <li>跨进程标记必须原子落盘且严格解析，读不到就等于没保护；</li>
 *   <li>拉起容器后的兜底窗口内不认类名一律隐形，过期才回落容器白名单；</li>
 *   <li>钱相关/授权页在任何模式下都豁免，绝不遮住收银台；</li>
 *   <li>隐形 hook 覆盖容器可能落地的子进程，主/子进程共用同一套判定与窗口参数。</li>
 * </ol>
 */
public final class StealthHardeningAudit {

    private StealthHardeningAudit() {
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
    private static final String WINDOW = J + "model/task/sesameSports/SesameSportsWindow.java";
    private static final String LITE = J + "hook/LiteStealthHook.java";
    private static final String PAINTER = J + "hook/StealthWindowPainter.java";
    private static final String APP = J + "hook/ApplicationHook.java";
    private static final String ALT = J + "model/task/antGame/TaskAlternative.java";
    private static final String POLICY = J + "util/StealthPolicy.java";

    private static String read(Path root, String rel) {
        try {
            return new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static int count(String text, String needle) {
        int n = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return n;
            }
            n++;
            from = at + needle.length();
        }
    }

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        Path root = new File(repoRoot).toPath();
        String window = read(root, WINDOW);
        String lite = read(root, LITE);
        String painter = read(root, PAINTER);
        String app = read(root, APP);
        String alt = read(root, ALT);
        String policy = read(root, POLICY);

        out.add(new Check("标记写入是临时文件 + 原子 rename + 回读校验",
                policy.contains("MARKER_TMP_NAME")
                        && policy.contains("StandardCopyOption.ATOMIC_MOVE")
                        && policy.contains("return readMarker(filesDir) == deadline;")
                        && !window.contains("Files.write(")
                        && !lite.contains("Files.write("),
                "子进程不会读到半截时间戳而跳过隐形"));

        out.add(new Check("标记解析逐字符校验，拒绝半截/脏字符/超长",
                policy.contains("if (c < '0' || c > '9')")
                        && policy.contains("value.length() > 19")
                        && !policy.contains("Long.parseLong(text.trim())"),
                "解析失败按「隐形已结束」处理前先挡住脏内容"));

        out.add(new Check("单轮隐形有效期上限 30 分钟",
                policy.contains("MAX_STEALTH_SPAN_MS = 30L * 60L * 1000L")
                        && policy.contains("deadline <= now + MAX_STEALTH_SPAN_MS")
                        && window.contains("lifetime = StealthPolicy.MAX_STEALTH_SPAN_MS"),
                "异常时间戳不会造成永久隐形"));

        out.add(new Check("兜底窗口常量与主进程写入",
                policy.contains("BLANKET_WINDOW_MS = 30_000L")
                        && window.contains(
                        "stealthBlanketUntilMs = Math.min(deadline, now + StealthPolicy.BLANKET_WINDOW_MS);")
                        && window.contains(
                        "StealthPolicy.shouldHide(className, effectiveStealthUntil, stealthBlanketUntilMs,"),
                "拉起容器后 30 秒内不认类名，首跳必挡"));

        out.add(new Check("兜底窗口过后回落容器白名单",
                policy.contains("if (blanketUntil >= now)")
                        && policy.contains("return isH5Container(className);")
                        && policy.contains("quinox.LauncherActivity"),
                "长时间隐形不误伤用户自己打开的页面"));

        out.add(new Check("豁免判定先于隐形判定且覆盖钱相关/授权页",
                policy.indexOf("if (isExcluded(className)) {")
                        < policy.indexOf("if (isValidMarker(markerUntil, now)) {")
                        && policy.contains("\"Cashier\"")
                        && policy.contains("\"Password\"")
                        && policy.contains("\"Fingerprint\"")
                        && policy.contains("\"FaceVerify\"")
                        && policy.contains("\"Oauth\"")
                        && policy.contains("\"Sms\"")
                        && policy.contains("io.github.daqinshihuang.sesame.ui."),
                "收银台/密码/人脸/授权/短信页永不被遮"));

        out.add(new Check("容器子进程整段标记期全量兜底",
                lite.contains("StealthPolicy.BLANKET_ALWAYS")
                        && lite.contains("StealthPolicy.readMarker(activity.getFilesDir())")
                        && lite.contains("StealthWindowPainter.applyHidden(activity, true)")
                        && !lite.contains("Long.parseLong(text)"),
                "容器换进程/换类名都不再漏判"));

        out.add(new Check("隐形 hook 按容器进程名单安装（不再固定在 :lite）",
                app.contains("private static boolean isStealthContainerProcess(String processName)")
                        && app.contains("\":nebulax\"")
                        && app.contains("\":quinox\"")
                        && app.contains("\":miniapp\"")
                        && app.contains("if (isStealthContainerProcess(lpparam.processName))")
                        && count(app, "LiteStealthHook.install(") == 1,
                "容器落在 :nebulax/:quinox/:miniapp 时同样生效"));

        out.add(new Check("beginStealth 返回 boolean 且先落盘再启动 keeper",
                window.contains("public static boolean beginStealth(long lifetimeMs)")
                        && window.contains("if (context == null || !writeStealthMarker(context, deadline))")
                        && window.indexOf("writeStealthMarker(context, deadline)")
                        < window.indexOf("startKeeper();"),
                "标记写失败直接返回 false，绝不裸奔拉起容器"));

        out.add(new Check("乐园试玩调用点检查 beginStealth 返回值",
                alt.contains("if (!SesameSportsWindow.beginStealth(LEYUAN_REAL_PLAY_HIDE_LIFETIME_MS)) {")
                        && alt.contains("放弃拉起容器"),
                "原子标记写失败时跳过 startActivity"));

        out.add(new Check("endStealth 先收容器后延后清标记",
                window.contains("scheduleClearMarker();")
                        && window.contains("StealthPolicy.END_MARKER_GRACE_MS")
                        && window.indexOf("activity.finish();")
                        < window.indexOf("scheduleClearMarker();"),
                "任务先完成时迟到的容器仍受标记保护"));

        out.add(new Check("复检补刀覆盖全部已接管窗口，不只认 lastHidden",
                count(window, "if (activity == null || !isHidden(activity)) {") == 2
                        && window.contains("if (isHidden(activity)) {"),
                "多窗口/漏判场景不再遗漏补刀"));

        out.add(new Check("keeper 与复检按标记判定有效期",
                window.contains("while (StealthPolicy.isStealthActive(markerUntil(), stealthUntilMs,")
                        && window.contains("handler.postDelayed(this, KEEP_REAPPLY_MS)")
                        && window.contains("KEEP_REAPPLY_MS = StealthPolicy.REAPPLY_INTERVAL_MS"),
                "隐形持续到标记失效，不再按本地计时提前放开"));

        out.add(new Check("主/子进程共用窗口参数与离屏能力探测",
                window.contains("StealthWindowPainter.applyHidden(activity, true)")
                        && lite.contains("StealthWindowPainter.applyHidden(activity, true)")
                        && painter.contains("applied.x < (int) (width * 0.8f)")
                        && painter.contains("decor.getLocationOnScreen(pos)")
                        && painter.contains("FALLBACK_ALPHA = 0.01f"),
                "ROM 夹取离屏坐标时降级为近透明，不再两套参数漂移"));

        out.add(new Check("主进程不再用私有容器白名单拦截试玩",
                !window.contains("private static boolean isH5Container(Activity activity)")
                        && !window.contains("if (!isH5Container(activity))"),
                "判定统一收敛到 StealthPolicy，避免两处白名单漂移"));

        return out;
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int passed = 0;
        for (Check c : checks) {
            boolean ok = c.pass;
            if (ok) {
                passed++;
            }
            System.out.println((ok ? "PASS " : "FAIL ") + c.name + " | " + c.detail);
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }
}
