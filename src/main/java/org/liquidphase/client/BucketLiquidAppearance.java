package org.liquidphase.client;

import org.liquidphase.LiquidPhaseConfig;
import org.liquidphase.sync.FillingSyncState;

/**
 * Whether the vanilla water/lava bucket items should currently be drawn and named as this mod's
 * liquid items (feature 3).
 * <p>
 * Feature 3 is two-sided: on a server without this mod (or with the feature turned off) the bucket
 * is still an ordinary vanilla bucket, so the client must show the vanilla bucket model and name.
 * The static resource overrides that map the bucket item to the liquid model are only the
 * appearance half; the handshake decides whether that appearance applies.
 */
public final class BucketLiquidAppearance {

    private BucketLiquidAppearance() {
    }

    public static boolean useLiquidItem() {
        LiquidPhaseConfig config = LiquidPhaseConfig.get();
        return config != null && config.liquidInteraction
            && FillingSyncState.serverSupportsFillings()
            && FillingSyncState.serverSupportsLiquidInteraction();
    }
}
