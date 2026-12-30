package io.github.daqinshihuang.sesame.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.Data;

import io.github.daqinshihuang.sesame.data.modelFieldExt.SelectModelField;
import io.github.daqinshihuang.sesame.data.task.ModelTask;
import io.github.daqinshihuang.sesame.model.normal.base.BaseModel;
import io.github.daqinshihuang.sesame.entity.UserEntity;
import io.github.daqinshihuang.sesame.util.*;
import io.github.daqinshihuang.sesame.util.idMap.UserIdMap;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.daqinshihuang.sesame.entity.KVNode;
import io.github.daqinshihuang.sesame.ui.settings.WriteResultPolicy;

@Data
public class ConfigV2 {

    private static final String TAG = ConfigV2.class.getSimpleName();

    public static final ConfigV2 INSTANCE = new ConfigV2();

    @JsonIgnore
    private boolean init;

    private final Map<String, ModelFields> modelFieldsMap = new ConcurrentHashMap<>();

    /**
     * 最近一次与磁盘同步（load 或 save）后的配置文本。
     * 模块 App 与注入进程各持一份 ConfigV2 快照、都会整份落盘，靠它识别"文件被别的进程改过"。
     */
    @JsonIgnore
    /** 上次同步到的磁盘文本 */
    private static String lastSyncedText;

    /** 上次同步时各字段的值快照（key = modelCode|fieldCode），用于挑出本进程真正改过的字段 */
    @JsonIgnore
    private static final Map<String, String> valueBaseline = new ConcurrentHashMap<>();

    /** 当前加载的是哪个账号的配置 */
    private static String currentUserId;

    public void setModelFieldsMap(Map<String, ModelFields> newModels) {
        modelFieldsMap.clear();
        Map<String, ModelConfig> modelConfigMap = ModelTask.getModelConfigMap();
        if (newModels == null) {
            newModels = new HashMap<>();
        }
        for (ModelConfig modelConfig : modelConfigMap.values()) {
            String modelCode = modelConfig.getCode();
            ModelFields newModelFields = new ModelFields();
            ModelFields configModelFields = modelConfig.getFields();
            ModelFields modelFields = newModels.get(modelCode);
            if (modelFields != null) {
                for (ModelField<?> configModelField : configModelFields.values()) {
                    // 全局字段（切号等）存在公共配置文件里，不进账号配置，也不从账号配置回填
                    if (configModelField instanceof GlobalConfigField) {
                        continue;
                    }
                    ModelField<?> modelField = modelFields.get(configModelField.getCode());
                    try {
                        if (modelField != null) {
                            Object value = modelField.getValue();
                            if (value != null) {
                                configModelField.setObjectValue(value);
                            }
                        } else {
                            /*
                             * 这个分组在磁盘上但缺这个字段（老版本配置、后来新增的字段）：
                             * 字段实例是进程级共享的，上一个账号改过的值会留在这里，
                             * 不复位就会把 A 账号的设置继承给 B 账号并写进 B 的配置文件。
                             */
                            configModelField.reset();
                        }
                    } catch (Exception e) {
                        Log.printStackTrace(e);
                    }
                    newModelFields.addField(configModelField);
                }
            } else {
                for (ModelField<?> configModelField : configModelFields.values()) {
                    if (configModelField instanceof GlobalConfigField) {
                        continue;
                    }
                    /*
                     * 磁盘上没有这个分组时要**显式复位**到默认值：
                     * 字段实例是进程级共享的，上一个账号把值改过之后会留在这里，
                     * 直接沿用就会把 A 账号的设置继承给 B 账号，
                     * 再被写进 B 账号的 config_v2.json 里。
                     */
                    configModelField.reset();
                    newModelFields.addField(configModelField);
                }
            }
            modelFieldsMap.put(modelCode, newModelFields);
        }
    }

    /**
     * 代码里认识的配置键路径（组级 + 字段级，含 {@code modelFieldsMap} 本身），
     * 供「格式化回写」判定区分"数据丢失"与"清掉代码里已删除的废弃键"。
     * 依据是 {@link #setModelFieldsMap} 只保留 ModelConfig 注册过的组与字段。
     */
    @JsonIgnore
    public Set<String> collectKnownFieldPaths() {
        Set<String> paths = new LinkedHashSet<>();
        paths.add("modelFieldsMap");
        for (Map.Entry<String, ModelFields> entry : modelFieldsMap.entrySet()) {
            String groupPath = "modelFieldsMap." + entry.getKey();
            paths.add(groupPath);
            ModelFields modelFields = entry.getValue();
            if (modelFields != null) {
                for (String fieldCode : modelFields.keySet()) {
                    paths.add(groupPath + "." + fieldCode);
                }
            }
        }
        return paths;
    }

    /**
     * 磁盘值与当前代码「必然不同」的字段元数据路径（数值上下限等）。
     * <p>恢复别的版本配置后，磁盘里存的是旧版本的上限（如 maxLimit 200），
     * 而当前代码把上限写死成 219 且不可反序列化覆盖。这类差异不属于用户数据丢失，
     * 若按普通差异处理，每次加载都会判定「不一致」并跳回写，配置永远归一不了。
     */
    @JsonIgnore
    private static Set<String> collectCodeOwnedDiffPaths(String json) {
        Set<String> paths = new LinkedHashSet<>();
        try {
            JsonNode root = JsonUtil.copyMapper().readTree(json);
            JsonNode map = root == null ? null : root.get("modelFieldsMap");
            if (map == null || !map.isObject()) {
                return paths;
            }
            java.util.Iterator<Map.Entry<String, JsonNode>> groups = map.fields();
            while (groups.hasNext()) {
                Map.Entry<String, JsonNode> group = groups.next();
                ModelFields fields = INSTANCE.modelFieldsMap.get(group.getKey());
                if (fields == null || !group.getValue().isObject()) {
                    continue;
                }
                for (Map.Entry<String, JsonNode> fieldNode : iterable(group.getValue())) {
                    ModelField<?> field = fields.get(fieldNode.getKey());
                    if (!(field instanceof io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField)
                            || !fieldNode.getValue().isObject()) {
                        continue;
                    }
                    io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField numberField =
                            (io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField) field;
                    String base = "modelFieldsMap." + group.getKey() + "." + fieldNode.getKey();
                    addIfDifferent(paths, base + ".maxLimit",
                            fieldNode.getValue().get("maxLimit"), numberField.getMaxLimit());
                    addIfDifferent(paths, base + ".minLimit",
                            fieldNode.getValue().get("minLimit"), numberField.getMinLimit());
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return paths;
    }

    private static List<Map.Entry<String, JsonNode>> iterable(JsonNode node) {
        List<Map.Entry<String, JsonNode>> list = new ArrayList<>();
        java.util.Iterator<Map.Entry<String, JsonNode>> it = node.fields();
        while (it.hasNext()) {
            list.add(it.next());
        }
        return list;
    }

    private static void addIfDifferent(Set<String> paths, String path, JsonNode diskValue, Integer codeValue) {
        if (diskValue == null || diskValue.isNull()) {
            return;
        }
        String disk = diskValue.asText();
        if (codeValue == null ? !"null".equals(disk) : !String.valueOf(codeValue).equals(disk)) {
            paths.add(path);
        }
    }

    public Boolean hasModelFields(String modelCode) {
        return modelFieldsMap.containsKey(modelCode);
    }

    public ModelFields getModelFields(String modelCode) {
        return modelFieldsMap.get(modelCode);
    }

    public void removeModelFields(String modelCode) {
        modelFieldsMap.remove(modelCode);
    }

    /*public void addModelFields(String modelCode, ModelFields modelFields) {
        modelFieldsMap.put(modelCode, modelFields);
    }*/

    public Boolean hasModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = modelFieldsMap.get(modelCode);
        if (modelFields == null) {
            return false;
        }
        return modelFields.containsKey(fieldCode);
    }

    /*public ModelField getModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = modelFieldsMap.get(modelCode);
        if (modelFields == null) {
            return null;
        }
        return modelFields.get(fieldCode);
    }*/

    /*public void removeModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = getModelFields(modelCode);
        if (modelFields == null) {
            return;
        }
        modelFields.remove(fieldCode);
    }*/

    /*public Boolean addModelField(String modelCode, ModelField modelField) {
        ModelFields modelFields = getModelFields(modelCode);
        if (modelFields == null) {
            return false;
        }
        modelFields.put(modelCode, modelField);
        return true;
    }*/

    /*@SuppressWarnings("unchecked")
    public <T extends ModelField> T getModelFieldExt(String modelCode, String fieldCode) {
        return (T) getModelField(modelCode, fieldCode);
    }*/

    public static synchronized Boolean isModify(String userId) {
        if (isGlobalPage(userId) || (!StringUtil.isEmpty(userId) && AppConfig.isGlobalConfigMode(userId))) {
            // 全局页/全局模式账号走字段增量保存，直接把改动写进目标文件
            return true;
        }
        String json = null;
        File configV2File;
        if (StringUtil.isEmpty(userId)) {
            configV2File = FileUtil.getDefaultConfigV2File();
        } else {
            configV2File = FileUtil.getConfigV2File(userId);
        }
        if (configV2File.exists()) {
            json = FileUtil.readFromFile(configV2File);
        }
        if (json != null) {
            String formatted = INSTANCE.toSaveStr();
            return formatted == null || !formatted.equals(json);
        }
        return true;
    }

    /** 本进程是否有相对上次同步的字段级改动（供 UI 判断是否需要落盘/提示，不受磁盘未知键影响） */
    public static synchronized boolean hasFieldChanges() {
        return !collectChangedFields().isEmpty();
    }

    public static final String GLOBAL_USER_ID = "global";

    /** 是否全局配置页：该页只编辑全局覆盖层，不编辑任何账号配置 */
    public static boolean isGlobalPage(String userId) {
        return GLOBAL_USER_ID.equals(userId);
    }

    /** 当前已加载配置对应的账号（未加载时为 null），供卸载判断与清理逻辑使用 */
    public static synchronized String getCurrentUserId() {
        return currentUserId;
    }

    public static synchronized Boolean save(String userId, Boolean force) {
        // 全局页只写全局覆盖层，全局模式账号只写本账号增量：
        // 两个文件互不整份覆盖，加载时「账号为底 + 全局覆盖」才不会被反向写脏
        if (isGlobalPage(userId) || (!StringUtil.isEmpty(userId) && AppConfig.isGlobalConfigMode(userId))) {
            if (currentUserId != null && !currentUserId.equals(userId)) {
                Map<String, Object> pending = collectChangedFields();
                load(userId);
                applyChangedFields(pending);
            } else if (currentUserId == null && !INSTANCE.init) {
                load(userId);
            }
            return savePartial(isGlobalPage(userId) ? FileUtil.getGlobalConfigV2File()
                    : FileUtil.getConfigV2File(userId), userId);
        }
        /*
         * 要保存的账号与内存里当前加载的账号不是同一个时，先把目标账号的配置读进来：
         * 否则会把 A 账号的字段值写进 B 账号的 config_v2.json（账号配置互串）。
         * 切号流程里 pause() 用的是 UserIdMap.getCurrentUid()、加载用的是登录账号，
         * 两者在切号瞬间可能不同，正是这个坑的来源。
         *
         * 注意这里不能直接调 load()：load() 内部会 captureBaseline() 把基线清掉，
         * 后面 collectChangedFields() 就会返回空 → 直接 return true → 提示「保存成功」却零字节落盘。
         * 所以改为：先收集本进程的改动 → 读目标账号的配置 → 把改动压回去。
         */
        Map<String, Object> pending = null;
        if (currentUserId != null && !currentUserId.equals(userId)) {
            Log.record("保存配置前切换到目标账号: " + userId);
            pending = collectChangedFields();
            load(userId);
            // load() 覆盖了内存字段，把本进程的改动原样压回去
            applyChangedFields(pending);
        } else if (currentUserId == null && (!INSTANCE.init || !StringUtil.isEmpty(userId))) {
            // 从未加载时直接读目标账号；当前是已加载的默认配置(null)且目标为真实账号时也必须切换。
            // 但默认配置保存自身(null)不能重载，否则刚修改的字段会被磁盘旧值覆盖。
            load(userId);
        }
        // 本进程没有任何字段级改动时直接返回：写盘只会把磁盘上本进程不认识的键整份覆盖丢失
        if (!valueBaseline.isEmpty() && collectChangedFields().isEmpty()) {
            return true;
        }
        if (!force && !isModify(userId)) {
            return true;
        }
        // 磁盘在本进程上次同步之后被别的进程改过时，先把磁盘内容合并进来再落盘
        if (mergeDiskChanges(userId)) {
            // 本进程没有可写内容、磁盘上的是更新版本：跳过写入，别把别人的改动覆盖掉
            return true;
        }
        String json = INSTANCE.toSaveStr();
        // 写盘前固定留一份上一版（覆盖式即时快照），与「每日一次」的滚动备份解耦
        FileUtil.backupConfigV2BeforeWrite(userId);
        FileUtil.backupConfigV2WithRolling(StringUtil.isEmpty(userId) ? "默认" : userId);
        boolean success;
        if (StringUtil.isEmpty(userId)) {
            userId = "默认";
            success = FileUtil.setDefaultConfigV2File(json);
        } else {
            success = FileUtil.setConfigV2File(userId, json);
        }
        
        if (success) {
            lastSyncedText = json;
            captureBaseline();
        }
        
        Log.record("保存配置: " + userId);
        return success;
    }
    
    public static synchronized ConfigV2 load(String userId) {
        String userName = "";
        File configV2File = null;
        Boolean inheritModuleEnabled = null;
        // 模型可能被复用（不再每次销毁重建）：先把字段值全部归零，
        // 磁盘上缺省的键才不会继承上一次加载（可能是别的账号）留下的值
        try {
            Model.resetAllFieldValues();
        } catch (Throwable e) {
            Log.printStackTrace(e);
        }
        // 全局配置页以「默认」为底再叠全局覆盖；全局模式账号以本账号配置为底再叠全局覆盖
        boolean globalOverlay = isGlobalPage(userId)
                || (!StringUtil.isEmpty(userId) && AppConfig.isGlobalConfigMode(userId));
        try {
            if (isGlobalPage(userId)) {
                configV2File = FileUtil.getDefaultConfigV2File();
                userName = "全局配置";
            } else if (StringUtil.isEmpty(userId)) {
                configV2File = FileUtil.getDefaultConfigV2File();
                userName = "默认";
            } else {
                configV2File = FileUtil.getConfigV2File(userId);
                UserEntity userEntity = UserIdMap.get(userId);
                if (userEntity == null) {
                    userName = userId;
                } else {
                    userName = userEntity.getShowName();
                }
            }
            // 切号时新账号的配置是从「默认」模板复制的，模板里往往还是「模块已关闭」；
            // 模块总开关是使用者对所有账号的统一意图，新配置直接沿用上一账号的开关，
            // 否则切号后会立刻提示「芝麻粒已禁用」并停摆，只能强停支付宝再开。
            boolean freshConfig = !configV2File.exists();
            // 新建账号/配置被重建时同样没有历史值：先看本进程当前账号，再看磁盘上的
            // 「默认」模板与其它账号。直接落到代码默认值（关）会让用户看到「芝麻粒-F已禁用」。
            inheritModuleEnabled = freshConfig ? resolveInheritedModuleEnable(userId) : null;
            currentUserId = userId;
            Log.record("加载配置: " + userName);
            if (configV2File.exists()) {
                String json = FileUtil.readFromFile(configV2File);
                migrateLegacyAiConfig(json);
                // 迁移后的文本才是本次真正读进内存的内容，下面所有比较都以它为基准：
                // 用迁移前的原始文本比较时，被迁移删掉的旧键（pvpQuiz / readForest）会被当成
                // 「当前代码不认识的键」，每次加载都提示不一致并跳过格式化回写。
                String migrated = migrateModelConfigJson(json);
                JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(migrated);
                String formatted = INSTANCE.toSaveStr();
                // 全局页/全局模式账号：内存里是叠加了覆盖层的结果，不能回写进底层文件（会把覆盖项固化）
                // 仅缩进/键顺序不同时不回写、不备份：界面与宿主序列化格式不同，
                // 否则每次加载都会反复打印“格式化配置”，但用户数据其实完全没有变化。
                if (!globalOverlay && formatted != null && !formatted.equals(migrated)
                        && !JsonUtil.isSameData(migrated, formatted)) {
                    // 只允许改格式，不允许任何键消失：
                    // 旧逻辑把「当前进程不认识的键」当成废弃键清掉再回写磁盘，
                    // 结果是把新版才有的开关（如助农刮刮卡、游戏中心兑换10元、读书听书）
                    // 直接从配置里删除，用户开过一段时间后又被复位成关闭。
                    // 字段上下限等元数据由代码决定，恢复别版本配置后天然不同，不能据此永久拒绝回写
                    Set<String> knownPaths = null;
                    Set<String> codeOwnedPaths = collectCodeOwnedDiffPaths(migrated);
                    if (!JsonUtil.isRewriteLossless(migrated, formatted, knownPaths, codeOwnedPaths)) {
                        Log.record("配置加载结果与磁盘数据不一致，已跳过格式化回写以免覆盖丢失: " + userName
                                + "（" + JsonUtil.describeRewriteDiff(migrated, formatted, knownPaths, codeOwnedPaths) + "）");
                        List<String> keptKeys = JsonUtil.removedKeys(migrated, formatted);
                        if (!keptKeys.isEmpty()) {
                            Log.record("以下键当前代码未识别，已原样保留不清理: " + userName + " " + keptKeys);
                        }
                    } else {
                        List<String> removedKeys = JsonUtil.removedKeys(migrated, formatted);
                        if (!isModelRegistryReady()) {
                            // 跨天/重载时模型可能还没 boot 完，此时 formatted 里几乎没有模块字段，
                            // 照常回写会把整份配置当「废弃键」清空（00:00 配置被重置的根因）
                            Log.record("模型尚未初始化，跳过格式化回写以免清空配置: " + userName);
                        } else if (removedKeys.size() > MAX_FORMAT_REMOVED_KEYS) {
                            // 正常升级只会淘汰个别字段；成批删除必然是异常，宁可不写盘
                            Log.record("格式化将删除 " + removedKeys.size() + " 个配置键，超过安全阈值，已跳过回写: "
                                    + userName + " " + removedKeys);
                        } else {
                            Log.i(TAG, "格式化配置: " + userName);
                            FileUtil.backupConfigV2WithRolling(userId);
                            if (!WriteResultPolicy.isSaved(FileUtil.write2File(formatted, configV2File))) {
                                Log.err(TAG, WriteResultPolicy.failedText("格式化配置"));
                            }
                            if (!removedKeys.isEmpty()) {
                                Log.record("清理配置里的废弃键: " + userName + " " + removedKeys);
                            }
                        }
                    }
                }
            } else {
                File defaultConfigV2File = FileUtil.getDefaultConfigV2File();
                if (defaultConfigV2File.exists()) {
                    String json = FileUtil.readFromFile(defaultConfigV2File);
                    migrateLegacyAiConfig(json);
                    String migratedJson = migrateModelConfigJson(json);
                    JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(migratedJson);
                    Log.i(TAG, "复制新配置: " + userName);
                    if (!WriteResultPolicy.isSaved(FileUtil.write2File(migratedJson, configV2File))) {
                        Log.err(TAG, WriteResultPolicy.failedText("复制新配置"));
                    }
                } else {
                    INSTANCE.setModelFieldsMap(null);
                    unload();
                    Log.i(TAG, "初始新配置: " + userName);
                    if (!WriteResultPolicy.isSaved(FileUtil.write2File(INSTANCE.toSaveStr(), configV2File))) {
                        Log.err(TAG, WriteResultPolicy.failedText("初始新配置"));
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            if (isGlobalPage(userId)) {
                // 全局页解析失败只影响覆盖层：绝不能回写「默认」文件，否则会清掉默认配置
                Log.record("全局配置解析失败，本次不应用覆盖层");
                INSTANCE.setModelFieldsMap(null);
                unload();
            } else {
            // 覆盖写盘前留一份原文件，避免解析失败后用户配置彻底找不回
            preserveBrokenConfig(configV2File);
            // 解析失败先用滚动备份兜底恢复，恢复不了才重置为默认（原来直接重置，整份配置就没了）
            if (!restoreFromBackup(configV2File, userId)) {
                // 重置前先记下用户已有的模块总开关：代码默认值是「关」，
                // 直接重置会让原本运行中的模块变成「已禁用」。
                if (inheritModuleEnabled == null) {
                    inheritModuleEnabled = resolveInheritedModuleEnable(userId);
                }
                Log.i(TAG, "重置配置: " + userName);
                INSTANCE.setModelFieldsMap(null);
                unload();
                if (configV2File != null) {
                    if (!WriteResultPolicy.isSaved(FileUtil.write2File(INSTANCE.toSaveStr(), configV2File))) {
                        Log.err(TAG, WriteResultPolicy.failedText("重置配置"));
                    }
                }
            } else {
                // 备份已恢复出用户配置，总开关以备份为准，不要用其它账号的意图覆盖它
                inheritModuleEnabled = null;
            }
            }
        }
        if (globalOverlay) {
            applyGlobalOverlay();
        }
        clampAllFields();
        INSTANCE.setInit(true);
        captureBaseline();
        if (Boolean.TRUE.equals(inheritModuleEnabled) && configV2File != null && !isGlobalPage(userId)) {
            BaseModel baseModel = Model.getModel(BaseModel.class);
            if (baseModel != null && !Boolean.TRUE.equals(baseModel.getEnableField().getValue())) {
                baseModel.getEnableField().setValue(true);
                String json = INSTANCE.toSaveStr();
                if (!WriteResultPolicy.isSaved(FileUtil.write2File(json, configV2File))) {
                    Log.err(TAG, WriteResultPolicy.failedText("沿用模块总开关"));
                }
                captureBaseline();
                Log.record("新配置沿用模块总开关: 已启用 " + userName);
            }
        }
        // 记下本次同步到的文本，供 save() 判断磁盘是否被别的进程改过
        lastSyncedText = configV2File != null && configV2File.exists() ? FileUtil.readFromFile(configV2File) : null;
        return INSTANCE;
    }

    /**
     * 导出前去掉「任务黑名单」字段。
     * <p>黑名单记的是「哪些任务不做」，跨账号使用时通常不该跟着走：新账号会沿用旧账号的
     * 跳过名单，把任务静默滤掉，表现就像「导入后什么都不做」。开关与参数仍然照常导出。
     */
    public static String withoutTaskBlackList(String json) {
        try {
            JsonNode root = JsonUtil.copyMapper().readTree(json);
            if (!(root instanceof ObjectNode)) {
                return json;
            }
            JsonNode map = root.get("modelFieldsMap");
            if (!(map instanceof ObjectNode)) {
                return json;
            }
            Set<String> codes = taskBlackListFieldCodes();
            if (codes.isEmpty()) {
                return json;
            }
            java.util.Iterator<java.util.Map.Entry<String, JsonNode>> models = map.fields();
            while (models.hasNext()) {
                JsonNode modelFields = models.next().getValue();
                if (modelFields instanceof ObjectNode) {
                    ((ObjectNode) modelFields).remove(codes);
                }
            }
            return root.toString();
        } catch (Throwable t) {
            // 过滤失败时宁可整份导出，也不要让用户拿到半份配置
            Log.printStackTrace(TAG + " withoutTaskBlackList", t);
            return json;
        }
    }

    /** 任务黑名单字段：名称里带「黑名单」的选项字段（如「会员任务 | 黑名单列表」） */
    private static Set<String> taskBlackListFieldCodes() {
        Set<String> codes = new java.util.HashSet<>();
        try {
            for (Model model : Model.getModelList()) {
                if (model == null) {
                    continue;
                }
                for (ModelField<?> field : model.getFields().values()) {
                    String name = field == null ? null : field.getName();
                    if (name != null && name.contains("黑名单")) {
                        codes.add(field.getCode());
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG + " taskBlackListFieldCodes", t);
        }
        return codes;
    }

    /**
     * 只把本进程改过的字段合并进目标文件（账号增量或全局覆盖层）。
     * <p>目标文件里已有的其它字段保持不变，不会把整份合并后的快照写进去。
     */
    private static boolean savePartial(File target, String userId) {
        try {
            Map<String, Object> changed = collectChangedFields();
            if (changed.isEmpty()) {
                return true;
            }
            ObjectNode root;
            String old = target != null && target.exists() ? FileUtil.readFromFile(target) : null;
            if (StringUtil.isEmpty(old)) {
                root = JsonUtil.copyMapper().createObjectNode();
            } else {
                JsonNode parsed = JsonUtil.copyMapper().readTree(old);
                root = parsed instanceof ObjectNode ? (ObjectNode) parsed
                        : JsonUtil.copyMapper().createObjectNode();
            }
            ObjectNode map = root.get("modelFieldsMap") instanceof ObjectNode
                    ? (ObjectNode) root.get("modelFieldsMap") : root.putObject("modelFieldsMap");
            for (Map.Entry<String, Object> entry : changed.entrySet()) {
                int separator = entry.getKey().indexOf('|');
                if (separator <= 0) {
                    continue;
                }
                String modelCode = entry.getKey().substring(0, separator);
                String fieldCode = entry.getKey().substring(separator + 1);
                ObjectNode model = map.get(modelCode) instanceof ObjectNode
                        ? (ObjectNode) map.get(modelCode) : map.putObject(modelCode);
                ObjectNode field = model.putObject(fieldCode);
                field.set("value", JsonUtil.copyMapper().valueToTree(entry.getValue()));
            }
            if (!FileUtil.write2File(root.toString(), target)) {
                return false;
            }
            lastSyncedText = target.exists() ? FileUtil.readFromFile(target) : null;
            captureBaseline();
            Log.record("保存配置增量: " + (isGlobalPage(userId) ? "全局配置" : userId)
                    + "（" + changed.size() + " 项）");
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    static String migrateAiProtocol(String json) {
        if (json == null || !json.contains("customAIUrl") || !json.contains("/responses")) return json;
        try {
            JsonNode root = JsonUtil.readTree(json);
            JsonNode ai = root.path("modelFieldsMap").path("AnswerAI");
            if (ai instanceof ObjectNode && !ai.has("customAIProtocol")) {
                String url = ai.path("customAIUrl").path("value").asText("").trim().split("[?#]", 2)[0];
                if (url.replaceFirst("/+$", "").endsWith("/responses")) {
                    ((ObjectNode) ai).putObject("customAIProtocol").put("value", 1);
                    return root.toString();
                }
            }
        } catch (RuntimeException ignored) {
            // 保留原文，由常规加载流程处理损坏的配置。
        }
        return json;
    }

    /** 把全局覆盖层应用到当前内存配置：只覆盖文件里出现的字段，其余保留账号自己的值。 */
    private static void applyGlobalOverlay() {
        try {
            File file = FileUtil.getGlobalConfigV2File();
            if (file == null || !file.exists()) {
                return;
            }
            String text = migrateAiProtocol(FileUtil.readFromFile(file));
            if (StringUtil.isEmpty(text)) {
                return;
            }
            int applied = INSTANCE.applyOverlayValues(text);
            Log.record("已应用全局配置覆盖层（" + applied + " 项）");
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    // 不能将增量文件反序列化为 ConfigV2。其 setter 会复用注册表中的字段，
    // 并把增量中缺失的分组和字段全部重置，覆盖刚加载的账号配置。
    int applyOverlayValues(String text) {
        JsonNode groups = JsonUtil.readTree(text).path("modelFieldsMap");
        if (!groups.isObject()) return 0;
        int applied = 0;
        for (java.util.Iterator<Map.Entry<String, JsonNode>> models = groups.fields(); models.hasNext();) {
            Map.Entry<String, JsonNode> model = models.next();
            ModelFields targets = modelFieldsMap.get(model.getKey());
            if (targets == null || !model.getValue().isObject()) continue;
            java.util.Iterator<Map.Entry<String, JsonNode>> fields = model.getValue().fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                ModelField<?> target = targets.get(entry.getKey());
                JsonNode value = entry.getValue().get("value");
                if (target == null || value == null || value.isNull()) continue;
                target.setObjectValue(JsonUtil.parseObject(value, Object.class));
                applied++;
            }
        }
        return applied;
    }

    static String migrateModelConfigJson(String json) {
        json = migrateAiProtocol(json);
        return migrateForestQuizKeyJson(migrateBookReadMergeJson(migrateYouthPrivilegeDedupJson(
                migrateGoldenBeansMergeJson(migrateYouthPrivilegeSplitJson(migrateParcelJourneyJson(json))))));
    }

    /**
     * 1V1 竞猜开关改名：pvpQuiz → pvpQuizMode。
     * <p>旧键留在磁盘上会被当成「当前代码不认识的键」，每次加载都提示配置不一致；
     * 旧值是布尔开关时语义与现在的三档选择不一致，直接丢弃走默认（两档都跑），只做数字值的搬运。
     */
    private static String migrateForestQuizKeyJson(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            JsonNode parsed = mapper.readTree(json);
            if (!(parsed instanceof ObjectNode)) {
                return json;
            }
            JsonNode groupsNode = parsed.get("modelFieldsMap");
            if (!(groupsNode instanceof ObjectNode)) {
                return json;
            }
            JsonNode forestNode = groupsNode.get("AntForestV2");
            if (!(forestNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode forest = (ObjectNode) forestNode;
            JsonNode legacy = forest.get("pvpQuiz");
            if (legacy == null) {
                return json;
            }
            if (!forest.has("pvpQuizMode") && legacy.isObject() && legacy.path("value").isIntegralNumber()) {
                forest.set("pvpQuizMode", legacy);
            }
            forest.remove("pvpQuiz");
            return mapper.writeValueAsString(parsed);
        } catch (Exception ignored) {
            return json;
        }
    }

    /**
     * 无纸阅读从森林大组并入「读书听书」小节：搬走原 readForest 值；
     * 原功能已开启时同时打开新小节总开关，避免升级后静默停用。
     */
    private static String migrateBookReadMergeJson(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            JsonNode parsed = mapper.readTree(json);
            if (!(parsed instanceof ObjectNode)) {
                return json;
            }
            JsonNode groupsNode = parsed.get("modelFieldsMap");
            if (!(groupsNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode groups = (ObjectNode) groupsNode;
            JsonNode forestNode = groups.get("AntForestV2");
            if (!(forestNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode forest = (ObjectNode) forestNode;
            JsonNode legacyRead = forest.remove("readForest");
            if (legacyRead == null) {
                return json;
            }
            ObjectNode bookRead = groups.get("AntBookRead") instanceof ObjectNode
                    ? (ObjectNode) groups.get("AntBookRead") : groups.putObject("AntBookRead");
            // 已有新字段说明迁移过或用户后来手动调整过，新配置优先，旧键只清理
            if (!bookRead.has("readForest")) {
                bookRead.set("readForest", legacyRead);
                if (legacyRead.path("value").asBoolean(false)) {
                    ObjectNode enable = bookRead.get("enable") instanceof ObjectNode
                            ? (ObjectNode) bookRead.get("enable") : bookRead.putObject("enable");
                    enable.put("value", true);
                }
            }
            return mapper.writeValueAsString(parsed);
        } catch (Exception ignored) {
            return json;
        }
    }

    /**
     * 「青春特权签到」独立模块合并进森林分组的「青春特权」后，把老账号里开着的独立模块
     * 映射为森林分组的签到开关，避免升级后签到静默失效。
     * <p>迁移后移除旧的 YouthPrivilege 分组，既作为「已迁移」标记，也避免残留配置被反复读入。
     */
    private static String migrateYouthPrivilegeDedupJson(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            JsonNode parsed = mapper.readTree(json);
            if (!(parsed instanceof ObjectNode)) {
                return json;
            }
            JsonNode groupsNode = parsed.get("modelFieldsMap");
            if (!(groupsNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode groups = (ObjectNode) groupsNode;
            JsonNode legacyNode = groups.get("YouthPrivilege");
            if (!(legacyNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode legacy = (ObjectNode) legacyNode;
            boolean legacyEnabled = legacy.path("enable").path("value").asBoolean(false)
                    && legacy.path("checkIn").path("value").asBoolean(false);
            groups.remove("YouthPrivilege");
            if (legacyEnabled) {
                ObjectNode forest = groups.get("AntForestV2") instanceof ObjectNode
                        ? (ObjectNode) groups.get("AntForestV2") : groups.putObject("AntForestV2");
                forest.putObject("youthPrivilegeGroup").put("value", true);
                forest.putObject("youthPrivilegeSignIn").put("value", true);
            }
            return mapper.writeValueAsString(parsed);
        } catch (Exception ignored) {
            return json;
        }
    }

    /**
     * 「炼金金豆」相关开关从会员合并进「金豆夺宝」独立模块后，老账号里开着这些开关的，
     * 把对应能力在新模块里打开，避免升级后功能静默失效。
     * <p>以金豆分组里是否已有 {@code goldenBeansSesameReserve} 作为「已迁移」标记，
     * 避免覆盖用户后续手动关闭的开关。
     */
    private static String migrateGoldenBeansMergeJson(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            JsonNode parsed = mapper.readTree(json);
            if (!(parsed instanceof ObjectNode)) {
                return json;
            }
            JsonNode groupsNode = parsed.get("modelFieldsMap");
            if (!(groupsNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode groups = (ObjectNode) groupsNode;
            ObjectNode member = groups.get("AntMember") instanceof ObjectNode
                    ? (ObjectNode) groups.get("AntMember") : null;
            if (member == null) {
                return json;
            }
            boolean legacyTask = member.path("sesameAlchemyGoldenBean").path("value").asBoolean(false);
            boolean legacyGame = member.path("sesameAlchemyGoldBeanGame").path("value").asBoolean(false);
            boolean legacyExchange = member.path("sesameAlchemyBeanExchange").path("value").asBoolean(false);
            if (!legacyTask && !legacyGame && !legacyExchange) {
                return json;
            }
            ObjectNode target = groups.get("goldenbeans") instanceof ObjectNode
                    ? (ObjectNode) groups.get("goldenbeans") : groups.putObject("goldenbeans");
            if (target.has("goldenBeansSesameReserve")) {
                return json;
            }
            if ((legacyTask || legacyGame) && !target.path("goldenBeansAutoTask").path("value").asBoolean(false)) {
                target.putObject("goldenBeansAutoTask").put("value", true);
            }
            if (legacyTask && !target.path("goldenBeansSign").path("value").asBoolean(false)) {
                target.putObject("goldenBeansSign").put("value", true);
            }
            if (legacyExchange) {
                if (!target.path("goldenBeansAutoSesameExchange").path("value").asBoolean(false)) {
                    target.putObject("goldenBeansAutoSesameExchange").put("value", true);
                }
                // 旧「当日兑换芝麻粒上限」按 1 芝麻=80 金豆折算成新模块的金豆上限，避免迁移后变成不限量
                int legacyGrainLimit = member.path("sesameAlchemyBeanLimit").path("value").asInt(0);
                int existingBeanLimit = target.path("goldenBeansSesameExchangeLimit").path("value").asInt(0);
                if (legacyGrainLimit > 0 && existingBeanLimit <= 0) {
                    target.putObject("goldenBeansSesameExchangeLimit").put("value", legacyGrainLimit * 80);
                }
                // 「剩余芝麻粒下限」单位与旧字段一致，直接沿用
                int legacyReserve = member.path("sesameAlchemyReserveZml").path("value").asInt(0);
                if (legacyReserve > 0) {
                    target.putObject("goldenBeansSesameReserve").put("value", legacyReserve);
                }
            }
            if (!target.has("goldenBeansSesameReserve")) {
                target.putObject("goldenBeansSesameReserve").put("value", 0);
            }
            return mapper.writeValueAsString(parsed);
        } catch (Exception ignored) {
            return json;
        }
    }

    /**
     * 包裹游历从会员扩展项拆成独立模型后，把老账号里的字段值与启用状态复制到新分组。
     * 新分组已有 parcelJourney 时以新值为准，避免每次加载都被旧配置覆盖。
     */
    private static String migrateParcelJourneyJson(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            JsonNode parsed = mapper.readTree(json);
            if (!(parsed instanceof ObjectNode)) {
                return json;
            }
            JsonNode groupsNode = parsed.get("modelFieldsMap");
            if (!(groupsNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode groups = (ObjectNode) groupsNode;
            JsonNode legacyGroup = groups.get("AntMember");
            if (!(legacyGroup instanceof ObjectNode)) {
                return json;
            }
            JsonNode legacyField = legacyGroup.get("parcelJourney");
            if (legacyField == null) {
                return json;
            }
            ObjectNode target = groups.get("ParcelJourney") instanceof ObjectNode
                    ? (ObjectNode) groups.get("ParcelJourney") : groups.putObject("ParcelJourney");
            if (target.has("parcelJourney")) {
                return json;
            }
            target.set("parcelJourney", legacyField.deepCopy());
            if (!target.has("enable")) {
                target.putObject("enable").put("value", legacyField.path("value").asBoolean(false));
            }
            return mapper.writeValueAsString(parsed);
        } catch (Exception ignored) {
            return json;
        }
    }

    /**
     * 青春特权从单个开关拆成「主开关 + 森林道具/签到青春豆/青春任务/青春豆十连抽」四个子开关后，
     * 老账号里开启过旧开关（youthPrivilege=true）的，把主开关与三个新增子开关默认置为开启，
     * 森林道具沿用旧值。以 youthPrivilegeGroup 是否存在作为「已迁移」标记，
     * 避免重复迁移覆盖用户后续手动关闭的子开关。
     */
    private static String migrateYouthPrivilegeSplitJson(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JsonUtil.copyMapper();
            JsonNode parsed = mapper.readTree(json);
            if (!(parsed instanceof ObjectNode)) {
                return json;
            }
            JsonNode groupsNode = parsed.get("modelFieldsMap");
            if (!(groupsNode instanceof ObjectNode)) {
                return json;
            }
            ObjectNode groups = (ObjectNode) groupsNode;
            ObjectNode forest = groups.get("AntForestV2") instanceof ObjectNode
                    ? (ObjectNode) groups.get("AntForestV2") : null;
            if (forest == null) {
                return json;
            }
            if (forest.has("youthPrivilegeGroup")) {
                return json;
            }
            JsonNode legacy = forest.get("youthPrivilege");
            if (legacy == null || !legacy.path("value").asBoolean(false)) {
                return json;
            }
            forest.putObject("youthPrivilegeGroup").put("value", true);
            forest.putObject("youthPrivilegeSignIn").put("value", true);
            forest.putObject("youthPrivilegeTask").put("value", true);
            forest.putObject("youthPrivilegeDraw").put("value", true);
            return mapper.writeValueAsString(parsed);
        } catch (Exception ignored) {
            return json;
        }
    }

    /** 当前内存里的模块总开关；未初始化或读取失败时按关闭处理 */
    private static boolean isModuleEnabled() {
        try {
            BaseModel baseModel = Model.getModel(BaseModel.class);
            return baseModel != null && Boolean.TRUE.equals(baseModel.getEnableField().getValue());
        } catch (Throwable t) {
            return false;
        }
    }

    /** 配置 JSON 里的 BaseModel 组名（ModelConfig.code = model.getClass().getSimpleName()） */
    private static final String BASE_MODEL_CONFIG_CODE = "BaseModel";

    /**
     * 新配置没有历史值时，模块总开关的来源：
     * 本进程已加载的账号 → 磁盘上的「默认」模板 → 其它已有账号。
     * 都没有返回 null，保持代码默认值（关闭）。
     */
    private static Boolean resolveInheritedModuleEnable(String userId) {
        if (currentUserId != null && !currentUserId.equals(userId) && isModuleEnabled()) {
            return Boolean.TRUE;
        }
        // 注意：不能调 FileUtil.getDefaultConfigV2File()，它会清掉 lastConfigUserId，
        // 让 UI 进程后续找不到当前账号的数据目录；这里直接拼路径，只读不产生副作用。
        File defaultFile = new File(FileUtil.MAIN_DIRECTORY_FILE, "config_v2.json");
        if (Boolean.TRUE.equals(readModuleEnabledFromFile(defaultFile))) {
            return Boolean.TRUE;
        }
        File[] dirs = FileUtil.CONFIG_DIRECTORY_FILE.listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                if (!dir.isDirectory() || dir.getName().equals(userId)) {
                    continue;
                }
                if (Boolean.TRUE.equals(readModuleEnabledFromFile(new File(dir, "config_v2.json")))) {
                    return Boolean.TRUE;
                }
            }
        }
        return null;
    }

    /** 读取磁盘配置里的模块总开关；文件不存在、解析失败或缺字段时返回 null */
    private static Boolean readModuleEnabledFromFile(File file) {
        try {
            if (file == null || !file.isFile()) {
                return null;
            }
            JsonNode root = JsonUtil.copyMapper().readTree(FileUtil.readFromFile(file));
            JsonNode value = root == null ? null
                    : root.path("modelFieldsMap").path(BASE_MODEL_CONFIG_CODE).path("enable").path("value");
            if (value == null || value.isMissingNode() || value.isNull()) {
                return null;
            }
            return value.asBoolean(false);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 覆盖写盘前留一份原文件，便于用户手工找回解析失败的配置 */
    private static void preserveBrokenConfig(File configV2File) {
        try {
            if (configV2File == null || !configV2File.isFile()) {
                return;
            }
            String raw = FileUtil.readFromFile(configV2File);
            if (StringUtil.isEmpty(raw)) {
                return;
            }
            File badFile = new File(configV2File.getParentFile(), configV2File.getName() + ".bad");
            if (FileUtil.write2File(raw, badFile)) {
                Log.record("已保留无法解析的配置文件: " + badFile.getName());
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    /** 格式化回写允许淘汰的字段数上限：超过即视为异常，直接拒绝写盘。 */
    private static final int MAX_FORMAT_REMOVED_KEYS = 8;

    /**
     * 模型是否已完成初始化（bootAllModel 注册出字段）。
     * 未初始化时内存里的配置对象几乎是空壳，不能拿它回写磁盘。
     */
    private static boolean isModelRegistryReady() {
        try {
            Map<String, ModelConfig> map = Model.getModelConfigMap();
            if (map == null || map.isEmpty()) {
                return false;
            }
            for (ModelConfig config : map.values()) {
                if (config != null && config.getFields() != null && !config.getFields().isEmpty()) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 清空所有账号配置里的黑名单勾选项。直接编辑 JSON，避免逐个 load 账号时把字段默认值、
     * 当前账号状态或未知配置键意外带进去；仅识别代码中明确命名为黑名单的选择字段。
     */
    public static synchronized boolean resetAllBlacklists() {
        Map<String, Set<String>> targets = new LinkedHashMap<>();
        for (Map.Entry<String, ModelConfig> modelEntry : Model.getModelConfigMap().entrySet()) {
            for (ModelField<?> field : modelEntry.getValue().getFields().values()) {
                String name = field.getName();
                boolean blacklist = field instanceof SelectModelField
                        && ((name != null && name.contains("黑名单")) || "dontCollectList".equals(field.getCode()));
                if (blacklist) {
                    targets.computeIfAbsent(modelEntry.getKey(), key -> new LinkedHashSet<>()).add(field.getCode());
                }
            }
        }
        if (targets.isEmpty()) {
            Log.record("黑名单重置跳过：模型尚未初始化");
            return false;
        }

        List<File> files = new ArrayList<>();
        File defaultFile = FileUtil.getDefaultConfigV2File();
        if (defaultFile.exists()) {
            files.add(defaultFile);
        }
        File[] accountDirs = FileUtil.CONFIG_DIRECTORY_FILE.listFiles();
        if (accountDirs != null) {
            for (File dir : accountDirs) {
                File config = dir.isDirectory() ? new File(dir, "config_v2.json") : null;
                if (config != null && config.isFile()) {
                    files.add(config);
                }
            }
        }

        boolean allSucceeded = true;
        int clearedItems = 0;
        int changedFiles = 0;
        for (File file : files) {
            try {
                String json = FileUtil.readFromFile(file);
                if (StringUtil.isEmpty(json)) {
                    continue;
                }
                JsonNode root = JsonUtil.copyMapper().readTree(json);
                JsonNode groups = root == null ? null : root.get("modelFieldsMap");
                if (!(groups instanceof ObjectNode)) {
                    continue;
                }
                boolean fileChanged = false;
                for (Map.Entry<String, Set<String>> target : targets.entrySet()) {
                    JsonNode fields = groups.get(target.getKey());
                    if (!(fields instanceof ObjectNode)) {
                        continue;
                    }
                    for (String fieldCode : target.getValue()) {
                        JsonNode field = fields.get(fieldCode);
                        if (!(field instanceof ObjectNode)) {
                            continue;
                        }
                        JsonNode value = field.get("value");
                        if (value instanceof ArrayNode) {
                            if (value.size() == 0) {
                                continue;
                            }
                            clearedItems += value.size();
                            ((ArrayNode) value).removeAll();
                        } else {
                            ((ObjectNode) field).putArray("value");
                        }
                        fileChanged = true;
                    }
                }
                if (fileChanged) {
                    String userId = file.equals(defaultFile) ? null : file.getParentFile().getName();
                    FileUtil.backupConfigV2BeforeWrite(userId);
                    if (!FileUtil.write2File(JsonUtil.toFormatJsonString(root), file)) {
                        allSucceeded = false;
                    } else {
                        changedFiles++;
                    }
                }
            } catch (Throwable t) {
                allSucceeded = false;
                Log.printStackTrace("黑名单重置处理配置失败", t);
            }
        }
        // 磁盘清空后同步当前内存；否则下一次 save 会把旧勾选重新写回。
        if (changedFiles > 0 && INSTANCE.init) {
            load(currentUserId);
        }
        Log.record("黑名单重置" + (allSucceeded ? "完成" : "部分失败")
                + "：取消勾选 " + clearedItems + " 项，更新配置 " + changedFiles + " 份");
        return allSucceeded;
    }

    /**
     * AI答 已合并到扩展功能 → AI 对话（全局参数），旧账号配置里的 AnswerAI 字段一次性迁移到 AppConfig。
     * 仅在全局 AI 配置尚未填写时迁移，避免覆盖用户已经在扩展功能里设置好的参数。
     */
    private static void migrateLegacyAiConfig(String json) {
        try {
            if (json == null || !json.contains("AnswerAI")) {
                return;
            }
            AppConfig config = AppConfig.INSTANCE;
            if (!StringUtil.isEmpty(config.getAiUrl()) && !StringUtil.isEmpty(config.getAiModel())
                    && !StringUtil.isEmpty(config.getAiKey())) {
                return;
            }
            org.json.JSONObject root = new org.json.JSONObject(json);
            org.json.JSONObject map = root.optJSONObject("modelFieldsMap");
            org.json.JSONObject legacy = map == null ? null : map.optJSONObject("AnswerAI");
            if (legacy == null) {
                return;
            }
            String url = legacyValue(legacy, "customAIUrl");
            String model = legacyValue(legacy, "customAIModel");
            String key = legacyValue(legacy, "customAIKey");
            String maxTokens = legacyValue(legacy, "customAIMaxTokens");
            String enable = legacyValue(legacy, "enable");
            if (StringUtil.isEmpty(url) && StringUtil.isEmpty(model) && StringUtil.isEmpty(key)) {
                return;
            }
            if (!StringUtil.isEmpty(url)) {
                config.setAiUrl(url);
            }
            if (!StringUtil.isEmpty(model)) {
                config.setAiModel(model);
            }
            if (!StringUtil.isEmpty(key)) {
                config.setAiKey(key);
            }
            try {
                if (!StringUtil.isEmpty(maxTokens)) {
                    config.setAiMaxTokens(Integer.parseInt(maxTokens.trim()));
                }
            } catch (Throwable ignored) {
            }
            if (!StringUtil.isEmpty(enable)) {
                config.setAiEnabled(Boolean.parseBoolean(enable.trim()));
            }
            AppConfig.save();
            Log.i(TAG, "已把旧账号的 AI答 配置迁移到全局 AI 参数");
        } catch (Throwable t) {
            Log.i(TAG, "迁移旧 AI答 配置失败: " + t.getMessage());
        }
    }

    /** 读取 ModelField 序列化值：兼容 {"value": x} 与直接原始值两种结构 */
    private static String legacyValue(org.json.JSONObject legacy, String code) {
        Object raw = legacy.opt(code);
        if (raw == null) {
            return "";
        }
        if (raw instanceof org.json.JSONObject) {
            Object value = ((org.json.JSONObject) raw).opt("value");
            return value == null ? "" : String.valueOf(value);
        }
        return String.valueOf(raw);
    }

    public static synchronized void unload() {
        for (ModelFields modelFields : INSTANCE.modelFieldsMap.values()) {
            for (ModelField<?> modelField : modelFields.values()) {
                if (modelField != null) {
                    modelField.reset();
                }
            }
        }
    }

    /**
     * 按各字段自身的刻度语义夹一遍越界值。Jackson 只认 value 属性、直接写字段，
     * 因此校验不能放在 setValue 里（带单位换算的子类会被按错误刻度截断）。
     */
    private static void clampAllFields() {
        for (ModelFields modelFields : INSTANCE.modelFieldsMap.values()) {
            for (ModelField<?> modelField : modelFields.values()) {
                if (modelField != null) {
                    modelField.clampValue();
                }
            }
        }
    }

    /** 用最近一份滚动备份覆盖指定账号（空串为「默认」）的配置，供界面上的恢复入口使用 */
    public static synchronized boolean restoreLatestBackup(String userId) {
        return restoreFromBackup(ConfigPreload.getConfigFile(userId), userId);
    }

    /**
     * 主配置文件解析失败时用最近一份滚动备份恢复；恢复失败返回 false，由调用方重置为默认。
     * 备份里存的就是完整的 config_v2 内容，所以恢复后可以直接写回主配置文件。
     */
    private static boolean restoreFromBackup(File configV2File, String userId) {
        try {
            // save() 落盘时把空 userId 归一成"默认"，备份文件名跟着用这个，这里保持一致
            File backupFile = FileUtil.findLatestBackupFile(StringUtil.isEmpty(userId) ? "默认" : userId);
            if (backupFile == null || !backupFile.exists()) {
                return false;
            }
            String json = FileUtil.readFromFile(backupFile);
            if (StringUtil.isEmpty(json)) {
                return false;
            }
            // 先重建为代码里的默认值再套备份，避免主文件"半解析"后的残留值混进来
            INSTANCE.setModelFieldsMap(null);
            unload();
            JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(migrateModelConfigJson(json));
            if (configV2File != null) {
                if (!WriteResultPolicy.isSaved(FileUtil.write2File(INSTANCE.toSaveStr(), configV2File))) {
                    Log.err(TAG, WriteResultPolicy.failedText("备份恢复配置"));
                }
            }
            Log.record("配置解析失败，已从备份恢复: " + backupFile.getName());
            return true;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return false;
        }
    }

    /**
     * 值的稳定文本形式：集合/映射先排序再拼接，避免顺序抖动把「没改」误判成「本进程改过」，
     * 进而把旧值压回、覆盖对方进程的新值。
     */
    private static String stableValueText(Object value) {
        if (value instanceof List) {
            // List 的顺序就是值本身，不能排序
            return String.valueOf(value);
        }
        if (value instanceof java.util.Collection) {
            java.util.List<String> parts = new java.util.ArrayList<>();
            for (Object item : (java.util.Collection<?>) value) {
                parts.add(String.valueOf(item));
            }
            java.util.Collections.sort(parts);
            return parts.toString();
        }
        if (value instanceof Map) {
            java.util.List<String> parts = new java.util.ArrayList<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                parts.add(entry.getKey() + "=" + entry.getValue());
            }
            java.util.Collections.sort(parts);
            return parts.toString();
        }
        return String.valueOf(value);
    }

    /** 记录当前各字段的值快照，用于之后判断"本进程改过哪些字段" */
    private static void captureBaseline() {
        Map<String, String> baseline = new HashMap<>();
        for (Map.Entry<String, ModelFields> modelEntry : INSTANCE.modelFieldsMap.entrySet()) {
            for (ModelField<?> field : modelEntry.getValue().values()) {
                if (field != null && field.getCode() != null) {
                    baseline.put(fieldKey(modelEntry.getKey(), field.getCode()), stableValueText(field.getValue()));
                }
            }
        }
        valueBaseline.clear();
        valueBaseline.putAll(baseline);
    }

    /**
     * 收集本进程相对上次同步改过的字段（key = {@code modelCode|fieldCode}，值是值的浅拷贝，
     * 便于重载磁盘内容后原样压回）。新增字段没有基线时与代码默认值比较，避免第一次修改无法落盘。
     */
    private static Map<String, Object> collectChangedFields() {
        Map<String, Object> changed = new LinkedHashMap<>();
        for (Map.Entry<String, ModelFields> modelEntry : INSTANCE.modelFieldsMap.entrySet()) {
            for (ModelField<?> field : modelEntry.getValue().values()) {
                if (field == null || field.getCode() == null) {
                    continue;
                }
                String key = fieldKey(modelEntry.getKey(), field.getCode());
                String baseline = valueBaseline.get(key);
                if (baseline == null) {
                    baseline = stableValueText(field.getDefaultValue());
                }
                if (baseline.equals(stableValueText(field.getValue()))) {
                    continue;
                }
                changed.put(key, copyFieldValue(field.getValue()));
            }
        }
        return changed;
    }

    /**
     * 落盘前把「磁盘上更新的内容」和「本进程自己的改动」合到一起：
     * 磁盘被别的进程改过时先重载，再把本进程改过的字段压回去，
     * 这样两边都不会丢（原来是谁最后写谁覆盖）。
     *
     * @return true 表示本进程没有可写内容（已采纳磁盘上的更新），调用方应跳过本次写入
     */
    private static boolean mergeDiskChanges(String userId) {
        try {
            /*
             * 内存里加载的不是目标账号时不能合并磁盘内容：
             * 此时内存里是 A 账号的字段值、磁盘文件是 B 账号的，
             * 重载磁盘会把 B 的配置灌进当前内存，随后又写回磁盘 —— 账号配置互相串。
             * save() 已经先把内存切到目标账号，这里是兜底。
             */
            if (currentUserId != null && !currentUserId.equals(userId)) {
                Log.record("内存配置属于其它账号，跳过磁盘合并以免账号配置互串");
                return false;
            }
            File configV2File = StringUtil.isEmpty(userId) ? FileUtil.getDefaultConfigV2File() : FileUtil.getConfigV2File(userId);
            if (!configV2File.exists() || lastSyncedText == null) {
                return false;
            }
            String disk = FileUtil.readFromFile(configV2File);
            if (disk == null || disk.equals(lastSyncedText)) {
                return false;
            }
            Map<String, Object> changed = collectChangedFields();
            // 先重载，让本进程也看到别的进程刚写入的内容
            JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(disk);
            clampAllFields();
            if (changed.isEmpty()) {
                // 本进程没有改动：磁盘上的才是最新状态，直接采纳，
                // 不能拿本进程的旧快照写回去（页面的 save() 只按 isModify 判断，
                // 这种情况会走到这里：文件被别的进程改过，但本进程没动过任何字段）
                lastSyncedText = disk;
                captureBaseline();
                Log.record("配置已被其他进程更新，本进程无改动，已重载并跳过写入");
                return true;
            }
            applyChangedFields(changed);
            Log.record("配置已被其他进程更新，已合并本进程改动后再保存");
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return false;
    }

    private static String fieldKey(String modelCode, String fieldCode) {
        return modelCode + "|" + fieldCode;
    }

    /** 把收集到的字段改动原样写回内存字段 */
    private static void applyChangedFields(Map<String, Object> changed) {
        if (changed == null || changed.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Object> entry : changed.entrySet()) {
            int separator = entry.getKey().indexOf('|');
            if (separator < 0) {
                continue;
            }
            ModelFields modelFields = INSTANCE.modelFieldsMap.get(entry.getKey().substring(0, separator));
            ModelField<?> field = modelFields == null
                    ? null : modelFields.get(entry.getKey().substring(separator + 1));
            if (field != null) {
                field.setObjectValue(entry.getValue());
            }
        }
    }

    /** 字段值的浅拷贝：集合/Map/KVNode 复制一份，避免重载时被就地改掉；其余按不可变类型处理 */
    private static Object copyFieldValue(Object value) {
        if (value instanceof Set) {
            return new LinkedHashSet<>((Set<?>) value);
        }
        if (value instanceof Map) {
            return new LinkedHashMap<>((Map<?, ?>) value);
        }
        if (value instanceof List) {
            return new ArrayList<>((List<?>) value);
        }
        if (value instanceof KVNode) {
            KVNode<?, ?> node = (KVNode<?, ?>) value;
            return new KVNode<>(node.getKey(), node.getValue());
        }
        return value;
    }

    public String toSaveStr() {
        return JsonUtil.toFormatJsonString(this);
    }

}
