package com.itismob.s01.group01.tripfit.calendar;

/** Waits between retries; a seam so tests do not really sleep. */
public interface Sleeper {

    void sleep(long millis) throws InterruptedException;

    Sleeper REAL = Thread::sleep;
}
