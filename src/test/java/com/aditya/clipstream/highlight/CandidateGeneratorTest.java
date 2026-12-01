package com.aditya.clipstream.highlight;

import com.aditya.clipstream.transcription.Transcript.Word;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CandidateGeneratorTest {

    /** Builds a transcript of sentences, each `wordsPerSentence` words at 0.5 s per word. */
    private static List<Word> transcript(int sentences, int wordsPerSentence) {
        List<Word> words = new ArrayList<>();
        double t = 0;
        for (int s = 0; s < sentences; s++) {
            for (int w = 0; w < wordsPerSentence; w++) {
                String text = (w == wordsPerSentence - 1) ? "end." : "word";
                words.add(new Word(t, t + 0.4, text));
                t += 0.5;
            }
        }
        return words;
    }

    @Test
    void splitsOnPunctuationAndLongPauses() {
        List<Word> words = List.of(
                new Word(0, 0.4, "Hello"), new Word(0.5, 0.9, "there."),
                new Word(1.0, 1.4, "Second"), new Word(1.5, 1.9, "part"),
                new Word(3.5, 3.9, "after"), new Word(4.0, 4.4, "pause"));

        List<List<Word>> sentences = CandidateGenerator.sentences(words);

        assertThat(sentences).hasSize(3);
        assertThat(sentences.get(1)).extracting(Word::text).containsExactly("Second", "part");
    }

    @Test
    void everyCandidateRespectsLengthBoundsAndSentenceEdges() {
        List<Word> words = transcript(20, 10); // 20 sentences of 5 s each = 100 s

        List<Candidate> candidates = CandidateGenerator.generate(words, 20, 30);

        assertThat(candidates).isNotEmpty();
        for (Candidate c : candidates) {
            assertThat(c.duration()).isBetween(20.0, 30.0);
            assertThat(c.words().getLast().text()).isEqualTo("end."); // never cut mid-sentence
        }
    }

    @Test
    void noCandidatesWhenSpeechIsTooShort() {
        assertThat(CandidateGenerator.generate(transcript(2, 10), 20, 60)).isEmpty();
    }
}
