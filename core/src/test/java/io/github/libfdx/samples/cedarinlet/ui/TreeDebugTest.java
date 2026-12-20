package io.github.libfdx.samples.cedarinlet.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TreeDebugTest {
    @Test
    void retainedTreesAreCountedOnceUntilCaptureIsReplacedOrDisabled() {
        var debug = new TreeDebug();
        assertFalse(debug.begin(false, false, .1f));
        assertNull(debug.layer(false));
        assertNull(debug.layer(true));
        assertTrue(debug.begin(true, false, .01f));
        var capture = debug.layer(true);
        capture.cards = 123456;
        capture.cardBatches = 198;
        capture.localTrees.set(3);
        var live = debug.layer(false);
        live.localTrees.set(3);
        assertTrue(debug.update(true));
        assertFalse(debug.begin(true, false, .01f));
        assertNull(debug.layer(false));
        assertFalse(debug.update(true));
        assertFalse(debug.begin(true, false, .25f));
        assertFalse(debug.update(true), "The same local tree remains in the capture");
        assertFalse(debug.begin(true, false, .25f));
        assertTrue(debug.update(false));
        assertTrue(debug.begin(true, true, 0));
        assertEquals(0, debug.layer(true).cards);
        assertFalse(debug.update(true));
        assertFalse(debug.begin(false, true, 0));
        assertNull(debug.layer(true));
        assertTrue(debug.colors());
        assertTrue(debug.begin(false, false, 0));
        assertFalse(debug.colors());
    }

}
