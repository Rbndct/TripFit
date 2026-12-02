package com.itismob.s01.group01.tripfit.calendar;

import java.io.IOException;

/** A Google response body went over the size cap: not an offline problem, and carries no content. */
final class ResponseTooLargeException extends IOException {
    ResponseTooLargeException() {
        super("response too large");
    }
}
