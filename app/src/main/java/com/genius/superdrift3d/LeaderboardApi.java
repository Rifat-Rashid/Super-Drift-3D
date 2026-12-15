package com.genius.superdrift3d;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Small JSON requests to the configured Worker. Never forward a guest token on a redirect. */
interface LeaderboardApi {
    String request(String method, String address, String body, String token) throws IOException;

    final class Failure extends IOException {
        final int status, retryAfter;
        Failure(int status, int retryAfter) {
            this.status = status;
            this.retryAfter = retryAfter;
        }
    }

    static String http(String method, String address, String body, String token) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(4000);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", "application/json");
            if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(data.length);
                connection.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = connection.getOutputStream()) { out.write(data); }
            }
            int status = connection.getResponseCode();
            if (status != ("POST".equals(method) ? 201 : 200))
                throw new Failure(status, connection.getHeaderFieldInt("Retry-After", 0));
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = new byte[8192];
                int n = 0, count;
                while (n < bytes.length && (count = input.read(bytes, n, bytes.length - n)) != -1) n += count;
                if (n == bytes.length) throw new IOException("Oversized response");
                return new String(bytes, 0, n, StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}
