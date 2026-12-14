package home.tv.tv7.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor

/**
 * One ExoPlayer for every channel. HLS through Media3's HLS source; multicast as a progressive MPEG-TS stream read
 * by [MulticastDataSource]. Failures and stalls reload on the same transport with [Recovery]'s backoff.
 */
@OptIn(UnstableApi::class)
class TvPlayer(context: Context, private val listener: Listener) {
    interface Listener {
        fun onStatus(status: PlaybackStatus)
        fun onTracksChanged(tracks: Tracks)
        fun onVideoFormatChanged(format: Format?)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val clock: () -> Long = SystemClock::elapsedRealtime
    private val monitor = MulticastMonitor(clock)
    private val recovery = Recovery()
    private var avoidedAudioDescription = false
    private var readyOnce = false

    var stream: Stream? = null
        private set

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setTrackSelector(DefaultTrackSelector(context))
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_BUFFER_MS, RESTART_BUFFER_MS)
                .build(),
        )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .build()

    private val hlsSources = HlsMediaSource.Factory(
        DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(HTTP_TIMEOUT_MS)
            .setReadTimeoutMs(HTTP_TIMEOUT_MS),
    )

    private val multicastSources = ProgressiveMediaSource.Factory(
        MulticastDataSource.Factory(monitor, WifiMulticastLock(context), clock),
        DefaultExtractorsFactory()
            .setTsExtractorMode(TsExtractor.MODE_SINGLE_PMT)
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES),
    )

    private val retry = Runnable { load() }
    private val stallCheck = Runnable { if (exoPlayer.playbackState == Player.STATE_BUFFERING) fail(Failure.STALLED) }
    private val steadyCheck = Runnable { if (exoPlayer.isPlaying) recovery.reset() }
    private val dataCheck = object : Runnable {
        override fun run() {
            val current = stream ?: return
            if (current.transport != Transport.MULTICAST || exoPlayer.playbackState != Player.STATE_BUFFERING) return
            val silent = monitor.silentForMs()
            if (silent >= Recovery.NO_DATA_HINT_MS) listener.onStatus(PlaybackStatus.WaitingForData(current, silent))
            handler.postDelayed(this, DATA_CHECK_MS)
        }
    }

    private val events = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val current = stream ?: return
            when (playbackState) {
                Player.STATE_READY -> {
                    handler.removeCallbacks(stallCheck)
                    handler.removeCallbacks(dataCheck)
                    readyOnce = true
                    listener.onStatus(PlaybackStatus.Playing(current))
                    handler.removeCallbacks(steadyCheck)
                    handler.postDelayed(steadyCheck, Recovery.STEADY_PLAY_MS)
                }
                Player.STATE_BUFFERING -> {
                    handler.removeCallbacks(steadyCheck)
                    watchStall(current)
                }
                Player.STATE_ENDED -> fail(Failure.ENDED)
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val current = stream ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                exoPlayer.seekToDefaultPosition()
                exoPlayer.prepare()
                return
            }
            fail(Failure.of(error.errorCode, current.transport))
        }

        override fun onTracksChanged(tracks: Tracks) {
            avoidAudioDescription(tracks)
            listener.onTracksChanged(tracks)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            listener.onVideoFormatChanged(exoPlayer.videoFormat)
        }
    }

    init {
        exoPlayer.addListener(events)
    }

    /** Starts [stream] on the default tracks, with subtitles only when [subtitles] is on. */
    fun play(stream: Stream, subtitles: Boolean) {
        this.stream = stream
        recovery.reset()
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitles)
            .build()
        load()
    }

    fun stop() {
        stream = null
        cancelTimers()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
    }

    fun release() {
        stop()
        exoPlayer.removeListener(events)
        exoPlayer.release()
    }

    fun selectTrack(group: Tracks.Group, trackIndex: Int) {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(group.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
    }

    fun disableSubtitles() {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    private fun load() {
        val current = stream ?: return
        cancelTimers()
        avoidedAudioDescription = false
        readyOnce = false
        exoPlayer.stop()
        exoPlayer.setMediaSource(sourceFor(current))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        listener.onStatus(PlaybackStatus.Loading(current))
        watchStall(current)
        if (current.transport == Transport.MULTICAST) handler.postDelayed(dataCheck, DATA_CHECK_MS)
    }

    private fun sourceFor(stream: Stream): MediaSource = when (stream.transport) {
        Transport.HLS -> hlsSources.createMediaSource(
            MediaItem.Builder()
                .setUri(stream.uri)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(HLS_LIVE_OFFSET_MS).build())
                .build(),
        )
        Transport.MULTICAST -> multicastSources.createMediaSource(MediaItem.fromUri(stream.uri))
    }

    private fun watchStall(current: Stream) {
        handler.removeCallbacks(stallCheck)
        val firstStartOnMulticast = !readyOnce && current.transport == Transport.MULTICAST
        handler.postDelayed(stallCheck, if (firstStartOnMulticast) Recovery.MULTICAST_FIRST_START_MS else Recovery.STALL_MS)
    }

    private fun fail(failure: Failure) {
        val current = stream ?: return
        cancelTimers()
        exoPlayer.stop()
        val delay = recovery.nextDelayMs()
        listener.onStatus(PlaybackStatus.Retrying(current, failure, recovery.failures, delay))
        handler.postDelayed(retry, delay)
    }

    private fun cancelTimers() {
        handler.removeCallbacks(retry)
        handler.removeCallbacks(stallCheck)
        handler.removeCallbacks(steadyCheck)
        handler.removeCallbacks(dataCheck)
    }

    /** A channel whose first audio track is an audio description starts on the first other track instead. */
    private fun avoidAudioDescription(tracks: Tracks) {
        if (avoidedAudioDescription) return
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isEmpty()) return
        avoidedAudioDescription = true
        val selected = audio.firstOrNull { it.isSelected } ?: return
        val selectedIndex = (0 until selected.length).firstOrNull(selected::isTrackSelected) ?: return
        if (!TrackLabels.isAudioDescription(selected.getTrackFormat(selectedIndex).language)) return
        for (group in audio) {
            val index = (0 until group.length).firstOrNull { index ->
                group.isTrackSupported(index) && !TrackLabels.isAudioDescription(group.getTrackFormat(index).language)
            } ?: continue
            selectTrack(group, index)
            return
        }
    }

    companion object {
        const val USER_AGENT = "TV7-AndroidTV/0.1"
        private const val HTTP_TIMEOUT_MS = 15_000
        private const val MIN_BUFFER_MS = 15_000
        private const val MAX_BUFFER_MS = 30_000
        /** Zapping speed: playback starts once 1 s is buffered (Media3's default waits 2.5 s). */
        private const val START_BUFFER_MS = 1_000
        private const val RESTART_BUFFER_MS = 2_000
        /** About two of Init7's 6 s segments behind live: one segment froze players, as Init7 publishes unevenly. */
        private const val HLS_LIVE_OFFSET_MS = 12_000L
        private const val DATA_CHECK_MS = 1_000L
    }
}
