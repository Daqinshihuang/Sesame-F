package io.github.daqinshihuang.sesame.ui.miuix

import io.github.daqinshihuang.sesame.data.ModelField

/** 一张字段卡：标题为空时沿用页面原有的小节标题规则。 */
internal data class FieldCardLayout(
    val title: String?,
    val fields: List<ModelField<*>>
)

private data class FieldCardSpec(
    val title: String?,
    val startCode: String,
    val endCode: String = startCode
)

private fun card(title: String?, startCode: String, endCode: String = startCode) =
    FieldCardSpec(title, startCode, endCode)

/**
 * 三级配置页的卡片边界。按字段编码而不是显示名划分，避免「丨 / |」、错别字或文案调整让分组失效。
 * 每个范围都覆盖完整字段；被依赖关系隐藏的首尾字段仍参与定位，重新展开后也会回到原来的卡片。
 */
private val fieldCardSpecs: Map<String, List<FieldCardSpec>> = mapOf(
    "BaseModel" to listOf(
        card(null, "enable", "timeoutRestart"),
        card("执行与备份", "checkInterval", "backupConfigDays"),
        card("RPC", "rpcRequestList", "rpcRequestTaskList"),
        card("链接任务", "maxGameTaskSubmitPerDay", "autoCredentialUpdate")
    ),
    "AntForestV2" to listOf(
        card(null, "enable", "CollectSelfEnergyThreshold"),
        card("PK 与 1v1", "pkEnergy", "pvpQuiz"),
        card("金球与过期能量", "collectWateringBubble", "expiredEnergy"),
        card("收取节奏", "queryInterval", "retryInterval"),
        card("森林乐园与道具", "drawGameCenterAward", "fetchEnergyDynamic"),
        card("返水与浇水", "returnWater", "doubleWaterFriendEnergy"),
        card("复活能量", "helpFriendCollectType", "helpFriendCollectListLimit"),
        card("活力值", "receiveForestTaskAward", "vitality_SecKillList"),
        card("6秒拼手速", "whackModeName", "earliestwhackMoleTime"),
        card("道具与能量雨", "collectProp", "useEnergyRainLimit"),
        card("保护地", "protectionGroup", "monopolyExchangeCert"),
        card("动物伙伴", "animalGroup", "animalDispatchRule"),
        card("森林任务", "forestTaskGroup", "greenRent"),
        card("青春特权", "youthPrivilegeGroup", "youthPrivilegeDraw"),
        card("绿色行动与合种", "ecoLife", "loveteamWaterNum"),
        card("森林寻宝", "ForestHunt", "ForestHuntHelpList"),
        card("装扮保护", "dress", "dressDetailListClear")
    ),
    "FriendCleanupModel" to listOf(
        card(null, "enable", "totalEnergy"),
        card("白名单与删除限制", "whiteList", "viewPendingList")
    ),
    "FriendAddModel" to listOf(
        card(null, "enable", "greetingTemplates"),
        card("加好友频率", "startHour", "maxFailPerDay"),
        card("好友筛选", "filterNoAvatar", "minForestEnergy"),
        card("手机号丨通讯录补充", "contactsSectionTitle", "contactsClear")
    ),
    "AntDodo" to listOf(
        card(null, "enable", "AntDodoTaskList"),
        card("道具", "useProp", "useCollectTimingType"),
        card("万能卡片", "useUniversalCardBookStatusType", "useUniversalCardFantasticLevelType"),
        card("刮卡与赠送", "scratchCard", "giftToFriendList")
    ),
    "AntOcean" to listOf(
        card(null, "enable", "AntOceanAntiepTaskList"),
        card("清理海域", "cleanOceanType", "replica"),
        card("AI摸鱼", "antfishEnable", "AntOceanFishBlackList")
    ),
    "AntFarm" to listOf(
        card(null, "enable", "AntFarmDoFarmTaskList"),
        card("道具与打赏", "useNewEggTool", "rewardFriend"),
        card("召回与帮喂", "recallAnimalType", "feedFriendAnimalList"),
        card("雇佣与遣返", "hireAnimal", "notifyFriendList"),
        card("装扮焕新", "ornamentsDressUp", "ornamentsDressUpDays"),
        card("装扮抽抽乐", "drawMachine", "IPexchangeBenefit"),
        card("每日捐蛋", "donationType", "donationAmount"),
        card("爱心集结号", "competition", "competitionStealLimit"),
        card("亲密家庭", "family", "notInviteList"),
        card("小鸡睡觉", "enableSleep", "sleepMinutes"),
        card("小鸡乐园", "recordFarmGame", "gameCenterBuyMallItemList"),
        card("小鸡厨房", "kitchen", "earliestMakeSnackTime"),
        card("小鸡大厨", "aiKitchen", "giftAiKitchenIngredientFriendList"),
        card("小鸡日记", "chickenDiary", "visitFriendList")
    ),
    "AntStall" to listOf(
        card(null, "enable", "closeShopTime"),
        card("摊位管理", "pasteTicketType", "inviteOpenShopList"),
        card("新村任务", "taskList", "doTaskOnce"),
        card("助力与分享", "donate", "assistFriendList")
    ),
    "AntOrchard" to listOf(
        card(null, "enable", "orchardLinkGameTask"),
        card("农场施肥", "orchardSpreadManure", "orchardAutoChangeSeed"),
        card("兔子与亲密度", "orchardRabbitGain", "orchardTeamIntimacy"),
        card("合种组队", "orchardTeam", "orchardTeamMaxInvites"),
        card("庄园互通与助农", "orchardFarmLink", "orchardAgriSupport"),
        card("农场乐园与分享", "drawGameCenterAward", "assistFriendList"),
        card("抽抽乐（阿肥寻宝记）", "orchardChouChouLe", "OrchardChouChouLeTaskList"),
        card("自动果树", "orchardAutoHarvest", "orchardAutoPlantSeedList")
    ),
    "goldenbeans" to listOf(
        card(null, "enable", "goldenBeansCollectReward"),
        card("任务与兑换", "AutoGoldenBeansTaskList", "executeInterval")
    ),
    "AntSports" to listOf(
        card(null, "enable", "walkPaceMs"),
        card("运动任务", "sportsTasks", "AntSportsTaskList"),
        card("运动币与文体中心", "receiveCoinAsset", "tiyubiz"),
        card("同步步数与行走捐", "syncStepCount", "minExchangeCount"),
        card("健康岛", "threeHourDonate", "ISLAND_MAX_PIECES")
    ),
    "SesameSports" to listOf(
        card(null, "enable", "maxForwardPerRun")
    ),
    "AntMember" to listOf(
        card(null, "enable", "memberSign"),
        card("会员积分", "memberPointExchangeSecKill", "memberPointExchangeStockRefresh"),
        card("芝麻粒与芝麻积分", "collectSesame", "pointTreasureBox"),
        card("黄金票", "enableGoldTicketTask", "GoldTicketTaskList"),
        card("福利金", "welfareFund", "WelfareFundTaskList"),
        card("商家服务", "merchantSignIn", "merchantKMDK"),
        card("保障金", "insGroup", "insGainSumInsured")
    )
)

/** 只有这些模型保留模型名小节标题；「其他」分组由调用方单独标记为全部保留。 */
private val modelTitleWhitelist = setOf(
    "FriendCleanupModel", "FriendManage", "FriendAddModel", "SesameSports"
)

/** 拆卡后仍需要小节标题的指定分区，其余分区只留卡片，不写标题。 */
private val sectionTitleWhitelist = mapOf(
    "AntForestV2" to setOf("活力值", "6秒拼手速", "保护地", "青春特权"),
    "AntOcean" to setOf("AI摸鱼"),
    "AntSports" to setOf("健康岛"),
    "AntMember" to setOf("会员积分", "黄金票", "福利金", "商家服务", "保障金")
)

/** 旧配置键继续参与执行和读写，但界面只保留「助农行动(助农刮刮乐)」一个统一开关。 */
internal fun isMergedAgriLegacyField(modelCode: String, fieldCode: String): Boolean =
    modelCode == "AntOrchard" && fieldCode in setOf("supportAgriDraw", "supportAgriScratch")

private fun moveBefore(
    fields: List<ModelField<*>>,
    codes: List<String>,
    anchorCode: String
): List<ModelField<*>> {
    val moving = codes.mapNotNull { code -> fields.firstOrNull { it.code == code } }
    if (moving.isEmpty()) return fields
    val rest = fields.filterNot { it.code in codes }
    val anchor = rest.indexOfFirst { it.code == anchorCode }
    if (anchor < 0) return fields
    return rest.toMutableList().apply { addAll(anchor, moving) }
}

private fun moveAfter(
    fields: List<ModelField<*>>,
    codes: List<String>,
    anchorCode: String
): List<ModelField<*>> {
    val moving = codes.mapNotNull { code -> fields.firstOrNull { it.code == code } }
    if (moving.isEmpty()) return fields
    val rest = fields.filterNot { it.code in codes }
    val anchor = rest.indexOfFirst { it.code == anchorCode }
    if (anchor < 0) return fields
    return rest.toMutableList().apply { addAll(anchor + 1, moving) }
}

private fun orderedFields(modelCode: String, fields: List<ModelField<*>>): List<ModelField<*>> {
    val visibleFields = fields.filterNot { isMergedAgriLegacyField(modelCode, it.code) }
    return when (modelCode) {
        // 超时重启紧跟保持唤醒；活力值任务三项放在权益兑换前；3小时公益放在健康岛开关前。
        "BaseModel" -> moveAfter(visibleFields, listOf("timeoutRestart"), "stayAwake")
        "AntForestV2" -> moveBefore(
            visibleFields,
            listOf("receiveForestTaskAward", "AutoAntForestVitalityTaskList", "AntForestVitalityTaskList"),
            "vitalityExchangeBenefit"
        )
        "AntSports" -> moveBefore(visibleFields, listOf("threeHourDonate"), "neverLand")
        else -> visibleFields
    }
}

/**
 * 将一个模型的字段整理成多张小卡。没有显式规则的模型保持原来的「一个模型一张卡」。
 * 若后续上游增删字段，未覆盖的尾部字段并入最后一张卡，不会从界面丢失。
 */
internal fun layoutModelFields(
    modelCode: String,
    modelName: String,
    sourceFields: List<ModelField<*>>,
    showModelTitle: Boolean,
    keepAllModelTitles: Boolean = false
): List<FieldCardLayout> {
    val fields = orderedFields(modelCode, sourceFields)
    if (fields.isEmpty()) return emptyList()
    val modelTitle = modelName.takeIf {
        showModelTitle && (keepAllModelTitles || modelCode in modelTitleWhitelist)
    }
    val specs = fieldCardSpecs[modelCode]
    if (specs == null) {
        return listOf(FieldCardLayout(modelTitle, fields))
    }

    val result = ArrayList<FieldCardLayout>()
    var cursor = 0
    specs.forEachIndexed { index, spec ->
        if (cursor > fields.lastIndex) return@forEachIndexed
        val endIndex = (cursor..fields.lastIndex).firstOrNull { fields[it].code == spec.endCode } ?: -1
        val nextStartIndex = specs.getOrNull(index + 1)?.let { next ->
            (cursor..fields.lastIndex).firstOrNull { fields[it].code == next.startCode } ?: -1
        } ?: -1
        val lastIndex = when {
            endIndex >= cursor -> endIndex
            nextStartIndex > cursor -> nextStartIndex - 1
            else -> fields.lastIndex
        }
        if (lastIndex < cursor) return@forEachIndexed
        val sectionTitle = spec.title?.takeIf { it in sectionTitleWhitelist[modelCode].orEmpty() }
        val title = sectionTitle ?: if (index == 0) modelTitle else null
        result.add(FieldCardLayout(title, fields.subList(cursor, lastIndex + 1)))
        cursor = lastIndex + 1
    }
    if (cursor <= fields.lastIndex) {
        val tail = fields.subList(cursor, fields.size)
        if (result.isEmpty()) {
            result.add(FieldCardLayout(modelTitle, tail))
        } else {
            val last = result.removeAt(result.lastIndex)
            result.add(last.copy(fields = last.fields + tail))
        }
    }
    return result
}
