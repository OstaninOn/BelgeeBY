package by.belgeeby.linkbridge.link;

import by.belgeeby.qdlink.ModernFrameCodec;
import by.belgeeby.qdlink.TouchPayloadCodec;
import by.belgeeby.linkbridge.car.TouchPointers;
import java.util.ArrayList;
import java.util.List;

/** Compatibility API for existing LinkSession and tests. */
public final class NewPackets {
    public static final int HEADER=ModernFrameCodec.HEADER, VIDEO_EXT=ModernFrameCodec.VIDEO_HEADER;
    public static final int TYPE_CMD=ModernFrameCodec.COMMAND, TYPE_VIDEO=ModernFrameCodec.VIDEO,
        TYPE_TOUCH=ModernFrameCodec.TOUCH, TYPE_APP=ModernFrameCodec.APPLICATION, TYPE_CUSTOM=ModernFrameCodec.CUSTOM;
    public static final int FORMAT_BINARY=ModernFrameCodec.BINARY, FORMAT_JSON=ModernFrameCodec.JSON, FORMAT_VIDEO=ModernFrameCodec.AVC;
    private NewPackets() {}
    public static byte[] json(String json) { return ModernFrameCodec.json(TYPE_CMD,json); }
    public static byte[] app(String json) { return ModernFrameCodec.json(TYPE_APP,json); }
    public static byte[] video(Packets.Video v, byte[] data, int off, int len) {
        return ModernFrameCodec.video(v.description(),data,off,len);
    }
    public static List<TouchPointers.Frame> touchFrames(byte[] data, int off, int len) {
        List<TouchPayloadCodec.Contact> contacts = TouchPayloadCodec.decode(data,off,len);
        if (contacts == null) return null;
        List<TouchPointers.Pointer> pointers = new ArrayList<>(contacts.size());
        List<TouchPointers.Frame> frames = new ArrayList<>();
        boolean move = false;
        for (TouchPayloadCodec.Contact c : contacts) {
            pointers.add(new TouchPointers.Pointer(c.id,c.x,c.y));
            move |= c.kind == 3;
        }
        if (move) frames.add(new TouchPointers.Frame(2,0,pointers));
        for (TouchPayloadCodec.Contact c : contacts) {
            if (c.kind != 3) frames.add(new TouchPointers.Frame(c.kind-1,c.id,pointers));
        }
        return frames;
    }
}
