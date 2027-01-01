package io.github.daqinshihuang.sesame.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonMappingException;
import lombok.Data;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.JsonUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy;

import java.io.File;
import java.util.Calendar;

@Data
public class AppConfig {

    private static final String TAG = AppConfig.class.getSimpleName();

    // 存到与注入进程（支付宝模块）共享的 sesame 目录，确保日志开关在模块进程同样生效
    private static final File APP_CONFIG_DIRECTORY_FILE = FileUtil.MAIN_DIRECTORY_FILE;

    public static final AppConfig INSTANCE = new AppConfig();

    /** 本进程是否已打印过「加载APP配置」，避免启动多阶段重复初始化时刷重复日志 */
    private static volatile boolean loadLogged = false;

    /** 上次 load 解析失败：内存此时只是默认值，必须禁止写盘，否则会把默认值整份固化 */
    private static volatile boolean loadFailed = false;

    @JsonIgnore
    private boolean init;

    // ===== 自定义支付宝版本号（全局，不分账号）=====
    /** 开启后把支付宝对外暴露的 PackageInfo.versionName / versionCode 改成下面两个值 */
    private Boolean fakeVersionEnabled = false;
    /** 自定义 versionName（如 10.8.30.8000）；空则不覆盖 */
    private String fakeVersionName = "";
    /** 自定义 versionCode（long，如 1881）；<=0 则不覆盖 */
    private Long fakeVersionCode = 0L;

    // Kotlin(UI) 编译早于 Java 注解处理，显式写访问器，不依赖 lombok @Data 生成
    public Boolean getFakeVersionEnabled() {
        return fakeVersionEnabled;
    }

    public void setFakeVersionEnabled(Boolean value) {
        fakeVersionEnabled = value;
    }

    public String getFakeVersionName() {
        return fakeVersionName;
    }

    public void setFakeVersionName(String value) {
        fakeVersionName = value == null ? "" : value;
    }

    public Long getFakeVersionCode() {
        return fakeVersionCode;
    }

    public void setFakeVersionCode(Long value) {
        fakeVersionCode = value == null ? 0L : value;
    }

    private Boolean newUI = true;
    private Boolean languageSimplifiedChinese = true;

    private Boolean darkMode = false;
    private Boolean followSystem = true;

    private Boolean enableForestLog = true;
    private Boolean enableGoldenBeansLog = true;
    private Boolean enableFarmLog = true;
    private Boolean enableOtherLog = true;
    /** 信息记录：模块概况、统计摘要等信息单独成页，默认开启。 */
    private Boolean enableInfoLog = true;
    /**
     * 抓包记录。
     * <p>同时充当 /debugHandler（PC 调用任意 RPC）的门禁：两者都是调试专用、默认关闭，
     * 且实际使用场景高度重合（要调 RPC 的人本来就要抓包），合并成一个开关避免用户维护两个「调试」开关。
     * <p>⚠ 若将来这个开关面向普通用户开放，必须拆出独立的执行开关——
     * 否则「多记点日志」会顺带变成「开放远程执行」。
     */
    private Boolean enableDebugLog = false;
    /** 小程序抓包总开关：只控制网络记录，不开放 /debugHandler 或共享调试令牌。 */
    private Boolean gameAutoCapture = true;
    /** 手动抓包会话：仅在 gameAutoCapture 与本项同时开启时记录，停止后立即生效。 */
    private Boolean gameCaptureActive = false;
    private Boolean enableViewErrorLog = true;
    private Boolean enableViewRuntimeLog = true;
    private Boolean logViewByRun = false;
    /** 日志详略：true=详细（术语后补白话说明），false=简略（保持原始短句） */
    private Boolean logVerboseDetail = true;
    /** 日志查看器：新日志到达时是否自动滚动到最新（默认开）。关闭后完全手动滚动。 */
    private Boolean logAutoFollow = true;
    /**
     * 日志保留天数：清理时删除超过这个天数的日志文件，默认 3。
     * <p>注入进程每轮执行完会调 {@link io.github.daqinshihuang.sesame.util.FileUtil#clearLog()}，
     * 旧实现把「今天且小于 100MB」之外的全部删掉，等于只留当天；改为按天数保留。
     */
    private Integer logKeepDays = 3;
    /** 日志窗口显示条数上限：查看器初始读多少条、超出丢弃最早多少条，默认 500 */
    private Integer logMaxEntries = 500;
    /** 总记录及各模块分类记录开关，未显式设置时默认开启。 */
    private java.util.Map<String, Boolean> moduleLogFlags = new java.util.HashMap<>();
    /** 日志顶部分类顺序，保存 LogTab.name 的逗号分隔列表；新分类自动追加。 */
    private String logTabOrder = "";
    /** 黑名单重置：到达指定周期的 00:00 后，清空所有账号配置中的黑名单勾选项 */
    private Boolean blacklistResetEnabled = false;
    private Integer blacklistResetDays = 1;
    /** 下一次执行时间戳；0 表示尚未排期 */
    private Long blacklistResetNextAt = 0L;
    private Boolean batteryPerm = true;
    /**
     * 夜间网络失败时是否点亮屏幕。
     * <p>深度睡眠下系统会连应用的网络请求一起停掉，亮屏能把设备从深度睡眠里拽出来
     * （澎湃 OS 的深度休眠会被亮屏打断），给网络重连一个机会。
     * <p>默认关闭：夜里亮屏比较扰人，只在确实需要时开启。
     */
    private Boolean wakeScreenOnNetworkFail = false;

    // ===== 云备份（WebDAV）=====
    /** 总开关：关闭后所有云备份设置与操作（自动/定时备份、手动备份、还原）都不可用 */
    private Boolean cloudBackupEnabled = false;
    /** WebDAV 目录地址，例：https://dav.jianguoyun.com/dav/ */
    private String cloudBackupUrl = "";
    private String cloudBackupUsername = "";
    /** WebDAV 应用密码；与其它本机配置同存 appConfig.json（不加密，仅本机使用） */
    private String cloudBackupPassword = "";
    /** 远端子目录（相对 WebDAV 根）；空表示直接放在根目录 */
    private String cloudBackupRemoteDir = "sesame-backup";
    /** 定时备份时间，24 小时制 HH:mm，支持逗号分隔多个（如 8:30,12:30,23:30） */
    private String cloudBackupDailyTime = "23:30";
    /** 定时备份开关：总开关开启时是否按每日时间自动上传 */
    private Boolean cloudBackupScheduledEnabled = true;
    /** 任务执行完成后是否自动补一次备份（同一天覆盖同一个文件） */
    private Boolean cloudBackupAfterTask = true;
    /** 设备名（备注），默认空；写入备份文件名与 manifest，清理时按设备名分组 */
    private String cloudBackupDeviceName = "";
    /** 保留备份数量，0 表示不限制；只清理当前设备分组 */
    private Integer cloudBackupKeepCount = 0;
    /** 备份内容细分：全局配置 / 账号配置 / 黑名单列表 / WebDAV 设置 / 能量统计 / 趋势历史 */
    private Boolean cloudBackupGlobalConfig = true;
    private Boolean cloudBackupAccountConfig = true;
    /** 账号配置勾选：uid -> 是否选中；缺省视为选中 */
    private java.util.Map<String, Boolean> cloudBackupAccountSelection = new java.util.HashMap<>();
    private Boolean cloudBackupBlacklist = true;
    private Boolean cloudBackupWebdavSettings = false;
    /** 旧版粗粒度任务配置开关，仅用于旧配置迁移 */
    private Boolean cloudBackupTaskConfig = true;
    private Boolean cloudBackupStatistics = true;
    private Boolean cloudBackupTrend = true;
    /** 最近一次备份结果，只用于界面展示 */
    private Long cloudBackupLastAt = 0L;
    private Boolean cloudBackupLastSuccess = false;
    private String cloudBackupLastMessage = "";

    /**
     * 定时唤醒执行时是否申请 WiFi 锁保持 WiFi 连接。
     * <p>深睡唤醒只保证 CPU 醒，WiFi 射频可能还在重连；申请 WiFi 锁可避免
     * 请求打在重连空档上。仅在唤醒执行窗口内短暂持有，不常驻。
     */
    private Boolean keepWifiOnWake = true;

    /**
     * 秒杀日用闹钟式强唤醒。
     * <p>普通精确闹钟在深度睡眠下可能被推迟；{@code setAlarmClock} 属于系统级闹钟，几乎必定准点，
     * 代价是状态栏会出现闹钟图标，所以默认关闭、由用户按需打开。
     */
    private Boolean seckillAlarmClock = false;

    /**
     * 模块 App 自身进程前台服务常驻。
     * <p>常驻后存活巡检和秒杀唤醒闹钟才有稳定落点，但会留一条常驻通知，故默认关闭。
     */
    private Boolean keepAliveForeground = false;

    /**
     * 卡顿归因（排查用，默认关闭）。
     * <p>打开后宿主主线程用 Choreographer 记录超过 200ms 的掉帧，并把当时的后台动作
     * （模块名 / 森林收取好友序号）一起写进日志；关闭时不留任何回调，零开销。
     * <p>只观测、不改任何执行节拍与功能，仅供排查「支付宝或模块页为何卡」使用。
     */
    private Boolean jankTrace = false;

    /**
     * 每日请求上限倍率（百分比）：100 为默认，可选 100/150/200/300。
     * <p>3.9.0 的请求治理默认额度对好友多、轮次密的用户偏紧，这里给用户一个无需开启
     * 「火力全开」（同时关闭风控与接口冷却）即可安全放宽预算的入口。
     */
    private Integer governanceBudgetScale = 100;

    // 模块级开关：原先是按账号存在 BaseModel 里，现改为全局（注入进程与模块 App 共用同一份）
    private Boolean newRpc = true;
    /** 数值设置输入方式：true 使用滑块，false 使用旧版展开输入窗口。 */
    private Boolean sliderMode = true;
    private Boolean showToast = true;
    private Integer toastOffsetY = 0;
    private Boolean enableOnGoing = false;
    private Boolean closeCaptchaDialog = true;
    /** 需要隐藏的支付宝底栏按钮 code（finance / video / message），全局配置，与账号无关 */
    private java.util.List<String> hideAlipayTabs = new java.util.ArrayList<>();

    // 全局 AI 配置：扩展功能 → AI 对话右上角设置，所有账号的答题/对话统一使用，不再按账号保存
    private Boolean aiEnabled = true;
    private String aiUrl = "";
    private String aiModel = "";
    private String aiKey = "";
    private Integer aiMaxTokens = 1024;

    public java.util.List<String> getHideAlipayTabs() {
        return hideAlipayTabs;
    }

    public Boolean getAiEnabled() {
        return aiEnabled == null || aiEnabled;
    }

    public void setAiEnabled(Boolean value) {
        aiEnabled = value;
    }

    public String getAiUrl() {
        return aiUrl == null ? "" : aiUrl;
    }

    public void setAiUrl(String value) {
        aiUrl = value == null ? "" : value;
    }

    public String getAiModel() {
        return aiModel == null ? "" : aiModel;
    }

    public void setAiModel(String value) {
        aiModel = value == null ? "" : value;
    }

    public String getAiKey() {
        return aiKey == null ? "" : aiKey;
    }

    public void setAiKey(String value) {
        aiKey = value == null ? "" : value;
    }

    public Integer getAiMaxTokens() {
        return aiMaxTokens == null ? 1024 : aiMaxTokens;
    }

    public void setAiMaxTokens(Integer value) {
        aiMaxTokens = value == null ? 1024 : value;
    }

    public void setHideAlipayTabs(java.util.List<String> value) {
        hideAlipayTabs = value == null ? new java.util.ArrayList<>() : value;
    }

    /**
     * 已同意的条款版本，与 {@link Agreement#VERSION} 比较，小于即需重新确认。
     * <p>放在这里而不是 ConfigV2：协议是设备级状态，与账号无关，删账号不该导致重新弹窗。
     * <p>⚠ 本文件位于公共目录，用户可手改；不做加密、不绑定安装标识——源码开源的前提下
     * 那类「防伪」只增加维护与阅读成本，不改变结果。
     */
    private Integer agreementVersion = 0;
    /** 同意时间戳（毫秒），仅本机记录、不上传，用于日后核对「同意的是哪一版、什么时候」 */
    private Long agreementAcceptedAt = 0L;

    public Boolean getNewRpc() {
        return newRpc;
    }

    public void setNewRpc(Boolean value) {
        newRpc = value;
    }

    public Boolean getSliderMode() {
        return sliderMode;
    }

    public void setSliderMode(Boolean value) {
        sliderMode = value;
    }

    public Boolean getShowToast() {
        return showToast;
    }

    public void setShowToast(Boolean value) {
        showToast = value;
    }

    public Integer getToastOffsetY() {
        return toastOffsetY;
    }

    public void setToastOffsetY(Integer value) {
        toastOffsetY = value;
    }

    public Boolean getKeepWifiOnWake() {
        return keepWifiOnWake;
    }

    public void setKeepWifiOnWake(Boolean value) {
        keepWifiOnWake = value;
    }

    public Boolean getSeckillAlarmClock() {
        return seckillAlarmClock;
    }

    public void setSeckillAlarmClock(Boolean value) {
        seckillAlarmClock = value;
    }

    public Boolean getKeepAliveForeground() {
        return keepAliveForeground;
    }

    public void setKeepAliveForeground(Boolean value) {
        keepAliveForeground = value;
    }

    public Boolean getJankTrace() {
        return jankTrace;
    }

    public void setJankTrace(Boolean value) {
        jankTrace = value;
    }

    public Integer getGovernanceBudgetScale() {
        return governanceBudgetScale;
    }

    public void setGovernanceBudgetScale(Integer value) {
        governanceBudgetScale = value;
    }

    public Boolean getEnableOnGoing() {
        return enableOnGoing;
    }

    public void setEnableOnGoing(Boolean value) {
        enableOnGoing = value;
    }

    public Boolean getCloseCaptchaDialog() {
        return closeCaptchaDialog;
    }

    public void setCloseCaptchaDialog(Boolean value) {
        closeCaptchaDialog = value;
    }

    public Boolean getLogViewByRun() {
        return logViewByRun;
    }

    public void setLogViewByRun(Boolean value) {
        logViewByRun = value;
    }

    /** 日志详略：默认详细（给术语加上白话说明），关闭后只显示原始短句。 */
    public Boolean getLogVerboseDetail() {
        return logVerboseDetail;
    }

    public void setLogVerboseDetail(Boolean value) {
        logVerboseDetail = value;
    }

    public Boolean getLogAutoFollow() { return logAutoFollow; }
    public void setLogAutoFollow(Boolean value) { logAutoFollow = value; }

    public Boolean getLanguageSimplifiedChinese() {
        return languageSimplifiedChinese;
    }

    public void setLanguageSimplifiedChinese(Boolean value) {
        languageSimplifiedChinese = value;
    }

    public Boolean getDarkMode() {
        return darkMode;
    }

    public void setDarkMode(Boolean value) {
        darkMode = value;
    }

    public Boolean getFollowSystem() {
        return followSystem;
    }

    public void setFollowSystem(Boolean value) {
        followSystem = value;
    }

    public Boolean getEnableForestLog() { return enableForestLog; }
    public void setEnableForestLog(Boolean value) { enableForestLog = value; }

    public Boolean getEnableGoldenBeansLog() { return enableGoldenBeansLog; }
    public void setEnableGoldenBeansLog(Boolean value) { enableGoldenBeansLog = value; }

    public Boolean getEnableFarmLog() { return enableFarmLog; }
    public void setEnableFarmLog(Boolean value) { enableFarmLog = value; }

    public Boolean getEnableOtherLog() { return enableOtherLog; }
    public void setEnableOtherLog(Boolean value) { enableOtherLog = value; }

    public Boolean getEnableInfoLog() { return enableInfoLog; }
    public void setEnableInfoLog(Boolean value) { enableInfoLog = value; }

    public Boolean getEnableDebugLog() { return enableDebugLog; }
    public void setEnableDebugLog(Boolean value) { enableDebugLog = value; }

    public Boolean getGameAutoCapture() { return gameAutoCapture; }
    public void setGameAutoCapture(Boolean value) { gameAutoCapture = value; }

    public Boolean getGameCaptureActive() { return gameCaptureActive; }
    public void setGameCaptureActive(Boolean value) { gameCaptureActive = value; }

    public Boolean getEnableViewErrorLog() { return enableViewErrorLog; }
    public void setEnableViewErrorLog(Boolean value) { enableViewErrorLog = value; }

    public Boolean getEnableViewRuntimeLog() { return enableViewRuntimeLog; }
    public void setEnableViewRuntimeLog(Boolean value) { enableViewRuntimeLog = value; }

    public Integer getLogKeepDays() { return logKeepDays; }
    public void setLogKeepDays(Integer value) { logKeepDays = value; }

    public Integer getLogMaxEntries() { return logMaxEntries; }
    public void setLogMaxEntries(Integer value) { logMaxEntries = value; }

    public String getLogTabOrder() { return logTabOrder; }
    public void setLogTabOrder(String value) { logTabOrder = value; }

    public boolean isModuleLogEnabled(String code) {
        Boolean value = moduleLogFlags == null ? null : moduleLogFlags.get(code);
        return value == null || value;
    }

    public void setModuleLogEnabled(String code, boolean enabled) {
        if (moduleLogFlags == null) {
            moduleLogFlags = new java.util.HashMap<>();
        }
        moduleLogFlags.put(code, enabled);
    }

    public Boolean getBlacklistResetEnabled() { return blacklistResetEnabled; }
    public void setBlacklistResetEnabled(Boolean value) {
        blacklistResetEnabled = value;
        if (!Boolean.TRUE.equals(value)) {
            blacklistResetNextAt = 0L;
        }
    }

    public Integer getBlacklistResetDays() { return blacklistResetDays; }
    public void setBlacklistResetDays(Integer value) { blacklistResetDays = value; }

    public Long getBlacklistResetNextAt() { return blacklistResetNextAt; }
    public void setBlacklistResetNextAt(Long value) { blacklistResetNextAt = value; }

    /** 从当前时间重新计算周期后的 00:00；1 天即下一个午夜，最长 30 天。 */
    public void scheduleBlacklistResetFromNow() {
        int days = blacklistResetDays == null ? 1 : Math.max(1, Math.min(30, blacklistResetDays));
        blacklistResetDays = days;
        Calendar next = Calendar.getInstance();
        next.add(Calendar.DAY_OF_MONTH, days);
        next.set(Calendar.HOUR_OF_DAY, 0);
        next.set(Calendar.MINUTE, 0);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        blacklistResetNextAt = next.getTimeInMillis();
    }

    public Boolean getBatteryPerm() { return batteryPerm; }
    public void setBatteryPerm(Boolean value) { batteryPerm = value; }

    public Boolean getWakeScreenOnNetworkFail() { return wakeScreenOnNetworkFail; }
    public void setWakeScreenOnNetworkFail(Boolean value) { wakeScreenOnNetworkFail = value; }

    // 云备份字段的显式访问器：Kotlin 侧看不到 Lombok 生成的方法，界面读写必须走这里
    public Boolean getCloudBackupEnabled() { return cloudBackupEnabled; }
    public void setCloudBackupEnabled(Boolean value) { cloudBackupEnabled = value; }

    public Boolean getCloudBackupAfterTask() { return cloudBackupAfterTask; }
    public void setCloudBackupAfterTask(Boolean value) { cloudBackupAfterTask = value; }

    public String getCloudBackupUrl() { return cloudBackupUrl; }
    public void setCloudBackupUrl(String value) { cloudBackupUrl = value; }

    public String getCloudBackupUsername() { return cloudBackupUsername; }
    public void setCloudBackupUsername(String value) { cloudBackupUsername = value; }

    public String getCloudBackupPassword() { return cloudBackupPassword; }
    public void setCloudBackupPassword(String value) { cloudBackupPassword = value; }

    public String getCloudBackupRemoteDir() { return cloudBackupRemoteDir; }
    public void setCloudBackupRemoteDir(String value) { cloudBackupRemoteDir = value; }

    public String getCloudBackupDailyTime() { return cloudBackupDailyTime; }
    public void setCloudBackupDailyTime(String value) { cloudBackupDailyTime = value; }

    public Boolean getCloudBackupScheduledEnabled() { return cloudBackupScheduledEnabled; }
    public void setCloudBackupScheduledEnabled(Boolean value) { cloudBackupScheduledEnabled = value; }

    public String getCloudBackupDeviceName() { return cloudBackupDeviceName; }
    public void setCloudBackupDeviceName(String value) { cloudBackupDeviceName = value; }

    public Integer getCloudBackupKeepCount() { return cloudBackupKeepCount; }
    public void setCloudBackupKeepCount(Integer value) { cloudBackupKeepCount = value; }

    public Boolean getCloudBackupGlobalConfig() { return cloudBackupGlobalConfig; }
    public void setCloudBackupGlobalConfig(Boolean value) { cloudBackupGlobalConfig = value; }

    public Boolean getCloudBackupAccountConfig() { return cloudBackupAccountConfig; }
    public void setCloudBackupAccountConfig(Boolean value) { cloudBackupAccountConfig = value; }

    public java.util.Map<String, Boolean> getCloudBackupAccountSelection() { return cloudBackupAccountSelection; }
    public void setCloudBackupAccountSelection(java.util.Map<String, Boolean> value) {
        cloudBackupAccountSelection = value == null ? new java.util.HashMap<>() : value;
    }

    public Boolean getCloudBackupBlacklist() { return cloudBackupBlacklist; }
    public void setCloudBackupBlacklist(Boolean value) { cloudBackupBlacklist = value; }

    public Boolean getCloudBackupWebdavSettings() { return cloudBackupWebdavSettings; }
    public void setCloudBackupWebdavSettings(Boolean value) { cloudBackupWebdavSettings = value; }

    public Boolean getCloudBackupTaskConfig() { return cloudBackupTaskConfig; }
    public void setCloudBackupTaskConfig(Boolean value) { cloudBackupTaskConfig = value; }

    public Boolean getCloudBackupStatistics() { return cloudBackupStatistics; }
    public void setCloudBackupStatistics(Boolean value) { cloudBackupStatistics = value; }

    public Boolean getCloudBackupTrend() { return cloudBackupTrend; }
    public void setCloudBackupTrend(Boolean value) { cloudBackupTrend = value; }

    public Long getCloudBackupLastAt() { return cloudBackupLastAt; }
    public void setCloudBackupLastAt(Long value) { cloudBackupLastAt = value; }

    public Boolean getCloudBackupLastSuccess() { return cloudBackupLastSuccess; }
    public void setCloudBackupLastSuccess(Boolean value) { cloudBackupLastSuccess = value; }

    public String getCloudBackupLastMessage() { return cloudBackupLastMessage; }
    public void setCloudBackupLastMessage(String value) { cloudBackupLastMessage = value; }

    public static Boolean save() {
        if (loadFailed) {
            // 上次加载失败，内存只是默认值：写盘会把用户配置整份固化，拒绝
            Log.i(TAG, "上次APP配置加载失败，本次不写盘");
            return false;
        }
        return FileUtil.write2File(toSaveStr(), new File(APP_CONFIG_DIRECTORY_FILE, "appConfig.json"));
    }

    /**
     * 各账号的配置模式：值为 "global" 表示该账号使用全局配置（账号配置 + 全局覆盖层）。
     * <p>没记录的账号沿用账号独立配置，行为与之前一致。
     */
    private java.util.Map<String, String> accountConfigModes = new java.util.HashMap<>();

    public java.util.Map<String, String> getAccountConfigModes() { return accountConfigModes; }
    public void setAccountConfigModes(java.util.Map<String, String> value) { accountConfigModes = value; }

    /** 该账号是否启用全局配置模式；空 userId（默认模板）不参与判定 */
    public static boolean isGlobalConfigMode(String userId) {
        try {
            if (userId == null || userId.isEmpty()) {
                return false;
            }
            java.util.Map<String, String> modes = INSTANCE.getAccountConfigModes();
            return modes != null && "global".equalsIgnoreCase(modes.get(userId));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 设置某账号是否使用全局配置；返回是否真正写盘成功，调用方据此回滚界面开关 */
    public static boolean setGlobalConfigMode(String userId, boolean global) {
        if (userId == null || userId.isEmpty()) {
            return false;
        }
        java.util.Map<String, String> modes = INSTANCE.getAccountConfigModes();
        if (modes == null) {
            modes = new java.util.HashMap<>();
            INSTANCE.setAccountConfigModes(modes);
        }
        if (global) {
            modes.put(userId, "global");
        } else {
            modes.remove(userId);
        }
        return save();
    }

    /** 上次 load 是否解析失败；调用方据此判断能否走 {@link #forceSave()} */
    public static boolean isLoadFailed() {
        return loadFailed;
    }

    /**
     * 忽略「上次加载失败」强制写盘，只在用户明确操作后必须落盘的场景使用（当前仅协议同意）。
     * <p>常规 {@link #save()} 会拒绝写盘以保护用户配置；但协议页若因此永远写不进去，
     * 用户就被锁死在门禁页、只能手动删文件。这里先写临时文件，再把损坏的旧文件改名备份，
     * 最后替换——任一步失败都不会动到原文件。
     *
     * @return 是否写盘成功
     */
    public static synchronized Boolean forceSave() {
        File target = new File(APP_CONFIG_DIRECTORY_FILE, "appConfig.json");
        File temp = new File(APP_CONFIG_DIRECTORY_FILE, "appConfig.json.tmp");
        if (!Boolean.TRUE.equals(FileUtil.write2File(toSaveStr(), temp))) {
            Log.i(TAG, "强制写盘失败：临时文件未写入");
            return false;
        }
        if (target.exists()) {
            File backup = new File(APP_CONFIG_DIRECTORY_FILE, "appConfig.corrupt-" + System.currentTimeMillis() + ".json");
            if (!target.renameTo(backup)) {
                temp.delete();
                Log.i(TAG, "强制写盘失败：损坏配置无法备份");
                return false;
            }
            Log.i(TAG, "损坏配置已备份为 " + backup.getName());
        }
        if (!temp.renameTo(target)) {
            Log.i(TAG, "强制写盘失败：临时文件替换失败");
            return false;
        }
        loadFailed = false;
        return true;
    }

    public static synchronized AppConfig load() {
        File appConfigFile = new File(APP_CONFIG_DIRECTORY_FILE, "appConfig.json");
        // 清掉上次被中断的原子写临时文件（配置根/账号/*.tmp*），避免目录里越攒越多 0 字节垃圾
        FileUtil.cleanupStaleTempFiles(APP_CONFIG_DIRECTORY_FILE, 24L * 60 * 60 * 1000, 2);
        loadFailed = false;
        try {
            if (appConfigFile.exists()) {
                String json = FileUtil.readFromFile(appConfigFile);
                JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                migrateLegacyCloudBackup(json);
                // 注意：必须先加载文件再打印日志，否则开关判断仍取默认值 true，
                // 导致「运行日志已关闭」时启动进程仍写入加载日志
                if (!loadLogged) {
                    loadLogged = true;
                    // 跨进程去重：宿主有多个进程，各自 load 一次，原实现每进程写一条（一天 180+ 条）。
                    // 用配置内容指纹落盘判断，只有首次加载或配置真的变了才记一条。
                    File markFile = new File(APP_CONFIG_DIRECTORY_FILE, "appConfig.loadmark");
                    String mark = Integer.toHexString(json.hashCode()) + ":" + json.length();
                    String lastMark = markFile.exists() ? FileUtil.readFromFile(markFile) : null;
                    if (!mark.equals(lastMark)) {
                        Log.i("加载APP配置");
                        if (!WriteResultPolicy.isSaved(FileUtil.write2File(mark, markFile))) {
                            Log.err(TAG, WriteResultPolicy.failedText("APP配置加载标记"));
                        }
                    }
                }
                // load 只读：写回会触发子进程 FileObserver 的 MOVED_TO/CLOSE_WRITE，
                // 再次 load 并写回，形成持续 I/O 风暴。迁移结果由后续显式保存落盘。
            } else {
                unload();
                Log.i(TAG, "初始APP配置");
                if (!WriteResultPolicy.isSaved(FileUtil.write2File(toSaveStr(), appConfigFile))) {
                    Log.err(TAG, WriteResultPolicy.failedText("初始APP配置"));
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            // 解析失败只回落默认值、绝不写盘：瞬时 IO 抖动或半份文件不该把用户配置整份重置
            Log.i(TAG, "解析APP配置失败，本次使用默认值（不写盘）");
            loadFailed = true;
            unload();
        }
        // 把用户配置的每日请求上限倍率同步到治理层，注入进程与模块 App 各自 load 后即时生效
        io.github.daqinshihuang.sesame.util.GovernancePolicy.setBudgetScalePercent(
                INSTANCE.getGovernanceBudgetScale() == null ? 100 : INSTANCE.getGovernanceBudgetScale());
        INSTANCE.setInit(true);
        return INSTANCE;
    }

    /**
     * 旧配置迁移：早期只有 cloudBackupTaskConfig 一个粗粒度开关，
     * 新版本拆成全局配置 / 账号配置 / 黑名单列表三项，旧文件里没有新字段时沿用旧值。
     */
    private static void migrateLegacyCloudBackup(String json) {
        try {
            com.fasterxml.jackson.databind.JsonNode root = JsonUtil.copyMapper().readTree(json);
            if (root == null || !root.isObject()) {
                return;
            }
            boolean legacyTaskConfig = !Boolean.FALSE.equals(INSTANCE.getCloudBackupTaskConfig());
            if (!root.has("cloudBackupGlobalConfig")) {
                INSTANCE.setCloudBackupGlobalConfig(legacyTaskConfig);
            }
            if (!root.has("cloudBackupAccountConfig")) {
                INSTANCE.setCloudBackupAccountConfig(legacyTaskConfig);
            }
            if (!root.has("cloudBackupBlacklist")) {
                INSTANCE.setCloudBackupBlacklist(legacyTaskConfig);
            }
            if (!root.has("cloudBackupScheduledEnabled")) {
                INSTANCE.setCloudBackupScheduledEnabled(true);
            }
            if (!root.has("cloudBackupDeviceName")) {
                INSTANCE.setCloudBackupDeviceName("");
            }
            if (!root.has("cloudBackupKeepCount")) {
                INSTANCE.setCloudBackupKeepCount(0);
            }
            if (!root.has("cloudBackupAccountSelection")) {
                INSTANCE.setCloudBackupAccountSelection(new java.util.HashMap<>());
            }
            if (!root.has("cloudBackupWebdavSettings")) {
                INSTANCE.setCloudBackupWebdavSettings(false);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + " migrateLegacyCloudBackup", t);
        }
    }

    public static synchronized void unload() {
        try {
            JsonUtil.copyMapper().updateValue(INSTANCE, new AppConfig());
        } catch (JsonMappingException e) {
            Log.printStackTrace(TAG, e);
        }
    }

    public static String toSaveStr() {
        return JsonUtil.toFormatJsonString(INSTANCE);
    }

}