// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.link;

/** What came of one slip. Only a clear "silent" is silent. Everything else means that the message shows. */
public final class Answer {
    private static final int LONGEST_REASON = 120;

    /** How it went. Sent by name between the two apps, so the order may change and the names may not. */
    public enum Outcome {
        ANSWERED,
        // Said by Comms.
        NO_KEY, KEY_UNREADABLE, KEY_REFUSED, NO_CREDIT, DAY_LIMIT, NO_NETWORK, TOO_SLOW, SERVICE_BUSY,
        ODD_ANSWER,
        // Said by either.
        TOO_MANY, OTHER_VERSION, FAULT,
        // Said by the core, about Comms.
        COMMS_MISSING, COMMS_NOT_OURS, NO_CONTACT, NO_ANSWER, TOO_LATE;

        /** A name from the other app. One that is not known is a fault. */
        static Outcome named(String name) {
            for (Outcome each : values()) {
                if (each.name().equals(name)) {
                    return each;
                }
            }
            return FAULT;
        }
    }

    public final Outcome outcome;
    public final boolean silent;
    /** Written by an AI that read a stranger's words, so it counts as a stranger's text. */
    public final String reason;
    /** What the server said if it was not a plain yes, such as 529. Else 0. */
    public final int httpStatus;

    private Answer(Outcome outcome, boolean silent, String reason, int httpStatus) {
        this.outcome = outcome;
        this.silent = silent && outcome == Outcome.ANSWERED;
        this.reason = PlainLine.withoutLinks(reason, LONGEST_REASON);
        this.httpStatus = httpStatus;
    }

    public static Answer judged(boolean silent, String reason) {
        return new Answer(Outcome.ANSWERED, silent, reason, 0);
    }

    public static Answer none(Outcome why) {
        return none(why, 0);
    }

    public static Answer none(Outcome why, int httpStatus) {
        return new Answer(why == Outcome.ANSWERED ? Outcome.FAULT : why, false, "", httpStatus);
    }

    static Answer from(String outcome, boolean silent, String reason, int httpStatus) {
        return new Answer(Outcome.named(outcome), silent, reason, httpStatus);
    }
}
