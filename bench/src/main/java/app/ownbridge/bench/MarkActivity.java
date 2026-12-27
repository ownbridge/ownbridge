// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.os.Bundle;
import android.os.SystemClock;
import android.widget.EditText;
import android.widget.TextView;

import java.util.List;

import app.ownbridge.bench.Score.Mark;

/** Where the owner says of each made-up notification what he would want. The AIs are measured against this. */
public final class MarkActivity extends Page {
    private static final String[] NAMES = {"must see", "nice to see", "silent"};
    /** Right after a new one comes up, a tap was still meant for the one before. */
    private static final int TOO_SOON_MS = 500;

    private List<Lists.Item> items;
    private Marks marks;
    private int at;
    private long shownAt;
    private TextView progress;
    private TextView notification;
    private TextView current;
    private EditText field;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        items = material.list(Job.NOTIFICATIONS).items;
        marks = new Marks(this);
        at = firstOpen();
        progress = words("", 14);
        notification = words("", 18);
        notification.setMinLines(9);
        current = words("", 14);
        button("Must see", () -> mark(Mark.MUST_SEE));
        button("Nice to see", () -> mark(Mark.NICE_TO_SEE));
        button("Silent", () -> mark(Mark.SILENT));
        button("Back one", () -> go(at - 1));
        button("Next without a mark", () -> go(firstOpen()));
        words("\"Earlier\" is what the same app said before, in the last hours. An AI gives a step from 1 to 5. "
                + "Must see fits 4 or 5, nice to see 3 or 4, silent 1 or 2.", 14);
        words("Keep a copy", 18);
        button("Copy marks", () -> current.setText(ResultsActivity.copy(this, marks.asText(items))));
        field = field("Paste copied marks here", false);
        button("Put marks back", this::putBack);
        go(at);
    }

    private int firstOpen() {
        for (int i = 0; i < items.size(); i++) {
            if (marks.of(items.get(i)) == null) {
                return i;
            }
        }
        return items.size() - 1;
    }

    private void go(int next) {
        at = Math.max(0, Math.min(items.size() - 1, next));
        shownAt = SystemClock.uptimeMillis();
        Lists.Item item = items.get(at);
        progress.setText((at + 1) + " of " + items.size() + ". Marked: " + marks.all(items).size());
        notification.setText(item.planted().text);
        Mark mark = marks.of(item);
        current.setText(mark == null ? "No mark yet" : "Marked: " + NAMES[mark.ordinal()]);
    }

    private void mark(Mark mark) {
        if (SystemClock.uptimeMillis() - shownAt < TOO_SOON_MS) {
            return;
        }
        marks.set(items.get(at), mark);
        if (at == items.size() - 1) {
            go(firstOpen());
        } else {
            go(at + 1);
        }
    }

    private void putBack() {
        int count = marks.putBack(field.getText().toString(), items);
        field.setText("");
        go(firstOpen());
        current.setText("Put back: " + count);
    }
}
