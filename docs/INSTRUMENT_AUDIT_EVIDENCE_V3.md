# Instrument audit and evidence V3
State: SOURCE_CANDIDATE. Parent: afdf73fcd0d940a87932a9b4f8a38e5e3c0ba9d1. claim_allowed=false.
SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1

The existing instrument model executes deterministic, typed processing, not AI training. 22_audit_queue.csv groups retained rejected rows by item and reason, no numeric payload, and respects the sensitive export checkbox. It routes to PLATFORM_AUTHORITY, SYNTHETIC_ISOLATION, CLOCK_PROVENANCE, METROLOGY, CONTEXT_IDENTITY or INSTRUMENT_CAPABILITY. Every row is REVIEW_REQUIRED, claim_allowed=false. No reviewer is assigned automatically; review and resolution require independent evidence. Accepted rows are descriptive only; acceptance is not physical certification. Retention bounds mean older rejected rows can be evicted: this is not an immutable full-session audit ledger.

99_sha256.txt contains SHA-256 of exact exported member bytes except itself, including history members and audit queue. Reuses LowSha256 and existing ZIP serializer. Not a signature or external timestamp. Host test uses independent JDK SHA/ZIP reader, duplicate and late-write falsifiers. Failed export retains existing error path. No RF, permissions, network, or ABI delta. Rollback: revert this commit, preserve existing evidence and older exports.

## Closure matrix (25 fronts; no invented percentage)
01 battery context: PR84 source/host; physical pending.
02 temporal derivatives: PR84 source/host; physical pending.
03 sensor inventory: existing bounded inventory; metadata and hardware identity pending.
04 environmental model: pending calibrated source and model.
05 thermal inference: pending identification and holdout.
06 diagnosis: public APIs only; privileged routes blocked.
07 synthetic positioning: existing mock exclusion; separate simulation pending.
08 datasheets: exact part numbers missing.
09 virtual masks: temporal deltas exist; multiscale pending.
10 custody: V3 member hashes and retained audit queue; full chain/readback pending.
11 stimulus families: existing sweep; expansions pending.
12 spectral harmonics: existing Welch/Goertzel; expansion pending.
13 echo: existing relative lag; time/geometry gate pending.
14 spatial reconstruction: underdetermined; independent observations required.
15 vocal rack: existing voice-motion visualization; articulation model pending.
16 tuning: existing conservative room guard; physical validation pending.
17 RF: cached public metadata only; raw CSI/IQ unknown.
18 authorized network lab: current contract disallows active RF experiments; review separately.
19 GNSS/geospatial: existing survey; further model/validation pending.
20 fusion: pending aligned measurements.
21 layout: existing adaptive surface; integration pending.
22 orchestration: existing gate; cross-session scheduler pending.
23 intent provenance: requirements above, no private transcripts published; private source mapping pending.
24 federation: no write performed; authorized private destination required.
25 delivery: exact-head CI, APK, device and independent review separate.
