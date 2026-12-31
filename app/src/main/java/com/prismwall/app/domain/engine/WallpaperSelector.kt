package com.prismwall.app.domain.engine

import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.allows
import kotlin.random.Random

object WallpaperSelector {

    fun filterForPosture(
        candidates: List<WallpaperItemEntity>,
        posture: ScreenPosture
    ): List<WallpaperItemEntity> {
        return candidates.filter { it.screenTarget.allows(posture) }
    }

    /**
     * Picks the next wallpaper from [candidates]:
     * - When [randomOrder] is true: uses a least-recently-shown / play-count weighted bag
     *   and guarantees never repeating [currentItemId] when >= 2 candidates exist.
     * - When [randomOrder] is false: selects the next item sequentially after [currentItemId],
     *   wrapping around to index 0.
     */
    fun selectNext(
        candidates: List<WallpaperItemEntity>,
        currentItemId: Long,
        randomOrder: Boolean,
        random: Random = Random.Default
    ): WallpaperItemEntity? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        return if (randomOrder) {
            val pool = candidates.filter { it.id != currentItemId }
            val minPlayCount = pool.minOf { it.playCount }
            val freshPool = pool.filter { it.playCount == minPlayCount }
            freshPool[random.nextInt(freshPool.size)]
        } else {
            val currentIdx = candidates.indexOfFirst { it.id == currentItemId }
            val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % candidates.size
            candidates[nextIdx]
        }
    }
}
