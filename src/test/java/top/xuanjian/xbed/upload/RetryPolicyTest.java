package top.xuanjian.xbed.upload;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RetryPolicyTest {

    private final RetryPolicy policy = new RetryPolicy(1000L, 300000L, 8);

    @Test
    public void delayDoublesUntilCap() {
        assertEquals(1000L, policy.delayFor(1));
        assertEquals(2000L, policy.delayFor(2));
        assertEquals(4000L, policy.delayFor(3));
        assertEquals(8000L, policy.delayFor(4));
        assertEquals(64000L, policy.delayFor(7));
        assertEquals(128000L, policy.delayFor(8));
        assertEquals(256000L, policy.delayFor(9));
        assertEquals(300000L, policy.delayFor(10));
        assertEquals(300000L, policy.delayFor(30));
    }

    @Test
    public void neverBelowInitial() {
        RetryPolicy p = new RetryPolicy(1L, 10L, 3);
        assertEquals(100L, p.delayFor(1));
    }

    @Test
    public void exhaustion() {
        assertFalse(policy.exhausted(0));
        assertFalse(policy.exhausted(7));
        assertTrue(policy.exhausted(8));
        assertEquals(8, policy.maxAttempts());
    }
}
