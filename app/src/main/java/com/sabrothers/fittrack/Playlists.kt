package com.sabrothers.fittrack

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import com.sabrothers.fittrack.ui.Brand
import java.io.File
import java.time.LocalTime

/** [uri] is set for the user's own songs (My Music), [cover] for those with album art on the phone. [youtubeId] is the official video. */
data class Track(val title: String, val artist: String, val youtubeId: String? = null, val uri: String? = null, val cover: String? = null) {
    val id: String get() = uri ?: "$title|$artist"
    val query: String get() = "$title $artist"
}

/**
 * One of the user's own songs: either a copy added to FitTrack ([file] is set, and [artwork] if it has any),
 * or a song found on the phone, which FitTrack only reads ([cover] is its album art).
 */
class LocalSong(
    val uri: String, val title: String, val artist: String, val durationSec: Double,
    val file: File? = null, val artwork: Bitmap? = null, val cover: String? = null,
) {
    val track get() = Track(title, artist, uri = uri, cover = cover)
}

data class Playlist(
    val id: String, val name: String, val subtitle: String, val tempo: String,
    val colors: List<Color>, val searchQuery: String, val tracks: List<Track>,
)

enum class MusicSource(val label: String, val detail: String) {
    YOUTUBE("YouTube", "Full songs, free. Keeps your screen on while playing, since YouTube can't play with it locked."),
    PREVIEWS("Previews", "30-second previews from Apple's public catalogue. They play with the screen locked."),
}

/** Built-in workout mixes. The videos are the same ones the iPhone app uses (checked with its scripts/check-youtube.py). */
object Playlists {
    val warmUp = Playlist("warmup", "Warm-Up", "Feel-good tracks to get moving", "Easy pace", Brand.gold, "warm up workout", listOf(
        Track("Levitating", "Dua Lipa", youtubeId = "TUVcZfQe-Kw"),
        Track("Uptown Funk", "Mark Ronson ft. Bruno Mars", youtubeId = "OPf0YbXqDm0"),
        Track("Can't Stop the Feeling!", "Justin Timberlake", youtubeId = "ru0K8uYEZWw"),
        Track("Good as Hell", "Lizzo", youtubeId = "SmbmeOgWsqE"),
        Track("Dynamite", "BTS", youtubeId = "gdZLi9oWNZg"),
        Track("Happy", "Pharrell Williams", youtubeId = "ZbZSe6N_BXs"),
    ))

    val heavyLifting = Playlist("lifting", "Heavy Lifting", "Hard-hitting hip-hop for big sets", "Steady & heavy", Brand.ember, "beast mode workout", listOf(
        Track("Till I Collapse", "Eminem", youtubeId = "Obim8BYGnOE"),
        Track("Lose Yourself", "Eminem", youtubeId = "xFYQQPAOz7Y"),
        Track("X Gon' Give It to Ya", "DMX", youtubeId = "fGx6K90TmCI"),
        Track("HUMBLE.", "Kendrick Lamar", youtubeId = "tvTRZJ-4EyI"),
        Track("Remember the Name", "Fort Minor", youtubeId = "VDvr08sCPOc"),
        Track("Power", "Kanye West", youtubeId = "L53gjP-TtGE"),
        Track("Seven Nation Army", "The White Stripes", youtubeId = "0J2QdDbelmY"),
    ))

    val cardio = Playlist("cardio", "Cardio & HIIT", "Fast beats to keep your pace up", "High tempo", listOf(Color(0xFFFF3D71), Color(0xFFB04BFF)), "cardio running workout", listOf(
        Track("Blinding Lights", "The Weeknd", youtubeId = "4NRXx6U8ABQ"),
        Track("Titanium", "David Guetta ft. Sia", youtubeId = "JRfuAukYTKg"),
        Track("Don't Start Now", "Dua Lipa", youtubeId = "oygrmJFKYZY"),
        Track("Stronger", "Kanye West", youtubeId = "PsO6ZnUZI0g"),
        Track("Pump It", "The Black Eyed Peas", youtubeId = "ZaI2IlHwmgQ"),
        Track("Wake Me Up", "Avicii", youtubeId = "IcrbM1l_BoI"),
    ))

    val rock = Playlist("rock", "Rock Power", "Guitar anthems for personal records", "Driving", listOf(Color(0xFF6E6E7A), Color(0xFF282831)), "rock workout", listOf(
        Track("Eye of the Tiger", "Survivor", youtubeId = "btPJPFnesV4"),
        Track("Thunderstruck", "AC/DC", youtubeId = "v2AC41dglnM"),
        Track("Believer", "Imagine Dragons", youtubeId = "7wtfhZwyrcc"),
        Track("Enter Sandman", "Metallica", youtubeId = "CD-E-LDc384"),
        Track("The Pretender", "Foo Fighters", youtubeId = "SBjQ9tuuTJQ"),
        Track("Stronger", "Kelly Clarkson", youtubeId = "Xn676-fLq7I"),
    ))

    val coolDown = Playlist("cooldown", "Cool-Down", "Slow it down and stretch", "Calm", Brand.aqua, "cool down stretching", listOf(
        Track("Weightless", "Marconi Union", youtubeId = "UfcAVejslrU"),
        Track("Fix You", "Coldplay", youtubeId = "k4V3Mo61fJM"),
        Track("Sunset Lover", "Petit Biscuit", youtubeId = "wuCK-oiE3rM"),
        Track("Let Her Go", "Passenger", youtubeId = "RBumgq5yVrA"),
        Track("Breathe Me", "Sia", youtubeId = "ghPcYqn0p4Y"),
    ))

    val all = listOf(warmUp, heavyLifting, cardio, rock, coolDown)
    fun byId(id: String) = all.find { it.id == id }

    /** Which mix fits an activity. */
    fun forActivity(a: ActivityType) = when (a) {
        ActivityType.HIIT, ActivityType.STRENGTH -> heavyLifting
        ActivityType.RUNNING, ActivityType.CYCLING, ActivityType.SWIMMING -> cardio
        ActivityType.WALKING, ActivityType.OTHER -> warmUp
        ActivityType.HIKING -> rock
        ActivityType.YOGA -> coolDown
    }

    /** A playlist that fits what you're doing right now, and why. */
    fun recommended(active: Workout?, hour: Int = LocalTime.now().hour): Pair<Playlist, String> {
        if (active != null) {
            if (active.exercises.isEmpty()) return warmUp to "Get warmed up while you pick exercises"
            val cardioCount = active.exercises.count { it.muscle == MuscleGroup.CARDIO }
            return if (cardioCount * 2 >= active.exercises.size) cardio to "Matches your cardio session"
            else heavyLifting to "Matches your strength session"
        }
        return when (hour) {
            in 5..8 -> warmUp to "Perfect for an early session"
            in 21..23, in 0..4 -> coolDown to "Wind down after a long day"
            else -> heavyLifting to "Ready for a strong workout"
        }
    }
}
