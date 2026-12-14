package by.belgeeby.qdlink;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class FrameCodecTest {
    private static VideoDescription video() {
        return new VideoDescription(1760,720,2400,1080,90,1,3,24,3801600,4,1);
    }
    @Test public void modernUtf8AndAlignment() {
        String json = "{\"CMD\":\"TEST\",\"PARA\":\"Привет\"}";
        byte[] expected = json.getBytes(StandardCharsets.UTF_8);
        byte[] actual = ModernFrameCodec.json(ModernFrameCodec.COMMAND,json);
        assertEquals(512,actual.length);
        assertEquals(0x35413541,WireFormat.int32(actual,0));
        assertEquals(16+expected.length,WireFormat.int32(actual,4));
        assertArrayEquals(expected,Arrays.copyOfRange(actual,16,16+expected.length));
    }
    @Test public void modernVideoRespectsPayloadSlice() {
        byte[] source = new byte[600]; Arrays.fill(source,(byte)7);
        byte[] actual = ModernFrameCodec.video(video(),source,5,590);
        assertEquals(1024,actual.length);
        assertEquals(638,WireFormat.int32(actual,4));
        assertEquals(1760,WireFormat.int32(actual,20));
        assertEquals(720,WireFormat.int32(actual,24));
        assertEquals(7,actual[48]); assertEquals(7,actual[637]); assertEquals(0,actual[638]);
    }
    @Test public void legacyDiscoveryHeader() {
        byte[] p=LegacyFrameCodec.discovery(33);
        assertEquals(512,p.length); assertEquals(0x2142494e,WireFormat.int32(p,0));
        assertEquals(1,WireFormat.int32(p,68)); assertEquals(33,WireFormat.int32(p,76));
    }
    @Test public void legacyVideoPreservesRequestAndPads() {
        byte[] request=new byte[512]; ByteBuffer.wrap(request).putInt(12,512).putInt(64,123);
        byte[] p=LegacyFrameCodec.video(request,video(),new byte[]{9,8,7},1,2);
        assertEquals(1024,p.length); assertEquals(123,WireFormat.int32(p,64));
        assertEquals(2,WireFormat.int32(p,92)); assertEquals(1760,WireFormat.int32(p,116));
        assertEquals(8,p[512]); assertEquals(7,p[513]); assertEquals(0,p[514]);
    }
    @Test public void touchWithOffsetAndMalformedPayload() {
        ByteBuffer b=ByteBuffer.allocate(28); b.position(3); b.putInt(0).put((byte)2);
        b.put((byte)2).put((byte)1).putFloat(10).putFloat(20);
        b.put((byte)4).put((byte)3).putFloat(30).putFloat(40);
        List<TouchPayloadCodec.Contact> c=TouchPayloadCodec.decode(b.array(),3,25);
        assertNotNull(c); assertEquals(2,c.size()); assertEquals(4,c.get(1).id); assertEquals(3,c.get(1).kind);
        assertNull(TouchPayloadCodec.decode(b.array(),3,24));
        assertNull(TouchPayloadCodec.decode(b.array(),-1,25));
        b.putFloat(20,Float.NaN); assertNull(TouchPayloadCodec.decode(b.array(),3,25));
    }
}
