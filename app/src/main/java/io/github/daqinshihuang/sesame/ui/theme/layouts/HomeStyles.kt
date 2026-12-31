package io.github.daqinshihuang.sesame.ui.theme.layouts

import io.github.daqinshihuang.sesame.ui.miuix.*

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.github.daqinshihuang.sesame.ui.home.HomeClock
import io.github.daqinshihuang.sesame.ui.home.HomeHistoryPolicy
import io.github.daqinshihuang.sesame.util.Statistics.DataType
import io.github.daqinshihuang.sesame.util.Statistics.TimeType
import java.time.LocalDate

internal enum class HomeStyle(val label:String,val desc:String,val accent:Color,val top:Color,val bottom:Color,val ink:Color) {
    BLUE("晶蓝轻透","钻盾浮图 · 快捷宫格",Color(0xFF2166EA),Color(0xFFCCE6FF),Color(0xFFF3F6FD),Color(0xFF132747)),
    SUN("日光琥珀","周统计 · 动态时间轴",Color(0xFFA44A10),Color(0xFFFFF1CA),Color(0xFFF9F6EF),Color(0xFF332619)),
    LILAC("雾紫行囊","账号优先 · 分组卡片",Color(0xFF6742D5),Color(0xFFE1D9FF),Color(0xFFF4F1FF),Color(0xFF30254C)),
    SEA("深海极光","全宽趋势 · 分类列表",Color(0xFF68EEDB),Color(0xFF153645),Color(0xFF080F1C),Color(0xFFEEF7FF)),
    MINT("薄荷年轮","每日目标 · 环形进度",Color(0xFF00765B),Color(0xFFC8F4E2),Color(0xFFF1FAF5),Color(0xFF103C37)),
    DATE("朱砂月历","月历视图 · 每日统计",Color(0xFFC4422B),Color(0xFFF9F7F2),Color(0xFFF9F7F2),Color(0xFF27221E)),
    DUAL("双览能量","能量 + 浇水次数",Color(0xFF0E8F95),Color(0xFFC9EEF1),Color(0xFFF3FAFB),Color(0xFF0C3038));
    val key get() = "@"+name
    val wash get() = Brush.verticalGradient(0f to top, .55f to bottom, 1f to bottom)
}
internal val LocalHomeStyle = compositionLocalOf { HomeStyle.BLUE }

// 合计沿用原历史，单账号按 UID 独立记录。
internal data class DailyTotals(val collected:Int,val helped:Int,val watered:Int,val times:Int) {
    fun values() = listOf(collected,helped,watered,times)
}
internal fun snapshot(a:MiuixMainActivity, index:Int):DailyTotals? {
    if (a.statisticsPages.size < 2) return null
    val s = a.statisticsPages.getOrNull(index)?.statistics ?: return null
    fun value(type:DataType)=s.dataOf(TimeType.DAY,type)
    return DailyTotals(value(DataType.COLLECTED),value(DataType.HELPED),value(DataType.WATERED),value(DataType.WATERINGCOUNT))
}
private const val DAYS_PREFS = "sesame_theme_dashboard_days"
private const val LEGACY_DAYS_PREFS = "dashboard-days"

private fun daysPrefs(c:Context, uid:String?) = c.applicationContext.getSharedPreferences(if(uid==null) DAYS_PREFS else "${DAYS_PREFS}_$uid",0)

internal fun recordDay(c:Context, uid:String?, totals:DailyTotals?) {
    if(totals==null) return
    val sp=daysPrefs(c,uid)
    val legacy=c.applicationContext.getSharedPreferences(LEGACY_DAYS_PREFS,0)
    if(uid==null && sp.all.isEmpty() && legacy.all.isNotEmpty()) {
        // 一次性迁移旧版本存于全局偏好的历史快照，之后只写主题命名空间
        sp.edit().apply { legacy.all.forEach { (k,v) -> if(v is String) putString(k,v) } }.apply()
    }
    // 日期 key 统一走北京业务日：原先用设备默认时区，跨时区/跨天时与统计的日界不一致
    val today=HomeClock.todayKey(System.currentTimeMillis())
    val editor=sp.edit().putString(today,HomeHistoryPolicy.encodeRow(totals.values().toIntArray()))
    // 原实现只在总条数 >365 时才清理，且按字符串比较；改为每次写入都清掉 365 天之前的日期
    HomeHistoryPolicy.staleKeys(sp.all.keys, LocalDate.parse(today), HomeHistoryPolicy.KEEP_DAYS)
        .forEach { editor.remove(it) }
    editor.apply()
}
internal fun history(c:Context, uid:String?):Map<LocalDate,DailyTotals> {
    val scoped=daysPrefs(c,uid).all
    val source=if(uid!=null || scoped.isNotEmpty()) scoped else c.applicationContext.getSharedPreferences(LEGACY_DAYS_PREFS,0).all
    return source.mapNotNull { (key,raw) ->
        // 解析交给策略：不再用 split+toInt 的异常控制流，损坏行直接跳过
        val n=HomeHistoryPolicy.parseRow(raw.toString()) ?: return@mapNotNull null
        val day=runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
        day to DailyTotals(n[0],n[1],n[2],n[3])
    }.toMap()
}
