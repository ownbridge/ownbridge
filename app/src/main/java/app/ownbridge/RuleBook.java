// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.io.IOException;
import java.util.Arrays;

/**
 * Where the {@link GuardianRules} and the {@link OwnerLists} are kept: in the guarded settings, so that an old
 * copy put back is noticed. As long as nobody knows what the owner decided there are no rules at all, not
 * even empty ones. Then nothing may be hidden, and no words may be logged.
 *
 * <p>Up to 0.3.96 the list of apps to leave out was a record of its own. It is moved here once: written,
 * read back, and only then removed. If that is cut short, the old list still counts, and the next start
 * does it again. It counts only as long as there never were guarded settings, so a copy of it that is put
 * back later changes nothing.
 *
 * <p>A key store that does not answer for a moment is not the same as rules that are lost. So that is never
 * remembered as an answer: it throws, and the next one to ask looks again. A file that could not be read
 * once looks like one that is damaged. So nothing is ever started again without a fresh look, and whoever
 * uses this looks again now and then as long as the rules are not known.
 *
 * <p>Plain Java. For one thread.
 */
final class RuleBook {
    /** The name of the rules among the guarded settings. */
    static final String RULES = "guardian.rules";
    /** The name of the owner's two lists among the guarded settings. */
    static final String LISTS = "guardian.lists";
    /** The name of the switch for clearing among the guarded settings. */
    static final String CLEARING = "guardian.clearing";
    /** The record that the list of apps to leave out had up to 0.3.96. */
    static final String OLD_LIST = "log.choices";

    static final int TRIES_BEFORE_WIPING = 3;
    private static final long PAUSE_MS = 200;
    private static final String NOT_TRUSTED_WORDS =
            "The Guardian's rules cannot be trusted. Open Settings, Storage to look at them";

    enum State {
        KNOWN,
        /** There were rules, and they are gone or cannot be read. The owner has to start them again. */
        LOST,
        /** What is there may be an old copy. The owner has to settle that on the Storage page first. */
        NOT_TRUSTED,
        /** Nobody has been able to look since something went wrong or changed. */
        LOOK_AGAIN,
        /** Only for {@link #standing}: the rules are known, but the owner's lists cannot be read. */
        LISTS_LOST
    }

    private final Records records;
    private final GuardedRecords guarded;
    /** There is nothing else in the store, so that there are no rules yet means nothing. */
    private final boolean storeIsNew;
    private State state = State.LOOK_AGAIN;
    private GuardianRules rules;
    /** Null if they are not known. */
    private OwnerLists lists;
    /** Off if it is not known. */
    private Clearing clearing = Clearing.OFF;
    /** False if there are no rules in the store yet, not even empty ones. */
    private boolean kept;
    /** The old list is there and could not be read. That can be damage, or one bad moment. */
    private boolean oldListUnread;
    /** The old list was read well before, so if it cannot be read now it is not damaged. */
    private boolean oldListWasGood;
    /** They still have to be moved out of the old list. */
    private boolean toBeMoved;

    /** Throws if the store cannot say how things stand right now. */
    RuleBook(Records records, GuardedRecords guarded, boolean storeIsNew) throws StoreException {
        this.records = records;
        this.guarded = guarded;
        this.storeIsNew = storeIsNew;
        lookIfNeeded();
    }

    State state() {
        return state;
    }

    /** The rules, or null if they are not known. */
    GuardianRules rules() {
        return rules;
    }

    /** The owner's lists, or null if they are not known. Not known are they also if the rules are not. */
    OwnerLists lists() {
        return lists;
    }

    /** What the owner chose about clearing. Off if it is not known, or if it makes no sense to this OwnBridge. */
    Clearing clearing() {
        return clearing;
    }

    /** The rules are known, but there are lists that make no sense to this OwnBridge. They may be from a newer one. */
    boolean listsAreLost() {
        return state == State.KNOWN && lists == null;
    }

    /** How the rules and the lists stand together, to tell the owner. */
    State standing() {
        return listsAreLost() ? State.LISTS_LOST : state;
    }

    /** Something else changed the guarded settings, so what is known here no longer counts. */
    void lookAgain() {
        state = State.LOOK_AGAIN;
        rules = null;
        lists = null;
        clearing = Clearing.OFF;
    }

    /** Looks how things stand if that is not known. Throws if it still cannot be told. */
    void lookIfNeeded() throws StoreException {
        if (state != State.LOOK_AGAIN) {
            return;
        }
        look();
        if (toBeMoved) {
            try {
                save(rules);
            } catch (StoreException notNow) {
                // The old list is still there and still counts, unless save() found that nobody can tell.
                lookIfNeededWithoutMoving();
            }
        }
    }

    /** That the rules are not known may have passed. If they are known, nothing happens. */
    void lookAgainUnlessKnown() {
        if (state != State.KNOWN) {
            lookAgain();
        }
    }

    /** Tries again to move the old list, if the phone was too full for it before. */
    void finishTheMove() throws StoreException {
        lookIfNeeded();
        if (toBeMoved) {
            save(rules);
        }
    }

    void change(GuardianRules next) throws StoreException {
        lookIfNeeded();
        if (state != State.KNOWN) {
            throw new StoreException(state == State.NOT_TRUSTED ? NOT_TRUSTED_WORDS
                    : "The Guardian's rules cannot be read");
        }
        save(next);
    }

    void changeLists(OwnerLists next) throws StoreException {
        lookIfNeeded();
        if (state != State.KNOWN || lists == null) {
            throw new StoreException("Your lists cannot be read");
        }
        saveLists(next);
    }

    /**
     * Nothing of an app that is left out stays on the lists, as the names of its chats are among them. That is done
     * when it is left out, but it can be cut short, and an older version does not do it.
     */
    void takeLeftOutAppsOffLists() throws StoreException {
        lookIfNeeded();
        if (state != State.KNOWN || lists == null) {
            return;
        }
        OwnerLists next = lists;
        for (String app : rules.leftOutApps()) {
            next = next.withoutApp(app);
        }
        if (next != lists) {
            saveLists(next);
        }
    }

    /** Switches clearing on or off. If this throws, the same goes as for {@link #save}. */
    void changeClearing(Clearing next) throws StoreException {
        lookIfNeeded();
        if (state != State.KNOWN) {
            throw new StoreException(state == State.NOT_TRUSTED ? NOT_TRUSTED_WORDS
                    : "The Guardian's rules cannot be read");
        }
        if (next.on && !next.worksWith(lists)) {
            throw new StoreException(lists == null ? "Your lists cannot be read" : "Your white list is empty");
        }
        // With something else among the guarded settings, rules that are not there yet would look lost.
        finishTheMove();
        keep();
        StoreException trouble = null;
        try {
            guarded.put(CLEARING, next.bytes());
        } catch (StoreException failed) {
            trouble = failed;
        }
        try {
            look();
        } catch (StoreException noAnswer) {
            throw trouble != null ? trouble : noAnswer;
        }
        if (state != State.KNOWN || !Arrays.equals(next.bytes(), clearing.bytes())) {
            throw trouble != null ? trouble : new StoreException("The switch for clearing was not saved");
        }
    }

    /** The owner starts again with empty lists, because they cannot be read. The rules stay. */
    void startListsAgain() throws StoreException {
        lookAgain();
        lookIfNeeded();
        if (listsAreLost()) {
            saveLists(OwnerLists.NONE);
        }
    }

    /** If this throws, the same goes as for {@link #save}. */
    private void saveLists(OwnerLists next) throws StoreException {
        // With something else among the guarded settings, rules that are not there yet would look lost.
        finishTheMove();
        keep();
        // A white list that becomes empty may be an accident, and with clearing on nothing would ring any more. First,
        // so that it is never on with a list that is lost.
        if (clearing.on && next.white().isEmpty() && (lists == null || !lists.white().isEmpty())) {
            changeClearing(Clearing.OFF);
        }
        byte[] bytes = next.bytes();
        StoreException trouble = null;
        try {
            guarded.put(LISTS, bytes);
        } catch (StoreException failed) {
            trouble = failed;
        }
        try {
            look();
        } catch (StoreException noAnswer) {
            throw trouble != null ? trouble : noAnswer;
        }
        if (state != State.KNOWN || lists == null || !Arrays.equals(bytes, lists.bytes())) {
            throw trouble != null ? trouble : new StoreException("Your lists were not saved");
        }
    }

    /**
     * The owner starts again without any rules. Does nothing if the rules are known after all. This cannot be
     * undone, so what was found before does not count, and a file that cannot be read gets more than one try.
     */
    void startAgain() throws StoreException {
        for (int tries = 0; tries < TRIES_BEFORE_WIPING; tries++) {
            if (tries > 0) {
                pause();
            }
            lookAgain();
            lookIfNeeded();
            if (!oldListUnread) {
                break;
            }
        }
        if (state == State.NOT_TRUSTED) {
            // Not left to the guarded settings: by now they may be read again, and then good rules would go.
            throw new StoreException(NOT_TRUSTED_WORDS);
        }
        if (state == State.LOST) {
            if (oldListUnread && oldListWasGood) {
                throw new StoreException("The Guardian's rules cannot be read right now. Try again");
            }
            save(GuardianRules.NONE);
            if (clearing.on) { // It was chosen with other rules.
                changeClearing(Clearing.OFF);
            }
        }
    }

    private static void pause() throws StoreException {
        try {
            Thread.sleep(PAUSE_MS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new StoreException("Starting again was interrupted", stopped);
        }
    }

    /** Before anything else goes in the store. Without this, new rules would later look like lost ones. */
    void keep() throws StoreException {
        lookIfNeeded();
        if (state == State.KNOWN && !kept) {
            save(rules);
        }
    }

    // ---- Inside ---------------------------------------------------------------------------

    private void lookIfNeededWithoutMoving() throws StoreException {
        if (state == State.LOOK_AGAIN) {
            look();
        }
    }

    /**
     * Looks how things stand. The owner's rules stay as they are, but three things can be written: the guarded
     * settings finish a change that was cut short, the old list goes once the rules are safely in their new
     * place, and rules that are lost get a mark.
     */
    private void look() throws StoreException {
        lookAgain();
        oldListUnread = false;
        toBeMoved = false;
        kept = false;
        GuardedRecords.Standing standing = guarded.standing();
        if (!standing.trusted()) {
            state = State.NOT_TRUSTED;
            return;
        }
        byte[] saved = guarded.get(RULES);
        byte[] savedLists = guarded.get(LISTS);
        byte[] savedClearing = guarded.get(CLEARING);
        if (saved != null) {
            try {
                know(GuardianRules.read(saved), true);
                lists = readLists(savedLists);
                clearing = readClearing(savedClearing);
                oldListWasGood = false; // It is of no use any more.
                removeOldList();
            } catch (IOException fromANewerOne) {
                state = State.LOST;
            }
        } else if (standing.state == GuardedRecords.State.EMPTY) {
            lookAtOldList();
        } else {
            state = State.LOST; // The owner started the guarded settings again, on the Storage page.
        }
    }

    /** Null if they make no sense here. That is no reason to give up the rules, but the owner must know. */
    private static OwnerLists readLists(byte[] saved) {
        try {
            return saved == null ? OwnerLists.NONE : OwnerLists.read(saved);
        } catch (IOException fromANewerOne) {
            return null;
        }
    }

    /** In doubt it is off, and then everything rings. */
    private static Clearing readClearing(byte[] saved) {
        try {
            return saved == null ? Clearing.OFF : Clearing.read(saved);
        } catch (IOException fromANewerOne) {
            return Clearing.OFF;
        }
    }

    private void lookAtOldList() {
        byte[] old;
        try {
            old = records.get(OLD_LIST);
        } catch (StoreException unread) {
            oldListUnread = true;
            state = State.LOST;
            return;
        }
        try {
            if (old != null) {
                know(GuardianRules.fromOldList(old), true);
                toBeMoved = true;
                oldListWasGood = true;
            } else if (storeIsNew) {
                know(GuardianRules.NONE, false);
            } else {
                state = State.LOST;
                // A mark that will not read as a list. Otherwise it would look as if there never was one,
                // once the rest of the store is empty too.
                records.put(OLD_LIST, new byte[0]);
            }
        } catch (StoreException | IOException broken) {
            state = State.LOST;
        }
    }

    private void know(GuardianRules found, boolean inTheStore) {
        rules = found;
        lists = OwnerLists.NONE; // Until somebody finds others.
        kept = inTheStore;
        state = State.KNOWN;
    }

    /**
     * If this throws, the rules are what they were, or nobody knows and the next one to ask looks again.
     * A change can be saved although saving said that it failed, so the store has the last word.
     */
    private void save(GuardianRules next) throws StoreException {
        byte[] bytes = next.bytes();
        StoreException trouble = null;
        try {
            guarded.put(RULES, bytes);
        } catch (StoreException failed) {
            trouble = failed;
        }
        try {
            look();
        } catch (StoreException noAnswer) {
            throw trouble != null ? trouble : noAnswer;
        }
        if (state != State.KNOWN || toBeMoved || !Arrays.equals(bytes, rules.bytes())) {
            throw trouble != null ? trouble : new StoreException("The Guardian's rules were not saved");
        }
    }

    /** It is of no use any more, and does no harm if it stays. The next start tries again. */
    private void removeOldList() {
        try {
            records.remove(OLD_LIST);
        } catch (StoreException later) {
            // Guarded settings go before it.
        }
    }
}
