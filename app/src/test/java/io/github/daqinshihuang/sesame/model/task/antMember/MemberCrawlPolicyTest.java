package io.github.daqinshihuang.sesame.model.task.antMember;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 限时抢购抓取策略纯逻辑单测。 */
public class MemberCrawlPolicyTest {

    @Test
    public void parseHoursFromTextOnlyAcceptsHourContext() {
        assertEquals("10,20", MemberCrawlPolicy.parseHoursFromText("10点抢购 / 20点开抢"));
        assertEquals("10", MemberCrawlPolicy.parseHoursFromText("10:00 限量秒杀"));
        assertEquals("20", MemberCrawlPolicy.parseHoursFromText("20时放量"));
        assertEquals("", MemberCrawlPolicy.parseHoursFromText("满100减20"));
        assertEquals("", MemberCrawlPolicy.parseHoursFromText("19999积分+9.9元"));
        assertEquals("", MemberCrawlPolicy.parseHoursFromText(""));
        assertEquals("", MemberCrawlPolicy.parseHoursFromText(null));
    }

    @Test
    public void isLimitedSaleTextRecognizesActivityTitles() {
        assertTrue(MemberCrawlPolicy.isLimitedSaleText("10点限时抢购专区"));
        assertTrue(MemberCrawlPolicy.isLimitedSaleText("整点秒杀"));
        assertTrue(MemberCrawlPolicy.isLimitedSaleText("积分限量兑"));
        assertFalse(MemberCrawlPolicy.isLimitedSaleText("每日好物"));
        assertFalse(MemberCrawlPolicy.isLimitedSaleText(null));
    }

    @Test
    public void mergeHoursKeepsBothAndSorts() {
        assertEquals("10,20", MemberCrawlPolicy.mergeHours("10", "20"));
        assertEquals("10,20", MemberCrawlPolicy.mergeHours("20,10", "10"));
        assertEquals("10", MemberCrawlPolicy.mergeHours("10", "满100减20"));
        assertEquals("", MemberCrawlPolicy.mergeHours("", ""));
    }

    @Test
    public void crawlPagesDeepensNavigationSources() {
        assertEquals(8, MemberCrawlPolicy.crawlPages("shandie"));
        assertEquals(8, MemberCrawlPolicy.crawlPages("zone"));
        assertEquals(5, MemberCrawlPolicy.crawlPages("flow"));
        assertEquals(2, MemberCrawlPolicy.crawlPages("filter"));
        assertEquals(5, MemberCrawlPolicy.crawlPages(null));
    }

    @Test
    public void refreshWindowCoversHourBeforeAndHourOf() {
        assertTrue(MemberCrawlPolicy.isLimitedSaleHour(10));
        assertTrue(MemberCrawlPolicy.isLimitedSaleHour(20));
        assertFalse(MemberCrawlPolicy.isLimitedSaleHour(11));
        assertTrue(MemberCrawlPolicy.inRefreshWindow(9, 10));
        assertTrue(MemberCrawlPolicy.inRefreshWindow(10, 10));
        assertFalse(MemberCrawlPolicy.inRefreshWindow(11, 10));
    }

    @Test
    public void limitedSaleKeywordsAreActionable() {
        assertTrue(MemberCrawlPolicy.limitedSaleKeywords().contains("限量抢购"));
        assertTrue(MemberCrawlPolicy.limitedSaleKeywords().contains("限时抢购"));
        assertTrue(MemberCrawlPolicy.limitedSaleKeywords().contains("10点抢购"));
        assertTrue(MemberCrawlPolicy.limitedSaleKeywords().contains("20点抢购"));
    }
}
