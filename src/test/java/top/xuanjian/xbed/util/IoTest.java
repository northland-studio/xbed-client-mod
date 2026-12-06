package top.xuanjian.xbed.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class IoTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void sha256MatchesKnownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Io.sha256("abc".getBytes()));
    }

    @Test
    public void writeAtomicCreatesParentAndLeavesNoTemp() throws Exception {
        File target = new File(tmp.getRoot(), "a/b/c.json");
        Io.writeAtomic(target, "{\"k\":1}");
        assertTrue(target.isFile());
        assertEquals("{\"k\":1}", Io.read(target));
        assertEquals(0, target.getParentFile().listFiles((d, n) -> n.endsWith(".tmp")).length);
    }

    @Test
    public void sha256OfFileMatchesBytes() throws Exception {
        File f = tmp.newFile("x.bin");
        Io.writeAtomic(f, "abc");
        assertEquals(Io.sha256("abc".getBytes()), Io.sha256(f));
    }
}
