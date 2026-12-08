package com.openwheelracing.content.vault;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Server-side bridge to the independent monitor stock service. */
public final class TeamVaultClient {
    public static final List<String> COMPONENTS = List.of(
        "car", "chassis", "engine", "gearbox", "front_wing", "rear_wing", "aero_kit",
        "tires", "racing_electronics", "steering_controls", "unclassified"
    );

    public enum State {
        DISCONNECTED, LOADING, CONNECTED, NO_ACCESS, UNAVAILABLE
    }

    public record CarChoice(UUID id, String code) {}

    public record Snapshot(State state, int[] counts, List<CarChoice> cars) {
        public static Snapshot empty(State state) {
            return new Snapshot(state, new int[COMPONENTS.size() * 2], List.of());
        }
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .connectTimeout(TIMEOUT)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    private TeamVaultClient() {}

    public static CompletableFuture<Snapshot> fetch(UUID playerId) {
        return request(playerId, null).thenApply(TeamVaultClient::parse)
            .exceptionally(error -> Snapshot.empty(State.UNAVAILABLE));
    }

    public static CompletableFuture<JsonObject> transfer(UUID playerId, JsonObject operation) {
        return request(playerId, operation).thenApply(response -> {
            if (response == null || response.statusCode() != 200 || response.body().length() > 270_000) return null;
            return JsonParser.parseString(response.body()).getAsJsonObject();
        }).exceptionally(error -> null);
    }

    private static CompletableFuture<HttpResponse<String>> request(UUID playerId, JsonObject operation) {
        String origin = System.getenv("OWR_VAULT_ORIGIN");
        String token = System.getenv("OWR_VAULT_TOKEN");
        if (origin == null || token == null || !token.matches("[A-Za-z0-9_-]{32,128}")) {
            return CompletableFuture.completedFuture(null);
        }

        try {
            URI base = URI.create(origin);
            String host = base.getHost();
            boolean loopback = "127.0.0.1".equals(host) || "[::1]".equals(host);
            boolean secure = "https".equals(base.getScheme()) || loopback && "http".equals(base.getScheme());
            if (!secure || host == null || base.getUserInfo() != null || base.getQuery() != null
                || base.getFragment() != null || !base.getPath().isEmpty() && !base.getPath().equals("/")) {
                return CompletableFuture.completedFuture(null);
            }

            HttpRequest.Builder request = HttpRequest.newBuilder(base.resolve("/api/game/vault?player=" + playerId))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token);
            if (operation == null) request.GET();
            else request.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(operation.toString()));
            return HTTP.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString())
                .orTimeout(TIMEOUT.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (IllegalArgumentException ex) {
            return CompletableFuture.completedFuture(null);
        }
    }

    private static Snapshot parse(HttpResponse<String> response) {
        if (response == null) return Snapshot.empty(State.DISCONNECTED);
        if (response.statusCode() == 403) {
            return Snapshot.empty(State.NO_ACCESS);
        }
        if (response.statusCode() != 200 || response.body().length() > 100_000) {
            return Snapshot.empty(State.UNAVAILABLE);
        }

        JsonObject body = JsonParser.parseString(response.body()).getAsJsonObject();
        JsonObject groups = body.getAsJsonObject("counts");
        List<CarChoice> cars = new ArrayList<>();
        var encodedCars = body.getAsJsonArray("cars");
        if (encodedCars != null && encodedCars.size() <= 1000) {
            for (var encoded : encodedCars) {
                var row = encoded.getAsJsonObject();
                String code = row.get("code").getAsString();
                if (code.length() <= 36) cars.add(new CarChoice(UUID.fromString(row.get("id").getAsString()), code));
            }
        }
        Snapshot snapshot = new Snapshot(State.CONNECTED, new int[COMPONENTS.size() * 2], List.copyOf(cars));
        for (int index = 0; index < COMPONENTS.size(); index++) {
            JsonObject group = groups.getAsJsonObject(COMPONENTS.get(index));
            if (group != null) {
                snapshot.counts()[2 * index] = count(group, "ready");
                snapshot.counts()[2 * index + 1] = count(group, "held");
            }
        }
        return snapshot;
    }

    private static int count(JsonObject group, String key) {
        return group.has(key) ? Math.clamp(group.get(key).getAsInt(), 0, Short.MAX_VALUE) : 0;
    }
}
