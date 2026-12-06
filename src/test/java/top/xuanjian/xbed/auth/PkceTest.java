package top.xuanjian.xbed.auth;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PkceTest {

    @Test
    public void verifierFitsRfc7636LengthAndCharset() {
        String v = Pkce.createVerifier();
        assertTrue(v.length() >= 43 && v.length() <= 128);
        assertTrue(v.matches("[A-Za-z0-9\\-_]+"));
    }

    @Test
    public void challengeIsBase64UrlOfSha256() throws Exception {
        String verifier = "test-verifier-1234567890";
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.US_ASCII));
        String expected = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        assertEquals(expected, Pkce.challengeS256(verifier));
    }

    @Test
    public void challengeIsStableAndHasNoPadding() {
        String c = Pkce.challengeS256("same");
        assertEquals(c, Pkce.challengeS256("same"));
        assertFalse(c.contains("="));
    }

    @Test
    public void stateIsUnique() {
        Set<String> seen = new HashSet<String>();
        for (int i = 0; i < 200; i++) {
            assertTrue(seen.add(Pkce.createState()));
        }
    }

    @Test
    public void safeEqualsHandlesNullAndDifferentLengths() {
        assertTrue(Pkce.safeEquals("abc", "abc"));
        assertFalse(Pkce.safeEquals("abc", "abd"));
        assertFalse(Pkce.safeEquals("abc", "abcd"));
        assertFalse(Pkce.safeEquals(null, "abc"));
        assertFalse(Pkce.safeEquals("abc", null));
    }
}
