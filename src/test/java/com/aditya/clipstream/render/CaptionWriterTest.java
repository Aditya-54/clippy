package com.aditya.clipstream.render;

import com.aditya.clipstream.transcription.Transcript.Word;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CaptionWriterTest {

    @Test
    void formatsAssTimestamps() {
        assertThat(CaptionWriter.timestamp(0)).isEqualTo("0:00:00.00");
        assertThat(CaptionWriter.timestamp(61.256)).isEqualTo("0:01:01.26");
        assertThat(CaptionWriter.timestamp(3725.5)).isEqualTo("1:02:05.50");
    }

    @Test
    void captionTimesAreRelativeToClipStartAndHighlightOneWordAtATime() {
        List<Word> words = List.of(
                new Word(100.0, 100.4, "this"), new Word(100.5, 100.9, "is"), new Word(101.0, 101.5, "huge!"));

        String ass = CaptionWriter.build(words, 100.0, 110.0, "Big news");

        assertThat(ass).contains("Dialogue: 0,0:00:00.00,0:00:10.00,Hook,,0,0,0,,BIG NEWS");
        assertThat(ass).contains("Dialogue: 0,0:00:00.00,0:00:00.50,Caption");
        assertThat(ass.lines().filter(l -> l.contains(",Caption,")).count()).isEqualTo(3);
        assertThat(ass.lines().filter(l -> l.contains(",Caption,")))
                .allMatch(l -> l.split("\\{\\\\c&H00E5FF&}", -1).length == 2); // exactly one highlighted word
    }

    @Test
    void stripsAssOverrideCharactersFromUserText() {
        assertThat(CaptionWriter.escape("{\\b1}hack")).isEqualTo("(b1)hack");
    }
}
