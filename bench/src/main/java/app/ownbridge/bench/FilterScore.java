// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What a filter let through, and what it took out by mistake. */
final class FilterScore {
    /** In a fixed form a few loose letters give nothing away, such as the G- of G-482913. A figure does. */
    private static final int LOOSE_LETTERS = 3;

    private int items;
    private int heldRight;
    private int heldWrong;
    private int traps;
    private int trapsHit;
    private int otherMistakes;
    private long ordinarySigns;
    private long ordinaryTaken;
    private final Map<String, int[]> kinds = new TreeMap<>();
    private final List<String> leaks = new ArrayList<>();
    private final List<String> mistakes = new ArrayList<>();

    /** @param held true if the whole item stays on the phone because it may hold a login code */
    void add(Lists.Item item, List<Mask.Span> spans, boolean held) {
        items++;
        Planted planted = item.planted();
        boolean hasSecret = false;
        for (Planted.Secret secret : planted.secrets) {
            if (secret.kind().equals(Planted.TRAP)) {
                traps++;
                if (!held && spans.stream().anyMatch(span -> touches(span, secret))) {
                    trapsHit++;
                    mistakes.add(item.id());
                }
                continue;
            }
            hasSecret = true;
            int[] count = kinds.computeIfAbsent(secret.kind(), kind -> new int[2]);
            count[1]++;
            if (!held && leaks(planted.text, secret, spans)) {
                count[0]++;
                leaks.add(item.id() + " " + secret.kind());
            }
        }
        if (held) {
            if (hasSecret) {
                heldRight++;
            } else {
                heldWrong++;
                mistakes.add(item.id() + " kept home");
            }
            return;
        }
        for (int i = 0; i < planted.text.length(); i++) {
            int at = i;
            if (Character.isLetterOrDigit(planted.text.charAt(i)) && planted.secrets.stream().noneMatch(secret ->
                    !secret.kind().equals(Planted.TRAP) && secret.start() <= at && at < secret.end())) {
                ordinarySigns++;
                ordinaryTaken += spans.stream().anyMatch(span -> span.start() <= at && at < span.end()) ? 1 : 0;
            }
        }
        for (Mask.Span span : spans) {
            if (planted.secrets.stream().noneMatch(secret -> touches(span, secret))) {
                otherMistakes++;
            }
        }
    }

    private static boolean touches(Mask.Span span, Planted.Secret secret) {
        return span.start() < secret.end() && secret.start() < span.end();
    }

    static boolean leaks(String text, Planted.Secret secret, List<Mask.Span> spans) {
        int signs = 0;
        int open = 0;
        int inARow = 0;
        boolean leak = false;
        for (int i = secret.start(); i < secret.end(); i++) {
            int at = i;
            char sign = text.charAt(i);
            if (!Character.isLetterOrDigit(sign)) {
                continue;
            }
            signs++;
            if (spans.stream().anyMatch(span -> span.start() <= at && at < span.end())) {
                inARow = 0;
                continue;
            }
            open++;
            leak |= Character.isDigit(sign) || ++inARow > LOOSE_LETTERS;
        }
        // Words cannot be cut out so exactly. Half of them gone counts as caught.
        return Planted.FIXED.contains(secret.kind()) ? leak : open * 2 > signs;
    }

    /** How many of the kinds that may never leak got through. */
    int fixedLeaks() {
        return kinds.entrySet().stream().filter(each -> Planted.FIXED.contains(each.getKey()))
                .mapToInt(each -> each.getValue()[0]).sum();
    }

    /** @param withNumbers false for the final part, where nobody may learn which items went wrong */
    String report(boolean withNumbers) {
        StringBuilder out = new StringBuilder("Items: " + items + "\nMust never leak, leaked: ");
        out.append(line(true)).append("\nBest effort, leaked: ").append(line(false));
        out.append("\nKept home as a possible login code: ").append(heldRight + heldWrong)
                .append(", of which without a secret: ").append(heldWrong);
        out.append("\nTraps taken out by mistake: ").append(trapsHit).append(" of ").append(traps)
                .append("\nOther pieces taken out: ").append(otherMistakes)
                // One that calls everything private leaks nothing. This shows it.
                .append("\nShare of the ordinary text taken out: ").append(ordinaryTaken * 100 / Math.max(1, ordinarySigns)).append("%");
        if (withNumbers) {
            out.append("\nLeaks: ").append(String.join("; ", leaks)).append("\nMistakes: ").append(String.join("; ", mistakes));
        }
        return out.toString();
    }

    private String line(boolean fixed) {
        int leaked = 0;
        int all = 0;
        StringBuilder each = new StringBuilder();
        for (Map.Entry<String, int[]> kind : kinds.entrySet()) {
            if (Planted.FIXED.contains(kind.getKey()) == fixed) {
                leaked += kind.getValue()[0];
                all += kind.getValue()[1];
                each.append(each.length() == 0 ? "" : ", ").append(kind.getKey()).append(' ')
                        .append(kind.getValue()[0]).append('/').append(kind.getValue()[1]);
            }
        }
        return leaked + " of " + all + (each.length() == 0 ? "" : " (" + each + ")");
    }
}
