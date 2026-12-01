package com.aditya.clipstream.media;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FfmpegRunnerTest {

    @Test
    void parsesProgressLines() {
        assertThat(FfmpegRunner.parseProgressSeconds("out_time_us=12500000")).hasValue(12.5);
        assertThat(FfmpegRunner.parseProgressSeconds("out_time_ms=3000000")).hasValue(3.0);
    }

    @Test
    void ignoresOtherAndUnavailableLines() {
        assertThat(FfmpegRunner.parseProgressSeconds("out_time_us=N/A")).isEmpty();
        assertThat(FfmpegRunner.parseProgressSeconds("frame=120")).isEmpty();
        assertThat(FfmpegRunner.parseProgressSeconds("progress=continue")).isEmpty();
    }
}
