package by.belgeeby.qdlink;

import java.nio.ByteBuffer;

/** !BIN packet formatting; transport and authorization are handled by the existing session. */
public final class LegacyFrameCodec {
    private LegacyFrameCodec() {}
    private static byte[] control(int type, int request, int response, int action, int... fields) {
        byte[] bytes = new byte[WireFormat.BLOCK];
        ByteBuffer b = WireFormat.buffer(bytes);
        b.putInt(0, 0x2142494e);
        int[] header = {type, bytes.length, bytes.length, 64, request, response, action};
        for (int i = 0; i < header.length; i++) b.putInt(4 + 4*i, header[i]);
        for (int i = 32; i < 64; i++) bytes[i] = (byte)i;
        for (int i = 0; i < fields.length; i++) b.putInt(64 + i*4, fields[i]);
        return bytes;
    }
    public static byte[] discovery(int sdk) { return control(0,128,128,2,0,1,1,sdk,2); }
    public static byte[] upgradeStatus() { return control(0,128,128,2,0,13,5); }
    public static byte[] speechArgs() { return control(12,16,16,0,1,16000,1,16); }
    public static byte[] reply(byte[] request, int offset, boolean copyValue, int... response) {
        int prefix = copyValue ? 76 : 72;
        WireFormat.requireSlice(request, offset, prefix);
        if (response.length > (WireFormat.BLOCK - 192)/4) throw new IllegalArgumentException("Response too large");
        byte[] bytes = new byte[WireFormat.BLOCK];
        System.arraycopy(request, offset, bytes, 0, prefix);
        ByteBuffer b = WireFormat.buffer(bytes);
        for (int i = 0; i < response.length; i++) b.putInt(192 + 4*i, response[i]);
        return bytes;
    }
    public static void screenDefaults(byte[] request) {
        ByteBuffer b = WireFormat.buffer(request);
        int[] defaults = {24, b.getInt(116)*b.getInt(120)*3, 4};
        for (int i = 0; i < 3; i++) {
            int position = 180 + i*4;
            int value = b.getInt(position);
            if (value == 0) value = defaults[i];
            b.putInt(position, value); b.putInt(192 + 4*i, value);
        }
    }
    public static byte[] video(byte[] request, VideoDescription v, byte[] payload, int offset, int count) {
        WireFormat.requireSlice(request, 0, WireFormat.BLOCK);
        WireFormat.requireSlice(payload, offset, count);
        byte[] bytes = WireFormat.allocate(WireFormat.BLOCK, count);
        System.arraycopy(request, 0, bytes, 0, WireFormat.BLOCK);
        ByteBuffer b = WireFormat.buffer(bytes);
        if (b.getInt(12) == 0) {
            b.putInt(0, 0x2142494e); b.putInt(4, 1);
            b.putInt(12, 512); b.putInt(16, 64); b.putInt(20, 28); b.putInt(24, 88);
        }
        int[] positions = {8,92,100,104,116,120,132,136,140,148,152,204};
        int[] values = {bytes.length,count,v.phoneWidth,v.phoneHeight,v.width,v.height,3,v.rotation,v.orientation,1920,1080,v.capture};
        for (int i = 0; i < positions.length; i++) b.putInt(positions[i], values[i]);
        System.arraycopy(payload, offset, bytes, WireFormat.BLOCK, count);
        return bytes;
    }
    public static int touchFinger(byte[] data, int offset, int total) {
        if (data == null || offset < 0 || total < 76 || offset > data.length - total) return 0;
        return WireFormat.int16(data, offset+72) == 1 ? Short.toUnsignedInt(WireFormat.int16(data, offset+74)) : 0;
    }
}
