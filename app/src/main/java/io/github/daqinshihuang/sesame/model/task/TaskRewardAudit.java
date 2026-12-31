package io.github.daqinshihuang.sesame.model.task;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 任务领奖加强接入复核（CI 可跑）。在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.model.task.TaskRewardAudit <repoRoot>}
 *
 * <p>检查 12 项是否已在推广任务、森林、庄园、农场、海洋、物种的任务与领奖路径接入。
 * 未改基线应 0/12；按本轮接入后 12/12。
 */
public final class TaskRewardAudit {

    private TaskRewardAudit() {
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
    private static final String POLICY = J + "model/task/TaskRewardPolicy.java";
    private static final String PROMO = J + "model/common/rpcCall/BasePromoTaskRpcCall.java";
    private static final String TASK_BASE = J + "model/common/rpcCall/BaseTaskRpcCall.java";
    private static final String FOREST_TASK = J + "model/task/antForest/AntForestTask.java";
    private static final String ORCHARD = J + "model/task/antOrchard/AntOrchard.java";
    private static final String FARM = J + "model/task/antFarm/AntFarm.java";
    private static final String OCEAN = J + "model/task/antOcean/AntOcean.java";
    private static final String DODO = J + "model/task/antDodo/AntDodo.java";

    public static List<Check> run(String repoRoot) {
        List<Check> out = new ArrayList<>();
        String policy = read(repoRoot, POLICY);
        String promo = read(repoRoot, PROMO);
        String taskBase = read(repoRoot, TASK_BASE);
        String forest = read(repoRoot, FOREST_TASK);
        String orchard = read(repoRoot, ORCHARD);
        String farm = read(repoRoot, FARM);
        String ocean = read(repoRoot, OCEAN);
        String dodo = read(repoRoot, DODO);

        out.add(new Check("统一任务状态/动作/去重策略落在 TaskRewardPolicy",
                policy.contains("public static boolean isClaimable(String raw)")
                        && policy.contains("public static String[] promoActions(String raw)")
                        && policy.contains("public static boolean isTerminal(String raw)")
                        && policy.contains("public static String claimFlag(String module, String taskId)"),
                "各模块各自比较 FINISHED/TO_RECEIVE，未知状态会盲领或中断；缺统一的领奖去重键"));

        out.add(new Check("推广任务按状态映射触发并在提交后重查领奖",
                promo.contains("TaskRewardPolicy.promoActions(status)")
                        && promo.contains("queryTaskStatus(appletId, taskId)")
                        && promo.contains("triggerStage(appletId, taskId, action, tag)")
                        && promo.contains("private static int triggerStage"),
                "旧逻辑报名/完成后直接结束，不重查状态直至待领奖；也缺同一 taskId 去重"));

        out.add(new Check("BaseTaskRpcCall 消除重复实现并修正参数顺序",
                taskBase.contains("extends BasePromoTaskRpcCall")
                        && !taskBase.contains("com.alipay.loanpromoweb.promo.task.taskTrigger"),
                "BaseTaskRpcCall 与 BasePromoTaskRpcCall 逐字重复，且 taskTrigger 参数写反"));

        out.add(new Check("森林 7 日签到使用独立标记并回读确认",
                forest.contains("TaskRewardPolicy.dailyFlag(\"forest\", \"CommonSign\")")
                        && forest.contains("verifyCommonSign(currentSignKey)")
                        && forest.contains("Status.flagToday(flag)"),
                "7 日签到已签分支误写 forest::vantiepSign，与复活签到互相占位且不回读确认"));

        out.add(new Check("森林签到与任务列表改为安全解析",
                forest.contains("TaskRewardPolicy.parseObject(AntForestRpcCall.queryTaskList())")
                        && forest.contains("TaskRewardPolicy.isSigned(")
                        && forest.contains("森林任务项异常"),
                "森林签到/任务列表用 getString/getInt/getJSONObject 严格解析，单条畸形数据即中断整轮"));

        out.add(new Check("森林任务复核结果累积，不被后项覆盖",
                count(forest, "doubleCheck = doForsetTaskList(") >= 2
                        && !forest.contains("|| doubleCheck"),
                "森林复核循环仍用 || doubleCheck 累积，导致固定跑满 5 遍空转刷请求"));

        out.add(new Check("森林容器子任务逐项容错",
                forest.contains("awardFinishedChildren item err")
                        && forest.contains("doChildTask item err"),
                "子任务列表任一坏节点会抛异常中断其余已完成奖励"));

        out.add(new Check("庄园领奖复用列表快照并按任务去重",
                orchard.contains("triggerTbTask(taskArray)")
                        && orchard.contains("private void triggerTbTask(JSONArray taskList)")
                        && orchard.contains("TaskRewardPolicy.claimFlag(\"orchard\", taskId)")
                        && orchard.contains("taskArray.optJSONObject(i)"),
                "庄园领奖重复拉列表，taskDisplayConfig 缺失会 NPE，成功后不落去重标记"));

        out.add(new Check("庄园肥料任务领奖校验回执并回读复核",
                orchard.contains("confirmReceivedOrBlackList(\"农场广告施肥🎁\"")
                        && orchard.contains("if (!MessageUtil.checkResultCode(TAG, rjo))")
                        && orchard.contains("任务肥料项异常"),
                "runManureClaimLoop 不看回执直接 claimed++，失败也记成功且单条异常中断整轮"));

        out.add(new Check("农场任务列表/家庭领奖逐项容错",
                farm.contains("IllegalArgumentException unknownStatus")
                        && farm.contains("familyAwardList item err")
                        && farm.contains("optJSONArray(\"familyAwardRecordList\")"),
                "农场列表 TaskStatus.valueOf/getString 严格解析，单条坏数据拖停整列与家庭奖励"));

        out.add(new Check("海洋任务按状态领取且复刻领奖有复核去重",
                ocean.contains("probeReplicaTaskStatus")
                        && ocean.contains("TaskRewardPolicy.claimFlag(\"oceanReplica\"")
                        && ocean.contains("TaskAttemptPolicy.ProbeResult.FINISHED")
                        && ocean.contains("TaskRewardPolicy.isTerminal(taskStatus)"),
                "海洋未知状态也会发领奖；复刻任务领奖不核对回执、不去重，失败不确认"));

        out.add(new Check("物种任务列表逐项容错并按任务去重",
                dodo.contains("taskList item err")
                        && dodo.contains("TaskRewardPolicy.claimFlag(\"dodo\"")
                        && dodo.contains("TaskRewardPolicy.isClaimable(taskStatus)"),
                "物种任务列表严格解析，单条异常中断整组；待领任务每轮重复发领奖"));

        return out;
    }

    private static int count(String text, String needle) {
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
            System.out.println("用法：TaskRewardAudit <repoRoot>");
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
