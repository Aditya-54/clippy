package com.aditya.clipstream.highlight;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Optional second opinion from an LLM (Spring AI). It reads the shortlisted candidates,
 * rates how "viral" each one is, and writes a short hook title. If no model is configured,
 * or the call fails, the pipeline silently keeps the heuristic ranking: AI improves the
 * result but is never a single point of failure.
 */
@Component
public class LlmHighlightRanker {

    private static final Logger log = LoggerFactory.getLogger(LlmHighlightRanker.class);

    private static final String SYSTEM_PROMPT = """
            You are a short-form video editor. You receive numbered transcript excerpts from one long video.
            For each excerpt, rate 0-100 how well it would perform as a standalone vertical short
            (strong hook, self-contained, emotional or surprising payoff), and write a punchy title of at most 8 words.
            Respond with one entry per excerpt, using the same index numbers.
            """;

    record Verdict(int index, int score, String title) {}

    record Verdicts(List<Verdict> clips) {}

    private final Optional<ChatClient> chatClient;

    public LlmHighlightRanker(ObjectProvider<ChatModel> chatModel) {
        this.chatClient = Optional.ofNullable(chatModel.getIfAvailable()).map(ChatClient::create);
        log.info("LLM highlight ranking {}", chatClient.isPresent() ? "enabled" : "disabled (heuristic only)");
    }

    public boolean isEnabled() {
        return chatClient.isPresent();
    }

    /** Blends heuristic and LLM scores (40/60) and attaches titles; returns the input unchanged on failure. */
    public List<Candidate> rerank(List<Candidate> shortlist) {
        if (chatClient.isEmpty() || shortlist.isEmpty()) return shortlist;
        StringBuilder user = new StringBuilder();
        for (int i = 0; i < shortlist.size(); i++) {
            user.append('[').append(i).append("] ").append(shortlist.get(i).text()).append("\n\n");
        }
        try {
            Verdicts verdicts = chatClient.get().prompt().system(SYSTEM_PROMPT).user(user.toString())
                    .call().entity(Verdicts.class);
            if (verdicts == null || verdicts.clips() == null) return shortlist;

            Map<Integer, Verdict> byIndex = new HashMap<>();
            verdicts.clips().forEach(v -> byIndex.put(v.index(), v));
            List<Candidate> out = new ArrayList<>(shortlist.size());
            for (int i = 0; i < shortlist.size(); i++) {
                Candidate c = shortlist.get(i);
                Verdict v = byIndex.get(i);
                if (v == null) {
                    out.add(c);
                } else {
                    double llm = Math.clamp(v.score(), 0, 100) / 100.0;
                    String title = v.title() == null || v.title().isBlank() ? c.title() : v.title().strip();
                    out.add(c.withScore(0.4 * c.score() + 0.6 * llm, title));
                }
            }
            return out;
        } catch (RuntimeException e) {
            log.warn("LLM ranking failed, keeping heuristic ranking: {}", e.getMessage());
            return shortlist;
        }
    }
}
