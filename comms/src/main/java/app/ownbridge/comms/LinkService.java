// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.comms;

import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import app.ownbridge.link.Answer;
import app.ownbridge.link.SameOwner;
import app.ownbridge.link.Slip;
import app.ownbridge.link.Wire;

/**
 * Where the core knocks. Any app can connect, because Android cannot check a signature here without a
 * permission of our own. So each message is looked at: from anyone but the core it is dropped without a word.
 * Comms only answers. It never starts anything in the core.
 */
public final class LinkService extends Service {
    private static final int MOST_WAITING = 20;
    private static final long SPARE_MS = 2_000;

    // Going online can take long, and a question about the key must not wait for that.
    private static final ExecutorService ONLINE = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MOST_WAITING));
    private static final ExecutorService QUICK = Executors.newSingleThreadExecutor();

    private final Messenger door = new Messenger(new Handler(Looper.getMainLooper(), this::take));

    @Override
    public IBinder onBind(Intent intent) {
        return door.getBinder();
    }

    /** Always true, so nothing else looks at the message. */
    private boolean take(Message asked) {
        if (asked.replyTo == null || !SameOwner.sent(this, asked.sendingUid, Wire.CORE)) {
            return true;
        }
        Messenger to = asked.replyTo;
        int number = asked.arg1;
        if (asked.arg2 != Wire.VERSION) {
            reply(to, Wire.NOT_MY_VERSION, number, new Bundle());
            return true;
        }
        try {
            if (asked.what == Wire.ASK) {
                Slip slip = Wire.slip(asked.getData());
                long cameIn = SystemClock.elapsedRealtime();
                ONLINE.execute(() -> reply(to, Wire.ASK, number, Wire.pack(judge(slip, cameIn))));
            } else if (asked.what == Wire.HOW_ARE_YOU) {
                QUICK.execute(() -> {
                    try {
                        reply(to, Wire.HOW_ARE_YOU, number, howItIs());
                    } catch (RuntimeException fault) { // Without a key state in it, the core sees a fault.
                        reply(to, Wire.HOW_ARE_YOU, number, new Bundle());
                    }
                });
            }
        } catch (RejectedExecutionException full) {
            reply(to, Wire.ASK, number, Wire.pack(Answer.none(Answer.Outcome.TOO_MANY)));
        } catch (RuntimeException fault) { // A message that cannot be read must not take Comms down.
            reply(to, Wire.ASK, number, Wire.pack(Answer.none(Answer.Outcome.FAULT)));
        }
        return true;
    }

    /** One that waited so long that the core will have given up is not sent. It would only cost money. */
    private Answer judge(Slip slip, long cameIn) {
        boolean inTime = SystemClock.elapsedRealtime() - cameIn < Wire.CORE_WAITS_MS - Door.WHOLE_MS - SPARE_MS;
        return inTime ? Door.ask(this, slip) : Answer.none(Answer.Outcome.TOO_SLOW);
    }

    private Bundle howItIs() {
        DayCount today = Door.today(this);
        Bundle how = new Bundle();
        how.putString(Wire.KEY, KeyBox.state(this).name());
        how.putInt(Wire.USED_TODAY, today.used);
        how.putInt(Wire.MOST_A_DAY, DayCount.MOST);
        // The key page is closed to other apps. This lets the core open it, and nothing else.
        how.putParcelable(Wire.TICKET, PendingIntent.getActivity(this, 0, new Intent(this, KeyActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return how;
    }

    private static void reply(Messenger to, int what, int number, Bundle data) {
        Message reply = Message.obtain(null, what, number, Wire.VERSION);
        reply.setData(data);
        try {
            to.send(reply);
        } catch (RemoteException gone) {
            // Nobody is waiting for it any more.
        }
    }
}
