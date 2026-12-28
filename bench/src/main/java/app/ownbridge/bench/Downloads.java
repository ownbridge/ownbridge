// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the owner wants to be fetched, how each one stands and what happened. Android does the waiting for wifi and
 * starts DownloadService when it can. How far a file is, is read from the file itself.
 */
final class Downloads {
    enum State { READY, CHECKING, RUNNING, WAITING, FAILED, PAUSED, NONE }

    /** The name of the notification that says how a download ended. */
    static final String END = "end";
    private static final int MOST_LOG_LINES = 40;
    /** What is being worked on right now, by hash. It is empty again after the bench was closed, and that is right. */
    static final Map<String, State> BUSY = new ConcurrentHashMap<>();

    private final Context context;
    private final SharedPreferences saved;
    private final JobScheduler jobs;
    private final ModelFiles files;

    Downloads(Context context) {
        this.context = context.getApplicationContext();
        saved = context.getSharedPreferences("downloads", Context.MODE_PRIVATE);
        jobs = context.getSystemService(JobScheduler.class);
        files = new ModelFiles(context);
    }

    /** The same for a model each time. Google's library has jobs of its own in this app, with other numbers. */
    static int jobId(Models.Model model) {
        return 0x10000000 + Integer.parseInt(model.sha256().substring(0, 6), 16);
    }

    State state(Models.Model model) {
        if (files.isReady(model)) {
            return State.READY;
        }
        State busy = BUSY.get(model.sha256());
        if (isWanted(model)) {
            return busy != null ? busy : State.WAITING;
        }
        if (!why(model).isEmpty()) {
            return State.FAILED;
        }
        return files.part(model).length() > 0 ? State.PAUSED : State.NONE;
    }

    boolean isWanted(Models.Model model) {
        return saved.getBoolean(model.sha256() + ".wanted", false);
    }

    boolean mayUseMobileData(Models.Model model) {
        return saved.getBoolean(model.sha256() + ".mobile", false);
    }

    /** Why it failed, or empty. */
    String why(Models.Model model) {
        return saved.getString(model.sha256() + ".why", "");
    }

    /** Only while a page of the bench is on the screen: Android asks that for a long download. */
    void start(Models.Model model, boolean mobileToo) {
        if (files.isReady(model)) {
            return; // It can get ready while the question about mobile data is on the screen.
        }
        forgetEnd(model);
        saved.edit().putBoolean(model.sha256() + ".wanted", true).putBoolean(model.sha256() + ".mobile", mobileToo)
                .remove(model.sha256() + ".why").commit();
        log(model, mobileToo ? "Started, also over mobile data." : "Started, only over wifi or another connection that Android counts as free.");
        JobInfo.Builder job = new JobInfo.Builder(jobId(model), new ComponentName(context, DownloadService.class))
                .setRequiredNetworkType(mobileToo ? JobInfo.NETWORK_TYPE_ANY : JobInfo.NETWORK_TYPE_UNMETERED)
                .setEstimatedNetworkBytes(Math.max(1, model.bytes() - files.have(model)), 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            job.setUserInitiated(true); // Older phones stop it every ten minutes or so. It then carries on by itself.
        }
        if (jobs.schedule(job.build()) != JobScheduler.RESULT_SUCCESS) {
            fail(model, "Android did not accept the download.");
        }
    }

    void pause(Models.Model model) {
        saved.edit().putBoolean(model.sha256() + ".wanted", false).commit();
        jobs.cancel(jobId(model));
        log(model, "Paused by you.");
    }

    void delete(Models.Model model) {
        saved.edit().putBoolean(model.sha256() + ".wanted", false).remove(model.sha256() + ".why").commit();
        jobs.cancel(jobId(model));
        files.delete(model);
        forgetEnd(model);
        log(model, "Deleted by you.");
    }

    private void forgetEnd(Models.Model model) {
        context.getSystemService(NotificationManager.class).cancel(END, jobId(model));
    }

    void done(Models.Model model) {
        saved.edit().putBoolean(model.sha256() + ".wanted", false).commit();
        log(model, "Ready.");
    }

    void fail(Models.Model model, String why) {
        saved.edit().putBoolean(model.sha256() + ".wanted", false).putString(model.sha256() + ".why", why).commit();
        log(model, "Failed. " + why);
    }

    /** A restart of the phone, an update of the bench or Android's own Stop button takes the job away without a word. */
    void noticeLost(Models.Model model) {
        if (isWanted(model) && !BUSY.containsKey(model.sha256()) && jobs.getPendingJob(jobId(model)) == null
                && !files.isReady(model)) {
            fail(model, "It was stopped from outside: by Android's Stop button, a restart or an update. Start carries on.");
        }
    }

    // ---- What happened ---------------------------------------------------------------------

    void log(Models.Model model, String words) {
        synchronized (BUSY) { // One lock for all, because each page and the service have an object of their own.
            String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMM HH:mm:ss", Locale.UK));
            String line = now + ", at " + percent(model) + "%: " + words;
            String[] before = log(model).split("\n");
            StringBuilder all = new StringBuilder(line);
            for (int i = 0; i < before.length && i < MOST_LOG_LINES - 1; i++) {
                all.append(before[i].isEmpty() ? "" : "\n" + before[i]);
            }
            saved.edit().putString(model.sha256() + ".log", all.toString()).commit();
        }
    }

    /** The newest line first. */
    String log(Models.Model model) {
        return saved.getString(model.sha256() + ".log", "");
    }

    int percent(Models.Model model) {
        return (int) (files.have(model) * 100 / model.bytes());
    }
}
