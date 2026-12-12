package com.sparrowwallet.sparrow.transaction;

import com.sparrowwallet.drongo.protocol.SigHash;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * A PSBT paying a silent payment address has its inputs set to ALL as the transaction tab opens. The opt-in has
 * to survive that, or every opted-in silent payment send is signed without replay protection.
 */
public class SilentPaymentSigHashTest {
    @Test
    public void optedInAllIsKept() {
        Assertions.assertEquals(SigHash.UNIFIED_ALL, HeadersController.silentPaymentSigHashFor(SigHash.UNIFIED_ALL, SigHash.ALL, false));
        Assertions.assertEquals(SigHash.UNIFIED_ALL, HeadersController.silentPaymentSigHashFor(SigHash.UNIFIED_ALL, SigHash.DEFAULT, true));
    }

    @Test
    public void plainAllAndDefaultAreKept() {
        Assertions.assertEquals(SigHash.ALL, HeadersController.silentPaymentSigHashFor(SigHash.ALL, SigHash.ALL, false));
        Assertions.assertEquals(SigHash.DEFAULT, HeadersController.silentPaymentSigHashFor(SigHash.DEFAULT, SigHash.DEFAULT, true));
    }

    @Test
    public void otherTypesBecomeAllKeepingTheOptIn() {
        Assertions.assertEquals(SigHash.UNIFIED_ALL, HeadersController.silentPaymentSigHashFor(SigHash.UNIFIED_NONE, SigHash.ALL, false));
        Assertions.assertEquals(SigHash.UNIFIED_ALL, HeadersController.silentPaymentSigHashFor(SigHash.UNIFIED_ANYONECANPAY_SINGLE, SigHash.DEFAULT, true));
        Assertions.assertEquals(SigHash.ALL, HeadersController.silentPaymentSigHashFor(SigHash.NONE, SigHash.ALL, false));
        Assertions.assertEquals(SigHash.DEFAULT, HeadersController.silentPaymentSigHashFor(SigHash.ANYONECANPAY_ALL, SigHash.DEFAULT, true));
        //A legacy input in a PSBT with a taproot input cannot sign DEFAULT
        Assertions.assertEquals(SigHash.ALL, HeadersController.silentPaymentSigHashFor(SigHash.SINGLE, SigHash.DEFAULT, false));
    }

    @Test
    public void theOfferedTypeFollowsTheOptIn() {
        Assertions.assertEquals(SigHash.UNIFIED_ALL, HeadersController.recommendedSigHashFor(SigHash.DEFAULT, SigHash.UNIFIED_ALL));
        Assertions.assertEquals(SigHash.ALL, HeadersController.recommendedSigHashFor(SigHash.ALL, SigHash.NONE));
    }
}
