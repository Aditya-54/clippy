package com.aditya.clipstream.highlight;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Picks the top-K highest-scoring candidates such that no two picked clips overlap in time.
 * <p>
 * Greedy by score. Already-chosen clips live in a {@link TreeMap} keyed by start time, so an
 * overlap check only needs the nearest neighbour on each side ({@code floorEntry} /
 * {@code ceilingEntry}): O(log K) per check, O(N log N) overall, dominated by the sort.
 */
public final class HighlightSelector {

    private HighlightSelector() {}

    public static List<Candidate> selectTopK(List<Candidate> candidates, int k) {
        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparingDouble(Candidate::score).reversed()
                .thenComparingDouble(Candidate::start)); // deterministic tie-break

        TreeMap<Double, Candidate> chosen = new TreeMap<>();
        for (Candidate c : sorted) {
            if (chosen.size() == k) break;
            if (!overlapsChosen(chosen, c)) chosen.put(c.start(), c);
        }

        List<Candidate> result = new ArrayList<>(chosen.values());
        result.sort(Comparator.comparingDouble(Candidate::score).reversed());
        return result;
    }

    private static boolean overlapsChosen(TreeMap<Double, Candidate> chosen, Candidate c) {
        Map.Entry<Double, Candidate> before = chosen.floorEntry(c.start());
        if (before != null && before.getValue().overlaps(c)) return true;
        Map.Entry<Double, Candidate> after = chosen.ceilingEntry(c.start());
        return after != null && after.getValue().overlaps(c);
    }
}
