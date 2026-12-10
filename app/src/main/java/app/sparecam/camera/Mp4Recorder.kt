package app.sparecam.camera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import org.webrtc.EglBase
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoFrameDrawer
import org.webrtc.VideoSink
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.File
import java.nio.ByteBuffer

/**
 * Writes the camera's own video frames and microphone audio to an MP4 file
 * (H.264 video, AAC audio). Because it records on the camera phone, the file
 * is full quality whatever the viewer's connection is like.
 *
 * Attach it to the local video track as a sink and feed it [onAudio];
 * call [stop] to finish the file. All work happens on one background thread.
 */
class Mp4Recorder(
    private val file: File,
    private val sharedContext: EglBase.Context,
) : VideoSink {

    private val thread = HandlerThread("Mp4Recorder").apply { start() }
    private val handler = Handler(thread.looper)

    private var muxer: MediaMuxer? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var egl: EglBase? = null
    private var inputSurface: Surface? = null
    private var drawer: GlRectDrawer? = null
    private val frameDrawer = VideoFrameDrawer()

    private var width = 0
    private var height = 0
    private var videoTrack = -1
    private var audioTrack = -1
    private var muxerStarted = false
    private var videoReadyAtMs = 0L
    private val waiting = ArrayDeque<Pending>()
    private val lastPts = LongArray(2) { -1L }

    private var audioStartNs = -1L
    private var audioFramesWritten = 0L
    private var audioRate = 0
    private var audioChannels = 0

    private val startNs = System.nanoTime()

    @Volatile
    private var running = true

    private class Pending(val track: Int, val data: ByteBuffer, val info: MediaCodec.BufferInfo)

    // ---------- Video ----------

    override fun onFrame(frame: VideoFrame) {
        if (!running) return
        frame.retain()
        handler.post {
            try {
                if (running) drawFrame(frame)
            } catch (e: Exception) {
                Log.w(TAG, "Video frame failed", e)
            } finally {
                frame.release()
            }
        }
    }

    private fun drawFrame(frame: VideoFrame) {
        if (videoEncoder == null) setUpVideo(frame.rotatedWidth, frame.rotatedHeight)
        val e = egl ?: return
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        frameDrawer.drawFrame(frame, drawer, null, 0, 0, width, height)
        e.swapBuffers(System.nanoTime())
        drainVideo(endOfStream = false)
    }

    private fun setUpVideo(frameWidth: Int, frameHeight: Int) {
        width = frameWidth and 1.inv()
        height = frameHeight and 1.inv()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = encoder.createInputSurface()
        encoder.start()
        videoEncoder = encoder
        inputSurface = surface

        val base = EglBase.create(sharedContext, EglBase.CONFIG_RECORDABLE)
        base.createSurface(surface)
        base.makeCurrent()
        egl = base
        drawer = GlRectDrawer()
        muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun drainVideo(endOfStream: Boolean) {
        val encoder = videoEncoder ?: return
        if (endOfStream) encoder.signalEndOfInputStream()
        drain(encoder, isVideo = true, endOfStream = endOfStream)
    }

    // ---------- Audio ----------

    fun onAudio(samples: JavaAudioDeviceModule.AudioSamples) {
        if (!running) return
        val data = samples.data.copyOf()
        val rate = samples.sampleRate
        val channels = samples.channelCount
        handler.post {
            try {
                if (running && muxer != null) encodeAudio(data, rate, channels)
            } catch (e: Exception) {
                Log.w(TAG, "Audio failed", e)
            }
        }
    }

    private fun encodeAudio(pcm: ByteArray, rate: Int, channels: Int) {
        if (audioEncoder == null) setUpAudio(rate, channels)
        val encoder = audioEncoder ?: return
        if (audioStartNs < 0) audioStartNs = System.nanoTime()
        var offset = 0
        while (offset < pcm.size) {
            val index = encoder.dequeueInputBuffer(10_000)
            if (index < 0) break
            val buffer = encoder.getInputBuffer(index) ?: break
            buffer.clear()
            val length = minOf(buffer.remaining(), pcm.size - offset)
            buffer.put(pcm, offset, length)
            val ptsUs = audioStartNs / 1000 + audioFramesWritten * 1_000_000L / audioRate
            encoder.queueInputBuffer(index, 0, length, ptsUs, 0)
            audioFramesWritten += length / (2 * audioChannels)
            offset += length
        }
        drain(encoder, isVideo = false, endOfStream = false)
    }

    private fun setUpAudio(rate: Int, channels: Int) {
        audioRate = rate
        audioChannels = channels
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        audioEncoder = encoder
    }

    // ---------- Muxing ----------

    private fun drain(encoder: MediaCodec, isVideo: Boolean, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        var spins = 0
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++spins > 100) return
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val m = muxer ?: return
                    if (isVideo) {
                        videoTrack = m.addTrack(encoder.outputFormat)
                        videoReadyAtMs = System.currentTimeMillis()
                    } else if (!muxerStarted) {
                        audioTrack = m.addTrack(encoder.outputFormat)
                    }
                    maybeStartMuxer()
                }
                index >= 0 -> {
                    val buffer = encoder.getOutputBuffer(index)
                    if (buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        write(if (isVideo) videoTrack else audioTrack, isVideo, buffer, info)
                    }
                    encoder.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    /** Starts writing once video is ready and audio is ready too (or hasn't arrived within 3 s). */
    private fun maybeStartMuxer() {
        val m = muxer ?: return
        if (muxerStarted || videoTrack < 0) return
        val audioLate = audioTrack < 0 && System.currentTimeMillis() - videoReadyAtMs > 3_000
        if (audioTrack < 0 && !audioLate) return
        m.start()
        muxerStarted = true
        while (waiting.isNotEmpty()) {
            val p = waiting.removeFirst()
            if (p.track >= 0) writeNow(p.track, p.track == videoTrack, p.data, p.info)
        }
    }

    private fun write(track: Int, isVideo: Boolean, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (track < 0) return
        if (!muxerStarted) {
            maybeStartMuxer()
            if (!muxerStarted) {
                if (waiting.size < 600) {
                    val copy = ByteBuffer.allocate(info.size)
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    copy.put(buffer)
                    copy.flip()
                    val copyInfo = MediaCodec.BufferInfo().apply {
                        set(0, info.size, info.presentationTimeUs, info.flags)
                    }
                    waiting.addLast(Pending(track, copy, copyInfo))
                }
                return
            }
        }
        writeNow(track, isVideo, buffer, info)
    }

    private fun writeNow(track: Int, isVideo: Boolean, buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        val m = muxer ?: return
        val slot = if (isVideo) 0 else 1
        // Times start at zero and always move forward, as MP4 files require.
        var pts = maxOf(0L, info.presentationTimeUs - startNs / 1000)
        if (pts <= lastPts[slot]) pts = lastPts[slot] + 1
        lastPts[slot] = pts
        val out = MediaCodec.BufferInfo().apply { set(info.offset, info.size, pts, info.flags) }
        buffer.position(info.offset)
        buffer.limit(info.offset + info.size)
        m.writeSampleData(track, buffer, out)
    }

    // ---------- Finishing ----------

    /** Finishes the file and reports it, or null if nothing usable was recorded. */
    fun stop(onFinished: (File?) -> Unit) {
        handler.post {
            running = false
            var ok = false
            try {
                drainVideo(endOfStream = true)
                audioEncoder?.let { encoder ->
                    val index = encoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        encoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        drain(encoder, isVideo = false, endOfStream = true)
                    }
                }
                if (!muxerStarted) maybeStartMuxer()
                if (muxerStarted) {
                    muxer?.stop()
                    ok = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't finish the recording", e)
            }
            runCatching { muxer?.release() }
            runCatching { videoEncoder?.stop() }
            runCatching { videoEncoder?.release() }
            runCatching { audioEncoder?.stop() }
            runCatching { audioEncoder?.release() }
            runCatching { frameDrawer.release() }
            runCatching { drawer?.release() }
            runCatching { egl?.release() }
            runCatching { inputSurface?.release() }
            thread.quitSafely()
            val result = if (ok && file.length() > 0) file else null
            if (result == null) file.delete()
            onFinished(result)
        }
    }

    private companion object {
        const val TAG = "Mp4Recorder"
        const val VIDEO_BITRATE = 8_000_000
    }
}
