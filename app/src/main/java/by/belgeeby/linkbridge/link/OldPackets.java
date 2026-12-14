package by.belgeeby.linkbridge.link;

import by.belgeeby.qdlink.LegacyFrameCodec;
import by.belgeeby.qdlink.WireFormat;

/** Compatibility API for existing LinkSession and tests. */
public final class OldPackets {
    public static final int BLOCK = 512;

    public static final int DT_CONTROL = 0;
    public static final int DT_SCREEN = 1;
    public static final int DT_HU_MSG = 3;
    public static final int DT_TOUCH = 10;
    public static final int DT_SPEECH = 12;

    public static final int ACTION_REQUEST = 1;

    public static final int CMD_APP_STATUS = 1;
    public static final int CMD_VERSION = 3;
    public static final int CMD_LAND_MODE = 5;
    public static final int CMD_HEARTBEAT = 10;
    public static final int CMD_PLAY_STATUS = 12;
    public static final int CMD_UPGRADE = 13;
    public static final int CMD_MIRROR_SUPPORT = 16;
    public static final int CMD_KEY_FRAME = 17;
    public static final int CMD_HOME = 20;
    public static final int SCREEN_ACTION_ARGS = 18;

    private OldPackets() {}
    public static int i32(byte[] b,int off) { return WireFormat.int32(b,off); }
    public static short i16(byte[] b,int off) { return WireFormat.int16(b,off); }
    public static byte[] appStatus(int sdk) { return LegacyFrameCodec.discovery(sdk); }
    public static byte[] upgradeStatus() { return LegacyFrameCodec.upgradeStatus(); }
    public static byte[] speechArgs() { return LegacyFrameCodec.speechArgs(); }
    public static byte[] reply(byte[] req,int off,boolean copyValue,int... response) {
        return LegacyFrameCodec.reply(req,off,copyValue,response);
    }
    public static void applyScreenDefaults(byte[] req) { LegacyFrameCodec.screenDefaults(req); }
    public static byte[] video(byte[] screenReq,Packets.Video v,byte[] data,int off,int len) {
        return LegacyFrameCodec.video(screenReq,v.description(),data,off,len);
    }
    static int touchFinger(byte[] b,int off,int total) { return LegacyFrameCodec.touchFinger(b,off,total); }
}
