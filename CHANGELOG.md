# Changelog

## Unreleased: review pass

### Fixed
- **The project did not compile on Java 17**, although the README and `build.gradle` target 17.
  `Params.symbol()` called `PrintStream.charset()`, which exists only from Java 18. It now reads the
  `stdout.encoding` / `sun.stdout.encoding` properties instead. Confirmed on a real JDK 17.
- **`gdp=NaN` in a feed file counted as a valid reading of 0.** `Math.round(NaN)` is 0, which passes the range
  check. `EconomyIndex.readFeed` (and `readQuote`) now refuse NaN and infinities, so the whole file is ignored.
- **`./test.sh` tested stale code**: it only rebuilt when `out/` did not exist. It now always rebuilds.
- **`build.gradle` did not run `DeflationTest`** (and its header said three suites). It now runs all four.
- **Wallet creation could leave an empty or half-written file** (disk full, I/O error), which then blocked
  re-creation and could never be opened. The file is now removed on failure and flushed to disk on success.
- **A truncated or hand-edited wallet file** raised a raw `IndexOutOfBoundsException`; it is now a clean
  "malformed wallet file" error.
- **A mistyped password on `new` locked the wallet for good** (no recovery). A typed password for a new wallet
  is now asked twice, in both `Cli new` and the node's first start.
- **`--feed-hours 0` made the feed updater re-fetch in a tight loop**, hammering the World Bank and IMF. It must be >= 1.
- **A bad `wb.base` / `imf.base` URL killed the feed updater thread silently** (`URI.create` threw an unchecked
  exception). It is now reported per indicator, and any unexpected error is logged while the updater keeps running.
- **One failed gossip dropped a peer for good**, so a peer that was only busy (it sheds load by closing
  connections) or briefly unreachable was lost, and a node could end up with no peers to sync from.
  A peer is now forgotten after 3 failed contacts in a row; the removal is persisted to `peers.dat`.
- **Junk in `peers.dat` or a malformed `--peer` / `connect` argument** could throw inside gossip threads. Peer
  addresses are now validated (`host:port`, port 1..65535).
- **The node console reported a bad address as "invalid signature, or the fee is below the minimum".** It now
  says the address is malformed, and `send` / `sendgbu` validate it first, as the thin wallet already did.
- Command-line mistakes (`--port` with no value, `--port abc`, `--rpc` with no value) print a clear message
  instead of a stack trace; an invalid `-Dspeso.*` setting prints `invalid settings: ...`.
- `Json` is now strict where it claimed to be: `\u` escapes need exactly four hex digits (not `+1ab`),
  numbers follow the JSON grammar (no `007`, `+5`, `1.`).
- `Node.stop()` no longer throws when the node was never started.

### Added
- Startup validation of the `-Dspeso.*` overrides (`Params.checkTunables`): `initbits` within
  `MIN_BITS..MAX_BITS`, `retarget >= 4`, `blockms > 0`, `supplybase > 0`, `oraclewindow >= 2`. The README already
  said the retarget interval "must be >= 4", but nothing enforced it, and smaller values make the difficulty rule misbehave.
- 25 new checks (278 in total). Five of the fixes (NaN feed, JSON `\u` escapes, peer dropping, malformed wallet file,
  bad feed URL) were mutation-tested: the matching check fails when the fix is reverted.
- `bin/speso`, `bin/speso-wallet`, `bin/speso-feed` launchers (the README listed the missing launcher as a rough edge).
- GitHub Actions CI: build and test on JDK 17 and 21, plus a non-blocking Gradle job.
- `serialVersionUID` on the three exception classes (clears all `-Xlint:all` warnings).
- `.gitignore`: build output, IDE files, `*.zip`, key and wallet files.

### Not changed (noticed, left for the author)
- `scripts/update_speso_usability.sh` calls `update_speso_usability.py`, which is not in the repository.
- No lock stops two nodes from using the same `--data` directory at once.
- `Transaction` numeric fields accept `+5` / leading zeros on the wire (decoded and re-encoded canonically, so
  hashes and ids are unaffected, but the raw text of a gossiped transaction is not unique).
- Everything listed under "What this still does NOT solve" in the README and "Known gaps" in SECURITY.md.
