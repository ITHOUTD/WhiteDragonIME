package com.whale.ime.compose.tools

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class PreviewVector(val x: Double, val y: Double, val z: Double) {
    operator fun minus(other: PreviewVector) = PreviewVector(x - other.x, y - other.y, z - other.z)
    fun dot(other: PreviewVector) = x * other.x + y * other.y + z * other.z
}

private class PreviewRotation(axis: Int, angle: Double) {
    private val around = axis
    private val c = cos(angle)
    private val s = sin(angle)

    fun apply(p: PreviewVector) = when (around) {
        0 -> PreviewVector(p.x, c * p.y - s * p.z, s * p.y + c * p.z)
        1 -> PreviewVector(c * p.x + s * p.z, p.y, c * p.z - s * p.x)
        else -> PreviewVector(c * p.x - s * p.y, s * p.x + c * p.y, p.z)
    }
}

internal data class CubePreviewView(val yaw: Double = -0.68, val pitch: Double = 0.48)
internal data class ProjectedCubeTile(val sticker: Int?, val points: List<CubePoint>, val light: Double)

internal class CubePreviewTile(val sticker: Int, private val face: Int, private val cell: IntArray, order: Int) {
    private val axis = face / 2
    private val sides = (0..2).filter { it != axis }
    private val position = if (face % 2 == 0) -1.0 else 1.0
    private val step = 2.0 / order
    private val quad = PreviewQuad(
        sticker, axis, position,
        position, cell[sides[0]] * step - 1, (cell[sides[0]] + 1) * step - 1,
        cell[sides[1]] * step - 1, (cell[sides[1]] + 1) * step - 1,
    )

    internal fun project(camera: PreviewCamera, ring: CubeRing?, progress: Double) =
        quad.project(camera, ring?.takeIf { cell[it.axis] == it.layer }, progress)
}

internal class PreviewCamera(view: CubePreviewView) {
    private val yaw = PreviewRotation(1, view.yaw)
    private val pitch = PreviewRotation(0, view.pitch)
    private val position = PreviewVector(0.0, 0.0, 5.0)

    private fun toCamera(p: PreviewVector) = pitch.apply(yaw.apply(p))

    internal fun render(
        sticker: Int?, quad: List<DoubleArray>, normal: DoubleArray, ring: CubeRing?, progress: Double,
    ): Pair<Double, ProjectedCubeTile>? {
        val twist = ring?.let { PreviewRotation(it.axis, -PI / 2 * progress) }
        fun transform(point: DoubleArray): PreviewVector {
            val vector = PreviewVector(point[0], point[1], point[2])
            return toCamera(twist?.apply(vector) ?: vector)
        }
        val points = quad.map(::transform)
        val direction = transform(normal)
        val center = PreviewVector(points.sumOf { it.x } / 4, points.sumOf { it.y } / 4, points.sumOf { it.z } / 4)
        if (direction.dot(position - center) < 0.00001) return null
        val projected = points.map {
            val factor = position.z / (position.z - it.z)
            CubePoint(it.x * factor, -it.y * factor)
        }
        val light = (0.80 + direction.dot(PreviewVector(-0.12, 0.22, 0.18))).coerceIn(0.55, 1.0)
        return center.z to ProjectedCubeTile(sticker, projected, light)
    }
}

private class PreviewQuad(
    private val sticker: Int?, axis: Int, sign: Double,
    position: Double, startU: Double, endU: Double, startV: Double, endV: Double,
) {
    private val sides = (0..2).filter { it != axis }
    private val normal = DoubleArray(3).also { it[axis] = sign }
    private val corners = listOf(startU to startV, endU to startV, endU to endV, startU to endV).map { (u, v) ->
        DoubleArray(3).also {
            it[axis] = position
            it[sides[0]] = u
            it[sides[1]] = v
        }
    }

    fun project(camera: PreviewCamera, ring: CubeRing?, progress: Double) =
        camera.render(sticker, corners, normal, ring, progress)
}

/** Tile positions and normals come from the same integer coordinates as the 2D turns. */
internal fun TopologyCube.projectPreview(
    view: CubePreviewView, ring: CubeRing? = null, progress: Double = 0.0,
): List<ProjectedCubeTile> {
    val camera = PreviewCamera(view)
    return buildList {
        previewTiles.mapNotNullTo(this) { it.project(camera, ring, progress) }
        if (ring != null && progress != 0.0) {
            // Expose the dark cut faces between the rotating layer and the fixed part.
            for (boundary in listOf(ring.layer, ring.layer + 1)) {
                if (boundary == 0 || boundary == order) continue
                val position = 2.0 * boundary / order - 1
                val sign = if (boundary == ring.layer) -1.0 else 1.0
                PreviewQuad(null, ring.axis, sign, position, -1.0, 1.0, -1.0, 1.0)
                    .project(camera, ring, progress)?.let(::add)
                PreviewQuad(null, ring.axis, -sign, position, -1.0, 1.0, -1.0, 1.0)
                    .project(camera, null, 0.0)?.let(::add)
            }
        }
    }.sortedBy { it.first }.map { it.second }
}
