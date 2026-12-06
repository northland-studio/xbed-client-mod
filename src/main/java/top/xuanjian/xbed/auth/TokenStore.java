package top.xuanjian.xbed.auth;

import top.xuanjian.xbed.util.Io;
import top.xuanjian.xbed.util.Json;
import top.xuanjian.xbed.util.Logs;

import java.io.File;
import java.io.IOException;

/** tokens.json 的读写。文件权限尽量收紧到仅本人可读写。 */
public class TokenStore {

    private final File file;

    public TokenStore(File file) {
        this.file = file;
    }

    public Token load() {
        if (!file.isFile()) {
            return new Token();
        }
        try {
            Token token = Json.read(file, Token.class);
            return token == null ? new Token() : token;
        } catch (IOException e) {
            Logs.error("读取令牌文件失败: " + file.getName(), e);
            return new Token();
        }
    }

    public void save(Token token) {
        try {
            Json.write(file, token);
            restrict(file);
        } catch (IOException e) {
            Logs.error("写入令牌文件失败", e);
        }
    }

    public void clear() {
        Io.deleteQuietly(file);
    }

    private static void restrict(File f) {
        //noinspection ResultOfMethodCallIgnored
        f.setReadable(false, false);
        //noinspection ResultOfMethodCallIgnored
        f.setReadable(true, true);
        //noinspection ResultOfMethodCallIgnored
        f.setWritable(false, false);
        //noinspection ResultOfMethodCallIgnored
        f.setWritable(true, true);
        //noinspection ResultOfMethodCallIgnored
        f.setExecutable(false, false);
    }
}
