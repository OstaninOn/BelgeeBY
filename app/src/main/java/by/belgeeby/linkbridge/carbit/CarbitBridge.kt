package by.belgeeby.linkbridge.carbit

import android.media.MediaCodecList
import android.media.MediaFormat
import by.belgeeby.linkbridge.car.TouchPointers
import by.belgeeby.linkbridge.link.EventLog
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque

class DiagnosticLogger(private val enabled: Boolean = true) {
    fun log(message: String) {
        if (enabled) EventLog.add("CarbitLink: " + message.take(180).replace('\n',' '))
    }
}

class UsbAccessoryConnection(val input: InputStream, val output: OutputStream, private val fd: Closeable) {
    fun close() { runCatching { fd.close() } }
}

class CarbitBridge @JvmOverloads constructor(input: InputStream, output: OutputStream, descriptor: Closeable,
                   private val fast: Boolean, private val sink: Sink, private val logger: DiagnosticLogger = DiagnosticLogger()) : MirrorHost {
    interface Sink {
        fun configure(w: Int, h: Int, fps: Int, bitrate: Int): Boolean
        fun touch(frame: TouchPointers.Frame)
        fun keyFrame()
        fun ended(reason: String)
        fun online(): Boolean
    }

    private val pxc = PxcChannel(logger, { logger.log("PXC CLIENT_INFO") }, { cmd ->
        when (cmd) {
            0x10430 -> """{"status":false}""".toByteArray()
            0x10750 -> (if (sink.online()) """{"status":1}""" else """{"status":0}""").toByteArray()
            else -> null
        }
    })
    private val ctrl = MirrorControlChannel(logger, this)
    private val video = MirrorDataChannel(logger, this)
    private val transport = AdbTransport(UsbAccessoryConnection(input,output,descriptor),logger,
        { service -> when (service) {
            "tcp:10922" -> pxc
            "tcp:10921" -> ctrl
            "tcp:10920" -> video
            else -> null
        } }, { reason -> sink.ended(reason) })
    @Volatile private var configured: CaptureConfig? = null
    @Volatile private var started = false
    private var stream: MirrorStream? = null
    private var csd: ByteArray? = null
    private var needKey = true
    private var credits = 0
    private val queue = ArrayDeque<ByteArray>()
    fun start() = transport.start()
    fun stop() = transport.stop("USB closed")
    fun playing() = started

    private fun canEncode60(): Boolean = runCatching {
        val format = MediaFormat.createVideoFormat("video/avc",1920,1080)
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val preferred = list.findEncoderForFormat(format)
        list.codecInfos.firstOrNull { it.name == preferred }?.getCapabilitiesForType("video/avc")
            ?.videoCapabilities?.areSizeAndRateSupported(1920,1080,60.0) == true
    }.getOrDefault(false)

    override fun onCaptureConfig(config: CaptureConfig): Boolean {
        val w = config.encodeWidth
        val h = config.encodeHeight
        if (w !in 320..3840 || h !in 240..2160 || w*h > 4096000) return false
        val last = configured
        if (last != null && last != config) {
            logger.log("Параметры изменились, переподключите USB")
            return false
        }
        if (last == null) {
            val cap = if (fast && w == 1920 && h == 1080 &&
                (config.wantFps <= 0 || config.wantFps > 30) && canEncode60()) 60 else 30
            val fps = if (config.wantFps > 0) minOf(cap, config.wantFps) else cap
            val bitrate = (if (config.bitRate > 0) config.bitRate else if (fps>30) 10000000 else 6000000)
                .coerceIn(2000000,12000000)
            if (!sink.configure(w,h,fps,bitrate)) return false
            configured = config
        }
        synchronized(this) { resetFrames() }
        sink.keyFrame()
        return true
    }

    override fun onStartVideo(): Boolean {
        if (configured == null) return false
        synchronized(this) { started=true; resetFrames() }
        sink.keyFrame()
        return true
    }

    override fun onTouch(action: Int,x: Int,y: Int) = onTouch(action,x,y,0)
    override fun onTouch(action: Int,x: Int,y: Int,slot: Int) {
        val c = configured ?: return
        if (!started || slot !in 0..31) return
        val px = x.coerceIn(0,c.width-1)*c.encodeWidth.toFloat()/c.width
        val py = y.coerceIn(0,c.height-1)*c.encodeHeight.toFloat()/c.height
        sink.touch(TouchPointers.Frame(action,slot,listOf(TouchPointers.Pointer(slot,px,py))))
    }
    override fun onKey(key: Int) {} // No global phone key injection.

    private fun resetFrames() { queue.clear(); needKey=true }
    @Synchronized override fun onDataStreamOpen(stream: MirrorStream) {
        this.stream=stream
        credits=0
        resetFrames()
        if (configured != null) sink.keyFrame()
    }
    @Synchronized override fun onDataStreamClosed(stream: MirrorStream) {
        if (this.stream !== stream) return
        this.stream=null
        credits=0
        resetFrames()
    }
    @Synchronized override fun onFrameRequested(stream: MirrorStream) {
        if (this.stream !== stream || stream.closed) return
        credits=minOf(credits+1, 4)
        flushFrames()
    }
    @Synchronized fun config(bytes: ByteArray) {
        csd=bytes.copyOf()
        resetFrames()
    }
    @Synchronized fun frame(bytes: ByteArray, off: Int, length: Int, key: Boolean) {
        val channel=stream ?: return
        if (!started || channel.closed || (needKey && !key)) return
        val header=csd ?: return
        if (queue.size >= 5 || channel.backlogBytes()>1024*1024) {
            resetFrames()
            if (!key) { sink.keyFrame(); return }
        }
        val payload=MirrorDataChannel.frame(bytes.copyOfRange(off,off+length))
        queue.addLast(if (needKey) MirrorDataChannel.frame(header)+payload else payload)
        needKey=false
        flushFrames()
    }
    private fun flushFrames() {
        val channel=stream ?: return
        val pull=(configured?.wantFps ?: 0)<=0
        while (queue.isNotEmpty() && (!pull || credits>0)) {
            if (!channel.write(queue.removeFirst())) {
                resetFrames()
                sink.keyFrame()
                return
            }
            if (pull) credits--
        }
    }
}
