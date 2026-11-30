# WaveLab generated reference and relative band comparison V6
Parent 41094726ffd63db35e2e47b082146b592dff8c8d. SOURCE_CANDIDATE; claim_allowed=false.
SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1

Nine reference families are available from the existing three-take activity: white, approximate pink (octave random sum), approximate brown (leaky integrator), 80–16000 Hz logarithmic sweep in both directions, multitones, harmonics, pseudo-random binary sequence (not claimed MLS), and tone bursts. User chooses seed/duration/PCM peak, deterministic WAV is generated and hashed in private storage, no automatic playback. Fixed PCM16 mono 48k, 3–30 s, peak <=4096, 100ms silence edges and 10ms fade; original three explicit capture actions remain. Digital amplitude limit is not safe SPL certification. Start at low system volume, no headphones, stop if uncomfortable.

Whole-record captured/reference Welch band ratios are descriptive; no phase, clock-aligned transfer function, SPL or calibrated frequency response claim. Unexcited/zero bands remain TOKEN_VAZIO. Reference power, capture power and ratio written in existing private receipt. Generated stimulus provenance includes revision, family, seed, peak and duration; hash binds exact WAV bytes. Existing imported reference path remains. Host tests cover repeatability, seed variation, bounds, parsing, silent edges, zero denominator and known power ratio. Physical capture, Android build and frequency response validation separate. No new runtime dependency, permission or RF operation. Rollback by reverting commit.

Remaining: alignment/impulse response, multiscale masks, sensor fusion, vocal model, tuning and full product integration. No claim that approximate noise families meet standardized spectral tolerances.
