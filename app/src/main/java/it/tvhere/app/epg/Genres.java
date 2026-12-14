package it.tvhere.app.epg;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Picks the genres to suggest in the search. */
public final class Genres {
    private Genres() {}

    /** The most frequent genres first, ties by name; empty names and catch-alls such as "Altri" or "Other" left out. */
    public static List<String> top(Map<String, Integer> counts, int limit) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            String name = entry.getKey().trim();
            if (name.isEmpty() || isCatchAll(name)) continue;
            entries.add(entry);
        }
        entries.sort((a, b) -> b.getValue().equals(a.getValue()) ? a.getKey().compareTo(b.getKey())
                : Integer.compare(b.getValue(), a.getValue()));
        List<String> top = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, entries.size()); i++) top.add(entries.get(i).getKey().trim());
        return top;
    }

    private static boolean isCatchAll(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.equals("altri") || lower.equals("altro") || lower.equals("other") || lower.equals("others")
                || lower.equals("varie") || lower.equals("n/a");
    }
}
