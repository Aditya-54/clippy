package com.aditya.clipstream.media;

import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Computes a per-second loudness curve (RMS in dBFS) straight from a 16-bit PCM WAV file,
 * in plain Java. Loud stretches (laughter, shouting, applause) are a strong highlight signal.
 * <p>
 * Streams the file in fixed windows, so memory stays constant even for multi-hour audio.
 */
@Component
public class LoudnessAnalyzer {

    public static final double SILENCE_DB = -90.0;

    public double[] perSecondDb(Path wav) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(wav), 1 << 16)) {
            return analyze(in);
        }
    }

    public static double[] analyze(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        WavFormat format = readHeader(in);
        Windows windows = new Windows(format.sampleRate() * format.channels());
        byte[] buf = new byte[8192];
        int n;
        int carry = -1; // low byte of a sample that was split across two reads

        while ((n = in.read(buf)) > 0) {
            int i = 0;
            if (carry >= 0) {
                windows.add((short) ((buf[0] << 8) | carry));
                carry = -1;
                i = 1;
            }
            for (; i + 1 < n; i += 2) {
                windows.add((short) ((buf[i + 1] << 8) | (buf[i] & 0xFF))); // little-endian
            }
            if (i < n) carry = buf[i] & 0xFF;
        }
        return windows.finish();
    }

    /** Accumulates samples into one-second RMS windows. */
    private static final class Windows {
        private final int samplesPerWindow;
        private double[] result = new double[64];
        private int seconds;
        private double sumSquares;
        private int count;

        Windows(int samplesPerWindow) {
            this.samplesPerWindow = samplesPerWindow;
        }

        void add(short sample) {
            sumSquares += (double) sample * sample;
            if (++count == samplesPerWindow) flush();
        }

        double[] finish() {
            if (count > samplesPerWindow / 4) flush(); // keep a meaningful trailing partial second
            return Arrays.copyOf(result, seconds);
        }

        private void flush() {
            if (seconds == result.length) result = Arrays.copyOf(result, seconds * 2);
            result[seconds++] = toDb(sumSquares, count);
            sumSquares = 0;
            count = 0;
        }
    }

    private static double toDb(double sumSquares, int count) {
        double rms = Math.sqrt(sumSquares / count) / 32768.0;
        return rms <= 0 ? SILENCE_DB : Math.max(SILENCE_DB, 20 * Math.log10(rms));
    }

    private record WavFormat(int channels, int sampleRate, int bitsPerSample) {}

    /** Walks RIFF chunks until "data"; skips LIST/other metadata chunks FFmpeg may write. */
    private static WavFormat readHeader(DataInputStream in) throws IOException {
        if (!"RIFF".equals(fourCC(in))) throw new MediaException("Not a WAV file");
        readIntLE(in);
        if (!"WAVE".equals(fourCC(in))) throw new MediaException("Not a WAV file");
        WavFormat format = null;
        while (true) {
            String id;
            try {
                id = fourCC(in);
            } catch (EOFException e) {
                throw new MediaException("WAV file has no data chunk");
            }
            long size = readIntLE(in) & 0xFFFFFFFFL;
            if ("fmt ".equals(id)) {
                int audioFormat = readShortLE(in);
                int channels = readShortLE(in);
                int sampleRate = readIntLE(in);
                in.skipNBytes(6); // byte rate + block align
                int bits = readShortLE(in);
                in.skipNBytes(size - 16);
                if (audioFormat != 1 || bits != 16) throw new MediaException("Expected 16-bit PCM WAV");
                format = new WavFormat(channels, sampleRate, bits);
            } else if ("data".equals(id)) {
                if (format == null) throw new MediaException("WAV data before fmt chunk");
                return format;
            } else {
                in.skipNBytes(size + (size & 1));
            }
        }
    }

    private static String fourCC(DataInputStream in) throws IOException {
        byte[] b = new byte[4];
        in.readFully(b);
        return new String(b, java.nio.charset.StandardCharsets.US_ASCII);
    }

    private static int readIntLE(DataInputStream in) throws IOException {
        return Integer.reverseBytes(in.readInt());
    }

    private static int readShortLE(DataInputStream in) throws IOException {
        return Short.reverseBytes(in.readShort()) & 0xFFFF;
    }
}
