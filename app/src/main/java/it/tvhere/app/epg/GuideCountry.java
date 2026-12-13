package it.tvhere.app.epg;

import android.content.Context;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class GuideCountry {
    public static final String ITALY = "IT";
    // Country and territory codes published by EPGShare01. Its United Kingdom feed uses UK.
    public enum Continent {
        EUROPE("AL AT BA BE BG CH CY CZ DE DK ES FI FR GR HR HU IE IT LT LU LV MT NL NO PL PT RO RS SE SK UA UK"),
        AFRICA("KE NG ZA"),
        NORTH_AMERICA("BB CA CR DO JM MX PA SV US"),
        SOUTH_AMERICA("AR BR CL CO EC PE UY"),
        ASIA("AE HK ID IL IN JP KR KZ MN MY PH SA SG TH TR VN"),
        OCEANIA("AU NZ");

        private final List<String> codes;

        Continent(String codes) {
            this.codes = List.of(codes.split(" "));
        }

        public List<String> choices(Locale locale) {
            Collator order = Collator.getInstance(locale);
            List<String> choices = new ArrayList<>(codes);
            choices.sort((a, b) -> order.compare(GuideCountry.name(a, locale), GuideCountry.name(b, locale)));
            if (choices.remove(ITALY)) choices.add(0, ITALY);
            return choices;
        }
    }

    private static boolean supported(String code) {
        for (Continent continent : Continent.values()) {
            if (continent.codes.contains(code)) return true;
        }
        return false;
    }

    private GuideCountry() {}

    public static String selected(Context context) {
        String code = context.getSharedPreferences("guide", Context.MODE_PRIVATE).getString("country", ITALY);
        return supported(code) ? code : ITALY;
    }

    public static void select(Context context, String code) {
        if (supported(code)) context.getSharedPreferences("guide", Context.MODE_PRIVATE)
                .edit().putString("country", code).apply();
    }

    public static String name(String code, Locale locale) {
        return Locale.forLanguageTag("und-" + ("UK".equals(code) ? "GB" : code)).getDisplayCountry(locale);
    }

}
