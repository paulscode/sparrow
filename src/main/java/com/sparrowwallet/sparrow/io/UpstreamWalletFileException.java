package com.sparrowwallet.sparrow.io;

/**
 * A wallet file whose database history says it was written by upstream Sparrow, found before anything in it was changed.
 *
 * <p>Upstream and this build number their database migrations in one sequence without coordinating. Upstream 2.5.7 records its
 * own migration as version 11, which is this build's V11__UnifiedSigHash, so a file from upstream 2.5.7 or later cannot be
 * migrated here at all. A file from upstream 2.5.6 or earlier can, but migrating it gives it this build's version 11, after which
 * upstream 2.5.7 and later refuse it. Upstream's own folders are recognised by UpstreamWallets before a file is opened; this covers
 * a file kept anywhere else.
 */
public class UpstreamWalletFileException extends StorageException {
    public enum Kind {
        /** Last written by upstream Sparrow 2.5.6 or earlier, or by this build before it added its own version 11: a copy can be opened */
        OLDER,
        /** Written by upstream Sparrow 2.5.7 or later, whose version 11 is not this build's: it cannot be opened here */
        NEWER
    }

    private final Kind kind;

    public UpstreamWalletFileException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }
}
