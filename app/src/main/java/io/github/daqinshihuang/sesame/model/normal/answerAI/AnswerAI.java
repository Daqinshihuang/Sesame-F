package io.github.daqinshihuang.sesame.model.normal.answerAI;

import android.content.Context;

import io.github.daqinshihuang.sesame.data.AppConfig;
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
import io.github.daqinshihuang.sesame.util.FileUtil;
import io.github.daqinshihuang.sesame.util.Log;
import io.github.daqinshihuang.sesame.util.StringUtil;
import io.github.daqinshihuang.sesame.util.TimeUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class AnswerAI extends Model {

    private static final String TAG = AnswerAI.class.getSimpleName();

    /** 任务线程读取、boot 线程写入，用 volatile 保证可见性 */
    private static volatile Boolean enable = false;

    /** 日志里题目与选项列表的最大字数：整题与全部选项都写进日志会显著撑大日志 */
    private static final int LOG_TITLE_MAX_LENGTH = 60;
    private static final int LOG_OPTIONS_MAX_LENGTH = 80;

    /** 答案缓存：题干 + 选项完全一致才复用，默认 6 小时过期，最多 256 条 */
    private static final AnswerAICache answerCache = new AnswerAICache();

    /** 通道路由与熔断：AI 连续失败/鉴权失败后短路一段时间，避免每题等满超时。 */
    private static final AnswerAIProviderRouter router = new AnswerAIProviderRouter();

    /** 通道埋点：题库/缓存/AI/百度/兜底/命令统一计数。 */
    private static final AnswerAIMetrics metrics = new AnswerAIMetrics();

    /** 每日预算：按北京业务日落盘（answer_ai_budget.json，作用域 global）。 */
    private static volatile AnswerAIBudget aiBudget;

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

    private final StringModelField customAIUrl = new StringModelField("customAIUrl", "自定义AI | 接口地址（支持本地中转）", "");
    private final ChoiceModelField customAIProtocol = new ChoiceModelField("customAIProtocol", "自定义AI | 接口类型",
            0, new String[]{"Chat Completions", "Responses"});
    private final StringModelField customAIModel = new StringModelField("customAIModel", "自定义AI | 模型名", "");
    private final StringModelField customAIKey = new StringModelField("customAIKey", "自定义AI | 令牌（本地免鉴权可留空）", "");
    private final IntegerModelField customAIMaxTokens = new IntegerModelField("customAIMaxTokens", "自定义AI | 输出Token上限(0=不发)", 1024, 0, 8192);
    private final ReadOnlyTextModelField customAITestTip = new ReadOnlyTextModelField("customAITestTip",
            "自定义AI | 使用提示", "本机示例 http://127.0.0.1:3000/v1，在「接口类型」选择 Chat Completions 或 Responses，无需切换地址。电脑中转请用电脑局域网 IP，可在「AI 助手」测试连接。");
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
        modelFields.addField(customAIProtocol);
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
        customAI = new CustomAI(customAIUrl.getValue(), customAIModel.getValue(), customAIKey.getValue(), customAIMaxTokens.getValue(), customAIProtocol.getValue());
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
        // 配置已变化（令牌/地址/提供商），旧熔断状态不再适用，重新给 AI 一次机会
        router.resetAll();
    }

    /** 当前选定提供商对应的实现；未配置时为 null。 */
    private static AnswerAIInterface activeAI() {
        if (aiProviderChoice == AIProvider.TONGYI) {
            return tongyiAI;
        }
        if (aiProviderChoice == AIProvider.GEMINI) {
            return geminiAI;
        }
        return customAI;
    }

    private static String activeProviderKey() {
        return AnswerAIProviderRouter.providerKey(aiProviderChoice);
    }

    private static String aiBudgetCategory(String provider) {
        if ("tongyi".equals(provider)) {
            return AnswerAIBudget.CAT_AI_TONGYI;
        }
        if ("gemini".equals(provider)) {
            return AnswerAIBudget.CAT_AI_GEMINI;
        }
        return AnswerAIBudget.CAT_AI_CUSTOM;
    }

    /**
     * 每日预算（全局作用域 + 北京业务日）：AI 用量按进程累计，切号不重置，防止 tokens 被
     * 重试/多账号放大；落盘失败只影响跨进程延续，不影响本次内存计数。
     */
    private static AnswerAIBudget budget() {
        if (aiBudget == null) {
            synchronized (AnswerAI.class) {
                if (aiBudget == null) {
                    aiBudget = new AnswerAIBudget(new AnswerAIBudget.Store() {
                        private final File file = FileUtil.MAIN_DIRECTORY_FILE == null
                                ? null : new File(FileUtil.MAIN_DIRECTORY_FILE, "answer_ai_budget.json");

                        @Override
                        public String read() {
                            return file == null ? "" : FileUtil.readFromFile(file);
                        }

                        @Override
                        public void write(String content) {
                            if (file != null) {
                                if (!FileUtil.write2File(content, file)) {
                                    io.github.daqinshihuang.sesame.util.Log.error("写盘失败: " + file.getAbsolutePath());
                                }
                            }
                        }
                    }, "global", System.currentTimeMillis());
                }
            }
        }
        return aiBudget;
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
                            model.customAIKey.getValue(), model.customAIMaxTokens.getValue(), model.customAIProtocol.getValue());
                    if (ai.isConfigured()) {
                        return ai;
                    }
                    // 全局 AI 参数兜底：扩展功能 → AI 对话右上角设置的参数对所有账号通用，
                    // 本账号没填自定义接口时直接沿用，避免每个账号都要重新填一遍
                    AppConfig global = AppConfig.INSTANCE;
                    if (StringUtil.isEmpty(global.getAiUrl()) || StringUtil.isEmpty(global.getAiModel())
                            || StringUtil.isEmpty(global.getAiKey())) {
                        return null;
                    }
                    CustomAI globalAi = new CustomAI(global.getAiUrl(), global.getAiModel(),
                            global.getAiKey(), global.getAiMaxTokens(), model.customAIProtocol.getValue());
                    return globalAi.isConfigured() ? globalAi : null;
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
            return "AI 尚未配置：请检查接口地址、模型名和令牌。本地免鉴权服务可留空令牌。";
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
            if (!budget().tryConsume(AnswerAIBudget.CAT_COMMAND, System.currentTimeMillis())) {
                metrics.skip("command", "budget");
                Log.record("AI指令🧠今日解释次数已达上限，跳过AI");
                return null;
            }
            long commandStart = System.nanoTime();
            String result = request(ai, prompt);
            metrics.record("command", result != null && !result.trim().isEmpty(),
                    (System.nanoTime() - commandStart) / 1_000_000L);
            if (result.trim().isEmpty() || !isValid(guard)) {
                return isValid(guard) ? null : "操作已取消。";
            }
            // 提取最后一个「示例 JSON + 真答案 JSON」中同时含 handled/operation 的对象；动作数量与去重交给 Guard
            AnswerAICommandGuard.Verdict verdict = AnswerAICommandGuard.decide(
                    AnswerAICommandGuard.parseResponse(result), question,
                    AnswerAICommandGuard.DEFAULT_MAX_ACTIONS);
            if (verdict.isIgnore()) {
                return null;
            }
            if (verdict.isReject()) {
                return verdict.reply;
            }
            if (verdict.isQuery()) {
                Log.record("AI指令🧠" + trimForLog(verdict.reply, LOG_OPTIONS_MAX_LENGTH));
                return verdict.reply;
            }
            List<AnswerAICommandGuard.Action> actions = verdict.actions;
            if (actions.isEmpty()) {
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
                for (AnswerAICommandGuard.Action action : actions) {
                    applyAction(action.model, action.field, action.enable, matchedItems, changedItems);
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
        if (answerList == null || answerList.isEmpty()) {
            Log.record("知识问答🧠题目[" + trimForLog(text, LOG_TITLE_MAX_LENGTH) + "]#无选项");
            return "";
        }
        long startNs = System.nanoTime();
        String question = text == null ? "" : text;
        try {
            // 题目与选项都截断：整题 + 全部选项全量写入会显著撑大日志
            Log.record("知识问答🧠题目[" + trimForLog(question, LOG_TITLE_MAX_LENGTH)
                    + "]#共" + answerList.size() + "项" + trimForLog(answerList.toString(), LOG_OPTIONS_MAX_LENGTH));
            long now = System.currentTimeMillis();
            // 1. 题库优先：服务端回传过的正确答案最可信，命中后不再花 AI token / 百度请求
            String library = TokenConfig.getAnswer(question);
            boolean libraryHit = library != null && answerList.contains(library);
            if (library != null && !libraryHit) {
                Log.record("题库答案不在选项内，忽略本次纠错");
            }
            // 2. 本地答案缓存：同题重试/多任务并发直接复用
            String cached = libraryHit ? null : answerCache.get(question, answerList, now);
            boolean cacheHit = cached != null && answerList.contains(cached);
            // 3. AI 通道：已启用 + 已配置 + 熔断未打开
            String provider = activeProviderKey();
            boolean aiEnabledAndConfigured = Boolean.TRUE.equals(enable) && activeAI() != null;
            boolean aiUsable = aiEnabledAndConfigured && router.allows(provider, now);
            if (aiEnabledAndConfigured && !aiUsable) {
                metrics.skip("ai", "circuit");
                Log.record("AI🧠连续失败熔断中，本轮跳过AI直接走后续通道");
            }
            for (AnswerAIProviderRouter.Channel channel
                    : AnswerAIProviderRouter.plan(libraryHit, cacheHit, aiUsable, true)) {
                if (!answerStr.isEmpty()) {
                    break;
                }
                switch (channel) {
                    case LIBRARY:
                        answerStr = library;
                        metrics.record("library", true, 0);
                        Log.record("题库命中🧠[" + answerStr + "]");
                        break;
                    case CACHE:
                        answerStr = cached;
                        metrics.record("cache", true, 0);
                        Log.record("答案缓存🧠[" + answerStr + "]");
                        break;
                    case AI:
                        answerStr = answerByAI(question, answerList, now, startNs);
                        break;
                    case BAIDU:
                        answerStr = answerByBaidu(question, answerList, now, startNs);
                        break;
                    case FIRST_OPTION:
                    default:
                        if (answerList.get(0) != null) {
                            answerStr = answerList.get(0);
                            metrics.record("fallback", true, 0);
                            Log.record("兜底回答🤖[" + answerStr + "]");
                        }
                        break;
                }
            }
            if (!answerStr.isEmpty()) {
                answerCache.put(question, answerList, answerStr, now);
            }
            Log.record(metrics.summary());
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return answerStr == null ? "" : answerStr;
    }

    /** 走 AI 通道：预算/间隔 → 请求 → 结果分级并回报熔断与埋点。 */
    private static String answerByAI(String question, List<String> answerList, long now, long startNs) {
        AnswerAIInterface ai = activeAI();
        String provider = activeProviderKey();
        if (ai == null) {
            return "";
        }
        String category = aiBudgetCategory(provider);
        if (!budget().tryConsume(category, now)) {
            metrics.skip("ai", "budget");
            Log.record("AI🧠今日调用已达上限(" + category + ")，跳过AI");
            return "";
        }
        long waitMs = budget().delayBefore(category, now);
        if (waitMs > 0) {
            TimeUtil.sleep(waitMs);
        }
        budget().markRequest(category, System.currentTimeMillis());
        try {
            Integer answer = ai.getAnswer(question, answerList);
            long costMs = (System.nanoTime() - startNs) / 1_000_000L;
            if (answer != null && answer >= 0 && answer < answerList.size()
                    && answerList.get(answer) != null) {
                String picked = answerList.get(answer);
                router.record(provider, AnswerAIResultPolicy.Outcome.SUCCESS, now);
                metrics.record("ai", true, costMs);
                Log.record("智能回答🧠[" + picked + "]");
                return picked;
            }
            AnswerAIResultPolicy.Outcome outcome = ai.lastOutcome();
            if (outcome == null || outcome == AnswerAIResultPolicy.Outcome.SUCCESS) {
                outcome = AnswerAIResultPolicy.Outcome.INVALID_INDEX;
            }
            router.record(provider, outcome, now);
            metrics.record("ai", outcome, costMs);
            Log.record("AI🧠未返回有效答案(" + outcome + ")");
        } catch (Throwable t) {
            router.record(provider, AnswerAIResultPolicy.classifyError(t), now);
            metrics.record("ai", false, (System.nanoTime() - startNs) / 1_000_000L);
            Log.printStackTrace(TAG, t);
        }
        return "";
    }

    /** 走百度兜底：预算/间隔 → 搜索 → 埋点。 */
    private static String answerByBaidu(String question, List<String> answerList, long now, long startNs) {
        if (!budget().tryConsume(AnswerAIBudget.CAT_BAIDU, now)) {
            metrics.skip("baidu", "budget");
            Log.record("百度搜索今日次数已达上限，跳过");
            return "";
        }
        long waitMs = budget().delayBefore(AnswerAIBudget.CAT_BAIDU, now);
        if (waitMs > 0) {
            TimeUtil.sleep(waitMs);
        }
        budget().markRequest(AnswerAIBudget.CAT_BAIDU, System.currentTimeMillis());
        String baiduAnswer = BaiduAnswerSearch.searchAnswer(question, answerList);
        long costMs = (System.nanoTime() - startNs) / 1_000_000L;
        if (baiduAnswer != null && !baiduAnswer.isEmpty()) {
            metrics.record("baidu", true, costMs);
            Log.record("百度搜索🤖[" + baiduAnswer + "]");
            return baiduAnswer;
        }
        metrics.record("baidu", false, costMs);
        Log.record("百度搜索未命中答案");
        return "";
    }

}
