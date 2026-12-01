package com.aditya.clipstream.highlight;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HighlightSelectorTest {

    private static Candidate c(double start, double end, double score) {
        return new Candidate(start, end, List.of(), score, "");
    }

    @Test
    void picksHighestScoresWithoutOverlap() {
        List<Candidate> candidates = List.of(
                c(0, 30, 0.90),
                c(10, 40, 0.95),   // best, overlaps the first
                c(45, 75, 0.60),
                c(70, 100, 0.80),  // overlaps the one above
                c(120, 150, 0.50));

        List<Candidate> picked = HighlightSelector.selectTopK(candidates, 3);

        assertThat(picked).extracting(Candidate::start).containsExactly(10.0, 70.0, 120.0);
        for (int i = 0; i < picked.size(); i++) {
            for (int j = i + 1; j < picked.size(); j++) {
                assertThat(picked.get(i).overlaps(picked.get(j))).isFalse();
            }
        }
    }

    @Test
    void touchingClipsDoNotCountAsOverlapping() {
        List<Candidate> picked = HighlightSelector.selectTopK(List.of(c(0, 30, 0.9), c(30, 60, 0.8)), 2);
        assertThat(picked).hasSize(2);
    }

    @Test
    void returnsFewerWhenNotEnoughDisjointCandidates() {
        List<Candidate> picked = HighlightSelector.selectTopK(List.of(c(0, 30, 0.9), c(5, 35, 0.8), c(10, 40, 0.7)), 3);
        assertThat(picked).hasSize(1);
        assertThat(picked.getFirst().score()).isEqualTo(0.9);
    }

    @Test
    void resultIsOrderedByScoreDescending() {
        List<Candidate> picked = HighlightSelector.selectTopK(
                List.of(c(0, 10, 0.2), c(20, 30, 0.9), c(40, 50, 0.5)), 3);
        assertThat(picked).extracting(Candidate::score).containsExactly(0.9, 0.5, 0.2);
    }
}
