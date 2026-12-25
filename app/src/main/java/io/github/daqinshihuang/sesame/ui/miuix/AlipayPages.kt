package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.daqinshihuang.sesame.data.ModelGroup
import io.github.daqinshihuang.sesame.util.Log
import io.github.daqinshihuang.sesame.util.ToastUtil

private const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

private fun alipayApp(appId: String): String =
    "alipays://platformapi/startapp?appId=$appId"

/** 支付宝通用 H5 容器：分享口令里的活动页用它打开 */
private fun alipayH5Page(url: String): String =
    "alipays://platformapi/startapp?appId=20000067&url=" + Uri.encode(url)

/** 芭芭农场（农场）小程序入口 */
private const val APP_ORCHARD = "68687599"

/** 金豆夺宝 H5 入口（支付宝内嵌 WebView） */
private fun goldenBeansPage(): String =
    "alipays://platformapi/startapp?appId=2060090000394098&url=" +
        Uri.encode("https://render.alipay.com/p/yuyan/180020010001291350/index.html")

/** 蚂蚁森林首页 */
private fun forestHomePage(): String = alipayApp("60000002")

/** 蚂蚁森林 · 生态保护页面（保护森林/保护动物/保护海洋/保护古树） */
private fun forestEcoProtectPage(): String =
    "alipays://platformapi/startapp?appId=60000002&url=" +
        Uri.encode("https://render.alipay.com/p/yuyan/180020010001247580/listExchange.html?caprMode=sync")

/** 支付宝通讯录（好友通讯录） */
private const val APP_CONTACTS = "20000166"

/** 神奇物种 */
private fun speciesPage(): String =
    "alipays://platformapi/startapp?appId=68687886&backgroundColor=3617582&source=ANT_FOREST_ly&url=" +
        Uri.encode("https://render.alipay.com/p/yuyan/180020380000000108/index.html?caprMode=sync")

/** 支付宝会员 */
private const val APP_ALIPAY_MEMBER = "20000160"

/** 各分组对应的支付宝入口（用于分组页顶栏的「打开」按钮）。 */
internal fun alipayPageForGroup(group: ModelGroup?): String? {
    if (group == null) return null
    return when (group) {
        ModelGroup.FOREST -> forestHomePage()
        ModelGroup.FRIEND -> alipayApp(APP_CONTACTS)
        ModelGroup.PROTECT -> forestEcoProtectPage()
        ModelGroup.SPECIES -> speciesPage()
        ModelGroup.FARM -> alipayApp("66666674")
        ModelGroup.STALL -> alipayApp("68687809")
        ModelGroup.OCEAN -> alipayApp("2021003115672468")
        ModelGroup.SPORTS -> alipayApp("2021002116659397")
        ModelGroup.ORCHARD -> alipayApp(APP_ORCHARD)
        ModelGroup.GOLDENBEANS -> goldenBeansPage()
        ModelGroup.MEMBER -> alipayApp(APP_ALIPAY_MEMBER)
        // 绿色经营（经营分组）：吱口令分享解析出的小程序首页
        ModelGroup.GREEN_FINANCE -> alipayApp("2021003122647783") + "&page=pages/index/index"
        else -> null
    }
}

/**
 * 单个模块自己的活动首页（用于小节标题行，或单模块分组顶栏的快捷入口按钮）。
 *
 * 只有确实存在对应活动的模块才返回地址，其余返回 null，界面上不显示按钮。
 *
 * 芝麻粒游乐记与体育游乐记是同一个 alisports 小程序（appId 2018073060792690）里的两个页面：
 * 体育是 pages/dog-play-page/index，芝麻粒是 pages/sesame-dog-play-page/index，
 * 不带 page 参数只会落到默认的体育页，所以这里必须显式指定 page 才能直达芝麻粒。
 */
internal fun alipayPageForModel(modelCode: String?): String? {
    if (modelCode == null) return null
    return when (modelCode) {
        // 动物运动会（其他分组）
        "AntAnimalGuess" -> alipayApp("2021002175686098")
        // 种花大作战（其他分组）
        "PlantingFlowers" -> alipayApp("2021005162668238")
        // 体育游乐记
        "SesameSports" ->
            "alipays://platformapi/startapp?appId=2018073060792690&page=pages/dog-play-page/index"
        // 芝麻粒游乐记
        "SesameDog" ->
            "alipays://platformapi/startapp?appId=2018073060792690&page=pages/sesame-dog-play-page/index"
        // 天天赚现金（赚现金小程序）：分享口令解析出的真实入口。
        // appId 2060090000407009 是「赚现金」小程序，H5 首页 180020010001297409，
        // caprMode=sync 是分享链路带过来的参数，去掉会落到活动页而不是首页。
        "DailyCash" ->
            "alipays://platformapi/startapp?appId=2060090000407009&url=" +
                Uri.encode("https://render.alipay.com/p/yuyan/180020010001297409/index.html?caprMode=sync")
        // 消费金：吱口令分享解析出的小程序首页
        "ConsumeGold" -> alipayApp("2019112669453030") + "&page=pages/index/index"
        // 包裹游历：吱口令解析出的 H5 活动页；只保留 caprMode，去掉分享人/时间戳等参数
        "ParcelJourney" -> alipayH5Page(
            "https://render.alipay.com/p/yuyan/180020010001284805/index.html?caprMode=sync"
        )
        // 好运卡：新吱口令解析出的活动页；旧地址活动 ID 多写了一个 0，导致 404
        "LuckCardStatus" -> alipayH5Page(
            "https://render.alipay.com/p/c/180020210000003734/index.html"
        )
        else -> null
    }
}

/** 字段小节自己的快捷入口；没有独立页面时回退到模块入口。 */
internal fun alipayPageForSection(modelCode: String?, firstFieldCode: String?): String? {
    if (modelCode == null) return null
    return when {
        modelCode == "AntForestV2" && firstFieldCode == "receiveForestTaskAward" -> forestHomePage()
        modelCode == "AntForestV2" && firstFieldCode == "protectionGroup" -> forestEcoProtectPage()
        modelCode == "AntForestV2" && firstFieldCode == "youthPrivilegeGroup" -> forestHomePage()
        modelCode == "AntOcean" && firstFieldCode == "antfishEnable" -> alipayPageForGroup(ModelGroup.OCEAN)
        modelCode == "AntOrchard" && firstFieldCode == "orchardFarmLink" -> alipayApp(APP_ORCHARD)
        else -> alipayPageForModel(modelCode)
    }
}

internal fun openAlipayPage(context: Context, url: String) {
    val base = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    // 优先显式指定支付宝包名：避免部分机型/多个 handler 时弹出选择器或落到无效 Activity；
    // 显式失败（例如精简版支付宝不支持该 scheme）再退回通用隐式 Intent。
    try {
        val explicit = Intent(base).setPackage(ALIPAY_PACKAGE)
        context.startActivity(explicit)
    } catch (e: Throwable) {
        Log.i("打开支付宝页面：显式启动失败，改走隐式启动")
        try {
            context.startActivity(Intent(base))
        } catch (t: Throwable) {
            ToastUtil.show(context, "打开失败：支付宝未安装或页面不支持")
            Log.printStackTrace(t)
        }
    }
}
