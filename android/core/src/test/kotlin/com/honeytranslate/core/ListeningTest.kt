package com.honeytranslate.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningTest {
    private val day = 86_400_000L

    @Test
    fun musicFilterKeepsOnlyMusic() {
        assertEquals("Adele", YouTubeMusic.artistOf(YouTubeMusic.Video("Hello", "Adele - Topic", null)))
        assertEquals("Radiohead", YouTubeMusic.artistOf(YouTubeMusic.Video("Radiohead - Creep (Official Video)", "RadioheadVEVO", "10")))
        assertEquals("Taylor Swift", YouTubeMusic.artistOf(YouTubeMusic.Video("Love Story", "TaylorSwiftVEVO", "10")))
        assertEquals("Daft Punk", YouTubeMusic.artistOf(YouTubeMusic.Video("Daft Punk feat. Pharrell - Get Lucky", "Daft Punk", "10")))
        assertNull(YouTubeMusic.artistOf(YouTubeMusic.Video("How to fix a bike - part 2", "Bike Channel", "26")))
        assertNull(YouTubeMusic.artistOf(YouTubeMusic.Video("Cat compilation", "Cats", null)))
    }

    @Test
    fun youtubeImportCountsArtistsAndReplacesTheOldOne() {
        var s = Listening.withYouTube(ListeningSources(), listOf("Adele", "adele", "Muse", "<b>bad</b>"), 1L)
        assertEquals(2f, s.youtube["adele"]!!.weight)
        assertEquals(2, s.youtube.size)
        assertEquals(4, s.youtubeSongs)
        s = Listening.withYouTube(s, listOf("Muse"), 2L)
        assertEquals(setOf("muse"), s.youtube.keys)
        assertNull(Listening.withoutYouTube(s).youtubeAt)
    }

    @Test
    fun topSkipsNamedAndAvoidedArtistsAndPlaysFade() {
        val now = 1000 * day
        var l = Listening.withYouTube(ListeningSources(), listOf("Adele", "Muse", "Muse", "Coldplay"), now)
        l = Listening.withPlay(l, "Bjork", now - 600 * day) // faded away
        l = Listening.withPlay(l, "Sade", now)
        val p = TasteProfile(artists = listOf("Adele"), artistScores = mapOf("coldplay" to -3f), listening = l)
        assertEquals(listOf("Muse", "Sade"), Listening.top(p, now))
    }

    @Test
    fun hintsCarryListensToOnlyWhenEnabled() {
        val l = Listening.withYouTube(ListeningSources(), listOf("Muse"), 5L)
        val p = TasteProfile(listening = l)
        assertEquals(listOf("Muse"), TasteLearner.hints(p, now = 5L)!!.listensTo)
        assertNull(TasteLearner.hints(p.copy(enabled = false), now = 5L))
    }

    @Test
    fun profileWithoutListeningStillLoads() {
        val old = TasteProfile(era = "1990s").toJson().replace(Regex(",?\"listening\":\\{[^}]*\\}"), "")
        assertEquals("1990s", TasteProfile.fromJson(old).era)
        val p = TasteProfile(listening = Listening.withPlay(ListeningSources(nowPlaying = true), "Sade", 3L))
        assertEquals(p, TasteProfile.fromJson(p.toJson()))
    }

    @Test
    fun trackerCountsASongAfterThirtySecondsOnce() {
        val heard = mutableListOf<String>()
        val t = PlayTracker({ heard += it })
        val spotify = "com.spotify.music"
        t.update(spotify, "Adele", "Hello", 295_000, playing = true, now = 0)
        t.tick(20_000)
        t.update(spotify, "Adele", "Hello", 295_000, playing = false, now = 20_000)
        t.update(spotify, "Adele", "Hello", 295_000, playing = true, now = 100_000)
        t.tick(105_000)
        assertTrue(heard.isEmpty())
        t.tick(111_000)
        assertEquals(listOf("Adele"), heard)
        t.tick(200_000)
        // Same song again right away: not counted twice.
        t.update(spotify, "Muse", "Uprising", 300_000, playing = true, now = 300_000)
        t.update(spotify, "Adele", "Hello", 295_000, playing = true, now = 301_000)
        t.tick(400_000)
        assertEquals(listOf("Adele"), heard)
    }

    @Test
    fun trackerSkipsPodcastsUnknownAppsAndNonMusicYouTube() {
        val heard = mutableListOf<String>()
        val t = PlayTracker({ heard += it })
        t.update("com.spotify.music", "Some Podcast", "Episode 12", 3_600_000, true, 0)
        t.tick(100_000)
        t.update("com.example.app", "Someone", "Thing", 200_000, true, 100_000)
        t.tick(200_000)
        t.update(PlayTracker.YOUTUBE, "Bike Channel", "Fixing gears", 300_000, true, 200_000)
        t.tick(300_000)
        t.update(PlayTracker.YOUTUBE, "Adele - Topic", "Skyfall", 286_000, true, 300_000)
        t.stop(340_000)
        assertEquals(listOf("Adele"), heard)
    }

    @Test
    fun youtubeImportFiltersMusicAcrossLikesAndPlaylists() = runBlocking {
        val calls = mutableListOf<String>()
        val http = YouTubeLikes.Http { url, _ ->
            calls += url
            when {
                "myRating=like" in url -> 200 to """{"items":[
                    {"id":"a","snippet":{"title":"Hello","channelTitle":"Adele - Topic","categoryId":"10"}},
                    {"id":"b","snippet":{"title":"Vlog","channelTitle":"Someone","categoryId":"22"}}]}"""
                "/playlists?" in url -> 200 to """{"items":[{"id":"PL1"}]}"""
                "/playlistItems?" in url -> 200 to """{"items":[{"contentDetails":{"videoId":"a"}},{"contentDetails":{"videoId":"c"}}]}"""
                "/videos?part=snippet&id=" in url -> 200 to """{"items":[{"id":"c","snippet":{"title":"Muse - Uprising","channelTitle":"MuseVEVO","categoryId":"10"}}]}"""
                else -> 404 to ""
            }
        }
        val r = YouTubeLikes(http).importArtists("t")
        assertEquals(listOf("Adele", "Muse"), r.artists)
        assertTrue(calls.last().endsWith("id=c"))
    }

    @Test
    fun youtubeExpiredTokenIsReported() = runBlocking {
        val r = runCatching { YouTubeLikes { _, _ -> 401 to "" }.importArtists("t") }
        val e = r.exceptionOrNull() as YouTubeException
        assertTrue(e.tokenExpired)
        assertFalse(r.isSuccess)
    }
}
