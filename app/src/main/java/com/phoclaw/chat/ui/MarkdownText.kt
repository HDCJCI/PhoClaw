package com.phoclaw.chat.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoclaw.chat.util.MarkdownParser
import com.phoclaw.chat.util.MarkdownParser.Block
import com.phoclaw.chat.util.MarkdownParser.Span
import com.phoclaw.chat.util.SyntaxHighlighter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 把 Markdown 文本渲染成 Compose 组件。
 *
 * 针对聊天气泡做了尺寸适配：字号偏小、间距紧凑、代码块横向可滚动。
 *
 * @param streaming 内容仍在流式追加。开启后按约 11fps 采样后解析，
 *   而不是每来一个 token 就全量重排一遍 —— 解析是 O(n) 正则扫描，
 *   5000 字的回答按 token 频率（20~50/s）跑会把主线程吃满。
 *   采样间隔 90ms 在观感上仍是连续打字，但 CPU 占用降了一个数量级。
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 14.sp,
    streaming: Boolean = false
) {
    val text = rememberStreamedText(markdown, streaming)
    val parsed = remember(text) { MarkdownParser.parseWithRefs(text) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parsed.blocks.forEach { block -> BlockView(block, parsed.refs, fontSize) }
    }
}

/**
 * 流式文本的节流采样。
 *
 * 用「固定间隔推一次最新值」而不是「变化后等 90ms」：后者在 token 间隔
 * 小于 90ms 时会被无限推迟（每次新 token 都重置计时器），表现成攒一大段
 * 再突然吐出来，反而比不节流更跳。
 */
@Composable
private fun rememberStreamedText(text: String, streaming: Boolean): String {
    var shown by remember { mutableStateOf(text) }
    val latest by rememberUpdatedState(text)

    LaunchedEffect(streaming) {
        shown = latest
        if (!streaming) return@LaunchedEffect
        while (isActive) {
            delay(STREAM_SAMPLE_MS)
            if (shown != latest) shown = latest
        }
    }

    // 结束时直接用最新值，不必等下一个采样周期
    return if (streaming) shown else text
}

/** 流式采样间隔。90ms ≈ 11fps，肉眼看着是连续的，解析次数少一个数量级。 */
private const val STREAM_SAMPLE_MS = 90L

@Composable
private fun BlockView(
    block: Block,
    refs: Map<String, String>,
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    when (block) {
        is Block.Paragraph -> {
            // 整段就是一个图片时，直接渲染图片而不是「图 + 灰字占位」
            val spans = remember(block.text, refs) { MarkdownParser.parseInline(block.text, refs) }
            val onlyImage = spans.singleOrNull() as? Span.Image
            if (onlyImage != null) {
                MarkdownImage(onlyImage.url, onlyImage.alt)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = inline(block.text, refs),
                        fontSize = fontSize,
                        lineHeight = fontSize * 1.45f
                    )
                    // 段落里混排的图片（文字 + 图片同行）单独放在下方展示
                    spans.filterIsInstance<Span.Image>().forEach { MarkdownImage(it.url, it.alt) }
                }
            }
        }

        is Block.Heading -> {
            val size = when (block.level) {
                1 -> fontSize * 1.35f
                2 -> fontSize * 1.2f
                else -> fontSize * 1.08f
            }
            Column {
                Text(
                    text = inline(block.text, refs),
                    fontSize = size,
                    fontWeight = FontWeight.Bold,
                    lineHeight = size * 1.4f
                )
                remember(block.text, refs) { MarkdownParser.parseInline(block.text, refs) }
                    .filterIsInstance<Span.Image>()
                    .forEach { MarkdownImage(it.url, it.alt) }
            }
        }

        is Block.CodeBlock -> {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(9.dp)) {
                    if (block.language.isNotBlank()) {
                        Text(
                            block.language.uppercase(),
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    HighlightedCode(
                        code = block.code,
                        language = block.language,
                        fontSize = fontSize * 0.85f,
                        lineHeight = fontSize * 1.25f
                    )
                }
            }
        }

        is Block.ListItem -> Row(Modifier.fillMaxWidth()) {
            Text(
                text = if (block.ordered) "${block.index}." else "•",
                fontSize = fontSize,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.width(22.dp)
            )
            // 列表项内部也可能嵌图片（`- 图片：![x](url)`），
            // 只调 inline() 的话图片会退化成 alt 文字，这里和段落一样补上渲染
            val spans = remember(block.text, refs) { MarkdownParser.parseInline(block.text, refs) }
            Column(Modifier.weight(1f)) {
                Text(
                    text = inline(block.text, refs),
                    fontSize = fontSize,
                    lineHeight = fontSize * 1.45f
                )
                spans.filterIsInstance<Span.Image>().forEach { MarkdownImage(it.url, it.alt) }
            }
        }

        is Block.TaskItem -> Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.Top
        ) {
            // 手绘复选框。不用 ☑ / ☐ 字符是因为各设备字体差异太大：
            // 同一个码位在有些机器上是细线方框、有些机器上直接渲染成彩色 emoji，
            // 跟正文完全不在一个视觉层级上。Canvas 画出来的尺寸、圆角、
            // 线条粗细都可控，和 Material 的观感一致。
            TaskCheckbox(
                checked = block.checked,
                modifier = Modifier
                    .padding(top = (fontSize.value * 0.22f).dp)
                    .size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = inline(block.text, refs),
                fontSize = fontSize,
                lineHeight = fontSize * 1.45f,
                // 已完成的项加删除线 + 淡化，一眼能看出进度
                textDecoration = if (block.checked) TextDecoration.LineThrough else null,
                color = if (block.checked) MaterialTheme.colorScheme.onSurfaceVariant
                else Color.Unspecified,
                modifier = Modifier.weight(1f)
            )
        }

        is Block.Quote -> Row(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .width(3.dp)
                    .heightIn(min = 18.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        RoundedCornerShape(2.dp)
                    )
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = inline(block.text, refs),
                fontSize = fontSize * 0.95f,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontStyle = FontStyle.Italic,
                lineHeight = fontSize * 1.4f,
                modifier = Modifier.weight(1f)
            )
        }

        is Block.Table -> MarkdownTable(block, refs, fontSize)

        Block.Divider -> Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
    }
}

/** 任务列表的复选框。
 *
 * 手绘而不是用 ☑ / ☐ 字符：同一段 Unicode 在不同设备上差异很大 ——
 * 有的机器是细线条方框，有的直接渲染成彩色 emoji（截图里那种立体灰块），
 * 跟正文完全不在一个视觉层级。这里画方框 + 对勾，尺寸、圆角、
 * 描边粗细都是确定的。
 *
 * 勾选态用主题色填充方块 + 白色对勾；未勾选用描边空心方块。
 */
/**
 * 带语法着色的代码块。
 *
 * 着色结果按（code, language, 明暗）缓存 —— 流式期间同一段代码块每 90ms
 * 重算一次，中等的代码块（200 行）单次扫描不到 1ms，不缓存也可以，
 * 但用户往上翻历史时几十个代码块同时重组就没必要重复算了。
 *
 * 横向滚动仍然保留：着色只改颜色，不改换行策略。长行照旧可以拖着看，
 * 这是聊天里读代码最实际的需要 —— 自动折行会把缩进搞乱。
 */
@Composable
private fun HighlightedCode(
    code: String,
    language: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    lineHeight: androidx.compose.ui.unit.TextUnit
) {
    val dark = isSystemInDarkTheme()
    val annotated = remember(code, language, dark) {
        buildAnnotatedString {
            SyntaxHighlighter.highlight(code, language).forEach { segment ->
                val color = codeColor(segment.kind, dark)
                if (color == null) append(segment.text)
                else withStyle(SpanStyle(color = color)) { append(segment.text) }
            }
        }
    }
    Text(
        text = annotated,
        fontFamily = FontFamily.Monospace,
        fontSize = fontSize,
        lineHeight = lineHeight,
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .fillMaxWidth()
    )
}

/**
 * 代码着色配色。
 *
 * 亮暗两套是分别调的，不是把同一组颜色改透明度 —— 深色下高饱和的紫色放到
 * 白底上会刺眼到看不清，而浅色里那种沉稳的深紫放到黑底上又几乎看不见。
 */
private fun codeColor(kind: SyntaxHighlighter.Kind, dark: Boolean): Color? = when (kind) {
    SyntaxHighlighter.Kind.PLAIN -> null
    SyntaxHighlighter.Kind.KEYWORD ->
        if (dark) Color(0xFFC792EA) else Color(0xFF7C3AED)
    SyntaxHighlighter.Kind.STRING ->
        if (dark) Color(0xFFA5D6A7) else Color(0xFF047857)
    SyntaxHighlighter.Kind.COMMENT ->
        if (dark) Color(0xFF7F8B99) else Color(0xFF6B7280)
    SyntaxHighlighter.Kind.NUMBER ->
        if (dark) Color(0xFFF0A868) else Color(0xFFB45309)
    SyntaxHighlighter.Kind.TYPE ->
        if (dark) Color(0xFF8AB4F8) else Color(0xFF1D4ED8)
    SyntaxHighlighter.Kind.META ->
        if (dark) Color(0xFFE8C07D) else Color(0xFFA16207)
}

@Composable
private fun TaskCheckbox(checked: Boolean, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val onAccent = MaterialTheme.colorScheme.onPrimary

    Canvas(modifier) {
        val stroke = size.minDimension * 0.11f
        val radius = size.minDimension * 0.22f

        if (checked) {
            // 实心方块
            drawRoundRect(
                color = accent,
                size = Size(size.width, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius)
            )
            // 白色对勾
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * 0.24f, h * 0.52f)
                lineTo(w * 0.43f, h * 0.71f)
                lineTo(w * 0.77f, h * 0.31f)
            }
            drawPath(
                path = path,
                color = onAccent,
                style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            )
        } else {
            // 空心方块：描边往里收半个线宽，否则会被裁掉一半
            val inset = stroke / 2f
            drawRoundRect(
                color = outline,
                topLeft = Offset(inset, inset),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                style = Stroke(width = stroke)
            )
        }
    }
}

/** 表格：列宽按内容自适应，整体可横向滚动。 */
@Composable
private fun MarkdownTable(
    table: Block.Table,
    refs: Map<String, String>,
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    val colCount = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    if (colCount == 0) return

    // 估算每列宽度：取该列所有单元格的字符数上限
    val widths = (0 until colCount).map { c ->
        val headerLen = table.header.getOrNull(c)?.length ?: 0
        val bodyMax = table.rows.maxOfOrNull { it.getOrNull(c)?.length ?: 0 } ?: 0
        maxOf(headerLen, bodyMax).coerceIn(6, 24)
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp, MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            // 表头
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
                table.header.forEachIndexed { i, cell ->
                    TableCell(
                        text = cell,
                        widthChars = widths.getOrElse(i) { 8 },
                        fontSize = fontSize,
                        bold = true,
                        refs = refs
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            // 数据行
            table.rows.forEach { row ->
                Row {
                    (0 until colCount).forEach { i ->
                        TableCell(
                            text = row.getOrNull(i).orEmpty(),
                            widthChars = widths.getOrElse(i) { 8 },
                            fontSize = fontSize,
                            bold = false,
                            refs = refs
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    text: String,
    widthChars: Int,
    fontSize: androidx.compose.ui.unit.TextUnit,
    bold: Boolean,
    refs: Map<String, String> = emptyMap()
) {
    Text(
        text = inline(text, refs),
        fontSize = fontSize * 0.9f,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        lineHeight = fontSize * 1.3f,
        modifier = Modifier
            .width((widthChars * 8).dp)
            .padding(horizontal = 7.dp, vertical = 5.dp)
    )
}

/** 把行内片段组合成 AnnotatedString。
 *
 * 链接用 Compose 的 [withLink] 注册真实可点击区域 —— 只给 SpanStyle 上色
 * 的话文字看着像链接但点不动。点击后交给系统浏览器打开。 */
@Composable
private fun inline(text: String, refs: Map<String, String> = emptyMap()): AnnotatedString {
    val spans = remember(text, refs) { MarkdownParser.parseInline(text, refs) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val linkColor = MaterialTheme.colorScheme.primary

    return remember(spans, codeBg, linkColor) {
        buildAnnotatedString {
            spans.forEach { span ->
                when (span) {
                    is Span.Plain -> append(span.text)

                    is Span.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(span.text)
                    }

                    is Span.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(span.text)
                    }

                    is Span.BoldItalic -> withStyle(
                        SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
                    ) { append(span.text) }

                    is Span.Strikethrough -> withStyle(
                        SpanStyle(textDecoration = TextDecoration.LineThrough)
                    ) { append(span.text) }

                    is Span.Underline -> withStyle(
                        SpanStyle(textDecoration = TextDecoration.Underline)
                    ) { append(span.text) }

                    is Span.Code -> withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                            fontSize = 13.sp
                        )
                    ) { append(span.text) }

                    is Span.Link -> withLink(
                        LinkAnnotation.Url(
                            url = span.url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    fontWeight = FontWeight.Medium,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        )
                    ) { append(span.text) }

                    // 图片不在这里画：实际图片由 MarkdownImage 组件渲染。
                    // 这里也不追加 alt 文字 —— 否则图片渲染成功后会变成
                    // 「alt 文字 + 图片」上下重复；加载失败时 MarkdownImage
                    // 自己会把 alt 显示在占位框里，信息不会丢。
                    is Span.Image -> Unit
                }
            }
        }
    }
}

// ==================================================================== 图片渲染

/**
 * Markdown 图片。
 *
 * 为什么不引 Coil：本项目在离线环境构建，加新依赖会导致构建失败。
 * 这里用已有的 OkHttp 下载字节流，交给 BitmapFactory 解码，
 * 结果缓存在一个简单的内存 LRU 里 —— 图片数量不多，够用。
 *
 * 只支持 http(s) 网络图片；其他协议显示占位提示。
 */
@Composable
private fun MarkdownImage(url: String, alt: String) {
    val context = LocalContext.current
    val isRemote = url.startsWith("http://") || url.startsWith("https://")

    if (!isRemote) {
        // 本地路径目前读不了（工作区文件不在 App 可直接访问的沙箱里），
        // 把原地址显示出来，用户至少知道这里本该有张图
        ImagePlaceholder(
            alt = alt.ifBlank { "图片" },
            hint = "本地地址暂不支持显示"
        )
        return
    }

    var loading by remember(url) { mutableStateOf(true) }
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var error by remember(url) { mutableStateOf<String?>(null) }

    LaunchedEffect(url) {
        val cached = ImageCache.get(url)
        if (cached != null) {
            bitmap = cached; loading = false
        } else {
            when (val r = ImageLoader.load(url)) {
                is ImageLoader.Result.Ok -> bitmap = r.bitmap
                is ImageLoader.Result.Fail -> error = r.reason
            }
            loading = false
        }
    }

    when {
        loading -> ImagePlaceholder(alt = alt.ifBlank { "图片" }, hint = "加载中…")

        error != null -> ImagePlaceholder(
            alt = alt.ifBlank { "图片" },
            hint = "$error · 点此用浏览器打开",
            // 失败时给个可点的入口，用户能自己去浏览器看
            onClick = { openUrl(context, url) }
        )

        else -> {
            val bmp = bitmap ?: return
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp, MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = alt.ifBlank { "图片" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp)
                        .clickable { openUrl(context, url) },
                    contentScale = ContentScale.FillWidth
                )
            }
        }
    }
}

/** 图片占位框：显示 alt 文字与状态说明，[onClick] 非空时可点。 */
@Composable
private fun ImagePlaceholder(alt: String, hint: String, onClick: (() -> Unit)? = null) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp, MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp, horizontal = 14.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = "🖼", fontSize = 22.sp)
            Text(
                text = alt,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = hint,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
    }
}

/** 交给系统打开链接。 */
private fun openUrl(context: android.content.Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
        // 没有浏览器或链接无法解析时静默失败，不打断阅读
    }
}

/** 图片内存缓存。上限 24 张，按插入顺序淘汰最早的。 */
private object ImageCache {
    private const val MAX = 24
    private val map = object : LinkedHashMap<String, android.graphics.Bitmap>(MAX, 0.75f, false) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, android.graphics.Bitmap>?
        ) = size > MAX
    }

    @Synchronized
    fun get(key: String): android.graphics.Bitmap? = map[key]

    @Synchronized
    fun put(key: String, value: android.graphics.Bitmap) {
        map[key] = value
    }
}

/** 用 OkHttp 拉取图片并解码。
 *
 * 返回带失败原因的结果，而不是裸 null —— 加载不出来时用户能一眼看出
 * 是网络不通、404、还是解码失败，省得干瞪眼。 */
private object ImageLoader {
    private val client by lazy {
        okhttp3.OkHttpClient.Builder()
            .proxySelector(com.phoclaw.chat.data.ProxyHub.selector)
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            // 跟随重定向，很多图床会用 302 跳转
            .followRedirects(true)
            .build()
    }

    /** 单张图最大 12 MB，防止把内存吃爆。 */
    private const val MAX_BYTES = 12 * 1024 * 1024

    sealed interface Result {
        data class Ok(val bitmap: android.graphics.Bitmap) : Result
        data class Fail(val reason: String) : Result
    }

    suspend fun load(url: String): Result = withContext(Dispatchers.IO) {
        try {
            val request = okhttp3.Request.Builder()
                .url(url)
                // 部分图床会校验 Referer / UA，带上更稳
                .header("User-Agent", "Mozilla/5.0 (Android) PhoClaw")
                .header("Accept", "image/*,*/*;q=0.8")
                .build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.Fail("服务器返回 ${resp.code}")

                val body = resp.body ?: return@withContext Result.Fail("响应为空")
                if (body.contentLength() > MAX_BYTES) return@withContext Result.Fail("图片超过 12 MB")
                val bytes = body.bytes()
                if (bytes.isEmpty()) return@withContext Result.Fail("内容为空")
                if (bytes.size > MAX_BYTES) return@withContext Result.Fail("图片超过 12 MB")

                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return@withContext Result.Fail("不是可识别的图片格式")

                ImageCache.put(url, bmp)
                Result.Ok(bmp)
            }
        } catch (e: java.net.SocketTimeoutException) {
            Result.Fail("连接超时")
        } catch (e: java.net.UnknownHostException) {
            Result.Fail("域名解析失败")
        } catch (e: javax.net.ssl.SSLException) {
            Result.Fail("HTTPS 握手失败")
        } catch (e: java.io.IOException) {
            Result.Fail("网络错误")
        } catch (e: Exception) {
            Result.Fail("加载失败")
        }
    }
}
