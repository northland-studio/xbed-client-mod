package top.xuanjian.xbed.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 极简 HTTP 封装（HttpURLConnection，Java 8 可用，不引入第三方依赖）。 */
public final class Http {

    private Http() {
    }

    public static class Response {
        public final int code;
        public final String body;
        public final Map<String, List<String>> headers;

        Response(int code, String body, Map<String, List<String>> headers) {
            this.code = code;
            this.body = body;
            this.headers = headers;
        }

        public boolean ok() {
            return code >= 200 && code < 300;
        }

        public String header(String name) {
            if (headers == null) {
                return null;
            }
            for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty()) {
                    return e.getValue().get(0);
                }
            }
            return null;
        }
    }

    public static String formEncode(Map<String, String> form) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : form.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            try {
                sb.append(URLEncoder.encode(e.getKey(), "UTF-8"))
                        .append('=')
                        .append(URLEncoder.encode(e.getValue(), "UTF-8"));
            } catch (java.io.UnsupportedEncodingException ex) {
                throw new IllegalStateException(ex);
            }
        }
        return sb.toString();
    }

    public static Response postForm(String url, Map<String, String> form, Map<String, String> headers,
                                    int connectTimeoutMs, int readTimeoutMs) throws IOException {
        return request("POST", url, formEncode(form).getBytes(StandardCharsets.UTF_8),
                "application/x-www-form-urlencoded", headers, connectTimeoutMs, readTimeoutMs);
    }

    public static Response postJson(String url, String json, Map<String, String> headers,
                                    int connectTimeoutMs, int readTimeoutMs) throws IOException {
        return request("POST", url, json.getBytes(StandardCharsets.UTF_8),
                "application/json", headers, connectTimeoutMs, readTimeoutMs);
    }

    public static Response get(String url, Map<String, String> headers,
                               int connectTimeoutMs, int readTimeoutMs) throws IOException {
        return request("GET", url, null, null, headers, connectTimeoutMs, readTimeoutMs);
    }

    public static Response request(String method, String url, byte[] body, String contentType,
                                   Map<String, String> headers, int connectTimeoutMs, int readTimeoutMs)
            throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", "xbed-client-mod/0.1 (+https://github.com/northland-studio/xbed-client-mod)");
        conn.setRequestProperty("Accept", "application/json");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getValue() != null) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
        }
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", contentType);
            conn.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body);
            }
        }

        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = in == null ? "" : readAll(in);
        Map<String, List<String>> hdrs = new LinkedHashMap<String, List<String>>(conn.getHeaderFields());
        conn.disconnect();
        return new Response(code, text, hdrs);
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
