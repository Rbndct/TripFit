package com.itismob.s01.group01.tripfit.data.remote;

import java.util.Objects;

/**
 * Optional per-request tag that pins a call to one user, so a request prepared for user A can
 * never go out with user B's token after an account switch. Attach it with Retrofit's
 * {@code @Tag UserScope scope} parameter or {@code Request.Builder.tag(UserScope.class, scope)}.
 *
 * <p>With a scope, {@link AuthHeaderInterceptor} sends a user token only while the current
 * session belongs to {@link #userId} (else the call fails with {@link SessionChangedException}),
 * and {@link TokenAuthenticator} retries only when the refreshed session still belongs to it.
 * Requests without a scope behave as before. Immutable.
 */
public final class UserScope {

    public final String userId;

    public UserScope(String userId) {
        this.userId = Objects.requireNonNull(userId, "userId");
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof UserScope && ((UserScope) o).userId.equals(userId);
    }

    @Override
    public int hashCode() {
        return userId.hashCode();
    }

    @Override
    public String toString() {
        return "UserScope{userId=" + userId + "}";
    }
}
