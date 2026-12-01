package com.aditya.clipstream.render;

import com.aditya.clipstream.transcription.Transcript.Word;

import java.util.List;
import java.util.Locale;

/**
 * Builds an ASS (Advanced SubStation Alpha) subtitle file for one clip:
 * <ul>
 *   <li>a hook title pinned to the top for the whole clip,</li>
 *   <li>"karaoke" captions: words shown in groups of 3, with the word being spoken highlighted
 *       in yellow, the style used on Reels and Shorts.</li>
 * </ul>
 * All times are relative to the clip start, because the renderer resets timestamps to 0.
 */
public final class CaptionWriter {

    static final int WORDS_PER_GROUP = 3;
    private static final String HIGHLIGHT = "{\\c&H00E5FF&}"; // ASS colours are BGR: this is yellow
    private static final String RESET = "{\\c&HFFFFFF&}";

    private CaptionWriter() {}

    public static String build(List<Word> words, double clipStart, double clipEnd, String title) {
        StringBuilder ass = new StringBuilder(HEADER);
        double duration = clipEnd - clipStart;
        ass.append(dialogue("Hook", 0, duration, escape(title).toUpperCase(Locale.ROOT)));

        for (int g = 0; g < words.size(); g += WORDS_PER_GROUP) {
            List<Word> group = words.subList(g, Math.min(words.size(), g + WORDS_PER_GROUP));
            for (int i = 0; i < group.size(); i++) {
                Word w = group.get(i);
                double from = w.start() - clipStart;
                // each word stays lit until the next one starts, so the line never flickers off mid-phrase
                double to = (i + 1 < group.size() ? group.get(i + 1).start() : w.end()) - clipStart;
                if (to <= 0 || from >= duration) continue;
                ass.append(dialogue("Caption", Math.max(0, from), Math.min(duration, to), line(group, i)));
            }
        }
        return ass.toString();
    }

    private static String line(List<Word> group, int active) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < group.size(); i++) {
            if (i > 0) sb.append(' ');
            String text = escape(group.get(i).text()).toUpperCase(Locale.ROOT);
            sb.append(i == active ? HIGHLIGHT + text + RESET : text);
        }
        return sb.toString();
    }

    private static String dialogue(String style, double from, double to, String text) {
        return "Dialogue: 0," + timestamp(from) + "," + timestamp(to) + "," + style + ",,0,0,0,," + text + "\n";
    }

    /** ASS time format: H:MM:SS.cc (centiseconds). */
    static String timestamp(double seconds) {
        long cs = Math.round(Math.max(0, seconds) * 100);
        return String.format(Locale.ROOT, "%d:%02d:%02d.%02d", cs / 360_000, (cs / 6_000) % 60, (cs / 100) % 60, cs % 100);
    }

    /** Braces start ASS override blocks and backslashes start escapes; strip them from user text. */
    static String escape(String text) {
        return text.replace("\\", "").replace("{", "(").replace("}", ")").replace("\n", " ");
    }

    private static final String HEADER = """
            [Script Info]
            ScriptType: v4.00+
            PlayResX: 1080
            PlayResY: 1920
            WrapStyle: 0
            ScaledBorderAndShadow: yes

            [V4+ Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
            Style: Caption,Arial,86,&H00FFFFFF,&H00FFFFFF,&H00000000,&H64000000,-1,0,0,0,100,100,0,0,1,6,2,2,60,60,520,1
            Style: Hook,Arial,64,&H00FFFFFF,&H00FFFFFF,&H00000000,&HB4000000,-1,0,0,0,100,100,0,0,3,18,0,8,80,80,180,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            """;
}
