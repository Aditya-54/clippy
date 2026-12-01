package com.aditya.clipstream.highlight;

import com.aditya.clipstream.config.ClipStreamProperties;
import com.aditya.clipstream.transcription.Transcript;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Highlight detection pipeline:
 * transcript -> candidate windows -> heuristic scores -> non-overlapping shortlist
 * -> optional LLM re-rank -> final top-K.
 */
@Service
public class HighlightService {

    /** How many non-overlapping candidates the LLM gets to judge, per requested clip. */
    private static final int SHORTLIST_FACTOR = 4;

    private final LlmHighlightRanker llm;
    private final ClipStreamProperties.Clips config;

    public HighlightService(LlmHighlightRanker llm, ClipStreamProperties props) {
        this.llm = llm;
        this.config = props.clips();
    }

    public List<Candidate> findHighlights(Transcript transcript, double[] loudnessDb, int clipCount) {
        if (transcript.isEmpty()) return List.of();
        HeuristicScorer scorer = new HeuristicScorer(loudnessDb);

        List<Candidate> scored = CandidateGenerator.generate(transcript.words(), config.minSeconds(), config.maxSeconds())
                .stream()
                .map(c -> c.withScore(scorer.score(c), fallbackTitle(c)))
                .toList();

        List<Candidate> shortlist = HighlightSelector.selectTopK(scored, clipCount * SHORTLIST_FACTOR);
        return HighlightSelector.selectTopK(llm.rerank(shortlist), clipCount);
    }

    /** First few words, title-cased: used when no LLM is configured. */
    static String fallbackTitle(Candidate c) {
        String[] words = c.text().replaceAll("[^\\p{L}\\p{N}' ]", "").trim().split("\\s+");
        return Arrays.stream(words).limit(7)
                .map(w -> w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1))
                .collect(Collectors.joining(" "));
    }
}
