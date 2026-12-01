package com.itismob.s01.group01.tripfit;

import android.app.Application;
import android.content.Context;

import androidx.test.runner.AndroidJUnitRunner;

/** Boots the app as {@link TripFitTestApp} so tests can override services per test. */
public class TripFitTestRunner extends AndroidJUnitRunner {

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.newApplication(cl, TripFitTestApp.class.getName(), context);
    }
}
