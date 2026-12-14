package by.belgeeby.linkbridge.link;

import by.belgeeby.qdlink.VideoDescription;
import by.belgeeby.qdlink.WireFormat;

/** Параметры видео для ГУ и выравнивание пакетов по блокам USB. */
public final class Packets {
    public static final int BLOCK = 512;

    private Packets() {
    }

    /** Параметры видеозаголовка: размер, поворот, частота и битрейт, размер экрана телефона. */
    public static final class Video {
        public int width;
        public int height;
        public int angle = 90;
        public int orientation = 1;
        public int encodingType = 3;
        public int frameRate = 24;
        public int bitRate;
        public int frameInterval = 4;
        public int appCapture = 1;
        public int phoneWidth;
        public int phoneHeight;
        /** Размер кадра в потоке, если он не совпадает с экраном (прямой режим); 0 — как width × height. */
        public int frameWidth;
        public int frameHeight;

        VideoDescription description() {
            return new VideoDescription(frameWidth > 0 ? frameWidth : width,
                    frameHeight > 0 ? frameHeight : height, phoneWidth, phoneHeight,
                    angle, orientation, encodingType, frameRate, bitRate, frameInterval, appCapture);
        }
    }

    /** Размер, дополненный нулями до кратного 512: по USB пакеты идут целыми блоками. */
    public static int padded(int size) {
        return WireFormat.aligned(size);
    }
}
