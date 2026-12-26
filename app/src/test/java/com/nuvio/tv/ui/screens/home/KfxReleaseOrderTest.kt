package com.nuvio.tv.ui.screens.home

import android.content.SharedPreferences
import com.nuvio.tv.domain.model.ContinueWatchingSortMode
import com.nuvio.tv.domain.model.WatchProgress
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.Instant

class KfxReleaseOrderTest {
    private val saved = HashMap<String, Any?>()
    private val hour = 60L * 60 * 1000
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() = KfxReleaseOrder.use(fakePrefs(), { 1 })

    @After
    fun tearDown() = KfxReleaseOrder.use(null, { 0 })

    @Test
    fun `release goes first even when other titles were watched after it aired`() {
        val items = listOf(watched("bleach", now - hour), watched("kuuga", now - 2 * hour), release("drag", now - 10 * hour))
        assertEquals(listOf("drag", "bleach", "kuuga"), order(items))
    }

    @Test
    fun `after being seen it falls behind what is watched next and stays there`() {
        val release = release("drag", now - 10 * hour)
        KfxReleaseOrder.confirmSeen(listOf(release, watched("bleach", now - hour)), now)
        assertEquals(listOf("drag", "bleach"), order(listOf(watched("bleach", now - hour), release)))
        val later = listOf(watched("bleach", now + 1), release)
        assertEquals(listOf("bleach", "drag"), order(later))
        KfxReleaseOrder.confirmSeen(later, now + hour)
        assertEquals(listOf("bleach", "drag"), order(later))
    }

    @Test
    fun `newest release leads, also when it arrives after the others were seen`() {
        val old = release("old", now - 30 * hour)
        val new = release("new", now - 5 * hour)
        assertEquals(listOf("new", "old"), order(listOf(old, new)))
        KfxReleaseOrder.confirmSeen(listOf(old), now)
        KfxReleaseOrder.confirmSeen(listOf(old, new), now + hour)
        assertEquals(listOf("new", "old"), order(listOf(old, new)))
    }

    @Test
    fun `unaired and ordinary next episodes are not releases`() {
        assertNull(KfxReleaseOrder.position(release("soon", now + hour).info.copy(hasAired = false), now))
        assertNull(KfxReleaseOrder.position(release("behind", now - 300 * hour).info.copy(lastWatched = now - hour), now))
    }

    @Test
    fun `an old release does not jump on the first run`() {
        val items = listOf(watched("bleach", now - hour), release("old", now - 200 * hour))
        assertEquals(listOf("bleach", "old"), order(items))
    }

    private fun order(items: List<ContinueWatchingItem>) =
        sortContinueWatchingItems(items, ContinueWatchingSortMode.DEFAULT).map { it.contentId() }

    private fun watched(id: String, at: Long) = ContinueWatchingItem.InProgress(
        WatchProgress(
            contentId = id, contentType = "series", name = id, poster = null, backdrop = null, logo = null,
            videoId = "$id:1:1", season = 1, episode = 1, episodeTitle = null, position = 10, duration = 100, lastWatched = at
        )
    )

    private fun release(id: String, at: Long) = ContinueWatchingItem.NextUp(
        NextUpInfo(
            contentId = id, contentType = "series", name = id, poster = null, backdrop = null, logo = null,
            videoId = "$id:1:2", season = 1, episode = 2, episodeTitle = null, thumbnail = null,
            released = Instant.ofEpochMilli(at).toString(), lastWatched = now - 400 * hour, sortTimestamp = at,
            releaseTimestamp = at, isReleaseAlert = true
        )
    )

    private fun fakePrefs(): SharedPreferences {
        val editor = mockk<SharedPreferences.Editor>()
        every { editor.putLong(any(), any()) } answers { saved[firstArg()] = secondArg<Long>(); editor }
        every { editor.remove(any()) } answers { saved.remove(firstArg<String>()); editor }
        every { editor.apply() } returns Unit
        return mockk {
            every { getLong(any(), any()) } answers { saved[firstArg()] as? Long ?: secondArg() }
            every { contains(any()) } answers { firstArg<String>() in saved }
            every { all } answers { HashMap(saved) }
            every { edit() } returns editor
        }
    }
}
