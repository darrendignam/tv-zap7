package home.tv.tv7.playback

import androidx.media3.common.PlaybackException
import home.tv.tv7.R
import home.tv.tv7.Strings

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
class StatusText(private val strings: Strings) {
    fun of(status: PlaybackStatus, channelHasHls: Boolean): String? = when (status) {
        is PlaybackStatus.Loading, is PlaybackStatus.Playing -> null
        is PlaybackStatus.WaitingForData -> noMulticastData(channelHasHls)
        is PlaybackStatus.Retrying -> {
            val reason = when (status.failure) {
                Failure.NO_DATA -> noMulticastData(channelHasHls)
                Failure.NETWORK -> strings.get(R.string.status_network)
                Failure.SERVER -> strings.get(R.string.status_server)
                Failure.STALLED -> strings.get(R.string.status_stalled)
                Failure.ENDED -> strings.get(R.string.status_ended)
                Failure.DECODER -> strings.get(R.string.status_decoder)
                Failure.OTHER -> strings.get(R.string.status_failed)
            }
            val hint = strings.get(R.string.status_try_multicast).takeIf { status.stream.transport == Transport.HLS && status.attempt >= 2 }
            val seconds = (status.delayMs + 999) / 1000
            strings.get(R.string.status_retrying, listOfNotNull(reason, hint).joinToString(" "), seconds, status.attempt)
        }
    }

    private fun noMulticastData(channelHasHls: Boolean): String = listOfNotNull(
        strings.get(R.string.status_no_multicast_data),
        strings.get(R.string.status_try_hls).takeIf { channelHasHls },
    ).joinToString(" ")
}
