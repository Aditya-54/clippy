package com.aditya.clipstream.highlight;

import com.aditya.clipstream.transcription.Transcript.Word;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Scores a candidate from 0 to 1 without any AI, using three signals:
 * <ul>
 *   <li><b>energy</b> (50%): how much louder than the video's average this stretch is (z-score of dB),</li>
 *   <li><b>pace</b> (30%): words per second, since dense, fast speech holds attention,</li>
 *   <li><b>hook</b> (20%): opens with a question or a hook phrase, or contains an exclamation.</li>
 * </ul>
 */
public final class HeuristicScorer {

    private static final Set<String> HOOK_OPENERS = Set.of(
            "how", "why", "what", "never", "imagine", "nobody", "everyone", "stop", "secret", "the", "this");
    private static final Set<String> HOOK_PHRASES = Set.of(
            "the secret", "the reason", "nobody tells", "here's why", "the truth", "biggest mistake", "you need to");

    private final double[] loudnessDb;
    private final double mean;
    private final double std;

    public HeuristicScorer(double[] loudnessDb) {
        this.loudnessDb = loudnessDb;
        this.mean = Arrays.stream(loudnessDb).average().orElse(0);
        double variance = Arrays.stream(loudnessDb).map(v -> (v - mean) * (v - mean)).average().orElse(0);
        this.std = Math.max(1e-6, Math.sqrt(variance));
    }

    public double score(Candidate c) {
        return 0.5 * energy(c) + 0.3 * pace(c) + 0.2 * hook(c.words());
    }

    double energy(Candidate c) {
        int from = Math.max(0, (int) Math.floor(c.start()));
        int to = Math.min(loudnessDb.length, (int) Math.ceil(c.end()));
        if (from >= to) return 0.5;
        double avg = 0;
        for (int s = from; s < to; s++) avg += loudnessDb[s];
        avg /= (to - from);
        double z = (avg - mean) / std;
        return 1 / (1 + Math.exp(-z)); // sigmoid squashes the z-score into 0..1
    }

    static double pace(Candidate c) {
        double wordsPerSecond = c.words().size() / Math.max(1.0, c.duration());
        return Math.min(1.0, wordsPerSecond / 3.5);
    }

    static double hook(List<Word> words) {
        if (words.isEmpty()) return 0;
        List<List<Word>> sentences = CandidateGenerator.sentences(words);
        String first = String.join(" ", sentences.getFirst().stream().map(Word::text).toList())
                .toLowerCase(Locale.ROOT);
        double score = 0;
        if (first.endsWith("?")) score += 0.5;
        String opener = first.split("\\s+")[0].replaceAll("[^a-z']", "");
        if (HOOK_OPENERS.contains(opener)) score += 0.2;
        if (HOOK_PHRASES.stream().anyMatch(first::contains)) score += 0.3;
        if (words.stream().anyMatch(w -> w.text().endsWith("!"))) score += 0.2;
        return Math.min(1.0, score);
    }
}
