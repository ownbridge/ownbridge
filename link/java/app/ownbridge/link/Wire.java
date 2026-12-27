// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.link;

import android.os.Bundle;

/**
 * The form of what goes between the core and Comms. A message has its kind in {@code what}, its number in
 * {@code arg1} and this version in {@code arg2}. The reply has the same number.
 */
public final class Wire {
    public static final String CORE = "app.ownbridge";
    public static final String COMMS = "app.ownbridge.comms";
    public static final String SERVICE = COMMS + ".LinkService";

    /** Goes up with every change of the form. Two apps with another version do not talk, and all shows. */
    public static final int VERSION = 1;

    /** So long the core waits for an answer. Comms is done before that, or does not begin. */
    public static final long CORE_WAITS_MS = 25_000;

    /** Judge this slip. */
    public static final int ASK = 1;
    /** How are you, and may I have the ticket to your key page? */
    public static final int HOW_ARE_YOU = 2;
    /** The other side has another version. */
    public static final int NOT_MY_VERSION = 3;

    // Of a slip and an answer.
    private static final String APP = "app";
    private static final String TITLE = "title";
    private static final String LINE = "line";
    private static final String OUTCOME = "outcome";
    private static final String SILENT = "silent";
    private static final String REASON = "reason";
    private static final String HTTP = "http";

    // Of what Comms says about itself.
    public static final String KEY = "key";
    public static final String USED_TODAY = "used";
    public static final String MOST_A_DAY = "most";
    public static final String TICKET = "ticket";

    private Wire() {
    }

    public static Bundle pack(Slip slip) {
        Bundle packed = new Bundle();
        packed.putString(APP, slip.app);
        packed.putString(TITLE, slip.title);
        packed.putString(LINE, slip.line);
        return packed;
    }

    public static Slip slip(Bundle packed) {
        return new Slip(packed.getString(APP), packed.getString(TITLE), packed.getString(LINE));
    }

    public static Bundle pack(Answer answer) {
        Bundle packed = new Bundle();
        packed.putString(OUTCOME, answer.outcome.name());
        packed.putBoolean(SILENT, answer.silent);
        packed.putString(REASON, answer.reason);
        packed.putInt(HTTP, answer.httpStatus);
        return packed;
    }

    public static Answer answer(Bundle packed) {
        return Answer.from(packed.getString(OUTCOME), packed.getBoolean(SILENT, false),
                packed.getString(REASON), packed.getInt(HTTP, 0));
    }
}
