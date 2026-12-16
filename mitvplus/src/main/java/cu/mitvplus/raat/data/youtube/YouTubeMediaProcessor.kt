package cu.mitvplus.raat.data.youtube

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object YouTubeMediaProcessor {

    class Jump3rMp3Session(
        sampleRate: Int,
        private val channels: Int,
        bitrateKbps: Int = 192
    ) : AutoCloseable {
        private val lame = Lame()
        private val ga = GainAnalysis()
        private val bs = BitStream()
        private val presets = Presets()
        private val qupvt = QuantizePVT()
        private val qu = Quantize()
        private val vbr = VBRTag()
        private val ver = Version()
        private val id3 = ID3Tag()
        private val rv = Reservoir()
        private val tak = Takehiro()
        private val mpg = MPGLib()
        private val intf = Interface()
        private val common = Common()
        private val gfp: LameGlobalFlags
        private val mp3Buffer = ByteArray(65_536)

        init {
            lame.setModules(ga, bs, presets, qupvt, qu, vbr, ver, id3, mpg)
            bs.setModules(ga, mpg, ver, vbr)
            id3.setModules(bs, ver)
            presets.setModules(lame)
            qu.setModules(bs, rv, qupvt, tak)
            qupvt.setModules(tak, rv, lame.enc.psy)
            rv.setModules(bs)
            tak.setModules(qupvt)
            vbr.setModules(lame, bs, ver)
            mpg.setModules(intf, common)
            intf.setModules(vbr, common)

            gfp = lame.lame_init()
            gfp.num_channels = channels.coerceIn(1, 2)
            gfp.in_samplerate = sampleRate.coerceAtLeast(8000)
            gfp.out_samplerate = sampleRate.coerceAtLeast(8000)
            gfp.brate = bitrateKbps
            gfp.quality = 5
            gfp.mode = if (gfp.num_channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
            gfp.bWriteVbrTag = false
            gfp.write_id3tag_automatic = false
            val rc = lame.lame_init_params(gfp)
            if (rc < 0) {
                lame.lame_close(gfp)
                throw IllegalStateException("No se pudo inicializar codificador MP3 ($rc)")
            }
        }

        fun encodePcm16Le(pcmBytes: ByteArray, length: Int, out: OutputStream) {
            if (length <= 0) return
            val bytesPerSample = 2
            val frameStride = bytesPerSample * gfp.num_channels
            val sampleCount = length / frameStride
            if (sampleCount <= 0) return

            val left = IntArray(sampleCount)
            val right = IntArray(sampleCount)
            var idx = 0
            if (gfp.num_channels == 1) {
                for (i in 0 until sampleCount) {
                    val b0 = pcmBytes[idx++].toInt() and 0xFF
                    val b1 = pcmBytes[idx++].toInt() shl 24
                    val s = (b0 shl 16) or b1
                    left[i] = s
                    right[i] = s
                }
            } else {
                for (i in 0 until sampleCount) {
                    val l0 = pcmBytes[idx++].toInt() and 0xFF
                    val l1 = pcmBytes[idx++].toInt() shl 24
                    left[i] = (l0 shl 16) or l1
                    val r0 = pcmBytes[idx++].toInt() and 0xFF
                    val r1 = pcmBytes[idx++].toInt() shl 24
                    right[i] = (r0 shl 16) or r1
                }
            }
            val encoded = lame.lame_encode_buffer_int(
                gfp,
                left,
                right,
                sampleCount,
                mp3Buffer,
                0,
                mp3Buffer.size
            )
            if (encoded > 0) {
                out.write(mp3Buffer, 0, encoded)
            }
        }

        fun finish(out: OutputStream) {
            val flushed = lame.lame_encode_flush(gfp, mp3Buffer, 0, mp3Buffer.size)
            if (flushed > 0) {
                out.write(mp3Buffer, 0, flushed)
            }
            out.flush()
        }

        override fun close() {
            runCatching { lame.lame_close(gfp) }
        }
    }

    fun muxMp4Tracks(
        videoFile: File,
        audioFile: File,
        outputMp4: File,
        isCancelled: () -> Boolean
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val vTrackIndex = findTrackIndex(videoExtractor, "video/")
            val aTrackIndex = findTrackIndex(audioExtractor, "audio/")
            if (vTrackIndex < 0) throw IllegalStateException("Pista de video no válida para combinar")
            if (aTrackIndex < 0) throw IllegalStateException("Pista de audio no válida para combinar")

            videoExtractor.selectTrack(vTrackIndex)
            audioExtractor.selectTrack(aTrackIndex)

            muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(vTrackIndex))
            val muxAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(aTrackIndex))
            muxer.start()

            val bufSize = 1024 * 1024
            val buffer = ByteBuffer.allocate(bufSize)
            val bufferInfo = MediaCodec.BufferInfo()

            copyExtractorTrack(videoExtractor, muxer, muxVideoTrack, buffer, bufferInfo, isCancelled)
            copyExtractorTrack(audioExtractor, muxer, muxAudioTrack, buffer, bufferInfo, isCancelled)
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun copyExtractorTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        muxTrackIndex: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        isCancelled: () -> Boolean
    ) {
        var lastPts = -1L
        while (true) {
            if (isCancelled()) throw InterruptedException("Descarga cancelada")
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            val pts = extractor.sampleTime.coerceAtLeast(0L)
            val safePts = if (pts <= lastPts) lastPts + 1L else pts
            lastPts = safePts
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = safePts
            @Suppress("DEPRECATION")
            info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(muxTrackIndex, buffer, info)
            extractor.advance()
        }
    }

    fun convertAudioFileToMp3(
        inputAudioFile: File,
        outputMp3File: File,
        bitrateKbps: Int = 192,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit = {}
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var mp3Session: Jump3rMp3Session? = null
        try {
            extractor.setDataSource(inputAudioFile.absolutePath)
            val audioTrackIdx = findTrackIndex(extractor, "audio/")
            if (audioTrackIdx < 0) {
                throw IllegalStateException("No se encontró pista de audio para convertir a MP3")
            }
            extractor.selectTrack(audioTrackIdx)
            val format = extractor.getTrackFormat(audioTrackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Formato de audio desconocido")
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                1L
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2

            FileOutputStream(outputMp3File, false).use { out ->
                val info = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false
                var pcmScratch = ByteArray(16_384)

                while (!sawOutputEos) {
                    if (isCancelled()) throw InterruptedException("Descarga cancelada")
                    if (!sawInputEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                sawInputEos = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                                if (durationUs > 1L) {
                                    onProgress((pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.99f))
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                if (mp3Session == null) {
                                    mp3Session = Jump3rMp3Session(
                                        sampleRate = sampleRate,
                                        channels = channels,
                                        bitrateKbps = bitrateKbps
                                    )
                                }
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                if (pcmScratch.size < info.size) {
                                    pcmScratch = ByteArray(info.size)
                                }
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)
                                outBuf.get(pcmScratch, 0, info.size)
                                mp3Session.encodePcm16Le(pcmScratch, info.size, out)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }
                mp3Session?.finish(out)
                onProgress(1f)
            }
        } finally {
            runCatching { mp3Session?.close() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix, ignoreCase = true)) {
                return i
            }
        }
        return -1
    }
}
