package com.aditya.clipstream.highlight;

import com.aditya.clipstream.transcription.Transcript.Word;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HeuristicScorerTest {

    @Test
    void louderStretchScoresHigherEnergy() {
        double[] loudness = new double[60];
        java.util.Arrays.fill(loudness, -35);
        for (int s = 30; s < 40; s++) loudness[s] = -12; // someone starts shouting

        HeuristicScorer scorer = new HeuristicScorer(loudness);
        Candidate quiet = new Candidate(0, 10, List.of(), 0, "");
        Candidate loud = new Candidate(30, 40, List.of(), 0, "");

        assertThat(scorer.energy(loud)).isGreaterThan(0.8);
        assertThat(scorer.energy(quiet)).isLessThan(scorer.energy(loud));
    }

    @Test
    void questionOpeningIsAHook() {
        List<Word> question = List.of(new Word(0, 1, "Why"), new Word(1, 2, "does"), new Word(2, 3, "this"),
                new Word(3, 4, "work?"), new Word(4, 5, "Because."));
        List<Word> flat = List.of(new Word(0, 1, "So"), new Word(1, 2, "anyway."));

        assertThat(HeuristicScorer.hook(question)).isGreaterThan(HeuristicScorer.hook(flat));
    }
}
