package io.github.daqinshihuang.sesame.ui.miuix

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daqinshihuang.sesame.data.ViewAppInfo
import io.github.daqinshihuang.sesame.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一条版本更新记录：version 如 "3.5.0"，body 为 changelog Markdown 正文 */
private data class ReleaseNoteEntry(
    val version: String,
    val date: String,
    val body: String
)

/** 更新记录页：读取构建时从 changelog 目录 Markdown 生成的 assets/release_notes.json，卡片可展开查看内容。 */
class MiuixUpdateLogActivity : MiuixBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent { UpdateLogScreen(this) }
    }
}

@Composable
private fun UpdateLogScreen(activity: MiuixUpdateLogActivity) {
    var entries by remember { mutableStateOf<List<ReleaseNoteEntry>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val currentVersion = (ViewAppInfo.getAppVersion() ?: "").trimStart('v', 'V')

    LaunchedEffect(Unit) {
        entries = withContext(Dispatchers.IO) { loadReleaseNotes(activity) }
        loaded = true
    }

    Scaffold(
        topBar = { LogTopBar(title = "更新记录", onBack = { activity.finish() }) },
        containerColor = glassPageContainerColor()
    ) { padding ->
        if (!loaded) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "正在读取更新记录…",
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            return@Scaffold
        }
        if (entries.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂时无法读取更新记录",
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(entries, key = { it.version }) { entry ->
                val isCurrent = entry.version.trimStart('v', 'V') == currentVersion
                ReleaseNoteCard(entry = entry, isCurrent = isCurrent)
            }
        }
    }
}

@Composable
private fun ReleaseNoteCard(entry: ReleaseNoteEntry, isCurrent: Boolean) {
    var expanded by remember(entry.version) { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val scheme = MiuixTheme.colorScheme
    val accent = scheme.primary
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surface)
            .border(1.dp, scheme.onSurface.copy(alpha = 0.10f), shape)
            .clickable { expanded = !expanded }
            .padding(14.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "V${entry.version.trimStart('v', 'V')}",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onBackground,
                        maxLines = 1
                    )
                    val subtitle = buildString {
                        if (isCurrent) append("当前版本")
                        if (entry.date.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(entry.date)
                        }
                        if (isEmpty()) append("历史版本")
                    }
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = if (isCurrent) accent else scheme.onSurfaceVariantSummary,
                        maxLines = 1
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = scheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(22.dp).rotate(if (expanded) 270f else 90f)
                )
            }
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                ReleaseMarkdownBody(entry.body)
            }
        }
    }
}

@Composable
private fun ReleaseMarkdownBody(markdown: String) {
    val scheme = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        markdown.lines().forEach { rawLine ->
            val line = rawLine.trimEnd()
            when {
                line.isBlank() -> Spacer(Modifier.height(4.dp))
                line.startsWith("### ") -> {
                    Text(
                        text = line.removePrefix("### ").replace("**", "").trim(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                line.startsWith("## ") -> {
                    Text(
                        text = line.removePrefix("## ").replace("**", "").trim(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                    )
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            text = "•",
                            fontSize = 13.sp,
                            color = scheme.onSurfaceVariantSummary,
                            modifier = Modifier.width(14.dp)
                        )
                        Text(
                            text = line.drop(2).replace("**", "").trim(),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = line.replace("**", "").trim(),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

private fun loadReleaseNotes(activity: MiuixUpdateLogActivity): List<ReleaseNoteEntry> {
    return try {
        val text = activity.assets.open("release_notes.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val array = JSONArray(text)
        val list = ArrayList<ReleaseNoteEntry>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val version = obj.optString("version", "").ifBlank { continue }
            list.add(
                ReleaseNoteEntry(
                    version = version,
                    date = obj.optString("date", ""),
                    body = obj.optString("body", "")
                )
            )
        }
        list
    } catch (t: Throwable) {
        Log.debug("loadReleaseNotes: $t")
        emptyList()
    }
}
