package io.github.daqinshihuang.sesame.ui.miuix

import android.graphics.Color
import android.os.Bundle
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.daqinshihuang.sesame.ui.settings.GuideExtensionPolicy
import io.github.daqinshihuang.sesame.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 使用说明查看页：读取 APK 内置 assets/使用说明.md，解析后在 WebView 里渲染为可折叠、可搜索的帮助文档。 */
class MiuixUserGuideActivity : MiuixBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent { UserGuideScreen(this) }
    }
}

@Composable
private fun UserGuideScreen(activity: MiuixUserGuideActivity) {
    var query by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // 文档 HTML 是否已加载完成；完成前收到的搜索请求缓存起来，加载完再应用。
    var pageReady by remember { mutableStateOf(false) }
    var pendingQuery by remember { mutableStateOf<String?>(null) }
    // 内置说明 72 KB：读取、解析与整页 HTML 拼接都放到后台线程，组合期只等结果、不阻塞主线程
    var guideHtml by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        guideHtml = withContext(Dispatchers.IO) { buildGuideHtml(activity) }
    }

    Scaffold(
        topBar = { LogTopBar(title = "使用说明", onBack = { activity.finish() }) },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 搜索框 + 搜索 / 清除
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        label = "搜索使用说明",
                        singleLine = true,
                        maxLines = 1,
                        colors = liquidTextFieldColors()
                    )
                }
                Spacer(Modifier.width(8.dp))
                TextButton(text = "搜索", onClick = { applyQuery(webView, pageReady, query) { pendingQuery = it } })
                TextButton(
                    text = "清除",
                    onClick = {
                        query = ""
                        applyQuery(webView, pageReady, "") { pendingQuery = it }
                    }
                )
            }

            // 展开 / 收起各层级
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                TextButton(text = "展开全部", onClick = { evaluate(webView, pageReady, "expandAll()") })
                TextButton(text = "展开一级", onClick = { evaluate(webView, pageReady, "expandLevel(1)") })
                TextButton(text = "展开二级", onClick = { evaluate(webView, pageReady, "expandLevel(2)") })
                TextButton(text = "收起二级", onClick = { evaluate(webView, pageReady, "collapseLevel(2)") })
                TextButton(text = "收起全部", onClick = { evaluate(webView, pageReady, "collapseAll()") })
            }

            // 文档内容：HTML 就绪前显示占位，避免在组合期同步读资产、解析整份说明
            val html = guideHtml
            if (html == null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = GuideExtensionPolicy.loadingText(),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            } else {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.defaultTextEncodingName = "utf-8"
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                            setBackgroundColor(Color.parseColor("#F4F4F4"))
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String) {
                                    pageReady = true
                                    pendingQuery?.let {
                                        pendingQuery = null
                                        evaluate(webView, true, "render(${JSONObject.quote(it)})")
                                    }
                                }
                            }
                            loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                        }.also { webView = it }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}

private fun applyQuery(webView: WebView?, ready: Boolean, query: String, cache: (String?) -> Unit) {
    // WebView 还没创建（说明仍在后台加载）或页面未就绪时都先缓存，等 onPageFinished 后统一应用
    if (webView == null || !ready) {
        cache(query)
        return
    }
    evaluate(webView, true, "render(${JSONObject.quote(query)})")
}

private fun evaluate(webView: WebView?, ready: Boolean, script: String) {
    if (webView != null && ready) {
        webView.evaluateJavascript(script, null)
    }
}

/** 直接读取 APK 内置的 assets/使用说明.md，不依赖外部存储权限。 */
private fun readGuideAsset(activity: MiuixUserGuideActivity): String {
    return try {
        activity.assets.open(GUIDE_ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (t: Throwable) {
        Log.printStackTrace("UserGuide", t)
        GuideExtensionPolicy.fallbackMarkdown()
    }
}

/** 后台线程调用：读取内置说明、解析结构并生成整页 HTML。 */
private fun buildGuideHtml(activity: MiuixUserGuideActivity): String {
    val markdown = readGuideAsset(activity)
    return buildHtml(parseMarkdown(markdown))
}

/**
 * 解析为 [{title, subs:[{title, blocks:[{title, lines:[]}]}]}] 结构：
 * 一级“一、”、二级“（一）”为可折叠节点；三级“1.”与其下属四级“（1）”及其他行
 * 组成一个整体块，随二级展开时整块显示，不单独折叠。同时兼容 Markdown 的“# / ## / ###”。
 */
private fun parseMarkdown(text: String): JSONArray {
    val sections = JSONArray()
    var section: JSONObject? = null
    var sub: JSONObject? = null
    var block: JSONObject? = null
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    for (raw in lines) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        when {
            isLevel1(line) -> {
                section = JSONObject().put("title", stripMarkdown(line)).put("subs", JSONArray())
                sections.put(section)
                sub = null
                block = null
            }
            isLevel2(line) -> {
                section = ensureSection(sections, section)
                sub = JSONObject().put("title", stripMarkdown(line)).put("blocks", JSONArray())
                section.getJSONArray("subs").put(sub)
                block = null
            }
            isLevel3(line) -> {
                section = ensureSection(sections, section)
                sub = ensureSub(section, sub)
                block = JSONObject().put("title", stripMarkdown(line)).put("lines", JSONArray())
                sub.getJSONArray("blocks").put(block)
            }
            else -> {
                section = ensureSection(sections, section)
                sub = ensureSub(section, sub)
                block = ensureBlock(sub, block)
                block.getJSONArray("lines").put(stripMarkdown(line))
            }
        }
    }
    return sections
}

private fun ensureSection(sections: JSONArray, section: JSONObject?): JSONObject {
    if (section != null) return section
    return JSONObject().put("title", "").put("subs", JSONArray()).also { sections.put(it) }
}

private fun ensureSub(section: JSONObject, sub: JSONObject?): JSONObject {
    if (sub != null) return sub
    return JSONObject().put("title", "").put("blocks", JSONArray())
        .also { section.getJSONArray("subs").put(it) }
}

private fun ensureBlock(sub: JSONObject, block: JSONObject?): JSONObject {
    if (block != null) return block
    return JSONObject().put("title", "").put("lines", JSONArray())
        .also { sub.getJSONArray("blocks").put(it) }
}

/** 一级：中文数字 + “、”，或 Markdown 的 “# ”。 */
private fun isLevel1(line: String): Boolean {
    if (line.startsWith("# ")) return true
    var i = 0
    while (i < line.length && "一二三四五六七八九十百零〇".indexOf(line[i]) >= 0) i++
    return i > 0 && i < line.length && line[i] == '、'
}

/** 二级：“（一）”，或 Markdown 的 “## ”。 */
private fun isLevel2(line: String): Boolean {
    if (line.startsWith("## ")) return true
    if (line.length < 3) return false
    val open = line[0]
    if (open != '（' && open != '(') return false
    return "一二三四五六七八九十百零〇".indexOf(line[1]) >= 0
}

/** 三级：阿拉伯数字 + “.”，或 Markdown 的 “### ”；仅用于把三级与其四级内容归为一个整体块。 */
private fun isLevel3(line: String): Boolean {
    if (line.startsWith("### ")) return true
    var i = 0
    while (i < line.length && line[i].isDigit()) i++
    return i > 0 && i < line.length && line[i] == '.'
}

private fun stripMarkdown(line: String): String {
    return when {
        line.startsWith("### ") -> line.substring(4).trim()
        line.startsWith("## ") -> line.substring(3).trim()
        line.startsWith("# ") -> line.substring(2).trim()
        else -> line
    }
}

private fun buildHtml(data: JSONArray): String {
    // 防止正文中出现 </script> 截断脚本
    val json = data.toString().replace("</", "<\\/")
    return GUIDE_HTML_TEMPLATE.replace("__DATA__", json)
}

private const val GUIDE_ASSET_NAME = "使用说明.md"

private const val GUIDE_HTML_TEMPLATE = """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
body{margin:0;padding:10px;background:#F4F4F4;color:#333;font-family:-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;font-size:15px;}
.card{background:#fff;border-radius:8px;margin:0 0 10px;overflow:hidden;box-shadow:0 1px 3px rgba(0,0,0,.08);}
.sec-h{display:flex;align-items:center;padding:12px 14px;font-size:16px;font-weight:bold;color:#216EEE;cursor:pointer;}
.sec-b{display:none;}
.card.open>.sec-b{display:block;}
.sub{border-top:1px solid #f0f0f0;}
.sub-h{display:flex;align-items:center;padding:10px 14px 10px 24px;font-weight:bold;color:#333;background:#fafafa;cursor:pointer;}
.sub-b{display:none;padding:2px 16px 10px 38px;line-height:1.75;color:#555;}
.sub.open>.sub-b{display:block;}
.arrow{display:inline-flex;align-items:center;justify-content:center;width:16px;height:16px;flex:0 0 16px;margin-right:4px;}
.arrow::before{content:'';display:block;width:5px;height:5px;border-right:2px solid #A8ADB4;border-bottom:2px solid #A8ADB4;transform:rotate(-45deg);transition:transform .2s ease,border-color .2s ease;}
.card.open>.sec-h .arrow::before,.sub.open>.sub-h .arrow::before{transform:rotate(45deg);border-color:#216EEE;}
p{margin:6px 0;}
mark{background:#ffeb3b;color:#d32f2f;border-radius:2px;padding:0 1px;}
.empty{text-align:center;color:#999;padding:40px 0;}
.filter .sec-h,.filter .sub-h{cursor:default;}
</style></head><body><div id="content"></div>
<script>var DATA=__DATA__;
function esc(s){return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');}
function has(s,q){return s&&String(s).toLowerCase().indexOf(q)>=0;}
function hl(s,q){var e=esc(s);if(!q)return e;var lower=e.toLowerCase();var out='',i=0;while(true){var p=lower.indexOf(q,i);if(p<0){out+=e.substring(i);break;}out+=e.substring(i,p)+'<mark>'+e.substring(p,p+q.length)+'</mark>';i=p+q.length;}return out;}
function lineHtml(line,q){var t=line,b=false;if(t.indexOf('- ')===0){b=true;t=t.substring(2);}return '<p>'+(b?'• ':'')+hl(t,q)+'</p>';}
function blockHtml(block){var body='';if(block.title)body+='<p>'+esc(block.title)+'</p>';block.lines.forEach(function(l){body+=lineHtml(l,'');});return body;}
function subBlock(sub){var body='';sub.blocks.forEach(function(b){body+=blockHtml(b);});if(!sub.title)return body;return '<div class="sub"><div class="sub-h" onclick="toggleSub(this)"><span class="arrow"></span><span>'+esc(sub.title)+'</span></div><div class="sub-b">'+body+'</div></div>';}
function card(sec){var subs='';sec.subs.forEach(function(s){subs+=subBlock(s);});return '<div class="card"><div class="sec-h" onclick="toggleSec(this)"><span class="arrow"></span><span>'+esc(sec.title)+'</span></div><div class="sec-b">'+subs+'</div></div>';}
function filterBlock(block,q,force){var tm=force||has(block.title,q),body='';if(tm){if(block.title)body+='<p>'+hl(block.title,q)+'</p>';block.lines.forEach(function(l){body+=lineHtml(l,q);});return body;}block.lines.forEach(function(l){if(has(l,q))body+=lineHtml(l,q);});if(body==='')return '';return (block.title?'<p>'+hl(block.title,q)+'</p>':'')+body;}
function filterSub(sub,q,force){var tm=force||has(sub.title,q),body='';sub.blocks.forEach(function(b){body+=filterBlock(b,q,tm);});if(!tm&&body==='')return '';if(!sub.title)return body;return '<div class="sub open"><div class="sub-h"><span>'+hl(sub.title,q)+'</span></div><div class="sub-b">'+body+'</div></div>';}
function filterCard(sec,q){var tm=has(sec.title,q),subs='';sec.subs.forEach(function(s){subs+=filterSub(s,q,tm);});if(!tm&&subs==='')return '';return '<div class="card open filter"><div class="sec-h"><span>'+hl(sec.title,q)+'</span></div><div class="sec-b">'+subs+'</div></div>';}
function render(query){var q=(query||'').trim(),ql=q.toLowerCase(),html='';if(!ql){DATA.forEach(function(sec){html+=card(sec);});}else{DATA.forEach(function(sec){html+=filterCard(sec,ql);});if(!html)html='<div class="empty">未找到“'+esc(q)+'”相关内容</div>';}document.getElementById('content').innerHTML=html;}
function toggleSec(el){el.parentNode.classList.toggle('open');}
function toggleSub(el){el.parentNode.classList.toggle('open');}
function each(list,fn){for(var i=0;i<list.length;i++)fn(list[i]);}
function expandAll(){each(document.querySelectorAll('#content .card'),function(c){c.classList.add('open');});each(document.querySelectorAll('#content .sub'),function(s){s.classList.add('open');});}
function collapseAll(){each(document.querySelectorAll('#content .card'),function(c){c.classList.remove('open');});each(document.querySelectorAll('#content .sub'),function(s){s.classList.remove('open');});}
function expandLevel(n){if(n>=1){each(document.querySelectorAll('#content .card'),function(c){c.classList.add('open');});}if(n>=2){each(document.querySelectorAll('#content .sub'),function(s){s.classList.add('open');});}}
function collapseLevel(n){if(n>=2){each(document.querySelectorAll('#content .sub'),function(s){s.classList.remove('open');});}}
render('');</script></body></html>"""
