package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import androidx.annotation.Nullable;

import android.content.Intent;

import org.junit.Test;

public class CalendarTokenHolderTest {

    /** Scriptable authorizer; {@code behaviour} runs where Play services would call back. */
    private static final class FakeAuthorizer implements CalendarAuthorizer {
        String email;
        String stale;
        int calls;
        final java.util.List<String> revoked = new java.util.ArrayList<>();
        RuntimeException revokeFailure;
        java.util.function.Consumer<Listener> behaviour = l -> { };

        @Override
        public void revoke(String token) {
            revoked.add(token);
            if (revokeFailure != null) {
                throw revokeFailure;
            }
        }

        @Override
        public void authorize(String accountEmail, @Nullable String staleToken, Listener l) {
            calls++;
            email = accountEmail;
            stale = staleToken;
            behaviour.accept(l);
        }

        @Override
        public void resultFromIntent(@Nullable Intent data, Listener l) {
        }
    }

    private final FakeAuthorizer authorizer = new FakeAuthorizer();
    private final CalendarTokenHolder holder = new CalendarTokenHolder(authorizer, 200);

    private CalendarSyncError reauthorizeFailure() {
        return assertThrows(CalendarSyncException.class, () -> holder.reauthorize("old")).kind();
    }

    @Test
    public void hasNoTokenUntilOneIsSet() {
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, assertThrows(CalendarSyncException.class,
                holder::current).kind());
        holder.set("ana@example.com", "tok");
        assertEquals("tok", holderToken());
    }

    private String holderToken() {
        try {
            return holder.current();
        } catch (CalendarSyncException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void clearForgetsTheTokenAndTheAccount() {
        holder.set("ana@example.com", "tok");
        holder.clear();
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, assertThrows(CalendarSyncException.class,
                holder::current).kind());
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, reauthorizeFailure());
        assertEquals(0, authorizer.calls);
    }

    @Test
    public void reauthorizeAsksForANewTokenForTheSameAccount() throws Exception {
        holder.set("ana@example.com", "old");
        authorizer.behaviour = l -> l.onToken("new");
        assertEquals("new", holder.reauthorize("old"));
        assertEquals("ana@example.com", authorizer.email);
        assertEquals("old", authorizer.stale);
        assertEquals("new", holder.current());
    }

    @Test
    public void reauthorizeWorksWhenPlayServicesAnswerOnAnotherThread() throws Exception {
        holder.set("ana@example.com", "old");
        authorizer.behaviour = l -> new Thread(() -> l.onToken("new")).start();
        assertEquals("new", holder.reauthorize("old"));
    }

    @Test
    public void reauthorizeNeedingConsentIsTokenExpired() {
        holder.set("ana@example.com", "old");
        authorizer.behaviour = l -> l.onNeedsConsent(new ConsentRequest(null));
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, reauthorizeFailure());
    }

    @Test
    public void reauthorizeFailureKeepsItsKind() {
        holder.set("ana@example.com", "old");
        authorizer.behaviour = l -> l.onFailure(CalendarSyncError.ACCESS_BLOCKED);
        assertEquals(CalendarSyncError.ACCESS_BLOCKED, reauthorizeFailure());
    }

    @Test
    public void reauthorizeGivesUpWhenNobodyAnswers() {
        holder.set("ana@example.com", "old");
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, reauthorizeFailure());
    }

    @Test
    public void theTokenNeverAppearsInText() {
        holder.set("ana@example.com", "secret-token");
        assertFalse(holder.toString().contains("secret-token"));
        assertFalse(holder.toString().contains("ana@example.com"));
        assertTrue(holder.toString().length() > 0);
    }

    // ---- sign-out and cancellation ----

    @Test
    public void ensureActiveThrowsNotSignedInOnceCleared() throws Exception {
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, assertThrows(CalendarSyncException.class,
                holder::ensureActive).kind());
        holder.set("ana@example.com", "tok");
        holder.ensureActive();
        holder.clear();
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, assertThrows(CalendarSyncException.class,
                holder::ensureActive).kind());
    }

    @Test
    public void aReauthorizationFinishingAfterSignOutDoesNotBringTheTokenBack() {
        holder.set("ana@example.com", "old");
        authorizer.behaviour = l -> {
            holder.clear();
            l.onToken("new");
        };
        assertEquals(CalendarSyncError.NOT_SIGNED_IN, reauthorizeFailure());
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, assertThrows(CalendarSyncException.class,
                holder::current).kind());
    }

    @Test
    public void signOutForgetsTheTokenAndAsksGoogleToDropIt() {
        holder.set("ana@example.com", "tok");
        holder.signOut();
        assertEquals(java.util.Collections.singletonList("tok"), authorizer.revoked);
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, assertThrows(CalendarSyncException.class,
                holder::current).kind());
    }

    @Test
    public void signOutWithNoTokenRevokesNothing() {
        holder.signOut();
        assertTrue(authorizer.revoked.isEmpty());
    }

    @Test
    public void aFailingRevokeNeverBlocksSignOut() {
        holder.set("ana@example.com", "tok");
        authorizer.revokeFailure = new IllegalStateException("play services");
        holder.signOut();
        assertEquals(CalendarSyncError.TOKEN_EXPIRED, assertThrows(CalendarSyncException.class,
                holder::current).kind());
    }

    @Test
    public void plainClearDoesNotRevoke() {
        holder.set("ana@example.com", "tok");
        holder.clear();
        assertTrue(authorizer.revoked.isEmpty());
    }
}
