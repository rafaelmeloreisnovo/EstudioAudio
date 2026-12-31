/*
 * Copyright (c) 2026 Rafael Melo Reis.
 * SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1
 * Research/evaluation use: see LICENSE_RESEARCH_COMMERCIAL.md.
 * Commercial use requires a separate written agreement with the rights holder.
 *
 * EstudioAudio V2:
 * - anonymized aliases only;
 * - voice bytes stay in memory and are cleared on reset/destroy;
 * - derived acoustic descriptors are descriptive, not speaker identification;
 * - relative calibration reuses the existing bounded engine.
 */
package io.rafaelia.audiostudio;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** V2 surface for private, in-memory, descriptive voice comparison. */
public final class StudioV2Activity extends Activity {
    private static final int REQUEST_AUDIO_PERMISSION = 2401;
    private static final int REQUEST_OPEN_AUDIO = 2402;
    private static final int SAMPLE_RATE = 48000;
    private static final int MAX_SECONDS = 30;
    private static final int MAX_FRAMES = SAMPLE_RATE * MAX_SECONDS;
    private static final int MAX_DECODED_BYTES = MAX_FRAMES * 2 * 2;

    private TextView status;
    private TextView sampleState;
    private TextView comparison;
    private TextView contactState;
    private Button recordButton;
    private Button contactButton;
    private SignalView signalView;

    private AudioSample sampleA;
    private AudioSample sampleB;
    private FeatureSummary featureA;
    private FeatureSummary featureB;
    private MemoryCapture capture;
    private Thread captureThread;
    private VoiceBodyMotionProbe bodyProbe;
    private VoiceBodyMotionProbe.Snapshot bodySnapshot =
            VoiceBodyMotionProbe.Snapshot.absent("NOT_STARTED");
    private boolean contactObservation;
    private boolean pendingRecord;
    private boolean importing;
    private volatile boolean calibrationRunning;
    private volatile boolean calibrationCancel;
    private boolean pendingCalibration;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(buildUi());
        handleIncomingIntent(getIntent());
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(8), dp(10), dp(18));
        root.setBackgroundColor(Color.rgb(8, 13, 18));

        TextView title = label("EstudioAudio V2 · comparação local");
        title.setTextSize(21f);
        title.setTextColor(Color.rgb(238, 246, 250));
        root.addView(title);

        root.addView(label(
                "A e B são aliases locais para minimizar identificação. O áudio original não é salvo, exportado, "
                        + "enviado à internet nem associado a nomes, arquivos ou laudos. "
                        + "A comparação é acústica descritiva; não é reconhecimento de locutor, "
                        + "prova de parentesco ou diagnóstico."));

        sampleState = label("A: ausente · B: ausente");
        root.addView(sampleState);

        LinearLayout firstRow = row();
        Button importA = button("Importar A");
        importA.setOnClickListener(v -> openAudio("A"));
        Button importB = button("Importar B");
        importB.setOnClickListener(v -> openAudio("B"));
        firstRow.addView(importA, weight());
        firstRow.addView(importB, weight());
        root.addView(firstRow);

        LinearLayout secondRow = row();
        recordButton = button("Gravar A na memória");
        recordButton.setOnClickListener(v -> toggleMemoryCapture());
        Button analyze = button("Analisar A+B");
        analyze.setOnClickListener(v -> analyzeBoth());
        secondRow.addView(recordButton, weight());
        secondRow.addView(analyze, weight());
        root.addView(secondRow);

        contactButton = button("Contato corporal: DESLIGADO");
        contactButton.setOnClickListener(v -> toggleContactObservation());
        root.addView(contactButton);
        contactState = label(
                "Contato opcional: o acelerômetro observa microvariação do aparelho. "
                        + "Use contato leve e seguro; não pressione a garganta, não bloqueie "
                        + "a respiração e pare se houver desconforto. Isso não mede pregas vocais.");
        root.addView(contactState);

        signalView = new SignalView();
        signalView.setContentDescription(
                "Gráficos anônimos de waveform A, waveform B e calibração relativa");
        root.addView(signalView,
                new LinearLayout.LayoutParams(-1, dp(270)));

        Button calibrate = button("Calibrar entrada/saída · relativo");
        calibrate.setOnClickListener(v -> requestCalibration());
        root.addView(calibrate);

        comparison = label(
                "COMPARAÇÃO: NOT_RUN\n"
                        + "A calibração continua relativa; ABS_SPL=TOKEN_VAZIO.\n"
                        + PrivacyGate.localOnlyBanner());
        root.addView(comparison);

        Button clear = button("Limpar memória V2");
        clear.setOnClickListener(v -> clearPrivateState());
        root.addView(clear);

        status = label(
                "V2_READY · memória volátil · claim_allowed=false\n"
                        + PrivacyGate.localOnlyBanner() + "\n"
                        + "Importe B pelo WhatsApp usando Compartilhar → EstudioAudio V2.");
        root.addView(status);

        scroll.addView(root);
        return scroll;
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri uri = null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri == null && intent.getClipData() != null
                    && intent.getClipData().getItemCount() > 0) {
                uri = intent.getClipData().getItemAt(0).getUri();
            }
        } else if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            uri = intent.getData();
        }
        if (uri != null) importUri("B", uri);
    }

    private void openAudio(String alias) {
        if (importing || calibrationRunning || capture != null) return;
        pendingAlias = alias;
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("audio/*");
        startActivityForResult(pick, REQUEST_OPEN_AUDIO);
    }

    private String pendingAlias = "B";

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_OPEN_AUDIO || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri != null) importUri(pendingAlias, uri);
    }

    private void importUri(String alias, Uri uri) {
        if (uri == null || importing || calibrationRunning || capture != null) return;
        if (!"content".equals(uri.getScheme())) {
            status.setText("INPUT_REJECTED · somente URI content:// autorizada");
            return;
        }
        importing = true;
        status.setText("IMPORTANDO_" + alias + " · decodificação em memória · sem persistência");
        new Thread(() -> {
            AudioSample decoded = null;
            String failure = "INPUT_REJECTED";
            try {
                decoded = decodeContentUri(uri);
                failure = "OK";
            } catch (Exception ignored) {
                // Do not show file names, provider identifiers or URI details.
            }
            AudioSample result = decoded;
            runOnUiThread(() -> {
                importing = false;
                if (isFinishing() || isDestroyed()) {
                    wipeSample(result);
                    return;
                }
                if (result == null) {
                    status.setText(
                            "INPUT_REJECTED · áudio não decodificável ou acima de 30 s");
                    return;
                }
                setSample(alias, result);
                status.setText(
                        "IMPORT_" + alias + "_READY · " + result.frames
                                + " frames · descritores locais");
            });
        }, "rafaelia-v2-import").start();
    }

    private void setSample(String alias, AudioSample sample) {
        if ("A".equals(alias)) {
            wipeSample(sampleA);
            sampleA = sample;
            featureA = null;
        } else {
            wipeSample(sampleB);
            sampleB = sample;
            featureB = null;
        }
        updateSampleState();
        updateSignal();
    }

    private void toggleMemoryCapture() {
        if (capture != null) {
            stopMemoryCapture();
            return;
        }
        if (importing || calibrationRunning) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Gravar A somente na memória?")
                .setMessage(
                        "A gravação ficará em RAM durante esta sessão e será apagada ao "
                                + "limpar ou fechar a tela. Grave outra pessoa ou menor apenas "
                                + "com autorização.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Gravar", (dialog, which) -> requestMemoryPermission())
                .show();
    }

    private void requestMemoryPermission() {
        pendingRecord = true;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_AUDIO_PERMISSION);
            return;
        }
        pendingRecord = false;
        startMemoryCapture();
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_AUDIO_PERMISSION) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted && pendingRecord) {
            pendingRecord = false;
            startMemoryCapture();
        } else if (granted && pendingCalibration) {
            pendingCalibration = false;
            runCalibration();
        } else {
            pendingRecord = false;
            pendingCalibration = false;
            status.setText("RECORD_AUDIO_NOT_GRANTED · nenhuma amostra criada");
        }
    }

    private void startMemoryCapture() {
        if (capture != null || calibrationRunning || importing) return;
        capture = new MemoryCapture();
        captureThread = new Thread(capture, "rafaelia-v2-memory-capture");
        captureThread.start();
        recordButton.setText("Parar A");
        status.setText(
                "CAPTURANDO_A · memória volátil · máximo 30 s · toque Parar A");
        if (contactObservation) {
            bodyProbe = VoiceBodyMotionProbe.begin(this);
            contactState.setText(
                    "CONTATO_OBSERVADO · acelerômetro ativo · resultado não calibrado");
        }
    }

    private void stopMemoryCapture() {
        MemoryCapture local = capture;
        if (local == null) return;
        local.stop();
        Thread thread = captureThread;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1200L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        capture = null;
        captureThread = null;
        recordButton.setText("Gravar A na memória");
    }

    private void toggleContactObservation() {
        contactObservation = !contactObservation;
        contactButton.setText(
                contactObservation
                        ? "Contato corporal: LIGADO"
                        : "Contato corporal: DESLIGADO");
        contactState.setText(contactObservation
                ? "CONTATO_ARMADO · só inicia junto com Gravar A; microvariação relativa"
                : "CONTATO_DESLIGADO · nenhum sensor será lido");
    }

    private void analyzeBoth() {
        if (sampleA == null || sampleB == null || importing || capture != null) {
            comparison.setText(
                    "COMPARAÇÃO: INSUFFICIENT_INPUT\n"
                            + "Carregue A e B; nenhum áudio foi persistido.");
            return;
        }
        final AudioSample localA = sampleA;
        final AudioSample localB = sampleB;
        status.setText("ANALISANDO_A+B · descritores locais · sem identificação");
        new Thread(() -> {
            FeatureSummary a = analyze(localA);
            FeatureSummary b = analyze(localB);
            runOnUiThread(() -> {
                if (sampleA != localA || sampleB != localB) {
                    status.setText("ANALYSIS_DISCARDED · amostra alterada ou limpa");
                    return;
                }
                featureA = a;
                featureB = b;
                comparison.setText(formatComparison(a, b));
                status.setText(
                        "COMPARISON_OBSERVED_UNPROMOTED · distância descritiva; "
                                + "não é identidade vocal");
            });
        }, "rafaelia-v2-feature-analysis").start();
    }

    private String formatComparison(FeatureSummary a, FeatureSummary b) {
        boolean sameRate = a.sampleRate == b.sampleRate;
        double rmsDelta = Math.abs(a.rmsDb - b.rmsDb);
        double peakDelta = Math.abs(a.peakDb - b.peakDb);
        return "COMPARAÇÃO DESCRITIVA · A ↔ B\n"
                + "rms_delta_db=" + one(rmsDelta)
                + " · peak_delta_db=" + one(peakDelta)
                + (sameRate
                ? "\nzcr_delta=" + three(Math.abs(a.zeroCrossingRate - b.zeroCrossingRate))
                        + " · spectral_distance=" + three(spectralDistance(a.bands, b.bands))
                : "\nzcr_delta=TOKEN_VAZIO_RATE_MISMATCH"
                        + " · spectral_distance=TOKEN_VAZIO_RATE_MISMATCH")
                + "\nA: " + a.frames + " frames · " + a.sampleRate + " Hz · "
                + one(a.durationSeconds) + " s"
                + "\nB: " + b.frames + " frames · " + b.sampleRate + " Hz · "
                + one(b.durationSeconds) + " s"
                + "\nSTATUS=DESCRIPTIVE_ONLY · RATE_MATCH=" + sameRate
                + " · TIME_ALIGNMENT=NOT_RUN · BIOMETRIA=NOT_VALIDATED"
                + "\n"
                + PrivacyGate.localOnlyBanner();
    }
    private void requestCalibration() {
        if (calibrationRunning || capture != null || importing) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Calibração relativa")
                .setMessage(
                        "Reutiliza o sweep existente em nível conservador. Use o "
                                + "alto-falante do telefone, sem fones, mantenha distância "
                                + "dos ouvidos e não use em caso de desconforto. "
                                + "O resultado é relativo, não dB SPL.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Iniciar", (dialog, which) -> requestCalibrationPermission())
                .show();
    }

    private void requestCalibrationPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            pendingCalibration = true;
            status.setText("CAL_NEEDS_RECORD_AUDIO_PERMISSION");
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_AUDIO_PERMISSION);
            return;
        }
        pendingCalibration = false;
        runCalibration();
    }

    private void runCalibration() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            pendingCalibration = true;
            status.setText("CAL_NEEDS_RECORD_AUDIO_PERMISSION");
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_AUDIO_PERMISSION);
            return;
        }
        if (!StudioHearingGuard.speakerOnlyCandidate(this)) {
            status.setText(
                    "CAL_NOT_RUN · desconecte fones e use apenas o alto-falante interno");
            return;
        }
        calibrationRunning = true;
        calibrationCancel = false;
        status.setText("CAL_RELATIVE_RUNNING · não é SPL físico");
        new Thread(() -> {
            FileLease lease = new FileLease();
            RelativeCalibrationEngine.Result result = null;
            try {
                lease.file = new java.io.File(
                        getCacheDir(), "studio_v2_relative_" + System.nanoTime() + ".cfr");
                result = RelativeCalibrationEngine.run(
                        this, lease.file, phase -> runOnUiThread(
                                () -> {
                                    if (!calibrationCancel && !isFinishing() && !isDestroyed()) {
                                        status.setText("CAL_" + phase
                                                + " · ABS_SPL=TOKEN_VAZIO");
                                    }
                                }), () -> calibrationCancel);
                long[] ratios = result.powerRatiosQ20();
                RelativeCalibrationEngine.Result done = result;
                runOnUiThread(() -> {
                    if (calibrationCancel || isFinishing() || isDestroyed()) return;
                    signalView.setCalibration(ratios);
                    comparison.setText(
                            "CALIBRAÇÃO RELATIVA OBSERVADA\n"
                                    + "input=" + done.inputSource
                                    + " · bands=" + done.validTransferBands()
                                    + " · lag_us=" + done.latencyMicros()
                                    + "\nABS_SPL=TOKEN_VAZIO · "
                                    + "16 janelas não são FFT calibrada");
                    status.setText(
                            "CAL_RELATIVE_OBSERVED_UNPROMOTED · CFR somente no cache");
                });
            } catch (Exception ignored) {
                runOnUiThread(() -> {
                    if (!calibrationCancel && !isFinishing() && !isDestroyed()) {
                        status.setText(
                                "CAL_FAILED_OR_UNAVAILABLE · nenhum claim físico");
                    }
                });
            } finally {
                if (lease.file != null) lease.file.delete();
                calibrationRunning = false;
            }
        }, "rafaelia-v2-relative-calibration").start();
    }

    private void updateSampleState() {
        sampleState.setText(
                "A: " + (sampleA == null ? "ausente" : "pronto")
                        + " · B: " + (sampleB == null ? "ausente" : "pronto")
                        + " · aliases anonimizados");
    }

    private void updateSignal() {
        signalView.setSamples(sampleA, sampleB);
    }

    private void clearPrivateState() {
        calibrationCancel = true;
        stopMemoryCapture();
        if (bodyProbe != null) {
            bodyProbe.stop();
            bodyProbe = null;
        }
        wipeSample(sampleA);
        wipeSample(sampleB);
        sampleA = null;
        sampleB = null;
        featureA = null;
        featureB = null;
        bodySnapshot = VoiceBodyMotionProbe.Snapshot.absent("CLEARED");
        signalView.clear();
        updateSampleState();
        comparison.setText(
                "COMPARAÇÃO: CLEARED\n"
                        + "Memória de áudio e descritores temporários apagados.");
        status.setText("V2_MEMORY_CLEARED · nenhuma exportação foi criada");
    }

    private static void wipeSample(AudioSample sample) {
        if (sample != null && sample.mono != null) {
            Arrays.fill(sample.mono, (short) 0);
        }
    }

    private AudioSample decodeContentUri(Uri uri) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        PcmAccumulator pcm = new PcmAccumulator(MAX_DECODED_BYTES);
        try {
            extractor.setDataSource(this, uri, null);
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount(); ++i) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    break;
                }
            }
            if (track < 0) throw new IOException("audio track");
            extractor.selectTrack(track);
            MediaFormat input = extractor.getTrackFormat(track);
            String mime = input.getString(MediaFormat.KEY_MIME);
            if (mime == null) throw new IOException("mime");
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(input, null, null, 0);
            codec.start();

            MediaFormat outputFormat = input;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            int guard = 0;
            while (!outputDone && guard++ < 20000) {
                if (!inputDone) {
                    int inputIndex = codec.dequeueInputBuffer(10000L);
                    if (inputIndex >= 0) {
                        ByteBuffer in = codec.getInputBuffer(inputIndex);
                        if (in == null) throw new IOException("decoder input");
                        int size = extractor.readSampleData(in, 0);
                        long presentation = extractor.getSampleTime();
                        if (size < 0) {
                            codec.queueInputBuffer(
                                    inputIndex, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(
                                    inputIndex, 0, size, presentation, 0);
                            extractor.advance();
                        }
                    }
                }

                int outputIndex = codec.dequeueOutputBuffer(info, 10000L);
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outputFormat = codec.getOutputFormat();
                } else if (outputIndex >= 0) {
                    ByteBuffer out = codec.getOutputBuffer(outputIndex);
                    if (out != null && info.size > 0) {
                        int start = Math.max(0, info.offset);
                        int end = Math.min(out.capacity(), start + info.size);
                        if (end > start) {
                            out.position(start);
                            out.limit(end);
                            byte[] bytes = new byte[end - start];
                            out.get(bytes);
                            pcm.append(bytes);
                            Arrays.fill(bytes, (byte) 0);
                        }
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                    codec.releaseOutputBuffer(outputIndex, false);
                }
            }
            if (!outputDone || pcm.size() < 16000) throw new IOException("decoder incomplete");

            int channels = outputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;
            int rate = outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) : SAMPLE_RATE;
            int encoding = outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    ? outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    : AudioFormat.ENCODING_PCM_16BIT;
            if (channels < 1 || channels > 2
                    || encoding != AudioFormat.ENCODING_PCM_16BIT
                    || rate < 8000 || rate > 96000) {
                throw new IOException("unsupported decoded PCM");
            }

            byte[] bytes = pcm.take();
            int bytesPerFrame = channels * 2;
            int frames = Math.min(MAX_FRAMES, bytes.length / bytesPerFrame);
            short[] mono = new short[frames];
            for (int frame = 0; frame < frames; ++frame) {
                int offset = frame * bytesPerFrame;
                int sum = 0;
                for (int channel = 0; channel < channels; ++channel) {
                    int p = offset + channel * 2;
                    sum += (short) ((bytes[p] & 255) | (bytes[p + 1] << 8));
                }
                mono[frame] = (short) (sum / channels);
            }
            Arrays.fill(bytes, (byte) 0);
            return new AudioSample(mono, frames, rate);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (RuntimeException ignored) {
                }
                codec.release();
            }
            extractor.release();
            pcm.wipe();
        }
    }

    private static FeatureSummary analyze(AudioSample sample) {
        long sum = 0L;
        int peak = 0;
        long zeroCross = 0L;
        short previous = 0;
        boolean havePrevious = false;
        long[] bands = new long[16];
        short[] block = new short[512];
        int blockCount = 0;
        for (int i = 0; i < sample.frames; ++i) {
            short value = sample.mono[i];
            int absolute = value == Short.MIN_VALUE
                    ? 32768 : Math.abs((int) value);
            if (absolute > peak) peak = absolute;
            sum += (long) value * (long) value;
            if (havePrevious && ((previous < 0) != (value < 0))) ++zeroCross;
            previous = value;
            havePrevious = true;
            block[blockCount++] = value;
            if (blockCount == block.length) {
                long[] current = new long[16];
                try {
                    NativeDsp.nativeSpectrum(block, block.length, 1, current);
                    for (int band = 0; band < bands.length; ++band) {
                        if (current[band] > 0L) bands[band] += current[band];
                    }
                } catch (RuntimeException | UnsatisfiedLinkError ignored) {
                    // The scalar descriptors remain valid if the optional spectrum is absent.
                }
                blockCount = 0;
            }
        }
        double rms = sample.frames == 0
                ? 0.0 : Math.sqrt((double) sum / (double) sample.frames);
        double rmsDb = dbfs(rms / 32768.0);
        double peakDb = dbfs((double) peak / 32768.0);
        double zcr = sample.frames < 2
                ? 0.0 : (double) zeroCross / (double) (sample.frames - 1);
        double[] normalized = new double[bands.length];
        double norm = 0.0;
        for (long band : bands) norm += Math.max(0.0, (double) band);
        for (int i = 0; i < normalized.length; ++i) {
            normalized[i] = norm > 0.0 ? bands[i] / norm : 0.0;
        }
        return new FeatureSummary(
                sample.frames, sample.sampleRate,
                sample.frames / (double) sample.sampleRate,
                rmsDb, peakDb, zcr, normalized);
    }

    private static double spectralDistance(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length) return 1.0;
        double dot = 0.0;
        double aa = 0.0;
        double bb = 0.0;
        for (int i = 0; i < a.length; ++i) {
            dot += a[i] * b[i];
            aa += a[i] * a[i];
            bb += b[i] * b[i];
        }
        if (!(aa > 0.0) || !(bb > 0.0)) return 1.0;
        double cosine = dot / Math.sqrt(aa * bb);
        if (cosine < -1.0) cosine = -1.0;
        if (cosine > 1.0) cosine = 1.0;
        return 1.0 - cosine;
    }

    private static double dbfs(double amplitude) {
        if (!(amplitude > 0.000000001)) return -180.0;
        return 20.0 * Math.log10(amplitude);
    }

    private static String one(double value) {
        return String.format(java.util.Locale.US, "%.1f", value);
    }

    private static String three(double value) {
        return String.format(java.util.Locale.US, "%.3f", value);
    }

    private TextView label(String value) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(Color.rgb(205, 220, 228));
        text.setTextSize(14f);
        text.setPadding(dp(4), dp(6), dp(4), dp(8));
        return text;
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        return button;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1f);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        clearPrivateState();
        super.onDestroy();
    }

    private static final class AudioSample {
        final short[] mono;
        final int frames;
        final int sampleRate;

        AudioSample(short[] mono, int frames, int sampleRate) {
            this.mono = mono;
            this.frames = frames;
            this.sampleRate = sampleRate;
        }
    }

    private static final class FeatureSummary {
        final int frames;
        final int sampleRate;
        final double durationSeconds;
        final double rmsDb;
        final double peakDb;
        final double zeroCrossingRate;
        final double[] bands;

        FeatureSummary(
                int frames, int sampleRate, double durationSeconds,
                double rmsDb, double peakDb, double zeroCrossingRate, double[] bands) {
            this.frames = frames;
            this.sampleRate = sampleRate;
            this.durationSeconds = durationSeconds;
            this.rmsDb = rmsDb;
            this.peakDb = peakDb;
            this.zeroCrossingRate = zeroCrossingRate;
            this.bands = bands;
        }
    }

    private final class MemoryCapture implements Runnable {
        private volatile boolean stop;
        private volatile AudioRecord record;

        void stop() {
            stop = true;
            AudioRecord local = record;
            if (local != null) {
                try {
                    local.stop();
                } catch (RuntimeException ignored) {
                }
            }
        }

        @Override
        public void run() {
            short[] target = new short[MAX_FRAMES];
            int count = 0;
            String failure = null;
            AudioRecord local = null;
            try {
                AudioManager manager =
                        (AudioManager) getSystemService(AUDIO_SERVICE);
                boolean rawSupported = manager != null
                        && "true".equals(manager.getProperty(
                                AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
                int source = rawSupported
                        ? MediaRecorder.AudioSource.UNPROCESSED
                        : MediaRecorder.AudioSource.VOICE_RECOGNITION;
                int min = AudioRecord.getMinBufferSize(
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) throw new IOException("buffer");
                local = new AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(new AudioFormat.Builder()
                                .setSampleRate(SAMPLE_RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .build())
                        .setBufferSizeInBytes(Math.max(min * 2, 8192))
                        .build();
                if (local.getState() != AudioRecord.STATE_INITIALIZED) {
                    throw new IOException("audio record");
                }
                record = local;
                local.startRecording();
                short[] block = new short[2048];
                while (!stop && count < target.length) {
                    int request = Math.min(block.length, target.length - count);
                    int n = local.read(block, 0, request, AudioRecord.READ_BLOCKING);
                    if (n < 0) throw new IOException("read");
                    if (n == 0) continue;
                    System.arraycopy(block, 0, target, count, n);
                    count += n;
                }
                if (count < SAMPLE_RATE / 4) throw new IOException("short capture");
            } catch (Exception e) {
                failure = "CAPTURE_FAILED";
            } finally {
                record = null;
                if (local != null) {
                    try {
                        local.stop();
                    } catch (RuntimeException ignored) {
                    }
                    local.release();
                }
            }
            final int frames = count;
            final String resultFailure = failure;
            final MemoryCapture finished = this;
            final VoiceBodyMotionProbe.Snapshot snapshot =
                    bodyProbe == null
                            ? VoiceBodyMotionProbe.Snapshot.absent("NOT_ENABLED")
                            : bodyProbe.snapshot();
            if (bodyProbe != null) {
                bodyProbe.stop();
                bodyProbe = null;
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    Arrays.fill(target, (short) 0);
                    return;
                }
                if (capture == finished) {
                    capture = null;
                    captureThread = null;
                }
                recordButton.setText("Gravar A na memória");
                if (resultFailure != null) {
                    status.setText(resultFailure + " · nenhuma amostra A criada");
                    Arrays.fill(target, (short) 0);
                    return;
                }
                short[] result = Arrays.copyOf(target, frames);
                Arrays.fill(target, (short) 0);
                setSample("A", new AudioSample(result, frames, SAMPLE_RATE));
                bodySnapshot = snapshot;
                contactState.setText(
                        "CONTATO_" + snapshot.state
                                + " · amostras=" + snapshot.samples
                                + " · hz=" + one(snapshot.effectiveHz)
                                + " · não calibrado");
                status.setText("CAPTURE_A_READY · memória volátil · aliases preservados");
            });
        }
    }

    private static final class FileLease {
        java.io.File file;
    }

    private static final class PcmAccumulator {
        private final int cap;
        private byte[] data;
        private int size;

        PcmAccumulator(int cap) {
            this.cap = cap;
            this.data = new byte[Math.min(262144, cap)];
        }

        int size() {
            return size;
        }

        void append(byte[] chunk) throws IOException {
            if (chunk == null || chunk.length == 0) return;
            if (chunk.length > cap - size) throw new IOException("audio cap");
            ensure(size + chunk.length);
            System.arraycopy(chunk, 0, data, size, chunk.length);
            size += chunk.length;
        }

        byte[] take() {
            byte[] result = Arrays.copyOf(data, size);
            wipe();
            return result;
        }

        void wipe() {
            if (data != null) Arrays.fill(data, (byte) 0);
            data = new byte[0];
            size = 0;
        }

        private void ensure(int required) {
            if (required <= data.length) return;
            int next = data.length;
            while (next < required) {
                int doubled = next > cap / 2 ? cap : next * 2;
                if (doubled <= next) {
                    next = required;
                    break;
                }
                next = Math.min(cap, doubled);
            }
            data = Arrays.copyOf(data, next);
        }
    }

    private final class SignalView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float[] waveA = new float[0];
        private float[] waveB = new float[0];
        private long[] calibration = new long[0];

        SignalView() {
            super(StudioV2Activity.this);
            paint.setTypeface(android.graphics.Typeface.MONOSPACE);
            setBackgroundColor(Color.rgb(6, 14, 24));
        }

        void setSamples(AudioSample a, AudioSample b) {
            waveA = downsample(a);
            waveB = downsample(b);
            invalidate();
        }

        void setCalibration(long[] values) {
            calibration = values == null ? new long[0] : values.clone();
            invalidate();
        }

        void clear() {
            Arrays.fill(waveA, 0f);
            Arrays.fill(waveB, 0f);
            Arrays.fill(calibration, 0L);
            waveA = new float[0];
            waveB = new float[0];
            calibration = new long[0];
            invalidate();
        }

        private float[] downsample(AudioSample sample) {
            if (sample == null || sample.frames == 0) return new float[0];
            int count = Math.min(256, sample.frames);
            float[] result = new float[count];
            for (int i = 0; i < count; ++i) {
                int index = (int) ((long) i * sample.frames / count);
                result[i] = sample.mono[index] / 32768f;
            }
            return result;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float density = getResources().getDisplayMetrics().density;
            float width = getWidth();
            float height = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(12f * density);
            paint.setColor(Color.rgb(205, 226, 236));
            canvas.drawText("A / B · WAVEFORM ANÔNIMA", 10f * density,
                    18f * density, paint);
            drawWave(canvas, waveA, 34f * density, height * 0.29f,
                    Color.rgb(78, 194, 255));
            drawWave(canvas, waveB, height * 0.34f, height * 0.59f,
                    Color.rgb(255, 158, 92));
            paint.setColor(Color.rgb(151, 173, 184));
            canvas.drawText("CAL · PERFIL RELATIVO", 10f * density,
                    height * 0.69f, paint);
            drawCalibration(canvas, height * 0.74f, height - 12f * density);
        }

        private void drawWave(Canvas canvas, float[] wave, float top, float bottom,
                              int color) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(color);
            float mid = (top + bottom) * 0.5f;
            if (wave.length < 2) {
                canvas.drawLine(10f, mid, getWidth() - 10f, mid, paint);
                return;
            }
            float step = (getWidth() - 20f) / (wave.length - 1);
            float lastX = 10f;
            float lastY = mid - wave[0] * (bottom - top) * 0.45f;
            for (int i = 1; i < wave.length; ++i) {
                float x = 10f + step * i;
                float y = mid - wave[i] * (bottom - top) * 0.45f;
                canvas.drawLine(lastX, lastY, x, y, paint);
                lastX = x;
                lastY = y;
            }
        }

        private void drawCalibration(Canvas canvas, float top, float bottom) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(Color.rgb(142, 235, 171));
            if (calibration.length < 2) {
                canvas.drawLine(10f, (top + bottom) * 0.5f,
                        getWidth() - 10f, (top + bottom) * 0.5f, paint);
                return;
            }
            long max = 1L;
            for (long value : calibration) if (value > max) max = value;
            float step = (getWidth() - 20f) / (calibration.length - 1);
            float lastX = 10f;
            float lastY = bottom - (float) calibration[0] / max * (bottom - top);
            for (int i = 1; i < calibration.length; ++i) {
                float x = 10f + step * i;
                float y = bottom - (float) calibration[i] / max * (bottom - top);
                canvas.drawLine(lastX, lastY, x, y, paint);
                lastX = x;
                lastY = y;
            }
        }
    }
}
