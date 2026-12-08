package io.github.brooswitminecraft.layeredslopes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LayeredSupportTest {
    @Test
    void supportedBelowIsOrdinaryRegardlessOfAbove() {
        assertEquals(LayeredSupport.Action.ORDINARY, LayeredSupport.resolve(true, true));
        assertEquals(LayeredSupport.Action.ORDINARY, LayeredSupport.resolve(true, false));
    }

    @Test
    void unsupportedBelowButSupportedAboveLayersUpward() {
        assertEquals(LayeredSupport.Action.LAYER_UPWARD, LayeredSupport.resolve(false, true));
    }

    @Test
    void unsupportedOnBothSidesFalls() {
        assertEquals(LayeredSupport.Action.FALL, LayeredSupport.resolve(false, false));
    }

    @Test
    void mergeFitsWithinOneBlockWhenCombinedDoesNotOverflow() {
        assertEquals(10, LayeredSupport.mergedLayers(4, 6));
        assertEquals(0, LayeredSupport.overflowLayers(4, 6));
    }

    @Test
    void mergeCapsAtAFullBlockAndReturnsTheOverflow() {
        assertEquals(16, LayeredSupport.mergedLayers(12, 10));
        assertEquals(6, LayeredSupport.overflowLayers(12, 10));
    }

    @Test
    void mergeExactlyFillingTheBlockHasNoOverflow() {
        assertEquals(16, LayeredSupport.mergedLayers(6, 10));
        assertEquals(0, LayeredSupport.overflowLayers(6, 10));
    }

    @Test
    void mergePreservesTotalLayerCountAcrossLandingAndOverflow() {
        int falling = 13;
        int landing = 9;
        int merged = LayeredSupport.mergedLayers(falling, landing);
        int overflow = LayeredSupport.overflowLayers(falling, landing);
        assertEquals(falling + landing, merged + overflow);
    }
}
