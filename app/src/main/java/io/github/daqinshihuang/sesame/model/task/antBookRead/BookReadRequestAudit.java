package io.github.daqinshihuang.sesame.model.task.antBookRead;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 读书听书（{@code antBookRead/}）请求治理接入复核（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antBookRead.BookReadRequestAudit <repoRoot>}
 *
 * <p>检查 12 项：10 类读书听书每日预算、独立预算文件与共享预算接口、请求闸门参数、
 * 门控与结果分级语义（上限/幂等归 ALREADY_DONE 不熔断整轮 + ServerGuard 回放豁免）、
 * 暂停语义、RPC 统一入口（19 处改写仅存 1 处 requestString）、接口→分类映射、
 * 主轮重置与步骤熔断退出、步骤入口与循环守卫、固定休眠清零（3 处 pause）、
 * 拒绝返回空对象的空安全兼容、测试资产与分类数 241 同步。
 * 未改基线应 0/12。
 */
public final class BookReadRequestAudit {

    private BookReadRequestAudit() {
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

    private static final String B = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antBookRead/";
    private static final String AM = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String T = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String TB = "app/src/test/java/io/github/daqinshihuang/sesame/model/task/antBookRead/";
    private static final String BUDGET = AM + "MemberActionBudget.java";
    private static final String BOOK_BUDGET = B + "BookReadBudget.java";
    private static final String GATE = B + "BookReadRequestGate.java";
    private static final String RPC = B + "AntBookReadRpcCall.java";
    private static final String MAIN = B + "AntBookRead.java";
    private static final String BUDGET_TEST = T + "MemberActionBudgetTest.java";
    private static final String AUDIT_TEST = TB + "BookReadRequestAuditTest.java";
    private static final String GATE_TEST = TB + "BookReadGateTest.java";

    private static final String[] NEW_CATS = {
            "CAT_BOOK_HOME", "CAT_BOOK_READ", "CAT_BOOK_ENERGY", "CAT_BOOK_TASK",
            "CAT_BOOK_BOX", "CAT_BOOK_LISTEN", "CAT_BOOK_ALBUM", "CAT_BOOK_ADS",
            "CAT_BOOK_CATALOG", "CAT_BOOK_OTHER"};

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String bookBudget = read(repoRoot, BOOK_BUDGET);
        String gate = read(repoRoot, GATE);
        String rpc = read(repoRoot, RPC);
        String rpcCode = stripComments(rpc);
        String main = read(repoRoot, MAIN);
        String mainCode = stripComments(main);
        String budgetTest = read(repoRoot, BUDGET_TEST);

        boolean allCats = true;
        for (String c : NEW_CATS) {
            if (!budget.contains("String " + c + " = ")
                    || !budget.contains("m.put(" + c + ",")
                    || !budget.contains("if (" + c + ".equals(cat))")) {
                allCats = false;
                break;
            }
        }
        out.add(new Check("每日预算新增 10 类读书听书分类并配上限与中文标签",
                allCats && budget.contains("CAT_BOOK_HOME = \"book.home\"")
                        && budget.contains("CAT_BOOK_READ = \"book.read\"")
                        && budget.contains("CAT_BOOK_TASK = \"book.task\"")
                        && budget.contains("CAT_BOOK_BOX = \"book.box\""),
                "MemberActionBudget 未覆盖读书听书主页/阅读/能量/任务/宝箱/听书/专辑/广告/目录/其它分类的限额与标签"));

        out.add(new Check("读书听书每日预算按 uid + 业务日落盘到独立文件，并接入共享预算接口",
                bookBudget.contains("book_daily_budget.json")
                        && bookBudget.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && bookBudget.contains("new MemberActionBudget(")
                        && bookBudget.contains("public static boolean consume(String category)")
                        && bookBudget.contains("book::budget::")
                        && bookBudget.contains("MemberClock.dayScoped(")
                        && bookBudget.contains("读书听书⏭️今日请求已达上限[")
                        && gate.contains("BookReadBudget::consume")
                        && bookBudget.contains("public static void roll()"),
                "读书听书预算未按 uid 落盘、未复用 MemberActionBudget 或闸门未注入 consume"));

        out.add(new Check("统一请求闸门参数明确：单轮 360 次、500ms + 250ms 抖动、连续失败 3 次、同 key 按分类限次",
                gate.contains("MAX_ROUND_REQUESTS = 360")
                        && gate.contains("MIN_INTERVAL_MS = 500L")
                        && gate.contains("JITTER_MS = 250L")
                        && gate.contains("MAX_CONSECUTIVE_FAILURES = 3")
                        && gate.contains("DEFAULT_MAX_ATTEMPTS_PER_KEY = 6")
                        && gate.contains("new MemberActionPacer(MAX_ROUND_REQUESTS, MIN_INTERVAL_MS, JITTER_MS, MAX_CONSECUTIVE_FAILURES)")
                        && gate.contains("new MemberLoopGuard(MAX_ROUND_REQUESTS, 20, DEFAULT_MAX_ATTEMPTS_PER_KEY,")
                        && gate.contains("static int maxAttemptsFor(String category)")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_READ.equals(category)) {\n            return 120;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_LISTEN.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_TASK.equals(category)) {\n            return 80;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_ENERGY.equals(category)) {\n            return 60;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_HOME.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_ALBUM.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_CATALOG.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_ADS.equals(category)) {\n            return 40;")
                        && gate.contains("if (MemberActionBudget.CAT_BOOK_BOX.equals(category)) {\n            return 20;"),
                "闸门节拍/预算/尝试上限参数缺失、未按分类给同 key 上限（任务循环/阅读 17 轮会被误熔断）"));

        out.add(new Check("门控语义：熔断→同 key 尝试→分类预算；结果分级保留读书听书业务口径并豁免 ServerGuard 回放",
                gate.contains("return !GATE.isStopped()\n                && GATE.tryRequest(key, maxAttemptsFor(category))\n                && GATE.consumeBudget(category);")
                        && gate.contains("if (jo.optBoolean(\"serverGuardReplay\", false)) {\n            return MemberResultPolicy.Outcome.ALREADY_DONE;\n        }")
                        && gate.contains("if (isSuccessLike(jo, code, desc)) {\n            return MemberResultPolicy.Outcome.SUCCESS;\n        }")
                        && gate.contains("return MemberResultPolicy.Outcome.RISK_CONTROL;")
                        && gate.contains("return MemberResultPolicy.Outcome.UNSUPPORTED;")
                        && gate.contains("return MemberResultPolicy.Outcome.TERMINAL;")
                        && gate.contains("return MemberResultPolicy.Outcome.SERVER_BUSY;")
                        && gate.contains("|| desc.contains(\"已领取\") || desc.contains(\"已领过\")")
                        && gate.contains("return MemberResultPolicy.Outcome.ALREADY_DONE;")
                        && gate.contains("return MemberResultPolicy.Outcome.RETRYABLE;")
                        && gate.contains("if (raw == null) {\n            return MemberResultPolicy.Outcome.UNKNOWN;\n        }")
                        && gate.contains("if (raw.trim().isEmpty()) {\n            return MemberResultPolicy.Outcome.RETRYABLE;\n        }")
                        && gate.contains("public static void beginRound() {\n        GATE.beginRound();\n        BookReadBudget.roll();\n    }"),
                "allow 顺序不对；或结果分级缺少风控/不支持/终态/繁忙/上限幂等/可重试映射，或未豁免回放"));

        out.add(new Check("暂停语义：先走统一节拍，再补足阅读/任务 1500ms 停留；熔断后不再等待",
                gate.contains("public static void pause(long interval) {\n        if (GATE.isStopped()) {\n            return;\n        }")
                        && gate.contains("long start = System.currentTimeMillis();\n        GATE.sleep();")
                        && gate.contains("long min = Math.max(interval, MIN_INTERVAL_MS);")
                        && gate.contains("TimeUtil.sleep(min - spent);")
                        && gate.contains("public static String stopDetail()"),
                "pause 未走统一节拍、未尊重 1500ms 停留，或熔断后仍空等"));

        out.add(new Check("RPC 统一入口：先门控再发请求，异常与结果都登记并节拍等待，拒绝返回空对象；仅存一处 requestString",
                rpcCode.contains("if (!BookReadRequestGate.allow(requestKey(api, data), category)) {\n            return \"{}\";\n        }")
                        && rpcCode.contains("resp = ApplicationHook.requestString(api, data);")
                        && rpcCode.contains("BookReadRequestGate.recordFailure();")
                        && rpcCode.contains("BookReadRequestGate.record(resp);")
                        && rpcCode.contains("BookReadRequestGate.sleep();")
                        && count(rpcCode, "ApplicationHook.requestString(") == 1
                        && rpcCode.contains("public static String call(String api, String data)"),
                "call() 未门控 / 异常未登记 / 结果未分级 / 未节拍等待，或仍有 requestString 绕过 call"));

        out.add(new Check("方法→分类映射完整：任务中心/阅读/能量/任务/宝箱/听书/专辑/广告 19 个接口归 10 类 + categoryOf 与 requestKey",
                rpc.contains("antbookread.biz.mgw.queryreaderforestenergyinfo")
                        && rpc.contains("antbookread.biz.mgw.queryreadercontent")
                        && rpc.contains("antbookread.biz.mgw.syncuserreadinfo")
                        && rpc.contains("antbookread.biz.mgw.querybookcatalogueinfo")
                        && rpc.contains("antbookread.biz.mgw.queryhomepage")
                        && rpc.contains("antbookpromo.taskcenter.querytaskcenterpage")
                        && rpc.contains("antbookpromo.minitaskcenter.")
                        && rpc.contains("antbookpromo.taskcenter.taskfinish")
                        && rpc.contains("antbookpromo.taskcenter.collecttaskprize")
                        && rpc.contains("antbookpromo.taskcenter.querytreasurebox")
                        && rpc.contains("antbookpromo.taskcenter.opentreasurebox")
                        && rpc.contains("antbooks.biz.mgw.queryalbumdetailpage")
                        && rpc.contains("antbooks.biz.mgw.querysoundurl")
                        && rpc.contains("antbooks.biz.mgw.queryeveningforestmainpage")
                        && rpc.contains("antbooks.biz.mgw.queryplaypage")
                        && rpc.contains("antbooks.biz.mgw.syncuserplaydata")
                        && rpc.contains("adtask.biz.mobilegw.service.")
                        && rpc.contains("static String categoryOf(String api, String data)")
                        && rpc.contains("static String requestKey(String api, String data)")
                        && rpc.contains("private static String detailOf(String data)")
                        && rpc.contains("\"bookId\", \"chapterId\", \"taskId\", \"taskType\", \"albumId\", \"soundId\", \"bizId\""),
                "分类映射缺接口族，或缺少 categoryOf / requestKey / detailOf 统一入口"));

        out.add(new Check("主轮重置与步骤熔断退出：run 开头 beginRound，任务中心/任务列表/宝箱阶段按 checkStopped 收敛",
                main.contains("BookReadRequestGate.beginRound();")
                        && main.contains("private static boolean checkStopped(String stage) {")
                        && mainCode.contains("if (!BookReadRequestGate.isStopped()) {\n            return false;\n        }")
                        && mainCode.contains("if (!checkStopped(\"任务中心\")) {\n                    queryTask();")
                        && mainCode.contains("if (!checkStopped(\"任务列表\")) {\n                    queryTreasureBox();")
                        && mainCode.contains("Log.record(\"读书听书⏹️[\" + stage + \"]请求已熔断提前结束：\" + BookReadRequestGate.stopDetail());")
                        && count(mainCode, "checkStopped(") >= 3,
                "主流程未每轮重置闸门，或任务中心/任务列表/宝箱步骤未在熔断后收敛"));

        String mainFlat = mainCode.replaceAll("\\s+", "");
        out.add(new Check("循环守卫覆盖：阅读 17 轮/任务三层循环/广告任务 5 轮/宝箱开启均在熔断后退出，递归不再续查",
                count(mainCode, "BookReadRequestGate.isStopped()") >= 13
                        && mainFlat.contains("for(inti=0;i<17;i++){if(BookReadRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(inti=0;i<userTaskGroupList.length();i++){if(BookReadRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(intj=0;j<userTaskList.length();j++){if(BookReadRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(intk=0;k<multiSubTaskList.length();k++){if(BookReadRequestGate.isStopped()){break;}")
                        && mainFlat.contains("for(intm=0;m<5;m++){if(BookReadRequestGate.isStopped()){break;}")
                        && mainFlat.contains("if(doubleCheck&&!BookReadRequestGate.isStopped())queryTask();")
                        && mainFlat.contains("if(\"CAN_OPEN\".equals(status)&&!BookReadRequestGate.isStopped()){jo=newJSONObject(AntBookReadRpcCall.openTreasureBox());"),
                "循环守卫数量不足，或阅读/任务/宝箱循环未在熔断后退出，或 doubleCheck 仍在熔断后递归"));

        out.add(new Check("固定休眠清零：主类 3 处 Thread.sleep(1500) 全改 pause，模块内无残留固定休眠",
                !mainCode.contains("TimeUtil.sleep")
                        && !mainCode.contains("Thread.sleep")
                        && count(mainCode, "BookReadRequestGate.pause(") == 3
                        && count(mainCode, "BookReadRequestGate.pause(1500L);") == 3
                        && !stripComments(read(repoRoot, RPC)).contains("Thread.sleep")
                        && !stripComments(read(repoRoot, RPC)).contains("TimeUtil.sleep")
                        && gate.contains("TimeUtil.sleep(min - spent)"),
                "读书听书主类仍残留固定 sleep，或 pause 改写数量与 3 处不符"));

        out.add(new Check("拒绝返回空对象的空安全兼容：resultDesc 改 optString 且为空不记录，不再因 getString 抛异常",
                rpcCode.contains("return \"{}\";")
                        && mainCode.contains("String resultDesc = jo.optString(\"resultDesc\", \"\");")
                        && count(mainCode, "String resultDesc = jo.optString(\"resultDesc\", \"\")") == 2
                        && mainCode.contains("if (!resultDesc.isEmpty()) {\n                    Log.record(resultDesc);\n                }")
                        && !mainCode.contains("jo.getString(\"resultDesc\")"),
                "拒绝空对象回包时仍 getString(\"resultDesc\") 抛异常，或未判空记录"));

        boolean hasTests = new File(repoRoot, BUDGET_TEST).isFile()
                && new File(repoRoot, AUDIT_TEST).isFile()
                && new File(repoRoot, GATE_TEST).isFile();
        boolean coversCats = budgetTest.contains("assertEquals(241, m.size());");
        for (String c : NEW_CATS) {
            if (!budgetTest.contains("MemberActionBudget." + c)) {
                coversCats = false;
                break;
            }
        }
        out.add(new Check("测试资产与分类数同步：MemberActionBudgetTest 覆盖 10 类读书听书分类且分类数 241，具备审计与闸门测试",
                hasTests && coversCats,
                "缺少 BookReadRequestAuditTest / BookReadGateTest，或 MemberActionBudgetTest 未覆盖新分类/分类数(241)"));

        return out;
    }

    private static int count(String text, String sub) {
        if (text == null || sub == null || sub.isEmpty()) {
            return 0;
        }
        int n = 0;
        int from = 0;
        while (true) {
            int i = text.indexOf(sub, from);
            if (i < 0) {
                return n;
            }
            n++;
            from = i + sub.length();
        }
    }

    /** 去掉 Java 行注释与块注释，避免注释里的旧 sleep/示例文本造成误判。 */
    static String stripComments(String src) {
        if (src == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(src.length());
        int n = src.length();
        int i = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(src.charAt(i) == '*' && src.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    private static String read(String root, String relative) {
        try {
            byte[] bytes = Files.readAllBytes(new File(root, relative).toPath());
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("用法：BookReadRequestAudit <repoRoot>");
            return;
        }
        List<Check> checks = run(args[0]);
        int passed = 0;
        for (Check check : checks) {
            System.out.println((check.pass ? "[PASS] " : "[FAIL] ") + check.name);
            if (!check.pass) {
                System.out.println("       " + check.detail);
            }
            if (check.pass) {
                passed++;
            }
        }
        System.out.println("结果：" + passed + "/" + checks.size() + " 通过");
        if (passed != checks.size()) {
            System.exit(1);
        }
    }
}
