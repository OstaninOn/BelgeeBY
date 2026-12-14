package by.belgeeby.qdlink;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Binary framing primitives for QDLink. Existing project licensing is retained. */
public final class WireFormat {
    public static final int BLOCK = 512;
    private WireFormat() {}
    public static int aligned(int length) {
        if (length < 0 || length > Integer.MAX_VALUE - (BLOCK - 1))
            throw new IllegalArgumentException("Invalid packet length");
        return (length + BLOCK - 1) & -BLOCK;
    }
    static ByteBuffer buffer(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
    }
    static void requireSlice(byte[] bytes, int offset, int count) {
        if (bytes == null || offset < 0 || count < 0 || offset > bytes.length - count)
            throw new IllegalArgumentException("Invalid payload range");
    }
    static byte[] allocate(int overhead, int payload) {
        if (payload < 0 || payload > Integer.MAX_VALUE - overhead)
            throw new IllegalArgumentException("Invalid payload length");
        return new byte[aligned(overhead + payload)];
    }
    public static int int32(byte[] bytes, int offset) { return buffer(bytes).getInt(offset); }
    public static short int16(byte[] bytes, int offset) { return buffer(bytes).getShort(offset); }
}
