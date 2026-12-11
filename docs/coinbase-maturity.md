# Mined coins and the long maturity rule

If you mine on the BLAKE2b chain and have your pool or node pay rewards to this wallet, read this.
A newly mined coin on this chain cannot be spent for months, not the hundred blocks Bitcoin has always
used. This page explains the rule, and what the wallet shows you while a coin waits.

## The rule

Every block reward (a coinbase output) has to reach a certain depth before it can be spent. On
Bitcoin that depth has always been 100 blocks, about sixteen hours. Bitcoin Knots, the node software
this chain runs, holds rewards much longer for now:

| Reward mined at | Spendable after | Roughly |
|---|---|---|
| Below block 979919 | 6480 blocks | 45 days |
| Block 979919 or later | 25920 blocks | 180 days |

The depth is counted from the block the reward was mined in. A reward mined at block 980000, for
example, can first be spent in block 1005920.

The long rule is tied to the reduced data rules (RDTS), which expire on 1 September 2027. Rewards mined
after that go back to 100 blocks. This release does not yet know about that date, so for rewards mined
after it the wallet will show the 180 day wait until a later release fixes that. It errs by holding a
coin too long, never by offering one too early.

Testnet4 holds every reward for 3395 blocks, whatever its height. Testnet3, signet and regtest keep the
usual 100 blocks.

### Why the wallet follows relay, not consensus

Knots enforces the rule in two places. Consensus, which decides whether a block is valid, only applies
it within certain heights. Relay, which decides whether a node accepts a transaction into its mempool
and passes it on, applies the depths above to every reward. Relay is never the weaker of the two, and
a transaction no node will relay never gets mined, so the wallet uses the relay depths. That is also
why rewards mined before the rule existed are held to 6480 blocks.

## What the wallet shows

A reward that is still waiting is yours and stays in your balance. The wallet marks it and will not
spend it:

- **Balance.** The Transactions and UTXOs tabs show an **Immature** line under the balance with the
  amount that can't be spent yet. It only appears when there is something to show.
- **UTXOs tab.** The coin's row is greyed out and can't be selected. Its date column reads, for
  example, "Immature (about 6 weeks)". Hover over it to see the block it was mined in, the block it
  becomes spendable in, and the rule that holds it.
- **Transactions tab.** Hover over a reward's amount: the tooltip says "immature coinbase, spendable
  from block N" with an estimate of the wait.
- **Send tab.** If you try to send more than your spendable coins cover, the message names the
  immature amount instead of just "Insufficient Inputs".
- **Sparrow Server (terminal).** The UTXOs screen has an Immature line and marks each waiting coin.

Waiting times are estimates at ten minutes a block, always rounded and given as "about". The block
height is the exact figure; the time is a guide.

## If a spend is refused

If a node refuses a transaction with `bad-txns-premature-spend-of-coinbase`, it is holding one of the
coins to a longer depth than this build expects. That can happen when Knots changes the schedule,
which it has done more than once. Check for a newer release of this wallet, and don't try to work around
it: the node will keep refusing the spend until the coin reaches the depth it wants.
