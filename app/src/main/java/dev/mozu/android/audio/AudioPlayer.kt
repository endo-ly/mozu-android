package dev.mozu.android.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import dev.mozu.android.util.ignoreFailure
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 16bit モノラル PCM のストリーミング再生ユーティリティ（アプリ内テスト & 選択テキスト読み上げで共有）。
 */
object AudioPlayer {
    private val activeTrack = AtomicReference<AudioTrack?>(null)
    private val playbackSeq = AtomicLong(0L)

    fun stop() {
        playbackSeq.incrementAndGet()
        activeTrack.getAndSet(null)?.let { releaseTrack(it) }
    }

    /**
     * PCM16 音声を同期再生する。最後まで再生完了したら true、途中で停止・中断されたら false を返す。
     */
    fun playPcm16Blocking(pcm: ShortArray, sampleRate: Int): Boolean {
        if (pcm.isEmpty() || sampleRate <= 0) return false
        val mySeq = playbackSeq.incrementAndGet()
        activeTrack.getAndSet(null)?.let { releaseTrack(it) }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        if (playbackSeq.get() != mySeq) {
            releaseTrack(track)
            return false
        }
        activeTrack.set(track)

        val chunkShorts = (minBuf / 2).coerceAtLeast(1024)
        var completed = false
        try {
            track.play()
            var offset = 0
            while (offset < pcm.size &&
                playbackSeq.get() == mySeq &&
                !Thread.currentThread().isInterrupted
            ) {
                val len = minOf(chunkShorts, pcm.size - offset)
                val written = track.write(pcm, offset, len, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }

            if (offset >= pcm.size && playbackSeq.get() == mySeq) {
                val deadline = System.currentTimeMillis() + (pcm.size * 1000L / sampleRate) + 300L
                while (
                    playbackSeq.get() == mySeq &&
                    !Thread.currentThread().isInterrupted &&
                    System.currentTimeMillis() < deadline
                ) {
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) break
                    if (track.playbackHeadPosition >= pcm.size) {
                        completed = true
                        break
                    }
                    try {
                        Thread.sleep(25)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
                if (playbackSeq.get() == mySeq && !Thread.currentThread().isInterrupted) {
                    completed = true
                }
            }
        } finally {
            if (activeTrack.compareAndSet(track, null)) {
                releaseTrack(track)
            }
        }
        return completed
    }

    private fun releaseTrack(track: AudioTrack) {
        ignoreFailure { track.pause() }
        ignoreFailure { track.flush() }
        ignoreFailure { track.stop() }
        ignoreFailure { track.release() }
    }
}
