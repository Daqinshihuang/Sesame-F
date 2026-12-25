package io.github.daqinshihuang.sesame.model.task.antForest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.daqinshihuang.sesame.model.task.antMember.MemberActionBudget;
import io.github.daqinshihuang.sesame.model.task.antMember.MemberResultPolicy;

public class ForestRequestGateTest {

    @Test
    public void resultClassificationKeepsForestSemantics() {
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"success\":true}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"isSuccess\":true}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"resultCode\":\"100\"}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"resultCode\":\"SUCCESS\"}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"code\":\"100000000\"}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"errCode\":\"0\"}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"memo\":\"SUCCESS\"}"));
        assertEquals(MemberResultPolicy.Outcome.SUCCESS,
                ForestRequestGate.classify("{\"ret\":[\"SUCCESS::调用成功\"]}"));
        assertEquals(MemberResultPolicy.Outcome.RISK_CONTROL,
                ForestRequestGate.classify("{\"resultCode\":\"1009\"}"));
        assertEquals(MemberResultPolicy.Outcome.RISK_CONTROL,
                ForestRequestGate.classify("{\"memo\":\"验证后继续\"}"));
        assertEquals(MemberResultPolicy.Outcome.RISK_CONTROL,
                ForestRequestGate.classify("{\"errorMsg\":\"CHEATING TRAFFIC\"}"));
        assertEquals(MemberResultPolicy.Outcome.UNSUPPORTED,
                ForestRequestGate.classify("{\"resultCode\":\"400000040\"}"));
        assertEquals(MemberResultPolicy.Outcome.UNSUPPORTED,
                ForestRequestGate.classify("{\"memo\":\"不支持rpc调用\"}"));
        assertEquals(MemberResultPolicy.Outcome.TERMINAL,
                ForestRequestGate.classify("{\"resultCode\":\"1004\"}"));
        assertEquals(MemberResultPolicy.Outcome.TERMINAL,
                ForestRequestGate.classify("{\"memo\":\"活动已结束\"}"));
        assertEquals(MemberResultPolicy.Outcome.SERVER_BUSY,
                ForestRequestGate.classify("{\"code\":\"102\"}"));
        assertEquals(MemberResultPolicy.Outcome.SERVER_BUSY,
                ForestRequestGate.classify("{\"memo\":\"服务器正在开小差\"}"));
        // 上限/幂等类按收尾处理，不熔断整轮（同一轮还有好友/任务/游戏步骤）
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"success\":false,\"memo\":\"已领取\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"memo\":\"今日上限\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"memo\":\"已领完\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"resultCode\":\"ALREADY_DONE\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"success\":false,\"resultCode\":\"H54\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"success\":false,\"errCode\":\"602\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"success\":false,\"memo\":\"已收取\"}"));
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"success\":false,\"memo\":\"已浇水\"}"));
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                ForestRequestGate.classify("{\"resultCode\":\"3000\"}"));
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                ForestRequestGate.classify("{\"memo\":\"网络超时\"}"));
        assertEquals(MemberResultPolicy.Outcome.UNKNOWN,
                ForestRequestGate.classify("{}"));
        assertEquals(MemberResultPolicy.Outcome.UNKNOWN,
                ForestRequestGate.classify((String) null));
        // ServerGuard 本地冷却回放不是新的服务端失败：不累计熔断
        assertEquals(MemberResultPolicy.Outcome.ALREADY_DONE,
                ForestRequestGate.classify("{\"serverGuardReplay\":true,\"error\":1009,\"errorMessage\":\"人气太旺啦\"}"));
        assertEquals(MemberResultPolicy.Outcome.RETRYABLE,
                ForestRequestGate.classify("  "));
        assertEquals(MemberResultPolicy.Outcome.UNKNOWN,
                ForestRequestGate.classify("not-json"));
    }

    @Test
    public void sameKeyAttemptsFollowCategory() {
        assertEquals(240, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_COLLECT));
        assertEquals(120, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_GAME));
        assertEquals(80, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_TASK));
        assertEquals(80, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_MONOPOLY));
        assertEquals(60, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_PROP));
        assertEquals(60, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_TEAM));
        assertEquals(60, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_PATROL));
        assertEquals(40, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_HOME));
        assertEquals(40, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_MALL));
        assertEquals(6, ForestRequestGate.maxAttemptsFor(MemberActionBudget.CAT_FOREST_OTHER));
    }

    @Test
    public void categoryMappingCoversAllForestFamilies() {
        assertEquals(MemberActionBudget.CAT_FOREST_HOME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryHomePage", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_HOME,
                AntForestRpcCall.categoryOf("alipay.antmember.forest.h5.queryEnergyRanking", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_HOME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryFriendHomePage", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_HOME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryMiscInfo", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_GAME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryMiscInfo", "{\"pvp\":true}"));
        assertEquals(MemberActionBudget.CAT_FOREST_COLLECT,
                AntForestRpcCall.categoryOf("alipay.antmember.forest.h5.collectEnergy", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_COLLECT,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.collectRebornEnergy", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_COLLECT,
                AntForestRpcCall.categoryOf("alipay.antmember.forest.h5.forFriendCollectEnergy", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_COLLECT,
                AntForestRpcCall.categoryOf("alipay.antmember.forest.h5.transferEnergy", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_COLLECT,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.protectBubble", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TASK,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryTaskList", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TASK,
                AntForestRpcCall.categoryOf("com.alipay.antieptask.listTaskopengreen", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TASK,
                AntForestRpcCall.categoryOf("com.alipay.antiep.finishTask", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TASK,
                AntForestRpcCall.categoryOf("alipay.membertangram.biz.rpc.student.checkIn", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TASK,
                AntForestRpcCall.categoryOf("com.alipay.antieprights.batchQueryAndTouchopengreen", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_GAME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.energyRainSettlement", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_GAME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.whackMole", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_GAME,
                AntForestRpcCall.categoryOf("com.alipay.charitygamecenter.queryOptionalPlay", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_GAME,
                AntForestRpcCall.categoryOf("com.alipay.antiepdrawprod.drawopengreen", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_GAME,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.matchEnergyChallenge", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_PROP,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryPropList", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_PROP,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.consumeProp", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_PROP,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.wearDress", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TEAM,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.teamWater", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TEAM,
                AntForestRpcCall.categoryOf("alipay.greenmatrix.rpc.h5.love.loveHome", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_TEAM,
                AntForestRpcCall.categoryOf("alipay.antmember.forest.h5.exchangeTree", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_PATROL,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryUserPatrol", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_PATROL,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.patrolGo", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_PATROL,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.exchangePatrolChance", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MONOPOLY,
                AntForestRpcCall.categoryOf("alipay.antisle.monopoly.h5.rollDice", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MONOPOLY,
                AntForestRpcCall.categoryOf("alipay.antisle.monopoly.h5.queryMonopolyMapPage", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MALL,
                AntForestRpcCall.categoryOf("alipay.antforest.forest.h5.queryVitalityStoreIndex", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MALL,
                AntForestRpcCall.categoryOf("alipay.bizfmcg.greenlife.consultForSendEnergyByAction", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MALL,
                AntForestRpcCall.categoryOf("alipay.ecolife.rpc.h5.queryHomePage", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MALL,
                AntForestRpcCall.categoryOf("com.alipay.creditapollon.biz.rpc.api.rent.green", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MALL,
                AntForestRpcCall.categoryOf("com.alipay.antiep.itemList", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_MALL,
                AntForestRpcCall.categoryOf("com.alipay.antiep.itemDetail", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_OTHER,
                AntForestRpcCall.categoryOf("com.alipay.unknown.api", ""));
        assertEquals(MemberActionBudget.CAT_FOREST_OTHER, AntForestRpcCall.categoryOf(null, null));
    }

    @Test
    public void requestKeyCombinesMethodAndDetail() {
        assertEquals("api", AntForestRpcCall.requestKey("api", ""));
        assertEquals("api", AntForestRpcCall.requestKey("api", null));
        assertEquals("api", AntForestRpcCall.requestKey(" api ", ""));
        assertEquals("api|userId=1", AntForestRpcCall.requestKey("api", "{\"userId\":\"1\"}"));
        assertEquals("api|taskId=7", AntForestRpcCall.requestKey("api", "{\"taskId\":7}"));
        assertEquals("api|startIndex=20", AntForestRpcCall.requestKey("api", "{\"startIndex\":20}"));
    }

    @Test
    public void fillUserRobFlagBatchesDoNotShareOneKey() {
        String api = "alipay.antforest.forest.h5.fillUserRobFlag";
        String first = AntForestRpcCall.requestKey(api, "[{\"userIdList\":[\"a\",\"b\"]}]");
        String retry = AntForestRpcCall.requestKey(api, "[{\"userIdList\":[\"a\",\"b\"]}]");
        String next = AntForestRpcCall.requestKey(api, "[{\"userIdList\":[\"c\",\"d\"]}]");
        assertEquals(first, retry);
        assertNotEquals(first, next);
        assertTrue(first.startsWith(api + "|userIdList="));
    }
}
