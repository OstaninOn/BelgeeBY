package by.belgeeby.qdlink;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Decodes a complete 5A5A touch payload without injecting Android input. */
public final class TouchPayloadCodec {
    private TouchPayloadCodec() {}
    public static final class Contact {
        public final int id, kind;
        public final float x,y;
        private Contact(int id, int kind, float x, float y) { this.id=id; this.kind=kind; this.x=x; this.y=y; }
    }
    public static List<Contact> decode(byte[] data, int offset, int length) {
        if (data == null || offset < 0 || length < 5 || offset > data.length - length) return null;
        ByteBuffer b = WireFormat.buffer(data);
        int count = Byte.toUnsignedInt(b.get(offset+4));
        if (length < 5 + count*10) return null;
        List<Contact> contacts = new ArrayList<>(count);
        for (int i=0; i<count; i++) {
            int pos = offset+5+i*10;
            int id = Byte.toUnsignedInt(b.get(pos));
            int kind = Byte.toUnsignedInt(b.get(pos+1));
            float x = b.getFloat(pos+2), y = b.getFloat(pos+6);
            if (kind < 1 || kind > 3 || !Float.isFinite(x) || !Float.isFinite(y)) return null;
            contacts.add(new Contact(id,kind,x,y));
        }
        return Collections.unmodifiableList(contacts);
    }
}
