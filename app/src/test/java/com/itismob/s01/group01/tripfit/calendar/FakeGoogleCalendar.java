package com.itismob.s01.group01.tripfit.calendar;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * A small stateful stand-in for the Calendar API behind MockWebServer: calendars, events with
 * private extended properties, paging and the private-property filter. Failures are injected per
 * (method, path fragment) and consumed once each.
 */
final class FakeGoogleCalendar extends Dispatcher {

    static final class Seen {
        final String method;
        final String path;
        final String query;
        final String body;
        final String auth;

        Seen(String method, String path, String query, String body, String auth) {
            this.method = method;
            this.path = path;
            this.query = query == null ? "" : query;
            this.body = body;
            this.auth = auth;
        }
    }

    private static final class Failure {
        final String method;
        final String pathPart;
        final MockResponse response;

        Failure(String method, String pathPart, MockResponse response) {
            this.method = method;
            this.pathPart = pathPart;
            this.response = response;
        }
    }

    final List<Seen> seen = new ArrayList<>();
    /** calendar id to summary, in creation order. */
    final Map<String, String> calendars = new LinkedHashMap<>();
    /** event id to its JSON, for the one fake calendar events live in. */
    final Map<String, JsonObject> events = new LinkedHashMap<>();
    int pageSize = 250;
    int calendarPageSize = 250;
    /** When set, every list answer claims this next page: a server stuck on one token. */
    String stuckPageToken;
    /** When set, every list answer claims another page, forever. */
    boolean endlessPages;
    private int nextCalendar = 1;
    private final LinkedList<Failure> failures = new LinkedList<>();

    void failNext(String method, String pathPart, MockResponse response) {
        failures.add(new Failure(method, pathPart, response));
    }

    String addCalendar(String summary) {
        String id = "cal-" + nextCalendar++ + "@group.calendar.google.com";
        calendars.put(id, summary);
        return id;
    }

    int count(String method, String pathPart) {
        int n = 0;
        for (Seen s : seen) {
            if (s.method.equals(method) && s.path.contains(pathPart)) {
                n++;
            }
        }
        return n;
    }

    /** Requests whose path is exactly {@code /calendar/v3/<rest>}. */
    int countExact(String method, String rest) {
        int n = 0;
        for (Seen s : seen) {
            if (s.method.equals(method) && s.path.equals("/calendar/v3/" + rest)) {
                n++;
            }
        }
        return n;
    }

    int writes() {
        int n = 0;
        for (Seen s : seen) {
            n += s.method.equals("GET") ? 0 : 1;
        }
        return n;
    }

    @Override
    public MockResponse dispatch(RecordedRequest request) {
        String path = request.getRequestUrl().encodedPath();
        String body = request.getBody().readUtf8();
        seen.add(new Seen(request.getMethod(), path, request.getRequestUrl().encodedQuery(), body,
                request.getHeader("Authorization")));
        for (Failure f : failures) {
            if (f.method.equals(request.getMethod()) && path.contains(f.pathPart)) {
                failures.remove(f);
                return f.response;
            }
        }
        return route(request, path, body);
    }

    private MockResponse route(RecordedRequest request, String path, String body) {
        String rest = path.substring("/calendar/v3/".length());
        String method = request.getMethod();
        if (rest.equals("users/me/calendarList")) {
            return listCalendars(request);
        }
        if (rest.equals("calendars") && method.equals("POST")) {
            return createCalendar(body);
        }
        String[] parts = rest.split("/");
        if (parts.length < 3 || !calendars.containsKey(parts[1])) {
            return json(404, "{\"error\":{\"code\":404,\"errors\":[{\"reason\":\"notFound\"}]}}");
        }
        if (parts.length == 3 && method.equals("GET")) {
            return listEvents(request);
        }
        if (parts.length == 3 && method.equals("POST")) {
            return insertEvent(body);
        }
        if (parts.length == 4 && method.equals("PUT")) {
            events.put(parts[3], JsonParser.parseString(body).getAsJsonObject());
            return json(200, "{\"id\":\"" + parts[3] + "\"}");
        }
        if (parts.length == 4 && method.equals("DELETE")) {
            return events.remove(parts[3]) == null ? json(410, "{}") : new MockResponse().setResponseCode(204);
        }
        return json(400, "{}");
    }

    private MockResponse listCalendars(RecordedRequest request) {
        String token = request.getRequestUrl().queryParameter("pageToken");
        List<Map.Entry<String, String>> all = new ArrayList<>(calendars.entrySet());
        int from = startOf(token);
        int to = Math.min(all.size(), from + calendarPageSize);
        JsonArray items = new JsonArray();
        for (Map.Entry<String, String> c : all.subList(Math.min(from, to), to)) {
            JsonObject item = new JsonObject();
            item.addProperty("id", c.getKey());
            item.addProperty("summary", c.getValue());
            items.add(item);
        }
        JsonObject out = new JsonObject();
        out.add("items", items);
        addNextPage(out, to < all.size(), from + 1, String.valueOf(to));
        return json(200, out.toString());
    }

    /** A numeric token is an offset; any other token (a stuck server's) restarts at the top. */
    private static int startOf(String token) {
        try {
            return token == null ? 0 : Integer.parseInt(token);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void addNextPage(JsonObject out, boolean hasMore, int endlessNext, String next) {
        if (stuckPageToken != null) {
            out.addProperty("nextPageToken", stuckPageToken);
        } else if (endlessPages) {
            out.addProperty("nextPageToken", String.valueOf(endlessNext));
        } else if (hasMore) {
            out.addProperty("nextPageToken", next);
        }
    }

    private MockResponse createCalendar(String body) {
        String id = addCalendar(JsonParser.parseString(body).getAsJsonObject()
                .get("summary").getAsString());
        return json(200, "{\"id\":\"" + id + "\"}");
    }

    private MockResponse insertEvent(String body) {
        JsonObject event = JsonParser.parseString(body).getAsJsonObject();
        events.put(event.get("id").getAsString(), event);
        return json(200, "{\"id\":\"" + event.get("id").getAsString() + "\"}");
    }

    private MockResponse listEvents(RecordedRequest request) {
        String filter = request.getRequestUrl().queryParameter("privateExtendedProperty");
        String token = request.getRequestUrl().queryParameter("pageToken");
        List<JsonObject> matching = new ArrayList<>();
        for (JsonObject event : events.values()) {
            if (filter == null || filter.equals("tripfitTripId=" + tripOf(event))) {
                matching.add(event);
            }
        }
        int from = startOf(token);
        int to = Math.min(matching.size(), from + pageSize);
        JsonArray items = new JsonArray();
        for (JsonObject event : matching.subList(Math.min(from, to), to)) {
            items.add(event);
        }
        JsonObject out = new JsonObject();
        out.add("items", items);
        addNextPage(out, to < matching.size(), from + 1, String.valueOf(to));
        return json(200, out.toString());
    }

    private static String tripOf(JsonObject event) {
        JsonObject props = event.has("extendedProperties")
                ? event.getAsJsonObject("extendedProperties").getAsJsonObject("private") : null;
        return props != null && props.has("tripfitTripId") ? props.get("tripfitTripId").getAsString() : "";
    }

    static MockResponse json(int code, String body) {
        return new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json").setBody(body);
    }

    static MockResponse error(int code, String reason) {
        return json(code, "{\"error\":{\"code\":" + code + ",\"errors\":[{\"reason\":\""
                + reason + "\"}]}}");
    }
}
