package com.itismob.s01.group01.tripfit.viewmodel;

import android.os.Handler;
import android.os.Looper;

/** Real {@link LoginViewModel.Scheduler}: posts to the main looper, built on first use. */
final class MainHandlerScheduler implements LoginViewModel.Scheduler {

    private Handler handler;

    @Override
    public Runnable schedule(Runnable task, long delayMs) {
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        Handler h = handler;
        h.postDelayed(task, delayMs);
        return () -> h.removeCallbacks(task);
    }
}
