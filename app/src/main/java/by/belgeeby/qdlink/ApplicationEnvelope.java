package by.belgeeby.qdlink;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** UTF-8 A6A6 envelope and CRC-16/XMODEM. Does not select application identities or commands. */
public final class ApplicationEnvelope {
    private ApplicationEnvelope() {}
    public static final class Decoded {
        public final int flowId;
        public final String application, command;
        public final List<String> fields;
        private Decoded(int flowId, String application, String command, List<String> fields) {
            this.flowId = flowId; this.application = application; this.command = command;
            this.fields = Collections.unmodifiableList(fields);
        }
    }
    public static int crc(byte[] bytes, int start, int end) {
        if (start < 0 || end < start || end > bytes.length) throw new IllegalArgumentException("CRC range");
        int value = 0;
        for (int i = start; i < end; i++) {
            value ^= (bytes[i] & 255) << 8;
            for (int bit = 0; bit < 8; bit++) value = ((value << 1) ^ ((value & 0x8000) != 0 ? 0x1021 : 0)) & 0xffff;
        }
        return value;
    }
    private static String hex(int value, int width) {
        return String.format(Locale.ROOT, "%0" + width + "x", value);
    }
    private static byte[] utf8(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static void write(ByteArrayOutputStream out, byte[] bytes) { out.write(bytes, 0, bytes.length); }
    public static String encode(String application, String command, String... fields) {
        byte[] app = utf8(application), cmd = utf8(command);
        if (app.length > 255 || cmd.length > 255 || fields.length > 255) throw new IllegalArgumentException("A6A6 field too long");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        write(body, utf8(hex(app.length, 2))); write(body, app);
        write(body, utf8(hex(cmd.length, 2))); write(body, cmd);
        write(body, utf8(hex(fields.length, 2)));
        for (String field : fields) {
            byte[] bytes = utf8(field);
            write(body, utf8(hex(bytes.length, 8))); write(body, bytes);
        }
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        write(frame, utf8("A6A600" + hex(Math.addExact(body.size(), 18), 8)));
        write(frame, body.toByteArray());
        byte[] content = frame.toByteArray();
        write(frame, utf8(hex(crc(content, 0, content.length), 4)));
        return new String(frame.toByteArray(), StandardCharsets.UTF_8);
    }
    public static Decoded decode(byte[] bytes, int offset, int length) {
        if (bytes == null || offset < 0 || length < 24 || offset > bytes.length - length) return null;
        int limit = offset + length - 4;
        try {
            String signature = new String(bytes, offset, 4, StandardCharsets.US_ASCII);
            if (!"A6A6".equalsIgnoreCase(signature)) return null;
            Cursor checksum = new Cursor(bytes, limit, limit + 4);
            if (checksum.number(4) != crc(bytes, offset, limit)) return null;
            Cursor reader = new Cursor(bytes, offset + 4, limit);
            int flow = reader.number(2);
            if (reader.number(8) != length) return null;
            String app = reader.field(2), command = reader.field(2);
            int count = reader.number(2);
            List<String> fields = new ArrayList<>(count);
            for (int i = 0; i < count; i++) fields.add(reader.field(8));
            if (reader.position != limit) return null;
            return new Decoded(flow, app, command, fields);
        } catch (IllegalArgumentException ex) { return null; }
    }
    private static final class Cursor {
        final byte[] bytes; final int end; int position;
        Cursor(byte[] bytes, int position, int end) { this.bytes = bytes; this.position = position; this.end = end; }
        int number(int digits) {
            if (digits > end - position) throw new IllegalArgumentException("truncated length");
            long result = 0;
            for (int i = 0; i < digits; i++) {
                int d = Character.digit((char)(bytes[position++] & 255), 16);
                if (d < 0) throw new IllegalArgumentException("invalid hex");
                result = result * 16 + d;
            }
            if (result > Integer.MAX_VALUE) throw new IllegalArgumentException("length overflow");
            return (int)result;
        }
        String field(int digits) {
            int count = number(digits);
            if (count > end - position) throw new IllegalArgumentException("truncated field");
            String result = new String(bytes, position, count, StandardCharsets.UTF_8);
            position += count;
            return result;
        }
    }
}
