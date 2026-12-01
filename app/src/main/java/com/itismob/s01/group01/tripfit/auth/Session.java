package com.itismob.s01.group01.tripfit.auth;

import java.util.Objects;

/** Immutable signed-in session. Tokens are secrets: {@link #toString()} never prints them. */
public final class Session {

    /** Refresh this long before the access token actually expires. */
    static final long REFRESH_WINDOW_SEC = 60L;

    public final String accessToken;
    public final String refreshToken;
    public final long expiresAtEpochSec;
    public final String userId;
    public final String email;

    public Session(String accessToken, String refreshToken, long expiresAtEpochSec,
                   String userId, String email) {
        this.accessToken = Objects.requireNonNull(accessToken, "accessToken");
        this.refreshToken = Objects.requireNonNull(refreshToken, "refreshToken");
        this.expiresAtEpochSec = expiresAtEpochSec;
        this.userId = Objects.requireNonNull(userId, "userId");
        this.email = Objects.requireNonNull(email, "email");
    }

    public boolean needsRefresh(long nowSec) {
        return nowSec >= expiresAtEpochSec - REFRESH_WINDOW_SEC;
    }

    public boolean isExpired(long nowSec) {
        return nowSec >= expiresAtEpochSec;
    }

    @Override
    public String toString() {
        return "Session{userId=" + userId + ", expiresAtEpochSec=" + expiresAtEpochSec
                + ", tokens=<redacted>}";
    }
}
