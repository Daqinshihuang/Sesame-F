package io.github.daqinshihuang.sesame.model.task.sesameSports;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 后台 WebView 桥接域名与 mtop 接口白名单策略测试。 */
public class SportsBridgePolicyTest {

    @Test
    public void allowBridgeHostAcceptsTrustedAlibabaDomains() {
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://h5.alipay.com/activity/index.html"));
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://ALIPAY.COM/path"));
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://acs.m.taobao.com/gw/api/1.0/"));
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://render.alipayobjects.com/p/123?a=1"));
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://gw.alicdn.com:443/a.png"));
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://activity.tmall.com/#/home"));
        assertTrue(SportsBridgePolicy.allowBridgeHost("https://img.tbcdn.cn/foo"));
    }

    @Test
    public void allowBridgeHostRejectsSpoofedAndUntrustedDomains() {
        assertFalse(SportsBridgePolicy.allowBridgeHost(null));
        assertFalse(SportsBridgePolicy.allowBridgeHost(""));
        assertFalse(SportsBridgePolicy.allowBridgeHost("about:blank"));
        assertFalse(SportsBridgePolicy.allowBridgeHost("alipay.com/path"));
        assertFalse(SportsBridgePolicy.allowBridgeHost("https://alipay.com.evil.com/x"));
        assertFalse(SportsBridgePolicy.allowBridgeHost("https://evil-alipay.com/x"));
        assertFalse(SportsBridgePolicy.allowBridgeHost("https://notalipay.com/x"));
        assertFalse(SportsBridgePolicy.allowBridgeHost("https://example.com/?next=https://h5.alipay.com"));
        assertFalse(SportsBridgePolicy.allowBridgeHost("javascript:alert(1)"));
    }

    @Test
    public void isAllowedMtopApiAcceptsAlipayEcosystemApis() {
        assertTrue(SportsBridgePolicy.isAllowedMtopApi("alipay.antiep.queryTaskList"));
        assertTrue(SportsBridgePolicy.isAllowedMtopApi("com.alipay.antforest.rpc.h5.homePage"));
        assertTrue(SportsBridgePolicy.isAllowedMtopApi("ALIPAY.SPORTS.QUERY"));
    }

    @Test
    public void isAllowedMtopApiRejectsNonAlipayAndSensitiveApis() {
        assertFalse(SportsBridgePolicy.isAllowedMtopApi(null));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi(""));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("evil.api.call"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("alipay.tradePay"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("alipay.mobile.auth.start"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("com.alipay.account.query"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("alipay.user.login"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("alipay.security.getToken"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("alipay.sms.send"));
        assertFalse(SportsBridgePolicy.isAllowedMtopApi("alipay.transfer.funds"));
    }
}
