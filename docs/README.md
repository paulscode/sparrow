## Sparrow Wallet Repository Docs

Note that most documentation for the project can be found at https://sparrowwallet.com/docs/. 
The documentation here is mainly developer-related resources.

That documentation is upstream Sparrow's, and covers this fork wherever the two behave the same,
which is nearly everywhere. It does not describe what this build changes in order to follow the
BLAKE2b chain. For that, see the [README](../README.md).

### [Replay protection for a hardware wallet that can't sign the opt-in](split-with-a-hardware-wallet.md)

How to split coins held by a hardware wallet whose firmware can't sign the opt-in, so a spend on this chain can't be copied to the other.

### [Mined coins and the long maturity rule](coinbase-maturity.md)

For miners: how long block rewards are held on this chain, and what the wallet shows while they wait.

### [Reproducible builds](reproducible.md)

Documentation to create and verify a build of the project against the released binaries.



