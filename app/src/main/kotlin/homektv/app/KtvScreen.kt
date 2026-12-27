package homektv.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import homektv.core.AppState
import homektv.core.Notice
import homektv.core.NowPlaying
import homektv.core.Phase
import homektv.core.QueueItem
import homektv.core.Song
import homektv.core.recent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// Design tokens: docs/adr/0009-visual-design.md. Sizes are the 1280x720 design scaled by 0.75,
// because a 1080p TV is 960x540 dp.
private val Bg = Color(0xFF0D0716)
private val Card = Color(0xFF1A1030)
private val Raised = Color(0xFF24143F)
private val CardHot = Color(0xFF3A1D5C)
private val Track = Color(0xFF3A2A5E)
private val Border = Color(0xFF4A3A72)
private val TextMain = Color(0xFFF4EEFF)
private val Muted = Color(0xFFB9A9D9)
private val Magenta = Color(0xFFFF3D9A)
private val MagentaText = Color(0xFFFF5FB0)
private val Cyan = Color(0xFF35E0F2)
private val Amber = Color(0xFFFFC94D)
private val Display = FontFamily(Font(R.font.chakra_petch_bold, FontWeight.Bold))
private val Legible = Shadow(Color(0xFF0D0716), Offset(0f, 2f), 8f)

@Composable
private fun T(
    text: String,
    size: TextUnit,
    color: Color = TextMain,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    family: FontFamily? = null,
    shadow: Shadow? = null,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
) = BasicText(
    text = text,
    modifier = modifier,
    style = TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = family, shadow = shadow, textAlign = align),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun KtvScreen(app: KtvApp, hint: String?, showQueue: Boolean) {
    val state by app.engine.state.collectAsStateWithLifecycle()
    var notice by remember { mutableStateOf<Notice?>(null) }
    LaunchedEffect(Unit) {
        app.engine.notices.collectLatest {
            notice = it
            delay(4500)
            notice = null
        }
    }
    // The address can change when the TV reconnects to Wi-Fi, so look it up again now and then.
    val address by produceState<String?>(null) {
        while (true) {
            value = lanAddress()
            delay(10_000)
        }
    }
    val url = address?.let { "http://$it:$SERVER_PORT" }
    val now = state.now

    Box(Modifier.fillMaxSize().background(Bg)) {
        // The video surface stays in the tree for the whole session; other screens draw over it.
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    setShutterBackgroundColor(0xFF0D0716.toInt())
                    player = app.player.exo
                }
            },
        )

        when {
            now == null -> Idle(url, remember(state.rev == 0L, now) { app.store.history().recent(4) })
            now.phase == Phase.PREPARING -> Preparing(now, state.queue.firstOrNull(), url)
            else -> Playing(now, state, url)
        }

        if (showQueue) QueuePanel(state)

        notice?.let { Toast(it) }
        hint?.let { Hint(it) }
    }
}

@Composable
private fun Idle(url: String?, recent: List<Song>) {
    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 54.dp, vertical = 42.dp), verticalArrangement = Arrangement.spacedBy(30.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(54.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(27.dp)) {
                T("HOME KTV", 78.sp, MagentaText, FontWeight.Bold, family = Display, shadow = Shadow(Magenta.copy(alpha = 0.8f), Offset.Zero, 54f))
                Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                    listOf("手机连上家里的 Wi-Fi", "用相机扫右边的二维码", "搜歌，点歌，开唱").forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(33.dp).border(1.5.dp, Cyan, CircleShape), contentAlignment = Alignment.Center) {
                                T("${i + 1}", 18.sp, Cyan, FontWeight.Bold, family = Display)
                            }
                            T(step, 22.sp, weight = FontWeight.Medium)
                        }
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (url != null) {
                    Qr(url, 240.dp)
                    T(url.removePrefix("http://"), 18.sp, Cyan, FontWeight.Bold, family = Display)
                } else {
                    Box(Modifier.size(240.dp).background(Card, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                        T("电视没有连上网络", 18.sp, Amber, align = TextAlign.Center, maxLines = 2)
                    }
                }
            }
        }
        if (recent.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                T("最近唱过", 15.sp, Cyan, FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    recent.forEach { song ->
                        Column(Modifier.weight(1f).height(57.dp).background(Card, RoundedCornerShape(9.dp)).padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                            T(song.title, 16.sp, weight = FontWeight.Bold)
                            T(song.channel, 13.sp, Muted)
                        }
                    }
                    // Keep the cards the same width when fewer than four songs have been sung.
                    repeat(4 - recent.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Preparing(now: NowPlaying, next: QueueItem?, url: String?) {
    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 90.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(21.dp),
        ) {
            T("下 一 首", 21.sp, Cyan, FontWeight.Bold)
            T(now.item.song.title, 54.sp, weight = FontWeight.Black, shadow = Shadow(Magenta.copy(alpha = 0.7f), Offset.Zero, 48f), align = TextAlign.Center, maxLines = 2)
            T("${now.item.by} 请准备", 27.sp, MagentaText, FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Bar(now.item.progress / 100f, Modifier.width(480.dp).height(8.dp))
            T("正在准备歌曲 ${now.item.progress}%", 16.sp, Muted)
        }
        Corner(url)
        if (next != null) {
            T("之后：${next.song.title} · ${next.by}", 18.sp, Muted, modifier = Modifier.align(Alignment.BottomEnd).padding(30.dp, 24.dp).widthIn(max = 520.dp))
        }
    }
}

@Composable
private fun Playing(now: NowPlaying, state: AppState, url: String?) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopEnd).padding(30.dp, 24.dp).widthIn(max = 420.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            T(now.item.song.title, 24.sp, weight = FontWeight.Black, shadow = Legible, align = TextAlign.End)
            val key = if (state.pitch == 0) "" else if (state.pitch > 0) " · 升调 +${state.pitch}" else " · 降调 ${state.pitch}"
            T("${now.item.by} 正在唱 · ${clock(now.positionMs)} / ${clock(now.durationMs)}$key", 18.sp, Cyan, FontWeight.Bold, shadow = Legible)
        }
        if (now.paused) {
            T("已暂停", 54.sp, weight = FontWeight.Black, shadow = Legible, modifier = Modifier.align(Alignment.Center).background(Bg.copy(alpha = 0.78f), RoundedCornerShape(18.dp)).padding(36.dp, 18.dp))
        }
        Corner(url)
        // "Up next" would cover the lyrics if it stayed, so it only appears when it is news: for a
        // few seconds when the next song changes, and again as the current song is about to end.
        val next = state.queue.firstOrNull()
        var fresh by remember { mutableStateOf(false) }
        LaunchedEffect(next?.id) {
            fresh = next != null
            delay(NEXT_FLASH_MS)
            fresh = false
        }
        val ending = now.durationMs > 0 && now.durationMs - now.positionMs <= NEXT_BEFORE_END_MS
        if (next != null && (fresh || ending)) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(30.dp, 24.dp).background(Bg.copy(alpha = 0.78f), RoundedCornerShape(10.dp)).padding(15.dp, 9.dp).widthIn(max = 560.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T("下一首", 18.sp, Muted)
                T(next.song.title, 18.sp, Amber, FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                T(next.by, 18.sp, Cyan)
            }
        }
    }
}

private const val NEXT_FLASH_MS = 8_000L
private const val NEXT_BEFORE_END_MS = 20_000L

/** The small "scan to add a song" code kept in the bottom-left corner while a song is on. */
@Composable
private fun BoxScope.Corner(url: String?) {
    if (url == null) return
    Box(Modifier.align(Alignment.BottomStart).padding(30.dp, 24.dp)) {
        Qr(url, 90.dp)
    }
}

@Composable
private fun QueuePanel(state: AppState) {
    Box(Modifier.fillMaxSize().background(Bg.copy(alpha = 0.6f))) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(390.dp).background(Bg).border(1.dp, Magenta).padding(24.dp, 30.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            state.now?.let { now ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T(if (now.phase == Phase.PLAYING) "正在唱 · ${now.item.by}" else "正在准备", 15.sp, Cyan, FontWeight.Bold)
                    T(now.item.song.title, 24.sp, weight = FontWeight.Black)
                }
            }
            T(if (state.queue.isEmpty()) "后面没有歌了" else "接下来 · ${state.queue.size} 首", 18.sp, Cyan, FontWeight.Bold)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.queue.take(6).forEachIndexed { i, item ->
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).background(if (i == 0) CardHot else Card, RoundedCornerShape(9.dp)).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        T("${i + 1}", 20.sp, MagentaText, FontWeight.Bold, family = Display, modifier = Modifier.width(21.dp))
                        T(item.song.title, 18.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        T(item.by, 15.sp, Cyan)
                    }
                }
                if (state.queue.size > 6) T("还有 ${state.queue.size - 6} 首", 15.sp, Muted)
            }
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                listOf(listOf("确认" to "暂停", "右" to "切歌"), listOf("左" to "重唱", "上下" to "升降调")).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        pair.forEach { (key, action) ->
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.height(27.dp).widthIn(min = 36.dp).border(1.dp, Border, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                    T(key, 14.sp, weight = FontWeight.Bold)
                                }
                                T(action, 15.sp, Muted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Toast(notice: Notice) {
    val error = notice.kind == "error"
    Row(
        Modifier.align(Alignment.TopStart).padding(30.dp, 54.dp).background(Raised, RoundedCornerShape(12.dp)).border(1.dp, if (error) Amber else Cyan, RoundedCornerShape(12.dp)).padding(16.dp, 10.dp).widthIn(max = 520.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (notice.by.isNotEmpty()) T(notice.by, 18.sp, Cyan, FontWeight.Bold)
        T(notice.text, 18.sp, if (error) Amber else TextMain)
    }
}

@Composable
private fun BoxScope.Hint(text: String) {
    T(
        text, 27.sp, weight = FontWeight.Bold,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp).background(Raised, RoundedCornerShape(15.dp)).border(1.dp, Magenta, RoundedCornerShape(15.dp)).padding(27.dp, 12.dp),
    )
}

@Composable
private fun Bar(fraction: Float, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(50)).background(Track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Magenta))
    }
}

/** A QR code drawn straight onto a canvas: dark modules on a white rounded square. */
@Composable
private fun Qr(text: String, size: Dp) {
    val matrix = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2)) }
    Canvas(Modifier.size(size).clip(RoundedCornerShape(size / 14)).background(Color.White)) {
        val cell = this.size.width / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                // Draw each module a hair larger than its cell so no seams show between them.
                if (matrix[x, y]) drawRect(Bg, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
