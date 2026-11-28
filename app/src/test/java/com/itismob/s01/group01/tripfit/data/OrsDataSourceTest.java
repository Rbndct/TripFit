package com.itismob.s01.group01.tripfit.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import com.itismob.s01.group01.tripfit.data.remote.dto.OrsMatrixResponse;
import com.itismob.s01.group01.tripfit.prototype.TravelMode;

import org.junit.Test;

import java.util.ArrayList;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Unit tests for {@link OrsDataSource}. */
public class OrsDataSourceTest {

    private static final String MATRIX_JSON =
            "{\"durations\":[[0.0,350.5],[320.0,0.0]],\"distances\":[[0.0,420.0],[410.0,0.0]]}";

    @Test
    public void fetchMatrixSync_parsesOrsResponse() throws Exception {
        OkHttpClient fakeClient = new OkHttpClient.Builder()
                .addInterceptor(chain -> new Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ResponseBody.create(MATRIX_JSON, MediaType.parse("application/json")))
                        .build())
                .build();

        OrsDataSource dataSource = new OrsDataSource(fakeClient, "https://uzjqlcttnsemyljsueht.supabase.co");
        List<double[]> locations = new ArrayList<>();
        locations.add(new double[]{35.6762, 139.6503});
        locations.add(new double[]{35.6895, 139.6917});

        OrsMatrixResponse result = dataSource.fetchMatrixSync(TravelMode.WALK, locations);

        assertNotNull(result);
        assertNotNull(result.getDurations());
        assertEquals(2, result.getDurations().size());
        assertEquals(350.5, result.getDurations().get(0).get(1), 0.01);
    }

    @Test
    public void toOrsProfile_mapsWalkCycleDrive() {
        assertEquals("foot-walking", OrsDataSource.toOrsProfile(TravelMode.WALK));
        assertEquals("cycling-regular", OrsDataSource.toOrsProfile(TravelMode.CYCLE));
        assertEquals("driving-car", OrsDataSource.toOrsProfile(TravelMode.DRIVE));
    }

    @Test
    public void toOrsProfile_returnsNullForTransitAndNull() {
        assertNull(OrsDataSource.toOrsProfile(TravelMode.TRANSIT));
        assertNull(OrsDataSource.toOrsProfile(null));
    }

    @Test
    public void fetchMatrixSync_rejectsTransitBeforeAnyNetworkCall() {
        AtomicInteger calls = new AtomicInteger();
        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    calls.incrementAndGet();
                    return chain.proceed(chain.request());
                })
                .build();
        OrsDataSource dataSource = new OrsDataSource(client, "https://example.supabase.co");
        List<double[]> locations = new ArrayList<>();
        locations.add(new double[]{35.6762, 139.6503});
        locations.add(new double[]{35.6895, 139.6917});

        try {
            dataSource.fetchMatrixSync(TravelMode.TRANSIT, locations);
            fail("expected IOException");
        } catch (IOException expected) {
            assertEquals(0, calls.get());
        }
    }
}
