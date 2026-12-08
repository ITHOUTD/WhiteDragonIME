package com.whale.ime.compose.tools

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whale.ime.compose.keyboard.ImeChipShape
import com.whale.ime.compose.keyboard.LocalImePalette
import com.whale.ime.preference.InputFeedbacks
import com.whale.ime.ui.R
import kotlin.math.PI
import kotlin.math.abs
import kotlinx.coroutines.launch

private val stickerColors = listOf(
    Color(0xFFEF5B60), Color(0xFFF9A04D), Color(0xFF58A5F4),
    Color(0xFF57C58A), Color(0xFFF4F4F4), Color(0xFFF6D64F),
)
private val ringColors = listOf(Color(0xFFB39AF0), Color(0xFF58C5A4), Color(0xFF78ADF0))
private val cubeOrders = 2..6
private const val QUARTER = PI / 2

private data class CubeGame(val colors: String, val moves: Int = 0)
private data class CubeDrag(val ring: CubeRing, val progress: Float)

private fun SharedPreferences.readGame(cube: TopologyCube) =
    getString("colors_${cube.order}", null)?.takeIf(cube::validColors)?.let {
        CubeGame(it, getInt("moves_${cube.order}", 0).coerceAtLeast(0))
    } ?: CubeGame(cube.shuffle())

@Composable
internal fun TopologyCubePanel(
    expanded: Boolean,
    onMenu: () -> Unit,
    onToggleHeight: () -> Unit,
    onKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("ime_topology_cube", Context.MODE_PRIVATE) }
    val palette = LocalImePalette.current
    var order by remember(prefs) { mutableIntStateOf(prefs.getInt("order", 3).coerceIn(cubeOrders)) }
    val cube = remember(order) { TopologyCube(order) }
    val games = remember(prefs) { mutableMapOf<Int, CubeGame>() }
    val histories = remember(prefs) { mutableMapOf<Int, ArrayDeque<CubeGame>>() }
    var game by remember(cube) { mutableStateOf(games.getOrPut(order) { prefs.readGame(cube) }) }
    val history = histories.getOrPut(order) { ArrayDeque() }
    var drag by remember(cube) { mutableStateOf<CubeDrag?>(null) }
    var settling by remember(cube) { mutableStateOf(false) }
    var previewView by remember { mutableStateOf(CubePreviewView()) }
    val scope = rememberCoroutineScope()
    val boardDescription = "拓扑魔方，${order}阶，按住外围圆弧，沿圆环拨动"

    fun updateGame(next: CubeGame) {
        game = next
        games[order] = next
        prefs.edit().putInt("order", order)
            .putString("colors_$order", next.colors)
            .putInt("moves_$order", next.moves).apply()
    }
    LaunchedEffect(cube) { updateGame(game) }

    fun recordMove(next: CubeGame) {
        history.addLast(game)
        if (history.size > 80) history.removeFirst()
        updateGame(next)
    }

    val onDrag by rememberUpdatedState<(CubeDrag?) -> Unit> { drag = it }
    val onRelease by rememberUpdatedState<(CubeDrag) -> Unit> { released ->
        val target = when {
            released.progress >= 0.5f -> 1f
            released.progress <= -0.5f -> -1f
            else -> 0f
        }
        settling = true
        scope.launch {
            try {
                animate(released.progress, target, animationSpec = tween(145)) { value, _ ->
                    drag = released.copy(progress = value)
                }
                if (target != 0f) {
                    val turn = CubeTurn(released.ring, target > 0)
                    recordMove(CubeGame(cube.turn(game.colors, turn), game.moves + 1))
                }
            } finally {
                drag = null
                settling = false
            }
        }
    }
    val acceptingTouch by rememberUpdatedState(!settling)

    Column(modifier.fillMaxSize().padding(horizontal = 5.dp)) {
        Row(
            Modifier.fillMaxWidth().height(42.dp),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CubeIcon(R.drawable.ic_menu_menu, "返回小游戏菜单", action = onMenu)
            cubeOrders.forEach { level ->
                val selected = order == level
                Box(
                    Modifier.weight(1f).height(34.dp).clip(ImeChipShape)
                        .background(if (selected) palette.accent else Color.Transparent)
                        .clickable(enabled = !settling && drag == null, role = Role.Button) {
                            prefs.edit().putInt("order", level).apply()
                            order = level
                        }.semantics { contentDescription = "${level}阶" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$level", color = if (selected) palette.onAccent else palette.onSurface,
                        fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                }
            }
            CubeIcon(R.drawable.ic_cube_undo, "撤销一步", enabled = history.isNotEmpty() && drag == null) {
                updateGame(history.removeLast())
            }
            CubeIcon(R.drawable.ic_cube_shuffle, "打乱当前阶数", enabled = drag == null) {
                history.clear()
                updateGame(CubeGame(cube.shuffle()))
            }
            CubeIcon(R.drawable.ic_menu_reset, "一键还原魔方", enabled = drag == null && !cube.isSolved(game.colors)) {
                recordMove(CubeGame(cube.solved))
            }
            CubeIcon(if (expanded) R.drawable.ic_menu_arrow_down else R.drawable.ic_menu_arrow_up,
                if (expanded) "收起面板" else "展开面板", enabled = drag == null, action = onToggleHeight)
            CubeIcon(R.drawable.ic_ui_keyboard, "返回键盘", action = onKeyboard)
        }

        CubeWorkspace(
            Modifier.weight(1f).fillMaxWidth(),
            expanded,
            preview = { previewModifier ->
                CubePreview(cube, game.colors, drag, previewView, previewModifier) { delta ->
                    previewView = CubePreviewView(
                        yaw = TopologyCube.angleDelta(previewView.yaw + delta.x * 0.013),
                        pitch = TopologyCube.angleDelta(previewView.pitch + delta.y * 0.013),
                    )
                }
            },
        ) {
            val idleTrack = if (palette.isDark) Color(0xFF929292) else Color(0xFFADADAD)
            val dimmedTrack = if (palette.isDark) Color(0xFF676767) else Color(0xFFC5C5C5)
            Canvas(
                Modifier.fillMaxSize()
                    .semantics { contentDescription = boardDescription }
                    .pointerInput(cube) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            val pixels = size.width.coerceAtMost(size.height) / (2 * TopologyCube.BOARD_RADIUS)
                            if (!acceptingTouch || pixels <= 0) {
                                waitForUpOrCancellation()
                                return@awaitEachGesture
                            }
                            fun point(offset: Offset) = CubePoint(
                                (offset.x - size.width / 2f) / pixels,
                                (offset.y - size.height / 2f) / pixels,
                            )
                            val initial = point(down.position)
                            val selected = cube.hit(initial, 12.dp.toPx() / pixels)
                            if (selected == null) {
                                waitForUpOrCancellation()
                                return@awaitEachGesture
                            }
                            var ring: CubeRing = selected
                            val center = cube.centers[ring.axis]
                            var angle = (initial - center).angle
                            var sweep = 0.0
                            var locked = false
                            var released = false
                            down.consume()
                            InputFeedbacks.tryVibrate()
                            onDrag(CubeDrag(ring, 0f))
                            try {
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed) break
                                    val next = point(change.position)
                                    val direction = (next - center).angle
                                    sweep += TopologyCube.angleDelta(direction - angle)
                                    angle = direction
                                    if (!locked) {
                                        val adjusted = cube.adjustLayer(ring, next)
                                        if (adjusted != ring && abs(sweep) < 0.14) {
                                            ring = adjusted
                                            sweep = 0.0
                                            InputFeedbacks.tryVibrate()
                                        }
                                        locked = abs(sweep) >= 0.14
                                    }
                                    val progress = if (locked) (sweep / QUARTER).toFloat().coerceIn(-1f, 1f) else 0f
                                    val update = CubeDrag(ring, progress)
                                    change.consume()
                                    if (!change.pressed) {
                                        released = true
                                        onRelease(update)
                                        break
                                    }
                                    onDrag(update)
                                }
                            } finally {
                                if (!released) onDrag(null)
                            }
                        }
                    },
            ) {
                val pixels = size.minDimension / (2 * TopologyCube.BOARD_RADIUS)
                fun point(value: CubePoint) = center + Offset((value.x * pixels).toFloat(), (value.y * pixels).toFloat())
                val active = drag
                val moving = active?.let { cube.beltPoints(it.ring) }.orEmpty()
                val dot = (pixels * 0.048).toFloat()
                val ringScale = if (active != null) 1.04 else 1.0
                cube.rings.forEach { ring ->
                    if (ring != active?.ring) {
                        drawCircle(if (active == null) idleTrack else dimmedTrack,
                            radius = (cube.radius(ring) * pixels).toFloat(),
                            center = point(cube.centers[ring.axis]), style = Stroke(1.dp.toPx()))
                    }
                }
                if (active != null) {
                    val ring = active.ring
                    drawCircle(ringColors[ring.axis],
                        radius = (cube.radius(ring) * pixels * ringScale).toFloat(),
                        center = point(cube.centers[ring.axis]), style = Stroke(2.dp.toPx()))
                }
                cube.points.forEachIndexed { i, position ->
                    if (i !in moving) {
                        drawCircle(Color(0xFF272727), dot + 0.65.dp.toPx(), point(position))
                        drawCircle(stickerColors[game.colors[i] - '0'], dot, point(position))
                    }
                }
                if (active != null) {
                    for (i in moving) {
                        val position = cube.previewPoint(i, active.ring, active.progress.toDouble(), ringScale)
                        drawCircle(Color(0xFF272727), dot * 1.14f + 0.65.dp.toPx(), point(position))
                        drawCircle(stickerColors[game.colors[i] - '0'], dot * 1.14f, point(position))
                    }
                }
            }
            val selectedRing = drag?.ring
            val caption = when {
                selectedRing != null -> "第 ${selectedRing.layer + 1} 层"
                cube.isSolved(game.colors) -> "已复原"
                game.moves > 0 -> "${game.moves} 步"
                else -> ""
            }
            if (caption.isNotEmpty()) {
                Text(caption, Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 3.dp),
                    color = palette.muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun CubeIcon(icon: Int, label: String, enabled: Boolean = true, action: () -> Unit) {
    val palette = LocalImePalette.current
    Box(
        Modifier.size(30.dp, 40.dp).clip(ImeChipShape).clickable(enabled, role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), label, Modifier.size(20.dp),
            tint = if (enabled) palette.onSurface else palette.muted.copy(alpha = 0.40f))
    }
}

@Composable
private fun CubeWorkspace(
    modifier: Modifier,
    expanded: Boolean,
    preview: @Composable (Modifier) -> Unit,
    board: @Composable BoxScope.() -> Unit,
) {
    if (!expanded) {
        Box(modifier, content = board)
        return
    }
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight * 1.2f
        val previewSize = if (wide) {
            (maxWidth * 0.27f).coerceAtMost(minOf(144.dp, maxHeight))
        } else {
            (maxHeight * 0.23f).coerceAtMost(138.dp)
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxSize(), content = board)
                Box(Modifier.width(previewSize).height(previewSize), contentAlignment = Alignment.TopEnd) {
                    preview(Modifier.fillMaxSize())
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(previewSize), contentAlignment = Alignment.TopEnd) {
                    preview(Modifier.size(previewSize))
                }
                Box(Modifier.weight(1f).fillMaxWidth(), content = board)
            }
        }
    }
}

@Composable
private fun CubePreview(
    cube: TopologyCube,
    colors: String,
    twist: CubeDrag?,
    view: CubePreviewView,
    modifier: Modifier,
    onOrbit: (Offset) -> Unit,
) {
    val orbit by rememberUpdatedState(onOrbit)
    val palette = LocalImePalette.current
    Canvas(
        modifier.padding(top = 3.dp, end = 4.dp)
            .clip(ImeChipShape)
            .background(palette.card.copy(alpha = 0.84f))
            .semantics { contentDescription = "实时三维魔方预览，拖动旋转视角" }
            .pointerInput(Unit) {
                detectDragGestures { change, offset ->
                    change.consume()
                    orbit(offset)
                }
            },
    ) {
        val factor = size.minDimension * 0.248f
        val outline = Color(0xFF232323)
        val tiles = cube.projectPreview(view, twist?.ring, twist?.progress?.toDouble() ?: 0.0)
        val path = Path()
        for (tile in tiles) {
            path.reset()
            tile.points.forEachIndexed { i, point ->
                val x = center.x + point.x.toFloat() * factor
                val y = center.y + point.y.toFloat() * factor
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val fill = tile.sticker?.let { lerp(Color.Black, stickerColors[colors[it] - '0'], tile.light.toFloat()) }
                ?: outline
            drawPath(path, fill)
            drawPath(path, outline, style = Stroke(0.85.dp.toPx()))
        }
    }
}
