package com.whale.ime.compose.tools

import kotlin.random.Random

/**
 * 扫雷难度。
 *
 * 尺寸比 PC 经典版小：面板只能占输入法窗口的 3/4 屏，12×12 已是可点击性的上限。
 */
internal enum class MineDifficulty(val label: String, val side: Int, val mines: Int) {
    EASY("简单", 8, 10),
    NORMAL("普通", 10, 15),
    HARD("困难", 12, 25);

    companion object {
        fun of(name: String?): MineDifficulty = entries.firstOrNull { it.name == name } ?: EASY
    }
}

internal enum class MineStatus { PLAYING, WON, LOST }

/**
 * 扫雷棋盘状态（不可变）。
 *
 * 约定：
 * - [mines] 为 null 表示「首次翻开前」——地雷在第一次有效翻开时才生成，保证首格安全；
 * - 索引 = `row * side + column`，与 2048 的存档习惯一致；
 * - 已插旗的格子不会被普通翻开打开，但「数字快捷展开」误标时仍可能触雷（经典规则）。
 */
internal data class Minesweeper(
    val difficulty: MineDifficulty = MineDifficulty.EASY,
    val mines: Set<Int>? = null,
    val revealed: Set<Int> = emptySet(),
    val flags: Set<Int> = emptySet(),
    val status: MineStatus = MineStatus.PLAYING,
    val elapsedMs: Long = 0,
) {
    val side: Int get() = difficulty.side
    val total: Int get() = side * side
    val mineCount: Int get() = difficulty.mines

    /** 剩余雷数提示：经典规则下允许为负（旗插多了） */
    val remainingMines: Int get() = mineCount - flags.size

    val safeTotal: Int get() = total - mineCount

    fun rowOf(index: Int): Int = index / side

    fun colOf(index: Int): Int = index % side

    fun isMine(index: Int): Boolean = mines?.contains(index) == true

    /** 八邻域（越界自动裁掉） */
    fun adjacent(index: Int): List<Int> {
        val row = rowOf(index)
        val col = colOf(index)
        val result = ArrayList<Int>(8)
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val r = row + dr
                val c = col + dc
                if (r in 0 until side && c in 0 until side) result.add(r * side + c)
            }
        }
        return result
    }

    /** 某格周围的地雷数（未布雷时视为 0） */
    fun adjacentMines(index: Int): Int {
        val planted = mines ?: return 0
        return adjacent(index).count { planted.contains(it) }
    }

    fun withDifficulty(next: MineDifficulty): Minesweeper =
        if (next == difficulty) this else Minesweeper(difficulty = next, elapsedMs = 0)

    fun restart(): Minesweeper = Minesweeper(difficulty = difficulty)

    /** 点击翻开。已翻开的数字格走「快捷展开」，已插旗的格子不动。 */
    fun reveal(index: Int, random: Random = Random.Default): Minesweeper {
        if (status != MineStatus.PLAYING) return this
        if (index !in 0 until total) return this
        if (index in flags) return this
        val planted = mines ?: plant(index, random)
        if (index in planted) {
            return copy(mines = planted, revealed = revealed + index, status = MineStatus.LOST)
        }
        if (index in revealed) return chord(index, planted)
        val opened = flood(index, planted)
        val next = revealed + opened
        return copy(
            mines = planted,
            revealed = next,
            status = if (next.size >= safeTotal) MineStatus.WON else MineStatus.PLAYING,
        )
    }

    /** 插旗 / 取消插旗 */
    fun toggleFlag(index: Int): Minesweeper {
        if (status != MineStatus.PLAYING) return this
        if (index !in 0 until total) return this
        if (index in revealed) return this
        return if (index in flags) copy(flags = flags - index) else copy(flags = flags + index)
    }

    fun withElapsed(elapsed: Long): Minesweeper = copy(elapsedMs = elapsed.coerceAtLeast(0))

    /**
     * 数字格快捷展开：周围旗帜数等于数字时，翻开其余未插旗的邻格。
     * 旗帜标错时仍可能触雷——这是经典规则，刻意保留。
     */
    private fun chord(index: Int, planted: Set<Int>): Minesweeper {
        if (index !in revealed) return this
        val number = adjacent(index).count { planted.contains(it) }
        if (number == 0) return this
        val neighbors = adjacent(index)
        if (neighbors.count { it in flags } != number) return this
        val targets = neighbors.filter { it !in flags && it !in revealed }
        if (targets.isEmpty()) return this
        if (targets.any { planted.contains(it) }) {
            return copy(revealed = revealed + targets, status = MineStatus.LOST)
        }
        val opened = targets.flatMap { flood(it, planted) }.toSet()
        val next = revealed + opened
        return copy(
            revealed = next,
            status = if (next.size >= safeTotal) MineStatus.WON else MineStatus.PLAYING,
        )
    }

    /** 空白区域展开：BFS，避免深层递归；旗帜格视为屏障不展开 */
    private fun flood(start: Int, planted: Set<Int>): Set<Int> {
        val result = LinkedHashSet<Int>()
        val visited = HashSet<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(start)
        while (queue.isNotEmpty()) {
            val cell = queue.removeFirst()
            if (!visited.add(cell)) continue
            if (planted.contains(cell) || cell in flags) continue
            result.add(cell)
            if (adjacent(cell).count { planted.contains(it) } == 0) {
                adjacent(cell).forEach { neighbor ->
                    if (neighbor !in visited && !planted.contains(neighbor) && neighbor !in flags) {
                        queue.add(neighbor)
                    }
                }
            }
        }
        return result
    }

    /**
     * 首次翻开时才布雷：优先避开首格周围 3×3，保证开局不会一上来就要猜；
     * 棋盘太小以致安全区放不下全部地雷时，退化为只避开首格本身。
     */
    private fun plant(first: Int, random: Random): Set<Int> {
        val safe = adjacent(first).toMutableSet().apply { add(first) }
        val pool = (0 until total).filter { it !in safe }
        val candidates = if (pool.size >= mineCount) pool else (0 until total).filter { it != first }
        return candidates.shuffled(random).take(mineCount).toSet()
    }
}

/** 扫雷存档版本：结构变化时 +1，旧版本存档会被安全丢弃（只重置扫雷，不动其它数据） */
internal const val MINE_SAVE_VERSION = 1

internal fun encodeIndices(indices: Set<Int>): String = indices.sorted().joinToString(",")

internal fun decodeIndices(csv: String?, limit: Int): Set<Int>? {
    if (csv.isNullOrEmpty()) return emptySet()
    val parsed = csv.split(',').map { it.trim().toIntOrNull() ?: return null }
    if (parsed.any { it !in 0 until limit }) return null
    if (parsed.distinct().size != parsed.size) return null
    return parsed.toSet()
}

/**
 * 从偏好里恢复扫雷。任何字段损坏/版本不符/互相矛盾都退回一局全新的游戏，
 * 绝不把异常状态抛给界面，也不触碰其它存档。
 */
internal fun restoreMinesweeper(
    version: Int,
    difficulty: String?,
    minesCsv: String?,
    revealedCsv: String?,
    flagsCsv: String?,
    status: String?,
    elapsedMs: Long,
): Minesweeper {
    val diff = MineDifficulty.of(difficulty)
    if (version != MINE_SAVE_VERSION) return Minesweeper(difficulty = diff)
    return runCatching {
        val planted = if (minesCsv.isNullOrEmpty()) null else decodeIndices(minesCsv, diff.side * diff.side)
        val revealedSet = decodeIndices(revealedCsv, diff.side * diff.side)
        val flagSet = decodeIndices(flagsCsv, diff.side * diff.side)
        val mineStatus = MineStatus.entries.firstOrNull { it.name == status } ?: MineStatus.PLAYING
        if (revealedSet == null || flagSet == null) return@runCatching Minesweeper(difficulty = diff)
        // 一致性校验：雷数必须与难度吻合；旗帜不能落在已翻开格上；未布雷时不应出现翻开/旗帜
        if (planted != null && planted.size != diff.mines) return@runCatching Minesweeper(difficulty = diff)
        if (flagSet.any { it in revealedSet }) return@runCatching Minesweeper(difficulty = diff)
        if (planted == null && (revealedSet.isNotEmpty() || flagSet.isNotEmpty())) {
            return@runCatching Minesweeper(difficulty = diff)
        }
        if (mineStatus != MineStatus.LOST && revealedSet.any { planted?.contains(it) == true }) {
            return@runCatching Minesweeper(difficulty = diff)
        }
        Minesweeper(
            difficulty = diff,
            mines = planted,
            revealed = revealedSet,
            flags = flagSet,
            status = mineStatus,
            elapsedMs = elapsedMs.coerceIn(0, MAX_SAVED_ELAPSED_MS),
        )
    }.getOrElse { Minesweeper(difficulty = diff) }
}

/** 存档里允许的最大累计时间（24 小时）：更大的值基本只可能来自损坏 */
private const val MAX_SAVED_ELAPSED_MS = 24L * 60 * 60 * 1000
