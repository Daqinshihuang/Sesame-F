package io.github.daqinshihuang.sesame.ui.theme.layouts

import io.github.daqinshihuang.sesame.ui.miuix.*

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import io.github.daqinshihuang.sesame.R
import java.time.*
import kotlinx.coroutines.*

private val bold=FontWeight.Bold
private val tools=listOf("多号切换","定时任务","好友统计","扩展功能","账号排序","云备份","日志开关","使用说明","主题管理","运行日志","账号管理","关于应用")
private val symbols=listOf(Icons.Outlined.People,Icons.Outlined.Schedule,Icons.Outlined.BarChart,Icons.Outlined.Extension,
    Icons.Outlined.Sort,Icons.Outlined.Cloud,Icons.Outlined.Description,Icons.Outlined.MenuBook,Icons.Outlined.Palette,
    Icons.Outlined.Article,Icons.Outlined.Person,Icons.Outlined.Info)
private val screens=listOf(MiuixAccountSwitchActivity::class.java,MiuixTaskScheduleActivity::class.java,
    MiuixFriendStatsActivity::class.java,MiuixExtensionsActivity::class.java,MiuixAccountOrderActivity::class.java,
    MiuixCloudBackupActivity::class.java,MiuixLogSettingsActivity::class.java,MiuixUserGuideActivity::class.java)
private val candy=listOf(0xFF3977FC,0xFFFF9139,0xFF13B990,0xFF8C68ED,0xFF388DF3,0xFF27A8DD,0xFFF3A325,0xFF5373ED)
private val ringColors=listOf(Color(0xFF009F76),Color(0xFF87C132),Color(0xFFFFA333))
private val scheme @Composable get()=CrystalTheme.colorScheme
private fun Int?.display(unit:String="g")=if(this==null) "—" else "$this $unit"
private fun Modifier.round(color:Color,r:Int=18)=clip(RoundedCornerShape(r.dp)).background(color)
@Composable private fun Gap(n:Int=12)=Spacer(Modifier.height(n.dp))
@Composable private fun Label(s:String,size:Int=14,ink:Color=scheme.onBackground)=Text(s,fontSize=size.sp,fontWeight=bold,color=ink)
@Composable private fun Hint(s:String,ink:Color=scheme.onSurfaceVariantSummary)=Text(s,color=ink,fontSize=11.sp)
@Composable private fun Action(icon:ImageVector,desc:String,click:()->Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(scheme.surfaceContainer.copy(.88f)).bounce(click),contentAlignment=Alignment.Center) {
        Icon(icon,desc,Modifier.size(20.dp),scheme.primary)
    }
}
@Composable private fun Amount(n:Int?,color:Color=scheme.onBackground) {
    Row(verticalAlignment=Alignment.Bottom) {
        Text(n?.let { "%,d".format(it) } ?: "—",fontSize=36.sp,lineHeight=43.sp,fontWeight=FontWeight.ExtraBold,color=color,maxLines=1)
        Text(" g",Modifier.padding(bottom=5.dp),fontSize=15.sp,color=color)
    }
}
@Composable private fun Metrics(v:DailyTotals?,white:Boolean=false) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
        listOf("帮收","浇水","浇水次数").forEachIndexed { i,s ->
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Hint(s,if(white) Color.White else scheme.onSurfaceVariantSummary)
                Label(v?.values()?.get(i+1).display(if(i==2)"次" else "g"),16,if(white) Color.White else scheme.onBackground)
            }
        }
    }
}
@Composable private fun Heading(title:String,action:String,click:()->Unit) {
    Row(Modifier.fillMaxWidth().bounce(click).padding(vertical=6.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
        Label(title,16);Hint("$action  ›",scheme.primary)
    }
}
@Composable private fun ToolRow(i:Int,action:(Int)->Unit,detail:String="") {
    Row(Modifier.fillMaxWidth().bounce { action(i) }.heightIn(min=48.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(symbols[i],null,Modifier.size(20.dp),scheme.primary)
        Text(tools[i],Modifier.weight(1f),fontSize=14.sp,fontWeight=FontWeight.Medium)
        Hint(detail);Icon(Icons.Outlined.ChevronRight,null,Modifier.size(17.dp),scheme.onSurfaceVariantSummary)
    }
}
@Composable private fun Status(state:String,hero:Boolean,click:()->Unit) {
    val ink=if(hero) Color.White else scheme.primary
    val pulse=entrance(state)
    Row(Modifier.graphicsLayer { alpha=.72f+.28f*pulse.value;scaleX=.93f+.07f*pulse.value;scaleY=scaleX }.clip(CircleShape).background(ink.copy(.15f)).bounce(click).padding(horizontal=11.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).background(if(state=="已激活") Color(0xFF25CF90) else ink,CircleShape))
        Label(state,11,ink)
    }
}

@Composable internal fun NativeHome(a:MiuixMainActivity,state:String,themes:()->Unit,select:(Int)->Unit) {
    val style=LocalHomeStyle.current
    val version=a.statisticsVersion
    val pages = a.statisticsPages
    val pager = rememberPagerState { pages.size }
    LaunchedEffect(pages.map { it.userId }) {
        if (pages.isNotEmpty()) pager.scrollToPage(0)
    }
    if (pages.size > 1) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { index ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(pages[index].label, Modifier.weight(1f), fontSize = 14.sp, fontWeight = bold)
                Hint("${index + 1}/${pages.size}  左右滑动")
            }
        }
    }
    val selected = pager.currentPage.takeIf { it in pages.indices } ?: 0
    val uid = pages.getOrNull(selected)?.userId
    val recorded=remember(version, uid) { history(a, uid) }
    val today=LocalDate.now(ZoneId.of("Asia/Shanghai"))
    val v=snapshot(a, selected)
    val days=if (v == null) recorded else recorded + (today to v)
    val go:(Int)->Unit={ i ->
        when(i) {
            in screens.indices -> a.startActivity(Intent(a,screens[i]))
            8 -> themes()
            9 -> select(1)
            10 -> select(2)
            11 -> a.startActivity(Intent(a,MiuixAboutActivity::class.java))
        }
    }
    val refresh:()->Unit={ a.refreshStatistics();a.sendStatus() }
    NativeHomeContent(
        style = style,
        state = state,
        versionKey = version,
        today = today,
        v = v,
        days = days,
        accountCount = (a.statisticsPages.size - 1).coerceAtLeast(0),
        previewGoals = null,
        logEventsOverride = null,
        onTool = go,
        onRefresh = refresh,
        onThemes = themes,
        onOpenLog = { type -> openLog(a, type) }
    )
}

@Composable
internal fun NativeHomeContent(
    style: HomeStyle,
    state: String,
    versionKey: Any,
    today: LocalDate,
    v: DailyTotals?,
    days: Map<LocalDate, DailyTotals>,
    accountCount: Int,
    previewGoals: List<Int>?,
    logEventsOverride: List<Pair<LogType, LocalTime>>?,
    onTool: (Int) -> Unit,
    onRefresh: () -> Unit,
    onThemes: () -> Unit,
    onOpenLog: (LogType) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val go:(Int)->Unit={ i ->
        menu=false
        if (i == 12) menu=true else onTool(i)
    }
    if(menu) Dialog(onDismissRequest={menu=false}) {
        Column(Modifier.fillMaxWidth().crystalDialog().verticalScroll(rememberScrollState()).padding(15.dp)) {
            Label("全部工具",18)
            tools.indices.forEach { ToolRow(it,go) }
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        Text("芝麻粒-F",Modifier.weight(1f).clickable(onClick=onThemes),fontWeight=FontWeight.ExtraBold,fontSize=21.sp)
        if(style!=HomeStyle.BLUE && style!=HomeStyle.LILAC) Status(state,false,onRefresh)
        Action(Icons.Outlined.Palette,"主题管理",onThemes)
        val spin=entrance(versionKey)
        Box(Modifier.graphicsLayer { rotationZ=360f*spin.value }) { Action(Icons.Outlined.Refresh,"刷新统计与状态",onRefresh) }
    }
    Gap()
    when(style) {
        HomeStyle.BLUE -> {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(CrystalPalette.hero).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Status(state,true,onRefresh);Gap(10);Hint("今日收取",Color.White);Amount(v?.collected,Color.White)
                    }
                    ThemeAssetImage("crystal_shield", Modifier.size(119.dp))
                }
                Gap(6);Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(.25f)));Gap(10);Metrics(v,true)
            }
            Gap()
            CardColumn {
                Column(Modifier.padding(horizontal=13.dp,vertical=8.dp)) {
                    Heading("常用功能","全部工具") { menu=true }
                    for(r in 0..1) Row(Modifier.fillMaxWidth()) {
                        repeat(4) { col ->
                            val i=r*4+col
                            Column(Modifier.weight(1f).bounce { go(i) }.padding(vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Box(Modifier.size(39.dp).round(Color(candy[i]),13),contentAlignment=Alignment.Center) {
                                    Icon(symbols[i],null,Modifier.size(21.dp),Color.White)
                                }
                                Gap(5);Text(tools[i],fontSize=12.sp)
                            }
                        }
                    }
                }
            }
            Gap()
            CardColumn { Column(Modifier.padding(14.dp)) {
                var range by remember { mutableIntStateOf(7) }
                Heading("收取趋势","近 "+range+" 天") { range=if(range==7) 30 else 7 }
                Trend(days,today,range,false)
            } }
        }
        HomeStyle.SUN -> SunPage(versionKey,v,days,today,go,logEventsOverride,onOpenLog)
        HomeStyle.LILAC -> LilacPage(state,v,accountCount,onRefresh,go)
        HomeStyle.SEA -> SeaPage(v,days,today,go)
        HomeStyle.MINT -> MintPage(v,go,previewGoals)
        HomeStyle.DATE -> CalendarPage(days,today,go)
        HomeStyle.DUAL -> DualPage(v,days,today,go)
    }
}

/** 双览：同屏同时展示今日收取能量与今日浇水次数，使用主题增强玻璃底栏。 */
@Composable
private fun DualPage(v:DailyTotals?,days:Map<LocalDate,DailyTotals>,today:LocalDate,go:(Int)->Unit) {
    val c=scheme
    val ink=if(c.palette!=null) c.onPrimaryFill else Color.White
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(themeBrush).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Hint("今日收取能量",ink.copy(alpha=.82f))
                Amount(v?.collected,ink)
            }
            Box(Modifier.width(1.dp).height(64.dp).background(ink.copy(alpha=.22f)))
            Column(Modifier.weight(1f).padding(start=14.dp)) {
                Hint("今日浇水次数",ink.copy(alpha=.82f))
                Row(verticalAlignment=Alignment.Bottom) {
                    Text(v?.times?.let{"%,d".format(it)} ?: "—",fontSize=36.sp,lineHeight=43.sp,fontWeight=FontWeight.ExtraBold,color=ink,maxLines=1)
                    Text(" 次",Modifier.padding(bottom=5.dp),fontSize=15.sp,color=ink)
                }
                Hint("蚂蚁森林好友浇水",ink.copy(alpha=.72f))
            }
        }
        Gap(12)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            listOf("帮收" to v?.helped.display(),"浇水" to v?.watered.display()).forEach { (name,value) ->
                Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha=.13f)).padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Label(name,12,ink.copy(alpha=.82f))
                    Spacer(Modifier.weight(1f))
                    Label(value,13,ink)
                }
            }
        }
    }
    Gap()
    CardColumn { Column(Modifier.padding(14.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            Label("近 7 天收取能量",16);Hint("单位 g")
        }
        Gap(4);Trend(days,today,7,false)
    } }
    Gap()
    CardColumn { Column(Modifier.padding(horizontal=13.dp,vertical=8.dp)) {
        Heading("常用功能","全部工具") { go(12) }
        for(r in 0..1) Row(Modifier.fillMaxWidth()) {
            repeat(4) { col ->
                val i=r*4+col
                Column(Modifier.weight(1f).bounce { go(i) }.padding(vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(39.dp).round(c.primary.copy(alpha=.14f),13),contentAlignment=Alignment.Center) {
                        Icon(symbols[i],null,Modifier.size(21.dp),c.primary)
                    }
                    Gap(5);Text(tools[i],fontSize=12.sp)
                }
            }
        }
    } }
    Gap()
}

@Composable private fun Trend(days:Map<LocalDate,DailyTotals>,today:LocalDate,range:Int,tall:Boolean) {
    val accent=scheme.primary
    val growth=entrance(range to days,80)
    val values=List(range){ days[today.minusDays((range-1-it).toLong())]?.collected }
    val max=values.filterNotNull().maxOrNull()?.coerceAtLeast(1) ?: 1
    Box(Modifier.fillMaxWidth().height(if(tall) 116.dp else 77.dp),contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(horizontal=5.dp,vertical=8.dp)) {
            for(j in 0..3) drawLine(accent.copy(.14f),Offset(0f,size.height*j/3),Offset(size.width,size.height*j/3),1.dp.toPx())
            var prev:Offset?=null
            values.forEachIndexed { i,n ->
                val p=n?.let { Offset(i*size.width/(range-1),size.height*(1f-growth.value*it.toFloat()/max)) }
                if(p!=null) {
                    prev?.let { q ->
                        val path=Path().apply { moveTo(q.x,q.y);lineTo(p.x,p.y);lineTo(p.x,size.height);lineTo(q.x,size.height);close() }
                        drawPath(path,Brush.verticalGradient(listOf(accent.copy(.36f),Color.Transparent)))
                        drawLine(accent,q,p,2.5.dp.toPx(),StrokeCap.Round)
                    }
                    drawCircle(accent,if(range<=30) 3.dp.toPx() else 1.dp.toPx(),p)
                }
                prev=p
            }
        }
        if(values.count { it!=null }<2) Hint("每日刷新后累计趋势，缺少记录的日期留空")
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        repeat(if(range==7) 7 else 5) { i ->
            val date=today.minusDays((range-1L) - (range-1L)*i/(if(range==7)6 else 4))
            Hint(if(date==today) "今天" else "${date.monthValue}/${date.dayOfMonth}")
        }
    }
}

@Composable private fun SeaPage(v:DailyTotals?,days:Map<LocalDate,DailyTotals>,today:LocalDate,go:(Int)->Unit) {
    var range by remember { mutableIntStateOf(7) }
    var tab by remember { mutableIntStateOf(0) }
    Hint("今日收取")
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Amount(v?.collected) }
        listOf(7,30,365).forEach { n ->
            Text(if(n==365) "全年" else "$n 天",Modifier.round(if(n==range) scheme.primary.copy(.18f) else Color.Transparent,10)
                .bounce { range=n }.padding(8.dp),fontSize=11.sp,color=if(n==range) scheme.primary else scheme.onSurfaceVariantSummary)
        }
    }
    Gap();Trend(days,today,range,true);Gap(16);Metrics(v);Gap(14)
    Row(horizontalArrangement=Arrangement.spacedBy(18.dp)) {
        listOf("常用工具","账号","日志").forEachIndexed { i,name ->
            Column(Modifier.bounce { tab=i }) {
                Label(name,14,if(tab==i) scheme.primary else scheme.onSurfaceVariantSummary);Gap(8)
                if(tab==i) Box(Modifier.size(46.dp,2.dp).background(scheme.primary))
            }
        }
    }
    Column(Modifier.reveal(tab)) {
    listOf(listOf(0,1,2,3,6,8),listOf(10,0,4,5),listOf(9,6)).get(tab).forEach { i ->
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(.09f)))
        ToolRow(i,go)
    }
    }
}


@Composable private fun SunPage(
    versionKey: Any,
    v: DailyTotals?,
    days: Map<LocalDate, DailyTotals>,
    today: LocalDate,
    go: (Int) -> Unit,
    previewEvents: List<Pair<LogType, LocalTime>>?,
    onOpenLog: (LogType) -> Unit
) {
    val rise=entrance(versionKey,90)
    val week=List(7) { today.minusDays(6L-it) }
    val peak=week.maxOf { days[it]?.collected ?: 0 }.coerceAtLeast(1)
    val dark=scheme.dark
    val primary=scheme.primary
    val summary=scheme.onSurfaceVariantSummary
    val sunInk=if(dark) summary else Color(0xFF57330A)
    val todayBar=if(dark) Color.White else Color(0xFF352718)
    val heroBrush=if(dark) Brush.linearGradient(listOf(scheme.primaryFill,scheme.surfaceContainer))
        else Brush.linearGradient(listOf(Color(0xFFFFDD7A),Color(0xFFFFAD47)))
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(heroBrush).padding(16.dp)) {
        Column {
            Label("今日收取",13);Amount(v?.collected)
            Hint("帮收 "+v?.helped.display()+"     浇水 "+v?.watered.display()+"     "+v?.times.display("次"),sunInk)
            Gap(12)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Bottom) {
                week.forEach { day ->
                    val n=days[day]?.collected
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height((if(n==null) 2 else 5+(43f*n/peak).toInt()).dp)
                            .graphicsLayer { transformOrigin=TransformOrigin(.5f,1f);scaleY=rise.value }
                            .round(if(day==today) todayBar else Color.White.copy(.64f),5))
                        Gap(4);Label(if(day==today)"今" else "一二三四五六日"[day.dayOfWeek.value-1].toString(),11)
                    }
                }
            }
        }
        Canvas(Modifier.align(Alignment.TopEnd).size(84.dp)) {
            val radius=size.width*.3f
            repeat(32){ i ->
                val angle=i*Math.PI/16
                val dir=Offset(kotlin.math.cos(angle).toFloat(),kotlin.math.sin(angle).toFloat())
                drawLine(Color(0xFFFFF6C0),center+dir*radius*1.2f,center+dir*radius*1.58f,2.dp.toPx(),StrokeCap.Round)
            }
            drawCircle(Color(0xFFFFF6C0),radius)
            for(i in listOf(-1,1)) drawCircle(Color(0xFFC16F17),2.dp.toPx(),center+Offset(i*8.dp.toPx(),-4.dp.toPx()))
            drawArc(Color(0xFFC16F17),25f,130f,false,center-Offset(radius*.46f,radius*.28f),Size(radius*.92f,radius*.75f),style=Stroke(2.dp.toPx()))
        }
    }
    Gap();Heading("今日动态","全部日志") { go(9) }
    val events by produceState<List<Pair<LogType,LocalTime>>>(
        initialValue = previewEvents ?: emptyList(),
        versionKey,
        today,
        previewEvents
    ) {
        if (previewEvents != null) {
            value = previewEvents
            return@produceState
        }
        value=withContext(Dispatchers.IO) { loadTodayLogEvents(today) }
    }
    if(events.isEmpty()) CardColumn { ArrowPreference("今天暂无日志","点按查看日志记录") { go(9) } }
    events.forEach { (type,time) ->
        Row(Modifier.fillMaxWidth().bounce { onOpenLog(type) }.heightIn(min=65.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Label(time.toString().take(5),14,primary)
            Canvas(Modifier.size(12.dp,65.dp)) {
                drawLine(if(dark) summary.copy(alpha=.35f) else Color(0xFFE5C599),Offset(center.x,0f),Offset(center.x,size.height),1.dp.toPx())
                drawCircle(if(dark) primary else Color(0xFFF6A138),5.dp.toPx())
            }
            Column(Modifier.weight(1f)) { Label(type.displayName);Hint("最近写入 · 查看详情") }
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(17.dp),scheme.primary)
        }
    }
    Gap()
    CardColumn { Row(Modifier.fillMaxWidth().padding(vertical=14.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
        listOf(0,1,12).forEach { i -> Row(Modifier.bounce { go(i) },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Icon(symbols.getOrElse(i){ Icons.Outlined.Extension },null,Modifier.size(17.dp),scheme.primary)
            Label(tools.getOrElse(i){"更多工具"},12)
        } }
    } }
}

private fun loadTodayLogEvents(today: LocalDate): List<Pair<LogType, LocalTime>> =
    listOf(LogType.FOREST, LogType.FARM, LogType.OTHER, LogType.RUNTIME).mapNotNull { type ->
        runCatching {
            val file = type.files.lastOrNull() ?: return@runCatching null
            val time = Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault())
            if (time.toLocalDate() == today && file.length() > 0) type to time.toLocalTime() else null
        }.getOrNull()
    }.sortedByDescending { it.second }

@Composable private fun LilacPage(state:String,v:DailyTotals?,count:Int,refresh:()->Unit,go:(Int)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Status(state,false,refresh);Gap(10);Hint("今日收取");Amount(v?.collected)
            Hint("帮收 "+v?.helped.display()+" · 浇水 "+v?.watered.display())
        }
        ThemeAssetImage("crystal_suitcase", Modifier.fillMaxWidth(.44f).aspectRatio(1f))
    }
    Gap()
    @Composable fun tile(i:Int,color:Color,modifier:Modifier,desc:String="") {
        val dark=scheme.dark
        val tileColor=when {
            !dark -> color
            i==0 -> scheme.primaryFill
            else -> scheme.surfaceContainer
        }
        val ink=if(dark) scheme.onBackground else if(i==0) Color.White else Color(0xFF352659)
        Column(modifier.reveal(i,70+i*12).round(tileColor,20).bounce {go(i)}.padding(14.dp),verticalArrangement=Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Icon(symbols[i],null,Modifier.size(22.dp),ink)
                Icon(Icons.Outlined.ArrowForward,null,Modifier.size(15.dp),ink.copy(.75f))
            }
            if(i==0) Row { repeat(count.coerceIn(0,3)) { n ->
                Box(Modifier.size(32.dp).background(if(dark) Color.White.copy(.16f) else Color.White.copy(.8f),CircleShape),contentAlignment=Alignment.Center) {
                    Label((n+1).toString(),14,if(dark) Color.White else scheme.primary)
                }
            } }
            Column { Label(tools[i],14,ink);if(desc.isNotBlank()) Hint(desc,ink.copy(.85f)) }
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.height(IntrinsicSize.Min)) {
        tile(0,Color(0xFF7351E7),Modifier.weight(1f).fillMaxHeight(),"统计账号 "+count.coerceAtLeast(0)+" 个")
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            tile(1,Color.White,Modifier.fillMaxWidth().heightIn(min=78.dp))
            tile(8,Color(0xFFDBD5FF),Modifier.fillMaxWidth().heightIn(min=78.dp))
        }
    }
    Gap(10)
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        tile(2,Color(0xFFFFE8D7),Modifier.weight(1f).heightIn(min=86.dp))
        tile(3,Color(0xFFD5F4ED),Modifier.weight(1f).heightIn(min=86.dp))
    }
    Gap();Heading("快捷入口","全部") { go(12) }
    Row(Modifier.fillMaxWidth()) {
        listOf(4,5,6,7,11).forEach { i ->
            Column(Modifier.weight(1f).bounce { go(i) }.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.size(42.dp).round(if(scheme.dark) scheme.surfaceContainer else Color.White,16),contentAlignment=Alignment.Center) {
                    Icon(symbols[i],null,Modifier.size(20.dp),scheme.primary)
                }
                Gap(5);Text(tools[i],fontSize=11.sp)
            }
        }
    }
    Gap();CardColumn { ToolRow(9,go,"查看最近记录") }
}

@Composable private fun MintPage(v:DailyTotals?,go:(Int)->Unit,previewGoals:List<Int>?) {
    val context=LocalContext.current
    val sp=remember(context) { context.applicationContext.getSharedPreferences("sesame_theme_daily_goals",0) }
    val legacy=remember(context) { context.applicationContext.getSharedPreferences("daily-goals",0) }
    var goals by remember(previewGoals) {
        mutableStateOf(
            previewGoals ?: listOf(1500,500,360).mapIndexed { i,n ->
                sp.getInt("goal$i",legacy.getInt("goal$i",n)).coerceAtLeast(1)
            }
        )
    }
    var edit by remember { mutableStateOf(false) }
    val sweep=entrance(goals to v,70)
    val labels=listOf("收取","帮收","浇水")
    val rings = if (scheme.dark) ringColors.map { lerp(it, Color.White, .38f) } else ringColors
    val values=v?.values()
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(246.dp).bounce { edit=true }) {
            repeat(3) { i ->
                val r=size.minDimension*(.455f-i*.071f)
                val color=rings[i]
                val ratio=sweep.value*((values?.get(i) ?: 0).toFloat()/goals[i]).coerceIn(0f,1f)
                val stroke=Stroke(size.minDimension*.05f,cap=StrokeCap.Round)
                drawCircle(color.copy(.14f),r,style=stroke)
                if(ratio>0f) {
                    drawArc(color,-90f,360f*ratio,false,center-Offset(r,r),Size(r*2,r*2),style=stroke)
                    val angle=ratio*2*Math.PI
                    drawCircle(Color.White,2.5.dp.toPx(),center+Offset(kotlin.math.sin(angle).toFloat()*r,-kotlin.math.cos(angle).toFloat()*r))
                }
            }
        }
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Eco,null,Modifier.size(24.dp),scheme.primary)
            Hint("今日收取");Label(v?.collected.display(),24);Hint("目标 "+goals.first()+" g",scheme.primary)
        }
    }
    Gap()
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceAround) {
        labels.forEachIndexed { i,s -> Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(rings[i],CircleShape));Text(" "+s,fontSize=12.sp)
            }
            Label(values?.get(i).display(),17)
        } }
    }
    Gap();Heading("我的工具","全部工具") { go(12) }
    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        repeat(3) { i ->
            val ink=if(i==0) Color.White else scheme.onBackground
            Column(Modifier.weight(1f).round(if(i==0) Color(0xFF104C44) else if(scheme.dark) scheme.surfaceContainer else Color.White).bounce { go(i) }.padding(12.dp)) {
                Icon(symbols[i],null,Modifier.size(22.dp),if(i==0) Color(0xFF9EF9C1) else scheme.primary)
                Gap();Label(tools[i],13,ink);Hint(listOf("管理账号","查看安排","查看排行")[i],ink.copy(.7f))
            }
        }
    }
    Gap()
    val left=goals[0]-(v?.collected ?: 0)
    CardColumn { ArrowPreference("每日目标",when {v==null -> "点按设置每日目标";left<=0 -> "今日收取目标已完成";else -> "再收取 $left g 即可完成今日目标"}) {edit=true} }
    Gap(16)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
        listOf(9,3,8).forEach { i -> Text(tools[i],Modifier.bounce { go(i) }.padding(6.dp),fontSize=13.sp,color=scheme.primary) }
    }
    if(edit) Dialog(onDismissRequest={edit=false}) {
        var fields by remember { mutableStateOf(goals.map { it.toString() }) }
        Column(Modifier.fillMaxWidth().crystalDialog().padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Label("每日目标",18)
            labels.forEachIndexed { i,s ->
                Hint("$s (g)")
                CrystalInput(fields[i],{ raw -> fields=fields.toMutableList().apply { set(i,raw.filter {it.isDigit()}.take(7)) } })
            }
            TextButton("保存",enabled=fields.all { (it.toIntOrNull() ?: 0)>0 }) {
                goals=fields.map { it.toInt() }
                if (previewGoals == null) {
                    sp.edit().apply { goals.forEachIndexed { i,n -> putInt("goal$i",n) } }.apply()
                }
                edit=false
            }
        }
    }
}


@Composable private fun CalendarPage(days:Map<LocalDate,DailyTotals>,today:LocalDate,go:(Int)->Unit) {
    var selected by remember(today) { mutableStateOf(today) }
    val month=YearMonth.from(selected)
    val first=month.atDay(1)
    val offset=first.dayOfWeek.value-1
    val start=first.minusDays(offset.toLong())
    val accent=scheme.primary
    val fill=scheme.primaryFill
    val onFill=scheme.onPrimaryFill
    Column(Modifier.fillMaxWidth().round(if(scheme.dark) scheme.surfaceContainer else Color(0xFFFFFEFA),20)) {
        Row(Modifier.fillMaxWidth().background(fill).padding(horizontal=14.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("${month.monthValue} 月   ${month.year}",Modifier.weight(1f),fontWeight=bold,color=onFill,fontSize=18.sp)
            Icon(Icons.Outlined.ChevronLeft,"上月",Modifier.size(40.dp).bounce {selected=selected.minusMonths(1)}.padding(9.dp),onFill)
            Text("今天",Modifier.bounce { selected=today }.padding(8.dp),color=onFill)
            Icon(Icons.Outlined.ChevronRight,"下月",Modifier.size(40.dp).bounce {selected=selected.plusMonths(1)}.padding(9.dp),onFill)
        }
        Column(Modifier.reveal(month).padding(10.dp)) {
            Row { for(ch in "一二三四五六日") Box(Modifier.weight(1f).height(24.dp),contentAlignment=Alignment.Center) { Hint(ch.toString()) } }
            repeat((offset+month.lengthOfMonth()+6)/7) { r ->
                Row {
                    repeat(7) { col ->
                        val date=start.plusDays((7*r+col).toLong())
                        val active=date==selected
                        Box(Modifier.weight(1f).height(35.dp).bounce {selected=date},contentAlignment=Alignment.Center) {
                            val highlight by androidx.compose.animation.core.animateFloatAsState(if(active) 1f else 0f,androidx.compose.animation.core.spring(.54f,440f),label="日期选中")
                            Box(Modifier.size(31.dp).graphicsLayer { scaleX=.93f+.07f*highlight;scaleY=scaleX }.background(fill.copy(alpha=highlight.coerceIn(0f,1f)),CircleShape),contentAlignment=Alignment.Center) {
                                Label(date.dayOfMonth.toString(),13,when {
                                    active->onFill
                                    date>today || date.month!=month.month -> if(scheme.dark) scheme.onSurfaceVariantSummary.copy(alpha=.45f) else Color(0xFFABA399)
                                    else ->scheme.onBackground
                                })
                            }
                            if(date in days && !active) Box(Modifier.align(Alignment.BottomCenter).size(4.dp).background(accent,CircleShape))
                        }
                    }
                }
            }
        }
    }
    val day=days[selected]
    Gap()
    Heading("${selected.monthValue} 月 ${selected.dayOfMonth} 日 · 周"+"一二三四五六日"[selected.dayOfWeek.value-1],"查看日志") { go(9) }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
        Column { Hint("收取");Amount(day?.collected,accent) }
        Column { Hint("帮收");Label(day?.helped.display(),17) }
        Column { Hint("浇水");Label(day?.watered.display(),17) }
    }
    if(day==null) Hint("这一天没有统计快照")
    Gap()
    listOf(1,0,2,3).forEachIndexed { idx,i ->
        Box(Modifier.fillMaxWidth().height(1.dp).background(accent.copy(.11f)))
        ToolRow(i,go,listOf("查看任务安排","管理账号","查看收取记录","更多工具")[idx])
    }
}
