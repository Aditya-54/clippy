package com.aditya.clipstream.transcription;

import java.util.List;

/** Word-level transcript; every word carries its own start/end time in seconds. */
public record Transcript(String language, List<Word> words) {

    public record Word(double start, double end, String text) {}

    public boolean isEmpty() {
        return words == null || words.isEmpty();
    }
}
