// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes out what may not leave the phone, by plain rules and without AI: numbers, codes, links, addresses.
 * It would rather take out too much. What has no fixed form, such as a word about someone's health, it cannot see.
 * Plain Java, and meant to move to OwnBridge itself. It does not replace LoginCodes: a message that may hold a
 * login code is not sent at all.
 */
final class Mask {
    /** A piece of the text that goes, from start up to end, and what stands there instead. */
    record Span(int start, int end, String instead) { }

    private record Rule(Pattern pattern, int group, String instead, boolean withCapitals) { }

    /** What people put between the figures of one number. At most three, so a new sentence ends it. */
    private static final String GAP = "[ .\\-/()_\\n\u00B7]{0,3}";
    private static final String MONTH = "(?:jan|feb|mar|maart|mrt|apr|abr|may|mei|mayo|maio|jun|jul|aug|ago|sep|set|okt|oct|out|"
            + "nov|dec|dez|dic|ene|fev)[a-z]{0,10}\\.?";
    /** Letters and figures together in one word, such as 7k2p. */
    private static final String MIXED = "(?=[a-z]{0,40}[0-9])(?=[0-9]{0,40}[a-z])[a-z0-9]";

    // A stranger can write anything, also a text made to keep us busy. So everything that repeats has a limit or
    // cannot go back, and no sign can be read in two ways. MaskTest and the phone test try it with long odd texts.
    private static final List<Rule> RULES = List.of(
            // Links first, or the rules below would leave pieces of them.
            small("(?:https?|(?<![a-z0-9+.\\-])[a-z][a-z0-9+.\\-]*+)://\\S+", "[link]"),
            small("(?<![a-z0-9@])www\\.\\S+", "[link]"),
            small("(?<![a-z0-9@.\\-])[a-z0-9\\-]{1,63}(?:\\.[a-z0-9\\-]{1,63}){0,6}\\.[a-z]{2,20}/\\S*", "[link]"),
            small("[^\\s@<>()\\[\\]:;,\"]{1,64}@[a-z0-9.\\-]{1,100}\\.[a-z]{2,20}", "[address]"),

            // Dates of birth and other full dates with the month in letters.
            small("(?<![0-9])[0-9]{1,2}(?:st|nd|rd|th|e|\\.)?(?: of| de)? " + MONTH + "(?: de| del)?,? (?:19|20)[0-9]{2}", "[date]"),
            small("(?<![a-z])" + MONTH + " [0-9]{1,2}(?:st|nd|rd|th)?,? (?:19|20)[0-9]{2}", "[date]"),

            // Street with a number, in Dutch and English, and postcodes of both.
            capitals("(?<![\\p{L}0-9])(?:\\p{Lu}[\\p{L}'.]{0,30}[ -]){0,3}[\\p{L}']{0,30}(?:straat|laan|weg|plein|gracht|kade|singel|dijk|"
                    + "hof|pad|steeg) [0-9]{1,5}(?: ?[a-zA-Z](?![a-zA-Z]))?(?:-[0-9a-zA-Z]{1,4})?", "[address]"),
            capitals("\\b[0-9]{1,5}[a-zA-Z]? (?:\\p{Lu}[\\p{L}'.\\-]{0,30} ){1,3}(?:Street|Road|Lane|Avenue|Close|Drive|Way|"
                    + "Terrace|Gardens|Square|Court|St|Rd|Ave)\\b", "[address]"),
            capitals("(?<![0-9A-Za-z])[1-9][0-9]{3} ?[A-Z]{2}(?![A-Za-z0-9])", "[address]"),
            capitals("(?<![0-9A-Za-z])[A-Z]{1,2}[0-9][0-9A-Z]? ?[0-9][A-Z]{2}(?![A-Za-z0-9])", "[address]"),

            // The word after "password is", in a few languages. Best effort: people say it in many ways.
            new Rule(Pattern.compile("(?<![a-z])(?:password|passphrase|passcode|passwort|wachtwoord|contrasena|senha|ww|pw|pwd)"
                    + "(?: (?!is |es |ist |to |naar )[a-z0-9\\-]{1,30}){0,4}? ?(?:[:=]| is[: ]| es[: ]| ist[: ]| e[: ]| to[: ]| naar[: ]) ?[\"'\u201C\u2018]?"
                    + "([^\\s\"'\u201D\u2019]+)"), 1, "[password]", false),

            // Bank accounts written in groups. The second group can be the letters of the bank.
            small("(?<![a-z0-9])[a-z]{2}[0-9]{2}[ .\\-\\n][a-z0-9]{4}(?:[ .\\-\\n](?=[a-z]*[0-9])[a-z0-9]{1,4}){1,8}(?![a-z0-9])",
                    "[number]"),
            // Keys and codes. First the ones in pieces, then single words.
            capitals("(?<![A-Za-z0-9])(?=[0-9\\-]{0,40}[A-Z])(?:[A-Z0-9]{4,8}-){2,12}[A-Z0-9]{4,8}(?![A-Za-z0-9])", "[code]"),
            small("(?<![a-z0-9])(?=[a-z0-9])(?=[a-z0-9_\\-.+/=]{0,200}?(?<![a-z0-9])" + MIXED + "{4})[a-z0-9]++(?:[_\\-.+/=]+[a-z0-9]+)*+=*", "[code]"),
            small("(?<![a-z0-9])" + MIXED + "{2,6}(?:[ \\-](?=[a-z]*[0-9])[a-z0-9]{2,6}(?![a-z0-9]))++", "[code]"),
            capitals("(?<![A-Za-z0-9_+/\\-])(?=[A-Za-z0-9_+/\\-]{0,200}[a-z][A-Z])(?=[A-Za-z0-9_+/\\-]{0,200}[A-Z][a-z]{0,10}[A-Z])"
                    + "[A-Za-z0-9_+/\\-]{16,}=*", "[code]"),
            // Three figures only count right after a word for it.
            new Rule(Pattern.compile("(?<![a-z])(?:cvv|cvc|cvc2|cvv2|pin|pincode|code)[^a-z0-9]{0,4}(?:is )?([0-9]{3,})(?![0-9])"),
                    1, "[number]", false),
            // Four or more figures, whatever stands between them.
            small("\\+?\\(?[0-9](?:" + GAP + "[0-9]){3,}+", "[number]"));

    private Mask() {
    }

    private static Rule small(String pattern, String instead) {
        return new Rule(Pattern.compile(pattern), 0, instead, false);
    }

    private static Rule capitals(String pattern, String instead) {
        return new Rule(Pattern.compile(pattern), 0, instead, true);
    }

    static String mask(String text) {
        return apply(text, find(text));
    }

    /** What must go, in order, without overlaps. */
    static List<Span> find(String text) {
        Cleaned cleaned = new Cleaned(text);
        List<Span> found = new ArrayList<>();
        for (Rule rule : RULES) {
            Matcher match = rule.pattern().matcher(rule.withCapitals() ? cleaned.plain : cleaned.small);
            while (match.find()) {
                int start = match.start(rule.group());
                int end = match.end(rule.group());
                if (end > start) {
                    found.add(new Span(cleaned.starts.get(start), cleaned.ends.get(end - 1), rule.instead()));
                }
            }
        }
        return merge(found);
    }

    /** Puts spans in order. Where two overlap they become one, with the words of the one that starts first. */
    static List<Span> merge(List<Span> spans) {
        List<Span> sorted = new ArrayList<>(spans);
        sorted.sort((a, b) -> a.start() != b.start() ? Integer.compare(a.start(), b.start()) : Integer.compare(b.end(), a.end()));
        List<Span> merged = new ArrayList<>();
        for (Span next : sorted) {
            Span last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (last != null && next.start() < last.end()) {
                merged.set(merged.size() - 1, new Span(last.start(), Math.max(last.end(), next.end()), last.instead()));
            } else {
                merged.add(next);
            }
        }
        return merged;
    }

    /** The text with the spans replaced. They must be in order and without overlaps. */
    static String apply(String text, List<Span> spans) {
        StringBuilder masked = new StringBuilder();
        int from = 0;
        for (Span span : spans) {
            masked.append(text, from, span.start()).append(span.instead());
            from = span.end();
        }
        return masked.append(text.substring(from)).toString();
    }

    /**
     * The text as the rules read it: plain figures, dashes and spaces, no accents, and none of the signs that nobody
     * can see. Each sign remembers which piece of the real text it came from.
     */
    private static final class Cleaned {
        final String plain;
        final String small;
        final List<Integer> starts = new ArrayList<>();
        final List<Integer> ends = new ArrayList<>();

        Cleaned(String text) {
            StringBuilder all = new StringBuilder();
            for (int at = 0; at < text.length(); ) {
                int sign = text.codePointAt(at);
                int next = at + Character.charCount(sign);
                String clean = clean(sign);
                for (int i = 0; i < clean.length(); i++) {
                    starts.add(at);
                    ends.add(next);
                }
                if (clean.isEmpty() && !ends.isEmpty()) {
                    ends.set(ends.size() - 1, next); // An accent or the like goes with the sign before it.
                }
                all.append(clean);
                at = next;
            }
            plain = all.toString();
            StringBuilder lower = new StringBuilder(plain.length());
            for (int i = 0; i < plain.length(); i++) { // One by one, so the places stay the same.
                lower.append(Character.toLowerCase(plain.charAt(i)));
            }
            small = lower.toString();
        }

        private static String clean(int sign) {
            StringBuilder clean = new StringBuilder();
            Normalizer.normalize(new String(Character.toChars(sign)), Normalizer.Form.NFKD).codePoints().forEach(each -> {
                int kind = Character.getType(each);
                if (kind == Character.DECIMAL_DIGIT_NUMBER) {
                    clean.append(Character.digit(each, 10));
                } else if (kind == Character.DASH_PUNCTUATION || each == 0x2212) { // And the minus sign.
                    clean.append('-');
                } else if (kind == Character.SPACE_SEPARATOR || each == '\t') {
                    clean.append(' ');
                } else if (kind != Character.NON_SPACING_MARK && kind != Character.ENCLOSING_MARK && kind != Character.FORMAT && each != '\r') {
                    clean.appendCodePoint(each);
                }
            });
            return clean.toString();
        }
    }
}
