package com.aruno.foolquest.widget.next;

import android.content.Context;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Ledger result API transport: GET /state and POST /ops, Bearer key. */
final class ResultApi implements ResultSyncCore.Transport {
    static final String BASE =
        "https://aruno-consolidated-ledger-api.45kikurage.workers.dev/api/v1/result";
    private static final int MAX_BYTES = 4_000_000;
    private final String token;

    private ResultApi(String token) { this.token = token; }

    /** Null when no key is configured on this device. */
    static ResultApi create(Context c) {
        String token = ResultToken.get(c);
        return token == null ? null : new ResultApi(token);
    }

    public ResultSyncCore.Response getState() throws Exception {
        return request("GET", BASE + "/state", null);
    }
    public ResultSyncCore.Response postOps(JSONObject request) throws Exception {
        return request("POST", BASE + "/ops", request.toString());
    }

    private ResultSyncCore.Response request(String method, String url, String body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
            }
            int status = connection.getResponseCode();
            String raw = readBody(status >= 400 ? connection.getErrorStream()
                : connection.getInputStream());
            JSONObject parsed = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            return new ResultSyncCore.Response(status, parsed);
        } finally {
            connection.disconnect();
        }
    }

    private static String readBody(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        long deadline = System.nanoTime() + 15000L * 1000000L;
        try (InputStream input = in) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = input.read(buffer)) != -1) {
                if (System.nanoTime() > deadline)
                    throw new java.net.SocketTimeoutException("Response deadline");
                if (bytes.size() + n > MAX_BYTES) throw new IOException("Response too large");
                bytes.write(buffer, 0, n);
            }
        }
        return bytes.toString("UTF-8");
    }
}
