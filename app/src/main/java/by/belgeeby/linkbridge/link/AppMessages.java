package by.belgeeby.linkbridge.link;

import by.belgeeby.qdlink.ApplicationEnvelope;
import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Прикладной слой QDLink: текстовые сообщения «A6A6…» внутри пакетов !BIN типа 3.
 *
 * Формат: "A6A6", flowId %02x, totalLen %08x, len %02x + AppID, len %02x + LogicID,
 * count %02x, затем count × (len %08x + data), в конце CRC16 %04x по всей предыдущей строке.
 * Поле data — JSON: одно значение {"D":0,"T":"s","V":…}
 * или кортеж {"D":1,"T":"(is)","V":[…]}.
 */
public final class AppMessages {
    public static final String PHONE_APP_ID = "QDRIVE_ASSISTANT";

    private AppMessages() {
    }

    public static final class Message {
        public String appId;
        public String logicId;
        public final List<String> data = new ArrayList<>();
        public int flowId;
    }

    public static int crc16(byte[] b, int from, int to) {
        return ApplicationEnvelope.crc(b, from, to);
    }

    public static String create(String appId, String logicId, String... data) {
        return ApplicationEnvelope.encode(appId, logicId, data);
    }

    public static Message parse(byte[] b, int off, int len) {
        ApplicationEnvelope.Decoded decoded = ApplicationEnvelope.decode(b, off, len);
        if (decoded == null) return null;
        Message m = new Message();
        m.flowId = decoded.flowId;
        m.appId = decoded.application;
        m.logicId = decoded.command;
        m.data.addAll(decoded.fields);
        return m;
    }

    // ---------- значения в поле data ----------

    public static String unitInt(int v) {
        return "{\"D\":0,\"T\":\"i\",\"V\":" + v + "}";
    }

    public static String unitString(String v) {
        return "{\"D\":0,\"T\":\"s\",\"V\":" + JSONObject.quote(v) + "}";
    }

    /** Кортеж из уже собранных значений, например tuple("(is)", unitInt(2), unitString("")). */
    public static String tuple(String format, String... units) {
        return "{\"D\":1,\"T\":" + JSONObject.quote(format) + ",\"V\":[" + String.join(",", units) + "]}";
    }

    /** Значения из поля данных: для одиночного — один элемент, для кортежа — все по порядку. */
    public static List<Object> values(String data) {
        List<Object> out = new ArrayList<>();
        try {
            JSONObject o = new JSONObject(data);
            Object v = o.opt("V");
            if (v instanceof JSONArray) {
                JSONArray a = (JSONArray) v;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject u = a.optJSONObject(i);
                    out.add(u == null ? a.opt(i) : u.opt("V"));
                }
            } else {
                out.add(v);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Пакет !BIN типа 3: заголовок 512 байт, затем текст, дополнение до 512. */
    public static byte[] packet(String message) {
        byte[] data = message.getBytes(StandardCharsets.UTF_8);
        int total = Packets.padded(OldPackets.BLOCK + data.length);
        byte[] out = new byte[total];
        ByteBuffer b = ByteBuffer.wrap(out);
        b.put((byte) '!').put((byte) 'B').put((byte) 'I').put((byte) 'N');
        b.putInt(OldPackets.DT_HU_MSG).putInt(total).putInt(OldPackets.BLOCK).putInt(64).putInt(64).putInt(0).putInt(2);
        for (int i = 0; i < 32; i++) {
            b.put((byte) (i + 32));
        }
        b.putInt(64, data.length).putInt(68, 0);
        System.arraycopy(data, 0, out, OldPackets.BLOCK, data.length);
        return out;
    }
}
