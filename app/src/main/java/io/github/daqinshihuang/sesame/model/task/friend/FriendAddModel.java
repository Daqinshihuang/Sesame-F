package io.github.daqinshihuang.sesame.model.task.friend;

import java.util.Calendar;
import java.util.LinkedHashSet;

import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectOneModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.StringModelField;
import io.github.daqinshihuang.sesame.entity.CustomOption;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.model.task.antForest.AntForestRpcCall;
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

/**
 * 自动加好友：从好友推荐、群聊成员、AI 摸鱼、1v1、PK 榜里抓取陌生用户 ID，按控制阀逐个发送好友申请。
 *
 * <p>频率与过滤规则：
 * <ul>
 *   <li>加好友间隔为固定分钟数，0 表示连续处理，默认 10 分钟；</li>
 *   <li>候选池未加完之前不重复添加同一个人（跨天也会记住最近试过的人）；</li>
 *   <li>四个过滤开关：无头像、未实名、有森林保护罩、森林总能量低于阈值；</li>
 *   <li>群好友来源：可抓取自己所在的所有群，并勾选允许从哪里加人。</li>
 * </ul>
 *
 * <p>所有阈值都在设置页用滑杆/多选调节。不绕过 1009 风控，只按控制阀暂停或停止。
 */
public class FriendAddModel extends ModelTask {

    private static final String TAG = "FriendAddModel";

    /** 预置的打招呼文案：页面上只显示这一串，用户可以用 | 自己增删。 */
    public static final String DEFAULT_GREETINGS =
            "捕获一只同类，申请入伙～|冒昧冒泡，想解锁你的好友列表|莫名眼缘，想来认识下你|"
                    + "前来串门，可否有幸成为列表好友|捕捉有趣灵魂，前来组队交友|人海相逢，浅浅打个招呼";

    private BooleanModelField sourcePk;
    private BooleanModelField sourcePvp;
    private BooleanModelField sourceFish;
    private BooleanModelField sourceGroup;
    /**
     * 除群好友以外的所有来源（好友推荐 / 庄园排行 / 海洋排行 / 摆摊排行 / 甜品大战排行）合并成一个开关。
     * 页面上只留这一个，避免一排长得一样的开关把页面撑乱；采集逻辑仍然分别去调各自的接口。
     */
    private BooleanModelField sourceOther;
    /** 手机号 / 支付宝账号搜索加人（读 friendAddPhones.txt） */
    private BooleanModelField sourcePhoneSearch;
    /** 通讯录好友：拿手机号去搜，命中的人进候选池（手机号来源，页面最下面单独一块） */
    private BooleanModelField sourceContacts;
    /** 只搜索不加好友：命中的账号只进备用池，不发送申请 */
    private BooleanModelField contactsSearchOnly;
    /** 只加常用：一个手机号有多个账号时只取 marked active 的那个 */
    private BooleanModelField contactsCommonOnly;
    /** 手机号码前缀开关：通讯录来源是否包含「前缀生成的那 1000 个号码」 */
    private BooleanModelField contactPrefixEnabled;
    /** 8 位手机号前缀，如 13980853 */
    private StringModelField contactPrefix;
    private io.github.daqinshihuang.sesame.data.modelFieldExt.TextModelField.ReadOnlyTextModelField contactsStats;
    private SelectModelField groupList;
    private StringModelField greetingTemplates;
    private IntegerModelField startHour;
    private IntegerModelField failPauseMin;
    private IntegerModelField maxFailPerDay;
    private IntegerModelField intervalMaxMin;
    private IntegerModelField dailyLimit;
    private BooleanModelField filterNoAvatar;
    private BooleanModelField filterNotRealName;
    private BooleanModelField filterProtected;
    private BooleanModelField filterNoGender;
    private SelectOneModelField targetGender;
    private IntegerModelField minForestEnergy;

    @Override
    public String getName() {
        return "自动加好友";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.FRIEND;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();

        // ———— 来源 ————
        // 每个来源都是独立开关：开哪个就只加哪个池子，关掉的一律不抓。
        // 「好友推荐 / 庄园排行 / 海洋排行 / 摆摊排行 / 甜品大战排行」全部并入「其他功能好友」，
        // 页面上不再逐个列出，避免一长串同类开关。
        modelFields.addField(sourceGroup = new BooleanModelField(
                "sourceGroup", "来源：群好友(需先刷新群列表)", false));
        modelFields.addField(groupList = new SelectModelField(
                "groupList", "群好友 | 选择允许加人的群", new LinkedHashSet<>(),
                FriendGroupRpcCall::listGroups));
        modelFields.addField(sourceFish = new BooleanModelField("sourceFish", "来源：AI摸鱼", true));
        modelFields.addField(sourcePvp = new BooleanModelField("sourcePvp", "来源：1v1", true));
        modelFields.addField(sourcePk = new BooleanModelField("sourcePk", "来源：PK榜", true));
        modelFields.addField(sourceOther = new BooleanModelField(
                "sourceOther", "来源：其他功能好友", true)
                .setDescription("好友推荐 + 蚂蚁庄园排行榜 + 蚂蚁海洋排行榜 + 摆摊排行榜 + 甜品大战排行榜，" +
                        "一并开启或关闭；默认开启"));

        // ———— 打招呼文案 ————
        modelFields.addField(greetingTemplates = new StringModelField(
                "greetingTemplates", "加好友打招呼文案", DEFAULT_GREETINGS)
                .setDescription("前面会自动加「我是你的昵称，」，后面随机取一条。多条用 | 分隔，" +
                        "建议每条 12~20 个字、总共不超过 4 条；留空则只发「我是昵称，」"));

        // ———— 频率控制 ————
        modelFields.addField(startHour = new IntegerModelField(
                "startHour", "每天从几点开始加(0=不限制)", 0, 0, 23));
        modelFields.addField(intervalMaxMin = new IntegerModelField(
                "intervalMaxMin", "加好友固定间隔(分钟，0=连续加)", 10, 0, 1440)
                .setDescription("设成几就固定每几分钟加一个；0 表示不加等待，一直加到今日上限或候选用完为止"));
        modelFields.addField(dailyLimit = new IntegerModelField(
                "dailyLimit", "每天最多尝试(人)", 40, 1, 200));
        modelFields.addField(failPauseMin = new IntegerModelField(
                "failPauseMin", "失败后暂停(分钟)", 2, 1, 10));
        modelFields.addField(maxFailPerDay = new IntegerModelField(
                "maxFailPerDay", "当日失败达到(次)停止", 5, 1, 10));

        // ———— 发送前的条件 ————
        modelFields.addField(filterNoAvatar = new BooleanModelField(
                "filterNoAvatar", "不加无头像的好友", true));
        modelFields.addField(filterNotRealName = new BooleanModelField(
                "filterNotRealName", "不加未实名认证的好友(群好友不判定)", false));
        modelFields.addField(filterProtected = new BooleanModelField(
                "filterProtected", "不加森林有保护罩的好友", false));
        modelFields.addField(filterNoGender = new BooleanModelField(
                "filterNoGender", "不加性别未公开的好友", false));
        modelFields.addField(targetGender = new SelectOneModelField(
                "targetGender", "只加指定性别", "0", buildGenderOptions())
                .setDescription("不限：性别什么都加；男/女：只加对应性别，资料页没公开性别的也会被跳过"));
        modelFields.addField(minForestEnergy = new IntegerModelField(
                "minForestEnergy", "对方森林总能量低于(克)不加(0=不限)", 0, 0, 200000));

        // ———— 手机号 / 通讯录补充（按用户要求单独列在页面最下面） ————
        // 这一整块的作用只有一个：前面几个来源都抓不到人的时候，用手机号去「添加朋友」里搜人，
        // 搜到的存下来，主池不够时补进去。它不参与前面那些现成 ID 的采集。
        modelFields.addField(new io.github.daqinshihuang.sesame.data.modelFieldExt.TextModelField.ReadOnlyTextModelField(
                "contactsSectionTitle", "———— 手机号 / 通讯录补充 ————", "放在最下面：只用手机号去搜人，补前面好友池的缺口"));
        modelFields.addField(sourcePhoneSearch = new BooleanModelField(
                "sourcePhoneSearch", "手机号搜索 | 指定号码", false)
                .setDescription("读数据目录下的 friendAddPhones.txt，一行一个手机号或支付宝账号；" +
                        "# 开头是注释，也支持「号码,备注」写法。每轮最多拿 300 个号去搜。"));
        modelFields.addField(contactsStats = new io.github.daqinshihuang.sesame.data.modelFieldExt.TextModelField.ReadOnlyTextModelField(
                "contactsStats", "通讯录当前状态", "导入、生成或清空后刷新当前账号统计"));
        modelFields.addField(sourceContacts = new BooleanModelField(
                "sourceContacts", "通讯录好友（手机号搜人）", false)
                .setDescription("拿通讯录里的手机号逐个去搜索，搜到就加成好友；搜不到的直接跳过"));
        modelFields.addField(contactsSearchOnly = new BooleanModelField(
                "contactsSearchOnly", "只搜索不加好友", false)
                .setDescription("打开后只把搜到的账号存进备用池，不发送申请；" +
                        "等前面的好友池不够用时再自动拿来补"));
        modelFields.addField(contactsCommonOnly = new BooleanModelField(
                "contactsCommonOnly", "只加常用账号", false)
                .setDescription("一个手机号挂了多个支付宝账号时，只加支付宝标记为常用的那个；" +
                        "没有常用标记时退回第一个"));
        modelFields.addField(contactPrefixEnabled = new BooleanModelField(
                "contactPrefixEnabled", "使用手机号码前缀生成的号码", false)
                .setDescription("打开后，通讯录来源除导入的号码外，还会用「开始生成通讯录」生成的那 1000 个号码去搜"));
        modelFields.addField(contactPrefix = new StringModelField(
                "contactPrefix", "手机号码前缀(前 8 位)", "13980853")
                .setDescription("例如填 13980853，生成时自动补 000~999，凑成 13980853000 ~ 13980853999"));
        modelFields.addField(new io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField(
                "contactsImport", "导入通讯录（TXT，一行一个手机号）", this::doImportContacts));
        modelFields.addField(new io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField(
                "contactsGenerate", "开始生成通讯录（前缀 + 000~999）", this::doGenerateContacts));
        modelFields.addField(new io.github.daqinshihuang.sesame.data.modelFieldExt.EmptyModelField(
                "contactsClear", "清空通讯录（备用池保留）", this::doClearContacts));
        return modelFields;
    }

    /** 导入通讯录：把 Download 下的 TXT 合并进数据目录，导入完把状态刷一下。 */
    private void doImportContacts() {
        String msg = FriendAddRunner.importContacts();
        refreshContactsStats(msg);
    }

    private void doGenerateContacts() {
        String msg = FriendAddRunner.generateContacts(contactPrefix.getValue());
        refreshContactsStats(msg);
    }

    private void doClearContacts() {
        String msg = FriendAddRunner.clearContacts();
        refreshContactsStats(msg);
    }

    /** 按钮执行完：把结果弹出来，并把「通讯录当前状态」那一行改成最新数字。 */
    private void refreshContactsStats(String msg) {
        try {
            if (contactsStats != null) {
                contactsStats.setObjectValue(FriendAddRunner.contactsSummary());
            }
            android.content.Context ctx = io.github.daqinshihuang.sesame.data.ViewAppInfo.getContext();
            if (ctx != null) {
                io.github.daqinshihuang.sesame.util.ToastUtil.show(ctx, msg);
            }
            Log.record("自动加好友📇" + msg);
        } catch (Throwable t) {
            Log.err(TAG, "refreshContactsStats err:", t);
        }
    }

    private static java.util.List<CustomOption> buildGenderOptions() {
        java.util.List<CustomOption> list = new java.util.ArrayList<>();
        list.add(new CustomOption("0", "不限"));
        list.add(new CustomOption("1", "男"));
        list.add(new CustomOption("2", "女"));
        return list;
    }

    @Override
    public void boot(ClassLoader classLoader) {
        super.boot(classLoader);
        // 森林模块关闭时也能独立查询 PK 榜 / 1v1
        AntForestRpcCall.init();
        // 打开「调试日志」时，即使自动加好友关闭也挂上参数捕获钩子（只捕获加好友，不影响其他 RPC）
        FriendAddRunner.ensureCaptureHook();
    }

    @Override
    public Boolean check() {
        return true;
    }

    @Override
    public void run() {
        if (!isEnable()) {
            return;
        }
        try {
            int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            int start = startHour.getValue() == null ? 0 : startHour.getValue();
            if (start > 0 && hour < start) {
                Log.record("自动加好友⏰未到开始时间(" + start + "点)，当前" + hour + "点，本轮跳过");
                return;
            }
            String selfId = UserIdMap.getCurrentUid();
            if (selfId == null || selfId.isEmpty()) {
                Log.record("自动加好友⏭当前账号未识别，跳过");
                return;
            }

            // 2026-12-09：执行前用磁盘上的账号配置校正一遍开关。
            // 实测支付宝进程会一直持有启动时加载的旧字段值（在设置页关掉的「群好友」仍然在跑），
            // 这里以磁盘为准覆盖一次，保证"界面上关掉就不再抓"。
            syncSwitchesFromDisk(selfId);

            FriendAddRunner.Options options = new FriendAddRunner.Options();
            // 五个排行榜 + 好友推荐合并成「其他功能好友」：开就一起抓，关就一个都不抓。
            boolean other = Boolean.TRUE.equals(sourceOther.getValue());
            options.sourceRecommend = other;
            options.sourceGroup = Boolean.TRUE.equals(sourceGroup.getValue());
            options.sourceFish = Boolean.TRUE.equals(sourceFish.getValue());
            options.sourcePvp = Boolean.TRUE.equals(sourcePvp.getValue());
            options.sourcePk = Boolean.TRUE.equals(sourcePk.getValue());
            options.sourceFarm = other;
            options.sourceOceanRank = other;
            options.sourceStall = other;
            options.sourceDessert = other;
            options.sourcePhoneSearch = Boolean.TRUE.equals(sourcePhoneSearch.getValue());
            options.sourceContacts = Boolean.TRUE.equals(sourceContacts.getValue());
            options.contactsSearchOnly = Boolean.TRUE.equals(contactsSearchOnly.getValue());
            options.contactsCommonOnly = Boolean.TRUE.equals(contactsCommonOnly.getValue());
            options.contactPrefixEnabled = Boolean.TRUE.equals(contactPrefixEnabled.getValue());
            options.contactPrefix = contactPrefix.getValue();
            options.groupIds = groupList.getValue();
            options.intervalMaxMin = intValue(intervalMaxMin, 10);
            options.dailyLimit = intValue(dailyLimit, 40);
            options.failPauseMin = intValue(failPauseMin, 2);
            options.maxFailPerDay = intValue(maxFailPerDay, 5);
            options.filterNoAvatar = Boolean.TRUE.equals(filterNoAvatar.getValue());
            options.filterNotRealName = Boolean.TRUE.equals(filterNotRealName.getValue());
            options.filterProtected = Boolean.TRUE.equals(filterProtected.getValue());
            options.filterNoGender = Boolean.TRUE.equals(filterNoGender.getValue());
            options.targetGender = parseGender(targetGender.getValue());
            options.minForestEnergy = intValue(minForestEnergy, 0);
            options.selfId = selfId;
            options.greetingTemplates = greetingTemplates.getValue();

            // 把本轮真正生效的来源开关打出来：配置有「账号配置 + 全局覆盖」两层，
            // 开关和实际抓取对不上时，看这一行就能判断是配置没生效还是代码没判断。
            Log.record("自动加好友⚙️来源：群好友=" + (options.sourceGroup ? "开" : "关")
                    + "(已选群 " + options.groupIds.size() + " 个)"
                    + "、AI摸鱼=" + (options.sourceFish ? "开" : "关")
                    + "、1v1=" + (options.sourcePvp ? "开" : "关")
                    + "、PK榜=" + (options.sourcePk ? "开" : "关")
                    + "、其他功能好友=" + (other ? "开" : "关")
                    + "、手机号搜索=" + (options.sourcePhoneSearch ? "开" : "关")
                    + "、通讯录=" + (options.sourceContacts
                    ? "开" + (options.contactsSearchOnly ? "/只搜索" : "") + (options.contactsCommonOnly ? "/只加常用" : "")
                    + (options.contactPrefixEnabled ? "/含前缀号码" : "")
                    : "关")
                    + "，每个固定等 " + options.intervalMaxMin + " 分钟" + (options.intervalMaxMin == 0 ? "（连续加）" : ""));

            FriendAddRunner.run(options);
        } catch (io.github.daqinshihuang.sesame.util.TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "friend add run err:", t);
        }
    }

    private static int intValue(IntegerModelField field, int def) {
        Integer v = field.getValue();
        return v == null ? def : v;
    }

    /** 「只加指定性别」现在是三选一：0=不限 1=男 2=女，值以字符串保存。 */
    private static int parseGender(String value) {
        if ("1".equals(value)) {
            return 1;
        }
        if ("2".equals(value)) {
            return 2;
        }
        return 0;
    }

    /**
     * 用磁盘上的账号配置校正本模块的开关字段。
     *
     * <p>为什么需要这一步：实测支付宝进程会一直持有「启动时」加载的那份字段值。用户在设置页把
     * 「来源：群好友」关掉之后，磁盘文件已经是 false，但运行中的进程仍然是 true，于是出现
     * 「开关关了还在加群好友」。这里在执行前用文件里的值覆盖一次，界面上关掉就真的不再抓。
     *
     * <p>只同步布尔和整数开关，不碰群列表等复杂字段，避免把多选值改坏。
     */
    private void syncSwitchesFromDisk(String selfId) {
        try {
            java.io.File file = FileUtil.getConfigV2File(selfId);
            if (file == null || !file.exists()) {
                return;
            }
            String text = FileUtil.readFromFile(file);
            if (text == null || text.isEmpty()) {
                return;
            }
            org.json.JSONObject root = new org.json.JSONObject(text);
            org.json.JSONObject fields = root.optJSONObject("modelFieldsMap");
            if (fields == null) {
                return;
            }
            org.json.JSONObject model = fields.optJSONObject("FriendAddModel");
            if (model == null) {
                return;
            }
            int changed = 0;
            changed += applyBool(model, "sourceGroup", sourceGroup);
            changed += applyBool(model, "sourceFish", sourceFish);
            changed += applyBool(model, "sourcePvp", sourcePvp);
            changed += applyBool(model, "sourcePk", sourcePk);
            changed += applyBool(model, "sourceOther", sourceOther);
            changed += applyBool(model, "sourcePhoneSearch", sourcePhoneSearch);
            changed += applyBool(model, "sourceContacts", sourceContacts);
            changed += applyBool(model, "contactsSearchOnly", contactsSearchOnly);
            changed += applyBool(model, "contactsCommonOnly", contactsCommonOnly);
            changed += applyBool(model, "contactPrefixEnabled", contactPrefixEnabled);
            changed += applyBool(model, "filterNoAvatar", filterNoAvatar);
            changed += applyBool(model, "filterNotRealName", filterNotRealName);
            changed += applyBool(model, "filterProtected", filterProtected);
            changed += applyBool(model, "filterNoGender", filterNoGender);
            changed += applyInt(model, "startHour", startHour);
            changed += applyInt(model, "intervalMaxMin", intervalMaxMin);
            changed += applyInt(model, "dailyLimit", dailyLimit);
            changed += applyInt(model, "failPauseMin", failPauseMin);
            changed += applyInt(model, "maxFailPerDay", maxFailPerDay);
            changed += applyInt(model, "minForestEnergy", minForestEnergy);
            changed += applyString(model, "targetGender", targetGender);
            changed += applyString(model, "greetingTemplates", greetingTemplates);
            changed += applyString(model, "contactPrefix", contactPrefix);
            if (changed > 0) {
                Log.record("自动加好友🔄已按磁盘配置校正 " + changed + " 个开关");
            }
        } catch (Throwable t) {
            Log.err(TAG, "syncSwitchesFromDisk err:", t);
        }
    }

    private static int applyBool(org.json.JSONObject model, String code,
                                 io.github.daqinshihuang.sesame.data.ModelField<Boolean> field) {
        try {
            org.json.JSONObject node = model.optJSONObject(code);
            if (node == null || !node.has("value")) {
                return 0;
            }
            Object v = node.opt("value");
            if (!(v instanceof Boolean)) {
                return 0;
            }
            if (v.equals(field.getValue())) {
                return 0;
            }
            field.setObjectValue(v);
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int applyInt(org.json.JSONObject model, String code,
                                io.github.daqinshihuang.sesame.data.ModelField<Integer> field) {
        try {
            org.json.JSONObject node = model.optJSONObject(code);
            if (node == null || !node.has("value")) {
                return 0;
            }
            Object v = node.opt("value");
            if (!(v instanceof Number)) {
                return 0;
            }
            Integer nv = ((Number) v).intValue();
            if (nv.equals(field.getValue())) {
                return 0;
            }
            field.setObjectValue(nv);
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int applyString(org.json.JSONObject model, String code,
                                   io.github.daqinshihuang.sesame.data.ModelField<String> field) {
        try {
            org.json.JSONObject node = model.optJSONObject(code);
            if (node == null || !node.has("value")) {
                return 0;
            }
            Object v = node.opt("value");
            if (!(v instanceof String)) {
                return 0;
            }
            if (v.equals(field.getValue())) {
                return 0;
            }
            field.setObjectValue(v);
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }
}
