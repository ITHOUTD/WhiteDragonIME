package com.whale.ime.compose.tools

import kotlin.random.Random

internal enum class SudokuLevel(val label: String, val clues: Int) {
    EASY("简单", 42), NORMAL("普通", 34), HARD("困难", 27),
}

internal data class Sudoku(
    val level: SudokuLevel,
    val clues: String,
    val entries: String = clues,
    val notes: List<Int> = List(81) { 0 },
) {
    val finished: Boolean get() = '0' !in entries && entries.indices.none(::conflict)

    fun related(first: Int, second: Int): Boolean =
        first / 9 == second / 9 || first % 9 == second % 9 || first / 27 == second / 27 && first % 9 / 3 == second % 9 / 3

    fun conflict(index: Int): Boolean {
        val digit = entries[index]
        return digit != '0' && entries.indices.any { it != index && entries[it] == digit && related(it, index) }
    }

    fun change(index: Int, digit: Int, pencil: Boolean): Sudoku {
        if (index !in entries.indices || clues[index] != '0' || finished) return this
        if (pencil && digit != 0 && entries[index] != '0') return this
        val changed = notes.toMutableList()
        if (pencil && digit != 0) {
            changed[index] = changed[index] xor (1 shl digit)
            return copy(notes = changed)
        }
        changed[index] = 0
        if (digit != 0) {
            for (cell in entries.indices) if (related(index, cell)) changed[cell] = changed[cell] and (1 shl digit).inv()
        }
        return copy(entries = entries.replaceRange(index, index + 1, digit.toString()), notes = changed)
    }

    companion object {
        fun generate(level: SudokuLevel, random: Random = Random.Default): Sudoku {
            var best: IntArray? = null
            repeat(6) {
                fun ordered() = (0..2).shuffled(random).flatMap { band ->
                    (0..2).shuffled(random).map { band * 3 + it }
                }
                val rows = ordered()
                val cols = ordered()
                val digits = (1..9).shuffled(random)
                val board = IntArray(81) { i ->
                    val r = rows[i / 9]
                    digits[(r * 3 + r / 3 + cols[i % 9]) % 9]
                }
                var remaining = 81
                for (cell in board.indices.shuffled(random)) {
                    val old = board[cell]
                    board[cell] = 0
                    if (solutions(board) != 1) board[cell] = old
                    else if (--remaining == level.clues) break
                }
                if (remaining == level.clues) return Sudoku(level, board.joinToString(""))
                if (best == null || remaining < best!!.count { it != 0 }) best = board
            }
            return Sudoku(level, checkNotNull(best).joinToString(""))
        }

        /** Counts at most two solutions using bit masks and the cell with fewest choices. */
        private fun solutions(board: IntArray): Int {
            val row = IntArray(9)
            val col = IntArray(9)
            val box = IntArray(9)
            fun boxAt(i: Int) = i / 27 * 3 + i % 9 / 3
            for (i in board.indices) {
                if (board[i] == 0) continue
                val bit = 1 shl board[i]
                row[i / 9] = row[i / 9] or bit
                col[i % 9] = col[i % 9] or bit
                box[boxAt(i)] = box[boxAt(i)] or bit
            }
            fun visit(): Int {
                var cell = -1
                var choices = 0
                var minimum = 10
                for (i in board.indices) {
                    if (board[i] != 0) continue
                    val mask = 0x3fe and (row[i / 9] or col[i % 9] or box[boxAt(i)]).inv()
                    val count = mask.countOneBits()
                    if (count == 0) return 0
                    if (count < minimum) {
                        cell = i
                        choices = mask
                        minimum = count
                        if (count == 1) break
                    }
                }
                if (cell < 0) return 1
                var totals = 0
                val r = cell / 9
                val c = cell % 9
                val b = boxAt(cell)
                while (choices != 0 && totals < 2) {
                    val bit = choices and -choices
                    choices -= bit
                    board[cell] = bit.countTrailingZeroBits()
                    row[r] = row[r] or bit
                    col[c] = col[c] or bit
                    box[b] = box[b] or bit
                    totals += visit()
                    row[r] = row[r] xor bit
                    col[c] = col[c] xor bit
                    box[b] = box[b] xor bit
                    board[cell] = 0
                }
                return totals
            }
            return visit()
        }
    }
}
