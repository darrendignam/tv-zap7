package home.tv.tv7.playback

import home.tv.tv7.data.Channel

enum class Transport { HLS, MULTICAST }

data class Stream(val channelId: String, val uri: String, val transport: Transport, val fullHd: Boolean)

/**
 * The transport is the owner's choice and never changes by itself: retries stay on it. With Prefer multicast off,
 * channels that have HLS play over HLS; the 140 multicast-only channels always play over multicast.
 */
object StreamChoice {
    fun pick(channel: Channel, preferMulticast: Boolean, fullHd: Boolean): Stream {
        val variant = channel.fullHd.takeIf { fullHd }
        val hls = channel.hlsUri
        if (!preferMulticast && hls != null) {
            val fullHdHls = variant?.hlsUri
            return if (fullHdHls != null) {
                Stream(channel.id, fullHdHls, Transport.HLS, fullHd = true)
            } else {
                Stream(channel.id, hls, Transport.HLS, fullHd = false)
            }
        }
        return if (variant != null) {
            Stream(channel.id, variant.multicastUri, Transport.MULTICAST, fullHd = true)
        } else {
            Stream(channel.id, channel.multicastUri, Transport.MULTICAST, fullHd = false)
        }
    }
}
