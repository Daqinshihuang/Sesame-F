package io.github.daqinshihuang.sesame.model.task.antDodo;

import io.github.daqinshihuang.sesame.hook.ApplicationHook;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.util.RandomUtil;

public class AntDodoRpcCall {

    /* 神奇物种 */
    public static final String VERSION = "20241203";

    /**
     * 统一请求入口：先过 {@link DodoRequestGate}（熔断 → 同 key 尝试上限 → 分类每日预算），
     * 被拒绝直接返回 null；发出后按物种结果分级登记并走统一节拍。
     */
    private static String call(String api, String args, String detail) {
        String category = categoryOf(api, args);
        if (!DodoRequestGate.allow(requestKey(api, detail), category)) {
            return null;
        }
        String raw;
        try {
            raw = ApplicationHook.requestString(api, args);
        } catch (Throwable t) {
            DodoRequestGate.recordFailure();
            DodoRequestGate.sleep();
            return null;
        }
        DodoRequestGate.record(raw);
        DodoRequestGate.sleep();
        return raw;
    }

    /** RPC 方法 → 每日预算分类（{@code MemberActionBudget.CAT_DODO_*}）。 */
    static String categoryOf(String api, String args) {
        String name = api == null ? "" : api;
        if (name.endsWith(".homePage") || name.endsWith(".queryAnimalStatus")
                || name.endsWith(".queryMyAchievement") || name.endsWith(".queryMedalAndConfig")) {
            return MemberActionBudget.CAT_DODO_HOME;
        }
        if (name.endsWith(".taskEntrance") || name.endsWith(".taskList")
                || name.endsWith(".finishTask") || name.endsWith(".receiveTaskAward")) {
            return MemberActionBudget.CAT_DODO_TASK;
        }
        if (name.endsWith(".collect") || name.endsWith(".provideEnergy")) {
            return MemberActionBudget.CAT_DODO_COLLECT;
        }
        if (name.endsWith(".propList") || name.endsWith(".consumeProp")) {
            return MemberActionBudget.CAT_DODO_PROP;
        }
        if (name.endsWith(".queryBookList") || name.endsWith(".queryBookInfo")
                || name.endsWith(".queryBookAnimalList") || name.endsWith(".generateBookMedal")) {
            return MemberActionBudget.CAT_DODO_BOOK;
        }
        if (name.endsWith(".social")) {
            return MemberActionBudget.CAT_DODO_GIFT;
        }
        if (name.endsWith(".queryFriend")) {
            return MemberActionBudget.CAT_DODO_FRIEND;
        }
        if (name.endsWith(".scratchCard")) {
            return MemberActionBudget.CAT_DODO_CARD;
        }
        return MemberActionBudget.CAT_DODO_OTHER;
    }

    /** 同 key 归并键：方法 + 关键参数，无参数时仅为方法名。 */
    static String requestKey(String api, String detail) {
        String name = api == null ? "" : api;
        String d = detail == null ? "" : detail.trim();
        return d.isEmpty() ? name : name + "|" + d;
    }

    public static String queryAnimalStatus() {
        return call("alipay.antdodo.rpc.h5.queryAnimalStatus",
                "[{\"source\":\"chInfo_ch_appcenter__chsub_9patch\"}]", "");
    }

    public static String homePage() {
        return call("alipay.antdodo.rpc.h5.homePage",
                "[{}]", "");
    }

    public static String provideEnergy(String userId) {
        return call("alipay.antdodo.rpc.provideEnergy",
                "[{\"source\":\"ANTDODO_COMBO_REVEAL_ENERGY\",\"userId\":\"" + userId + "\"}]",
                userId);
    }

    public static String taskEntrance() {
        return call("alipay.antdodo.rpc.h5.taskEntrance",
                "[{\"statusList\":[\"TODO\",\"FINISHED\"]}]", "");
    }

    public static String collect() {
        return call("alipay.antdodo.rpc.h5.collect",
                "[{}]", "");
    }

    public static String taskList() {
        return call("alipay.antdodo.rpc.h5.taskList",
                "[{\"version\":\"" + VERSION + "\"}]", "");
    }

    public static String finishTask(String sceneCode, String taskType) {
        String uniqueId = getUniqueId();
        return call("com.alipay.antiep.finishTask",
                "[{\"outBizNo\":\"" + uniqueId + "\",\"requestType\":\"rpc\",\"sceneCode\":\""
                        + sceneCode + "\",\"source\":\"af-biodiversity\",\"taskType\":\""
                        + taskType + "\",\"uniqueId\":\"" + uniqueId + "\"}]",
                sceneCode + "/" + taskType);
    }

    private static String getUniqueId() {
        return String.valueOf(System.currentTimeMillis()) + RandomUtil.nextLong();
    }

    public static String receiveTaskAward(String sceneCode, String taskType) {
        return call("com.alipay.antiep.receiveTaskAward",
                "[{\"ignoreLimit\":0,\"requestType\":\"rpc\",\"sceneCode\":\"" + sceneCode
                        + "\",\"source\":\"af-biodiversity\",\"taskType\":\"" + taskType
                        + "\"}]",
                sceneCode + "/" + taskType);
    }

    public static String propList() {
        return call("alipay.antdodo.rpc.h5.propList",
                "[{}]", "");
    }

    public static String consumeProp(String propId, String propType) {
        return call("alipay.antdodo.rpc.h5.consumeProp",
                "[{\"propId\":\"" + propId + "\",\"propType\":\"" + propType + "\"}]",
                propId + "|" + propType);
    }

    public static String consumeProp(String propId, String propType, String animalId) {
        String args = "[{\"extendInfo\":{\"animalId\":\"" + animalId + "\"},"
                + "\"propId\":\"" + propId + "\",\"propType\":\"" + propType + "\"}]";
        return call("alipay.antdodo.rpc.h5.consumeProp", args,
                propId + "|" + propType + "|" + animalId);
    }

    public static String queryBookList() {
        String args = "[{\"pageSize\":18,\"v2\":\"true\"}]";
        return call("alipay.antdodo.rpc.h5.queryBookList", args, "");
    }

    public static String queryBookList(int pageSize, int pageStart) {
        String args = "[{\"pageSize\":" + pageSize + ",\"pageStart\":\"" + pageStart + "\",\"v2\":\"true\"}]";
        return call("alipay.antdodo.rpc.h5.queryBookList", args, pageSize + "|" + pageStart);
    }

    public static String queryBookInfo(String bookId) {
        return call("alipay.antdodo.rpc.h5.queryBookInfo",
                "[{\"bookId\":\"" + bookId + "\"}]", bookId);
    }

    public static String generateBookMedal(String bookId) {
        String args = "[{\"bookId\":\"" + bookId + "\"}]";
        return call("alipay.antdodo.rpc.h5.generateBookMedal", args, bookId);
    }

    // 送卡片给好友
    public static String social(String targetAnimalId, String targetUserId) {
        return call("alipay.antdodo.rpc.h5.social",
                "[{\"actionCode\":\"GIFT_TO_FRIEND\",\"source\":\"GIFT_TO_FRIEND_FROM_CC\",\"targetAnimalId\":\""
                        + targetAnimalId + "\",\"targetUserId\":\"" + targetUserId
                        + "\",\"triggerTime\":\"" + System.currentTimeMillis() + "\"}]",
                targetAnimalId + "|" + targetUserId);
    }

    public static String queryFriend() {
        return call("alipay.antdodo.rpc.h5.queryFriend",
                "[{\"sceneCode\":\"EXCHANGE\"}]", "");
    }

    public static String collect(String targetUserId) {
        return call("alipay.antdodo.rpc.h5.collect",
                "[{\"targetUserId\":" + targetUserId + "}]", targetUserId);
    }

    // 图鉴动物列表（含待刮卡）
    public static String queryBookAnimalList(int pageSize, int pageStart) {
        String args = "[{\"dangerLevelTag\":\"\",\"pageSize\":" + pageSize + ",\"pageStart\":" + pageStart + "}]";
        return call("alipay.antdodo.rpc.h5.queryBookAnimalList", args, pageSize + "|" + pageStart);
    }

    // V2刮刮卡: 刮开待刮卡(alipay.antdodo.rpc.h5.scratchCard), 获得森林能量, 仅灰度推送账号支持
    public static String scratchCard(String animalId, String bookId, String cardInstanceId) {
        return call("alipay.antdodo.rpc.h5.scratchCard",
                "[{\"animalId\":\"" + animalId + "\",\"bookId\":\"" + bookId
                        + "\",\"cardInstanceId\":\"" + cardInstanceId + "\"}]",
                cardInstanceId);
    }

    public static String queryMyAchievement() {
        return call("alipay.antdodo.rpc.h5.queryMyAchievement", "[{}]", "");
    }

    public static String queryMedalAndConfig() {
        return call("alipay.antdodo.rpc.h5.queryMedalAndConfig", "[{\"calculateV2\":true}]", "");
    }
}
