# Branch reconciliation — 2026-11-30

Baseline main: `18c696d2e12206ac890d99e6e4a18100f44eb26f`. Original inventory: 86 non-main branches compared; 77 no exclusive commits; 9 divergent, 35 branch-local commits (not necessarily unique across branches). No deletion, reset or forced push.

| Historical head | Disposition |
|---|---|
| `812e5a754de4fb768cac8081a8f24f3494af10ed` PCM rail | PR #85, CI 46377786862 passed original HEAD; combined tree candidate 21ad2da726ed081ad6690745d34956b85952b0bc, CI 46378659606 separately required. |
| `63be182d77b61225ce60044a0b75fd63363b0775` warnings | Preserve bounded diagnostic policy in AGENTS.md. |
| `b20048445ef75573fadaf7ee1f85d8261a09bbcc` pro audio V1 | Modern context-based meter, gain and JNI already exist; do not restore global state or legacy build. |
| `f6e8241a47c130242b1c6581d0d487946a3979be` pro audio V2 | Both count/channel shifts present in current meter_core.c. No duplicate patch. |
| `f91e54dfc6f5fe90b5f90e55d78a3fc3a9373e8b` sensor V1 | V4 manifest, bounded probes and Gradle gate supersede two-permission V3. Correct stale security/navigation wording. |
| `72a0260b6e6fc8266b7e4514de9c124195525a5e` sensor V2 | Evidence fields and current permission gate present; do not remove WaveLab permissions. |
| `2f8452baade01b1ff3bdef68a78df8b0394fc596` custody | Current authorial ZIP32 and one embedded raw item vs referenced APK/artifacts supersede old ZIP/JDK and inaccurate embedded count. |
| `bab76c42f12dc8f7b0fd8ecab0b81ef8013f6f54` WaveLab audit | Historical archive audit: 5 ZIP CRC passes, 1 audio observation timestamp; not five PCM acquisitions. Modern WaveLabSessionActivity records raw PCM SHA and audio timestamp; legacy snapshot identity remains a separate gap. No raw/private capture data or per-device timestamps replicated. |
| `fab3f7be1457986721176090378d3ec6b1142a53` attestation | Candidate introduces OIDC and attestation write privileges; retain source branch, do not change workflow permissions without specific approval and same-source proof. PR event SHA and explicit checkout may differ. |

Provider ruleset 26786374 readback: active, main, no bypass actors, strict checks 00 plan and gate/build, PR required, zero approving reviews. Independent review and negative enforcement proof are separate; issue #66 remains open. No rules changed.

R3: F_ok=source/ancestry and policy readback; F_gap=exact candidate CI, attestation authorization, legacy snapshot identity and physical Android; F_next=verify applicable gates and merge only on current main. Rollback via corrective/revert PR; original branches retained. claim_allowed=false.
