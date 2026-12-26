// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.SparseArray;

import java.util.function.Consumer;

import app.ownbridge.link.Answer;
import app.ownbridge.link.Answer.Outcome;
import app.ownbridge.link.SameOwner;
import app.ownbridge.link.Slip;
import app.ownbridge.link.Wire;

/**
 * The core's end of the link with Comms, the small app that goes online for it. The core itself has no
 * internet. It connects when there is something to ask, and lets go when nothing waits any more.
 *
 * <p>All of it is done on a thread of its own, so it can never hold up the Guardian or the home screen, and no
 * fault in it gets out. Every question ends in one answer: from Comms, or why there is none.
 *
 * <p>In this version the only slip that can be sent is the made-up one of {@link #test}. There is no way in
 * here for a real notification.
 */
final class CommsLink {
    static final int MOST_WAITING = 20;
    /** Longer than Comms takes at most, so its own words about what went wrong come first. */
    static final long WAIT_MS = 25_000;

    /** What Comms says about itself, or why it says nothing. */
    static final class Status {
        final Outcome outcome;
        /** NONE, KEPT or UNREADABLE. Empty if it did not answer. */
        final String key;
        final int usedToday;
        final int mostADay;
        /** Opens its key page. Null if it did not come from Comms itself. */
        final PendingIntent ticket;

        private Status(Outcome outcome, String key, int usedToday, int mostADay, PendingIntent ticket) {
            this.outcome = outcome;
            this.key = key;
            this.usedToday = usedToday;
            this.mostADay = mostADay;
            this.ticket = ticket;
        }
    }

    /** One question on its way. Exactly one of the two is called, once. */
    private abstract static class Waiting {
        final int what;
        final Bundle data;
        final long askedAt = SystemClock.elapsedRealtime(); // This clock also runs while the phone sleeps.
        boolean sent;

        Waiting(int what, Bundle data) {
            this.what = what;
            this.data = data;
        }

        abstract void answered(Bundle reply);

        abstract void failed(Outcome why);
    }

    private static final Handler WORK = startThread();
    private static final Messenger REPLIES = new Messenger(new Handler(WORK.getLooper(), message -> {
        carefully(() -> take(message));
        return true;
    }));

    // Only for the link's own thread.
    private static final SparseArray<Waiting> WAITING = new SparseArray<>();
    private static Context app;
    private static ServiceConnection connection;
    private static Messenger comms;
    private static int lastNumber;

    private CommsLink() {
    }

    /** Sends one made-up notification to be judged. The answer comes on the link's own thread. */
    static void test(Context context, Consumer<Answer> done) {
        Slip madeUp = new Slip(context.getString(R.string.comms_test_app),
                context.getString(R.string.comms_test_title), context.getString(R.string.comms_test_line));
        ask(context, new Waiting(Wire.ASK, Wire.pack(madeUp)) {
            @Override
            void answered(Bundle reply) {
                done.accept(Wire.answer(reply));
            }

            @Override
            void failed(Outcome why) {
                done.accept(Answer.none(why));
            }
        });
    }

    /** Asks Comms how it is. The answer comes on the link's own thread. Nothing goes online for this. */
    static void status(Context context, Consumer<Status> done) {
        ask(context, new Waiting(Wire.HOW_ARE_YOU, new Bundle()) {
            @Override
            void answered(Bundle reply) {
                String key = reply.getString(Wire.KEY);
                done.accept(key == null ? none(Outcome.FAULT) : new Status(Outcome.ANSWERED, key,
                        reply.getInt(Wire.USED_TODAY), reply.getInt(Wire.MOST_A_DAY), ticketIn(reply)));
            }

            @Override
            void failed(Outcome why) {
                done.accept(none(why));
            }

            private Status none(Outcome why) {
                return new Status(why, "", 0, 0, null);
            }
        });
    }

    // ---- On the link's own thread ----------------------------------------------------------

    private static void ask(Context context, Waiting question) {
        Context whole = context.getApplicationContext();
        WORK.post(() -> carefully(() -> {
            app = whole;
            Outcome absent = whyNotThere();
            if (absent != null) {
                question.failed(absent);
                return;
            }
            if (WAITING.size() >= MOST_WAITING) {
                question.failed(Outcome.TOO_MANY);
                return;
            }
            int number = ++lastNumber;
            WAITING.put(number, question);
            WORK.postDelayed(() -> carefully(() -> fail(number, Outcome.NO_ANSWER)), WAIT_MS);
            if (comms != null) {
                send(number);
            } else if (connection == null) {
                connect();
            }
        }));
    }

    /** Null if Comms is there and is ours. Asked again before each message, as an app can be replaced. */
    private static Outcome whyNotThere() {
        try {
            app.getPackageManager().getPackageInfo(Wire.COMMS, 0);
        } catch (PackageManager.NameNotFoundException missing) {
            return Outcome.COMMS_MISSING;
        }
        return SameOwner.signed(app, Wire.COMMS) ? null : Outcome.COMMS_NOT_OURS;
    }

    private static void connect() {
        connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (connection == this) {
                    comms = new Messenger(binder);
                    for (int number : numbers()) {
                        send(number);
                    }
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                if (connection == this) { // It died. Android connects again by itself.
                    comms = null;
                    for (int number : numbers()) {
                        if (WAITING.get(number).sent) {
                            fail(number, Outcome.NO_ANSWER);
                        }
                    }
                }
            }

            @Override
            public void onBindingDied(ComponentName name) {
                if (connection == this) { // Comms was updated or removed. This connection stays dead.
                    failAll(Outcome.NO_CONTACT);
                }
            }

            @Override
            public void onNullBinding(ComponentName name) {
                onBindingDied(name);
            }
        };
        Intent service = new Intent().setComponent(new ComponentName(Wire.COMMS, Wire.SERVICE));
        if (!app.bindService(service, Context.BIND_AUTO_CREATE,
                command -> WORK.post(() -> carefully(command)), connection)) {
            failAll(Outcome.NO_CONTACT);
        }
    }

    private static void send(int number) {
        Waiting question = WAITING.get(number);
        if (question == null || question.sent) {
            return;
        }
        Outcome absent = whyNotThere();
        if (absent != null) {
            fail(number, absent);
            return;
        }
        Message message = Message.obtain(null, question.what, number, Wire.VERSION);
        message.setData(question.data);
        message.replyTo = REPLIES;
        try {
            comms.send(message);
            question.sent = true;
        } catch (RemoteException gone) {
            fail(number, Outcome.NO_CONTACT);
        }
    }

    /** A reply. From anyone but Comms, or for a question that no longer waits, it is thrown away. */
    private static void take(Message reply) {
        if (app == null || !SameOwner.sent(app, reply.sendingUid, Wire.COMMS)) {
            return;
        }
        Waiting question = WAITING.get(reply.arg1);
        if (question == null) {
            return;
        }
        if (reply.arg2 != Wire.VERSION || reply.what == Wire.NOT_MY_VERSION) {
            fail(reply.arg1, Outcome.OTHER_VERSION);
        } else if (SystemClock.elapsedRealtime() - question.askedAt > WAIT_MS) {
            fail(reply.arg1, Outcome.TOO_LATE); // The phone slept in between.
        } else {
            WAITING.remove(reply.arg1);
            letGoIfIdle();
            question.answered(reply.getData());
        }
    }

    private static void fail(int number, Outcome why) {
        Waiting question = WAITING.get(number);
        if (question != null) {
            WAITING.remove(number);
            letGoIfIdle();
            question.failed(why);
        }
    }

    private static void failAll(Outcome why) {
        for (int number : numbers()) {
            fail(number, why);
        }
        letGoIfIdle();
    }

    private static void letGoIfIdle() {
        if (WAITING.size() == 0 && connection != null) {
            ServiceConnection old = connection;
            connection = null;
            comms = null;
            app.unbindService(old);
        }
    }

    /** A copy, because the list changes while it is gone through. */
    private static int[] numbers() {
        int[] numbers = new int[WAITING.size()];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = WAITING.keyAt(i);
        }
        return numbers;
    }

    /** Comms must have made it, and nobody can have left room to change it. */
    private static PendingIntent ticketIn(Bundle reply) {
        PendingIntent ticket = reply.getParcelable(Wire.TICKET);
        return ticket != null && ticket.isActivity() && ticket.isImmutable()
                && SameOwner.sent(app, ticket.getCreatorUid(), Wire.COMMS) ? ticket : null;
    }

    /** This thread is in the home screen's process, so a fault here must not take home down. */
    private static void carefully(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException fault) {
            try {
                failAll(Outcome.FAULT);
            } catch (RuntimeException again) {
                // What still waits is told so when its time is up.
            }
        }
    }

    private static Handler startThread() {
        HandlerThread thread = new HandlerThread("comms-link");
        thread.start();
        return new Handler(thread.getLooper());
    }
}
