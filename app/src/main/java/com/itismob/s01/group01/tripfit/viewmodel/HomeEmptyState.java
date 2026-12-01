package com.itismob.s01.group01.tripfit.viewmodel;

/** Which message Home shows when its trip list is empty, derived from one trip split. */
public enum HomeEmptyState {
    /** At least one trip is listed: no empty message. */
    NONE,
    /** The owner has no trips at all. */
    NO_TRIPS,
    /** Every trip of the owner is archived. */
    ALL_ARCHIVED
}
