package io.github.daqinshihuang.sesame.model.task.antMember;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 会员（antMember）请求预算/节拍/循环守卫接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.antMember.MemberRequestAudit <repoRoot>}
 *
 * <p>检查 12 项是否已在 BaseAntMember / AntMember 的任务列表、浏览任务、积分凭证、黄金票、
 * 芝麻信用、我的快递与游戏中心宝箱链路接入。未改基线应 0/12；按本轮接入后 12/12。
 */
public final class MemberRequestAudit {

    private MemberRequestAudit() {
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

    private static final String J = "app/src/main/java/io/github/daqinshihuang/sesame/model/task/antMember/";
    private static final String BUDGET = J + "MemberActionBudget.java";
    private static final String PACER = J + "MemberActionPacer.java";
    private static final String GUARD = J + "MemberLoopGuard.java";
    private static final String BASE = J + "BaseAntMember.java";
    private static final String MEMBER = J + "AntMember.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String budget = read(repoRoot, BUDGET);
        String pacer = read(repoRoot, PACER);
        String guard = read(repoRoot, GUARD);
        String base = read(repoRoot, BASE);
        String member = read(repoRoot, MEMBER);
        String baseCode = stripComments(base);
        String memberCode = stripComments(member);

        out.add(new Check("每日预算按北京业务日 + uid 落盘并对齐跨天",
                budget.contains("public synchronized void roll(long nowMillis)")
                        && budget.contains("MemberClock.todayKey(nowMillis)")
                        && budget.contains("interface Store")
                        && budget.contains("jo.put(\"counts\", c)")
                        && budget.contains("public synchronized boolean tryConsume("),
                "缺少可持久化的每日计数：跨天/切号/重启后请求次数不可控"));

        out.add(new Check("预算覆盖会员全链路 16 类动作",
                budget.contains("CAT_MEMBER_SIGN") && budget.contains("CAT_CERT_PAGE")
                        && budget.contains("CAT_CERT_RECEIVE") && budget.contains("CAT_TASK_FETCH")
                        && budget.contains("CAT_TASK_QUERY") && budget.contains("CAT_TASK_APPLY")
                        && budget.contains("CAT_AD_TASK") && budget.contains("CAT_GOLD_SIGN")
                        && budget.contains("CAT_GOLD_COLLECT") && budget.contains("CAT_GOLD_CONSUME")
                        && budget.contains("CAT_GOLD_TASK") && budget.contains("CAT_SESAME_TASK")
                        && budget.contains("CAT_SESAME_CLAIM") && budget.contains("CAT_SESAME_SIGN")
                        && budget.contains("CAT_EXPRESS_TASK") && budget.contains("CAT_GAME_PRIZE")
                        && budget.contains("defaultLimits()"),
                "预算只覆盖个别入口，黄金票/芝麻/快递/宝箱等仍无每日上限"));

        out.add(new Check("预算文件按账号目录隔离并接入成员预算",
                base.contains("\"member_daily_budget.json\"")
                        && base.contains("FileUtil.getUserConfigDirectoryFile(key)")
                        && base.contains("new MemberActionBudget(")
                        && base.contains("protected static MemberActionBudget budget()"),
                "未按 uid 落盘到 config/<uid>/，或未在 BaseAntMember 暴露统一预算入口"));

        out.add(new Check("每轮开始重置节拍/守卫并校验业务日",
                base.contains("protected static void beginMemberRound()")
                        && base.contains("PACER.reset()")
                        && base.contains("GUARD.beginRound()")
                        && base.contains("budget().roll(System.currentTimeMillis())")
                        && member.contains("beginMemberRound();"),
                "AntMember.run 未在轮首重置节拍与守卫，熔断会跨轮残留或计数不清"));

        out.add(new Check("两类任务列表取数受每日预算门控",
                base.contains("consumeBudget(MemberActionBudget.CAT_TASK_FETCH)")
                        && base.contains("consumeBudget(MemberActionBudget.CAT_TASK_QUERY)")
                        && base.contains("recordOutcome(outcomeOf("),
                "signPageTaskList/queryAllStatusTaskList 可取数次数无限，失败重试会放大风控"));

        out.add(new Check("浏览任务按轮预算/尝试上限/跨列表去重",
                base.contains("String scope = it.adTask ? \"adRoute\" : \"memberBrowse\";")
                        && base.contains("GUARD.claim(scope,")
                        && base.contains("GUARD.tryRequest()")
                        && base.contains("consumeApplyBudget(it)")
                        && base.contains("MemberActionBudget.CAT_TASK_APPLY")
                        && base.contains("recordOutcome(execOutcome)")
                        && member.contains("MemberResultPolicy.shouldStopLoop(recOutcome)"),
                "同一任务在两个列表重复提交，浏览循环无单轮请求上限，失败仍继续"));

        out.add(new Check("广告任务预算与去重",
                base.contains("MemberActionBudget.CAT_AD_TASK")
                        && base.contains("GUARD.claim(\"adTask\"")
                        && base.contains("recordOutcome(outcomeOf(applyJo))")
                        && base.contains("recordOutcome(outcomeOf(finishJo))"),
                "广告任务无每日上限、同广告可在轮内重复申请"));

        out.add(new Check("会员签到与积分凭证分页/领取受预算门控",
                member.contains("consumeBudget(MemberActionBudget.CAT_MEMBER_SIGN)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_CERT_PAGE)")
                        && member.indexOf("consumeBudget(MemberActionBudget.CAT_CERT_RECEIVE)")
                        < member.indexOf("AntMemberRpcCall.receivePointByUser(id)")
                        && member.indexOf("consumeBudget(MemberActionBudget.CAT_CERT_RECEIVE)") > 0
                        && memberCode.contains("paceSleep();"),
                "会员签到/凭证翻页/逐条领取无跨轮预算"));

        out.add(new Check("黄金票签到/收取/提取/任务受预算与守卫约束",
                member.contains("consumeBudget(MemberActionBudget.CAT_GOLD_SIGN)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_GOLD_COLLECT)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_GOLD_CONSUME)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_GOLD_TASK)")
                        && member.contains("GUARD.tryRequest(\"goldTask\", taskId)"),
                "黄金票任务与提取无每日上限，任务循环无尝试上限"));

        out.add(new Check("芝麻信用/我的快递/宝箱受预算与轮内去重约束",
                member.contains("consumeBudget(MemberActionBudget.CAT_SESAME_TASK)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_SESAME_CLAIM)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_SESAME_SIGN)")
                        && member.contains("consumeBudget(MemberActionBudget.CAT_EXPRESS_TASK)")
                        && (member.contains("consumeBudget(MemberActionBudget.CAT_GAME_PRIZE)")
                                || member.contains("gameCenterRpc(MemberActionBudget.CAT_GAME_PRIZE"))
                        && member.contains("GUARD.claim(\"sesameTask\"")
                        && member.contains("GUARD.claim(\"expressRecommend\"")
                        && member.contains("GUARD.claim(\"expressOrdinary\""),
                "芝麻/快递/宝箱的上报、领取与触发无预算，同 taskId 轮内重复触发"));

        out.add(new Check("固定等待改为节拍器最小间隔 + 抖动",
                baseCode.contains("paceSleep()")
                        && baseCode.contains("PACER.delayBeforeNext(System.currentTimeMillis())")
                        && !baseCode.contains("TimeUtil.sleep(300)")
                        && !baseCode.contains("TimeUtil.sleep(500)")
                        && !memberCode.contains("TimeUtil.sleep(300)")
                        && !memberCode.contains("TimeUtil.sleep(500)")
                        && !memberCode.contains("TimeUtil.sleep(1000)"),
                "主链路仍保留固定 300/500/1000ms 等待，节奏机械且无抖动"));

        out.add(new Check("节拍/守卫具备抖动与风控/失败/无进展熔断",
                pacer.contains("jitterMs")
                        && pacer.contains("mix(")
                        && pacer.contains("StopReason.RISK_CONTROL")
                        && pacer.contains("StopReason.CONSECUTIVE_FAILURES")
                        && guard.contains("StopReason.NO_PROGRESS")
                        && guard.contains("StopReason.KEY_ATTEMPTS")
                        && guard.contains("public synchronized boolean claim(String scope, String id)"),
                "节拍器无稳定抖动，循环守卫缺尝试上限/无进展熔断/去重"));

        return out;
    }

    /** 去掉 Java 行注释与块注释，避免注释里的旧 sleep 文本造成误判。 */
    static String stripComments(String src) {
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
            System.out.println("用法：MemberRequestAudit <repoRoot>");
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
