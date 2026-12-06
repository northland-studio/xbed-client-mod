package top.xuanjian.xbed.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;

/** Gson 统一入口，避免各处 new Gson() 造成格式不一致。 */
public final class Json {

    public static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .disableHtmlEscaping()
            .create();

    public static final Gson PRETTY = new GsonBuilder()
            .serializeNulls()
            .disableHtmlEscaping()
            .setPrettyPrinting()
            .create();

    private Json() {
    }

    public static <T> T read(File file, Class<T> type) throws IOException {
        return GSON.fromJson(Io.read(file), type);
    }

    public static void write(File file, Object value) throws IOException {
        Io.writeAtomic(file, PRETTY.toJson(value));
    }

    public static String str(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    public static String str(JsonObject obj, String key, String def) {
        String v = str(obj, key);
        return v == null ? def : v;
    }

    public static long lng(JsonObject obj, String key, long def) {
        JsonElement e = obj.get(key);
        return e == null || e.isJsonNull() ? def : e.getAsLong();
    }

    public static int integer(JsonObject obj, String key, int def) {
        JsonElement e = obj.get(key);
        return e == null || e.isJsonNull() ? def : e.getAsInt();
    }

    public static boolean bool(JsonObject obj, String key, boolean def) {
        JsonElement e = obj.get(key);
        return e == null || e.isJsonNull() ? def : e.getAsBoolean();
    }

    public static JsonObject obj(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }
}
