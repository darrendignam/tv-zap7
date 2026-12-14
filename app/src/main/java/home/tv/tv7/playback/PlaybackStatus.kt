package home.tv.tv7.playback

import androidx.media3.common.PlaybackException

enum class Failure {
    NO_DATA, NETWORK, SERVER, STALLED, ENDED, DECODER, OTHER;

    companion object {
        fun of(errorCode: Int, transport: Transport): Failure = when (errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                if (transport == Transport.MULTICAST) NO_DATA else NETWORK
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> NETWORK
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> SERVER
            in DECODER_CODES -> DECODER
            else -> OTHER
        }

        private val DECODER_CODES = PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
    }
}

sealed interface PlaybackStatus {
    data class Loading(val stream: Stream) : PlaybackStatus
    data class WaitingForData(val stream: Stream, val silentMs: Long) : PlaybackStatus
    data class Playing(val stream: Stream) : PlaybackStatus
    data class Retrying(val stream: Stream, val failure: Failure, val attempt: Int, val delayMs: Long) : PlaybackStatus
}

/** Messages point to a remedy and never apply it: the transport only changes when the owner says so. */
object StatusText {
    fun of(status: PlaybackStatus, channelHasHls: Boolean): String? = when (status) {
        is PlaybackStatus.Loading, is PlaybackStatus.Playing -> null
        is PlaybackStatus.WaitingForData -> noMulticastData(channelHasHls)
        is PlaybackStatus.Retrying -> {
            val reason = when (status.failure) {
                Failure.NO_DATA -> noMulticastData(channelHasHls)
                Failure.NETWORK -> "Network problem."
                Failure.SERVER -> "Init7's stream server did not answer."
                Failure.STALLED -> "The picture stopped."
                Failure.ENDED -> "The stream ended."
                Failure.DECODER -> "The TV could not decode this stream."
                Failure.OTHER -> "The stream failed."
            }
            val hint = if (status.stream.transport == Transport.HLS && status.attempt >= 2) " Prefer multicast (▶ menu) may help." else ""
            val seconds = (status.delayMs + 999) / 1000
            "$reason$hint Retrying in $seconds s (attempt ${status.attempt})."
        }
    }

    private fun noMulticastData(channelHasHls: Boolean): String {
        val alternative = if (channelHasHls) " Or turn Prefer multicast off (▶ menu)." else ""
        return "No multicast data yet. Check that the router passes IGMP.$alternative"
    }
}
