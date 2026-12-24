package com.sabrothers.fittrack

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

private val UTC: ZoneId = ZoneOffset.UTC
private const val MIN = 60_000L
private const val DAY = 86_400_000L
private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()

class FormatTest {
    @Test fun numbers() {
        assertEquals("1:05", durationString(65.0))
        assertEquals("1:01:01", durationString(3661.0))
        assertEquals("12,345", grouped(12345))
        assertEquals("62.5", compact(62.5))
        assertEquals("60", compact(60.0))
    }

    @Test fun distances() {
        assertEquals("1.50 km", distanceString(1500.0, true))
        assertEquals("1.00 mi", distanceString(1609.344, false))
        assertEquals("–", paceString(null, true))
        assertEquals("5:00", paceString(0.3, true))
        assertEquals(1112.0, metresBetween(GeoPoint(0.0, 0.0), GeoPoint(0.01, 0.0)), 5.0)
    }
}

class StatsTest {
    private val now = at("2026-12-23T12:00:00")
    private fun run(daysAgo: Int, minutes: Int = 30, metres: Double? = null) =
        Workout("Run", now - daysAgo * DAY, activity = ActivityType.RUNNING, loggedMinutes = minutes, distanceMeters = metres)

    @Test fun streakCountsBackFromTodayOrYesterday() {
        val today = LocalDate.of(2026, 12, 23)
        assertEquals(0, Stats.dayStreak(emptyList(), today, UTC))
        assertEquals(3, Stats.dayStreak(listOf(run(0), run(1), run(2), run(4)), today, UTC))
        assertEquals(2, Stats.dayStreak(listOf(run(1), run(2)), today, UTC))
        assertEquals(0, Stats.dayStreak(listOf(run(2)), today, UTC))
    }

    @Test fun bodyNumbersMatchTheFormulas() {
        val p = UserProfile(birthYear = LocalDate.now().year - 30, sex = Sex.MALE, heightCm = 180.0, restingHR = 60)
        val b = BodyStats(p, 80.0, 0)
        assertEquals(24.69, b.bmi!!, 0.01)
        assertEquals(1780.0, b.bmr!!, 0.5) // 10*80 + 6.25*180 - 5*30 + 5
        assertEquals(187, b.maxHeartRate)
        assertEquals(5, b.heartZones.size)
        assertTrue(b.heartZones.zipWithNext().all { (a, c) -> a.low < c.low })
    }

    @Test fun recordsUseOnlyTickedSets() {
        val w = Workout("Push", now, now + MIN, listOf(WorkoutExercise("Bench Press", MuscleGroup.CHEST, listOf(
            SetEntry(5, 80.0, done = true), SetEntry(5, 100.0, done = false)))))
        assertEquals(listOf(80.0), Stats.personalRecords(listOf(w)).map { it.weight })
        assertEquals(1, w.completedSets)
        assertEquals(400.0, w.volume, 0.0)
    }

    @Test fun staminaPrefersARecentTest() {
        val empty = staminaReport(emptyList(), UserProfile(), now, UTC, Locale.US)
        assertNull(empty.vo2max)
        assertEquals("Getting started", empty.readiness)
        assertEquals(8, empty.weeklyLoads.size)
        val test = run(3, 12, 2400.0).copy(staminaTestVO2 = Stats.cooperVO2(2400.0))
        val r = staminaReport(listOf(test, run(1, 25, 5000.0)), UserProfile(), now, UTC, Locale.US)
        assertTrue(r.vo2FromTest)
        assertEquals(42.4, r.vo2max!!, 0.1)
        assertTrue(r.score in 1..100)
    }

    @Test fun climbIgnoresNoise() {
        val m = ClimbMeter(3.0)
        assertEquals(0.0, listOf(100.0, 101.0, 100.0, 102.0, 100.5).sumOf { m.add(it) }, 0.0)
        assertEquals(10.0, listOf(105.0, 110.0).sumOf { m.add(it) }, 0.01)
    }

    @Test fun savedWorkoutsReadBack() {
        val w = run(1).copy(route = listOf(GeoPoint(1.0, 2.0)), altitudes = listOf(3.0))
        assertEquals(w, json.decodeFromString<Workout>(json.encodeToString(w)))
    }
}

class StepLogTest {
    @Test fun countsFromTheFirstReadingAndSurvivesRestarts() {
        var log = StepLog().add(5000, 1, at("2026-12-23T08:00:00"), UTC)
        assertEquals(0, log.steps(LocalDate.of(2026, 12, 23)))
        log = log.add(5600, 1, at("2026-12-23T09:00:00"), UTC)
        assertEquals(600, log.steps(LocalDate.of(2026, 12, 23)))
        log = log.add(50, 2, at("2026-12-23T10:00:00"), UTC) // restarted
        assertEquals(650, log.steps(LocalDate.of(2026, 12, 23)))
        assertEquals(650, log.total)
    }

    @Test fun splitsStepsAtMidnight() {
        val log = StepLog().add(0, 1, at("2026-12-22T23:00:00"), UTC).add(1000, 1, at("2026-12-23T01:00:00"), UTC)
        assertEquals(500, log.steps(LocalDate.of(2026, 12, 22)))
        assertEquals(500, log.steps(LocalDate.of(2026, 12, 23)))
    }
}

class MovementsTest {
    private fun e(kind: Movement, minute: Int, steps: Long) = MovementEvent(kind, minute * MIN, steps)

    @Test fun bridgesShortBreaks() {
        val s = Movements.segments(listOf(e(Movement.WALKING, 0, 0), e(Movement.STILL, 8, 800), e(Movement.WALKING, 10, 800), e(Movement.STILL, 20, 1900)), 60 * MIN)
        assertEquals(1, s.size)
        assertEquals(20.0, s[0].minutes, 0.0)
        assertEquals(1900, s[0].steps)
    }

    @Test fun dropsShortAndUnfinished() {
        assertTrue(Movements.segments(listOf(e(Movement.WALKING, 0, 0), e(Movement.STILL, 5, 500)), 60 * MIN).isEmpty())
        assertTrue(Movements.segments(listOf(e(Movement.WALKING, 0, 0)), 60 * MIN).isEmpty())
        // "Walking" with almost no steps isn't a walk.
        assertTrue(Movements.segments(listOf(e(Movement.WALKING, 0, 0), e(Movement.STILL, 20, 50)), 60 * MIN).isEmpty())
    }
}

class IntervalTimerTest {
    private var now = 0L
    private fun timer() = IntervalTimer(CoroutineScope(Dispatchers.Unconfined), { now }, {}).apply { configure(20, 10, 3) }

    @Test fun catchesUpAfterTheBackground() {
        val t = timer()
        t.toggle()
        now = 35_000 // 20 work + 10 rest + 5 into round 2
        t.tick()
        assertTrue(t.isWork)
        assertEquals(2, t.round)
        assertEquals(15, t.remaining)
        now = 80_000 // 3*20 + 2*10
        t.tick()
        assertTrue(t.finished)
        assertFalse(t.running)
    }

    @Test fun pauseKeepsTheTimeLeft() {
        val t = timer()
        t.toggle(); now = 5_000; t.toggle(); now = 60_000; t.toggle(); t.tick()
        assertEquals(15, t.remaining)
        assertEquals(1, t.round)
        t.reset()
    }
}

class WaterTest {
    private fun next(now: String, start: Int = 8, end: Int = 22, every: Int = 90) = WaterReminders.nextReminder(LocalDateTime.parse(now), start, end, every).toString()

    @Test fun remindersStayInsideTheDay() {
        assertEquals("2026-12-23T08:00", next("2026-12-23T06:00:00"))
        assertEquals("2026-12-23T09:30", next("2026-12-23T08:00:10"))
        assertEquals("2026-12-24T08:00", next("2026-12-23T22:30:00"))
        assertEquals("2026-12-24T08:00", next("2026-12-23T23:59:00", end = 23, every = 60))
    }
}

class TrackFinderTest {
    private val here = GeoPoint(51.5, -0.16)
    private val body = """{"elements":[
        {"type":"way","center":{"lat":51.507,"lon":-0.165},"tags":{"leisure":"park","name":"Hyde Park","name:fr":"Parc Hyde"}},
        {"type":"relation","center":{"lat":51.520,"lon":-0.165},"tags":{"leisure":"park","name":"hyde park"}},
        {"type":"node","lat":51.501,"lon":-0.16,"tags":{"highway":"path","name":"Canal Trail"}},
        {"type":"node","lat":52.9,"lon":-0.16,"tags":{"leisure":"park","name":"Far Park"}},
        {"type":"node","lat":51.502,"lon":-0.17,"tags":{"leisure":"park"}}]}"""

    @Test fun ranksAndRemovesDuplicates() {
        val places = TrackFinder.parse(body, TrackFinder.Mode.WALKING, here, "en")
        assertEquals(listOf("Canal Trail", "Hyde Park"), places.map { it.name })
        assertEquals("Park", places[1].category)
        assertEquals("Parc Hyde", TrackFinder.parse(body, TrackFinder.Mode.WALKING, here, "fr")[1].name)
        assertTrue(TrackFinder.parse("""{"elements":[]}""", TrackFinder.Mode.HIKING, here, "en").isEmpty())
    }

    @Test fun routeTimesDependOnTheMode() {
        val r = """{"routes":[{"distance":1000,"duration":720,"geometry":{"coordinates":[[-0.16,51.5],[-0.165,51.507]]}}]}"""
        assertEquals(here, TrackFinder.parseRoute(r, TrackFinder.Mode.WALKING)!!.points.first())
        assertEquals(972.0, TrackFinder.parseRoute(r, TrackFinder.Mode.HIKING)!!.seconds, 0.1)
    }
}

class MusicTest {
    private fun c(name: String, artist: String, url: String? = "https://x") = CatalogTrack(name, artist, url)

    @Test fun picksTheOriginalRecording() {
        val hit = MusicPlayer.bestMatch("Pump It", "The Black Eyed Peas", listOf(
            c("Pump It (Karaoke Version)", "Black Eyed Peas"), c("Pump It", "Workout Band"), c("Pump It", "Black Eyed Peas", null), c("Pump It", "Black Eyed Peas")))
        assertEquals("Pump It", hit?.trackName)
        assertNotNull(hit?.previewUrl)
        assertNull(MusicPlayer.bestMatch("Pump It", "The Black Eyed Peas", listOf(c("My Humps", "Black Eyed Peas"))))
    }

    @Test fun uploadNamesCantLeaveTheFolder() {
        assertEquals("passwd.mp3", MusicLibrary.sanitize("../../etc/passwd.mp3"))
        assertEquals("a.mp3", MusicLibrary.sanitize("..\\..\\a.mp3"))
        assertFalse(MusicLibrary.sanitize("..").startsWith("."))
        assertFalse(MusicLibrary.isAudio("evil.apk"))
        val dir = File.createTempFile("songs", "").apply { delete(); mkdirs() }
        File(dir, "a.mp3").writeText("x")
        assertEquals("a 2.mp3", MusicLibrary.uniqueDestination(dir, "a.mp3").name)
        dir.deleteRecursively()
    }

    @Test fun phoneSongsLeaveOutSoundsAndVoiceMessages() {
        val chat = "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio"
        assertTrue(MusicLibrary.isSong("/storage/emulated/0/Download/Wi-Fi Direct/a.mp3", 200_000))
        assertTrue(MusicLibrary.isSong("$chat/a.mp3", 200_000))
        assertTrue(MusicLibrary.isSong("/storage/emulated/0/Music/a.opus", 200_000))
        assertFalse(MusicLibrary.isSong("$chat/voice.opus", 90_000))
        assertFalse(MusicLibrary.isSong("/storage/emulated/0/Music/click.mp3", 2_000))
        assertFalse(MusicLibrary.isSong("/storage/emulated/0/VidMate/download/a.au", 0))
    }

    @Test fun sameSongIsListedOnce() {
        fun song(title: String, sec: Double, file: File? = null, artist: String = "A") = LocalSong("x", title, artist, sec, file)
        val mine = song("Beta", 200.1, File("b.mp3"))
        val all = MusicLibrary.merge(listOf(mine), listOf(song("beta", 200.2), song("alpha", 100.0), song("Alpha", 100.0), song("Alpha", 150.0), song("Beta", 200.0, artist = "B")))
        assertEquals(listOf("alpha", "Alpha", "Beta", "Beta"), all.map { it.title })
        assertTrue(mine in all)
    }

    @Test fun everyPlaylistSongHasAVideo() = Playlists.all.flatMap { it.tracks }.forEach { assertEquals(it.title, 11, it.youtubeId?.length) }
}
