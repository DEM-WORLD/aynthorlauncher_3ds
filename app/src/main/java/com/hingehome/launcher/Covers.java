package com.hingehome.launcher;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The names of the covers of one console in the libretro thumbnails collection, and which of them belongs to a file. See tools/covers.py. */
final class Covers {
    private static final Pattern TAG = Pattern.compile("[\\[(]([^\\])]*)[\\])]"), SECOND = Pattern.compile("\\b(demo|beta|proto|kiosk|sample|hack|pirate|unl|alt|taiwan|korea|china|virtual console|rev|reprint|collection)\\b");
    private static final String[][] REGION = {{"usa", "us", "u", "ntsc", "ntsc-u", "america"}, {"world", "w"}, {"europe", "eu", "e", "pal", "eur"}, {"australia", "a"}, {"japan", "jp", "j", "jpn", "ntsc-j"}};
    /** Repository and version, as part of an address. */
    final String home;
    private final Map<String, List<String>> by = new HashMap<>();
    private final Map<String, String> ids = new HashMap<>(), names = new HashMap<>();

    Covers(Reader in) throws IOException {
        BufferedReader r = new BufferedReader(in);
        home = r.readLine();
        for (String l; (l = r.readLine()) != null; ) {
            if (home.startsWith("https:")) {                            // Switch games: number, picture, name
                String[] c = l.split("\t", 3);
                if (c.length < 3) continue;
                ids.put(c[0], c[1]);
                String k = key(c[2]);
                if (!names.containsKey(k)) names.put(k, c[1]);
                continue;
            }
            String k = key(l);
            List<String> v = by.get(k);
            if (v == null) by.put(k, v = new ArrayList<>(2));
            v.add(l);
        }
    }

    /** What is left of a title once spelling differences are gone: accents, signs, "The", "and", "Version", what is in brackets. */
    static String key(String name) {
        String t = Normalizer.normalize(TAG.matcher(name).replaceAll(" "), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("['\u2019\u2122\u00ae\u00a9]", "");
        String k = t.replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\b(the|a|an|and|version)\\b", "").replace(" ", "");
        return k.isEmpty() ? t.replaceAll("\\s+", "") : k;
    }

    private static int regions(String name) {
        int b = 0;
        for (Matcher m = TAG.matcher(name); m.find(); )
            for (String w : m.group(1).toLowerCase(Locale.ROOT).split("\\s*,\\s*"))
                for (int i = 0; i < REGION.length; i++) for (String x : REGION[i]) if (x.equals(w)) b |= 1 << i;
        return b;
    }

    /** The cover for a file, or null. Only the same title counts: no cover is better than a wrong one. */
    String find(String file, String shown, String id) {
        if (home.startsWith("https:")) {
            String p = ids.get(id);
            if (p == null) p = names.get(key(file));
            return p != null ? p : names.get(key(shown));
        }
        List<String> l = null;
        String[] tries = {file, file.replaceFirst("^[0-9]{3,5}\\s*[-_.]\\s*", ""), shown};
        for (int i = 0; i < tries.length && l == null; i++) l = by.get(key(tries[i]));
        if (l == null) return null;
        int mine = regions(file), top = Integer.MIN_VALUE;
        String best = null, low = file.toLowerCase(Locale.ROOT);
        for (String n : l) {
            int r = regions(n), s = -n.length() / 8;
            if (n.toLowerCase(Locale.ROOT).equals(low)) s += 1000;
            if ((r & mine) != 0) s += 200;
            for (int i = 0; i < REGION.length; i++) if ((r & 1 << i) != 0) { s += 100 - 18 * i; break; }
            for (Matcher m = SECOND.matcher(n.toLowerCase(Locale.ROOT)); m.find(); ) if (!low.contains(m.group())) s -= 60;
            if (s > top) { top = s; best = n; }
        }
        return best;
    }
}
