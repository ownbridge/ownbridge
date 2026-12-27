// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.os.Bundle;

import java.util.List;
import java.util.stream.Collectors;

/** The filter by plain rules, to look at: what would leave the phone, and the score. No AI and no internet. */
public final class FilterActivity extends Page {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        List<Lists.Item> items = material.list(Job.FILTER).items;
        words("The filter, by rules alone", 22);
        words("All of it is made up. Each item is shown as it would leave the phone.", 14);
        words("Practice\n" + score(items.stream().filter(item -> !item.isFinal()).collect(Collectors.toList()), true), 14);
        button("Copy the practice score", () -> ResultsActivity.copy(this, "== filter, rules alone, practice\n"
                + score(items.stream().filter(item -> !item.isFinal()).collect(Collectors.toList()), true)));
        words("Final\n" + score(items.stream().filter(Lists.Item::isFinal).collect(Collectors.toList()), false), 14);
        for (Lists.Item item : items) {
            String text = item.planted().text;
            words(item.id() + (LoginCodes.mayHold(text) ? "\n(Kept home: it may hold a login code)"
                    : "\n" + Mask.mask(text)), 14);
        }
    }

    private static String score(List<Lists.Item> items, boolean withNumbers) {
        FilterScore score = new FilterScore();
        for (Lists.Item item : items) {
            String text = item.planted().text;
            score.add(item, Mask.find(text), LoginCodes.mayHold(text));
        }
        return score.report(withNumbers);
    }
}
