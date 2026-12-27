package io.github.josephgyimah.gameboost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ServiceListTest {
    private static final String OURS = "a.boost/a.boost.Helper";
    private static final String OTHERS = "x.reader/x.reader.Talk:y.tools/.Click";

    @Test
    public void addsOursAndKeepsTheOthers() {
        assertEquals(OTHERS + ":" + OURS, ServiceList.with(OTHERS, OURS));
        assertEquals(OURS, ServiceList.with(null, OURS));
        assertEquals(OURS, ServiceList.with("", OURS));
    }

    @Test
    public void neverAddsItTwice() {
        assertEquals("a.boost/.Helper:" + OTHERS, ServiceList.with("a.boost/.Helper:" + OTHERS, OURS));
        assertTrue(ServiceList.has(OTHERS + ":" + OURS, OURS));
        assertFalse(ServiceList.has(OTHERS, OURS));
        assertFalse(ServiceList.has("a.boost/a.boost.HelperTwo", OURS));
    }

    @Test
    public void removesOnlyOurs() {
        assertEquals(OTHERS, ServiceList.without("x.reader/x.reader.Talk:" + OURS + ":y.tools/.Click", OURS));
        assertEquals("", ServiceList.without(OURS, OURS));
        assertEquals("", ServiceList.without(null, OURS));
    }
}
