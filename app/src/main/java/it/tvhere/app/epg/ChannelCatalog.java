package it.tvhere.app.epg;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The channels a viewer expects, in the order of their remote: the free-to-air channels by their number,
 * then the pay channels. Each names the guide channels that may carry its schedule; the guide often lists
 * one channel more than once. Prefer current coverage and direct broadcaster listings.
 */
public final class ChannelCatalog {
    /** RAIPLAY: RaiPlay's streaming-only channels, whose schedules come from RaiPlay itself. */
    public enum Group { FREE, RAIPLAY, SKY, DAZN }

    /**
     * {@code number} is the free-to-air channel number, 0 for pay channels. {@code live} is the broadcaster's
     * own free live stream page, such as RaiPlay's, or null when there is none.
     */
    public record Entry(String name, int number, Group group, List<String> guideIds, String live) {}

    /** A catalog channel and the guide channel that carries its schedule, null when none does. */
    public record Listed(Entry entry, String guideId) {}

    private ChannelCatalog() {}

    public static List<Entry> load(Context context, String country) throws IOException, JSONException {
        String name = "channels-" + country.toLowerCase(java.util.Locale.ROOT) + ".json";
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) > 0; ) bytes.write(buffer, 0, read);
            return parse(bytes.toString(StandardCharsets.UTF_8.name()));
        }
    }

    public static List<Entry> fromGuide(List<Channel> channels, java.util.Locale locale) {
        java.text.Collator order = java.text.Collator.getInstance(locale);
        List<Entry> entries = new ArrayList<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Channel channel : channels) {
            String name = channel.name();
            if (!names.add(name)) {
                name += " (" + channel.id() + ")";
                names.add(name);
            }
            entries.add(new Entry(name, 0, Group.FREE, List.of(channel.id()), null));
        }
        entries.sort((a, b) -> order.compare(a.name(), b.name()));
        return entries;
    }

    public static List<Entry> parse(String json) throws JSONException {
        List<Entry> entries = new ArrayList<>();
        JSONArray groups = new JSONObject(json).getJSONArray("groups");
        for (int g = 0; g < groups.length(); g++) {
            JSONObject group = groups.getJSONObject(g);
            Group kind = Group.valueOf(group.getString("id").toUpperCase(java.util.Locale.ROOT));
            JSONArray channels = group.getJSONArray("channels");
            for (int c = 0; c < channels.length(); c++) {
                JSONObject channel = channels.getJSONObject(c);
                JSONArray guide = channel.getJSONArray("guide");
                List<String> ids = new ArrayList<>(guide.length());
                for (int i = 0; i < guide.length(); i++) ids.add(guide.getString(i));
                String live = channel.optString("live", "");
                entries.add(new Entry(channel.getString("name"), channel.optInt("number", 0), kind,
                        Collections.unmodifiableList(ids), live.startsWith("https://") ? live : null));
            }
        }
        return entries;
    }

    /**
     * Pairs each entry with its guide channel, given how many programs each guide channel has.
     * Free-to-air channels come first by number; the others keep the catalog's order.
     */
    public static List<Listed> resolve(List<Entry> entries, Map<String, Integer> programCounts) {
        return resolve(entries, programCounts, java.util.Set.of());
    }

    public static List<Listed> resolve(List<Entry> entries, Map<String, Integer> programCounts,
                                       java.util.Set<String> onAir) {
        List<Listed> listed = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            String best = null;
            int most = 0;
            for (String id : entry.guideIds()) {
                int count = programCounts.getOrDefault(id, 0);
                if (count == 0) continue;
                boolean current = onAir.contains(id);
                boolean better;
                if (best == null) better = true;
                else if (current != onAir.contains(best)) better = current;
                else if (current && id.contains(":") != best.contains(":")) better = id.contains(":");
                else better = count > most;
                if (better) {
                    most = count;
                    best = id;
                }
            }
            listed.add(new Listed(entry, best));
        }
        listed.sort((a, b) -> {
            int group = a.entry().group().compareTo(b.entry().group());
            if (group != 0 || a.entry().group() != Group.FREE) return group;
            return Integer.compare(a.entry().number(), b.entry().number());
        });
        return listed;
    }
}
