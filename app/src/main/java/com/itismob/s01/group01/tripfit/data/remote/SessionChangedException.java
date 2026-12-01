package com.itismob.s01.group01.tripfit.data.remote;

import java.io.IOException;

/**
 * A request scoped to one user ({@link UserScope}) was not sent because the signed-in user
 * changed or signed out. No credential was attached; the caller should drop or redo the work.
 */
public final class SessionChangedException extends IOException {

    public SessionChangedException(String message) {
        super(message);
    }
}
