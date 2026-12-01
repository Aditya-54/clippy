package com.aditya.clipstream.media;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class LoudnessAnalyzerTest {

    private static final int RATE = 16_000;

    /** 16-bit mono PCM WAV with a LIST chunk before "data", like FFmpeg writes. */
    private static byte[] wav(short[] samples) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] list = "INFOISFT\4\0\0\0abc\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        int dataBytes = samples.length * 2;
        ByteBuffer h = ByteBuffer.allocate(12 + 24 + 8 + list.length + 8).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes()).putInt(4 + 24 + 8 + list.length + 8 + dataBytes).put("WAVE".getBytes());
        h.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE)
                .putInt(RATE * 2).putShort((short) 2).putShort((short) 16);
        h.put("LIST".getBytes()).putInt(list.length).put(list);
        h.put("data".getBytes()).putInt(dataBytes);
        out.write(h.array());
        ByteBuffer d = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        for (short s : samples) d.putShort(s);
        out.write(d.array());
        return out.toByteArray();
    }

    @Test
    void producesOneValuePerSecondAndDetectsTheLoudPart() throws IOException {
        short[] samples = new short[RATE * 3];
        for (int i = RATE; i < RATE * 2; i++) { // second 1: full-scale-ish 440 Hz sine
            samples[i] = (short) (Math.sin(2 * Math.PI * 440 * i / RATE) * 16_000);
        }

        double[] db = LoudnessAnalyzer.analyze(new ByteArrayInputStream(wav(samples)));

        assertThat(db).hasSize(3);
        assertThat(db[0]).isEqualTo(LoudnessAnalyzer.SILENCE_DB);
        // RMS of a sine = peak / sqrt(2) -> 20*log10(16000/32768/sqrt(2)) ~= -9.2 dBFS
        assertThat(db[1]).isCloseTo(-9.24, within(0.1));
        assertThat(db[2]).isEqualTo(LoudnessAnalyzer.SILENCE_DB);
    }

    @Test
    void handlesSamplesSplitAcrossReadBoundaries() throws IOException {
        short[] samples = new short[RATE * 2];
        java.util.Arrays.fill(samples, (short) 8192);
        byte[] bytes = wav(samples);
        // A stream that returns an odd number of bytes per read, so samples straddle reads.
        InputStream oddChunks = new ByteArrayInputStream(bytes) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(len, 4097));
            }
        };

        double[] db = LoudnessAnalyzer.analyze(oddChunks);

        assertThat(db).hasSize(2);
        assertThat(db[0]).isCloseTo(20 * Math.log10(8192 / 32768.0), within(0.01));
        assertThat(db[1]).isCloseTo(db[0], within(0.0001));
    }
}
