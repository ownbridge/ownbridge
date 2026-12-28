// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;
import android.os.Build;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Android starts this for each model that was asked for, as soon as there is a connection that may be used. */
public final class DownloadService extends JobService {
    private static final String CHANNEL = "downloads";
    /** One lock for each model: after Pause and a quick Start, two workers must never write to one file. */
    private static final Map<String, Object> LOCKS = new ConcurrentHashMap<>();

    private final Map<Integer, Worker> workers = new ConcurrentHashMap<>();
    private Downloads downloads;
    private NotificationManager notifications;

    @Override
    public void onCreate() {
        super.onCreate();
        downloads = new Downloads(this);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "Downloads of open models",
                NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public boolean onStartJob(JobParameters job) {
        Models.Model model = new Material(this).models().stream().filter(each -> each.kind() == Models.Kind.OPEN
                && Downloads.jobId(each) == job.getJobId()).findFirst().orElse(null);
        if (model == null || !downloads.isWanted(model)) {
            return false;
        }
        if (new ModelFiles(this).isReady(model)) {
            downloads.done(model);
            return false;
        }
        show(job, model);
        Worker worker = new Worker(job, model);
        workers.put(job.getJobId(), worker);
        worker.start();
        return true;
    }

    /** From mobile data to wifi, or back. The worker sees it at the next piece or the next try,
     * so within a minute or two, and goes on over the new one. */
    @Override
    public void onNetworkChanged(JobParameters job) {
        Worker worker = workers.get(job.getJobId());
        if (worker != null) {
            worker.job = job;
        }
    }

    /** Wifi is gone, the phone is hot, or the owner pressed Pause. True asks Android to start it again when it can. */
    @Override
    public boolean onStopJob(JobParameters job) {
        Worker worker = workers.remove(job.getJobId());
        if (worker == null) {
            return false;
        }
        worker.stopped = true;
        worker.interrupt();
        boolean again = downloads.isWanted(worker.model);
        if (again && job.getStopReason() != JobParameters.STOP_REASON_CANCELLED_BY_APP) {
            downloads.log(worker.model, "Android stopped it for now (reason " + job.getStopReason()
                    + "), such as when wifi is gone. It carries on by itself.");
        }
        return again;
    }

    private Notification notification(Models.Model model, String words, int percent) {
        Notification.Builder note = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(percent < 0 ? android.R.drawable.stat_sys_download_done : android.R.drawable.stat_sys_download)
                .setContentTitle(model.title())
                .setContentText(words)
                .setOnlyAlertOnce(true)
                .setAutoCancel(percent < 0)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, DownloadsActivity.class),
                        PendingIntent.FLAG_IMMUTABLE));
        return (percent < 0 ? note : note.setProgress(100, percent, false)).build();
    }

    private void show(JobParameters job, Models.Model model) {
        int percent = downloads.percent(model);
        Notification note = notification(model, percent + "%", percent);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setNotification(job, job.getJobId(), note, JOB_END_NOTIFICATION_POLICY_REMOVE);
        }
    }

    private final class Worker extends Thread {
        private volatile JobParameters job;
        private final Models.Model model;
        private volatile boolean stopped;

        Worker(JobParameters job, Models.Model model) {
            super("fetch a model");
            this.job = job;
            this.model = model;
        }

        @Override
        public void run() {
            Fetch.Result result;
            synchronized (LOCKS.computeIfAbsent(model.sha256(), each -> new Object())) {
                if (stopped) {
                    return;
                }
                Downloads.BUSY.put(model.sha256(), Downloads.State.RUNNING);
                try {
                    result = fetch();
                } catch (RuntimeException fault) { // A fault here must not take the bench down in the background.
                    result = new Fetch.Result(Fetch.End.FAILED, "A fault in the bench: " + fault);
                } finally {
                    Downloads.BUSY.remove(model.sha256());
                }
                if (stopped || result.end() == Fetch.End.STOPPED || !downloads.isWanted(model)) {
                    return; // onStopJob tells Android, or has done so already.
                }
                if (result.end() == Fetch.End.READY) {
                    downloads.done(model);
                } else {
                    downloads.fail(model, result.why());
                }
            }
            workers.remove(job.getJobId(), this);
            jobFinished(job, false);
            boolean ready = result.end() == Fetch.End.READY;
            notifications.notify(Downloads.END, job.getJobId(), notification(model, ready ? "Ready" : "Failed. " + result.why(), -1));
        }

        private Fetch.Result fetch() {
            ModelFiles files = new ModelFiles(DownloadService.this);
            Fetch.Line line = part -> Door.model(DownloadService.this, () -> job.getNetwork(),
                    downloads.mayUseMobileData(model), model.name(), model.bytes(), part, have -> {
                if (!stopped) {
                    show(job, model);
                }
            });
            return Fetch.run(files.part(model), files.file(model), model.bytes(), model.sha256(), line,
                    seconds -> Thread.sleep(seconds * 1000L), () -> stopped, words -> {
                        downloads.log(model, words);
                        if (files.part(model).length() >= model.bytes()) {
                            Downloads.BUSY.put(model.sha256(), Downloads.State.CHECKING);
                        }
                    });
        }
    }
}
