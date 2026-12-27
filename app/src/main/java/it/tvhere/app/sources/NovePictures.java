package it.tvhere.app.sources;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import it.tvhere.app.epg.Titles;
import it.tvhere.app.net.HttpText;

/** Resolve show artwork from NOVE's official pages only when a listing needs it. */
public final class NovePictures {
    private static final Pattern IMAGE = Pattern.compile(
            "property=\"og:image\"\\s+content=\"(https://d2v9mhsiek5lbq.cloudfront.net/[^\"]+)\"");
    private record Entry(String url, long expires) {}
    private static final Map<String, Entry> cache = new ConcurrentHashMap<>();

    private NovePictures() {}

    static void clear() {
        cache.clear();
    }

    static String page(String title) {
        return switch (Titles.pictureTitle(title).toLowerCase(Locale.ITALIAN)) {
            case "che tempo che fara'", "che tempo che farà", "che tempo che fa" -> "che-tempo-che-fa";
            case "che fuori tempo che fa" -> "il-tavolo-di-che-tempo-che-fa";
            case "fratelli di crozza" -> "fratelli-di-crozza-dove-vederlo-tv-streaming";
            case "little big italy" -> "little-big-italy-dove-vederlo-tv-streaming";
            case "lezioni private" -> "lezioni-private";
            case "comedy match" -> "comedy-match";
            case "only fun - comico show" -> "only-fun-comico-show";
            case "the cage - prendi e scappa" -> "the-cage-prendi-e-scappa";
            case "cash or trash - chi offre di piu'?", "cash or trash - chi offre di più?" -> "cash-or-trash-chi-offre-di-pi";
            case "cash or trash - la notte dei tesori" -> "cash-or-trash-speciali-prime-time";
            case "alta infedelta'", "alta infedelta': nuovi modi di tradire" -> "alta-infedelta";
            default -> null;
        };
    }

    static String extract(String html) {
        Matcher match = IMAGE.matcher(html);
        return match.find() ? match.group(1).replace("&amp;", "&") : null;
    }

    public static String find(String title) {
        String slug = page(title);
        if (slug == null) return null;
        return cache.compute(slug, (key, old) -> {
            long now = System.currentTimeMillis();
            if (old != null && old.expires() > now) return old;
            String url = null;
            try {
                url = extract(HttpText.read("https://nove.tv/programmi-nove/" + key, 5000));
            } catch (IOException ignored) {
                // Retry later if the phone is offline.
            }
            return new Entry(url, now + (url == null ? 60_000L : 86_400_000L));
        }).url();
    }
}
