package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import okhttp3.ConnectionSpec;
import okhttp3.MediaType;
import okhttp3.ResponseBody;

import org.junit.Test;

public class CalendarHttpTest {

    private static final int KB = 1024;

    @Test
    public void theProductionClientSpeaksOnlyModernTls() {
        assertEquals(Collections.singletonList(ConnectionSpec.MODERN_TLS),
                CalendarHttp.client().connectionSpecs());
    }

    @Test
    public void errorTextIsCappedAtEightKilobytes() {
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 1024 * KB; i++) {
            big.append('x');
        }
        ResponseBody body = ResponseBody.create(big.toString(), MediaType.get("application/json"));
        String text = CalendarCaller.errorText(body);
        assertTrue(text.length() > 0);
        assertTrue("was " + text.length(), text.length() <= 8 * KB);
    }

    @Test
    public void aSmallErrorBodyIsReadWhole() {
        ResponseBody body = ResponseBody.create("{\"error\":{}}", MediaType.get("application/json"));
        assertEquals("{\"error\":{}}", CalendarCaller.errorText(body));
    }

    @Test
    public void noErrorBodyIsEmptyText() {
        assertEquals("", CalendarCaller.errorText(null));
    }
}
