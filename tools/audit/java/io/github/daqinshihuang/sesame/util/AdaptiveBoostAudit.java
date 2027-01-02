package io.github.daqinshihuang.sesame.util;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 调度与治理整体加强审计（CI 可跑）。
 * 在仓库根运行：
 * {@code java io.github.daqinshihuang.sesame.util.AdaptiveBoostAudit <repoRoot>}
 *
 * <p>固化 P0（主链确定性）+ P1（分级并发/事件驱动/快速恢复）+ 自适应治理的约束，
 * 防止后续回退到「50 分钟一轮 + 并发 2 + 10~120 分钟固定冷却」导致的「没动静」。
 */
public final class AdaptiveBoostAudit {

    private AdaptiveBoostAudit() {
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
    private static final String ADAPTIVE = J + "util/AdaptiveGovernance.java";
    private static final String TELEMETRY = J + "util/RoundTelemetry.java";
    private static final String HOOK = J + "hook/ApplicationHook.java";
    private static final String BASE_MODEL = J + "model/normal/base/BaseModel.java";
    private static final String CONCURRENCY = J + "data/task/ConcurrencyGate.java";
    private static final String MODEL_TASK = J + "data/task/ModelTask.java";
    private static final String HEARTBEAT = J + "util/SesameHeartbeat.java";
    private static final String GOVERNANCE = J + "util/GovernancePolicy.java";
    private static final String SERVER_GUARD = J + "util/ServerGuard.java";
    private static final String ATTEMPT = J + "data/task/TaskAttemptPolicy.java";
    private static final String FOREST_THROTTLE = J + "model/task/antForest/ForestCollectThrottle.java";
    private static final String FOREST_RETRY = J + "model/task/antForest/ForestRetryPolicy.java";
    private static final String LIVENESS = J + "util/LivenessCheck.java";
    private static final String NOTIFICATION_HEALTH = J + "util/NotificationHealthPolicy.java";

    private static String read(String root, String rel) {
        try {
            return new String(Files.readAllBytes(new File(root, rel).toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static void require(List<Check> out, String name, String src, String... needles) {
        StringBuilder missing = new StringBuilder();
        for (String needle : needles) {
            if (!src.contains(needle)) {
                if (missing.length() > 0) {
                    missing.append(", ");
                }
                missing.append(needle);
            }
        }
        out.add(new Check(name, missing.length() == 0,
                missing.length() == 0 ? "ok" : "missing: " + missing));
    }

    public static List<Check> run(String root) {
        List<Check> out = new ArrayList<>();
        String adaptive = read(root, ADAPTIVE);
        String telemetry = read(root, TELEMETRY);
        String hook = read(root, HOOK);
        String baseModel = read(root, BASE_MODEL);
        String concurrency = read(root, CONCURRENCY);
        String modelTask = read(root, MODEL_TASK);
        String heartbeat = read(root, HEARTBEAT);
        String governance = read(root, GOVERNANCE);
        String serverGuard = read(root, SERVER_GUARD);
        String attempt = read(root, ATTEMPT);
        String forestThrottle = read(root, FOREST_THROTTLE);
        String forestRetry = read(root, FOREST_RETRY);
        String liveness = read(root, LIVENESS);
        String notificationHealth = read(root, NOTIFICATION_HEALTH);

        require(out, "P0-默认轮次20分钟", baseModel, '"' + "checkInterval\", \"执行间隔(分钟)\", 20");
        require(out, "P0-能量窗口2分钟", hook, "ENERGY_WINDOW_INTERVAL = 2 * 60 * 1000L");
        require(out, "P0-跳过分支60秒补排", hook, "FALLBACK_INTERVAL));");
        require(out, "P0-存活巡检3分钟", liveness, "INTERVAL_MS = 3 * 60_000L");
        require(out, "P0-通知巡检10秒/退避60秒", notificationHealth,
                "SELF_HEAL_INTERVAL_MS = 10_000L", "SELF_HEAL_MAX_INTERVAL_MS = 60_000L");

        require(out, "P1-默认并发4", concurrency, "public static final int DEFAULT = 4;");
        require(out, "P1-自适应并发联动", concurrency, "AdaptiveGovernance.maxConcurrency()");
        require(out, "P1-派发动态间隔与屏障2秒", modelTask,
                "AdaptiveGovernance.dispatchIntervalMs()",
                "AdaptiveGovernance.dispatchJitterMs()",
                "System.currentTimeMillis() + 2_000L");
        require(out, "P1-心跳1.5s/6s", heartbeat,
                "BUSY_INTERVAL_MS = 1_500L", "IDLE_INTERVAL_MS = 6_000L");
        require(out, "P1-同步轮询不超过4秒", attempt,
                "PROBE_INTERVAL_MS = 1000L", "PROBE_ROUNDS = 4");

        require(out, "G1-分级预算与核心接口", adaptive,
                "enum Tier", "CORE_INTERFACES", "bypassesGlobalSuspend", "maxConcurrency()");
        require(out, "G1-预算接入自适应倍率", governance,
                "AdaptiveGovernance.budgetMultiplier(category)", "ESSENTIAL_MULTIPLIER = 5");
        require(out, "G2-全局限停3分钟/探测2分钟", serverGuard,
                "THROTTLE_SUSPEND_MS = 3 * 60_000L",
                "VERIFY_PROBE_INTERVAL_MS = 2 * 60_000L",
                "AdaptiveGovernance.isCoreInterface(name)");
        require(out, "G2-反馈驱动降档恢复", serverGuard,
                "AdaptiveGovernance.record(AdaptiveGovernance.Feedback.SUCCESS",
                "AdaptiveGovernance.record(");
        require(out, "G3-森林降档快速恢复", forestThrottle,
                "DECAY_QUIET_MS = 5 * 60_000L",
                "RESET_QUIET_MS = 15 * 60_000L",
                "HEAVY_PAUSE_MS = 5 * 60_000L",
                "CLEAN_HITS_PER_LEVEL = 10",
                "AdaptiveGovernance.intervalFactor(\"forest.collect\")");
        require(out, "G3-森林重试退避缩短", forestRetry,
                "BASE_DELAY_MS = {3_000L, 8_000L, 20_000L, 60_000L}",
                "MAX_DELAY_MS = 90_000L");
        require(out, "G4-轮次遥测闭环", telemetry,
                "beginRound(long nowMillis)", "endRound(long nowMillis", "recordGateDeny");
        require(out, "G4-遥测接入主链与RPC", modelTask,
                "RoundTelemetry.beginRound", "RoundTelemetry.endRound", "RoundTelemetry.recordAction");
        require(out, "G4-遥测接入RPC与门控", serverGuard,
                "RoundTelemetry.recordRpc", "RoundTelemetry.recordGateDeny");
        return out;
    }

    public static void main(String[] args) {
        String root = args.length > 0 ? args[0] : ".";
        List<Check> checks = run(root);
        int pass = 0;
        for (Check c : checks) {
            if (c.pass) {
                pass++;
            }
            System.out.println((c.pass ? "PASS " : "FAIL ") + c.name + " :: " + c.detail);
        }
        System.out.println("RESULT " + pass + "/" + checks.size());
        if (pass != checks.size()) {
            System.exit(1);
        }
    }
}
