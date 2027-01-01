package io.github.daqinshihuang.sesame.ui.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * c37d812c 全方位深度审计修复复核（CI 可跑）。
 * 在仓库根运行：{@code java io.github.daqinshihuang.sesame.ui.settings.DeepHardeningAudit <repoRoot>}
 *
 * <p>固化上游同步与新增功能中暴露的脱敏回归、长休眠阻塞、返回值吞掉、状态竞态、
 * 生命周期遗漏、裸写盘与并发集合等问题，防止后续再次回归。
 */
public final class DeepHardeningAudit {

    private DeepHardeningAudit() {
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
    private static final String MINI_HOOK = J + "hook/MiniProgramHook.java";
    private static final String GAME_EVENT = J + "util/GameEventReporter.java";
    private static final String GAME_VENDOR = J + "util/GameVendorReporter.java";
    private static final String GAME_TASK = J + "model/task/antGame/GameTask.java";
    private static final String JANK = J + "util/JankTrace.java";
    private static final String NOTICE = J + "util/NotificationUtil.java";
    private static final String PROP = J + "model/task/antForest/AntForestProp.java";
    private static final String LOG_VIEWER = J + "ui/miuix/MiuixLogViewerActivity.kt";
    private static final String LOG_THEME = J + "ui/theme/layouts/LogScreen.kt";
    private static final String SELECTION = J + "ui/miuix/MiuixSelectionEditActivity.kt";
    private static final String TABLE = J + "model/task/antGame/MiniGameTaskTable.java";
    private static final String ORCHARD = J + "model/task/antOrchard/AntOrchard.java";

    /** 任意形式的 write2File 调用（含全限定名与多行续行） */
    private static final Pattern WRITE_CALL = Pattern.compile("\\bwrite2File\\s*\\(");
    /** 已被返回值消费的包裹上下文 */
    private static final Pattern CONSUMED = Pattern.compile(
            "(?i)(?:isSaved\\s*\\(|\\bif\\s*\\(|\\breturn\\b|\\bthrow\\b|\\bnew\\b|="
                    + "|&&|\\|\\||WriteResultPolicy|public\\s+static\\s+boolean\\s+write2File)");

    private static String read(Path root, String rel) {
        try {
            return new String(Files.readAllBytes(root.resolve(rel)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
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
                String[] lines = s.split("\n");
                for (int i = 0; i < lines.length; i++) {
                    Matcher m = WRITE_CALL.matcher(lines[i]);
                    if (!m.find()) {
                        continue;
                    }
                    String before = lines[i].substring(0, m.start());
                    String trimmed = before.trim();
                    // 注释行与方法签名不算调用
                    if (trimmed.startsWith("*") || trimmed.startsWith("//")
                            || trimmed.startsWith("public static boolean")) {
                        continue;
                    }
                    // 调用落在续行，或行首只有包名/类名前缀：并入前两行判断是否处于 if/isSaved/赋值表达式中
                    if (before.trim().isEmpty() || trimmed.matches("[\\w.]+")) {
                        before = lines[Math.max(0, i - 2)] + "\n"
                                + (i > 1 ? lines[i - 1] + "\n" : "") + before;
                    }
                    if (!CONSUMED.matcher(before).find()) {
                        total++;
                    }
                }
            }
        } catch (IOException e) {
            return -1;
        }
        return total;
    }

    public static List<Check> run(String rootPath) {
        Path root = Path.of(rootPath);
        List<Check> out = new ArrayList<>();
        String miniHook = read(root, MINI_HOOK);
        String gameEvent = read(root, GAME_EVENT);
        String gameVendor = read(root, GAME_VENDOR);
        String gameTask = read(root, GAME_TASK);
        String jank = read(root, JANK);
        String notice = read(root, NOTICE);
        String prop = read(root, PROP);
        String logViewer = read(root, LOG_VIEWER);
        String logTheme = read(root, LOG_THEME);
        String selection = read(root, SELECTION);
        String table = read(root, TABLE);
        String orchard = read(root, ORCHARD);

        out.add(new Check("小程序参数 byte[] 不把二进制内容 Base64 写入日志",
                miniHook.contains("return \"<byte[\" + ((byte[]) obj).length + \"]>\";")
                        && !miniHook.contains("Base64.encodeToString"),
                "恢复长度摘要，避免授权凭证/签名随抓包日志泄露"));

        out.add(new Check("自定义游戏事件如实返回主上报结果",
                gameEvent.contains("boolean ok = reportGameEvent(")
                        && gameEvent.contains("reportGameBootFlow(appId, eventId);")
                        && gameEvent.contains("return ok;"),
                "vigame 等无 HTTP 回传渠道的厂商不再把 RPC 失败计为成功"));

        out.add(new Check("vigame 与 haligame 注释归位",
                gameVendor.contains("private static boolean reportVigame(")
                        && gameVendor.indexOf("/** haligame：") > gameVendor.indexOf("private static boolean reportVigame("),
                "方法文档注释与实现一一对应"));

        out.add(new Check("游戏落账轮询可中断可熔断",
                gameTask.contains("private static boolean waitForVerify(")
                        && gameTask.contains("RunGeneration.isStale()")
                        && !gameTask.contains("int polls = ci == 1 ? 10 : 4;\n                    try {"),
                "1 秒步进检查代际失效，不再固定空等 50 秒"));

        out.add(new Check("JankTrace 目标态与安装态解耦且支持补拿 Application",
                jank.contains("boolean stateChanged = want != enabled;")
                        && jank.contains("boolean appChanged = app != null && app != application;")
                        && jank.contains("private static Application registeredApp;"),
                "start 失败可重试、晚拿到 Application 时补注册生命周期回调"));

        out.add(new Check("JankTrace 关闭时重置节流时间戳",
                jank.contains("lastReportAtNs = 0L;")
                        && jank.contains("if (!enabled) {\n            return;\n        }"),
                "关闭再开启不会漏报首条卡顿，关闭期间零开销"));

        out.add(new Check("前台服务类型读取宿主清单声明值（不盲猜、不碰隐藏字段）",
                notice.contains("declared = info.getForegroundServiceType();")
                        && notice.contains("getServiceInfo(")
                        && !notice.contains("info.foregroundServiceType;"),
                "本工程 android.jar 只有公开 getter，字段访问编译不过；getter 语义等价且已被 SDK_INT/try-catch 兜住"));

        out.add(new Check("保护罩自动续用日志按账号去重",
                prop.contains("forest::shieldAutoUseLogged::")
                        && prop.contains("UserIdMap.getCurrentUid()"),
                "多账号切换时每个账号当天各留一条运行痕迹"));

        out.add(new Check("两套日志页仅用户手动离开底部才暂停跟随",
                logViewer.contains("listState.isScrollInProgress && !atBottom")
                        && logViewer.contains("userLeftBottom = false\n        listState.scrollToItem(0)")
                        && logTheme.contains("listState.isScrollInProgress && !atBottom")
                        && logTheme.contains("userLeftBottom = false\n        listState.scrollToItem(0)"),
                "程序 scrollToItem(0) 不再被误判为翻历史，切分类复位"));

        out.add(new Check("搜索添加权益用 firstOrNull 兜底",
                selection.contains("options.firstOrNull { it.id == resolvedId }")
                        && !selection.contains("options.first { it.id == resolvedId }"),
                "候选列表异步刷新时不再抛 NoSuchElementException"));

        out.add(new Check("旧版小游戏表先备份再重建且校验写盘结果",
                table.contains("String oldRaw = FileUtil.readFromFile(file);")
                        && table.contains("if (FileUtil.write2File(oldRaw, bak)) {")
                        && table.indexOf("if (FileUtil.write2File(oldRaw, bak)) {")
                        < table.indexOf("writeDefaultTable(file, defaultGames);",
                        Math.max(0, table.indexOf("String oldRaw = FileUtil.readFromFile(file);")))
                        && table.contains("暂不重建以免丢失用户数据"),
                "备份成功才重建，失败保留旧表（静态初始化块内不能用 return 中止）"));

        out.add(new Check("农场静态共享集合线程安全化",
                orchard.contains("Collections.synchronizedList(new ArrayList<>())")
                        && orchard.contains("Collections.synchronizedMap(new LinkedHashMap<String, String>())"),
                "enableSceneList 与 pendingVerifyTasks 防并发结构损坏"));

        out.add(new Check("全仓无丢弃返回值的裸调 write2File（含多行调用）",
                bareWriteCalls(root) == 0,
                "补齐旧审计正则对多行裸调的漏检"));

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
