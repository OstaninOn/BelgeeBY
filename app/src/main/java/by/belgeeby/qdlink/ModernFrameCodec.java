package by.belgeeby.qdlink;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** 5A5A framing. Payload and alignment lengths are distinct on the wire. */
public final class ModernFrameCodec {
    public static final int HEADER = 16, VIDEO_HEADER = 32;
    public static final int COMMAND = 0, VIDEO = 1, TOUCH = 2, APPLICATION = 13, CUSTOM = 99;
    public static final int BINARY = 0, JSON = 1, AVC = 2;
    private ModernFrameCodec() {}
    private static byte[] frame(int type, int format, int extension, int payload) {
        int start = HEADER + extension;
        byte[] bytes = WireFormat.allocate(start, payload);
        ByteBuffer fields = WireFormat.buffer(bytes);
        fields.putInt(0, 0x35413541);
        fields.putInt(4, start + payload);
        fields.putShort(8, (short) extension);
        fields.put(10, (byte) type);
        fields.put(13, (byte) format);
        return bytes;
    }
    public static byte[] json(int type, String value) {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = frame(type, JSON, 0, utf8.length);
        System.arraycopy(utf8, 0, bytes, HEADER, utf8.length);
        return bytes;
    }
    public static byte[] video(VideoDescription v, byte[] payload, int offset, int count) {
        WireFormat.requireSlice(payload, offset, count);
        byte[] bytes = frame(VIDEO, AVC, VIDEO_HEADER, count);
        ByteBuffer b = WireFormat.buffer(bytes);
        b.putShort(16, (short) VIDEO_HEADER);
        b.put(18, (byte) 1);
        b.putInt(20, v.width); b.putInt(24, v.height);
        b.putShort(28, (short) v.rotation);
        b.put(30, (byte) v.orientation); b.put(31, (byte) v.encoding);
        b.putInt(32, v.fps); b.putInt(36, v.bitrate); b.putInt(40, v.interval);
        b.put(44, (byte) v.capture);
        System.arraycopy(payload, offset, bytes, HEADER + VIDEO_HEADER, count);
        return bytes;
    }
}
