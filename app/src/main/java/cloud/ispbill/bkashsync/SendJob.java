package cloud.ispbill.bkashsync;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** Sends the queue once the phone is online; tried again later (also after a restart) until the server has them all. */
public class SendJob extends JobService {
    private static final int ID = 1;

    static void schedule(Context c) {
        JobInfo job = new JobInfo.Builder(ID, new ComponentName(c, SendJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR)
                .setPersisted(true)
                .build();
        c.getSystemService(JobScheduler.class).schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> jobFinished(params, !Sender.flush(getApplicationContext()))).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // stopped midway: try again
    }
}
