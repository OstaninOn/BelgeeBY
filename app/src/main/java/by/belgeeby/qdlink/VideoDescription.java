package by.belgeeby.qdlink;

/** Snapshot of already negotiated video parameters; no changes to session policy. */
public final class VideoDescription {
    public final int width, height, phoneWidth, phoneHeight, rotation, orientation;
    public final int encoding, fps, bitrate, interval, capture;
    public VideoDescription(int width, int height, int phoneWidth, int phoneHeight,
                            int rotation, int orientation, int encoding, int fps,
                            int bitrate, int interval, int capture) {
        this.width = width; this.height = height;
        this.phoneWidth = phoneWidth; this.phoneHeight = phoneHeight;
        this.rotation = rotation; this.orientation = orientation;
        this.encoding = encoding; this.fps = fps; this.bitrate = bitrate;
        this.interval = interval; this.capture = capture;
    }
}
