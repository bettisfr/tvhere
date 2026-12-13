package it.tvhere.app.sources;

import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import it.tvhere.app.epg.Channel;
import it.tvhere.app.epg.Programme;

/** Reads an XMLTV guide as it downloads, passing each channel and programme on without keeping the document. */
public final class XmltvParser {
    /** Receives what the guide lists, in document order. */
    public interface Sink {
        void channel(Channel channel);
        void programme(Programme programme);
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Pattern TIMESTAMP = Pattern.compile("(\\d{12}(?:\\d{2})?)\\s*([+-]\\d{4})?.*");
    private static final Pattern ONSCREEN = Pattern.compile("(?i)\\s*(?:S(\\d+))?\\s*(?:E(\\d+))?.*");
    private static final Pattern XMLTV_NS = Pattern.compile("\\s*(\\d*)\\s*(?:/\\s*\\d+)?\\s*\\.\\s*(\\d*).*");

    private XmltvParser() {}

    /** Drops the byte order mark some guides start with, which the XML parser would reject. */
    public static Reader withoutByteOrderMark(Reader reader) throws IOException {
        PushbackReader pushback = new PushbackReader(reader, 1);
        int first = pushback.read();
        if (first != -1 && first != '﻿') pushback.unread(first);
        return pushback;
    }

    public static void parse(XmlPullParser xml, Sink sink) throws XmlPullParserException, IOException {
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.getEventType() != XmlPullParser.START_TAG || xml.getDepth() != 2) continue;
            if ("channel".equals(xml.getName())) {
                Channel channel = channel(xml);
                if (channel != null) sink.channel(channel);
            } else if ("programme".equals(xml.getName())) {
                Programme programme = programme(xml);
                if (programme != null) sink.programme(programme);
            } else {
                skip(xml);
            }
        }
    }

    private static Channel channel(XmlPullParser xml) throws XmlPullParserException, IOException {
        String id = xml.getAttributeValue(null, "id");
        String name = null;
        String logo = null;
        int depth = xml.getDepth();
        while (next(xml, depth)) {
            if (xml.getEventType() != XmlPullParser.START_TAG) continue;
            switch (xml.getName()) {
                case "display-name" -> {
                    String text = text(xml);
                    if (name == null) name = text;
                }
                case "icon" -> {
                    if (logo == null) logo = blankToNull(xml.getAttributeValue(null, "src"));
                    skip(xml);
                }
                default -> skip(xml);
            }
        }
        if (id == null || id.isBlank()) return null;
        return new Channel(id, name == null ? id : name, logo);
    }

    private static Programme programme(XmlPullParser xml) throws XmlPullParserException, IOException {
        String channel = xml.getAttributeValue(null, "channel");
        long start = time(xml.getAttributeValue(null, "start"));
        long stop = time(xml.getAttributeValue(null, "stop"));
        String title = null, subtitle = null, description = null, image = null, year = null, country = null, rating = null;
        int season = 0, episode = 0;
        boolean premiere = false;
        List<String> categories = new ArrayList<>();
        List<String> directors = new ArrayList<>();
        List<String> actors = new ArrayList<>();
        int depth = xml.getDepth();
        while (next(xml, depth)) {
            if (xml.getEventType() != XmlPullParser.START_TAG) continue;
            switch (xml.getName()) {
                case "title" -> {
                    String text = text(xml);
                    if (title == null) title = text;
                }
                case "sub-title" -> subtitle = first(subtitle, text(xml));
                case "desc" -> description = first(description, text(xml));
                case "category" -> {
                    String text = text(xml);
                    if (text != null && !categories.contains(text)) categories.add(text);
                }
                case "icon" -> {
                    if (image == null) image = blankToNull(xml.getAttributeValue(null, "src"));
                    skip(xml);
                }
                case "date" -> year = first(year, text(xml));
                case "country" -> country = first(country, text(xml));
                case "premiere" -> {
                    premiere = true;
                    skip(xml);
                }
                case "episode-num" -> {
                    int[] numbers = episode(xml.getAttributeValue(null, "system"), text(xml));
                    if (numbers != null && season == 0 && episode == 0) {
                        season = numbers[0];
                        episode = numbers[1];
                    }
                }
                case "rating" -> rating = first(rating, nestedText(xml, "value"));
                case "credits" -> credits(xml, directors, actors);
                default -> skip(xml);
            }
        }
        if (channel == null || title == null || start == Long.MIN_VALUE) return null;
        if (stop == Long.MIN_VALUE) stop = start; // Normalizing gives it the next programme's start.
        return new Programme(channel, start, stop, title, subtitle, description, List.copyOf(categories), image,
                season, episode, year, country, rating, premiere, List.copyOf(directors), List.copyOf(actors));
    }

    private static void credits(XmlPullParser xml, List<String> directors, List<String> actors)
            throws XmlPullParserException, IOException {
        int depth = xml.getDepth();
        while (next(xml, depth)) {
            if (xml.getEventType() != XmlPullParser.START_TAG) continue;
            String role = xml.getName();
            String name = text(xml);
            if (name == null) continue;
            if ("director".equals(role)) directors.add(name);
            else if ("actor".equals(role)) actors.add(name);
        }
    }

    /**
     * XMLTV times look like 20261212080000 +0000; seconds and the offset may be missing, and a time
     * without an offset is UTC. Returns epoch seconds, or {@link Long#MIN_VALUE} when unreadable.
     */
    static long time(String value) {
        if (value == null) return Long.MIN_VALUE;
        Matcher match = TIMESTAMP.matcher(value.trim());
        if (!match.matches()) return Long.MIN_VALUE;
        String digits = match.group(1).length() == 12 ? match.group(1) + "00" : match.group(1);
        try {
            ZoneOffset offset = match.group(2) == null ? ZoneOffset.UTC : ZoneOffset.of(
                    match.group(2).substring(0, 3) + ":" + match.group(2).substring(3));
            return LocalDateTime.parse(digits, TIME).toEpochSecond(offset);
        } catch (java.time.DateTimeException error) {
            return Long.MIN_VALUE;
        }
    }

    /**
     * Season and episode, from "S16 E2" (system onscreen) or "15.1.0/1" (system xmltv_ns, counted from 0).
     * Returns null when neither is given.
     */
    static int[] episode(String system, String value) {
        if (value == null) return null;
        Matcher match = ("xmltv_ns".equals(system) ? XMLTV_NS : ONSCREEN).matcher(value);
        if (!match.matches()) return null;
        int offset = "xmltv_ns".equals(system) ? 1 : 0;
        int season = number(match.group(1), offset);
        int episode = number(match.group(2), offset);
        return season == 0 && episode == 0 ? null : new int[]{season, episode};
    }

    private static int number(String digits, int offset) {
        if (digits == null || digits.isEmpty()) return 0;
        try {
            return Integer.parseInt(digits) + offset;
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    /** Advances inside the element opened at {@code depth}; false at its end tag. */
    private static boolean next(XmlPullParser xml, int depth) throws XmlPullParserException, IOException {
        int event = xml.next();
        return !(event == XmlPullParser.END_DOCUMENT || (event == XmlPullParser.END_TAG && xml.getDepth() == depth));
    }

    private static String text(XmlPullParser xml) throws XmlPullParserException, IOException {
        StringBuilder text = new StringBuilder();
        int depth = xml.getDepth();
        while (next(xml, depth)) {
            if (xml.getEventType() == XmlPullParser.TEXT) text.append(xml.getText());
        }
        return blankToNull(text.toString().trim());
    }

    private static String nestedText(XmlPullParser xml, String child) throws XmlPullParserException, IOException {
        String found = null;
        int depth = xml.getDepth();
        while (next(xml, depth)) {
            if (xml.getEventType() != XmlPullParser.START_TAG) continue;
            if (child.equals(xml.getName()) && found == null) found = text(xml);
            else skip(xml);
        }
        return found;
    }

    private static void skip(XmlPullParser xml) throws XmlPullParserException, IOException {
        int depth = xml.getDepth();
        while (next(xml, depth)) {
            // Consume the element's content.
        }
    }

    private static String first(String current, String candidate) {
        return current != null ? current : candidate;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
