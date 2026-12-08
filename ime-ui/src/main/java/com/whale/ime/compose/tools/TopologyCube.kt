package com.whale.ime.compose.tools

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal data class CubePoint(val x: Double, val y: Double) {
    operator fun minus(other: CubePoint) = CubePoint(x - other.x, y - other.y)
    fun distance(other: CubePoint) = hypot(x - other.x, y - other.y)
    val angle get() = atan2(y, x)
}

internal data class CubeRing(val axis: Int, val layer: Int)
internal data class CubeTurn(val ring: CubeRing, val clockwise: Boolean)

/** One integer cube and one three-circle-family projection for every supported order. */
internal class TopologyCube(val order: Int) {
    init { require(order in 2..6) }

    private data class Sticker(val face: Int, val x: Int, val y: Int, val z: Int) {
        fun coordinates() = intArrayOf(x, y, z)
        fun coordinate(axis: Int) = when (axis) {
            0 -> x
            1 -> y
            else -> z
        }
    }

    private val edge = order - 1
    private val stickers = buildList {
        repeat(6) { face ->
            val axis = face / 2
            val perpendicular = (0..2).filter { it != axis }
            for (row in 0 until order) for (column in 0 until order) {
                val coordinates = IntArray(3)
                coordinates[axis] = face % 2 * edge
                coordinates[perpendicular[0]] = column
                coordinates[perpendicular[1]] = row
                add(Sticker(face, coordinates[0], coordinates[1], coordinates[2]))
            }
        }
    }
    private val index = stickers.withIndex().associate { (i, sticker) -> sticker to i }
    private val spacing = when (order) {
        2 -> 0.26
        3 -> 0.19
        4 -> 0.155
        5 -> 0.135
        else -> 0.122
    }
    private val inner = BASE_RADIUS - edge * spacing / 2
    private val outer = BASE_RADIUS + edge * spacing / 2
    val solved: String = stickers.joinToString("") { it.face.toString() }
    val rings = List(3 * order) { CubeRing(it / order, it % order) }
    val outwardAngles = listOf(-PI / 2, 5 * PI / 6, PI / 6)
    val centers = outwardAngles.map { CubePoint(cos(it) / sqrt(3.0), sin(it) / sqrt(3.0)) }
    val points = stickers.map(::project)
    val previewTiles by lazy {
        stickers.mapIndexed { i, sticker -> CubePreviewTile(i, sticker.face, sticker.coordinates(), order) }
    }
    private val turns = rings.associateWith { ring ->
        IntArray(stickers.size) { i ->
            val sticker = stickers[i]
            if (sticker.coordinate(ring.axis) == ring.layer) index.getValue(rotateClockwise(sticker, ring.axis)) else i
        }
    }
    private val backwards = turns.mapValues { (_, destinations) ->
        IntArray(destinations.size).also { inverse -> destinations.forEachIndexed { i, j -> inverse[j] = i } }
    }
    private val belt = rings.associateWith { ring ->
        stickers.indices.filter { stickers[it].face / 2 != ring.axis && stickers[it].coordinate(ring.axis) == ring.layer }
    }

    fun radius(ring: CubeRing) = BASE_RADIUS + (ring.layer - edge / 2.0) * spacing

    fun validColors(colors: String): Boolean =
        colors.length == stickers.size && colors.all { it in '0'..'5' } &&
            colors.groupingBy { it }.eachCount().values.all { it == order * order }

    fun isSolved(colors: String): Boolean = colors.chunked(order * order).all { face ->
        face.all { it == face.first() }
    }

    fun turn(colors: String, turn: CubeTurn): String {
        val destinations = destinations(turn)
        return CharArray(colors.length).also { rotated ->
            destinations.forEachIndexed { i, to -> rotated[to] = colors[i] }
        }.concatToString()
    }

    fun shuffle(random: Random = Random.Default): String {
        var colors = solved
        do {
            var previous: CubeRing? = null
            repeat(12 + order * 5) {
                var ring: CubeRing
                do { ring = rings.random(random) } while (ring == previous)
                colors = turn(colors, CubeTurn(ring, random.nextBoolean()))
                previous = ring
            }
        } while (isSolved(colors))
        return colors
    }

    fun beltPoints(ring: CubeRing): List<Int> = belt.getValue(ring)

    fun previewPoint(index: Int, ring: CubeRing, progress: Double, scale: Double): CubePoint {
        val center = centers[ring.axis]
        val angle = (points[index] - center).angle
        val next = destinations(CubeTurn(ring, progress >= 0))[index]
        val end = (points[next] - center).angle
        val sweep = if (progress >= 0) positiveAngle(end - angle) else -positiveAngle(angle - end)
        val direction = angle + sweep * abs(progress)
        val radius = radius(ring) * scale
        return CubePoint(center.x + radius * cos(direction), center.y + radius * sin(direction))
    }

    fun hit(point: CubePoint, tolerance: Double): CubeRing? {
        val axis = centers.indices.firstOrNull {
            abs(angleDelta((point - centers[it]).angle - outwardAngles[it])) <= TOUCH_ARC &&
                centers.indices.none { other -> other != it && point.distance(centers[other]) <= outer }
        } ?: return null
        val distance = point.distance(centers[axis])
        if (distance !in (inner - tolerance)..(outer + tolerance)) return null
        return CubeRing(axis, nearestLayer(distance))
    }

    fun adjustLayer(ring: CubeRing, point: CubePoint): CubeRing {
        val distance = point.distance(centers[ring.axis])
        return if (abs(distance - radius(ring)) > spacing * 0.58) {
            ring.copy(layer = nearestLayer(distance))
        } else ring
    }

    private fun nearestLayer(distance: Double) = ((distance - inner) / spacing).roundToInt().coerceIn(0, edge)

    private fun destinations(turn: CubeTurn) = (if (turn.clockwise) turns else backwards).getValue(turn.ring)

    private fun rotateClockwise(sticker: Sticker, axis: Int): Sticker {
        val coordinates = sticker.coordinates()
        val b = (axis + 1) % 3
        val c = (axis + 2) % 3
        coordinates[b] = sticker.coordinate(c)
        coordinates[c] = edge - sticker.coordinate(b)
        val side = sticker.face % 2
        val face = when (sticker.face / 2) {
            b -> 2 * c + (1 - side)
            c -> 2 * b + side
            else -> sticker.face
        }
        return Sticker(face, coordinates[0], coordinates[1], coordinates[2])
    }

    /** Each sticker is one of the two intersections of the perpendicular layer rings. */
    private fun project(sticker: Sticker): CubePoint {
        val normal = sticker.face / 2
        val (a, b) = (0..2).filter { it != normal }
        val first = centers[a]
        val between = centers[b] - first // The equilateral centers are one unit apart.
        val r = radius(CubeRing(a, sticker.coordinate(a)))
        val s = radius(CubeRing(b, sticker.coordinate(b)))
        val along = (r * r - s * s + 1) / 2
        val sign = if ((sticker.face % 2 == 1) xor (normal == 1)) 1 else -1
        val across = sign * sqrt(r * r - along * along)
        return CubePoint(first.x + between.x * along - between.y * across, first.y + between.y * along + between.x * across)
    }

    companion object {
        const val BOARD_RADIUS = 2.13
        private const val BASE_RADIUS = 1.155
        private const val TOUCH_ARC = PI / 2
        private const val FULL_TURN = 2 * PI

        private fun positiveAngle(angle: Double) = (angle % FULL_TURN + FULL_TURN) % FULL_TURN
        fun angleDelta(angle: Double) = positiveAngle(angle + PI) - PI
    }
}
