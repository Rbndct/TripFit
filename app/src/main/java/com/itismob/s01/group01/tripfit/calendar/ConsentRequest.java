package com.itismob.s01.group01.tripfit.calendar;

import android.content.IntentSender;

import androidx.annotation.Nullable;

/** A Google consent screen the Activity must launch; wraps the Play services intent sender. */
public final class ConsentRequest {

    @Nullable
    private final IntentSender sender;

    public ConsentRequest(@Nullable IntentSender sender) {
        this.sender = sender;
    }

    @Nullable
    public IntentSender sender() {
        return sender;
    }
}
