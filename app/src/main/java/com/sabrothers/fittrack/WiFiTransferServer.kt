package com.sabrothers.fittrack

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * A tiny web server for sending songs from a computer on the same Wi-Fi. It only runs while the transfer
 * screen is open, and its address contains a random code so others on the network can't upload.
 */
class WiFiTransferServer(private val context: Context, private val scope: CoroutineScope, private val onSaved: suspend () -> Unit) {
    var address by mutableStateOf<String?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    val received = mutableStateListOf<String>()

    private val token = SecureRandom().let { r -> (1..6).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("") }
    private var server: ServerSocket? = null

    fun start() {
        if (server != null) return
        problem = null
        val ip = wifiAddress()
        if (ip == null) { problem = "Connect your phone to Wi-Fi first."; return }
        scope.launch {
            try {
                val s = withContext(Dispatchers.IO) { ServerSocket(PORT) }
                server = s
                address = "http://$ip:$PORT/$token"
                accept(s)
            } catch (e: IOException) {
                problem = "Couldn't start the transfer: ${e.localizedMessage}"
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        address = null
    }

    private fun accept(s: ServerSocket) {
        val slots = Semaphore(4)
        scope.launch(Dispatchers.IO) {
            while (!s.isClosed) {
                val socket = try { s.accept() } catch (e: IOException) { break }
                launch { slots.withPermit { runCatching { socket.use { handle(it) } } } }
            }
        }
    }

    private suspend fun handle(socket: Socket) {
        socket.soTimeout = 30_000
        val input = BufferedInputStream(socket.getInputStream())
        val head = readHead(input) ?: return respond(socket, "400 Bad Request", "Bad request")
        val lines = head.split("\r\n")
        val request = lines.first().split(' ')
        if (request.size < 2) return respond(socket, "400 Bad Request", "Bad request")
        val target = Uri.parse(request[1])
        val length = lines.firstNotNullOfOrNull { l ->
            l.split(':', limit = 2).takeIf { it.size == 2 && it[0].trim().equals("content-length", true) }?.get(1)?.trim()?.toLongOrNull()
        } ?: 0
        when {
            length > MAX_UPLOAD -> respond(socket, "413 Payload Too Large", "File too large")
            request[0] == "GET" && target.path?.trimEnd('/') == "/$token" ->
                respond(socket, "200 OK", page(), "text/html; charset=utf-8")
            request[0] == "POST" && target.path == "/$token/upload" -> {
                val ok = save(input, length, target.getQueryParameter("name") ?: "song.mp3")
                respond(socket, if (ok) "200 OK" else "415 Unsupported Media Type", "{}", "application/json")
            }
            else -> respond(socket, "404 Not Found", "Not found. Use the address shown in FitTrack.")
        }
    }

    private fun readHead(input: InputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        var last = 0
        while (bytes.size() < 64 * 1024) {
            val b = input.read()
            if (b < 0) return null
            bytes.write(b)
            last = last shl 8 or b
            if (last == 0x0D0A0D0A) return bytes.toString("UTF-8").dropLast(4)
        }
        return null
    }

    private suspend fun save(input: InputStream, length: Long, name: String): Boolean {
        if (length <= 0) return false
        val good = MusicLibrary.isAudio(MusicLibrary.sanitize(name))
        val folder = app.library.folder.apply { mkdirs() }
        val part = File.createTempFile("upload", ".part", folder)
        try {
            var left = length
            part.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (left > 0) {
                    val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (n < 0) return false // connection dropped: don't keep half a song
                    if (good) out.write(buffer, 0, n)
                    left -= n
                }
            }
            if (!good) return false
            val target = MusicLibrary.uniqueDestination(folder, name)
            if (!part.renameTo(target)) return false
            withContext(Dispatchers.Main) {
                received.add(0, target.name)
                onSaved()
            }
            return true
        } finally {
            part.delete()
        }
    }

    private fun page() = context.resources.openRawResource(R.raw.transfer).use { it.readBytes().decodeToString() }.replace("TOKEN", token)

    private fun respond(socket: Socket, status: String, body: String, type: String = "text/plain; charset=utf-8") {
        val bytes = body.encodeToByteArray()
        val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        socket.getOutputStream().run { write(head.encodeToByteArray() + bytes); flush() }
    }

    private fun wifiAddress(): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") // simplest way to look past a VPN or mobile data
        return cm.allNetworks.firstNotNullOfOrNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@firstNotNullOfOrNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@firstNotNullOfOrNull null
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return@firstNotNullOfOrNull null
            cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull()?.hostAddress
        }
    }

    private companion object {
        const val PORT = 8080
        const val MAX_UPLOAD = 500L * 1024 * 1024
        const val ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
    }
}
