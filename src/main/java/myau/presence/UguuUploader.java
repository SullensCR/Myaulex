package myau.presence;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Uploads one validated server favicon to Uguu and returns the public HTTPS image URL.
 *
 * <p>The file part is named {@code files[]}, as Uguu's multipart endpoint expects. Only the favicon
 * image is sent; the server address and other presence metadata never leave the client.</p>
 */
public final class UguuUploader implements PresenceEngine.Uploader {
    static final String ENDPOINT = "https://uguu.se/upload";
    private static final int MAX_RESPONSE = 65_536;

    @Override
    public String upload(byte[] png) throws IOException {
        if (png == null || png.length == 0) throw new IOException("No server favicon to upload");
        String boundary = "myaulex-" + UUID.randomUUID();
        byte[] body = body(boundary, png);

        HttpURLConnection connection = (HttpURLConnection) URI.create(ENDPOINT).toURL().openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(10_000);
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Myaulex/2");
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("Uguu upload failed with HTTP " + status);
            String response;
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_RESPONSE + 1);
                if (bytes.length > MAX_RESPONSE) throw new IOException("Oversized Uguu response");
                response = new String(bytes, StandardCharsets.UTF_8);
            }
            return url(response);
        } finally {
            connection.disconnect();
        }
    }

    /** Accepts only a success response whose first file is an HTTPS image URL. */
    static String url(String response) throws IOException {
        JsonElement root;
        try {
            root = JsonParser.parseString(response);
        } catch (RuntimeException invalid) {
            throw new IOException("Uguu returned invalid JSON", invalid);
        }
        if (!root.isJsonObject()) throw new IOException("Uguu returned an unexpected response");
        JsonObject object = root.getAsJsonObject();
        if (!object.has("success") || !object.get("success").isJsonPrimitive()
                || !object.getAsJsonPrimitive("success").isBoolean()
                || !object.get("success").getAsBoolean()) {
            throw new IOException("Uguu did not accept the upload");
        }
        JsonArray files = object.getAsJsonArray("files");
        if (files == null || files.isEmpty() || !files.get(0).isJsonObject())
            throw new IOException("Uguu returned no uploaded file");
        JsonObject file = files.get(0).getAsJsonObject();
        if (!file.has("url") || !file.get("url").isJsonPrimitive()
                || !file.getAsJsonPrimitive("url").isString())
            throw new IOException("Uguu returned no image URL");
        String url = file.get("url").getAsString().trim();
        if (!PresenceEngine.secure(url)) throw new IOException("Uguu returned an unusable image URL");
        return url;
    }

    static byte[] body(String boundary, byte[] png) {
        byte[] head = ("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"files[]\"; filename=\"icon.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[head.length + png.length + tail.length];
        System.arraycopy(head, 0, body, 0, head.length);
        System.arraycopy(png, 0, body, head.length, png.length);
        System.arraycopy(tail, 0, body, head.length + png.length, tail.length);
        return body;
    }
}
