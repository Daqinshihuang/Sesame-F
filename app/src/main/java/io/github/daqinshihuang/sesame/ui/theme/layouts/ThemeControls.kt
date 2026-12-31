package io.github.daqinshihuang.sesame.ui.theme.layouts

import io.github.daqinshihuang.sesame.ui.miuix.*

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal val HomeStyle.corner get()=when(this) {
    HomeStyle.BLUE->18.dp; HomeStyle.SUN->15.dp; HomeStyle.LILAC->23.dp
    HomeStyle.SEA->9.dp; HomeStyle.MINT->26.dp; HomeStyle.DATE->6.dp; HomeStyle.DUAL->20.dp
}
internal val HomeStyle.gradient get()=when(this) {
    HomeStyle.BLUE->CrystalPalette.hero
    HomeStyle.SUN->Brush.linearGradient(listOf(Color(0xFFC3630E),Color(0xFF954311)))
    HomeStyle.LILAC->Brush.linearGradient(listOf(Color(0xFF9373F2),Color(0xFF6039D6)))
    HomeStyle.SEA->Brush.linearGradient(listOf(Color(0xFF164C57),Color(0xFF123049)))
    HomeStyle.MINT->Brush.linearGradient(listOf(Color(0xFF009876),Color(0xFF104C44)))
    HomeStyle.DATE->Brush.linearGradient(listOf(Color(0xFFDB5037),Color(0xFFB53022)))
    HomeStyle.DUAL->Brush.linearGradient(listOf(Color(0xFF17A6A6),Color(0xFF0B6578)))
}
internal val themeBrush:Brush @Composable get(){
    val scheme=CrystalTheme.colorScheme
    val palette=scheme.palette
    return if(palette!=null){
        Brush.linearGradient(listOf(lerp(scheme.primaryFill,Color.White,.16f),scheme.primaryFill))
    } else LocalHomeStyle.current.gradient
}

@Composable internal fun Modifier.bounce(onClick:()->Unit):Modifier {
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale=animateFloatAsState(if(pressed) .93f else 1f,spring(.53f,570f),label="触控回弹")
    return graphicsLayer { scaleX=scale.value;scaleY=scale.value }
        .clickable(interactionSource=source,indication=null,role=Role.Button,onClick=onClick)
}

@Composable internal fun entrance(key:Any,delay:Int=0):State<Float> {
    val motion=remember(key) { Animatable(0f) }
    LaunchedEffect(motion) { motion.animateTo(1f,tween(480,delay,FastOutSlowInEasing)) }
    return motion.asState()
}

@Composable internal fun Modifier.reveal(key:Any,delay:Int=0):Modifier {
    val style=LocalHomeStyle.current
    val progress=entrance(key,delay)
    return graphicsLayer {
        val t=1f-progress.value
        alpha=1f-.82f*t
        when(style) {
            HomeStyle.SEA,HomeStyle.DATE -> translationX=28.dp.toPx()*t
            HomeStyle.LILAC,HomeStyle.MINT -> {scaleX=1f-.08f*t;scaleY=scaleX;translationY=14.dp.toPx()*t}
            else -> translationY=26.dp.toPx()*t
        }
    }
}

@Composable internal fun StyleHeader(title:String,caption:String,icon:ImageVector) {
    val style=LocalHomeStyle.current
    val c=CrystalTheme.colorScheme
    val flat=style==HomeStyle.SEA || style==HomeStyle.DATE
    val sun=style==HomeStyle.SUN
    val themed=c.palette!=null
    val shape=RoundedCornerShape(style.corner)
    val ink=if(flat) c.onBackground else if(themed) c.onPrimaryFill else if(sun && !c.dark) c.onBackground else Color.White
    val fill=when {
        flat -> Modifier
        themed -> Modifier.background(themeBrush,shape)
        sun -> Modifier.background(
            if(c.dark) Brush.horizontalGradient(listOf(c.primaryFill,c.surfaceContainer))
            else Brush.horizontalGradient(listOf(Color(0xFFFFDF88),Color(0xFFFFB958))),shape)
        else -> Modifier.background(themeBrush,shape)
    }
    Column(Modifier.fillMaxWidth().padding(bottom=12.dp).then(fill).padding(horizontal=if(flat) 1.dp else 16.dp,vertical=12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if(style==HomeStyle.DATE) Box(Modifier.size(5.dp,40.dp).background(c.primary, CircleShape))
            if(style==HomeStyle.MINT) Box(Modifier.size(47.dp).background(Color.White.copy(.16f),CircleShape),contentAlignment=Alignment.Center) {
                Icon(icon,null,Modifier.size(25.dp),ink)
            }
            Column(Modifier.weight(1f)) {
                Text(title,fontWeight=FontWeight.ExtraBold,fontSize=if(flat) 25.sp else 21.sp,color=ink)
                Text(caption,fontSize=12.sp,color=ink.copy(.84f))
            }
            if(style!=HomeStyle.MINT) Icon(if(sun) Icons.Outlined.WbSunny else icon,null,Modifier.size(if(sun) 47.dp else 32.dp),if(flat)c.primary else ink)
        }
        if(flat) { Spacer(Modifier.height(10.dp));Box(Modifier.fillMaxWidth().height(1.dp).background(c.primary.copy(.28f))) }
    }
}

@Composable internal fun StyleGlyph(icon:ImageVector,size:Dp) {
    val style=LocalHomeStyle.current
    val c=CrystalTheme.colorScheme
    val shape=when(style) {
        HomeStyle.MINT,HomeStyle.SUN -> CircleShape
        HomeStyle.DATE -> RoundedCornerShape(6.dp)
        else -> RoundedCornerShape(12.dp)
    }
    Box(Modifier.size(size).background(c.primary.copy(if(style==HomeStyle.SEA) 0f else .12f),shape),contentAlignment=Alignment.Center) {
        Icon(icon,null,Modifier.size(size*.58f),c.primary)
    }
}

@Composable internal fun StyleSwitch(checked:Boolean) {
    val style=LocalHomeStyle.current
    val c=CrystalTheme.colorScheme
    val progress by animateFloatAsState(if(checked) 1f else 0f,spring(.65f,480f),label="开关回弹")
    val color=lerp(c.onBackground.copy(.18f),c.primary,progress.coerceIn(0f,1f))
    val linear=style==HomeStyle.SEA || style==HomeStyle.SUN
    val shape=if(style==HomeStyle.DATE) RoundedCornerShape(6.dp) else CircleShape
    Box(Modifier.size(46.dp,28.dp),contentAlignment=Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(if(linear) 9.dp else 28.dp).background(color,shape))
        Box(Modifier.offset(x=(3+18*progress).dp).size(22.dp).background(if(linear && checked) c.primary else Color.White,shape)
            .border(1.dp,color,shape),contentAlignment=Alignment.Center) {
            if(style==HomeStyle.MINT || style==HomeStyle.DATE)
                Icon(if(checked) Icons.Outlined.Check else Icons.Outlined.Close,null,Modifier.size(14.dp),if(checked)c.primary else Color.Gray)
        }
    }
}
