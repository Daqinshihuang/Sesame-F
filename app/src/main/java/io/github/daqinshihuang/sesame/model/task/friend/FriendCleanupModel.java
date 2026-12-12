package io.github.daqinshihuang.sesame.model.task.friend;

import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashSet;

import io.github.daqinshihuang.sesame.data.ViewAppInfo;
import io.github.daqinshihuang.sesame.data.ConfigV2;
import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.RuntimeInfo;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.entity.AlipayUser;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestV2;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestRpcCall;
import io.github.daqinshihuang.sesame.model.task.antForest.FriendCleanup;
import io.github.daqinshihuang.sesame.rpc.intervallimit.FixedOrRangeIntervalLimit;
import io.github.daqinshihuang.sesame.rpc.intervallimit.RpcIntervalLimit;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.TimeUtil;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 独立的好友设置分组：按保护罩剩余时间 / 周偷取能量 / 好友总能量删除好友。
 *
 * <p>F 的森林主任务同步执行，结束后才进入本模型；再交给 {@link FriendCleanup} 做扫描与删除。
 */
public class FriendCleanupModel extends ModelTask {

    private static final String TAG = "FriendCleanupModel";

    private BooleanModelField dryRun;
    private BooleanModelField shieldEnable;
    private IntegerModelField shieldHours;
    private BooleanModelField weekEnable;
    private IntegerModelField weekEnergy;
    private BooleanModelField avgEnable;
    private IntegerModelField avgEnergy;
    private BooleanModelField totalEnable;
    private IntegerModelField totalEnergy;
    private SelectModelField whiteList;
    private IntegerModelField maxPerDay;
    private IntegerModelField keepMin;
    private IntegerModelField retryIntervalMin;
    private IntegerModelField retryCount;

    /** 手动点「执行」时置位：忽略今日/本周已扫描标记，立即重新扫描 */
    private volatile boolean forceNextRun;

    @Override
    public String getName() {
        return "好友清理";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.FRIEND;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(dryRun = new BooleanModelField("dryRun", "仅预演(不删除)", true));
        modelFields.addField(shieldEnable = new BooleanModelField("shieldEnable", "保护罩剩余超时", false));
        modelFields.addField(shieldHours = new IntegerModelField("shieldHours", "保护罩剩余超过(小时)", 24, 1, 168).setDependsOn("shieldEnable"));
        modelFields.addField(weekEnable = new BooleanModelField("weekEnable", "周末周偷取过低", false));
        modelFields.addField(weekEnergy = new IntegerModelField("weekEnergy", "周偷取少于(g)", 10, 0, 100000).setDependsOn("weekEnable"));
        modelFields.addField(avgEnable = new BooleanModelField("avgEnable", "日均收取过低", false));
        modelFields.addField(avgEnergy = new IntegerModelField("avgEnergy", "日均收取少于(g)", 5, 0, 100000).setDependsOn("avgEnable"));
        modelFields.addField(totalEnable = new BooleanModelField("totalEnable", "好友总能量过低", false));
        modelFields.addField(totalEnergy = new IntegerModelField("totalEnergy", "好友总能量少于(g)", 1000, 0, 10000000).setDependsOn("totalEnable"));
        modelFields.addField(whiteList = new SelectModelField("whiteList", "白名单", new LinkedHashSet<>(), AlipayUser::getList));
        modelFields.addField(maxPerDay = new IntegerModelField("maxPerDay", "每日最多删除(0不限)", 0, 0, 100));
        modelFields.addField(keepMin = new IntegerModelField("keepMin", "至少保留好友数", 20, 0, 10000));
        modelFields.addField(retryIntervalMin = new IntegerModelField("retryIntervalMin", "删除失败重试间隔(分钟)", 2, 1, 10));
        modelFields.addField(retryCount = new IntegerModelField("retryCount", "删除失败最多重试(次)", 3, 1, 5));
        modelFields.addField(new EmptyModelField("viewPendingList", "查看待删除名单", this::openPendingList));
        return modelFields;
    }

    public void onManualExecute() {
        forceNextRun = true;
    }

    @Override
    public Boolean check() {
        if (RuntimeInfo.getInstance().getLong(RuntimeInfo.RuntimeInfoKey.ForestPauseTime) > System.currentTimeMillis()) {
            Log.record("好友清理：森林异常等待中，暂不执行");
            return false;
        }
        return true;
    }

    @Override
    public void boot(ClassLoader classLoader) {
        super.boot(classLoader);
        // 森林模块关闭时也要能独立查询好友主页
        AntForestRpcCall.init();
        try {
            RpcIntervalLimit.addIntervalLimit("alipay.antforest.forest.h5.queryFriendHomePage",
                    new FixedOrRangeIntervalLimit("500-1000", 10, 10000));
        } catch (IllegalArgumentException ignored) {
            // 森林模块已注册同一接口的限流，沿用即可
        }
    }

    @Override
    public void run() {
        if (!isEnable()) {
            return;
        }
        try {
            String runUid = UserIdMap.getCurrentUid();
            if (runUid == null || runUid.isEmpty()) {
                Log.record("好友清理⏭当前账号未识别，跳过");
                return;
            }
            // F 的 AntForestV2.isSync() 为 true，调度器已等待森林主任务结束；统计本身也实时落盘。
            AntForestV2 forest = Model.hasModel(AntForestV2.class) ? Model.getModel(AntForestV2.class) : null;
            boolean collectEnabled = isCollectEnergyEnabled(forest);
            boolean force = forceNextRun;
            forceNextRun = false;
            // 收能量高峰(7:00-7:30)逐好友查主页会拖慢森林收取、且大概率触发限流：
            // 非强制执行时直接跳过本轮（不扫描、不写当日标记），高峰过后下一轮再扫
            if (!force && TimeUtil.isEnergyPeakTime()) {
                Log.record("好友清理⏭当前为收能量高峰(7:00-7:30)，先让路给森林收取，跳过本轮扫描");
                return;
            }
            boolean wasDryRun = Boolean.TRUE.equals(dryRun.getValue());
            FriendCleanup.run(
                    dryRun.getValue(),
                    shieldEnable.getValue(),
                    shieldHours.getValue(),
                    weekEnable.getValue() && collectEnabled,
                    weekEnergy.getValue(),
                    avgEnable.getValue(),
                    avgEnergy.getValue(),
                    totalEnable.getValue(),
                    totalEnergy.getValue(),
                    whiteList.getValue(),
                    maxPerDay.getValue(),
                    keepMin.getValue(),
                    retryIntervalMin.getValue(),
                    retryCount.getValue(),
                    force,
                    this::queryFriendShieldRemainMs
            );
            if (!wasDryRun) {
                // 真正执行过一轮删除后自动回到预演，避免下一轮继续误删；下次要删除需手动关闭
                dryRun.setValue(true);
                ConfigV2.save(runUid, false);
                Log.record("好友清理：仅预演开关已自动打开（本轮执行完删除）");
            }
        } catch (io.github.daqinshihuang.sesame.util.TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "friend cleanup run err:", t);
        }
    }

    private boolean isCollectEnergyEnabled(AntForestV2 forest) {
        if (forest == null || !forest.isEnable()) {
            return false;
        }
        ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get("AntForestV2");
        io.github.daqinshihuang.sesame.data.ModelField<?> field = fields == null ? null : fields.get("collectEnergy");
        return field instanceof BooleanModelField && Boolean.TRUE.equals(field.getValue());
    }

    /** 待删除名单长按「加入白名单」：写入好友清理白名单并落盘 */
    public static boolean addWhiteList(String userId) {
        return addWhiteList(io.github.daqinshihuang.sesame.util.FileUtil.getCurrentDataUserId(), userId);
    }

    public static boolean addWhiteList(String accountUid, String userId) {
        try {
            if (accountUid == null || accountUid.isEmpty() || userId == null || userId.isEmpty()) {
                return false;
            }
            ConfigV2.load(accountUid);
            ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get("FriendCleanupModel");
            if (fields == null) {
                return false;
            }
            Object field = fields.get("whiteList");
            if (field instanceof SelectModelField) {
                ((SelectModelField) field).add(userId, 0);
                return ConfigV2.save(accountUid, false);
            }
        } catch (Throwable t) {
            Log.err(TAG, "addWhiteList err:", t);
        }
        return false;
    }

    private void openPendingList() {
        try {
            Context context = ViewAppInfo.getContext();
            if (context == null) {
                return;
            }
            Intent intent = new Intent();
            intent.setClassName(context.getPackageName(),
                    "io.github.daqinshihuang.sesame.ui.miuix.MiuixFriendCleanupActivity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra("userId", io.github.daqinshihuang.sesame.util.FileUtil.getCurrentDataUserId());
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.err(TAG, "openPendingList err:", t);
        }
    }

    /** 好友保护罩剩余毫秒数：>0 保护中，0 无保护罩，-1 查询失败。 */
    private long queryFriendShieldRemainMs(String userId) {
        try {
            JSONObject home = new JSONObject(AntForestRpcCall.queryFriendHomePage(userId));
            if (!"SUCCESS".equalsIgnoreCase(home.optString("resultCode", ""))) {
                return -1;
            }
            long serverNow = home.optLong("now", System.currentTimeMillis());
            JSONArray props = home.optJSONArray("usingUserPropsNew");
            if (props == null) {
                props = home.optJSONArray("usingUserProps");
            }
            if (props == null) {
                return 0;
            }
            long maxEndTime = 0;
            for (int i = 0; i < props.length(); i++) {
                JSONObject prop = props.optJSONObject(i);
                if (prop == null || !"shield".equals(prop.optString("propGroup"))) {
                    continue;
                }
                maxEndTime = Math.max(maxEndTime, prop.optLong("endTime", 0));
            }
            return maxEndTime > serverNow ? maxEndTime - serverNow : 0;
        } catch (Throwable t) {
            Log.err(TAG, "queryFriendShieldRemainMs err:", t);
            return -1;
        }
    }
}
