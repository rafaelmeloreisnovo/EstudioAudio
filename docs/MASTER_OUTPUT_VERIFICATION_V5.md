# Mastering output verification V5
Parent d4a46c71d251d13041dedd42eb1e058a7f708d0f. State SOURCE_CANDIDATE; claim_allowed=false.
SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1

The existing PCM mastering path previously returned a gain-product prediction as the final true-peak estimate. The successor reuses the native meter on the written PCM after gain and quantization; retains the prediction separately; rejects promotion before MediaStore encoding if the existing digital estimator exceeds its existing ceiling. No claim of true peak after lossy encoding: the UI explicitly says OPUS_TRUE_PEAK=NOT_MEASURED. The pre-gain spectrum semantics remain unchanged. Reuse one block spectrum array rather than allocating on every block. No new JNI, ABI, dependency or permission.

Costs: one additional sequential PCM read and meter pass; device latency/energy impact not measured. Strict ceiling refusal may expose previous quantization excursions and must be checked with actual device fixtures before promotion. Existing failure path cleans only the incomplete generated master; input recording is not deliberately rewritten. Source guard checks wiring; existing native meter test exercises the algorithm, not the complete Android call path. Full APK compile and physical test still required. Rollback: revert this commit; retain the previous V4 source and evidence.
