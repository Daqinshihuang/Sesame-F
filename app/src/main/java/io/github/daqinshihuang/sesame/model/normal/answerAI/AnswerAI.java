package io.github.daqinshihuang.sesame.model.normal.answerAI;

import android.content.Context;

import io.github.daqinshihuang.sesame.data.ConfigV2;
import io.github.daqinshihuang.sesame.data.Model;
import io.github.daqinshihuang.sesame.data.ModelField;
import io.github.daqinshihuang.sesame.data.ModelFields;
import io.github.daqinshihuang.sesame.data.ModelGroup;
import io.github.daqinshihuang.sesame.data.TokenConfig;
import io.github.daqinshihuang.sesame.data.modelFieldExt.BooleanModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.IntegerModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.StringModelField;
import io.github.daqinshihuang.sesame.data.modelFieldExt.TextModelField.ReadOnlyTextModelField;
import io.github.daqinshihuang.sesame.ui.HostBridge;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class AnswerAI extends Model {

    private static final String TAG = AnswerAI.class.getSimpleName();

    /** 任务线程读取、boot 线程写入，用 volatile 保证可见性 */
    private static volatile Boolean enable = false;

    /** 日志里题目与选项列表的最大字数：整题与全部选项都写进日志会显著撑大日志 */
    private static final int LOG_TITLE_MAX_LENGTH = 60;
    private static final int LOG_OPTIONS_MAX_LENGTH = 80;

    private static final String AI_TEST_PROMPT = "这是一次接口连通性测试。请只回复 OK。";
    private static final int AI_TEST_RESULT_MAX_LENGTH = 120;
    private static final String AI_COMMAND_PROMPT_PREFIX =
            "你是支付宝芝麻粒自动化模块的控制助手。请判断用户这句话是在查询或修改功能开关，"
                    + "只输出一个 JSON 对象，不要输出解释、不要用 markdown 代码块。\n"
                    + "可用功能清单（模型代码(模型名)[总开关:开/关]，子项为字段代码=子功能名:开/关）：\n";
    private static final String AI_COMMAND_PROMPT_SUFFIX =
            "\n输出格式：{\"handled\":true,\"operation\":false,\"reply\":\"给用户看的简短中文回复\","
                    + "\"actions\":[{\"model\":\"模型代码\",\"field\":\"字段代码，空字符串表示模型总开关\",\"enable\":true}]}\n"
                    + "规则：\n"
                    + "1. model、field 只能原样取清单中的代码，不得编造、缩写或改用显示名；\n"
                    + "2. operation=true 仅用于明确修改，必须给出 actions；查询或需要澄清时 operation=false 且 actions 为空；\n"
                    + "3. 查询状态时 reply 按清单里的状态直接回答，不要生成动作；\n"
                    + "4. 与功能开关完全无关的问题 handled=false，operation=false，reply 留空；\n"
                    + "5. 用户只说\"全部\"\"所有功能\"但没指明模块时不要擅自操作，reply 请用户补充范围；\n"
                    + "6. “要不要”“是否”“怎么”“如何”等疑问句不是修改授权，不得生成动作；\n"
                    + "7. reply 要简短；实际执行结果由本地生成，不要声称已修改成功。\n"
                    + "用户的话：";

    @Override
    public String getName() {
        return "AI答";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.ANSWER_AI;
    }

    /** 当前生效的AI实现；未配置时为 null，表示不调用AI */
    private static volatile CustomAI customAI;
    private static volatile TongyiAI tongyiAI;
    private static volatile GeminiAI geminiAI;
    private static volatile int aiProviderChoice = AIProvider.CUSTOM;

    private final StringModelField customAIUrl = new StringModelField("customAIUrl", "自定义AI | 接口地址(根地址,如/v1)", "");
    private final StringModelField customAIModel = new StringModelField("customAIModel", "自定义AI | 模型名", "");
    private final StringModelField customAIKey = new StringModelField("customAIKey", "自定义AI | 令牌", "");
    private final IntegerModelField customAIMaxTokens = new IntegerModelField("customAIMaxTokens", "自定义AI | 输出Token上限(0=不发)", 1024, 0, 8192);
    /** 只读提示：模块 App 已不申请 INTERNET，没有「测试响应」入口，参数只能靠用户自己填对 */
    private final ReadOnlyTextModelField customAITestTip = new ReadOnlyTextModelField("customAITestTip",
            "自定义AI | 模块不提供响应测试", "请确保地址、模型名与令牌填写正确，填错时答题会退回题库或首个选项");
    private final ChoiceModelField aiProvider = new ChoiceModelField("aiProvider", "AI | 提供商", AIProvider.CUSTOM, AIProvider.nickNames);
    private final StringModelField tongyiToken = new StringModelField("tongyiToken", "通义千问 | 令牌(DashScope API Key)", "");
    private final StringModelField geminiToken = new StringModelField("geminiToken", "Gemini | 令牌(API Key)", "");

    public interface AIProvider {
        int CUSTOM = 0;
        int TONGYI = 1;
        int GEMINI = 2;
        String[] nickNames = {"自定义(兼容 OpenAI)", "通义千问", "Gemini"};
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(customAIUrl);
        modelFields.addField(customAIModel);
        modelFields.addField(customAIKey);
        modelFields.addField(customAIMaxTokens);
        modelFields.addField(customAITestTip);
        modelFields.addField(aiProvider);
        modelFields.addField(tongyiToken);
        modelFields.addField(geminiToken);
        return modelFields;
    }

    @Override
    public void boot(ClassLoader classLoader) {
        enable = getEnableField().getValue();
        aiProviderChoice = aiProvider.getValue();
        customAI = new CustomAI(customAIUrl.getValue(), customAIModel.getValue(), customAIKey.getValue(), customAIMaxTokens.getValue());
        if (!customAI.isConfigured()) {
            customAI = null;
        }
        tongyiAI = aiProviderChoice == AIProvider.TONGYI && !StringUtil.isEmpty(tongyiToken.getValue())
                ? new TongyiAI(tongyiToken.getValue()) : null;
        geminiAI = aiProviderChoice == AIProvider.GEMINI && !StringUtil.isEmpty(geminiToken.getValue())
                ? new GeminiAI(geminiToken.getValue()) : null;
        if (customAI == null && tongyiAI == null && geminiAI == null) {
            Log.record("AI🧠未配置任何可用提供商，答题不会调用AI，将直接使用题库或首个选项");
        }
    }

    /** 日志用：压缩空白并超长截断，避免整题与全部选项把日志撑大 */
    private static String trimForLog(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return StringUtil.truncate(text.replaceAll("\\s+", " ").trim(), maxLength);
    }

    private static AnswerAI getAnswerModel() {
        AnswerAI model = Model.getModel(AnswerAI.class);
        if (model == null) {
            synchronized (AnswerAI.class) {
                model = Model.getModel(AnswerAI.class);
                if (model == null) {
                    Model.initAllModel();
                    model = Model.getModel(AnswerAI.class);
                }
            }
        }
        return model;
    }

    /** 按聊天页已加载的账号配置构造当前提供商，保留 F 的自定义/通义/Gemini 路由。 */
    public static AnswerAIInterface currentAI() {
        try {
            AnswerAI model = getAnswerModel();
            if (model == null) {
                return null;
            }
            switch (model.aiProvider.getValue()) {
                case AIProvider.TONGYI:
                    return StringUtil.isEmpty(model.tongyiToken.getValue()) ? null : new TongyiAI(model.tongyiToken.getValue());
                case AIProvider.GEMINI:
                    return StringUtil.isEmpty(model.geminiToken.getValue()) ? null : new GeminiAI(model.geminiToken.getValue());
                case AIProvider.CUSTOM:
                default:
                    CustomAI ai = new CustomAI(model.customAIUrl.getValue(), model.customAIModel.getValue(),
                            model.customAIKey.getValue(), model.customAIMaxTokens.getValue());
                    return ai.isConfigured() ? ai : null;
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    public interface CommandGuard {
        boolean isValid();
    }

    private static boolean isValid(CommandGuard guard) {
        return guard == null || guard.isValid();
    }

    public static boolean isConfigured() {
        return currentAI() != null;
    }

    public static boolean isConfigured(String userId, CommandGuard guard) {
        synchronized (ConfigV2.class) {
            if (!isValid(guard)) {
                return false;
            }
            ConfigV2.load(userId);
            return currentAI() != null;
        }
    }

    /** UI 对话入口；网络调用必须由调用方放到后台线程。 */
    public static String ask(String question) {
        return request(currentAI(), question);
    }

    /** 先在配置锁内取得目标账号的不可变客户端快照，再在锁外执行网络请求。 */
    public static String ask(String question, String userId, CommandGuard guard) {
        AnswerAIInterface ai;
        synchronized (ConfigV2.class) {
            if (!isValid(guard)) {
                return "";
            }
            ConfigV2.load(userId);
            ai = currentAI();
        }
        return isValid(guard) ? request(ai, question) : "";
    }

    private static String request(AnswerAIInterface ai, String question) {
        if (ai == null) {
            return "";
        }
        try {
            String result = ai.getAnswerStr(question);
            return result == null ? "" : result;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return "";
        }
    }

    /** 返回可直接展示的结果文本，避免在模型层依赖 Toast 或宿主上下文。 */
    public static String testConnection() {
        return testConnection(currentAI());
    }

    private static String testConnection(AnswerAIInterface ai) {
        if (ai == null) {
            return "AI 尚未配置：请先填写当前提供商所需的地址、模型名与令牌。";
        }
        String result = request(ai, AI_TEST_PROMPT);
        if (result.trim().isEmpty()) {
            return "连接失败：请检查地址、模型、令牌与网络（详见日志）。";
        }
        return "连接成功：" + trimForLog(result, AI_TEST_RESULT_MAX_LENGTH);
    }

    public static String testConnection(String userId, CommandGuard guard) {
        AnswerAIInterface ai;
        synchronized (ConfigV2.class) {
            if (!isValid(guard)) {
                return "操作已取消。";
            }
            ConfigV2.load(userId);
            ai = currentAI();
        }
        return isValid(guard) ? testConnection(ai) : "操作已取消。";
    }

    /**
     * 自然语言控制入口。先走本地规则，未命中再让 AI 生成动作清单。
     * 配置只写入聊天页明确选择的 userId；保存成功后才通知对应账号的宿主重载。
     */
    public static String executeCommand(Context context, String userId, String question) {
        return executeCommand(context, userId, question, null);
    }

    public static String executeCommand(Context context, String userId, String question, CommandGuard guard) {
        if (!isValid(guard)) {
            return "操作已取消。";
        }
        String byRule = executeCommandByRule(context, userId, question, guard);
        return byRule != null ? byRule : executeCommandByAI(context, userId, question, guard);
    }

    private static String executeCommandByRule(Context context, String userId, String question, CommandGuard guard) {
        try {
            if (question == null || question.trim().isEmpty()) {
                return null;
            }
            String raw = question.trim();
            // “要不要开启”“是否关闭”等是咨询而非授权，规则通道绝不据此改配置。
            if (looksLikeQuery(raw)) {
                return null;
            }
            String q = raw.replaceAll("[\\s，。,.！!？?、；;：:\"'']", "").toLowerCase(Locale.ROOT);
            final boolean enable;
            // 否定句必须先判，否则“别关”会被“关闭”抢先匹配成反方向。
            if (containsAny(q, "不要关", "别关", "不用关", "不要关闭", "别关闭")) {
                enable = true;
            } else if (containsAny(q, "不要开", "别开", "不用开", "不要打开", "别打开")) {
                enable = false;
            } else if (containsAny(q, "开启", "打开", "启用", "开一下", "帮我开")) {
                enable = true;
            } else if (containsAny(q, "关闭", "停用", "禁用", "关一下", "帮我关")) {
                enable = false;
            } else {
                return null;
            }
            q = q.replace("收取能量", "收集能量").replace("偷能量", "收集能量")
                    .replace("收能量", "收集能量").replace("收金球", "收取金球")
                    .replace("收球", "收取金球");
            synchronized (ConfigV2.class) {
                if (!isValid(guard)) {
                    return "操作已取消。";
                }
                ConfigV2.load(userId);
                List<Model> totalTargets = new ArrayList<>();
                List<Model> fieldOwners = new ArrayList<>();
                List<BooleanModelField> fieldTargets = new ArrayList<>();
                List<String> matchedItems = new ArrayList<>();
                Model allFieldsOwner = null;
                // 先完整解析并检查歧义，确认全部目标合法后才修改任何字段。
                for (Model model : Model.getModelList()) {
                    if (model == null || model instanceof AnswerAI || StringUtil.isEmpty(model.getName())) {
                        continue;
                    }
                    String modelName = model.getName();
                    String matchedToken = q.contains(modelName) ? modelName : null;
                    if (matchedToken == null) {
                        for (int len = Math.min(3, modelName.length()); len >= 2; len--) {
                            String prefix = modelName.substring(0, len);
                            if (q.contains(prefix)) {
                                matchedToken = prefix;
                                break;
                            }
                        }
                    }
                    if (matchedToken == null) {
                        continue;
                    }
                    String rest = stripActionWords(q.replace(matchedToken, ""));
                    rest = rest.replace("请", "").replace("帮我", "").replace("把", "")
                            .replace("将", "").replace("一下", "").replace("模块", "");
                    rest = normalizeRuleName(rest);
                    // 只有剩余文本整体表达范围时才批量；“收集所有能量”仍只是单个子功能。
                    boolean allFields = containsAny(rest, "全部", "所有", "全都")
                            && (rest.equals("全部") || rest.equals("所有") || rest.equals("全都")
                            || rest.equals("全部功能") || rest.equals("所有功能") || rest.equals("全都功能")
                            || rest.equals("全部开关") || rest.equals("所有开关") || rest.equals("全都开关")
                            || rest.equals("全部子功能") || rest.equals("所有子功能") || rest.equals("全都子功能"));
                    if (allFields) {
                        if (allFieldsOwner != null && allFieldsOwner != model) {
                            return "未执行：批量操作一次只能指定一个模块。";
                        }
                        allFieldsOwner = model;
                    }
                    rest = rest.replace("全部", "").replace("所有", "").replace("全都", "");
                    if (rest.isEmpty() && !allFields) {
                        totalTargets.add(model);
                        matchedItems.add(modelName);
                        continue;
                    }
                    ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get(model.getClass().getSimpleName());
                    if (fields == null) {
                        continue;
                    }
                    List<BooleanModelField> fieldHits = new ArrayList<>();
                    for (Map.Entry<String, ModelField<?>> entry : fields.entrySet()) {
                        ModelField<?> field = entry.getValue();
                        if (!(field instanceof BooleanModelField) || StringUtil.isEmpty(field.getCode())
                                || "enable".equals(field.getCode()) || StringUtil.isEmpty(field.getName())) {
                            continue;
                        }
                        if (allFields || nameMatchesRule(field.getName(), rest)) {
                            fieldHits.add((BooleanModelField) field);
                        }
                    }
                    if (fieldHits.size() > 1 && !allFields) {
                        return "未执行：“" + rest + "”命中多个同名字段，请使用完整功能名称。";
                    }
                    for (BooleanModelField field : fieldHits) {
                        fieldOwners.add(model);
                        fieldTargets.add(field);
                        matchedItems.add(modelName + "·" + field.getName());
                    }
                }
                if (matchedItems.isEmpty()) {
                    return null;
                }
                if (!isValid(guard)) {
                    return "操作已取消。";
                }
                List<String> changedItems = new ArrayList<>();
                for (Model model : totalTargets) {
                    BooleanModelField field = model.getEnableField();
                    if (field != null && Boolean.TRUE.equals(field.getValue()) != enable) {
                        field.setObjectValue(enable);
                        changedItems.add(model.getName());
                    }
                }
                // 指定子功能时不连带修改模型总开关，避免关闭一个选项却停掉整个模块。
                for (int i = 0; i < fieldTargets.size(); i++) {
                    BooleanModelField field = fieldTargets.get(i);
                    if (Boolean.TRUE.equals(field.getValue()) != enable) {
                        field.setObjectValue(enable);
                        changedItems.add(fieldOwners.get(i).getName() + "·" + field.getName());
                    }
                }
                if (changedItems.isEmpty()) {
                    return "无需修改：" + String.join("、", matchedItems) + (enable ? "已开启" : "已关闭");
                }
                if (!saveAndRestart(context, userId)) {
                    return "保存失败，改动未落盘，请检查存储权限后重试。";
                }
                return (enable ? "已开启：" : "已关闭：") + String.join("、", changedItems);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return "指令执行失败，请查看日志。";
        }
    }

    private static boolean looksLikeQuery(String text) {
        return containsAny(text, "要不要", "是否", "是不是", "能否", "能不能", "可不可以",
                "怎么", "如何", "吗", "？", "?");
    }

    private static String normalizeRuleName(String text) {
        return text.replaceAll("[\\s（）()|]", "");
    }

    private static boolean nameMatchesRule(String fieldName, String target) {
        if (target.isEmpty()) {
            return false;
        }
        if (normalizeRuleName(fieldName).equals(target)) {
            return true;
        }
        for (String part : fieldName.split("\\|")) {
            if (normalizeRuleName(part).equals(target)) {
                return true;
            }
        }
        return false;
    }

    private static String stripActionWords(String text) {
        String result = text;
        String[] words = {"不要关闭", "不要打开", "不要关", "不要开", "别关闭", "别打开", "别关", "别开",
                "不用关", "不用开", "开启", "打开", "启用", "开一下", "帮我开", "关闭", "停用", "禁用", "关一下", "帮我关"};
        for (String word : words) {
            result = result.replace(word, "");
        }
        return result;
    }

    private static String executeCommandByAI(Context context, String userId, String question, CommandGuard guard) {
        try {
            if (question == null || question.trim().isEmpty()) {
                return null;
            }
            AnswerAIInterface ai;
            String prompt;
            synchronized (ConfigV2.class) {
                if (!isValid(guard)) {
                    return "操作已取消。";
                }
                ConfigV2.load(userId);
                AnswerAI answerModel = getAnswerModel();
                if (answerModel == null || !Boolean.TRUE.equals(answerModel.getEnableField().getValue())) {
                    return null;
                }
                ai = currentAI();
                String catalog = buildCommandCatalog();
                if (ai == null || catalog.isEmpty()) {
                    return null;
                }
                prompt = AI_COMMAND_PROMPT_PREFIX + catalog + AI_COMMAND_PROMPT_SUFFIX + question;
            }
            if (!isValid(guard)) {
                return "操作已取消。";
            }
            String result = request(ai, prompt);
            if (result.trim().isEmpty() || !isValid(guard)) {
                return isValid(guard) ? null : "操作已取消。";
            }
            JSONObject json = parseJsonObject(result);
            if (json == null || !(json.opt("handled") instanceof Boolean) || !json.getBoolean("handled")
                    || !(json.opt("operation") instanceof Boolean)) {
                return null;
            }
            boolean operation = json.getBoolean("operation");
            if (operation && looksLikeQuery(question)) {
                return "未执行：疑问句不构成修改授权。";
            }
            String reply = json.optString("reply", "").trim();
            JSONArray actions = json.optJSONArray("actions");
            int actionCount = actions == null ? 0 : actions.length();
            if (!operation) {
                if (actionCount > 0) {
                    return "未执行：AI 响应的查询类型与开关动作不一致。";
                }
                if (!looksLikeQuery(question) && hasModificationIntent(question)) {
                    return "未执行：请明确要修改的具体模块和功能。";
                }
                if (reply.isEmpty()) {
                    return null;
                }
                Log.record("AI指令🧠" + trimForLog(reply, LOG_OPTIONS_MAX_LENGTH));
                return reply;
            }
            if (actionCount == 0) {
                return "未执行：请明确要修改的具体模块和功能。";
            }
            synchronized (ConfigV2.class) {
                if (!isValid(guard)) {
                    return "操作已取消。";
                }
                // 网络等待期间可能打开过其它账号；失效任务直接取消，有效任务重新读取目标账号后再改。
                ConfigV2.load(userId);
                List<String> matchedItems = new ArrayList<>();
                List<String> changedItems = new ArrayList<>();
                for (int i = 0; i < actionCount; i++) {
                    JSONObject action = actions.optJSONObject(i);
                    if (action == null || !(action.opt("enable") instanceof Boolean)) {
                        continue;
                    }
                    applyAction(action.optString("model", ""), action.optString("field", ""),
                            action.getBoolean("enable"), matchedItems, changedItems);
                }
                if (matchedItems.isEmpty()) {
                    return "未执行：AI 返回的功能代码与本地配置不完全匹配。";
                }
                if (changedItems.isEmpty()) {
                    return "无需修改：" + String.join("、", matchedItems) + "已经是指定状态";
                }
                if (!saveAndRestart(context, userId)) {
                    return "保存失败，改动未落盘，请检查存储权限后重试。";
                }
                // 动作是否成功以本地校验与落盘结果为准，不直接复述 AI 自称的“已成功”。
                return "已设置：" + String.join("、", changedItems);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            return null;
        }
    }

    private static boolean hasModificationIntent(String text) {
        return containsAny(text, "开启", "打开", "启用", "关闭", "停用", "禁用", "开一下", "关一下",
                "帮我开", "帮我关", "别开", "别关", "不要开", "不要关");
    }

    /** AI 只能使用清单中的模型/字段 code；显示名重名也不会影响执行目标。 */
    private static void applyAction(String modelCode, String fieldCode, boolean enable,
                                    List<String> matchedItems, List<String> changedItems) {
        if (StringUtil.isEmpty(modelCode)) {
            return;
        }
        for (Model model : Model.getModelList()) {
            if (model == null || model instanceof AnswerAI
                    || !model.getClass().getSimpleName().equals(modelCode)) {
                continue;
            }
            String name = model.getName();
            if (StringUtil.isEmpty(fieldCode)) {
                matchedItems.add(name);
                BooleanModelField enableField = model.getEnableField();
                if (enableField != null && Boolean.TRUE.equals(enableField.getValue()) != enable) {
                    enableField.setObjectValue(enable);
                    changedItems.add(name);
                }
                return;
            }
            ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get(modelCode);
            if (fields == null) {
                return;
            }
            ModelField<?> field = fields.get(fieldCode);
            if (!(field instanceof BooleanModelField) || "enable".equals(field.getCode())
                    || StringUtil.isEmpty(field.getName())) {
                return;
            }
            String itemName = name + "·" + field.getName();
            matchedItems.add(itemName);
            BooleanModelField boolField = (BooleanModelField) field;
            if (Boolean.TRUE.equals(boolField.getValue()) != enable) {
                boolField.setObjectValue(enable);
                changedItems.add(itemName);
            }
        }
    }

    private static String buildCommandCatalog() {
        StringBuilder sb = new StringBuilder();
        for (Model model : Model.getModelList()) {
            if (model == null || model instanceof AnswerAI || StringUtil.isEmpty(model.getName())) {
                continue;
            }
            String modelCode = model.getClass().getSimpleName();
            ModelFields fields = ConfigV2.INSTANCE.getModelFieldsMap().get(modelCode);
            if (fields == null) {
                continue;
            }
            StringBuilder modelText = new StringBuilder();
            for (Map.Entry<String, ModelField<?>> entry : fields.entrySet()) {
                ModelField<?> field = entry.getValue();
                if (!(field instanceof BooleanModelField) || StringUtil.isEmpty(field.getCode())
                        || "enable".equals(field.getCode()) || StringUtil.isEmpty(field.getName())) {
                    continue;
                }
                String[] parts = field.getName().split("\\|");
                modelText.append('；').append(field.getCode()).append('=')
                        .append(parts[parts.length - 1].trim())
                        .append(':').append(stateText((BooleanModelField) field));
            }
            sb.append(modelCode).append('(').append(model.getName()).append(')')
                    .append('[').append(stateText(model.getEnableField())).append(']')
                    .append(modelText).append('\n');
        }
        return sb.toString();
    }

    private static String stateText(BooleanModelField field) {
        return field != null && Boolean.TRUE.equals(field.getValue()) ? "开" : "关";
    }

    private static JSONObject parseJsonObject(String text) {
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return new JSONObject(text.substring(start, end + 1));
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean saveAndRestart(Context context, String userId) {
        if (!Boolean.TRUE.equals(ConfigV2.save(userId, true))) {
            return false;
        }
        if (!StringUtil.isEmpty(userId)) {
            HostBridge.send(context, "restart", userId, null, false);
        }
        return true;
    }

    private static boolean containsAny(String text, String... keys) {
        for (String key : keys) {
            if (text.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 获取答案
     *
     * @param text       问题
     * @param answerList 答案集合
     * @return 选中的选项文本；AI 不可用或未返回有效答案时取第一个选项，选项集合为空时返回空串
     */
    public static String getAnswer(String text, List<String> answerList) {
        String answerStr = "";
        try {
            // 题目与选项都截断：整题 + 全部选项全量写入会显著撑大日志
            Log.record("知识问答🧠题目[" + trimForLog(text, LOG_TITLE_MAX_LENGTH)
                    + "]#共" + answerList.size() + "项" + trimForLog(answerList.toString(), LOG_OPTIONS_MAX_LENGTH));
            // enable 是 Boolean，配置缺失时为 null，用 TRUE.equals 避免拆箱 NPE
            if (Boolean.TRUE.equals(enable)) {
                Integer answer = null;
                if (aiProviderChoice == AIProvider.TONGYI && tongyiAI != null) {
                    answer = tongyiAI.getAnswer(text, answerList);
                } else if (aiProviderChoice == AIProvider.GEMINI && geminiAI != null) {
                    answer = geminiAI.getAnswer(text, answerList);
                } else if (customAI != null) {
                    answer = customAI.getAnswer(text, answerList);
                }
                if (answer != null && answer >= 0 && answer < answerList.size()) {
                    answerStr = answerList.get(answer);
                    Log.record("智能回答🧠[" + answerStr + "]");
                } else {
                    Log.record("AI🧠未返回有效答案");
                }
            } else {
                Log.record("AI🧠未启用或未配置，不使用AI作答");
            }
            // AI 不可用、未返回有效答案时统一兜底取第一个选项，并记录原因便于排查
            if (answerStr.isEmpty() && !answerList.isEmpty()) {
                answerStr = answerList.get(0);
                Log.record("兜底回答🤖[" + answerStr + "]");
            }
            // 题库纠错：TokenConfig 里存的是服务端回传过的正确答案（庄园答题结束后会带出次日题目与答案），
            // 命中时以它为准覆盖 AI 的结果；但必须仍在候选选项内，否则题目变了会提交无效答案。
            // 放在 try 内：题库查询异常只该少一次纠错，不能让整条答题失败
            String doubleCheckAnswer = TokenConfig.getAnswer(text);
            if (doubleCheckAnswer != null && !Objects.equals(answerStr, doubleCheckAnswer)) {
                if (answerList.contains(doubleCheckAnswer)) {
                    answerStr = doubleCheckAnswer;
                    Log.record("检测即将提交错误的回答，已自动纠正!新回答:" + answerStr);
                } else {
                    Log.record("题库答案[" + doubleCheckAnswer + "]不在选项内，忽略本次纠错");
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return answerStr;
    }

}
