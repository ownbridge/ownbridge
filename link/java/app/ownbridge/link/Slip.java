// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.link;

/**
 * What the core hands to Comms to have judged. This is all that Comms ever gets to see, so whatever is not
 * in here cannot go online. In this version only the made-up one of the test is sent. What a real one
 * may hold is decided with the build that sends it, and then {@link Wire#VERSION} goes up.
 */
public final class Slip {
    static final int LONGEST_NAME = 80;
    static final int LONGEST_LINE = 300;

    public final String app;
    public final String title;
    public final String line;

    public Slip(String app, String title, String line) {
        this.app = PlainLine.of(app, LONGEST_NAME);
        this.title = PlainLine.of(title, LONGEST_NAME);
        this.line = PlainLine.of(line, LONGEST_LINE);
    }
}
