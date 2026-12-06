package top.xuanjian.xbed.config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ClientConfigTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void defaultsHaveNoGuessedEndpoints() {
        ClientConfig cfg = new ClientConfig();
        assertFalse(cfg.isApiConfigured());
        assertFalse(cfg.isAuthConfigured());
        assertEquals("", cfg.api.baseUrl);
        assertNull(cfg.resolveLogDirOverride());
        assertTrue(cfg.capture.autoRecord);
        assertTrue(cfg.capture.autoUpload);
        assertFalse("日志采集必须默认关闭", cfg.capture.logCapture);
        assertFalse(cfg.capture.logConsentAccepted);
    }

    @Test
    public void authDefaultsMatchServerContract() {
        ClientConfig cfg = new ClientConfig();
        assertEquals(2000, cfg.auth.pollIntervalMs);
        assertEquals(180000L, cfg.auth.authorizationTimeoutMs);
        assertEquals("", cfg.auth.deviceName);
        assertEquals("0.3.0", cfg.auth.clientVersion);
        assertEquals(600000, cfg.api.uploadTimeoutMs);
    }

    @Test
    public void missingFileFallsBackToDefaults() {
        ClientConfig cfg = ClientConfig.load(new File(tmp.getRoot(), "nope.json"));
        assertFalse(cfg.isApiConfigured());
    }

    @Test
    public void roundTripsAndIgnoresUnknownFields() throws Exception {
        File file = new File(tmp.getRoot(), "config.json");
        ClientConfig cfg = new ClientConfig();
        cfg.api.baseUrl = "https://xbed.example.test";
        cfg.auth.deviceName = "我的电脑";
        cfg.capture.logDirOverride = "/tmp/logs";
        cfg.capture.logCapture = true;
        cfg.save(file);

        ClientConfig loaded = ClientConfig.load(file);
        assertTrue(loaded.isApiConfigured());
        assertTrue("授权只依赖 api.baseUrl", loaded.isAuthConfigured());
        assertEquals("我的电脑", loaded.auth.deviceName);
        assertEquals(new File("/tmp/logs"), loaded.resolveLogDirOverride());
        assertTrue(loaded.capture.logCapture);
    }

    @Test
    public void legacyOAuthSectionIsIgnored() throws Exception {
        File file = tmp.newFile("legacy.json");
        top.xuanjian.xbed.util.Io.writeAtomic(file,
                "{\"oauth\":{\"clientId\":\"old\",\"redirectPort\":17667},\"api\":{\"baseUrl\":\"https://a.test\"}}");
        ClientConfig cfg = ClientConfig.load(file);
        assertTrue(cfg.isAuthConfigured());
        assertEquals(2000, cfg.auth.pollIntervalMs);
    }

    @Test
    public void corruptFileFallsBackToDefaults() throws Exception {
        File file = tmp.newFile("config.json");
        top.xuanjian.xbed.util.Io.writeAtomic(file, "{ broken");
        ClientConfig cfg = ClientConfig.load(file);
        assertFalse(cfg.isApiConfigured());
        assertTrue(cfg.capture.autoRecord);
    }

    @Test
    public void partialJsonKeepsSaneDefaults() throws Exception {
        File file = tmp.newFile("partial.json");
        top.xuanjian.xbed.util.Io.writeAtomic(file, "{\"api\":{\"baseUrl\":\"https://a.test\"}}");
        ClientConfig cfg = ClientConfig.load(file);
        assertTrue(cfg.isApiConfigured());
        assertEquals(8, cfg.upload.maxAttempts);
        assertEquals(30000, cfg.api.readTimeoutMs);
    }
}
