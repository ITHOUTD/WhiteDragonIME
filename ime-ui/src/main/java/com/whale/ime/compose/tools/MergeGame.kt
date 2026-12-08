package com.whale.ime.compose.tools

import kotlin.random.Random

internal const val boardSize = 4
private const val cellCount = boardSize * boardSize
private const val largestTile = 1 shl 30

internal enum class Slide { LEFT, UP, RIGHT, DOWN }

internal data class MergeGame(
    val cells: List<Int>,
    val score: Long,
    val best: Long,
) {
    val reachedGoal: Boolean get() = cells.any { it >= 2048 }

    val finished: Boolean
        get() = cells.indices.none { cell ->
            val value = cells[cell]
            value == 0 || (value < largestTile && (
                cell % boardSize < boardSize - 1 && cells[cell + 1] == value ||
                    cell / boardSize < boardSize - 1 && cells[cell + boardSize] == value
                ))
        }

    fun slide(direction: Slide, random: Random = Random.Default): MergeGame {
        val moved = cells.toMutableList()
        var gained = 0L
        repeat(boardSize) { lane ->
            val positions = List(boardSize) { offset -> location(direction, lane, offset) }
            val numbers = positions.map { cells[it] }.filter { it > 0 }
            val merged = mutableListOf<Int>()
            var index = 0
            while (index < numbers.size) {
                val first = numbers[index++]
                if (first < largestTile && numbers.getOrNull(index) == first) {
                    val next = first * 2
                    merged.add(next)
                    gained += next
                    index++
                } else {
                    merged.add(first)
                }
            }
            positions.forEachIndexed { offset, cell -> moved[cell] = merged.getOrElse(offset) { 0 } }
        }
        if (moved == cells) return this
        spawn(moved, random)
        val newScore = if (gained > Long.MAX_VALUE - score) Long.MAX_VALUE else score + gained
        return MergeGame(moved, newScore, maxOf(best, newScore))
    }

    fun newRound(random: Random = Random.Default): MergeGame {
        val empty = MutableList(cellCount) { 0 }
        repeat(2) { spawn(empty, random) }
        return MergeGame(empty, 0, best)
    }

    companion object {
        fun restore(encoded: String?, score: Long, best: Long, random: Random = Random.Default): MergeGame {
            val validBest = best.coerceAtLeast(0)
            val saved = encoded?.split(',')?.map { it.toIntOrNull() ?: -1 }
            if (saved != null && saved.size == cellCount && saved.any { it > 0 } &&
                saved.all { it == 0 || (it in 2..largestTile && it and (it - 1) == 0) }
            ) {
                val validScore = score.coerceAtLeast(0)
                return MergeGame(saved, validScore, maxOf(validBest, validScore))
            }
            return MergeGame(emptyList(), 0, validBest).newRound(random)
        }

        private fun spawn(cells: MutableList<Int>, random: Random) {
            val empty = cells.indices.filter { cells[it] == 0 }
            val position = empty.randomOrNull(random) ?: return
            cells[position] = if (random.nextInt(10) == 0) 4 else 2
        }

        private fun location(direction: Slide, lane: Int, offset: Int): Int = when (direction) {
            Slide.LEFT -> lane * boardSize + offset
            Slide.RIGHT -> lane * boardSize + boardSize - 1 - offset
            Slide.UP -> offset * boardSize + lane
            Slide.DOWN -> (boardSize - 1 - offset) * boardSize + lane
        }
    }
}
