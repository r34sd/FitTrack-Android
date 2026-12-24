package com.sabrothers.fittrack

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** The user's own songs, stored in the app's Music folder. */
class MusicLibrary(private val context: Context) {
    val folder = File(context.getExternalFilesDir(null) ?: context.filesDir, "Music")
    private val lock = Mutex()

    var songs by mutableStateOf<List<LocalSong>>(emptyList())
        private set
    var isScanning by mutableStateOf(true)
        private set
    /** A song just received from another app's Share menu, waiting for "Play now?". */
    var sharedSong by mutableStateOf<LocalSong?>(null)
    var shareProblem by mutableStateOf<String?>(null)

    /** Re-reads the Music folder. */
    suspend fun reload() = lock.withLock {
        val known = songs.associateBy { it.file }
        songs = withContext(Dispatchers.IO) {
            folder.mkdirs()
            folder.listFiles().orEmpty().filter { isAudio(it.name) }.map { known[it] ?: read(it) }
                .sortedBy { it.title.lowercase() }
        }
        isScanning = false
    }

    private fun read(file: File): LocalSong {
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(file.path)
            fun text(key: Int) = meta.extractMetadata(key)?.takeIf { it.isNotBlank() }
            return LocalSong(
                file,
                text(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: file.nameWithoutExtension,
                text(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown artist",
                (text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000.0,
                meta.embeddedPicture?.let(::decode),
            )
        } catch (e: RuntimeException) { // thrown for files it can't read
            return LocalSong(file, file.nameWithoutExtension, "Unknown artist", 0.0, null)
        } finally {
            meta.release()
        }
    }

    /** Decodes cover art at a size that suits the player, not the original's. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inSampleSize = Integer.highestOneBit(maxOf(1, minOf(options.outWidth, options.outHeight) / 500))
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Copies picked or shared files into the library. Returns the new files. */
    suspend fun import(uris: List<Uri>): List<File> {
        val added = withContext(Dispatchers.IO) { uris.mapNotNull(::copy) }
        reload()
        return added
    }

    private fun copy(uri: Uri): File? {
        // Only other apps' shared content, never raw paths (which could point back into this app).
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val resolver = context.contentResolver
        try {
            var name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "song"
            if (!isAudio(name)) {
                val ext = resolver.getType(uri)?.let { TYPES[it] ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                name = "$name.$ext"
            }
            if (!isAudio(name)) return null
            val target = uniqueDestination(folder.apply { mkdirs() }, name)
            val part = File(folder, target.name + ".part")
            try {
                (resolver.openInputStream(uri) ?: return null).use { input -> part.outputStream().use { input.copyTo(it) } }
                return target.takeIf { part.renameTo(it) }
            } finally {
                part.delete()
            }
        } catch (e: IOException) {
            return null
        } catch (e: SecurityException) {
            return null
        }
    }

    /** Called when FitTrack is chosen in another app's Share menu. */
    suspend fun receiveShared(uris: List<Uri>) {
        val added = import(uris)
        when {
            added.isEmpty() -> shareProblem = "FitTrack couldn't add that. It accepts song files (MP3, M4A, AAC, WAV, FLAC, OGG)."
            else -> sharedSong = songs.find { it.file == added.first() }
        }
    }

    fun delete(song: LocalSong) {
        song.file.delete()
        songs = songs - song
    }

    companion object {
        /** Formats Android can play. */
        private val EXTENSIONS = setOf("mp3", "m4a", "m4b", "aac", "wav", "flac", "ogg", "oga", "opus")
        private val TYPES = mapOf("audio/mpeg" to "mp3", "audio/mp4" to "m4a", "audio/x-m4a" to "m4a", "audio/aac" to "aac",
            "audio/wav" to "wav", "audio/x-wav" to "wav", "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/ogg" to "ogg")

        fun isAudio(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS

        fun sanitize(name: String): String {
            val clean = name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[/\\\\:?%*|\"<>\\p{Cntrl}]"), "_").trim().takeLast(120)
            return if (clean.isEmpty() || clean.startsWith(".")) "song-${UUID.randomUUID().toString().take(6)}.mp3" else clean
        }

        /** A file in [folder] that doesn't overwrite an existing song. */
        fun uniqueDestination(folder: File, name: String): File {
            val clean = sanitize(name)
            val base = clean.substringBeforeLast('.')
            val ext = clean.substringAfterLast('.', "mp3")
            return generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) clean else "$base $it.$ext") }.first { !it.exists() }
        }
    }
}
