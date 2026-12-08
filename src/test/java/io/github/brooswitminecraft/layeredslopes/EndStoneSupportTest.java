package io.github.brooswitminecraft.layeredslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class EndStoneSupportTest {
    @Test
    void supportedBelowIsOrdinaryRegardlessOfAbove() {
        assertEquals(EndStoneSupport.Action.ORDINARY, EndStoneSupport.resolve(true, true));
        assertEquals(EndStoneSupport.Action.ORDINARY, EndStoneSupport.resolve(true, false));
    }

    @Test
    void unsupportedBelowButSupportedAboveLayersUpward() {
        assertEquals(EndStoneSupport.Action.LAYER_UPWARD, EndStoneSupport.resolve(false, true));
    }

    @Test
    void unsupportedOnBothSidesFalls() {
        assertEquals(EndStoneSupport.Action.FALL, EndStoneSupport.resolve(false, false));
    }

    @Test
    void mergeFitsWithinOneBlockWhenCombinedDoesNotOverflow() {
        assertEquals(10, EndStoneSupport.mergedLayers(4, 6));
        assertEquals(0, EndStoneSupport.overflowLayers(4, 6));
    }

    @Test
    void mergeCapsAtAFullBlockAndReturnsTheOverflow() {
        assertEquals(16, EndStoneSupport.mergedLayers(12, 10));
        assertEquals(6, EndStoneSupport.overflowLayers(12, 10));
    }

    @Test
    void mergeExactlyFillingTheBlockHasNoOverflow() {
        assertEquals(16, EndStoneSupport.mergedLayers(6, 10));
        assertEquals(0, EndStoneSupport.overflowLayers(6, 10));
    }

    @Test
    void mergePreservesTotalLayerCountAcrossLandingAndOverflow() {
        int falling = 13;
        int landing = 9;
        int merged = EndStoneSupport.mergedLayers(falling, landing);
        int overflow = EndStoneSupport.overflowLayers(falling, landing);
        assertEquals(falling + landing, merged + overflow);
    }
}
