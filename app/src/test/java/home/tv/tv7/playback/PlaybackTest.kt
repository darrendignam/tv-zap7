package home.tv.tv7.playback

import androidx.media3.common.PlaybackException
import home.tv.tv7.data.Channel
import home.tv.tv7.data.FullHdVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun channel(hls: String? = "https://hls/srf1", fullHd: FullHdVariant? = null) = Channel(
    number = 1,
    id = "233.50.230.80:5000",
    name = "SRF 1",
    logoUrl = null,
    language = "de",
    multicastUri = "udp://233.50.230.80:5000",
    hlsUri = hls,
    apiId = if (hls == null) null else "pk",
    fullHd = fullHd,
)

class StreamChoiceTest {
    private val variant = FullHdVariant("udp://233.50.230.1:5000", "https://hls/srf1-fhd")

    @Test
    fun hlsByDefaultWhereTheChannelHasIt() {
        assertEquals(Stream("233.50.230.80:5000", "https://hls/srf1", Transport.HLS, false), StreamChoice.pick(channel(), false, false))
    }

    @Test
    fun multicastOnlyChannelPlaysMulticastWhateverTheSetting() {
        val stream = StreamChoice.pick(channel(hls = null), preferMulticast = false, fullHd = true)
        assertEquals(Transport.MULTICAST, stream.transport)
        assertEquals("udp://233.50.230.80:5000", stream.uri)
    }

    @Test
    fun preferMulticastWinsOverHls() {
        assertEquals(Transport.MULTICAST, StreamChoice.pick(channel(), preferMulticast = true, fullHd = false).transport)
    }

    @Test
    fun fullHdFeedOnTheChosenTransport() {
        val hls = StreamChoice.pick(channel(fullHd = variant), preferMulticast = false, fullHd = true)
        assertEquals("https://hls/srf1-fhd", hls.uri)
        assertTrue(hls.fullHd)
        val multicast = StreamChoice.pick(channel(fullHd = variant), preferMulticast = true, fullHd = true)
        assertEquals("udp://233.50.230.1:5000", multicast.uri)
        assertTrue(multicast.fullHd)
    }

    @Test
    fun fullHdWithoutItsOwnHlsStaysOnRegularHlsRatherThanCrossingToMulticast() {
        val stream = StreamChoice.pick(channel(fullHd = variant.copy(hlsUri = null)), preferMulticast = false, fullHd = true)
        assertEquals(Transport.HLS, stream.transport)
        assertEquals("https://hls/srf1", stream.uri)
        assertFalse(stream.fullHd)
    }

    @Test
    fun fullHdOffIgnoresTheVariant() {
        assertEquals("https://hls/srf1", StreamChoice.pick(channel(fullHd = variant), false, fullHd = false).uri)
    }
}

class RecoveryTest {
    @Test
    fun backoffDoublesUpToFifteenSeconds() {
        val recovery = Recovery()
        val delays = List(7) { recovery.nextDelayMs() }
        println("delays: $delays")
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L, 15_000L), delays)
        assertEquals(7, recovery.failures)
    }

    @Test
    fun steadyPlaybackStartsTheBackoffAgain() {
        val recovery = Recovery()
        repeat(3) { recovery.nextDelayMs() }
        recovery.reset()
        assertEquals(1_000L, recovery.nextDelayMs())
    }
}

class FailureTest {
    @Test
    fun timeoutMeansNoDataOnMulticastAndNetworkOnHls() {
        assertEquals(Failure.NO_DATA, Failure.of(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, Transport.MULTICAST))
        assertEquals(Failure.NETWORK, Failure.of(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, Transport.HLS))
    }

    @Test
    fun httpStatusIsTheServerAndDecoderErrorsAreTheTv() {
        assertEquals(Failure.SERVER, Failure.of(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, Transport.HLS))
        assertEquals(Failure.DECODER, Failure.of(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, Transport.MULTICAST))
        assertEquals(Failure.DECODER, Failure.of(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, Transport.HLS))
        assertEquals(Failure.OTHER, Failure.of(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, Transport.HLS))
    }
}

class StatusTextTest {
    private val hls = Stream("id", "https://hls", Transport.HLS, false)
    private val multicast = Stream("id", "udp://233.50.230.80:5000", Transport.MULTICAST, false)

    @Test
    fun playingAndLoadingShowNoText() {
        assertNull(StatusText.of(PlaybackStatus.Playing(hls), true))
        assertNull(StatusText.of(PlaybackStatus.Loading(hls), true))
    }

    @Test
    fun noMulticastDataPointsToIgmpAndOnlyOffersHlsWhereItExists() {
        val withHls = StatusText.of(PlaybackStatus.WaitingForData(multicast, 7_000), channelHasHls = true)!!
        val multicastOnly = StatusText.of(PlaybackStatus.WaitingForData(multicast, 7_000), channelHasHls = false)!!
        println("$withHls\n$multicastOnly")
        assertTrue(withHls.contains("IGMP") && withHls.contains("Prefer multicast off"))
        assertFalse(multicastOnly.contains("Prefer multicast"))
    }

    @Test
    fun retryNamesTheDelayAndFromTheSecondHlsFailureTheRemedy() {
        val first = StatusText.of(PlaybackStatus.Retrying(hls, Failure.STALLED, 1, 1_000), true)!!
        val second = StatusText.of(PlaybackStatus.Retrying(hls, Failure.STALLED, 2, 2_000), true)!!
        println("$first\n$second")
        assertEquals("The picture stopped. Retrying in 1 s (attempt 1).", first)
        assertEquals("The picture stopped. Prefer multicast (▶ menu) may help. Retrying in 2 s (attempt 2).", second)
    }
}

class TrackLabelsTest {
    @Test
    fun languagesByNameAndSpecialCodesByMeaning() {
        assertEquals("German", TrackLabels.language("de"))
        assertEquals("German", TrackLabels.language("deu"))
        assertEquals("Audio description", TrackLabels.language("NAR"))
        assertEquals("Audio description", TrackLabels.language("qad"))
        assertEquals("Original audio", TrackLabels.language("qaa"))
        assertEquals("Multiple languages", TrackLabels.language("mul"))
        assertNull(TrackLabels.language("und"))
        assertEquals("unknown code shown as sent", "QKS", TrackLabels.language("qks"))
    }

    @Test
    fun audioLabelCombinesLanguageCodecAndLayout() {
        assertEquals("German · MPEG audio · stereo", TrackLabels.audio("de", "audio/mpeg-L2", 2))
        assertEquals("English · Dolby Digital · 5.1", TrackLabels.audio("en", "audio/ac3", 6))
        assertEquals("Unknown language · AAC", TrackLabels.audio(null, "audio/mp4a-latm", -1))
    }

    @Test
    fun audioDescriptionDetection() {
        assertTrue(TrackLabels.isAudioDescription("nar"))
        assertTrue(TrackLabels.isAudioDescription("QAD"))
        assertFalse(TrackLabels.isAudioDescription("de"))
        assertFalse(TrackLabels.isAudioDescription(null))
    }

    @Test
    fun videoBadges() {
        assertEquals("MPEG-2", TrackLabels.videoCodec("video/mpeg2"))
        assertEquals("H.264", TrackLabels.videoCodec("video/avc"))
        assertEquals("HEVC", TrackLabels.videoCodec("video/hevc"))
        assertEquals("Full HD", TrackLabels.resolution(1080))
        assertEquals("HD", TrackLabels.resolution(720))
        assertEquals("SD", TrackLabels.resolution(576))
        assertNull(TrackLabels.resolution(0))
    }

    @Test
    fun subtitleKinds() {
        assertEquals("French · DVB", TrackLabels.subtitle("fr", "application/dvbsubs", null))
        assertEquals("German · Teletext", TrackLabels.subtitle("de", "application/vnd.dvb.teletext", null))
    }

    @Test
    fun captionsWithoutALanguageAreNamedByKind() {
        assertEquals("HLS captions as Media3 1.4 exposes them", "Closed captions", TrackLabels.subtitle(null, "application/x-media3-cues", "application/cea-608"))
        assertEquals("Closed captions", TrackLabels.subtitle("und", "application/cea-608", null))
        assertEquals("Subtitles", TrackLabels.subtitle(null, "text/vtt", null))
    }
}

class MulticastMonitorTest {
    @Test
    fun silenceCountsFromTheJoinThenFromTheLastDatagram() {
        var now = 1_000L
        val monitor = MulticastMonitor { now }
        monitor.joined()
        now = 7_500L
        assertEquals(6_500L, monitor.silentForMs())
        monitor.received()
        now = 8_000L
        assertEquals(500L, monitor.silentForMs())
        monitor.joined()
        now = 9_000L
        assertEquals("a new join forgets the previous feed's datagrams", 1_000L, monitor.silentForMs())
    }
}
