package com.aditya.clipstream.highlight;

import com.aditya.clipstream.transcription.Transcript.Word;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a word-level transcript into candidate clips.
 * <ol>
 *   <li>Group words into sentences, splitting on terminal punctuation or a pause, so clips
 *       never start or end mid-sentence.</li>
 *   <li>Two-pointer sliding window over sentences: for each start sentence, grow the window
 *       while it stays under the max length and emit every window that has reached the min length.</li>
 * </ol>
 * O(S * W) where S = sentences and W = sentences per max-length window (small, so effectively linear).
 */
public final class CandidateGenerator {

    static final double PAUSE_SPLIT_SECONDS = 0.8;

    private CandidateGenerator() {}

    public static List<List<Word>> sentences(List<Word> words) {
        List<List<Word>> sentences = new ArrayList<>();
        List<Word> current = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            Word w = words.get(i);
            current.add(w);
            boolean endsSentence = w.text().matches(".*[.!?]$");
            boolean pauseAfter = i + 1 < words.size() && words.get(i + 1).start() - w.end() > PAUSE_SPLIT_SECONDS;
            if (endsSentence || pauseAfter) {
                sentences.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) sentences.add(current);
        return sentences;
    }

    public static List<Candidate> generate(List<Word> words, double minSeconds, double maxSeconds) {
        List<List<Word>> sentences = sentences(words);
        List<Candidate> out = new ArrayList<>();
        for (int i = 0; i < sentences.size(); i++) {
            double start = sentences.get(i).getFirst().start();
            List<Word> window = new ArrayList<>();
            for (int j = i; j < sentences.size(); j++) {
                double end = sentences.get(j).getLast().end();
                if (end - start > maxSeconds) break;
                window.addAll(sentences.get(j));
                if (end - start >= minSeconds) {
                    out.add(new Candidate(start, end, List.copyOf(window), 0, ""));
                }
            }
        }
        return out;
    }
}
