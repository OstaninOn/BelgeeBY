package by.belgeeby.qdlink;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import static org.junit.Assert.*;

public class StreamAndEnvelopeTest {
    private static byte[] join(byte[]... parts) {
        int size = 0;
        for (byte[] p : parts) size += p.length;
        byte[] all = new byte[size]; int pos = 0;
        for (byte[] p : parts) { System.arraycopy(p, 0, all, pos, p.length); pos += p.length; }
        return all;
    }
    private static class Capture implements FrameStreamReader.Listener {
        final List<byte[]> frames = new ArrayList<>();
        final List<Boolean> types = new ArrayList<>();
        int invalid;
        public void frame(boolean modern, byte[] bytes, int off, int len) {
            types.add(modern); frames.add(Arrays.copyOfRange(bytes, off, off + len));
        }
        public void skipped(byte[] bytes, int off, int len) { }
        public void invalidModernLength(byte[] bytes, int off, int len) { invalid++; }
    }
    @Test public void fragmentedAndCoalescedFrames() {
        byte[] a = ModernFrameCodec.json(ModernFrameCodec.COMMAND, "{\"CMD\":\"HEARTBEAT\"}");
        byte[] b = LegacyFrameCodec.discovery(33);
        byte[] c = ModernFrameCodec.json(ModernFrameCodec.COMMAND, "{}");
        byte[] wire = join(new byte[]{1,2,3}, a, b, c);
        Random random = new Random(91);
        for (int repeat = 0; repeat < 500; repeat++) {
            Capture capture = new Capture();
            FrameStreamReader parser = new FrameStreamReader(capture);
            for (int i = 0; i < wire.length;) {
                int next = Math.min(wire.length, i + 1 + random.nextInt(220));
                parser.accept(Arrays.copyOfRange(wire, i, next), next - i); i = next;
            }
            assertEquals(Arrays.asList(true, false, true), capture.types);
            assertArrayEquals(Arrays.copyOf(a, WireFormat.int32(a, 4)), capture.frames.get(0));
            assertArrayEquals(b, capture.frames.get(1));
            assertArrayEquals(Arrays.copyOf(c, WireFormat.int32(c, 4)), capture.frames.get(2));
        }
    }
    @Test public void invalidLengthRecoversAtNextPacket() {
        byte[] bad = new byte[16]; WireFormat.buffer(bad).putInt(0, 0x35413541).putInt(4, -1);
        byte[] good = LegacyFrameCodec.discovery(33);
        byte[] wire = join(bad, good); Capture c = new Capture();
        new FrameStreamReader(c).accept(wire, wire.length);
        assertEquals(1, c.invalid); assertEquals(1, c.frames.size()); assertArrayEquals(good, c.frames.get(0));
    }
    @Test public void checksumReference() {
        byte[] bytes = "123456789".getBytes(StandardCharsets.US_ASCII);
        assertEquals(0x31c3, ApplicationEnvelope.crc(bytes, 0, bytes.length));
    }
    @Test public void envelopeRoundTripsAndChecksBounds() {
        Random r = new Random(15);
        for (int i = 0; i < 500; i++) {
            String field = "Данные 吉利 " + r.nextLong();
            byte[] bytes = ApplicationEnvelope.encode("A", "B", field, "").getBytes(StandardCharsets.UTF_8);
            byte[] padded = join(new byte[11], bytes, new byte[17]);
            ApplicationEnvelope.Decoded decoded = ApplicationEnvelope.decode(padded, 11, bytes.length);
            assertNotNull(decoded); assertEquals("A", decoded.application); assertEquals("B", decoded.command);
            assertEquals(Arrays.asList(field, ""), decoded.fields);
            bytes[bytes.length - 1] = (byte)(bytes[bytes.length - 1] == '0' ? '1' : '0');
            assertNull(ApplicationEnvelope.decode(bytes, 0, bytes.length));
            assertNull(ApplicationEnvelope.decode(padded, 11, bytes.length - 1));
        }
    }
}
