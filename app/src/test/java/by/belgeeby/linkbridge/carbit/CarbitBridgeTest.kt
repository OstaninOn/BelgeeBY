package by.belgeeby.linkbridge.carbit

import by.belgeeby.linkbridge.car.TouchPointers
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class CarbitBridgeTest {
    private val log = DiagnosticLogger(false)
    private var profile = ""
    private var touch: TouchPointers.Frame? = null
    private val bridge = CarbitBridge(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(),
        Closeable {}, false, object: CarbitBridge.Sink {
            override fun configure(w:Int,h:Int,fps:Int,bitrate:Int):Boolean {
                profile = "${w}x${h}@$fps"
                return true
            }
            override fun touch(frame:TouchPointers.Frame) { this@CarbitBridgeTest.touch=frame }
            override fun keyFrame() {}
            override fun ended(reason:String) {}
            override fun online() = false
        }, log)
    private class Wire(override val localId:Int) : MirrorStream {
        override val closed=false
        val packets=ArrayList<ByteArray>()
        override fun write(data:ByteArray):Boolean { packets.add(data); return true }
        override fun backlogBytes()=0
        override fun clearBacklog() { packets.clear() }
    }
    private fun buf(n:Int)=ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
    private fun msg(type:Int, body:ByteArray=byteArrayOf())=buf(8+body.size)
        .putShort(type.toShort()).putShort(body.size.toShort()).putInt(0).put(body).array()
    private fun cfg(h:Int,fps:Int)=buf(24).putShort(1920).putShort(h.toShort()).putInt(fps)
        .putInt(2).putInt(0).putInt(0).putInt(4194304).array()
    @Test fun fragmentedConfigPullFramesAndTouch() {
        val c=MirrorControlChannel(log,bridge)
        val data=MirrorDataChannel(log,bridge)
        val ctl=Wire(1)
        val out=Wire(2)
        c.onOpen(ctl)
        val packet=msg(16,cfg(720,0))
        c.onData(ctl,packet.copyOfRange(0,7))
        assertTrue(ctl.packets.isEmpty())
        c.onData(ctl,packet.copyOfRange(7,packet.size)+msg(0x70))
        assertEquals("1920x720@30",profile)
        assertEquals(17,ctl.packets[0][0].toInt())
        assertEquals(113,ctl.packets[1][0].toInt())
        data.onOpen(out)
        val head=byteArrayOf(0,0,0,1,103)
        val frame=byteArrayOf(0,0,0,1,101)
        bridge.config(head)
        bridge.frame(frame,0,5,true)
        assertTrue(out.packets.isEmpty())
        data.onData(out,msg(0x72))
        assertArrayEquals(buf(18).putInt(5).put(head).putInt(5).put(frame).array(),out.packets.single())
        c.onData(ctl,msg(32,buf(10).putShort(2).putShort(960).putShort(360).putShort(1).putShort(0).array()))
        assertEquals(1,touch!!.id)
        assertEquals(960f,touch!!.pointers.single().x,0.01f)
        assertEquals(360f,touch!!.pointers.single().y,0.01f)
    }
    @Test fun fullHdPushAndInvalidConfig() {
        assertFalse(bridge.onStartVideo())
        assertTrue(bridge.onCaptureConfig(CaptureConfig.parse(cfg(1080,60))))
        assertEquals("1920x1080@30",profile)
        val wire=Wire(3)
        bridge.onDataStreamOpen(wire)
        assertTrue(bridge.onStartVideo())
        bridge.config(byteArrayOf(1))
        bridge.frame(byteArrayOf(2),0,1,false)
        assertTrue(wire.packets.isEmpty())
        bridge.frame(byteArrayOf(3),0,1,true)
        assertEquals(1,wire.packets.size)
        assertTrue(runCatching { CaptureConfig.parse(ByteArray(6)) }.isFailure)
    }

    @Test fun wireHandshakeAndChannelSelection() {
        fun packet(tag:String,a:Int,b:Int,body:ByteArray=byteArrayOf()):ByteArray {
            val command=ByteBuffer.wrap(tag.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int
            return buf(24+body.size).putInt(command).putInt(a).putInt(b).putInt(body.size)
                .putInt(body.sumOf { it.toInt() and 255 }).putInt(command.inv()).put(body).array()
        }
        val bytes=packet("CNXN",0x01000000,4096)+
            packet("OPEN",7,0,"tcp:10921".toByteArray())+
            packet("WRTE",7,1,msg(0x30))+
            packet("OPEN",8,0,"unsupported".toByteArray())
        val wire=ByteArrayOutputStream()
        val done=java.util.concurrent.CountDownLatch(1)
        val link=AdbTransport(UsbAccessoryConnection(ByteArrayInputStream(bytes),wire,Closeable {}),log,
            { if(it=="tcp:10921") MirrorControlChannel(log,bridge) else null },{done.countDown()})
        link.start()
        assertTrue(done.await(5,java.util.concurrent.TimeUnit.SECONDS))
        val data=ByteBuffer.wrap(wire.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        val kick=ByteArray(24)
        data.get(kick)
        assertArrayEquals(ByteArray(24),kick)
        val tags=mutableListOf<String>()
        while(data.remaining()>=24) {
            val tag=ByteArray(4)
            data.get(tag)
            tags.add(String(tag,Charsets.US_ASCII))
            data.int
            data.int
            val n=data.int
            data.position(data.position()+8+n)
        }
        assertEquals(listOf("CNXN","OKAY","OKAY","WRTE","CLSE"),tags)
    }
}
