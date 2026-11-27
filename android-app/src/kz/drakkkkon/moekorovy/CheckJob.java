package kz.drakkkkon.moekorovy;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Фоновые задачи по расписанию Android: напоминания о ферме и проверка новой версии. */
public class CheckJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        if (params.getJobId() != Notify.JOB_UPDATE) {
            Notify.remind(getApplicationContext(), params.getJobId());
            return false;
        }
        new Thread(() -> {
            Notify.checkUpdate(getApplicationContext());
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
