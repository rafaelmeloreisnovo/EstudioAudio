#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root"
fail() { printf 'AUDIO_SESSION_GATE_FAIL=%s\n' "$1" >&2; exit 1; }

main='app/src/main/java/io/rafaelia/audiostudio/MainActivity.java'
engine='app/src/main/java/io/rafaelia/audiostudio/AudioRecorderEngine.java'
policy='app/src/main/java/io/rafaelia/audiostudio/AudioProcessingGate.java'
test -s "$main" && test -s "$engine" && test -s "$policy" || fail 'SOURCE_MISSING'

# Fail closed on regressions of the actual Android call path, not a parallel fake.
grep -Fq 'private final AudioProcessingGate processingGate' "$main" || fail 'SESSION_GATE_NOT_WIRED'
grep -Fq '!processingGate.tryEnter()' "$main" || fail 'MASTER_NO_SINGLEFLIGHT'
grep -Fq 'processingGate.leave()' "$main" || fail 'MASTER_NO_RELEASE'
grep -Fq 'processingGate.busy()' "$main" || fail 'CONCURRENT_PROOF_CAL_REC_NOT_GATED'
grep -Fq 'File.createTempFile("rafaelia_mastered_"' "$main" || fail 'MASTER_SHARED_FILENAME'
grep -Fq 'File.createTempFile("rafaelia_raw_"' "$main" || fail 'CAPTURE_SHARED_FILENAME'
grep -Fq 'File.createTempFile("rafaelia_imported_"' "$main" || fail 'DECODE_SHARED_FILENAME'
grep -Fq 'boolean captureComplete = recorder.stop();' "$main" || fail 'CAPTURE_COMPLETION_NOT_OBSERVED'
grep -Fq 'if (!captureComplete)' "$main" || fail 'PARTIAL_PCM_PROMOTION_RISK'
grep -Fq 'if (captureThread.isAlive())' "$engine" || fail 'CAPTURE_DRAIN_NOT_GATED'
grep -Fq 'captureFailed = true;' "$engine" || fail 'CAPTURE_IO_FAILURE_NOT_RECORDED'
grep -Fq 'PLAYBACK_BLOCKED — capture, calibration, proof or master active' "$main" || fail 'PLAYBACK_CALIBRATION_COLLISION'
grep -Fq 'PROOF_BLOCKED — audio session is still active' "$main" || fail 'PROOF_OVERLAP_NOT_GATED'

pipeline='app/src/main/java/io/rafaelia/audiostudio/AudioPipeline.java'
grep -Fq 'meterPass(output, channels, null);' "$pipeline" || fail 'FINAL_PCM_NOT_MEASURED'
grep -Fq 'MASTER_PCM_CEILING_REVIEW_REQUIRED' "$pipeline" || fail 'FINAL_PCM_CEILING_NOT_GATED'
grep -Fq 'OPUS_TRUE_PEAK=NOT_MEASURED' "$main" || fail 'PCM_OPUS_CLAIM_CONFLATED'

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
javac -encoding UTF-8 -d "$tmp" "$policy" native/tests/AudioProcessingGateSmoke.java
java -cp "$tmp" io.rafaelia.audiostudio.AudioProcessingGateSmoke

echo 'AUDIO_SESSION_ANDROID_WIRING=PASS_SOURCE_CONTRACT'
echo 'AUDIO_SESSION_PROVIDER_NATIVE_RECEIPT=NOT_RUN'
echo 'AUDIO_SESSION_GATE=PASS_EXECUTED_SCOPE'

# Same PCM instrumentation: hosted deterministic window/stream digest checks.
dir='app/src/main/java/io/rafaelia/audiostudio'
javac -encoding UTF-8 -Xlint:all -Werror -d "$tmp" "$dir/LowSha256.java" "$dir/WaveLabCore.java" "$dir/LiveWaveEvidence.java" ci/LiveWaveEvidenceTest.java
java -cp "$tmp" io.rafaelia.audiostudio.LiveWaveEvidenceTest
grep -Fq 'observer.accept(samples,bytes,n,now)' "$engine" || fail 'LIVE_WAVE_NOT_SAME_PCM'
grep -Fq 'buildLiveStudio(box);' "$main" || fail 'LIVE_SELECTOR_NOT_PRIMARY'
grep -Fq 'getActiveMicrophones()' "$dir/AudioRouteInventory.java" || fail 'ACTUAL_MIC_REPORT_MISSING'

# Controlled study design: seed balance, sham, amplitude bounds, missing-control falsifier.
javac -encoding UTF-8 -Xlint:all -Werror -d "$tmp" "$dir/ControlledWaveStudy.java" ci/ControlledWaveStudyTest.java
java -cp "$tmp" io.rafaelia.audiostudio.ControlledWaveStudyTest
grep -Fq 'ControlledWaveStudyActivity.class' "$main" || fail 'WAVE_STUDY_NOT_PRIMARY_LAYER'
grep -Fq 'new AudioRecorderEngine(this,raw)' "$dir/ControlledWaveStudyActivity.java" || fail 'WAVE_STUDY_RECORDER_NOT_REUSED'
grep -Fq 'if(running)finishStudy("FOREGROUND_LEFT")' "$dir/ControlledWaveStudyActivity.java" || fail 'WAVE_STUDY_BACKGROUND_CAPTURE'

# Closed-study replay of every PCM window, tampering, missing rows, empty phases and independent-block contrasts.
javac -encoding UTF-8 -Xlint:all -Werror -cp "$tmp" -d "$tmp" "$dir/StudyTemporal.java" "$dir/StudyAudioReplay.java" ci/StudyAudioReplayTest.java ci/StudyTemporalTest.java
java -cp "$tmp" io.rafaelia.audiostudio.StudyAudioReplayTest
grep -Fq 'StudyAudioReplay.read(trialRaw,receipt,starts,ends)' "$dir/ControlledWaveStudyActivity.java" || fail 'WAVE_STUDY_REPLAY_NOT_WIRED'

java -cp "$tmp" io.rafaelia.audiostudio.StudyTemporalTest
grep -Fq 'phaseModel.observeForStudy' "$dir/ControlledWaveStudyActivity.java" || fail 'TEMPORAL_ACCEPTANCE_NOT_SHARED'

# Study report custody: KAT, copy, tampering, path, missing report and immutable seal.
javac -encoding UTF-8 -Xlint:all -Werror -cp "$tmp" -d "$tmp" "$dir/StudyReportArchive.java" ci/StudyReportArchiveTest.java
java -cp "$tmp" io.rafaelia.audiostudio.StudyReportArchiveTest
grep -Fq 'StudyReportArchive.seal(folder)' "$dir/ControlledWaveStudyActivity.java" || fail 'STUDY_MANIFEST_NOT_WIRED'
grep -Fq 'EXPORT_READBACK_MATCH' "$dir/ControlledWaveStudyActivity.java" || fail 'STUDY_EXPORT_NOT_VERIFIED'

# Inclusive foreground and explicit action contract (source wiring, not device accessibility certification).
grep -Fq 'Parar e guardar original privado' "$main" || fail 'PRIVATE_STOP_MISSING'
grep -Fq 'if(recorder!=null)closeCapture(false);' "$main" || fail 'FOREGROUND_PRIVATE_STOP_MISSING'
grep -Fq 'if(!foreground||generation!=countdownGeneration)return;' "$main" || fail 'COUNTDOWN_LIFECYCLE_MISSING'
if grep -Fq 'voiceBodyToggle.performClick()' "$main"; then fail 'IMPLICIT_SENSOR_ACTIVATION'; fi
grep -Fq 'confirmExternalShare(' "$main" || fail 'SHARE_CONFIRMATION_MISSING'
grep -Fq 'checkCancelled(cancelled);' "$dir/RelativeCalibrationEngine.java" || fail 'CAL_CANCEL_MISSING'
grep -Fq 'setMinimumHeight(dp(48))' "$main" || fail 'ACCESSIBLE_NATIVE_TOUCH_TARGET_MISSING'
echo 'INCLUSIVE_STUDIO_SOURCE_CONTRACT=PASS_SCOPED'

grep -Fq 'StudioHearingGuard.speakerOnlyCandidate(this)' "$main" || fail 'ACOUSTIC_OUTPUT_INVENTORY_GUARD_MISSING'
grep -Fq 'StudioHearingGuard.speakerOnlyCandidate(this)' "$dir/ControlledWaveStudyActivity.java" || fail 'WAVELAB_OUTPUT_INVENTORY_GUARD_MISSING'
grep -Fq 'LiveWaveEvidence.verifyFiles(raw,receipt);runOnUiThread' "$main" || fail 'SAVED_PRIVATE_MASTER_NOT_VERIFIED'

grep -Fq 'StudioHearingGuard.speakerOnlyCandidate(ControlledWaveStudyActivity.this)' "$dir/ControlledWaveStudyActivity.java" || fail 'WAVELAB_TICK_CONTEXT_MISSING'

# Compact studio: source contract, not runtime accessibility certification.
grep -Fq 'buildLiveStudio(box);' "$main" || fail 'COMPACT_SPECTRUM_MISSING'
grep -Fq 'showSessionOptions()' "$main" || fail 'COMPACT_SESSION_OPTIONS_MISSING'
grep -Fq 'if(liveOptions[1]){voiceBodyProbe=VoiceBodyMotionProbe.begin(this);' "$main" || fail 'MOTION_OPT_IN_NOT_WIRED'
grep -Fq 'showCompactManual()' "$main" || fail 'IN_APP_MANUAL_MISSING'
if grep -Fq 'TimbreProfileStore.snapshot()' "$dir/AuthorialGuidePlayer.java"; then fail 'REFERENCE_PROFILE_REACHES_SYNTHESIS'; fi
if grep -Fq 'NativeDsp.nativePtbrRender(' "$dir/AuthorialGuidePlayer.java"; then fail 'NON_ROBOTIC_GUIDE_ENTRY'; fi
grep -Fq 'shell.addView(transport)' "$main" || fail 'TRANSPORT_NOT_FIXED'
echo 'COMPACT_STUDIO_SOURCE_CONTRACT=PASS_SCOPED'
