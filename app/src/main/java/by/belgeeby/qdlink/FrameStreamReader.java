package by.belgeeby.qdlink;

import java.util.Arrays;

/** QDLink byte stream framing. No application authorization or session policy. */
public final class FrameStreamReader {
    private static final int MAX_FRAME = 8 * 1024 * 1024;
    private static final int MODERN = 0x35413541;
    private static final int LEGACY = 0x2142494e;
    public interface Listener {
        void frame(boolean modern, byte[] bytes, int offset, int length);
        void skipped(byte[] bytes, int offset, int length);
        void invalidModernLength(byte[] bytes, int offset, int length);
    }
    private final Listener listener;
    private byte[] pending = new byte[65536];
    private int size;
    public FrameStreamReader(Listener listener) {
        if (listener == null) throw new NullPointerException("listener");
        this.listener = listener;
    }
    public void accept(byte[] data, int length) {
        WireFormat.requireSlice(data, 0, length);
        int offset = 0;
        while (offset < length) {
            // Bound retained input even if a caller supplies a very large chunk.
            int take = Math.min(length - offset, MAX_FRAME - size);
            if (take == 0) throw new IllegalStateException("QDLink frame buffer exhausted");
            int needed = size + take;
            if (needed > pending.length) pending = Arrays.copyOf(pending,
                    Math.min(MAX_FRAME, Math.max(needed, pending.length * 2)));
            System.arraycopy(data, offset, pending, size, take);
            size = needed;
            offset += take;
            drain();
        }
    }
    private void drain() {
        int cursor = 0;
        while (size - cursor >= 4) {
            int start = cursor;
            while (size - cursor >= 4 && magic(cursor) != MODERN && magic(cursor) != LEGACY) cursor++;
            skip(start, cursor);
            if (size - cursor < 16) break;
            boolean modern = magic(cursor) == MODERN;
            int declared = WireFormat.int32(pending, cursor + (modern ? 4 : 8));
            if (modern && (declared < 16 || declared > MAX_FRAME)) {
                listener.invalidModernLength(pending, cursor, declared);
                cursor += 4;
                continue;
            }
            int frameSize = !modern && (declared < 512 || declared > MAX_FRAME) ? 512 : declared;
            if (size - cursor < frameSize) break;
            listener.frame(modern, pending, cursor, frameSize);
            cursor += frameSize;
        }
        if (cursor > 0) {
            size -= cursor;
            System.arraycopy(pending, cursor, pending, 0, size);
        }
    }
    private int magic(int offset) {
        return ((pending[offset] & 255) << 24) | ((pending[offset + 1] & 255) << 16)
                | ((pending[offset + 2] & 255) << 8) | (pending[offset + 3] & 255);
    }
    private void skip(int from, int to) {
        if (to > from) listener.skipped(pending, from, to - from);
    }
}
