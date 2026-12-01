package com.aditya.clipstream.highlight;

import com.aditya.clipstream.transcription.Transcript.Word;

import java.util.List;

/** A possible clip: a run of whole sentences between the min and max clip length. */
public record Candidate(double start, double end, List<Word> words, double score, String title) {

    public double duration() {
        return end - start;
    }

    public String text() {
        StringBuilder sb = new StringBuilder();
        for (Word w : words) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(w.text());
        }
        return sb.toString();
    }

    public boolean overlaps(Candidate other) {
        return start < other.end && other.start < end;
    }

    public Candidate withScore(double newScore, String newTitle) {
        return new Candidate(start, end, words, newScore, newTitle);
    }
}
