package com.prismwall.app.domain.engine

import com.prismwall.app.data.local.WallpaperItemEntity
import com.prismwall.app.domain.model.MediaType
import com.prismwall.app.domain.model.NormalizedCropRect
import com.prismwall.app.domain.model.ScreenPosture
import com.prismwall.app.domain.model.ScreenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WallpaperSelectorTest {

    private fun sampleItem(
        id: Long,
        playCount: Int = 0,
        type: MediaType = MediaType.IMAGE,
        screenTarget: ScreenTarget = ScreenTarget.ALL
    ) =
        WallpaperItemEntity(
            id = id,
            albumId = 1L,
            uri = "content://media/$id",
            displayName = "item_$id",
            mediaType = type,
            mimeType = if (type == MediaType.VIDEO) "video/mp4" else "image/jpeg",
            screenTarget = screenTarget,
            playCount = playCount
        )

    @Test
    fun emptyListReturnsNull_singleItemReturnsItself() {
        assertNull(WallpaperSelector.selectNext(emptyList(), -1L, randomOrder = true))
        val single = sampleItem(42L, type = MediaType.VIDEO)
        assertEquals(42L, WallpaperSelector.selectNext(listOf(single), 42L, randomOrder = true)?.id)
    }

    @Test
    fun sequentialSelection_advancesAndWraps() {
        val items = listOf(sampleItem(1), sampleItem(2, type = MediaType.VIDEO), sampleItem(3))
        assertEquals(1L, WallpaperSelector.selectNext(items, -1L, randomOrder = false)?.id)
        assertEquals(2L, WallpaperSelector.selectNext(items, 1L, randomOrder = false)?.id)
        assertEquals(3L, WallpaperSelector.selectNext(items, 2L, randomOrder = false)?.id)
        assertEquals(1L, WallpaperSelector.selectNext(items, 3L, randomOrder = false)?.id)
    }

    @Test
    fun randomSelection_neverRepeatsCurrentAndDoesNotStarveHigherPlayCountVideos() {
        val items = listOf(
            sampleItem(1, playCount = 0, type = MediaType.IMAGE),
            sampleItem(2, playCount = 0, type = MediaType.IMAGE),
            sampleItem(3, playCount = 10, type = MediaType.VIDEO)
        )
        val rng = Random(42)
        val pickedIds = (1..30).mapNotNull {
            WallpaperSelector.selectNext(items, currentItemId = 1L, randomOrder = true, random = rng)?.id
        }.toSet()

        assertEquals(setOf(2L, 3L), pickedIds)
    }

    @Test
    fun randomSelection_avoidsRecentWindowWhenPoolIsLargeEnough() {
        val items = (1L..10L).map { id ->
            sampleItem(id, type = if (id <= 3L) MediaType.VIDEO else MediaType.IMAGE)
        }
        val recent = listOf(10L, 9L, 8L)
        val rng = Random(7)
        repeat(20) {
            val picked = WallpaperSelector.selectNext(
                candidates = items,
                currentItemId = 10L,
                randomOrder = true,
                recentItemIds = recent,
                random = rng
            )
            assertNotNull(picked)
            assertNotEquals(10L, picked!!.id)
            assertNotEquals(9L, picked.id)
        }
    }

    @Test
    fun filterForPosture_separatesCoverAndMainTargets() {
        val items = listOf(
            sampleItem(1, screenTarget = ScreenTarget.ALL),
            sampleItem(2, screenTarget = ScreenTarget.COMPACT_COVER),
            sampleItem(3, screenTarget = ScreenTarget.EXPANDED_MAIN, type = MediaType.VIDEO)
        )

        val cover = WallpaperSelector.filterForPosture(items, ScreenPosture.COMPACT_COVER).map { it.id }
        val main = WallpaperSelector.filterForPosture(items, ScreenPosture.EXPANDED_MAIN).map { it.id }

        assertEquals(listOf(1L, 2L), cover)
        assertEquals(listOf(1L, 3L), main)
    }

    @Test
    fun normalizedCropRect_roundTripAndAspectFraming() {
        // 16:9 media framed for Fold7 cover (~9:21)
        val cover = NormalizedCropRect.centeredForAspect(
            mediaAspect = 16f / 9f,
            targetAspect = 1080f / 2520f,
            zoom = 1.5f
        )
        assertTrue(cover.left >= 0f && cover.right <= 1f)
        assertTrue(cover.top >= 0f && cover.bottom <= 1f)
        val parsed = NormalizedCropRect.parse(cover.serialize())
        assertNotNull(parsed)
        assertEquals(cover.left, parsed!!.left, 0.0001f)
        assertEquals(cover.right, parsed.right, 0.0001f)
        assertNull(NormalizedCropRect.parse("bad"))
    }
}
