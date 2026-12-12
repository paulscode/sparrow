package com.sparrowwallet.sparrow.event;

import com.sparrowwallet.sparrow.ChainTip;

/**
 * A tip announced by a server that has already had one refused, and that does not simply extend the verified header store. It goes to the header sync
 * rather than to the rest of the application, which sees it as a NewBlockEvent only once the sync has linked it into the verified chain.
 */
public record UnlinkedTipEvent(ChainTip tip) {
}
