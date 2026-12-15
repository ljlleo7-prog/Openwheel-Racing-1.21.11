package com.openwheelracing.content.vault;

import com.openwheelracing.content.entity.TyrePressure;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.neoforged.fml.loading.FMLPaths;

/** Server-side bridge to the independent monitor stock service. */
public final class TeamVaultClient {
    public static final List<String> COMPONENTS = List.of(
        "car", "chassis", "engine", "gearbox", "front_wing", "rear_wing", "aero_kit",
        "tires", "racing_electronics", "steering_controls", "unclassified"
    );

    public enum State {
        DISCONNECTED, LOADING, CONNECTED, NO_ACCESS, UNAVAILABLE
    }

    public record CarChoice(UUID id, String code, String driver, boolean allowed) {
        public CarChoice(UUID id, String code) {
            this(id, code, "", false);
        }
    }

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
        return request("/api/game/vault?player=" + playerId, null).thenApply(TeamVaultClient::parse)
            .exceptionally(error -> Snapshot.empty(State.UNAVAILABLE));
    }

    public static CompletableFuture<JsonObject> transfer(UUID playerId, JsonObject operation) {
        return request("/api/game/vault?player=" + playerId, operation).thenApply(response -> {
            if (response == null || response.statusCode() != 200 || response.body().length() > 270_000) return null;
            return JsonParser.parseString(response.body()).getAsJsonObject();
        }).exceptionally(error -> null);
    }

    public static CompletableFuture<Long> fetchTyrePressure(String dimension) {
        String query = java.net.URLEncoder.encode(dimension, java.nio.charset.StandardCharsets.UTF_8);
        return request("/api/game/tyre-pressure?dimension=" + query, null).thenApply(response -> {
            if (response == null || response.statusCode() != 200 || response.body().length() > 2048) return null;
            var profile = JsonParser.parseString(response.body()).getAsJsonObject();
            var pressure = profile.get("pressurePsi");
            if (pressure.isJsonNull()) return TyrePressure.DEFAULT;
            var wheels = pressure.getAsJsonArray();
            if (wheels.size() != 4) return null;
            long packed = TyrePressure.pack(wheels.get(0).getAsDouble(), wheels.get(1).getAsDouble(),
                wheels.get(2).getAsDouble(), wheels.get(3).getAsDouble());
            var grip = profile.getAsJsonObject("lateralGripPercent");
            return grip == null ? packed : TyrePressure.withLateralGrip(packed, grip.get("front").getAsInt(), grip.get("rear").getAsInt());
        }).exceptionally(error -> null);
    }

    public static CompletableFuture<ErsDeploymentProfile> fetchErsProfile(String dimension, UUID carId, UUID playerId) {
        return fetchErsProfile(dimension, carId, playerId, "");
    }

    public static CompletableFuture<ErsDeploymentProfile> fetchErsProfile(String dimension, UUID carId, UUID playerId, String partsCsv) {
        String dim = java.net.URLEncoder.encode(dimension, java.nio.charset.StandardCharsets.UTF_8);
        StringBuilder path = new StringBuilder("/api/game/ers-profile?dimension=").append(dim);
        if (carId != null) path.append("&car=").append(carId);
        if (playerId != null) path.append("&player=").append(playerId);
        if (partsCsv != null && !partsCsv.isBlank()) {
            path.append("&parts=").append(java.net.URLEncoder.encode(partsCsv, java.nio.charset.StandardCharsets.UTF_8));
        }
        return request(path.toString(), null).thenApply(response -> {
            if (response == null || response.statusCode() != 200 || response.body().length() > 65_536) return null;
            return ErsDeploymentProfile.fromJson(JsonParser.parseString(response.body()).getAsJsonObject());
        }).exceptionally(error -> null);
    }

    public static CompletableFuture<Boolean> validateKeyboardAssist(UUID player, UUID weekend, String digest, String key) {
        JsonObject proof = new JsonObject();
        proof.addProperty("player", player.toString());
        proof.addProperty("weekend", weekend.toString());
        proof.addProperty("digest", digest);
        proof.addProperty("key", key);
        return request("/api/game/keyboard-assist", proof).thenApply(response -> {
            if (response == null || response.statusCode() != 200 || response.body().length() > 256) return false;
            var valid = JsonParser.parseString(response.body()).getAsJsonObject().get("valid");
            return valid != null && valid.isJsonPrimitive() && valid.getAsJsonPrimitive().isBoolean() && valid.getAsBoolean();
        }).exceptionally(error -> false);
    }

    private static final String SHARED_VAULT_FILE = "openwheelracing-vault.properties";

    private static Properties readSharedConfig() {
        Properties props = new Properties();
        try {
            Path file = FMLPaths.CONFIGDIR.get().resolve(SHARED_VAULT_FILE);
            if (Files.isRegularFile(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    props.load(in);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back cleanly if config directory is unavailable in unit tests or offline runs.
        }
        return props;
    }

    private static CompletableFuture<HttpResponse<String>> request(String path, JsonObject operation) {
        String origin = System.getenv("OWR_VAULT_ORIGIN");
        String token = System.getenv("OWR_VAULT_TOKEN");
        if (origin == null || origin.isBlank() || token == null || token.isBlank()) {
            Properties shared = readSharedConfig();
            if (origin == null || origin.isBlank()) origin = shared.getProperty("origin");
            if (token == null || token.isBlank()) token = shared.getProperty("token");
        }
        if (origin != null) origin = origin.trim();
        if (token != null) token = token.trim();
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

            HttpRequest.Builder request = HttpRequest.newBuilder(base.resolve(path))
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
                String driver = row.has("driver") && !row.get("driver").isJsonNull() ? row.get("driver").getAsString() : "";
                if (driver.length() > 64) driver = driver.substring(0, 64);
                boolean allowed = row.has("allowed") && row.get("allowed").getAsBoolean();
                if (code.length() <= 36) cars.add(new CarChoice(UUID.fromString(row.get("id").getAsString()), code, driver, allowed));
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
