package top.xuanjian.xbed.lifecycle;

import top.xuanjian.xbed.util.Json;

import java.io.File;
import java.io.IOException;

/** cursor 持久化：客户端重启后从上次位置继续，避免漏事件或重复处理。 */
public class CursorStore {

    private final File file;
    private String cursor;

    public CursorStore(File file) {
        this.file = file;
        this.cursor = readFromDisk();
    }

    private String readFromDisk() {
        if (!file.isFile()) {
            return null;
        }
        try {
            com.google.gson.JsonObject obj = Json.read(file, com.google.gson.JsonObject.class);
            return obj == null ? null : Json.str(obj, "cursor", null);
        } catch (IOException e) {
            return null;
        }
    }

    public String get() {
        return cursor;
    }

    public void set(String value) {
        if (value == null || value.equals(cursor)) {
            return;
        }
        this.cursor = value;
        com.google.gson.JsonObject obj = new com.google.gson.JsonObject();
        obj.addProperty("cursor", value);
        try {
            Json.write(file, obj);
        } catch (IOException e) {
            top.xuanjian.xbed.util.Logs.error("写入 cursor 失败", e);
        }
    }
}
