# Compact WaveLab — 2026-12-02

Predecessor main: `3ba50bbc8a595a5ce2baa802312ff7ea7f8a9232` (PR #92). Branch `refactor/wavelab-compact-session-20261202`. Scope: source candidate, claim_allowed=false.

- Fixed transport, persistent spectrum, one configuration dialog with explicit motion opt-in; optional visual overlays are not separate captures. Native touch targets preserved.
- Controlled study: select sensor, energy and passive radio/GNSS groups before starting. Existing 10-trial randomization, safety, PCM, replay and custody remain; no causal or SPL promotion.
- Timbre descriptors and profile export remain observational; guide uses only fixed robotic C renderer, 1 kHz carrier indexed by remaining phone frames, 3/4 gain, existing nine-word ABI. Legacy native renderer retained for technical compatibility only, not speaker UI. Exact carrier oracle and block continuity test added.
- Manual in app and repository. No new dependencies, permission or network paths; no raw PCM deletion. APK size, device accessibility, physical voice perception, all cross-domain measurements and end-to-end capture NOT_RUN. No release or merge claimed.
- Acceptance: exact-head CI and APK SHA/size, Android 10/15, font scale/TalkBack, screen orientation, REC/stop always accessible, denial/cancel/background, no unintended sensor start, synthetic listening tests, independent scientific replay; rollback by not merging or reviewed revert.
