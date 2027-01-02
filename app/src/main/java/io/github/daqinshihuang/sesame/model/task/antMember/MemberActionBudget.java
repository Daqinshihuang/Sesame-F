package io.github.daqinshihuang.sesame.model.task.antMember;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.daqinshihuang.sesame.data.PerformanceMode;

/**
 * 会员（antMember）每日请求预算：按「uid + 北京业务日」落盘，限制签到、任务列表、积分凭证、
 * 黄金票、芝麻信用、我的快递、游戏中心宝箱等各类动作的每日请求次数。
 *
 * <p>现状问题（antMember/ 模块）：
 * <ul>
 *   <li>会员链路只有「当日完成/失败」布尔标记，没有「每日最多请求几次」的硬上限：
 *       任务失败、风控冷却到期、切号或重启进程后，同一批接口会按轮次重新累计请求，
 *       多账号/重试场景下请求数被无形放大，容易触发 1009 限流；</li>
 *   <li>{@code queryPointCert} 翻页与逐条领取只受单轮上限约束，跨轮累计次数不可见；</li>
 *   <li>黄金票收取/消费、芝麻粒上报/领取、快递任务、游戏中心宝箱等同样缺少跨轮、跨重启的预算。</li>
 * </ul>
 *
 * <p>通过 {@link Store} 持久化（接入方用 FileUtil 写到 {@code config/<uid>/member_daily_budget.json}），
 * JSON 含业务日 + 作用域（uid）+ counts；跨天自动清零、作用域不匹配时忽略旧数据、损坏按空预算。
 * 纯逻辑类，无 Android / Xposed 依赖，线程安全。
 */
public final class MemberActionBudget {

    /** 简易持久化接口；接入方用 FileUtil.readFromFile / write2File 实现。 */
    public interface Store {
        String read();

        void write(String content);
    }

    /** 会员签到（每日 1 次）。 */
    public static final String CAT_MEMBER_SIGN = "member.sign";
    /** 积分凭证分页（每页一次；默认最多 10 页/日）。 */
    public static final String CAT_CERT_PAGE = "cert.page";
    /** 积分凭证逐条领取。 */
    public static final String CAT_CERT_RECEIVE = "cert.receive";
    /** signPageTaskList 取数。 */
    public static final String CAT_TASK_FETCH = "task.fetch";
    /** queryAllStatusTaskList 取数。 */
    public static final String CAT_TASK_QUERY = "task.query";
    /** 会员/广告浏览任务执行（每完成一次 apply+execute 计 1）。 */
    public static final String CAT_TASK_APPLY = "task.apply";
    /** 广告任务（申请+完成）。 */
    public static final String CAT_AD_TASK = "ad.task";
    /** 黄金票签到。 */
    public static final String CAT_GOLD_SIGN = "gold.sign";
    /** 黄金票首页/福利中心收取。 */
    public static final String CAT_GOLD_COLLECT = "gold.collect";
    /** 黄金票提取（消费）。 */
    public static final String CAT_GOLD_CONSUME = "gold.consume";
    /** 黄金票任务报名/提交。 */
    public static final String CAT_GOLD_TASK = "gold.task";
    /** 芝麻信用任务上报。 */
    public static final String CAT_SESAME_TASK = "sesame.task";
    /** 芝麻粒反馈领取。 */
    public static final String CAT_SESAME_CLAIM = "sesame.claim";
    /** 芝麻粒每日签到。 */
    public static final String CAT_SESAME_SIGN = "sesame.sign";
    /** 芝麻树净化点击（单轮最多 100 次，与领奖分开计）。 */
    public static final String CAT_SESAME_TREE = "sesame.tree";
    /** 我的快递任务（推荐+普通）。 */
    public static final String CAT_EXPRESS_TASK = "express.task";
    /** 游戏中心会员场景宝箱领取。 */
    public static final String CAT_GAME_PRIZE = "game.prize";
    /** 芝麻炼金每日签到（查询 + 提交）。 */
    public static final String CAT_ALCHEMY_SIGN = "alchemy.sign";
    /** 芝麻炼金只读查询（主页 / 限时任务 / 入口列表 / 可用道具）。 */
    public static final String CAT_ALCHEMY_QUERY = "alchemy.query";
    /** 芝麻炼金写动作（炼金 / 使用道具 / 领取阶段奖励 / 限时补贴提交）。 */
    public static final String CAT_ALCHEMY_ACTION = "alchemy.action";
    /** 芝麻积分主页宝箱（查询 + 开启）。 */
    public static final String CAT_POINT_BOX = "point.box";
    /** 炼金金豆夺宝 index 查询（含小游戏回查轮询）。 */
    public static final String CAT_BEAN_INDEX = "bean.index";
    /** 炼金金豆每日签到。 */
    public static final String CAT_BEAN_SIGN = "bean.sign";
    /** 炼金金豆任务 finish / receive。 */
    public static final String CAT_BEAN_TASK = "bean.task";
    /** 芝麻粒换金豆。 */
    public static final String CAT_BEAN_EXCHANGE = "bean.exchange";
    /** 游戏中心签到（查询 + 签到）。 */
    public static final String CAT_GAME_SIGN = "game.sign";
    /** 游戏中心乐豆（查询 + 一键领取）。 */
    public static final String CAT_GAME_POINT_BALL = "game.pointball";
    /** 游戏中心赚现金任务轮询（home + taskList + 曝光上报）。 */
    public static final String CAT_GAME_P2E_POLL = "game.p2e.poll";
    /** 游戏中心赚现金任务动作（报名 / 完成 / 领取 / 浮球 / 厂商上报）。 */
    public static final String CAT_GAME_P2E_ACT = "game.p2e.act";
    /** 游戏中心赚现金签到。 */
    public static final String CAT_GAME_P2E_SIGN = "game.p2e.sign";
    /** 游戏中心赚现金抽金币。 */
    public static final String CAT_GAME_P2E_DRAW = "game.p2e.draw";
    /** 游戏中心零点赚现金提现（查询 / 提交 / 回查）。 */
    public static final String CAT_GAME_CASH = "game.cash";
    /** 小游戏厂商进度上报（游戏中心 / 金豆夺宝 / 农场金豆共用 Reporter）。 */
    public static final String CAT_GAME_MINIGAME = "game.minigame";
    /** 游戏中心赚现金曝光任务上报。 */
    public static final String CAT_GAME_EXPOSED = "game.exposed";
    /** 福利金每日签到。 */
    public static final String CAT_WELFARE_SIGN = "welfare.sign";
    /** 福利金任务列表查询。 */
    public static final String CAT_WELFARE_QUERY = "welfare.query";
    /** 福利金任务报名 / 完成触发。 */
    public static final String CAT_WELFARE_TASK = "welfare.task";
    /** 商家服务开通校验（transcodeCheck）。 */
    public static final String CAT_MERCHANT_CHECK = "merchant.check";
    /** 商家服务签到（攒钱金查询/执行、开门打卡查询/报名）。 */
    public static final String CAT_MERCHANT_SIGN = "merchant.sign";
    /** 商家服务任务 / 乐豆查询。 */
    public static final String CAT_MERCHANT_QUERY = "merchant.query";
    /** 商家服务任务完成 / 领取 / 动作上报。 */
    public static final String CAT_MERCHANT_ACTION = "merchant.action";
    /** 蚂蚁保障只读查询（保障金列表 / 抽奖资格 / 安心豆账户 / 兑换详情）。 */
    public static final String CAT_INSURANCE_QUERY = "insurance.query";
    /** 蚂蚁保障领取动作（保障金 / 抽奖 / 签到 / 兑换）。 */
    public static final String CAT_INSURANCE_ACTION = "insurance.action";
    /** 青春特权只读查询（签到模型 / 任务模型 / 抽奖首页 / 体验金查询）。 */
    public static final String CAT_YOUTH_QUERY = "youth.query";
    /** 青春特权动作（签到 / 报名 / 完成 / 体验金触发 / 十连抽）。 */
    public static final String CAT_YOUTH_ACTION = "youth.action";
    /** 包裹游历只读查询（奖励 / 账户 / 棋盘 / 任务列表）。 */
    public static final String CAT_PARCEL_QUERY = "parcel.query";
    /** 包裹游历动作（一键领取 / 任务触发 / 棋盘报名 / 掷骰 / 领奖）。 */
    public static final String CAT_PARCEL_ACTION = "parcel.action";
    /** 会员兑换拉库浏览流（导航分类 / 专区 / 积分区间流 / 翻页 / 闪蝶 / 热门）。 */
    public static final String CAT_EXCHANGE_BROWSE = "exchange.browse";
    /** 会员兑换详情补全 / 库存刷新（querySingleBenefitDetail）。 */
    public static final String CAT_EXCHANGE_DETAIL = "exchange.detail";
    /** 会员兑换搜索（关键词补充 / 按名称查找）。 */
    public static final String CAT_EXCHANGE_SEARCH = "exchange.search";
    /** 会员积分余额查询（queryMemberInfo / 通道探测）。 */
    public static final String CAT_EXCHANGE_BALANCE = "exchange.balance";
    /** 会员积分普通兑换动作（纯积分兑换 / 混合支付换算）。 */
    public static final String CAT_EXCHANGE_ACTION = "exchange.action";
    /**
     * 用户在权益页手动点「兑换」的动作（纯积分兑换 / 混合支付）。
     * <p>与后台任务的 {@link #CAT_EXCHANGE_ACTION} 分开计数：后台一轮批量兑换就可能吃掉
     * 20 次额度，用户再点只会被预算挡下、看起来像「点了没反应」。
     */
    public static final String CAT_EXCHANGE_MANUAL = "exchange.manual";
    /** 会员积分整点秒杀兑换（毫秒级连打，独立分类防误刷）。 */
    public static final String CAT_EXCHANGE_SECKILL = "exchange.seckill";
    /** 金豆夺宝主页 / 数据同步 / 任务列表拉取（index / sync / 两入口 pull）。 */
    public static final String CAT_GB_HOME = "gb.home";
    /** 金豆夺宝每日签到（checkIn）。 */
    public static final String CAT_GB_SIGN = "gb.sign";
    /** 金豆夺宝营销弹窗触发（fire）。 */
    public static final String CAT_GB_POPUP = "gb.popup";
    /** 金豆夺宝任务完成 / 领奖 / 伪申报（submitTask / claimAward / doFarmTask）。 */
    public static final String CAT_GB_TASK = "gb.task";
    /** 金豆乐园列表查询与抽奖（queryGameList / drawGameCenterAward）。 */
    public static final String CAT_GB_GAME = "gb.game";
    /** 金猫矿工首页 / 抓取 / 同步（miner.index / miner.grab / pull）。 */
    public static final String CAT_GB_MINER = "gb.miner";
    /** 金豆换豆（肥料换豆 / 芝麻粒换豆）。 */
    public static final String CAT_GB_EXCHANGE = "gb.exchange";
    /** 金豆商城列表与订单回查（itemList / queryExchangeOrders）。 */
    public static final String CAT_GB_MALL_QUERY = "gb.mall.query";
    /** 金豆商城兑换（exchangeBenefit）。 */
    public static final String CAT_GB_MALL_ACTION = "gb.mall.action";
    /** 蚂蚁新村自家主页 / 摊位列表 / 结余结算 / 邀请排行（self.home / shop.list / settle* / rank.invite.open）。 */
    public static final String CAT_STALL_HOME = "stall.home";
    /** 蚂蚁新村好友主页查询（friend.home，含摆摊选友 / 贴罚单预查）。 */
    public static final String CAT_STALL_FRIEND = "stall.friend";
    /** 蚂蚁新村任务链路（task.list / sign / finish / award / xlight 广告任务）。 */
    public static final String CAT_STALL_TASK = "stall.task";
    /** 蚂蚁新村摊位动作（摆摊 / 收摊 / 收摊预检 / 请走小摊 / 一键邀请摆摊）。 */
    public static final String CAT_STALL_SHOP = "stall.shop";
    /** 蚂蚁新村肥料链路（查询 / 收取 / 丢肥料 / 损失列表）。 */
    public static final String CAT_STALL_MANURE = "stall.manure";
    /** 蚂蚁新村分享助力与邀请开通（shareP2P / 助力 / 邀请注册）。 */
    public static final String CAT_STALL_HELP = "stall.help";
    /** 蚂蚁新村公益捐赠（信封 / 项目列表 / 详情 / 捐赠）。 */
    public static final String CAT_STALL_PROJECT = "stall.project";
    /** 蚂蚁新村贴罚单（找下一个好友 / 贴罚单）。 */
    public static final String CAT_STALL_TICKET = "stall.ticket";
    /** 蚂蚁新村其它动作（排行捐赠 / 解锁新村 / 路线图 / 拉起 schema）。 */
    public static final String CAT_STALL_OTHER = "stall.other";
    /** 神奇海洋主页链路（状态 / 主页 / 海域详情 / 章节 / 道具列表 / 收能量 / 开神秘海域 / 修复海域）。 */
    public static final String CAT_OCEAN_HOME = "ocean.home";
    /** 神奇海洋好友链路（排行榜 / 补标记 / 好友页 / 清理海域 / 帮好友清理）。 */
    public static final String CAT_OCEAN_FRIEND = "ocean.friend";
    /** 神奇海洋普通任务（任务列表 / 完成 / 领奖）。 */
    public static final String CAT_OCEAN_TASK = "ocean.task";
    /** 神奇海洋潘多拉复刻（复刻主页 / 收集 / 解锁阶段 / 复刻任务 / 领奖）。 */
    public static final String CAT_OCEAN_REPLICA = "ocean.replica";
    /** 神奇海洋拼图 / 道具（万能拼图查询与使用 / 鱼列表 / 道具兑换）。 */
    public static final String CAT_OCEAN_PROP = "ocean.prop";
    /** 神奇海洋每日答题（取题 / 提交 / 上报）。 */
    public static final String CAT_OCEAN_ANSWER = "ocean.answer";
    /** 神奇海洋摸鱼（状态 / 主页 / 画鱼 / 解救 / 点赞 / 收点赞 / 摸鱼循环）。 */
    public static final String CAT_OCEAN_ANTFISH = "ocean.antfish";
    /** 神奇海洋摸鱼任务（任务列表 / 完成 / 领奖）。 */
    public static final String CAT_OCEAN_ANTFISH_TASK = "ocean.antfish.task";
    /** 神奇海洋其它（未归类 / 老入口）。 */
    public static final String CAT_OCEAN_OTHER = "ocean.other";
    /** 神奇物种主页链路（状态 / 主页 / 成就 / 勋章配置）。 */
    public static final String CAT_DODO_HOME = "dodo.home";
    /** 神奇物种任务链路（入口 / 任务列表 / 完成 / 领奖）。 */
    public static final String CAT_DODO_TASK = "dodo.task";
    /** 神奇物种抽卡（每日抽卡 / 帮好友抽卡）。 */
    public static final String CAT_DODO_COLLECT = "dodo.collect";
    /** 神奇物种道具（道具列表 / 使用道具）。 */
    public static final String CAT_DODO_PROP = "dodo.prop";
    /** 神奇物种图鉴（图鉴列表 / 图鉴详情 / 动物列表 / 合成勋章）。 */
    public static final String CAT_DODO_BOOK = "dodo.book";
    /** 神奇物种赠卡（social）。 */
    public static final String CAT_DODO_GIFT = "dodo.gift";
    /** 神奇物种好友列表（帮抽查好友）。 */
    public static final String CAT_DODO_FRIEND = "dodo.friend";
    /** 神奇物种刮卡（scratchCard）。 */
    public static final String CAT_DODO_CARD = "dodo.card";
    /** 神奇物种其它（未归类）。 */
    public static final String CAT_DODO_OTHER = "dodo.other";
    /** 运动中心主页与状态（首页 / 任务面板 / 能量气泡模块 / 基础信息 / 用户资产查询）。 */
    public static final String CAT_SPORTS_HOME = "sports.home";
    /** 运动中心运动币任务（任务面板 / 报名 / 完成 / 签到）。 */
    public static final String CAT_SPORTS_TASK = "sports.task";
    /** 运动中心行走路线（主题 / 世界地图 / 城市路线 / 路线详情 / 加入 / 行走 / 宝箱 / 奖励）。 */
    public static final String CAT_SPORTS_WALK = "sports.walk";
    /** 运动中心公益捐步（捐步记录 / 公益项目 / 捐步 / 兑换）。 */
    public static final String CAT_SPORTS_DONATE = "sports.donate";
    /** 运动中心文体中心（任务组 / 任务完成 / 权益领取 / 竞猜 / 路线地图）。 */
    public static final String CAT_SPORTS_MAP = "sports.map";
    /** 运动中心抢好友俱乐部（俱乐部主页 / 成员训练 / 抢购 / 气泡 / 排行榜）。 */
    public static final String CAT_SPORTS_CLUB = "sports.club";
    /** 运动中心运动币兑好礼（商品详情 / 兑换 / 兑换记录）。 */
    public static final String CAT_SPORTS_ITEM = "sports.item";
    /** 运动中心悦动健康岛（签到 / 任务中心 / 能量泵 / 建岛 / 切岛 / 碎片兑换）。 */
    public static final String CAT_SPORTS_ISLAND = "sports.island";
    /** 运动中心其它（未归类 / 授权校验）。 */
    public static final String CAT_SPORTS_OTHER = "sports.other";
    /** 体育乐游记主页与状态（活动探测 / 状态 / 首页 / 体力刷新）。 */
    public static final String CAT_DOGSPORT_HOME = "dogsport.home";
    /** 体育乐游记签到（每日签到 / 连签位查询 / 连签）。 */
    public static final String CAT_DOGSPORT_SIGN = "dogsport.sign";
    /** 体育乐游记任务中心（任务列表 / preDone / done / 详情 / 点商品 / 领奖）。 */
    public static final String CAT_DOGSPORT_TASK = "dogsport.task";
    /** 体育乐游记前进（forward）。 */
    public static final String CAT_DOGSPORT_FORWARD = "dogsport.forward";
    /** 体育乐游记游玩记录（记录列表 / 切换城市 / 可领奖列表 / 选奖）。 */
    public static final String CAT_DOGSPORT_RECORD = "dogsport.record";
    /** 体育乐游记天天开蚌（状态 / 签到 / 开蚌）。 */
    public static final String CAT_DOGSPORT_CLAM = "dogsport.clam";
    /** 体育乐游记天天挖矿（状态 / 签到 / 收矿）。 */
    public static final String CAT_DOGSPORT_MINING = "dogsport.mining";
    /** 体育乐游记周周刮刮乐。 */
    public static final String CAT_DOGSPORT_SCRATCH = "dogsport.scratch";
    /** 体育乐游记其它（未归类）。 */
    public static final String CAT_DOGSPORT_OTHER = "dogsport.other";

    /** 蚂蚁庄园主页/进入/同步/装扮等状态查询。 */
    public static final String CAT_FARM_HOME = "farm.home";
    /** 蚂蚁庄园投喂/道具/召回/睡觉起床。 */
    public static final String CAT_FARM_FEED = "farm.feed";
    /** 蚂蚁庄园好友互助（访问/帮喂/打赏/通知/邀请）。 */
    public static final String CAT_FARM_FRIEND = "farm.friend";
    /** 蚂蚁庄园任务列表/申报/领奖/答题/签到。 */
    public static final String CAT_FARM_TASK = "farm.task";
    /** 蚂蚁庄园收蛋/收肥/礼包/礼盒。 */
    public static final String CAT_FARM_HARVEST = "farm.harvest";
    /** 小鸡厨房/小鸡大厨（做菜/食材/垃圾）。 */
    public static final String CAT_FARM_KITCHEN = "farm.kitchen";
    /** 小鸡家庭/小鸡日记/小队合作。 */
    public static final String CAT_FARM_CHICKEN = "farm.chicken";
    /** 小鸡乐园/抽抽乐/乐园商店/视频任务。 */
    public static final String CAT_FARM_GAME = "farm.game";
    /** 公益捐蛋/爱心鸡结号。 */
    public static final String CAT_FARM_DONATE = "farm.donate";
    /** 蚂蚁庄园其它（未归类）。 */
    public static final String CAT_FARM_OTHER = "farm.other";

    /** 芭芭农场主页/进园/同步/种子列表/额外信息。 */
    public static final String CAT_ORCHARD_HOME = "orchard.home";
    /** 芭芭农场照料：施肥/除草/雇工/切换场景。 */
    public static final String CAT_ORCHARD_CARE = "orchard.care";
    /** 芭芭农场收获与种植（选种/换种/自动收获）。 */
    public static final String CAT_ORCHARD_HARVEST = "orchard.harvest";
    /** 芭芭农场任务列表/申报/领奖/签到/任务肥料。 */
    public static final String CAT_ORCHARD_TASK = "orchard.task";
    /** 芭芭农场好友助力/合种队伍/小队亲密度/回访奖励。 */
    public static final String CAT_ORCHARD_FRIEND = "orchard.friend";
    /** 芭芭农场抽奖：抽抽乐/七日礼包/开宝箱/砸金蛋/助农刮卡。 */
    public static final String CAT_ORCHARD_DRAW = "orchard.draw";
    /** 芭芭农场活动：子地块/许愿/居民营地/限时挑战/余额宝。 */
    public static final String CAT_ORCHARD_ACTIVITY = "orchard.activity";
    /** 芭芭农场广告权益：扩展广告/施肥礼包广告/任务肥料。 */
    public static final String CAT_ORCHARD_AD = "orchard.ad";
    /** 芭芭农场乐园与游戏：游戏中心/乐园可选游戏/游戏时长/游戏事件。 */
    public static final String CAT_ORCHARD_GAME = "orchard.game";
    /** 芭芭农场其它（未归类）。 */
    public static final String CAT_ORCHARD_OTHER = "orchard.other";

    /** 蚂蚁森林主页与状态（主页/榜单/动态/配置/主页道具查询）。 */
    public static final String CAT_FOREST_HOME = "forest.home";
    /** 蚂蚁森林收能量与偷能量（自己/好友/批量/返能/赠能/保护罩）。 */
    public static final String CAT_FOREST_COLLECT = "forest.collect";
    /** 蚂蚁森林任务与领奖（活力值/绿色行动/签到/任务容器）。 */
    public static final String CAT_FOREST_TASK = "forest.task";
    /** 蚂蚁森林游戏与能量雨（乐园/能量雨/打地鼠/对战/广告答题）。 */
    public static final String CAT_FOREST_GAME = "forest.game";
    /** 蚂蚁森林道具与装扮（道具查询/消费/赠送/装扮）。 */
    public static final String CAT_FOREST_PROP = "forest.prop";
    /** 蚂蚁森林合种与好友（合种浇水/真爱合种/换树）。 */
    public static final String CAT_FOREST_TEAM = "forest.team";
    /** 蚂蚁森林巡逻与保护地（巡护/保护地前进/换巡逻/动物伙伴）。 */
    public static final String CAT_FOREST_PATROL = "forest.patrol";
    /** 蚂蚁森林大富翁（地图/骰子/事件/生物）。 */
    public static final String CAT_FOREST_MONOPOLY = "forest.monopoly";
    /** 蚂蚁森林商城与绿色生活（活力值商店/森林集市/绿色行动/绿植浏览）。 */
    public static final String CAT_FOREST_MALL = "forest.mall";
    /** 蚂蚁森林其它（未归类）。 */
    public static final String CAT_FOREST_OTHER = "forest.other";

    /** 绿色经营主页与状态（首页/配置/开通状态）。 */
    public static final String CAT_GF_HOME = "gf.home";
    /** 绿色经营金币收取（自身金币批量收取）。 */
    public static final String CAT_GF_COLLECT = "gf.collect";
    /** 绿色经营金币巡查与好友收取（排行/好友页/批量收取）。 */
    public static final String CAT_GF_STEAL = "gf.steal";
    /** 绿色经营签到（签到查询/触发/回读）。 */
    public static final String CAT_GF_SIGN = "gf.sign";
    /** 绿色经营行为打卡（打卡记录查询/提交/回读）。 */
    public static final String CAT_GF_TICK = "gf.tick";
    /** 绿色经营公益捐助（过期金币查询/项目列表/捐助）。 */
    public static final String CAT_GF_DONATE = "gf.donate";
    /** 绿色经营推广任务（任务查询/触发/状态复查）。 */
    public static final String CAT_GF_TASK = "gf.task";
    /** 绿色经营活动与评级奖品（奖品查询/领取）。 */
    public static final String CAT_GF_CAMP = "gf.camp";
    /** 绿色经营绿色评级（评级任务/提交/状态）。 */
    public static final String CAT_GF_PROVE = "gf.prove";
    /** 绿色经营其它（未归类）。 */
    public static final String CAT_GF_OTHER = "gf.other";

    /** 读书听书主页与任务中心（任务中心/首页/广告位查询）。 */
    public static final String CAT_BOOK_HOME = "book.home";
    /** 读书听书阅读内容与同步（章节内容/阅读同步）。 */
    public static final String CAT_BOOK_READ = "book.read";
    /** 读书听书阅读能量查询（森林能量累计回读）。 */
    public static final String CAT_BOOK_ENERGY = "book.energy";
    /** 读书听书任务申报与领奖（任务完成/领取奖励）。 */
    public static final String CAT_BOOK_TASK = "book.task";
    /** 读书听书宝箱查询与开启。 */
    public static final String CAT_BOOK_BOX = "book.box";
    /** 读书听书听书播放页与进度同步。 */
    public static final String CAT_BOOK_LISTEN = "book.listen";
    /** 读书听书专辑详情与音源。 */
    public static final String CAT_BOOK_ALBUM = "book.album";
    /** 读书听书广告任务（广告位层/任务查询/完成）。 */
    public static final String CAT_BOOK_ADS = "book.ads";
    /** 读书听书书籍目录与详情。 */
    public static final String CAT_BOOK_CATALOG = "book.catalog";
    /** 读书听书其它（未归类）。 */
    public static final String CAT_BOOK_OTHER = "book.other";

    /** 保护生态首页与项目/保护地列表（地图树苗、可兑换项目列表）。 */
    public static final String CAT_PROTECT_HOME = "protect.home";
    /** 保护生态合种列表与明细（合种列表、合种详情）。 */
    public static final String CAT_PROTECT_COOP = "protect.coop";
    /** 保护生态合种浇水与排行（合种浇水、日/总排行）。 */
    public static final String CAT_PROTECT_COOPWATER = "protect.coopwater";
    /** 保护生态森林与保护地查询（单项目可兑换详情）。 */
    public static final String CAT_PROTECT_TREE = "protect.tree";
    /** 保护生态保护兑换与点亮（森林/保护地/护林员兑换与动物证书）。 */
    public static final String CAT_PROTECT_EXCHANGE = "protect.exchange";
    /** 保护生态碳中和助力（马拉松 / 古树医生）。 */
    public static final String CAT_PROTECT_CARBON = "protect.carbon";
    /** 保护生态能量PK古树（赛季地图 / 关卡 / 浇水）。 */
    public static final String CAT_PROTECT_PK = "protect.pk";
    /** 保护生态海洋查询（保护地列表与详情）。 */
    public static final String CAT_PROTECT_OCEAN = "protect.ocean";
    /** 保护生态海洋兑换（净滩保护兑换）。 */
    public static final String CAT_PROTECT_OCEANEX = "protect.oceanex";
    /** 保护生态其它（未归类）。 */
    public static final String CAT_PROTECT_OTHER = "protect.other";

    /** 小镇首页与房屋/地块/商店查询（房屋产品、我的房屋、我的地块、商品列表）。 */
    public static final String CAT_TOWN_HOME = "town.home";
    /** 小镇任务列表与领奖（任务查询、触发任务奖励）。 */
    public static final String CAT_TOWN_TASK = "town.task";
    /** 小镇签到（签到状态、签到）。 */
    public static final String CAT_TOWN_SIGN = "town.sign";
    /** 小镇收金与气球收集（房屋收金、可收气球、目标气球）。 */
    public static final String CAT_TOWN_COLLECT = "town.collect";
    /** 小镇建造与地块购买（建房、买地）。 */
    public static final String CAT_TOWN_BUILD = "town.build";
    /** 小镇场景任务（场景任务查询、完成任务）。 */
    public static final String CAT_TOWN_QUEST = "town.quest";
    /** 小镇用户信息与分享（分数、分享 ID、凤蝶数据）。 */
    public static final String CAT_TOWN_USER = "town.user";
    /** 小镇人群匹配（matchCrowd）。 */
    public static final String CAT_TOWN_CROWD = "town.crowd";
    /** 小镇应用配置查询（queryAppInfo）。 */
    public static final String CAT_TOWN_CONFIG = "town.config";
    /** 小镇其它（未归类）。 */
    public static final String CAT_TOWN_OTHER = "town.other";

    /** 消费金首页信息（消费金 index）。 */
    public static final String CAT_CG_INDEX = "cg.index";
    /** 消费金任务列表（taskV2.index）。 */
    public static final String CAT_CG_TASK = "cg.task";
    /** 消费金任务报名（taskV2.trigger / SIGN_UP）。 */
    public static final String CAT_CG_SIGNUP = "cg.signup";
    /** 消费金任务提交（taskV2.trigger / SEND）。 */
    public static final String CAT_CG_SEND = "cg.send";
    /** 消费金任务领奖（taskV2.trigger / RECEIVE）。 */
    public static final String CAT_CG_RECEIVE = "cg.receive";
    /** 消费金签到日历查询（task.signin.calendar）。 */
    public static final String CAT_CG_SIGN = "cg.sign";
    /** 消费金签到开箱（task.openBoxAward）。 */
    public static final String CAT_CG_BOX = "cg.box";
    /** 消费金投币抽奖（index.promo.trigger）。 */
    public static final String CAT_CG_PROMO = "cg.promo";
    /** 消费金广告回执（send.promo.advertisement）。 */
    public static final String CAT_CG_ADS = "cg.ads";
    /** 消费金其它（未归类）。 */
    public static final String CAT_CG_OTHER = "cg.other";

    /** 古树首页与城市概览（homePage）。 */
    public static final String CAT_TREE_HOME = "tree.home";
    /** 古树区县详情与古树列表（districtDetail）。 */
    public static final String CAT_TREE_DISTRICT = "tree.district";
    /** 古树项目详情（projectDetail）。 */
    public static final String CAT_TREE_PROJECT = "tree.project";
    /** 古树保护（protect）。 */
    public static final String CAT_TREE_PROTECT = "tree.protect";
    /** 古树兑换列表（queryTreeItemsForExchange）。 */
    public static final String CAT_TREE_EXCHANGE = "tree.exchange";
    /** 古树其它（未归类）。 */
    public static final String CAT_TREE_OTHER = "tree.other";

    /** 游戏任务组件查询（queryGameComponent 组件信息与进入前查询）。 */
    public static final String CAT_TASKALT_COMPONENT = "taskalt.component";
    /** 游戏任务进入与首帧上报（submitUserAction / submitEvent / submitUserPlayDurationAction）。 */
    public static final String CAT_TASKALT_ENTER = "taskalt.enter";
    /** 游戏中心奖励领取（drawGameCenterAward）。 */
    public static final String CAT_TASKALT_AWARD = "taskalt.award";
    /** 游戏中心补量（queryHomePage / completeBrowseTask / batchReceiveTaskPrize / queryRecommendGames）。 */
    public static final String CAT_TASKALT_BROWSE = "taskalt.browse";
    /** 频道浮动球（channeltask.floatingball.consult / complete）。 */
    public static final String CAT_TASKALT_FLOATING = "taskalt.floating";
    /** 流水任务落地链接查询（queryCallAppSchema 取 userToken）。 */
    public static final String CAT_TASKALT_SCHEMA = "taskalt.schema";
    /** 游戏组件固定奖励领取（receiveLadderTaskPrize / walkgrid.receiveZlTaskPrize）。 */
    public static final String CAT_TASKALT_PRIZE = "taskalt.prize";
    /** 淘宝任务上报（notifyAlipayTaskFinish）。 */
    public static final String CAT_TASKALT_TAOBAO = "taskalt.taobao";
    /** 淘宝人生任务上报（taobaolife antFinishTask）。 */
    public static final String CAT_TASKALT_TAOLIFE = "taskalt.taolife";
    /** 游戏任务其它（未归类）。 */
    public static final String CAT_TASKALT_OTHER = "taskalt.other";

    /** 奖励任务通用查询（IsolatedRewardTask.Run.query / onceToday）。 */
    public static final String CAT_REWARD_QUERY = "reward.query";
    /** 天天赚现金签到日历查询（signStatusQuery）。 */
    public static final String CAT_REWARD_CASH_STATUS = "reward.cash.status";
    /** 天天赚现金累计收益查询（benefitInfosQuery）。 */
    public static final String CAT_REWARD_CASH_BENEFIT = "reward.cash.benefit";
    /** 天天赚现金签到（doSign）。 */
    public static final String CAT_REWARD_CASH_SIGN = "reward.cash.sign";
    /** 天天赚现金满额领取（receiveCash）。 */
    public static final String CAT_REWARD_CASH_RECEIVE = "reward.cash.receive";
    /** 天天赚现金任务列表探针（调试日志开启时的查询/领取探测）。 */
    public static final String CAT_REWARD_CASH_PROBE = "reward.cash.probe";
    /** 奖励任务其它（未归类）。 */
    public static final String CAT_REWARD_OTHER = "reward.other";

    /** 其他任务-好家无忧卡签到日历查询。 */
    public static final String CAT_OTHER_HAOJIA_SIGN_QUERY = "other.haojia.sign.query";
    /** 其他任务-好家无忧卡签到。 */
    public static final String CAT_OTHER_HAOJIA_SIGN = "other.haojia.sign";
    /** 其他任务-好家无忧卡任务列表查询。 */
    public static final String CAT_OTHER_HAOJIA_TASK_QUERY = "other.haojia.task.query";
    /** 其他任务-好家无忧卡任务提交。 */
    public static final String CAT_OTHER_HAOJIA_TASK_APPLY = "other.haojia.task.apply";
    /** 其他任务-赚工分任务列表查询。 */
    public static final String CAT_OTHER_JOB_QUERY = "other.job.query";
    /** 其他任务-赚工分任务领取。 */
    public static final String CAT_OTHER_JOB_APPLY = "other.job.apply";
    /** 其他任务-赚工分任务提交。 */
    public static final String CAT_OTHER_JOB_PROCESS = "other.job.process";
    /** 其他任务-赚工分签到。 */
    public static final String CAT_OTHER_JOB_SIGN = "other.job.sign";
    /** 其他任务-未归类。 */
    public static final String CAT_OTHER_OTHER = "other.other";
    /** 会员积分-积分许愿（batchDecide/consult/wishMake 共用一份日预算）。 */
    public static final String CAT_MEMBER_WISH = "member.wish";

    /** 好友管理-删除单向好友。 */
    public static final String CAT_FM_DELETE = "friendmanage.delete";
    /** 好友管理-设置好友备注。 */
    public static final String CAT_FM_REMARK = "friendmanage.remark";
    /** 好友管理-未归类。 */
    public static final String CAT_FM_OTHER = "friendmanage.other";

    /** 视频红包-钱包查询（wallet.v2）。 */
    public static final String CAT_VR_WALLET = "video.wallet";
    /** 视频红包-预约可用任务（reserve）。 */
    public static final String CAT_VR_RESERVE = "video.reserve";
    /** 视频红包-未归类。 */
    public static final String CAT_VR_OTHER = "video.other";

    /** 新村答题-获取问题（getQuestion）。 */
    public static final String CAT_RD_QUESTION = "reading.question";
    /** 新村答题-提交答案（submitAnswer）。 */
    public static final String CAT_RD_ANSWER = "reading.answer";
    /** 新村答题-未归类。 */
    public static final String CAT_RD_OTHER = "reading.other";

    /** 自动加好友-发送好友申请（addFriendRequest）。 */
    public static final String CAT_FRIEND_ADD = "friend.add";
    /** 自动加好友-推荐好友列表（getRecommendList）。 */
    public static final String CAT_FRIEND_RECOMMEND = "friend.recommend";
    /** 自动加好友-甜品大战排行（queryDessertBattleRankInfo）。 */
    public static final String CAT_FRIEND_RANK = "friend.rank";
    /** 自动加好友-未归类。 */
    public static final String CAT_FRIEND_OTHER = "friend.other";

    /** 基础配置-自主调用 RPC 列表（rpcRequestList）。 */
    public static final String CAT_BASE_RPC = "base.rpc";

    /** 种花大作战-登录/会话（apiLogin）。 */
    public static final String CAT_PLANTING_AUTH = "planting.auth";
    /** 种花大作战-查询类（任务/活动/配置/状态，多为 GET）。 */
    public static final String CAT_PLANTING_QUERY = "planting.query";
    /** 种花大作战-动作类（签到/领奖/使用/浇水/助力/抽奖/上报）。 */
    public static final String CAT_PLANTING_ACTION = "planting.action";
    /** 种花大作战-口令池等其它请求。 */
    public static final String CAT_PLANTING_OTHER = "planting.other";

    /** 游戏任务补做-查询类（queryGameComponent 等）。 */
    public static final String CAT_GAMECOMPLETE_QUERY = "gamecomplete.query";
    /** 游戏任务补做-动作类（submitUserAction / submitEvent / 游玩时长上报）。 */
    public static final String CAT_GAMECOMPLETE_ACTION = "gamecomplete.action";
    /** 跳转任务补做（淘宝生活 mtop.aplatform.taobaolife.get）。 */
    public static final String CAT_GAMECOMPLETE_THIRD = "gamecomplete.third";
    /** 会员积分流水同步（queryMemberInfo / queryPointRecordV2 翻页）。 */
    public static final String CAT_POINT_LEDGER = "point.ledger";

    /** 默认各分类每日上限（保守值；按真机实测可调）。 */
    public static Map<String, Integer> defaultLimits() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put(CAT_MEMBER_SIGN, 3);
        m.put(CAT_CERT_PAGE, 30);
        m.put(CAT_CERT_RECEIVE, 40);
        m.put(CAT_TASK_FETCH, 20);
        m.put(CAT_TASK_QUERY, 20);
        m.put(CAT_TASK_APPLY, 60);
        m.put(CAT_AD_TASK, 20);
        m.put(CAT_GOLD_SIGN, 1);
        m.put(CAT_GOLD_COLLECT, 3);
        m.put(CAT_GOLD_CONSUME, 5);
        m.put(CAT_GOLD_TASK, 20);
        m.put(CAT_SESAME_TASK, 20);
        m.put(CAT_SESAME_CLAIM, 20);
        m.put(CAT_SESAME_SIGN, 1);
        m.put(CAT_SESAME_TREE, 100);
        m.put(CAT_EXPRESS_TASK, 12);
        m.put(CAT_GAME_PRIZE, 40);
        m.put(CAT_ALCHEMY_SIGN, 2);
        m.put(CAT_ALCHEMY_QUERY, 20);
        m.put(CAT_ALCHEMY_ACTION, 30);
        m.put(CAT_POINT_BOX, 10);
        m.put(CAT_BEAN_INDEX, 30);
        m.put(CAT_BEAN_SIGN, 2);
        m.put(CAT_BEAN_TASK, 20);
        m.put(CAT_BEAN_EXCHANGE, 3);
        m.put(CAT_GAME_SIGN, 4);
        m.put(CAT_GAME_POINT_BALL, 4);
        m.put(CAT_GAME_P2E_POLL, 120);
        m.put(CAT_GAME_P2E_ACT, 160);
        m.put(CAT_GAME_P2E_SIGN, 4);
        m.put(CAT_GAME_P2E_DRAW, 4);
        m.put(CAT_GAME_CASH, 12);
        m.put(CAT_GAME_MINIGAME, 80);
        m.put(CAT_GAME_EXPOSED, 24);
        m.put(CAT_WELFARE_SIGN, 2);
        m.put(CAT_WELFARE_QUERY, 60);
        m.put(CAT_WELFARE_TASK, 60);
        m.put(CAT_MERCHANT_CHECK, 12);
        m.put(CAT_MERCHANT_SIGN, 8);
        m.put(CAT_MERCHANT_QUERY, 40);
        m.put(CAT_MERCHANT_ACTION, 60);
        m.put(CAT_INSURANCE_QUERY, 60);
        m.put(CAT_INSURANCE_ACTION, 20);
        m.put(CAT_YOUTH_QUERY, 80);
        m.put(CAT_YOUTH_ACTION, 40);
        m.put(CAT_PARCEL_QUERY, 60);
        m.put(CAT_PARCEL_ACTION, 80);
        m.put(CAT_EXCHANGE_BROWSE, 420);
        m.put(CAT_EXCHANGE_DETAIL, 600);
        m.put(CAT_EXCHANGE_SEARCH, 120);
        m.put(CAT_EXCHANGE_BALANCE, 120);
        m.put(CAT_EXCHANGE_ACTION, 20);
        m.put(CAT_EXCHANGE_MANUAL, 20);
        m.put(CAT_EXCHANGE_SECKILL, 360);
        m.put(CAT_GB_HOME, 300);
        m.put(CAT_GB_SIGN, 8);
        m.put(CAT_GB_POPUP, 12);
        m.put(CAT_GB_TASK, 240);
        m.put(CAT_GB_GAME, 120);
        m.put(CAT_GB_MINER, 120);
        m.put(CAT_GB_EXCHANGE, 40);
        m.put(CAT_GB_MALL_QUERY, 120);
        m.put(CAT_GB_MALL_ACTION, 30);
        m.put(CAT_STALL_HOME, 80);
        m.put(CAT_STALL_FRIEND, 160);
        m.put(CAT_STALL_TASK, 160);
        m.put(CAT_STALL_SHOP, 60);
        m.put(CAT_STALL_MANURE, 40);
        m.put(CAT_STALL_HELP, 80);
        m.put(CAT_STALL_PROJECT, 60);
        m.put(CAT_STALL_TICKET, 120);
        m.put(CAT_STALL_OTHER, 40);
        m.put(CAT_OCEAN_HOME, 320);
        m.put(CAT_OCEAN_FRIEND, 240);
        m.put(CAT_OCEAN_TASK, 160);
        m.put(CAT_OCEAN_REPLICA, 80);
        m.put(CAT_OCEAN_PROP, 200);
        m.put(CAT_OCEAN_ANSWER, 12);
        m.put(CAT_OCEAN_ANTFISH, 300);
        m.put(CAT_OCEAN_ANTFISH_TASK, 80);
        m.put(CAT_OCEAN_OTHER, 60);
        m.put(CAT_DODO_HOME, 160);
        m.put(CAT_DODO_TASK, 240);
        m.put(CAT_DODO_COLLECT, 60);
        m.put(CAT_DODO_PROP, 120);
        m.put(CAT_DODO_BOOK, 480);
        m.put(CAT_DODO_GIFT, 120);
        m.put(CAT_DODO_FRIEND, 40);
        m.put(CAT_DODO_CARD, 200);
        m.put(CAT_DODO_OTHER, 40);
        m.put(CAT_SPORTS_HOME, 160);
        m.put(CAT_SPORTS_TASK, 200);
        m.put(CAT_SPORTS_WALK, 240);
        m.put(CAT_SPORTS_DONATE, 60);
        m.put(CAT_SPORTS_MAP, 80);
        m.put(CAT_SPORTS_CLUB, 200);
        m.put(CAT_SPORTS_ITEM, 20);
        m.put(CAT_SPORTS_ISLAND, 180);
        // 40 与实测用量差一个量级：天天动物猜一轮就要「配置 + 期号 + 任务名单 + 下注 + 领奖」
        // 十几条请求（它按本分类计预算、落盘 animalguess_daily_budget.json），40 只够跑两轮，
        // 之后全天日志都是「今日请求已达上限[运动其它/40]」+「执行结束-动物竞猜，耗时0秒」。
        // 160 约合十轮，仍远低于其它模块的数百上限，只压重复空撞、不放开节奏。
        m.put(CAT_SPORTS_OTHER, 160);
        m.put(CAT_DOGSPORT_HOME, 600);
        m.put(CAT_DOGSPORT_SIGN, 40);
        m.put(CAT_DOGSPORT_TASK, 900);
        m.put(CAT_DOGSPORT_FORWARD, 2400);
        m.put(CAT_DOGSPORT_RECORD, 200);
        m.put(CAT_DOGSPORT_CLAM, 40);
        m.put(CAT_DOGSPORT_MINING, 40);
        m.put(CAT_DOGSPORT_SCRATCH, 20);
        m.put(CAT_DOGSPORT_OTHER, 40);
        m.put(CAT_FARM_HOME, 360);
        m.put(CAT_FARM_FEED, 420);
        m.put(CAT_FARM_FRIEND, 300);
        m.put(CAT_FARM_TASK, 700);
        m.put(CAT_FARM_HARVEST, 120);
        m.put(CAT_FARM_KITCHEN, 260);
        m.put(CAT_FARM_CHICKEN, 220);
        m.put(CAT_FARM_GAME, 420);
        m.put(CAT_FARM_DONATE, 140);
        m.put(CAT_FARM_OTHER, 60);
        m.put(CAT_ORCHARD_HOME, 320);
        m.put(CAT_ORCHARD_CARE, 480);
        m.put(CAT_ORCHARD_HARVEST, 120);
        m.put(CAT_ORCHARD_TASK, 760);
        m.put(CAT_ORCHARD_FRIEND, 320);
        m.put(CAT_ORCHARD_DRAW, 420);
        m.put(CAT_ORCHARD_ACTIVITY, 260);
        m.put(CAT_ORCHARD_AD, 160);
        m.put(CAT_ORCHARD_GAME, 520);
        m.put(CAT_ORCHARD_OTHER, 60);
        m.put(CAT_FOREST_HOME, 320);
        m.put(CAT_FOREST_COLLECT, 420);
        m.put(CAT_FOREST_TASK, 620);
        m.put(CAT_FOREST_GAME, 460);
        m.put(CAT_FOREST_PROP, 340);
        m.put(CAT_FOREST_TEAM, 280);
        m.put(CAT_FOREST_PATROL, 300);
        m.put(CAT_FOREST_MONOPOLY, 460);
        m.put(CAT_FOREST_MALL, 280);
        m.put(CAT_FOREST_OTHER, 60);
        m.put(CAT_GF_HOME, 120);
        m.put(CAT_GF_COLLECT, 240);
        m.put(CAT_GF_STEAL, 360);
        m.put(CAT_GF_SIGN, 120);
        m.put(CAT_GF_TICK, 300);
        m.put(CAT_GF_DONATE, 180);
        m.put(CAT_GF_TASK, 300);
        m.put(CAT_GF_CAMP, 120);
        m.put(CAT_GF_PROVE, 120);
        m.put(CAT_GF_OTHER, 60);
        m.put(CAT_BOOK_HOME, 200);
        m.put(CAT_BOOK_READ, 400);
        m.put(CAT_BOOK_ENERGY, 300);
        m.put(CAT_BOOK_TASK, 300);
        m.put(CAT_BOOK_BOX, 60);
        m.put(CAT_BOOK_LISTEN, 300);
        m.put(CAT_BOOK_ALBUM, 120);
        m.put(CAT_BOOK_ADS, 120);
        m.put(CAT_BOOK_CATALOG, 120);
        m.put(CAT_BOOK_OTHER, 60);
        m.put(CAT_PROTECT_HOME, 120);
        m.put(CAT_PROTECT_COOP, 180);
        m.put(CAT_PROTECT_COOPWATER, 300);
        m.put(CAT_PROTECT_TREE, 320);
        m.put(CAT_PROTECT_EXCHANGE, 360);
        m.put(CAT_PROTECT_CARBON, 180);
        m.put(CAT_PROTECT_PK, 160);
        m.put(CAT_PROTECT_OCEAN, 280);
        m.put(CAT_PROTECT_OCEANEX, 180);
        m.put(CAT_PROTECT_OTHER, 60);
        m.put(CAT_TOWN_HOME, 180);
        m.put(CAT_TOWN_TASK, 240);
        m.put(CAT_TOWN_SIGN, 60);
        m.put(CAT_TOWN_COLLECT, 240);
        m.put(CAT_TOWN_BUILD, 120);
        m.put(CAT_TOWN_QUEST, 120);
        m.put(CAT_TOWN_USER, 120);
        m.put(CAT_TOWN_CROWD, 30);
        m.put(CAT_TOWN_CONFIG, 30);
        m.put(CAT_TOWN_OTHER, 60);
        m.put(CAT_CG_INDEX, 60);
        m.put(CAT_CG_TASK, 120);
        m.put(CAT_CG_SIGNUP, 120);
        m.put(CAT_CG_SEND, 120);
        m.put(CAT_CG_RECEIVE, 120);
        m.put(CAT_CG_SIGN, 60);
        m.put(CAT_CG_BOX, 30);
        m.put(CAT_CG_PROMO, 60);
        m.put(CAT_CG_ADS, 120);
        m.put(CAT_CG_OTHER, 30);
        m.put(CAT_TREE_HOME, 60);
        m.put(CAT_TREE_DISTRICT, 200);
        m.put(CAT_TREE_PROJECT, 300);
        m.put(CAT_TREE_PROTECT, 120);
        m.put(CAT_TREE_EXCHANGE, 60);
        m.put(CAT_TREE_OTHER, 30);
        m.put(CAT_TASKALT_COMPONENT, 300);
        m.put(CAT_TASKALT_ENTER, 200);
        m.put(CAT_TASKALT_AWARD, 120);
        m.put(CAT_TASKALT_BROWSE, 240);
        m.put(CAT_TASKALT_FLOATING, 120);
        m.put(CAT_TASKALT_SCHEMA, 80);
        m.put(CAT_TASKALT_PRIZE, 200);
        m.put(CAT_TASKALT_TAOBAO, 80);
        m.put(CAT_TASKALT_TAOLIFE, 80);
        m.put(CAT_TASKALT_OTHER, 30);
        m.put(CAT_REWARD_QUERY, 120);
        m.put(CAT_REWARD_CASH_STATUS, 20);
        m.put(CAT_REWARD_CASH_BENEFIT, 20);
        m.put(CAT_REWARD_CASH_SIGN, 10);
        m.put(CAT_REWARD_CASH_RECEIVE, 10);
        m.put(CAT_REWARD_CASH_PROBE, 40);
        m.put(CAT_REWARD_OTHER, 20);
        m.put(CAT_OTHER_HAOJIA_SIGN_QUERY, 20);
        m.put(CAT_OTHER_HAOJIA_SIGN, 10);
        m.put(CAT_OTHER_HAOJIA_TASK_QUERY, 30);
        m.put(CAT_OTHER_HAOJIA_TASK_APPLY, 60);
        m.put(CAT_OTHER_JOB_QUERY, 30);
        m.put(CAT_OTHER_JOB_APPLY, 60);
        m.put(CAT_OTHER_JOB_PROCESS, 60);
        m.put(CAT_OTHER_JOB_SIGN, 10);
        m.put(CAT_OTHER_OTHER, 20);
        m.put(CAT_MEMBER_WISH, 24);
        m.put(CAT_FM_DELETE, 60);
        m.put(CAT_FM_REMARK, 30);
        m.put(CAT_FM_OTHER, 20);
        m.put(CAT_VR_WALLET, 30);
        m.put(CAT_VR_RESERVE, 20);
        m.put(CAT_VR_OTHER, 20);
        m.put(CAT_RD_QUESTION, 30);
        m.put(CAT_RD_ANSWER, 30);
        m.put(CAT_RD_OTHER, 20);
        m.put(CAT_FRIEND_ADD, 100);
        m.put(CAT_FRIEND_RECOMMEND, 30);
        m.put(CAT_FRIEND_RANK, 30);
        m.put(CAT_FRIEND_OTHER, 20);
        m.put(CAT_BASE_RPC, 100);
        m.put(CAT_PLANTING_AUTH, 10);
        m.put(CAT_PLANTING_QUERY, 60);
        m.put(CAT_PLANTING_ACTION, 100);
        m.put(CAT_PLANTING_OTHER, 40);
        m.put(CAT_GAMECOMPLETE_QUERY, 30);
        m.put(CAT_GAMECOMPLETE_ACTION, 60);
        m.put(CAT_GAMECOMPLETE_THIRD, 20);
        m.put(CAT_POINT_LEDGER, 80);
        return m;
    }

    /** 分类对应的中文标签，用于日志与审计。 */
    public static String label(String category) {
        String cat = norm(category);
        if (CAT_MEMBER_SIGN.equals(cat)) {
            return "会员签到";
        }
        if (CAT_CERT_PAGE.equals(cat)) {
            return "积分凭证分页";
        }
        if (CAT_CERT_RECEIVE.equals(cat)) {
            return "积分凭证领取";
        }
        if (CAT_TASK_FETCH.equals(cat)) {
            return "会员任务列表";
        }
        if (CAT_TASK_QUERY.equals(cat)) {
            return "可领任务列表";
        }
        if (CAT_TASK_APPLY.equals(cat)) {
            return "会员浏览任务";
        }
        if (CAT_AD_TASK.equals(cat)) {
            return "会员广告任务";
        }
        if (CAT_GOLD_SIGN.equals(cat)) {
            return "黄金票签到";
        }
        if (CAT_GOLD_COLLECT.equals(cat)) {
            return "黄金票收取";
        }
        if (CAT_GOLD_CONSUME.equals(cat)) {
            return "黄金票提取";
        }
        if (CAT_GOLD_TASK.equals(cat)) {
            return "黄金票任务";
        }
        if (CAT_SESAME_TASK.equals(cat)) {
            return "芝麻信用任务";
        }
        if (CAT_SESAME_CLAIM.equals(cat)) {
            return "芝麻粒领取";
        }
        if (CAT_SESAME_SIGN.equals(cat)) {
            return "芝麻粒签到";
        }
        if (CAT_SESAME_TREE.equals(cat)) {
            return "芝麻树净化";
        }
        if (CAT_EXPRESS_TASK.equals(cat)) {
            return "我的快递任务";
        }
        if (CAT_GAME_PRIZE.equals(cat)) {
            return "游戏中心宝箱";
        }
        if (CAT_ALCHEMY_SIGN.equals(cat)) {
            return "芝麻炼金签到";
        }
        if (CAT_ALCHEMY_QUERY.equals(cat)) {
            return "芝麻炼金查询";
        }
        if (CAT_ALCHEMY_ACTION.equals(cat)) {
            return "芝麻炼金动作";
        }
        if (CAT_POINT_BOX.equals(cat)) {
            return "芝麻积分宝箱";
        }
        if (CAT_BEAN_INDEX.equals(cat)) {
            return "金豆夺宝查询";
        }
        if (CAT_BEAN_SIGN.equals(cat)) {
            return "金豆夺宝签到";
        }
        if (CAT_BEAN_TASK.equals(cat)) {
            return "金豆夺宝任务";
        }
        if (CAT_BEAN_EXCHANGE.equals(cat)) {
            return "芝麻粒换金豆";
        }
        if (CAT_GAME_SIGN.equals(cat)) {
            return "游戏中心签到";
        }
        if (CAT_GAME_POINT_BALL.equals(cat)) {
            return "游戏中心乐豆";
        }
        if (CAT_GAME_P2E_POLL.equals(cat)) {
            return "游戏中心赚现金轮询";
        }
        if (CAT_GAME_P2E_ACT.equals(cat)) {
            return "游戏中心赚现金动作";
        }
        if (CAT_GAME_P2E_SIGN.equals(cat)) {
            return "游戏中心赚现金签到";
        }
        if (CAT_GAME_P2E_DRAW.equals(cat)) {
            return "游戏中心抽金币";
        }
        if (CAT_GAME_CASH.equals(cat)) {
            return "游戏中心赚现金提现";
        }
        if (CAT_GAME_MINIGAME.equals(cat)) {
            return "小游戏厂商上报";
        }
        if (CAT_GAME_EXPOSED.equals(cat)) {
            return "游戏中心曝光上报";
        }
        if (CAT_WELFARE_SIGN.equals(cat)) {
            return "福利金签到";
        }
        if (CAT_WELFARE_QUERY.equals(cat)) {
            return "福利金任务查询";
        }
        if (CAT_WELFARE_TASK.equals(cat)) {
            return "福利金任务执行";
        }
        if (CAT_MERCHANT_CHECK.equals(cat)) {
            return "商家服务开通校验";
        }
        if (CAT_MERCHANT_SIGN.equals(cat)) {
            return "商家服务签到";
        }
        if (CAT_MERCHANT_QUERY.equals(cat)) {
            return "商家服务查询";
        }
        if (CAT_MERCHANT_ACTION.equals(cat)) {
            return "商家服务动作";
        }
        if (CAT_INSURANCE_QUERY.equals(cat)) {
            return "蚂蚁保障查询";
        }
        if (CAT_INSURANCE_ACTION.equals(cat)) {
            return "蚂蚁保障领取";
        }
        if (CAT_YOUTH_QUERY.equals(cat)) {
            return "青春特权查询";
        }
        if (CAT_YOUTH_ACTION.equals(cat)) {
            return "青春特权动作";
        }
        if (CAT_PARCEL_QUERY.equals(cat)) {
            return "包裹游历查询";
        }
        if (CAT_PARCEL_ACTION.equals(cat)) {
            return "包裹游历动作";
        }
        if (CAT_EXCHANGE_BROWSE.equals(cat)) {
            return "会员兑换拉库";
        }
        if (CAT_EXCHANGE_DETAIL.equals(cat)) {
            return "会员兑换详情";
        }
        if (CAT_EXCHANGE_SEARCH.equals(cat)) {
            return "会员兑换搜索";
        }
        if (CAT_EXCHANGE_BALANCE.equals(cat)) {
            return "会员积分余额";
        }
        if (CAT_EXCHANGE_ACTION.equals(cat)) {
            return "会员积分兑换";
        }
        if (CAT_EXCHANGE_MANUAL.equals(cat)) {
            return "会员手动兑换";
        }
        if (CAT_EXCHANGE_SECKILL.equals(cat)) {
            return "会员整点秒杀";
        }
        if (CAT_GB_HOME.equals(cat)) {
            return "金豆主页同步";
        }
        if (CAT_GB_SIGN.equals(cat)) {
            return "金豆签到";
        }
        if (CAT_GB_POPUP.equals(cat)) {
            return "金豆弹窗触发";
        }
        if (CAT_GB_TASK.equals(cat)) {
            return "金豆任务完成";
        }
        if (CAT_GB_GAME.equals(cat)) {
            return "金豆乐园抽奖";
        }
        if (CAT_GB_MINER.equals(cat)) {
            return "金猫矿工";
        }
        if (CAT_GB_EXCHANGE.equals(cat)) {
            return "金豆换豆";
        }
        if (CAT_GB_MALL_QUERY.equals(cat)) {
            return "金豆商城查询";
        }
        if (CAT_GB_MALL_ACTION.equals(cat)) {
            return "金豆商城兑换";
        }
        if (CAT_STALL_HOME.equals(cat)) {
            return "新村主页与摊位";
        }
        if (CAT_STALL_FRIEND.equals(cat)) {
            return "新村好友主页";
        }
        if (CAT_STALL_TASK.equals(cat)) {
            return "新村任务";
        }
        if (CAT_STALL_SHOP.equals(cat)) {
            return "新村摆摊收摊";
        }
        if (CAT_STALL_MANURE.equals(cat)) {
            return "新村肥料";
        }
        if (CAT_STALL_HELP.equals(cat)) {
            return "新村助力邀请";
        }
        if (CAT_STALL_PROJECT.equals(cat)) {
            return "新村公益捐赠";
        }
        if (CAT_STALL_TICKET.equals(cat)) {
            return "新村贴罚单";
        }
        if (CAT_STALL_OTHER.equals(cat)) {
            return "新村其它";
        }
        if (CAT_OCEAN_HOME.equals(cat)) {
            return "海洋主页";
        }
        if (CAT_OCEAN_FRIEND.equals(cat)) {
            return "海洋好友清理";
        }
        if (CAT_OCEAN_TASK.equals(cat)) {
            return "海洋任务";
        }
        if (CAT_OCEAN_REPLICA.equals(cat)) {
            return "海洋复刻任务";
        }
        if (CAT_OCEAN_PROP.equals(cat)) {
            return "海洋拼图道具";
        }
        if (CAT_OCEAN_ANSWER.equals(cat)) {
            return "海洋答题";
        }
        if (CAT_OCEAN_ANTFISH.equals(cat)) {
            return "海洋摸鱼";
        }
        if (CAT_OCEAN_ANTFISH_TASK.equals(cat)) {
            return "海洋摸鱼任务";
        }
        if (CAT_OCEAN_OTHER.equals(cat)) {
            return "海洋其它";
        }
        if (CAT_DODO_HOME.equals(cat)) {
            return "物种主页与状态";
        }
        if (CAT_DODO_TASK.equals(cat)) {
            return "物种任务";
        }
        if (CAT_DODO_COLLECT.equals(cat)) {
            return "物种抽卡与帮抽";
        }
        if (CAT_DODO_PROP.equals(cat)) {
            return "物种道具";
        }
        if (CAT_DODO_BOOK.equals(cat)) {
            return "物种图鉴";
        }
        if (CAT_DODO_GIFT.equals(cat)) {
            return "物种赠卡";
        }
        if (CAT_DODO_FRIEND.equals(cat)) {
            return "物种好友";
        }
        if (CAT_DODO_CARD.equals(cat)) {
            return "物种刮卡";
        }
        if (CAT_DODO_OTHER.equals(cat)) {
            return "物种其它";
        }
        if (CAT_SPORTS_HOME.equals(cat)) {
            return "运动主页与状态";
        }
        if (CAT_SPORTS_TASK.equals(cat)) {
            return "运动币任务";
        }
        if (CAT_SPORTS_WALK.equals(cat)) {
            return "行走路线";
        }
        if (CAT_SPORTS_DONATE.equals(cat)) {
            return "公益捐步";
        }
        if (CAT_SPORTS_MAP.equals(cat)) {
            return "文体中心";
        }
        if (CAT_SPORTS_CLUB.equals(cat)) {
            return "抢好友俱乐部";
        }
        if (CAT_SPORTS_ITEM.equals(cat)) {
            return "运动币兑好礼";
        }
        if (CAT_SPORTS_ISLAND.equals(cat)) {
            return "悦动健康岛";
        }
        if (CAT_SPORTS_OTHER.equals(cat)) {
            return "运动其它";
        }
        if (CAT_DOGSPORT_HOME.equals(cat)) {
            return "乐游记主页与状态";
        }
        if (CAT_DOGSPORT_SIGN.equals(cat)) {
            return "乐游记签到";
        }
        if (CAT_DOGSPORT_TASK.equals(cat)) {
            return "乐游记任务中心";
        }
        if (CAT_DOGSPORT_FORWARD.equals(cat)) {
            return "乐游记前进";
        }
        if (CAT_DOGSPORT_RECORD.equals(cat)) {
            return "乐游记游玩记录";
        }
        if (CAT_DOGSPORT_CLAM.equals(cat)) {
            return "乐游记天天开蚌";
        }
        if (CAT_DOGSPORT_MINING.equals(cat)) {
            return "乐游记天天挖矿";
        }
        if (CAT_DOGSPORT_SCRATCH.equals(cat)) {
            return "乐游记刮刮乐";
        }
        if (CAT_DOGSPORT_OTHER.equals(cat)) {
            return "乐游记其它";
        }
        if (CAT_FARM_HOME.equals(cat)) {
            return "庄园主页与状态";
        }
        if (CAT_FARM_FEED.equals(cat)) {
            return "庄园投喂与道具";
        }
        if (CAT_FARM_FRIEND.equals(cat)) {
            return "庄园好友互助";
        }
        if (CAT_FARM_TASK.equals(cat)) {
            return "庄园任务与领奖";
        }
        if (CAT_FARM_HARVEST.equals(cat)) {
            return "庄园收成与礼盒";
        }
        if (CAT_FARM_KITCHEN.equals(cat)) {
            return "小鸡厨房与大厨";
        }
        if (CAT_FARM_CHICKEN.equals(cat)) {
            return "小鸡家庭与日记";
        }
        if (CAT_FARM_GAME.equals(cat)) {
            return "庄园乐园与抽抽乐";
        }
        if (CAT_FARM_DONATE.equals(cat)) {
            return "公益捐蛋与爱心鸡结号";
        }
        if (CAT_FARM_OTHER.equals(cat)) {
            return "庄园其它";
        }
        if (CAT_ORCHARD_HOME.equals(cat)) {
            return "芭芭农场主页与状态";
        }
        if (CAT_ORCHARD_CARE.equals(cat)) {
            return "芭芭农场照料与施肥";
        }
        if (CAT_ORCHARD_HARVEST.equals(cat)) {
            return "芭芭农场收获与种植";
        }
        if (CAT_ORCHARD_TASK.equals(cat)) {
            return "芭芭农场任务与领奖";
        }
        if (CAT_ORCHARD_FRIEND.equals(cat)) {
            return "芭芭农场好友与合种";
        }
        if (CAT_ORCHARD_DRAW.equals(cat)) {
            return "芭芭农场抽奖与刮卡";
        }
        if (CAT_ORCHARD_ACTIVITY.equals(cat)) {
            return "芭芭农场活动与挑战";
        }
        if (CAT_ORCHARD_AD.equals(cat)) {
            return "芭芭农场广告权益";
        }
        if (CAT_ORCHARD_GAME.equals(cat)) {
            return "芭芭农场乐园与游戏";
        }
        if (CAT_ORCHARD_OTHER.equals(cat)) {
            return "芭芭农场其它";
        }
        if (CAT_FOREST_HOME.equals(cat)) {
            return "蚂蚁森林主页与状态";
        }
        if (CAT_FOREST_COLLECT.equals(cat)) {
            return "蚂蚁森林收能量与偷能量";
        }
        if (CAT_FOREST_TASK.equals(cat)) {
            return "蚂蚁森林任务与领奖";
        }
        if (CAT_FOREST_GAME.equals(cat)) {
            return "蚂蚁森林游戏与能量雨";
        }
        if (CAT_FOREST_PROP.equals(cat)) {
            return "蚂蚁森林道具与装扮";
        }
        if (CAT_FOREST_TEAM.equals(cat)) {
            return "蚂蚁森林合种与好友";
        }
        if (CAT_FOREST_PATROL.equals(cat)) {
            return "蚂蚁森林巡逻与保护地";
        }
        if (CAT_FOREST_MONOPOLY.equals(cat)) {
            return "蚂蚁森林大富翁";
        }
        if (CAT_FOREST_MALL.equals(cat)) {
            return "蚂蚁森林商城与绿色生活";
        }
        if (CAT_FOREST_OTHER.equals(cat)) {
            return "蚂蚁森林其它";
        }
        if (CAT_GF_HOME.equals(cat)) {
            return "绿色经营主页与状态";
        }
        if (CAT_GF_COLLECT.equals(cat)) {
            return "绿色经营金币收取";
        }
        if (CAT_GF_STEAL.equals(cat)) {
            return "绿色经营金币巡查与好友收取";
        }
        if (CAT_GF_SIGN.equals(cat)) {
            return "绿色经营签到";
        }
        if (CAT_GF_TICK.equals(cat)) {
            return "绿色经营行为打卡";
        }
        if (CAT_GF_DONATE.equals(cat)) {
            return "绿色经营公益捐助";
        }
        if (CAT_GF_TASK.equals(cat)) {
            return "绿色经营推广任务";
        }
        if (CAT_GF_CAMP.equals(cat)) {
            return "绿色经营活动与评级奖品";
        }
        if (CAT_GF_PROVE.equals(cat)) {
            return "绿色经营绿色评级";
        }
        if (CAT_GF_OTHER.equals(cat)) {
            return "绿色经营其它";
        }
        if (CAT_BOOK_HOME.equals(cat)) {
            return "读书听书主页与任务中心";
        }
        if (CAT_BOOK_READ.equals(cat)) {
            return "读书听书阅读内容与同步";
        }
        if (CAT_BOOK_ENERGY.equals(cat)) {
            return "读书听书阅读能量";
        }
        if (CAT_BOOK_TASK.equals(cat)) {
            return "读书听书任务申报与领奖";
        }
        if (CAT_BOOK_BOX.equals(cat)) {
            return "读书听书宝箱";
        }
        if (CAT_BOOK_LISTEN.equals(cat)) {
            return "读书听书听书播放与同步";
        }
        if (CAT_BOOK_ALBUM.equals(cat)) {
            return "读书听书专辑与音源";
        }
        if (CAT_BOOK_ADS.equals(cat)) {
            return "读书听书广告任务";
        }
        if (CAT_BOOK_CATALOG.equals(cat)) {
            return "读书听书书籍目录";
        }
        if (CAT_BOOK_OTHER.equals(cat)) {
            return "读书听书其它";
        }
        if (CAT_PROTECT_HOME.equals(cat)) {
            return "保护生态首页与项目列表";
        }
        if (CAT_PROTECT_COOP.equals(cat)) {
            return "保护生态合种列表与明细";
        }
        if (CAT_PROTECT_COOPWATER.equals(cat)) {
            return "保护生态合种浇水与排行";
        }
        if (CAT_PROTECT_TREE.equals(cat)) {
            return "保护生态森林与保护地查询";
        }
        if (CAT_PROTECT_EXCHANGE.equals(cat)) {
            return "保护生态保护兑换与点亮";
        }
        if (CAT_PROTECT_CARBON.equals(cat)) {
            return "保护生态碳中和助力";
        }
        if (CAT_PROTECT_PK.equals(cat)) {
            return "保护生态能量PK古树";
        }
        if (CAT_PROTECT_OCEAN.equals(cat)) {
            return "保护生态海洋查询";
        }
        if (CAT_PROTECT_OCEANEX.equals(cat)) {
            return "保护生态海洋兑换";
        }
        if (CAT_PROTECT_OTHER.equals(cat)) {
            return "保护生态其它";
        }
        if (CAT_TOWN_HOME.equals(cat)) {
            return "小镇首页与房屋地块查询";
        }
        if (CAT_TOWN_TASK.equals(cat)) {
            return "小镇任务查询与领奖";
        }
        if (CAT_TOWN_SIGN.equals(cat)) {
            return "小镇签到";
        }
        if (CAT_TOWN_COLLECT.equals(cat)) {
            return "小镇收金与气球收集";
        }
        if (CAT_TOWN_BUILD.equals(cat)) {
            return "小镇建造与地块购买";
        }
        if (CAT_TOWN_QUEST.equals(cat)) {
            return "小镇场景任务";
        }
        if (CAT_TOWN_USER.equals(cat)) {
            return "小镇用户信息与分享";
        }
        if (CAT_TOWN_CROWD.equals(cat)) {
            return "小镇人群匹配";
        }
        if (CAT_TOWN_CONFIG.equals(cat)) {
            return "小镇应用配置查询";
        }
        if (CAT_TOWN_OTHER.equals(cat)) {
            return "小镇其它";
        }
        if (CAT_CG_INDEX.equals(cat)) {
            return "消费金首页信息";
        }
        if (CAT_CG_TASK.equals(cat)) {
            return "消费金任务列表";
        }
        if (CAT_CG_SIGNUP.equals(cat)) {
            return "消费金任务报名";
        }
        if (CAT_CG_SEND.equals(cat)) {
            return "消费金任务提交";
        }
        if (CAT_CG_RECEIVE.equals(cat)) {
            return "消费金任务领奖";
        }
        if (CAT_CG_SIGN.equals(cat)) {
            return "消费金签到日历";
        }
        if (CAT_CG_BOX.equals(cat)) {
            return "消费金签到开箱";
        }
        if (CAT_CG_PROMO.equals(cat)) {
            return "消费金投币抽奖";
        }
        if (CAT_CG_ADS.equals(cat)) {
            return "消费金广告回执";
        }
        if (CAT_CG_OTHER.equals(cat)) {
            return "消费金其它";
        }
        if (CAT_TREE_HOME.equals(cat)) {
            return "古树首页概览";
        }
        if (CAT_TREE_DISTRICT.equals(cat)) {
            return "古树区县详情";
        }
        if (CAT_TREE_PROJECT.equals(cat)) {
            return "古树项目详情";
        }
        if (CAT_TREE_PROTECT.equals(cat)) {
            return "古树保护";
        }
        if (CAT_TREE_EXCHANGE.equals(cat)) {
            return "古树兑换列表";
        }
        if (CAT_TREE_OTHER.equals(cat)) {
            return "古树其它";
        }
        if (CAT_TASKALT_COMPONENT.equals(cat)) {
            return "游戏任务组件查询";
        }
        if (CAT_TASKALT_ENTER.equals(cat)) {
            return "游戏任务进入与首帧";
        }
        if (CAT_TASKALT_AWARD.equals(cat)) {
            return "游戏中心奖励领取";
        }
        if (CAT_TASKALT_BROWSE.equals(cat)) {
            return "游戏中心补量";
        }
        if (CAT_TASKALT_FLOATING.equals(cat)) {
            return "频道浮动球";
        }
        if (CAT_TASKALT_SCHEMA.equals(cat)) {
            return "跳转落地链接查询";
        }
        if (CAT_TASKALT_PRIZE.equals(cat)) {
            return "游戏组件领奖";
        }
        if (CAT_TASKALT_TAOBAO.equals(cat)) {
            return "淘宝任务上报";
        }
        if (CAT_TASKALT_TAOLIFE.equals(cat)) {
            return "淘宝人生任务上报";
        }
        if (CAT_TASKALT_OTHER.equals(cat)) {
            return "游戏任务其它";
        }
        if (CAT_REWARD_QUERY.equals(cat)) {
            return "奖励任务查询";
        }
        if (CAT_REWARD_CASH_STATUS.equals(cat)) {
            return "天天赚现金签到日历";
        }
        if (CAT_REWARD_CASH_BENEFIT.equals(cat)) {
            return "天天赚现金累计收益";
        }
        if (CAT_REWARD_CASH_SIGN.equals(cat)) {
            return "天天赚现金签到";
        }
        if (CAT_REWARD_CASH_RECEIVE.equals(cat)) {
            return "天天赚现金领取";
        }
        if (CAT_REWARD_CASH_PROBE.equals(cat)) {
            return "天天赚现金任务探测";
        }
        if (CAT_REWARD_OTHER.equals(cat)) {
            return "奖励任务其它";
        }
        if (CAT_OTHER_HAOJIA_SIGN_QUERY.equals(cat)) {
            return "好家无忧卡签到查询";
        }
        if (CAT_OTHER_HAOJIA_SIGN.equals(cat)) {
            return "好家无忧卡签到";
        }
        if (CAT_OTHER_HAOJIA_TASK_QUERY.equals(cat)) {
            return "好家无忧卡任务查询";
        }
        if (CAT_OTHER_HAOJIA_TASK_APPLY.equals(cat)) {
            return "好家无忧卡任务提交";
        }
        if (CAT_OTHER_JOB_QUERY.equals(cat)) {
            return "赚工分任务查询";
        }
        if (CAT_OTHER_JOB_APPLY.equals(cat)) {
            return "赚工分任务报名";
        }
        if (CAT_OTHER_JOB_PROCESS.equals(cat)) {
            return "赚工分任务完成";
        }
        if (CAT_OTHER_JOB_SIGN.equals(cat)) {
            return "赚工分签到";
        }
        if (CAT_OTHER_OTHER.equals(cat)) {
            return "其他任务其它";
        }
        if (CAT_MEMBER_WISH.equals(cat)) {
            return "会员积分许愿";
        }
        if (CAT_FM_DELETE.equals(cat)) {
            return "删除好友";
        }
        if (CAT_FM_REMARK.equals(cat)) {
            return "设置好友备注";
        }
        if (CAT_FM_OTHER.equals(cat)) {
            return "好友管理其它";
        }
        if (CAT_VR_WALLET.equals(cat)) {
            return "视频红包钱包查询";
        }
        if (CAT_VR_RESERVE.equals(cat)) {
            return "视频红包预约";
        }
        if (CAT_VR_OTHER.equals(cat)) {
            return "视频红包其它";
        }
        if (CAT_RD_QUESTION.equals(cat)) {
            return "新村答题获取问题";
        }
        if (CAT_RD_ANSWER.equals(cat)) {
            return "新村答题提交答案";
        }
        if (CAT_RD_OTHER.equals(cat)) {
            return "新村答题其它";
        }
        if (CAT_FRIEND_ADD.equals(cat)) {
            return "发送好友申请";
        }
        if (CAT_FRIEND_RECOMMEND.equals(cat)) {
            return "推荐好友列表";
        }
        if (CAT_FRIEND_RANK.equals(cat)) {
            return "甜品大战排行";
        }
        if (CAT_FRIEND_OTHER.equals(cat)) {
            return "自动加好友其它";
        }
        if (CAT_BASE_RPC.equals(cat)) {
            return "自主调用RPC";
        }
        if (CAT_PLANTING_AUTH.equals(cat)) {
            return "种花大作战登录";
        }
        if (CAT_PLANTING_QUERY.equals(cat)) {
            return "种花大作战查询";
        }
        if (CAT_PLANTING_ACTION.equals(cat)) {
            return "种花大作战动作";
        }
        if (CAT_PLANTING_OTHER.equals(cat)) {
            return "种花大作战其它";
        }
        if (CAT_GAMECOMPLETE_QUERY.equals(cat)) {
            return "游戏补做查询";
        }
        if (CAT_GAMECOMPLETE_ACTION.equals(cat)) {
            return "游戏补做动作";
        }
        if (CAT_GAMECOMPLETE_THIRD.equals(cat)) {
            return "跳转任务补做";
        }
        if (CAT_POINT_LEDGER.equals(cat)) {
            return "会员积分流水";
        }
        return cat;
    }

    private final Store store;
    private final String scope;
    private final Map<String, Integer> limits;
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    /** 用户/自适应覆盖的每日额度；优先于默认表 */
    private final Map<String, Integer> limitOverrides = new LinkedHashMap<>();

    private String dayKey = "";
    private boolean loaded;
    /** 高频路径合并落盘：true 时每 20 次或 30 秒写一次，beginRound 会 flush */
    private boolean persistThrottle;
    private int pendingWrites;
    private long lastPersistAt;

    public MemberActionBudget(Store store, String scope, long nowMillis) {
        this(store, scope, defaultLimits(), nowMillis);
    }

    public MemberActionBudget(Store store, String scope, Map<String, Integer> limits, long nowMillis) {
        this.store = store;
        this.scope = scope == null ? "" : scope;
        this.limits = new LinkedHashMap<>();
        if (limits != null) {
            for (Map.Entry<String, Integer> e : limits.entrySet()) {
                String k = norm(e.getKey());
                if (!k.isEmpty()) {
                    this.limits.put(k, Math.max(0, e.getValue() == null ? 0 : e.getValue()));
                }
            }
        }
        roll(nowMillis);
    }

    /** 对齐北京业务日：跨天清空内存计数并尝试从存储加载当日记录（同日先 flush 待写计数）。 */
    public synchronized void roll(long nowMillis) {
        String today = MemberClock.todayKey(nowMillis);
        if (loaded && today.equals(dayKey)) {
            if (persistThrottle && pendingWrites > 0) {
                flush();
            }
            return;
        }
        dayKey = today;
        counts.clear();
        pendingWrites = 0;
        loaded = true;
        if (store == null) {
            return;
        }
        try {
            String raw = store.read();
            if (raw == null || raw.trim().isEmpty()) {
                return;
            }
            JSONObject jo = new JSONObject(raw);
            if (!today.equals(jo.optString("day", "")) || !scope.equals(jo.optString("scope", ""))) {
                return;
            }
            JSONObject c = jo.optJSONObject("counts");
            if (c != null) {
                for (Iterator<String> it = c.keys(); it.hasNext(); ) {
                    String k = it.next();
                    int v = Math.max(0, c.optInt(k, 0));
                    if (!norm(k).isEmpty() && v > 0) {
                        counts.put(norm(k), v);
                    }
                }
            }
            JSONObject ov = jo.optJSONObject("limits");
            if (ov != null) {
                limitOverrides.clear();
                for (Iterator<String> it = ov.keys(); it.hasNext(); ) {
                    String k = it.next();
                    int v = Math.max(0, ov.optInt(k, 0));
                    if (!norm(k).isEmpty() && v > 0) {
                        limitOverrides.put(norm(k), v);
                    }
                }
            }
        } catch (Throwable ignored) {
            counts.clear();
        }
    }

    /** 今日该分类是否还有额度（未知分类或额度为 0 返回 false）。 */
    public synchronized boolean canConsume(String category, long nowMillis) {
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        roll(nowMillis);
        int limit = limitOf(category);
        return limit > 0 && countOf(category) < limit;
    }

    /** 占用一次额度并落盘；超限返回 false 且不计数、不写盘。 */
    public synchronized boolean tryConsume(String category, long nowMillis) {
        // 直接放行且不写计数，避免放开预算后仍产生无意义的持久化写入。
        if (PerformanceMode.isUnlimitedBudget()) {
            return true;
        }
        roll(nowMillis);
        if (!canConsume(category, nowMillis)) {
            return false;
        }
        String cat = norm(category);
        counts.put(cat, countOf(cat) + 1);
        if (!persistThrottle) {
            persist();
        } else {
            pendingWrites++;
            long now = System.currentTimeMillis();
            if (pendingWrites >= 20 || now - lastPersistAt >= 30_000L) {
                flush();
            }
        }
        return true;
    }

    /** 高频实例开启合并落盘：每 20 次或 30 秒写一次，beginRound 时 flush。 */
    public synchronized void setPersistThrottle(boolean enabled) {
        this.persistThrottle = enabled;
        if (!enabled) {
            flush();
        }
    }

    /** 把待写计数立即落盘。 */
    public synchronized void flush() {
        if (pendingWrites > 0 || !persistThrottle) {
            persist();
        }
        pendingWrites = 0;
        lastPersistAt = System.currentTimeMillis();
    }

    /** 覆盖某分类的每日额度（null 或 ≤0 清除）；设置页可调，避免只能靠「火力全开」放开预算。 */
    public synchronized void setLimitOverride(String category, Integer limit) {
        String cat = norm(category);
        if (cat.isEmpty()) {
            return;
        }
        if (limit == null || limit <= 0) {
            limitOverrides.remove(cat);
        } else {
            limitOverrides.put(cat, limit);
        }
        persist();
    }

    public synchronized int count(String category, long nowMillis) {
        roll(nowMillis);
        return countOf(category);
    }

    public synchronized int remaining(String category, long nowMillis) {
        roll(nowMillis);
        return Math.max(0, limitOf(category) - countOf(category));
    }

    /** 某分类的每日上限（未配置返回 0）。 */
    public synchronized int limit(String category) {
        return limitOf(category);
    }

    public synchronized String dayKey() {
        return dayKey;
    }

    public synchronized String scope() {
        return scope;
    }

    /** 一行摘要：已用/上限为正的分类。 */
    public synchronized String summary(long nowMillis) {
        roll(nowMillis);
        StringBuilder sb = new StringBuilder("会员预算：");
        boolean first = true;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) {
                continue;
            }
            if (!first) {
                sb.append("，");
            }
            first = false;
            sb.append(label(e.getKey())).append(" ").append(e.getValue())
                    .append("/").append(limitOf(e.getKey()));
        }
        if (first) {
            sb.append("未消耗");
        }
        return sb.toString();
    }

    private int limitOf(String category) {
        String cat = norm(category);
        return io.github.daqinshihuang.sesame.util.GovernancePolicy.effectiveLimit(
                cat, limits.get(cat), limitOverrides.get(cat));
    }

    private int countOf(String category) {
        Integer v = counts.get(norm(category));
        return v == null ? 0 : v;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim();
    }

    private void persist() {
        if (store == null) {
            return;
        }
        try {
            JSONObject jo = new JSONObject();
            jo.put("day", dayKey);
            jo.put("scope", scope);
            JSONObject c = new JSONObject();
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                if (e.getValue() != null && e.getValue() > 0) {
                    c.put(e.getKey(), e.getValue());
                }
            }
            jo.put("counts", c);
            if (!limitOverrides.isEmpty()) {
                JSONObject ov = new JSONObject();
                for (Map.Entry<String, Integer> e : limitOverrides.entrySet()) {
                    ov.put(e.getKey(), e.getValue());
                }
                jo.put("limits", ov);
            }
            store.write(jo.toString());
        } catch (Throwable ignored) {
            // 落盘失败不影响本轮内存计数，下次成功写入时覆盖
        }
    }
}
