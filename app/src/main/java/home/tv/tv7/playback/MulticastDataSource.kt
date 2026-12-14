package home.tv.tv7.playback

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.InterruptedIOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import kotlin.math.max
import kotlin.math.min

/** When the current multicast feed last delivered, for the "no data" hint. Written per datagram, read by the UI. */
class MulticastMonitor(private val now: () -> Long) {
    @Volatile private var joinedAt = 0L
    @Volatile private var lastDatagramAt = 0L

    fun joined() {
        joinedAt = now()
        lastDatagramAt = 0L
    }

    fun received() {
        lastDatagramAt = now()
    }

    fun silentForMs(): Long = now() - max(joinedAt, lastDatagramAt)
}

/** Wi-Fi drivers may drop multicast to save power unless an app holds this lock. Over Ethernet it changes nothing. */
class WifiMulticastLock(context: Context) {
    private val lock: WifiManager.MulticastLock? =
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createMulticastLock(TAG)

    fun acquire() {
        lock?.acquire()
    }

    fun release() {
        lock?.takeIf { it.isHeld }?.release()
    }

    private companion object {
        const val TAG = "tv7"
    }
}

/**
 * Media3's UdpDataSource, changed where Init7 multicast needs it:
 * - a 2 MB receive buffer: the default ~200 KB holds under 100 ms at 27 Mbit/s and drops datagrams;
 * - bound to the group address, so a socket still open for the previous channel never receives this one's datagrams;
 * - no read timeout of its own: waiting is normal while the router starts the group, so it fails only after
 *   [NO_DATA_FAIL_MS] and polls meanwhile so a cancelled load ends;
 * - the Wi-Fi multicast lock is held while open.
 */
@OptIn(UnstableApi::class)
class MulticastDataSource(
    private val monitor: MulticastMonitor,
    private val wifiLock: WifiMulticastLock,
    private val clock: () -> Long,
) : BaseDataSource(true) {
    private val datagram = ByteArray(MAX_DATAGRAM_BYTES)
    private val packet = DatagramPacket(datagram, MAX_DATAGRAM_BYTES)
    private var socket: MulticastSocket? = null
    private var group: InetAddress? = null
    private var uri: Uri? = null
    private var remaining = 0
    private var opened = false
    private var holdsWifiLock = false

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        this.uri = uri
        val host = uri.host
        if (host == null || uri.port <= 0) {
            throw DataSourceException(IOException("no group:port in $uri"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        transferInitializing(dataSpec)
        wifiLock.acquire()
        holdsWifiLock = true
        try {
            val address = InetAddress.getByName(host)
            val socket = MulticastSocket(null).apply {
                reuseAddress = true
                receiveBufferSize = RECEIVE_BUFFER_BYTES
                soTimeout = POLL_MS
                bind(InetSocketAddress(address, uri.port))
            }
            this.socket = socket
            if (address.isMulticastAddress) {
                socket.joinGroup(address)
                group = address
            }
        } catch (failure: IOException) {
            leave()
            throw DataSourceException(failure, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
        monitor.joined()
        opened = true
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0) {
            receive()
            remaining = packet.length
            bytesTransferred(remaining)
        }
        val start = packet.length - remaining
        val count = min(remaining, length)
        System.arraycopy(datagram, start, buffer, offset, count)
        remaining -= count
        return count
    }

    private fun receive() {
        val socket = socket ?: throw DataSourceException(IOException("not open"), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        val waitStart = clock()
        while (true) {
            try {
                socket.receive(packet)
                monitor.received()
                return
            } catch (poll: SocketTimeoutException) {
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("load cancelled")
                if (clock() - waitStart >= NO_DATA_FAIL_MS) {
                    throw DataSourceException(poll, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                }
            } catch (failure: IOException) {
                throw DataSourceException(failure, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
            }
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        remaining = 0
        leave()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    /** Leaves the group, closes the socket and releases the Wi-Fi lock; safe to call when partly open. */
    private fun leave() {
        socket?.let { socket ->
            group?.let { address ->
                try {
                    socket.leaveGroup(address)
                } catch (alreadyGone: IOException) {
                    // The socket closes below either way, which leaves the group too.
                }
            }
            socket.close()
        }
        socket = null
        group = null
        if (holdsWifiLock) {
            holdsWifiLock = false
            wifiLock.release()
        }
    }

    @OptIn(UnstableApi::class)
    class Factory(
        private val monitor: MulticastMonitor,
        private val wifiLock: WifiMulticastLock,
        private val clock: () -> Long,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = MulticastDataSource(monitor, wifiLock, clock)
    }

    companion object {
        const val RECEIVE_BUFFER_BYTES = 2 * 1024 * 1024
        const val NO_DATA_FAIL_MS = 20_000L
        private const val POLL_MS = 500
        private const val MAX_DATAGRAM_BYTES = 65_536
    }
}
