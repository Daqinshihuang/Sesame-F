package io.github.daqinshihuang.sesame.model.task.antMember;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

public class MemberActionBudgetTest {

    private static final class MemStore implements MemberActionBudget.Store {
        String content = "";

        @Override
        public String read() {
            return content;
        }

        @Override
        public void write(String value) {
            content = value;
        }
    }

    private static long beijing(int y, int mo, int d, int h) {
        Calendar c = Calendar.getInstance(MemberClock.BUSINESS_TZ);
        c.clear();
        c.set(y, mo - 1, d, h, 0, 0);
        return c.getTimeInMillis();
    }

    @Test
    public void defaultLimitsCoverAllCategories() {
        Map<String, Integer> m = MemberActionBudget.defaultLimits();
        assertEquals(243, m.size());
        String[] added = {
                MemberActionBudget.CAT_ALCHEMY_SIGN, MemberActionBudget.CAT_ALCHEMY_QUERY,
                MemberActionBudget.CAT_ALCHEMY_ACTION, MemberActionBudget.CAT_POINT_BOX,
                MemberActionBudget.CAT_BEAN_INDEX, MemberActionBudget.CAT_BEAN_SIGN,
                MemberActionBudget.CAT_BEAN_TASK, MemberActionBudget.CAT_BEAN_EXCHANGE,
                MemberActionBudget.CAT_GAME_SIGN, MemberActionBudget.CAT_GAME_POINT_BALL,
                MemberActionBudget.CAT_GAME_P2E_POLL, MemberActionBudget.CAT_GAME_P2E_ACT,
                MemberActionBudget.CAT_GAME_P2E_SIGN, MemberActionBudget.CAT_GAME_P2E_DRAW,
                MemberActionBudget.CAT_GAME_CASH, MemberActionBudget.CAT_GAME_MINIGAME,
                MemberActionBudget.CAT_GAME_EXPOSED,
                MemberActionBudget.CAT_WELFARE_SIGN, MemberActionBudget.CAT_WELFARE_QUERY,
                MemberActionBudget.CAT_WELFARE_TASK, MemberActionBudget.CAT_MERCHANT_CHECK,
                MemberActionBudget.CAT_MERCHANT_SIGN, MemberActionBudget.CAT_MERCHANT_QUERY,
                MemberActionBudget.CAT_MERCHANT_ACTION, MemberActionBudget.CAT_INSURANCE_QUERY,
                MemberActionBudget.CAT_INSURANCE_ACTION, MemberActionBudget.CAT_YOUTH_QUERY,
                MemberActionBudget.CAT_YOUTH_ACTION, MemberActionBudget.CAT_PARCEL_QUERY,
                MemberActionBudget.CAT_PARCEL_ACTION,
                MemberActionBudget.CAT_EXCHANGE_BROWSE, MemberActionBudget.CAT_EXCHANGE_DETAIL,
                MemberActionBudget.CAT_EXCHANGE_SEARCH, MemberActionBudget.CAT_EXCHANGE_BALANCE,
                MemberActionBudget.CAT_EXCHANGE_ACTION, MemberActionBudget.CAT_EXCHANGE_SECKILL,
                MemberActionBudget.CAT_EXCHANGE_MANUAL,
                MemberActionBudget.CAT_GB_HOME, MemberActionBudget.CAT_GB_SIGN,
                MemberActionBudget.CAT_GB_POPUP, MemberActionBudget.CAT_GB_TASK,
                MemberActionBudget.CAT_GB_GAME, MemberActionBudget.CAT_GB_MINER,
                MemberActionBudget.CAT_GB_EXCHANGE, MemberActionBudget.CAT_GB_MALL_QUERY,
                MemberActionBudget.CAT_GB_MALL_ACTION,
                MemberActionBudget.CAT_STALL_HOME, MemberActionBudget.CAT_STALL_FRIEND,
                MemberActionBudget.CAT_STALL_TASK, MemberActionBudget.CAT_STALL_SHOP,
                MemberActionBudget.CAT_STALL_MANURE, MemberActionBudget.CAT_STALL_HELP,
                MemberActionBudget.CAT_STALL_PROJECT, MemberActionBudget.CAT_STALL_TICKET,
                MemberActionBudget.CAT_STALL_OTHER,
                MemberActionBudget.CAT_OCEAN_HOME, MemberActionBudget.CAT_OCEAN_FRIEND,
                MemberActionBudget.CAT_OCEAN_TASK, MemberActionBudget.CAT_OCEAN_REPLICA,
                MemberActionBudget.CAT_OCEAN_PROP, MemberActionBudget.CAT_OCEAN_ANSWER,
                MemberActionBudget.CAT_OCEAN_ANTFISH, MemberActionBudget.CAT_OCEAN_ANTFISH_TASK,
                MemberActionBudget.CAT_OCEAN_OTHER,
                MemberActionBudget.CAT_DODO_HOME, MemberActionBudget.CAT_DODO_TASK,
                MemberActionBudget.CAT_DODO_COLLECT, MemberActionBudget.CAT_DODO_PROP,
                MemberActionBudget.CAT_DODO_BOOK, MemberActionBudget.CAT_DODO_GIFT,
                MemberActionBudget.CAT_DODO_FRIEND, MemberActionBudget.CAT_DODO_CARD,
                MemberActionBudget.CAT_DODO_OTHER,
                MemberActionBudget.CAT_SPORTS_HOME, MemberActionBudget.CAT_SPORTS_TASK,
                MemberActionBudget.CAT_SPORTS_WALK, MemberActionBudget.CAT_SPORTS_DONATE,
                MemberActionBudget.CAT_SPORTS_MAP, MemberActionBudget.CAT_SPORTS_CLUB,
                MemberActionBudget.CAT_SPORTS_ITEM, MemberActionBudget.CAT_SPORTS_ISLAND,
                MemberActionBudget.CAT_SPORTS_OTHER,
                MemberActionBudget.CAT_DOGSPORT_HOME, MemberActionBudget.CAT_DOGSPORT_SIGN,
                MemberActionBudget.CAT_DOGSPORT_TASK, MemberActionBudget.CAT_DOGSPORT_FORWARD,
                MemberActionBudget.CAT_DOGSPORT_RECORD, MemberActionBudget.CAT_DOGSPORT_CLAM,
                MemberActionBudget.CAT_DOGSPORT_MINING, MemberActionBudget.CAT_DOGSPORT_SCRATCH,
                MemberActionBudget.CAT_DOGSPORT_OTHER,
                MemberActionBudget.CAT_FARM_HOME, MemberActionBudget.CAT_FARM_FEED,
                MemberActionBudget.CAT_FARM_FRIEND, MemberActionBudget.CAT_FARM_TASK,
                MemberActionBudget.CAT_FARM_HARVEST, MemberActionBudget.CAT_FARM_KITCHEN,
                MemberActionBudget.CAT_FARM_CHICKEN, MemberActionBudget.CAT_FARM_GAME,
                MemberActionBudget.CAT_FARM_DONATE, MemberActionBudget.CAT_FARM_OTHER,
                MemberActionBudget.CAT_ORCHARD_HOME, MemberActionBudget.CAT_ORCHARD_CARE,
                MemberActionBudget.CAT_ORCHARD_HARVEST, MemberActionBudget.CAT_ORCHARD_TASK,
                MemberActionBudget.CAT_ORCHARD_FRIEND, MemberActionBudget.CAT_ORCHARD_DRAW,
                MemberActionBudget.CAT_ORCHARD_ACTIVITY, MemberActionBudget.CAT_ORCHARD_AD,
                MemberActionBudget.CAT_ORCHARD_GAME, MemberActionBudget.CAT_ORCHARD_OTHER,
                MemberActionBudget.CAT_FOREST_HOME, MemberActionBudget.CAT_FOREST_COLLECT,
                MemberActionBudget.CAT_FOREST_TASK, MemberActionBudget.CAT_FOREST_GAME,
                MemberActionBudget.CAT_FOREST_PROP, MemberActionBudget.CAT_FOREST_TEAM,
                MemberActionBudget.CAT_FOREST_PATROL, MemberActionBudget.CAT_FOREST_MONOPOLY,
                MemberActionBudget.CAT_FOREST_MALL, MemberActionBudget.CAT_FOREST_OTHER,
                MemberActionBudget.CAT_GF_HOME, MemberActionBudget.CAT_GF_COLLECT,
                MemberActionBudget.CAT_GF_STEAL, MemberActionBudget.CAT_GF_SIGN,
                MemberActionBudget.CAT_GF_TICK, MemberActionBudget.CAT_GF_DONATE,
                MemberActionBudget.CAT_GF_TASK, MemberActionBudget.CAT_GF_CAMP,
                MemberActionBudget.CAT_GF_PROVE, MemberActionBudget.CAT_GF_OTHER,
                MemberActionBudget.CAT_BOOK_HOME, MemberActionBudget.CAT_BOOK_READ,
                MemberActionBudget.CAT_BOOK_ENERGY, MemberActionBudget.CAT_BOOK_TASK,
                MemberActionBudget.CAT_BOOK_BOX, MemberActionBudget.CAT_BOOK_LISTEN,
                MemberActionBudget.CAT_BOOK_ALBUM, MemberActionBudget.CAT_BOOK_ADS,
                MemberActionBudget.CAT_BOOK_CATALOG, MemberActionBudget.CAT_BOOK_OTHER,
                MemberActionBudget.CAT_PROTECT_HOME, MemberActionBudget.CAT_PROTECT_COOP,
                MemberActionBudget.CAT_PROTECT_COOPWATER, MemberActionBudget.CAT_PROTECT_TREE,
                MemberActionBudget.CAT_PROTECT_EXCHANGE, MemberActionBudget.CAT_PROTECT_CARBON,
                MemberActionBudget.CAT_PROTECT_PK, MemberActionBudget.CAT_PROTECT_OCEAN,
                MemberActionBudget.CAT_PROTECT_OCEANEX, MemberActionBudget.CAT_PROTECT_OTHER,
                MemberActionBudget.CAT_TOWN_HOME, MemberActionBudget.CAT_TOWN_TASK,
                MemberActionBudget.CAT_TOWN_SIGN, MemberActionBudget.CAT_TOWN_COLLECT,
                MemberActionBudget.CAT_TOWN_BUILD, MemberActionBudget.CAT_TOWN_QUEST,
                MemberActionBudget.CAT_TOWN_USER, MemberActionBudget.CAT_TOWN_CROWD,
                MemberActionBudget.CAT_TOWN_CONFIG, MemberActionBudget.CAT_TOWN_OTHER,
                MemberActionBudget.CAT_CG_INDEX, MemberActionBudget.CAT_CG_TASK,
                MemberActionBudget.CAT_CG_SIGNUP, MemberActionBudget.CAT_CG_SEND,
                MemberActionBudget.CAT_CG_RECEIVE, MemberActionBudget.CAT_CG_SIGN,
                MemberActionBudget.CAT_CG_BOX, MemberActionBudget.CAT_CG_PROMO,
                MemberActionBudget.CAT_CG_ADS, MemberActionBudget.CAT_CG_OTHER,
                MemberActionBudget.CAT_TREE_HOME, MemberActionBudget.CAT_TREE_DISTRICT,
                MemberActionBudget.CAT_TREE_PROJECT, MemberActionBudget.CAT_TREE_PROTECT,
                MemberActionBudget.CAT_TREE_EXCHANGE, MemberActionBudget.CAT_TREE_OTHER,
                MemberActionBudget.CAT_TASKALT_COMPONENT, MemberActionBudget.CAT_TASKALT_ENTER,
                MemberActionBudget.CAT_TASKALT_AWARD, MemberActionBudget.CAT_TASKALT_BROWSE,
                MemberActionBudget.CAT_TASKALT_FLOATING, MemberActionBudget.CAT_TASKALT_SCHEMA,
                MemberActionBudget.CAT_TASKALT_PRIZE, MemberActionBudget.CAT_TASKALT_TAOBAO,
                MemberActionBudget.CAT_TASKALT_TAOLIFE, MemberActionBudget.CAT_TASKALT_OTHER,
                MemberActionBudget.CAT_REWARD_QUERY, MemberActionBudget.CAT_REWARD_CASH_STATUS,
                MemberActionBudget.CAT_REWARD_CASH_BENEFIT, MemberActionBudget.CAT_REWARD_CASH_SIGN,
                MemberActionBudget.CAT_REWARD_CASH_RECEIVE, MemberActionBudget.CAT_REWARD_CASH_PROBE,
                MemberActionBudget.CAT_REWARD_OTHER,
                MemberActionBudget.CAT_OTHER_HAOJIA_SIGN_QUERY, MemberActionBudget.CAT_OTHER_HAOJIA_SIGN,
                MemberActionBudget.CAT_OTHER_HAOJIA_TASK_QUERY, MemberActionBudget.CAT_OTHER_HAOJIA_TASK_APPLY,
                MemberActionBudget.CAT_OTHER_JOB_QUERY, MemberActionBudget.CAT_OTHER_JOB_APPLY,
                MemberActionBudget.CAT_OTHER_JOB_PROCESS, MemberActionBudget.CAT_OTHER_JOB_SIGN,
                MemberActionBudget.CAT_OTHER_OTHER, MemberActionBudget.CAT_MEMBER_WISH,
                MemberActionBudget.CAT_FM_DELETE, MemberActionBudget.CAT_FM_REMARK,
                MemberActionBudget.CAT_FM_OTHER,
                MemberActionBudget.CAT_VR_WALLET, MemberActionBudget.CAT_VR_RESERVE,
                MemberActionBudget.CAT_VR_OTHER,
                MemberActionBudget.CAT_RD_QUESTION, MemberActionBudget.CAT_RD_ANSWER,
                MemberActionBudget.CAT_RD_OTHER,
                MemberActionBudget.CAT_FRIEND_ADD, MemberActionBudget.CAT_FRIEND_RECOMMEND,
                MemberActionBudget.CAT_FRIEND_RANK, MemberActionBudget.CAT_FRIEND_OTHER,
                MemberActionBudget.CAT_BASE_RPC,
                MemberActionBudget.CAT_PLANTING_AUTH, MemberActionBudget.CAT_PLANTING_QUERY,
                MemberActionBudget.CAT_PLANTING_ACTION, MemberActionBudget.CAT_PLANTING_OTHER,
                MemberActionBudget.CAT_GAMECOMPLETE_QUERY, MemberActionBudget.CAT_GAMECOMPLETE_ACTION,
                MemberActionBudget.CAT_GAMECOMPLETE_THIRD, MemberActionBudget.CAT_POINT_LEDGER,
                MemberActionBudget.CAT_SESAME_TREE};
        for (String cat : added) {
            assertTrue(cat, m.containsKey(cat));
        }
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            assertTrue(e.getKey(), e.getValue() > 0);
            assertFalse(MemberActionBudget.label(e.getKey()).isEmpty());
            assertFalse(e.getKey().equals(MemberActionBudget.label(e.getKey())));
        }
    }

    @Test
    public void consumesUntilLimitThenRejects() {
        MemStore store = new MemStore();
        long now = beijing(2026, 12, 24, 10);
        Map<String, Integer> limits = new LinkedHashMap<>();
        limits.put("test.cat", 2);
        MemberActionBudget b = new MemberActionBudget(store, "u1", limits, now);
        assertTrue(b.tryConsume("test.cat", now));
        assertTrue(b.tryConsume("test.cat", now));
        assertFalse(b.tryConsume("test.cat", now));
        assertEquals(2, b.count("test.cat", now));
        assertEquals(0, b.remaining("test.cat", now));
    }

    @Test
    public void unknownCategoryIsRejected() {
        MemberActionBudget b = new MemberActionBudget(new MemStore(), "u1",
                beijing(2026, 12, 24, 10));
        assertFalse(b.tryConsume("nope", beijing(2026, 12, 24, 10)));
        assertEquals(0, b.limit("nope"));
    }

    @Test
    public void persistsAndRestoresSameDayAndScope() {
        MemStore store = new MemStore();
        long now = beijing(2026, 12, 24, 10);
        MemberActionBudget a = new MemberActionBudget(store, "u1", now);
        assertTrue(a.tryConsume(MemberActionBudget.CAT_MEMBER_SIGN, now));
        assertEquals(1, a.count(MemberActionBudget.CAT_MEMBER_SIGN, now));

        MemberActionBudget b = new MemberActionBudget(store, "u1", now);
        assertEquals(1, b.count(MemberActionBudget.CAT_MEMBER_SIGN, now));
    }

    @Test
    public void scopeMismatchIgnoresOtherAccountCounts() {
        MemStore store = new MemStore();
        long now = beijing(2026, 12, 24, 10);
        MemberActionBudget a = new MemberActionBudget(store, "u1", now);
        assertTrue(a.tryConsume(MemberActionBudget.CAT_CERT_PAGE, now));

        MemberActionBudget b = new MemberActionBudget(store, "u2", now);
        assertEquals(0, b.count(MemberActionBudget.CAT_CERT_PAGE, now));
    }

    @Test
    public void newBeijingDayResetsCounts() {
        MemStore store = new MemStore();
        long day1 = beijing(2026, 12, 24, 23);
        long day2 = beijing(2026, 12, 25, 0);
        MemberActionBudget b = new MemberActionBudget(store, "u1", day1);
        assertTrue(b.tryConsume(MemberActionBudget.CAT_CERT_PAGE, day1));
        assertEquals(1, b.count(MemberActionBudget.CAT_CERT_PAGE, day1));

        b.roll(day2);
        assertEquals(0, b.count(MemberActionBudget.CAT_CERT_PAGE, day2));
        assertTrue(b.tryConsume(MemberActionBudget.CAT_CERT_PAGE, day2));
    }

    @Test
    public void corruptPayloadTreatedAsEmptyBudget() {
        MemStore store = new MemStore();
        store.content = "{not json";
        long now = beijing(2026, 12, 24, 10);
        MemberActionBudget b = new MemberActionBudget(store, "u1", now);
        assertEquals(0, b.count(MemberActionBudget.CAT_CERT_PAGE, now));
        assertTrue(b.tryConsume(MemberActionBudget.CAT_CERT_PAGE, now));
    }

    @Test
    public void summaryListsConsumedCategories() {
        long now = beijing(2026, 12, 24, 10);
        MemberActionBudget b = new MemberActionBudget(new MemStore(), "u1", now);
        assertTrue(b.summary(now).contains("未消耗"));
        assertTrue(b.tryConsume(MemberActionBudget.CAT_GOLD_TASK, now));
        String s = b.summary(now);
        assertTrue(s.contains("黄金票任务"));
        assertTrue(s.contains("1/"));
    }
}
