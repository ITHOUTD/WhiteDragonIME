package com.whale.ime.compose.tools.playground

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import androidx.core.animation.doOnEnd
import com.whale.ime.preference.InputFeedbacks
import kotlin.math.*

/** A dependency-free Android View. Attach only while the playground panel is visible. */
class PlaygroundView(
    context: Context,
    private val embeddedNavigation: Boolean = false,
    private val onProgressChanged: (PlaygroundView) -> Unit = {},
    private val onExit: () -> Unit = {},
) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val board = RectF()
    private val artSliders = Array(2) { RectF() }
    private var activeArtSlider = -1
    private var artPreviewValue = 0
    private val hit = mutableListOf<Pair<RectF, () -> Unit>>()
    private val games = mutableMapOf<Pair<GameKind,Int>,Game>()
    private val savedGames = mutableMapOf<String, IntArray>()
    private val lastSize = mutableMapOf<GameKind,Int>()
    private var current: Game? = null
    private var downX=0f; private var downY=0f; private var drag=-1; private var ring=-1
    private var ringDragOffset = 0f
    private var rollingRing = -1
    private var ringRollOffset = 0f
    private var ringAnimator: ValueAnimator? = null
    private var graphX = 0f
    private var graphY = 0f
    private var armed=false; private var pointer=-1; private var running=false
    private var hostVisible = false
    private var progressDirty = false
    private var pressedAction: (() -> Unit)?=null
    private val palette=intArrayOf(0xff5e9be0.toInt(),0xff65ba98.toInt(),0xffeac362.toInt(),0xffe08790.toInt(),0xffa68bd5.toInt(),0xffe2a36a.toInt())
    var canvasBg:Int=0xff292929.toInt(); private set
    private var foreground=0xfff0f0f0.toInt();private var panel=0xff393939.toInt();private var muted=0xffa4a4a4.toInt()
    private fun dp(n:Float)=n*resources.displayMetrics.density
    private val ticker = object : Runnable {
        override fun run() {
            val game = current as? Life
            if (!running || game == null || !canRun()) {
                stop()
                return
            }
            game.step()
            progressDirty = true
            invalidate()
            postDelayed(this, 250)
        }
    }

    private fun canRun() = (!embeddedNavigation || hostVisible) && isShown &&
        windowVisibility == VISIBLE && isAttachedToWindow

    fun setHostVisible(visible: Boolean) {
        hostVisible = visible
        if (!visible) {
            stop()
            clearGesture()
        }
    }

    fun stop() {
        val wasRunning = running
        val wasRolling = ringAnimator != null
        running = false
        removeCallbacks(ticker)
        cancelRingRoll()
        saveProgress()
        if (wasRunning || wasRolling) invalidate()
    }

    private fun saveProgress() {
        if (!progressDirty) return
        progressDirty = false
        onProgressChanged(this)
    }

    private fun finishMove() {
        progressDirty = true
        saveProgress()
    }

    fun setPalette(bg:Int,fg:Int,controls:Int,secondary:Int){
        if (canvasBg == bg && foreground == fg && panel == controls && muted == secondary) return
        canvasBg=bg;foreground=fg;panel=controls;muted=secondary;invalidate()
    }
    fun showMenu(){stop();clearGesture();current=null;invalidate()}
    fun open(kind: GameKind, size: Int = lastSize[kind] ?: kind.sizes.first()) {
        stop()
        clearGesture()
        lastSize[kind] = size
        current = games.getOrPut(kind to size) {
            val game = makeGame(kind, size)
            val snapshot = savedGames.remove("${kind.name}:$size")
            snapshot?.let { runCatching { game.restore(it.copyOfRange(1, it.size), it[0]) } }
            progressDirty = true
            game
        }
        saveProgress()
        invalidate()
    }

    fun exportProgress(): Map<String, IntArray> = savedGames + games.entries.associate { (key, game) ->
        "${key.first.name}:${key.second}" to (intArrayOf(game.moves) + game.snapshot())
    }

    /** Host supplies only snapshots written by the matching local save schema. */
    fun importProgress(data: Map<String, IntArray>) {
        stop()
        clearGesture()
        for ((key, values) in data) {
            val parts = key.split(':', limit = 2)
            val kind = GameKind.entries.firstOrNull { it.name == parts[0] } ?: continue
            val size = parts.getOrNull(1)?.toIntOrNull() ?: continue
            if (size !in kind.sizes || values.isEmpty()) continue
            val game = games[kind to size]
            if (game == null) savedGames[key] = values.copyOf()
            else runCatching { game.restore(values.copyOfRange(1, values.size), values[0]) }
        }
        invalidate()
    }
    override fun onDetachedFromWindow(){stop();clearGesture();super.onDetachedFromWindow()}
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE)stop()}
    override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(visibility!=VISIBLE)stop()}
    private fun clearGesture() {
        pointer = -1
        drag = -1
        ring = -1
        ringDragOffset = 0f
        armed = false
        pressedAction = null
        if (activeArtSlider >= 0) {
            activeArtSlider = -1
            invalidate()
        }
        parent?.requestDisallowInterceptTouchEvent(false)
    }
    private fun text(c:Canvas,s:String,x:Float,y:Float,sz:Float,col:Int=foreground){p.style=Paint.Style.FILL;p.color=col;p.textSize=sz;p.textAlign=Paint.Align.CENTER;c.drawText(s,x,y-(p.ascent()+p.descent())/2,p)}
    private fun rect(c:Canvas,x:Float,y:Float,w:Float,h:Float,col:Int,rad:Float=dp(5f)){p.style=Paint.Style.FILL;p.color=col;c.drawRoundRect(x,y,x+w,y+h,rad,rad,p)}
    private fun line(c:Canvas,x:Float,y:Float,u:Float,v:Float,col:Int,th:Float){p.style=Paint.Style.STROKE;p.strokeWidth=th;p.strokeCap=Paint.Cap.ROUND;p.color=col;c.drawLine(x,y,u,v,p);p.style=Paint.Style.FILL}
    private fun dot(c:Canvas,x:Float,y:Float,r:Float,col:Int){p.style=Paint.Style.FILL;p.color=col;c.drawCircle(x,y,r,p)}
    private fun button(c:Canvas,s:String,r:RectF,action:()->Unit){rect(c,r.left,r.top,r.width(),r.height(),panel);text(c,s,r.centerX(),r.centerY(),min(dp(13f),r.width()/max(2,s.length)*.9f));hit.add(r to action)}
    private fun buttons(c: Canvas, labels: List<Pair<String, () -> Unit>>, top: Float, span: Float = width.toFloat(), buttonHeight: Float = dp(34f)) {
        val gap = dp(3f)
        val w = (span - gap * (labels.size + 1)) / labels.size
        for ((i, item) in labels.withIndex()) {
            val left = gap + i * (w + gap)
            button(c, item.first, RectF(left, top, left + w, top + buttonHeight), item.second)
        }
    }
    private fun sizeLabel(g:Game)=when(g){is Art->arrayOf("玫瑰线","玑镂纹","李萨如","黄金角","希尔伯特")[g.size];is Rings->"${g.size}珠/环";is Untangle->"${g.size}节点";else->"${g.size}×${g.size}"}
    private fun nextSize(g:Game){val a=g.kind.sizes;open(g.kind,a[(a.indexOf(g.size)+1)%a.size])}
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        hit.clear()
        board.setEmpty()
        artSliders.forEach { it.setEmpty() }
        if (width <= 0 || height <= 0) return
        // AndroidView shares a host with the Compose toolbar and must paint only inside its bounds.
        rect(c, 0f, 0f, width.toFloat(), height.toFloat(), canvasBg, 0f)
        val g=current
        val wide = width >= dp(320f) && width > height * 1.55f
        if (g == null) {
            if (!embeddedNavigation) buttons(c, listOf("返回键盘" to { stop(); onExit() }), dp(3f))
            val top = dp(if (embeddedNavigation) 4f else 43f)
            val margin = dp(6f)
            val columns = if (wide) 4 else 2
            val h = (height - top - margin) / (GameKind.entries.size / columns)
            val w = (width - margin * (columns + 1)) / columns
            if (h <= dp(4f) || w <= 0) return
            for ((i, kind) in GameKind.entries.withIndex()) {
                val x = margin + i % columns * (w + margin)
                val y = top + i / columns * h
                button(c, kind.label, RectF(x, y, x + w, y + h - dp(4f))) { open(kind) }
            }
            return
        }
        val controls = buildList<Pair<String, () -> Unit>> {
            add("游戏列表" to { showMenu() })
            add(sizeLabel(g) to { nextSize(g) })
            add("撤销" to { stop(); if (g.undo()) finishMove(); invalidate() })
            add("新局" to { stop(); g.reset(); finishMove(); invalidate() })
            if (!embeddedNavigation) add("键盘" to { stop(); onExit() })
        }
        val lifeControls = if (g is Life) buildList<Pair<String, () -> Unit>> {
            add((if (running) "暂停" else "运行") to {
                if (running) stop()
                else if (canRun()) { running = true; postDelayed(ticker, 250) }
                invalidate()
            })
            add("单步" to { stop(); g.step(); finishMove(); invalidate() })
            add("清空" to { stop(); g.clear(); finishMove(); invalidate() })
        } else emptyList()
        val hint=when(g){is Rings->"外弧拨动 · 按编号归位";is Loop->"滑动整行/列 · 按编号归位";is Lights->"点击熄灭全部灯";is Untangle->"拖动节点消除交叉";is Net->"点按旋转 · 连通所有线路";is Twiddle->"点击四格交点顺转，长按逆转";is Life->"点击细胞 · 有限边界";else->""}
        val state=if(g.won()) "已完成！" else if(g is Life) "${g.moves} 次操作" else if(g is Art) "" else "${g.moves} 步"
        val available: RectF
        if (wide) {
            val side = dp(154f)
            val rows = controls.chunked(2)
            val rowCount = rows.size + if (lifeControls.isEmpty()) 0 else 1
            val rowHeight = ((height - dp(27f)) / rowCount).coerceIn(dp(18f), dp(32f))
            text(c, "${g.kind.label}  $state", side / 2, dp(11f), dp(11f))
            rows.forEachIndexed { index, row -> buttons(c, row, dp(21f) + index * rowHeight, side, rowHeight - dp(3f)) }
            if (lifeControls.isNotEmpty()) buttons(c, lifeControls, dp(21f) + rows.size * rowHeight, side, rowHeight - dp(3f))
            else if (hint.isNotEmpty() && height > dp(122f)) text(c, hint, side / 2, dp(101f), dp(9f), muted)
            available = RectF(side + dp(4f), dp(3f), width - dp(4f), height - dp(4f))
        } else {
            buttons(c, controls, dp(3f))
            text(c, "${g.kind.label}  $state", width / 2f, dp(47f), dp(12f))
            if (hint.isNotEmpty()) text(c, hint, width / 2f, dp(62f), dp(11f), muted)
            if (lifeControls.isNotEmpty()) buttons(c, lifeControls, height - dp(38f))
            available = RectF(dp(6f), dp(if (g is Art) 56f else 72f), width - dp(6f), height - dp(if (lifeControls.isEmpty()) 4f else 43f))
        }
        if (g is Art) {
            drawArtSliders(c, g, available)
            available.top += dp(46f)
        }
        val span = min(available.width(), available.height())
        if (span <= 0) return
        val half = span / 2
        board.set(available.centerX() - half, available.centerY() - half, available.centerX() + half, available.centerY() + half)
        when(g){is Rings->drawRings(c,g);is Untangle->drawGraph(c,g);is Art->drawArt(c,g);else->drawGrid(c,g)}
    }
    private fun bx(x:Float)=board.left+x*board.width();private fun by(y:Float)=board.top+y*board.height()
    private fun artValue(game: Art, index: Int): Int = when {
        activeArtSlider == index -> artPreviewValue
        index == 0 -> game.p
        else -> game.q
    }

    private fun drawArtSliders(canvas: Canvas, game: Art, area: RectF) {
        val labels = when (game.size) {
            2 -> listOf("横向频率", "纵频与相位")
            3 -> listOf("点数", "角度偏移")
            4 -> listOf("阶数")
            else -> listOf("曲线频率")
        }
        val gap = dp(6f)
        val totalWidth = min(area.width(), dp(180f) * labels.size)
        val sliderWidth = (totalWidth - gap * (labels.size - 1)) / labels.size
        val inset = dp(14f)
        if (sliderWidth <= 2 * inset) return
        for ((index, label) in labels.withIndex()) {
            val left = area.centerX() - totalWidth / 2 + index * (sliderWidth + gap)
            val bounds = artSliders[index]
            bounds.set(left, area.top, left + sliderWidth, area.top + dp(44f))
            val value = artValue(game, index)
            val displayValue = when {
                game.size == 4 -> "${2 + value / 25}"
                game.size == 3 && index == 0 -> "${100 + value * 8}"
                game.size == 3 -> "${value - 50} mrad"
                index == 0 -> "${2 + value / 14}"
                else -> "${2 + value / 15} / ${value * 180 / 100}°"
            }
            val trackLeft = bounds.left + inset
            val trackRight = bounds.right - inset
            val trackY = bounds.top + dp(29f)
            val thumbX = trackLeft + (trackRight - trackLeft) * value / 100
            rect(canvas, bounds.left, bounds.top, bounds.width(), bounds.height(), panel)
            text(canvas, "$label $displayValue", bounds.centerX(), bounds.top + dp(11f), dp(11f))
            line(canvas, trackLeft, trackY, trackRight, trackY, muted, dp(2f))
            line(canvas, trackLeft, trackY, thumbX, trackY, palette[0], dp(3f))
            dot(canvas, thumbX, trackY, dp(6f), palette[0])
        }
    }

    private fun updateArtPreview(x: Float) {
        val bounds = artSliders[activeArtSlider]
        val inset = dp(14f)
        if (!bounds.isEmpty) {
            artPreviewValue = ((x - bounds.left - inset) / (bounds.width() - 2 * inset) * 100)
                .roundToInt().coerceIn(0, 100)
        }
    }
    private fun ringCenter(index: Int) = if (index == 0) .35f else .65f

    private fun drawRings(c: Canvas, game: Rings) {
        val radius = board.width() * .30f
        val movingRing = if (rollingRing >= 0) rollingRing else ring
        for (index in 0..1) {
            val selected = movingRing == index
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(if (selected) 3f else 1.2f)
            p.color = if (selected) palette[0] else muted
            c.drawCircle(bx(ringCenter(index)), by(.5f), radius, p)
        }
        val beadRadius = min(dp(11f), radius * sin(PI / game.size).toFloat() * .76f)
        fun bead(position: Int, x: Float, y: Float) {
            val tile = game.tile(position)
            dot(c, bx(x), by(y), beadRadius, palette[tile * 6 / game.x.size])
            text(c, "${tile + 1}", bx(x), by(y), beadRadius * 1.1f, Color.BLACK)
        }
        val offset = if (rollingRing >= 0) ringRollOffset else ringDragOffset
        if (movingRing < 0 || offset == 0f) {
            for (i in game.x.indices) bead(i, game.x[i], game.y[i])
        } else {
            val track = game.paths[movingRing]
            // Shared positions belong to the moving ring for this frame.
            for (i in game.x.indices) if (i !in track) bead(i, game.x[i], game.y[i])
            val center = ringCenter(movingRing)
            val angle = offset * 2 * PI / game.size
            val cosine = cos(angle).toFloat()
            val sine = sin(angle).toFloat()
            for (i in track) {
                val x = game.x[i] - center
                val y = game.y[i] - .5f
                bead(i, center + x * cosine - y * sine, .5f + x * sine + y * cosine)
            }
        }
        text(c,"目标：左环从右端起顺时针，随后右环非共享节点",board.centerX(),by(.94f),min(dp(10f),board.width()/28),muted)
    }

    private fun updateRingDrag(game: Rings, x: Float, y: Float) {
        val centerX = bx(ringCenter(ring))
        val centerY = by(.5f)
        val fromX = downX - centerX
        val fromY = downY - centerY
        val toX = x - centerX
        val toY = y - centerY
        val angle = atan2(fromX * toY - fromY * toX, fromX * toX + fromY * toY)
        ringDragOffset = (angle * game.size / (2 * PI)).toFloat().coerceIn(-1f, 1f)
        invalidate()
    }

    private fun cancelRingRoll() {
        ringAnimator?.cancel()
        ringAnimator = null
        rollingRing = -1
        ringRollOffset = 0f
    }

    private fun settleRing(offset: Float) {
        if (abs(offset) < .001f || !canRun()) return
        cancelRingRoll()
        rollingRing = ring
        ringRollOffset = offset
        val animator = ValueAnimator.ofFloat(offset, 0f).apply {
            duration = 160L
            addUpdateListener {
                ringRollOffset = it.animatedValue as Float
                invalidate()
            }
            doOnEnd {
                ringAnimator = null
                rollingRing = -1
                ringRollOffset = 0f
                invalidate()
            }
        }
        ringAnimator = animator
        animator.start()
    }
    private fun drawGraph(c: Canvas, game: Untangle) {
        fun x(i: Int) = bx(if (i == drag) graphX else game.x(i))
        fun y(i: Int) = by(if (i == drag) graphY else game.y(i))
        for ((i, edge) in game.edges.withIndex()) {
            line(c, x(edge.first), y(edge.first), x(edge.second), y(edge.second),
                if (game.edgeBad(i)) palette[3] else palette[1], dp(1.8f))
        }
        for (i in 0 until game.size) dot(c, x(i), y(i), dp(if (i == drag) 10f else 7f), palette[0])
    }
    private fun drawGrid(c:Canvas,g:Game){val n=g.size;val s=board.width()/n;val connected=(g as? Net)?.connected();for(r in 0 until n)for(k in 0 until n){val x=board.left+k*s;val y=board.top+r*s;val pad=min(dp(2f),s*.08f);val i=r*n+k;val col=when(g){is Lights->if(g.lit(r,k))palette[2]else panel;is Life->if(g.alive(r,k))palette[1]else panel;is Loop->palette[(g.tile(r,k)/n)%6];is Twiddle->palette[(g.tile(r,k)/n)%6];else->panel};rect(c,x+pad,y+pad,s-2*pad,s-2*pad,col,min(dp(5f),s*.12f));when(g){is Loop->text(c,"${g.tile(r,k)+1}",x+s/2,y+s/2,s*.31f,Color.BLACK);is Twiddle->text(c,"${g.tile(r,k)+1}",x+s/2,y+s/2,s*.31f,Color.BLACK);is Net->{val cx=x+s/2;val cy=y+s/2;val wire=if(connected!![i])palette[1]else muted;val m=g.mask(i);if(m and 1!=0)line(c,cx,cy,cx,y,wire,s*.08f);if(m and 2!=0)line(c,cx,cy,x+s,cy,wire,s*.08f);if(m and 4!=0)line(c,cx,cy,cx,y+s,wire,s*.08f);if(m and 8!=0)line(c,cx,cy,x,cy,wire,s*.08f);dot(c,cx,cy,s*.10f,if(i==g.source)palette[2]else wire)}}};if(g is Twiddle)for(r in 1 until n)for(k in 1 until n)dot(c,board.left+k*s,board.top+r*s,min(dp(7f),s*.12f),foreground)}
    private fun drawArt(canvas: Canvas, game: Art) {
        val cx = board.centerX()
        val cy = board.centerY()
        val radius = board.width() * .45f
        val first = artValue(game, 0)
        val second = artValue(game, 1)
        if (game.size == 3) {
            val count = 100 + first * 8
            val angle = 2.399963 + (second - 50) * .001
            for (i in 0 until count) {
                val distance = radius * sqrt(i.toDouble() / count)
                dot(canvas, cx + (distance * cos(i * angle)).toFloat(),
                    cy + (distance * sin(i * angle)).toFloat(), dp(1.5f), palette[i % 6])
            }
            return
        }
        path.reset()
        if (game.size == 4) {
            val n = 1 shl (2 + first / 25)
            for (i in 0 until n * n) {
                var t = i
                var x = 0
                var y = 0
                var s = 1
                while (s < n) {
                    val rx = 1 and (t / 2)
                    val ry = 1 and (t xor rx)
                    if (ry == 0) {
                        if (rx == 1) {
                            x = s - 1 - x
                            y = s - 1 - y
                        }
                        val previousX = x
                        x = y
                        y = previousX
                    }
                    x += s * rx
                    y += s * ry
                    t /= 4
                    s *= 2
                }
                val px = cx - radius + 2 * radius * x / (n - 1)
                val py = cy - radius + 2 * radius * y / (n - 1)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
        } else {
            val firstFrequency = 2 + first / 14
            val secondFrequency = 2 + second / 15
            val phase = second * PI / 100
            for (i in 0..1600) {
                val t = i * 2 * PI / 1600
                val (x, y) = when (game.size) {
                    0 -> {
                        val scale = cos(firstFrequency * t)
                        scale * cos(t) to scale * sin(t)
                    }
                    1 -> (.70 * cos(t) + .26 * cos(firstFrequency * t)) to
                        (.70 * sin(t) - .26 * sin(firstFrequency * t))
                    else -> sin(firstFrequency * t + phase) to sin(secondFrequency * t)
                }
                val px = cx + radius * x.toFloat()
                val py = cy + radius * y.toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = dp(1f)
        p.color = palette[4]
        canvas.drawPath(path, p)
        p.style = Paint.Style.FILL
    }
    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val game = current
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = event.getPointerId(0)
                downX = event.x
                downY = event.y
                pressedAction = hit.firstOrNull { it.first.contains(downX, downY) }?.second
                if (game is Art) {
                    activeArtSlider = artSliders.indexOfFirst { it.contains(downX, downY) }
                    if (activeArtSlider >= 0) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        updateArtPreview(downX)
                        invalidate()
                        return true
                    }
                }
                armed = pressedAction == null && game != null && board.contains(downX, downY)
                if (pressedAction == null && !armed) {
                    pointer = -1
                    return false
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                if (armed) when (game) {
                    is Rings -> {
                        val x = (downX - board.left) / board.width()
                        val y = (downY - board.top) / board.height()
                        ring = (0..1).firstOrNull {
                            val dx = x - if (it == 0) .35f else .65f
                            (if (it == 0) dx <= 0 else dx >= 0) && abs(hypot(dx, y - .5f) - .30f) < .085f
                        } ?: -1
                        if (ring >= 0) cancelRingRoll()
                    }
                    is Untangle -> {
                        val node = (0 until game.size).minByOrNull { hypot(downX - bx(game.x(it)), downY - by(game.y(it))) }
                        if (node != null && hypot(downX - bx(game.x(node)), downY - by(game.y(node))) < dp(24f)) {
                            drag = node
                            graphX = game.x(node)
                            graphY = game.y(node)
                        }
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(pointer)
                if (index >= 0 && activeArtSlider >= 0) {
                    updateArtPreview(event.getX(index))
                    invalidate()
                } else if (index >= 0 && armed && game is Rings && ring >= 0 && !board.isEmpty) {
                    updateRingDrag(game, event.getX(index), event.getY(index))
                } else if (index >= 0 && armed && game is Untangle && drag >= 0 && !board.isEmpty) {
                    graphX = ((event.getX(index) - board.left) / board.width()).coerceIn(.035f, .965f)
                    graphY = ((event.getY(index) - board.top) / board.height()).coerceIn(.035f, .965f)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (pointer < 0) return true
                val dx = event.x - downX
                val dy = event.y - downY
                val distance = hypot(dx, dy)
                val action = pressedAction
                if (game is Art && activeArtSlider >= 0) {
                    updateArtPreview(event.x)
                    val previousMoves = game.moves
                    game.adjust(artValue(game, 0), artValue(game, 1))
                    if (game.moves != previousMoves) finishMove()
                } else if (action != null && distance < dp(20f)) {
                    performClick()
                    InputFeedbacks.tryVibrate()
                    action()
                } else if (armed && game != null && !board.isEmpty) {
                    applyBoardGesture(game, event, dx, dy, distance)
                }
                clearGesture()
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                if (game is Rings && ring >= 0) settleRing(ringDragOffset)
                clearGesture()
                invalidate()
            }
        }
        return true
    }

    private fun applyBoardGesture(game: Game, event: MotionEvent, dx: Float, dy: Float, distance: Float) {
        val previousMoves = game.moves
        val n = max(1, game.size)
        val x = (downX - board.left) / board.width() * n
        val y = (downY - board.top) / board.height() * n
        val row = y.toInt().coerceIn(0, n - 1)
        val column = x.toInt().coerceIn(0, n - 1)
        when (game) {
            is Rings -> if (ring >= 0) {
                val cx = bx(ringCenter(ring))
                val cross = (downX - cx) * dy - (downY - by(.5f)) * dx
                val step = if (distance > dp(8f) && abs(cross) > board.width() * dp(2f)) {
                    if (cross > 0) 1 else -1
                } else 0
                if (step != 0) game.turn(ring, step)
                // The tiles now occupy their saved positions; offset them back to the dragged positions.
                settleRing(ringDragOffset - step)
            }
            is Loop -> if (distance > dp(10f)) {
                val horizontal = abs(dx) >= abs(dy)
                game.turn(horizontal, if (horizontal) row else column, if ((if (horizontal) dx else dy) > 0) 1 else -1)
            }
            is Lights -> if (distance < dp(16f)) game.tap(row, column)
            is Net -> if (distance < dp(16f)) game.turn(row * n + column)
            is Twiddle -> if (distance < dp(16f)) {
                game.turn(y.roundToInt().coerceIn(1, n - 1) - 1, x.roundToInt().coerceIn(1, n - 1) - 1,
                    event.eventTime - event.downTime < 450)
            }
            is Art -> game.adjust(((event.x - board.left) / board.width() * 100).toInt(),
                ((event.y - board.top) / board.height() * 100).toInt())
            is Life -> if (distance < dp(16f)) {
                stop()
                game.toggle(row, column)
            }
            is Untangle -> if (drag >= 0 && distance > dp(1f)) {
                game.beginDrag()
                game.drag(drag, (event.x - board.left) / board.width(), (event.y - board.top) / board.height())
            }
        }
        if (game.moves != previousMoves) {
            performClick()
            InputFeedbacks.tryVibrate()
            finishMove()
        }
    }
}
