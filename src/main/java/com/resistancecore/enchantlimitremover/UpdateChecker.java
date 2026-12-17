package com.resistancecore.enchantlimitremover;

import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Compares the running version with the latest GitHub release. */
final class UpdateChecker {

    private static final String REPO = "resistancecoreplugin/enchantlimitremover";

    private UpdateChecker() {
    }

    static void run(EnchantLimitRemover plugin) {
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                String latest = fetchLatest();
                String current = plugin.getPluginMeta().getVersion();
                if (latest != null && isNewer(latest, current)) {
                    plugin.getLogger().info("Version " + latest + " is available (you have " + current
                            + "): https://github.com/" + REPO + "/releases");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                plugin.debug("Update check failed: " + e);
            }
        });
    }

    private static String fetchLatest() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + REPO + "/releases/latest"))
                .header("Accept", "application/vnd.github+json")
                .timeout(Duration.ofSeconds(10))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            // 404 until the first release exists
            if (response.statusCode() != 200) {
                return null;
            }
            return JsonParser.parseString(response.body()).getAsJsonObject().get("tag_name").getAsString();
        }
    }

    /** Release tags look like "2.5" or "v2.5.1". */
    static boolean isNewer(String latest, String current) {
        String[] a = latest.replaceAll("[^0-9.]", "").split("\\.");
        String[] b = current.replaceAll("[^0-9.]", "").split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }
}
