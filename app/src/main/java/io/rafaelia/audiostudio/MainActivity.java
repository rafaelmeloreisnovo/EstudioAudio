/*
 * Copyright (c) 2026 Rafael Melo Reis.
 * SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1
 * Research/evaluation use: see LICENSE_RESEARCH_COMMERCIAL.md.
 * Commercial use requires a separate written agreement with the rights holder.
 */

package io.rafaelia.audiostudio;

import android.Manifest;
import android.app.Activity;
import android.media.AudioDeviceInfo;
import android.widget.AdapterView;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int REQ_AUDIO = 100;
    private static final int REQ_PICK = 101;

    private static final String[] PROFILES = {
            "Mobile voice · target energy",
            "Narration · target energy",
            "Broadcast · target energy · NOT_AUDITED",
            "Music clean · target energy"
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final PcmPlaybackEngine playback = new PcmPlaybackEngine();
    private final AuthorialGuidePlayer guide = new AuthorialGuidePlayer();

    private TextView status;
    private EditText scriptEdit;
    private TextView prompterText;
    private ScrollView prompterScroll;
    private SeekBar speedSeek;
    private TextView speedLabel;
    private Spinner profileSpinner;
    private StudioWorkspaceView studioWorkspaceView;
    // On-demand industrial A/B console; no new recorder or playback engine.
    private TextView comparisonPipelineBox;
    private TextView comparisonMetricsBox;
    private SpectrumView comparisonReferenceView;
    private SpectrumView comparisonResponseView;
    // Experimental opt-in overlay; original recorder and mastering stay unchanged.
    private VoiceBodyFieldView voiceBodyField;
    private VoiceBodyMotionProbe voiceBodyProbe;
    private Button voiceBodyToggle;
    private boolean voiceBodyActive;
    private final long[] voiceBodySpectrum = new long[16];
    private final short[] liveWave = new short[512];
    private WaveLabPlotView liveWaveLab;
    private LiveMouthView liveMouth;
    private Spinner inputRoute, outputRoute;
    private final boolean[] liveOptions = {false, false, false}; // mouth, motion, acoustic descriptors
    private int sessionLevel;
    private TextView acousticSummary;
    private Button sessionSettings;
    private TextView audioHardware;
    private AudioDeviceInfo[] inputDevices,outputDevices;
    private File lastLiveReceipt;
    private File lastLiveRaw;
    private boolean liveExportRunning;

    private AudioRecorderEngine recorder;
    private File recordedPcm;
    private File lastMasteredPcm;
    private File lastZrf;
    private File lastCfr;
    private RelativeCalibrationEngine.Result lastCalibrationResult;
    private int lastMasteredRate = 48000;
    private int lastMasteredChannels = 1;
    private Uri lastOutput;
    private Uri lastEvidenceUri;

    private boolean pendingNarration;
    private boolean foreground;
    private int countdownGeneration;
    private volatile boolean calibrationCancelled;
    private TextView simpleState;
    private boolean pendingCalibration;
    private volatile boolean calibrationRunning;
    private volatile boolean evidenceRunning;
    // JNI DSP/meter states are platform-owned and currently shared: serialize sessions.
    private final AudioProcessingGate processingGate = new AudioProcessingGate();
    private boolean prompterRunning;
    private boolean telemetryRunning;

    private final Runnable prompterTick = new Runnable() {
        @Override
        public void run() {
            if (!prompterRunning) return;
            int wpm = currentWpm();
            int pixels = Math.max(1, wpm / 45);
            prompterScroll.scrollBy(0, pixels);
            ui.postDelayed(this, 100);
        }
    };

    private final Runnable telemetryTick = new Runnable() {
        @Override
        public void run() {
            if (!telemetryRunning || recorder == null) return;
            AudioRecorderEngine.CaptureStats capture = recorder.getStats();
            int peakPct = (int) ((long) capture.peak * 100L / 32768L);
            int rmsPct = (int) ((long) capture.rms * 100L / 32768L);
            status.setText("GRAVANDO · PCM16 mono · 48 kHz · " + capture.source +
                    "\nPico de amostra " + peakPct + "% FS · RMS acumulado " + rmsPct +
                    "% FS · amostras nos limites PCM16 " + capture.clipped +
                    "\nEntrada efetiva: " + recorder.activeRoute() + "\nWaveLab: " + recorder.instrumentationState());
            LiveWaveEvidence.Frame frame=recorder.waveFrame();
            if(frame!=null){
                if(liveWaveLab!=null&&liveWaveLab.getVisibility()==View.VISIBLE)liveWaveLab.setSpectrum(frame.bands);
                if(liveMouth!=null&&liveMouth.getVisibility()==View.VISIBLE)liveMouth.update(frame.rmsFs);
                if(liveOptions[2])showAcousticSummary(frame);
            }
            if (studioWorkspaceView != null) {
                int liveCount = recorder.copyLatest(liveWave);
                studioWorkspaceView.setCaptureStats(
                        peakPct, rmsPct, capture.clipped, capture.samples, capture.source);
                studioWorkspaceView.setWaveform(liveWave, liveCount);
            }
            if (voiceBodyActive && voiceBodyField != null) {
                int liveCount = recorder.copyLatest(liveWave);
                if (liveCount > 0) {
                    // Reuse the existing JNI -> freestanding C Goertzel observer.
                    NativeDsp.nativeSpectrum(liveWave, liveCount, 1, voiceBodySpectrum);
                    voiceBodyField.showFrame(
                            voiceBodySpectrum, voiceBodySpectrum.length,
                            capture.samples,
                            voiceBodyProbe == null ? null : voiceBodyProbe.snapshot());
                }
            }
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(buildUi());
        restoreLiveSession();

        // First launch is usable immediately; setup is explicitly opened from tools.
    }

    private View buildUi() {
        ScrollView root = new ScrollView(this);
        root.setFillViewport(true);
        LinearLayout shell=verticalPanel();shell.setBackgroundColor(Color.rgb(10,13,17));
        shell.setPadding(dp(10),dp(4),dp(10),0);
        LinearLayout box = verticalPanel();
        int pad = dp(10);
        box.setPadding(pad, pad, pad, dp(16));
        box.setBackgroundColor(Color.rgb(10, 13, 17));
        TextView title = sectionLabel("EstudioAudio · WaveLab");
        title.setTextSize(23f); shell.addView(title);
        simpleState=new TextView(this);simpleState.setTextSize(15f);
        simpleState.setTextColor(Color.rgb(235,241,245));
        simpleState.setText("Microfone inativo");
        simpleState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        shell.addView(simpleState);

        buildLiveStudio(box);
        LinearLayout transport=row();
        Button recordSimple=button("● REC");recordSimple.setContentDescription("Gravar áudio");
        recordSimple.setOnClickListener(v->{guide.stop();ensurePermissionAndRecord(false);});
        Button stopSimple=button("■ Parar");stopSimple.setContentDescription("Parar e guardar original privado");
        stopSimple.setOnClickListener(v->stopPrivateCapture());
        transport.addView(recordSimple,weight());transport.addView(stopSimple,weight());shell.addView(transport);
        LinearLayout playbackRow=row();
        Button listenSimple=button("▶ Ouvir");listenSimple.setOnClickListener(v->{guide.stop();playMaster();});
        Button stopSound=button("Parar som");stopSound.setOnClickListener(v->stopSoundAndCountdown());
        playbackRow.addView(listenSimple,weight());playbackRow.addView(stopSound,weight());shell.addView(playbackRow);
        status = new TextView(this);
        status.setTextSize(14f);status.setTextColor(Color.rgb(188,200,209));
        status.setPadding(dp(4),dp(3),dp(4),dp(4));box.addView(status);

        LinearLayout nav=row();
        sessionSettings=button("Configurar sessão");sessionSettings.setOnClickListener(v->showSessionOptions());
        Button moreToggle=button("Avançado");
        nav.addView(sessionSettings,weight());nav.addView(moreToggle,weight());box.addView(nav);
        Button help=button("Manual");
        help.setOnClickListener(v->showCompactManual());box.addView(help);

        // Optional panels follow navigation; transport never scrolls away.
        for(View layer:new View[]{acousticSummary,liveMouth,voiceBodyField}){
            android.view.ViewGroup.LayoutParams lp=layer.getLayoutParams();box.removeView(layer);box.addView(layer,lp);
        }
        LinearLayout advancedPanel=verticalPanel();advancedPanel.setVisibility(View.GONE);box.addView(advancedPanel);
        moreToggle.setOnClickListener(v->togglePanel(advancedPanel,moreToggle,"Avançado","Recolher avançado"));
        Button masterSimple=button("Parar e criar áudio na biblioteca de mídia");
        masterSimple.setOnClickListener(v->stopAndMaster());advancedPanel.addView(masterSimple);
        Button savedMaster=button("Tratar último original guardado");
        savedMaster.setOnClickListener(v->masterSavedOriginal());advancedPanel.addView(savedMaster);
        Button importAudio=button("Importar áudio e tratar");importAudio.setOnClickListener(v->pickAudio());advancedPanel.addView(importAudio);
        advancedPanel.addView(sectionLabel("Perfil de processamento"));
        profileSpinner=new Spinner(this);
        ArrayAdapter<String> profiles=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,PROFILES);
        profiles.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        profileSpinner.setAdapter(profiles);advancedPanel.addView(profileSpinner);
        buildAudioRoutes(advancedPanel);
        Button study=button("WaveLab · estudo controlado");study.setOnClickListener(v->openIdleModule(ControlledWaveStudyActivity.class));advancedPanel.addView(study);
        Button instruments=button("Instrumentos e sensores");instruments.setOnClickListener(v->openIdleModule(InstrumentSurveyActivity.class));advancedPanel.addView(instruments);
        Button timbre=button("Timbre · analisar WAV autorizado");timbre.setOnClickListener(v->openIdleModule(TimbreLearningLabActivity.class));advancedPanel.addView(timbre);
        Button voiceV2=button("Estúdio V2 · voz anonimizada + calibração");voiceV2.setOnClickListener(v->openIdleModule(StudioV2Activity.class));advancedPanel.addView(voiceV2);
        Button discover=button("Recursos e informações");
        discover.setContentDescription("Abrir telas de recursos, confiança e links do EstudioAudio");
        discover.setMinHeight(dp(52));
        discover.setOnClickListener(v -> {
            if (idleModuleBlocked()) {
                status.setText("STUDIO_DISCOVER_BLOCKED · finalize a sessão de áudio primeiro");
                return;
            }
            guide.stop();
            startActivity(new Intent(this, StudioDiscoverActivity.class));
        });
        advancedPanel.addView(discover);

        Button technical=button("Painel técnico");advancedPanel.addView(technical);
        studioWorkspaceView = new StudioWorkspaceView(this);
        studioWorkspaceView.setCalibrationState(
                "CAL=DIGITAL+RELATIVE | ABS_SPL=PENDING_PHYSICAL_REFERENCE");
        studioWorkspaceView.setContainerState(
                "ZRF=RECORDER_WIRED | CFR=RELATIVE_READY");
        studioWorkspaceView.setActionListener(new StudioWorkspaceView.ActionListener() {
            @Override public void onRecord() {
                guide.stop();
                ensurePermissionAndRecord(false);
            }
            @Override public void onStopAndMaster() {
                stopAndMaster();
            }
            @Override public void onPlayMaster() {
                guide.stop();
                playMaster();
            }
            @Override public void onRunRelativeCalibration() {
                guide.stop();
                ensurePermissionAndCalibrate();
            }
            @Override public void onGenerateEvidence() {
                generateEvidenceBundle();
            }
        });
        refreshSystemPanel();
        advancedPanel.addView(studioWorkspaceView,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));

        studioWorkspaceView.setVisibility(View.GONE);
        technical.setOnClickListener(v->togglePanel(studioWorkspaceView,technical,"Painel técnico","Recolher painel"));
        Button narrationToggle=button("Narração e leitura guiada");advancedPanel.addView(narrationToggle);
        LinearLayout narrationPanel=verticalPanel();narrationPanel.setVisibility(View.GONE);
        buildNarrationPanel(narrationPanel);advancedPanel.addView(narrationPanel);
        narrationToggle.setOnClickListener(v->togglePanel(narrationPanel,narrationToggle,"Narração e leitura guiada","Recolher narração"));
        Button tools=button("Calibração, provas e exportação");advancedPanel.addView(tools);
        LinearLayout toolsPanel=verticalPanel();toolsPanel.setVisibility(View.GONE);
        buildAdvancedPanel(toolsPanel);advancedPanel.addView(toolsPanel);
        tools.setOnClickListener(v->togglePanel(toolsPanel,tools,"Calibração, provas e exportação","Recolher ferramentas"));
        root.addView(box);shell.addView(root,new LinearLayout.LayoutParams(-1,0,1f));refreshReadyState();return shell;
    }

    private boolean idleModuleBlocked() {
        return recorder!=null||processingGate.busy()||calibrationRunning||evidenceRunning||playback.isPlaying();
    }

    private void openIdleModule(Class<?> activity) {
        if(idleModuleBlocked()){
            status.setText("Finalize a sessão atual antes de abrir outro módulo.");return;
        }
        guide.stop();startActivity(new Intent(this,activity));
    }

    private void showCompactManual() {
        new android.app.AlertDialog.Builder(this).setTitle("Manual · EstudioAudio")
            .setMessage("1. Configure a sessão, se desejar. O espectro permanece visível.\n\n2. Toque REC e confirme o microfone. Parar preserva o original privado.\n\n3. Avançado: tratamento, rotas, timbre, instrumentos, estudo controlado e exportação.\n\n4. Voz-guia: somente síntese metálica experimental, sem perfil de locutor aplicado. Timbre analisa características acústicas, não identidade.\n\n5. dBFS não é SPL. Boca 3D é metáfora do envelope; movimento não é diagnóstico.\n\n6. Grave outras pessoas só com autorização. Menores com responsável. Testes acústicos: sem fones, volume baixo, longe do ouvido; pare se houver desconforto. Exportação é explícita.")
            .setPositiveButton("Fechar",null).show();
    }

    private void showSessionOptions() {
        if(recorder!=null||processingGate.busy()||calibrationRunning||evidenceRunning){
            status.setText("Configuração bloqueada durante a sessão.");return;
        }
        LinearLayout choices=verticalPanel();choices.setPadding(dp(16),dp(8),dp(16),dp(8));
        Spinner level=new Spinner(this);
        ArrayAdapter<String> levels=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,
            new String[]{"Simples","Intermediário","Avançado","Expert / pesquisador"});
        levels.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        level.setAdapter(levels);level.setSelection(sessionLevel);choices.addView(level);
        String[] labels={"Boca 3D · envelope","Voz × movimento · acelerômetro","Timbre · descritores do espectro"};
        android.widget.CheckBox[] checks=new android.widget.CheckBox[labels.length];
        for(int i=0;i<labels.length;i++){
            checks[i]=new android.widget.CheckBox(this);checks[i].setText(labels[i]);
            checks[i].setMinHeight(dp(48));checks[i].setChecked(liveOptions[i]);choices.addView(checks[i]);
        }
        final int[] last={sessionLevel};
        level.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){
                if(pos==last[0])return;last[0]=pos;
                checks[0].setChecked(pos>=2);checks[1].setChecked(false);checks[2].setChecked(pos>=1);
            }
            @Override public void onNothingSelected(AdapterView<?> parent){}
        });
        new android.app.AlertDialog.Builder(this).setTitle("O que observar nesta sessão?")
            .setView(choices).setNegativeButton("Cancelar",null).setPositiveButton("Aplicar",(d,w)->{
                sessionLevel=level.getSelectedItemPosition();
                for(int i=0;i<checks.length;i++)liveOptions[i]=checks[i].isChecked();
                applyLiveOptions();
            }).show();
    }

    private void applyLiveOptions() {
        liveMouth.setVisibility(liveOptions[0]?View.VISIBLE:View.GONE);
        voiceBodyField.setVisibility(liveOptions[1]?View.VISIBLE:View.GONE);
        acousticSummary.setVisibility(liveOptions[2]?View.VISIBLE:View.GONE);
        acousticSummary.setText("Timbre · aguardando janela PCM");
    }

    private void buildNarrationPanel(LinearLayout panel) {
        panel.addView(sectionLabel("NARRATION / TELEPROMPTER"));

        scriptEdit = new EditText(this);
        scriptEdit.setHint("Script / teleprompter text");
        scriptEdit.setMinLines(2);
        scriptEdit.setMaxLines(5);
        scriptEdit.setTextColor(Color.rgb(222, 229, 234));
        scriptEdit.setHintTextColor(Color.rgb(120, 137, 149));
        scriptEdit.setInputType(
                InputType.TYPE_CLASS_TEXT |
                InputType.TYPE_TEXT_FLAG_MULTI_LINE |
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        panel.addView(scriptEdit);

        LinearLayout controls = row();
        Button loadScript = button("Load text");
        loadScript.setOnClickListener(v -> loadPrompter());
        Button recordNarration = button("Record narration");
        recordNarration.setOnClickListener(v -> { guide.stop(); ensurePermissionAndRecord(true); });
        Button stopText = button("Stop text");
        stopText.setOnClickListener(v -> stopPrompter());
        controls.addView(loadScript, weight());
        controls.addView(recordNarration, weight());
        controls.addView(stopText, weight());
        panel.addView(controls);
        Button robotGuide = button("Voz-guia metálica · experimental");
        robotGuide.setOnClickListener(v -> {
            if (guide.isPlaying()) { guide.stop();status.setText("Voz robótica interrompida."); }
            else if (recorder != null || processingGate.busy() || calibrationRunning || evidenceRunning) {
                status.setText("ROBOT_GUIDE_BLOCKED · sessão ativa");
            } else if (guide.playRobotic(scriptEdit.getText().toString())) {
                status.setText("Síntese metálica fixa · sem perfil vocal · percepção NÃO VALIDADA");
            } else {status.setText("ROBOT_GUIDE_BLOCKED · texto inválido ou sessão ocupada");}
        });
        panel.addView(robotGuide);
        // Explicit educational preset only; never starts AudioTrack or records.
        Button networkNarration = button("Rede complexa · roteiro");
        networkNarration.setOnClickListener(v -> {
            guide.stop();
            scriptEdit.setText(ComplexNetworkNarrationPreset.ptBrScript());
            status.setText("Rede complexa · exemplo carregado. Voz-guia experimental opcional; inteligibilidade NÃO VALIDADA.");
        });
        panel.addView(networkNarration);

        Button physicalObserver = button("Observador físico · roteiro");
        physicalObserver.setOnClickListener(v -> {
            guide.stop();
            scriptEdit.setText("Cole aqui a resposta que será lida por um TTS externo. "
                + "Reproduza o áudio em outro aplicativo, como GPT, DeepSeek ou Claude, "
                + "e grave pelo botão físico do EstudioAudio. "
                + "O observador mede pausas, silêncios, glitches e mudanças acústicas candidatas. "
                + "Ele não identifica pessoa, sexo ou voz humana. "
                + "Qualquer mudança de tom ou leitor fica como TOKEN_VAZIO até existir evidência física revisável.");
            status.setText("Observador físico: cole texto, toque TTS externo, grave pelo app. Voz/pessoa/sexo NÃO CLAIMED.");
        });
        panel.addView(physicalObserver);
        speedLabel = new TextView(this);
        speedLabel.setTextColor(Color.rgb(164, 180, 191));
        speedLabel.setTextSize(10f);
        panel.addView(speedLabel);

        speedSeek = new SeekBar(this);
        speedSeek.setMax(160);
        speedSeek.setProgress(60);
        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateSpeedLabel();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        panel.addView(speedSeek);
        updateSpeedLabel();

        prompterScroll = new ScrollView(this);
        prompterScroll.setFillViewport(true);
        prompterText = new TextView(this);
        prompterText.setTextSize(22f);
        prompterText.setTextColor(Color.rgb(232, 238, 242));
        prompterText.setLineSpacing(8f, 1.10f);
        prompterText.setPadding(dp(8), dp(8), dp(8), dp(30));
        prompterText.setText("Teleprompter");
        prompterScroll.addView(prompterText);
        panel.addView(prompterScroll,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(150)));
    }


    private void buildLiveStudio(LinearLayout box) {
        liveWaveLab=new WaveLabPlotView(this);liveWaveLab.setSpectralOnly();
        liveWaveLab.setContentDescription("Espectro relativo PCM, seis bandas Goertzel, não SPL");
        box.addView(liveWaveLab,new LinearLayout.LayoutParams(-1,dp(180)));
        acousticSummary=new TextView(this);acousticSummary.setTextColor(Color.rgb(215,232,242));
        acousticSummary.setTextSize(14f);box.addView(acousticSummary);
        liveMouth=new LiveMouthView(this);
        box.addView(liveMouth,new LinearLayout.LayoutParams(-1,dp(150)));
        voiceBodyField=new VoiceBodyFieldView(this);
        box.addView(voiceBodyField,new LinearLayout.LayoutParams(-1,dp(180)));
        applyLiveOptions();
    }

    private void buildAudioRoutes(LinearLayout details) {
        audioHardware=new TextView(this);audioHardware.setTextColor(Color.rgb(188,200,209));audioHardware.setTextSize(12f);details.addView(audioHardware);
        LinearLayout routes=row();inputRoute=new Spinner(this);outputRoute=new Spinner(this);
        routes.addView(inputRoute,weight());routes.addView(outputRoute,weight());details.addView(routes);
        Button refresh=button("Atualizar entradas e saídas");refresh.setOnClickListener(v->{
            if(recorder==null&&!playback.isPlaying()&&!calibrationRunning)refreshAudioRoutes();
        });details.addView(refresh);
        Button export=button("Exportar PCM original + WaveLab CSV");export.setOnClickListener(v->exportLiveSession());details.addView(export);
        refreshAudioRoutes();
    }

    private void showAcousticSummary(LiveWaveEvidence.Frame frame) {
        int strongest=-1;double max=Double.NEGATIVE_INFINITY;
        for(int i=0;i<frame.bands.length;i++){
            double value=frame.bands[i];if(Double.isFinite(value)&&value>max){max=value;strongest=i;}
        }
        String band=strongest<0?"TOKEN_VAZIO":WaveLabCore.BANDS_HZ[strongest]+" Hz";
        acousticSummary.setText("Timbre · banda mais forte entre as 6: "+band+
            "\nRMS "+Math.round(frame.rmsFs*100)+"% FS · pico "+Math.round(frame.peakFs*100)+
            "% FS · janela até amostra "+frame.endSample+"\nNão é F0 nem identificação de voz.");
    }

    private void refreshAudioRoutes(){
        inputDevices=AudioRouteInventory.list(this,true);outputDevices=AudioRouteInventory.list(this,false);
        routeAdapter(inputRoute,inputDevices,"Entrada automática");
        routeAdapter(outputRoute,outputDevices,"Saída automática");
        audioHardware.setText(AudioRouteInventory.describe(this)+"\nContagens Android ≠ quantidade física de alto-falantes.");
    }
    private void routeAdapter(Spinner spinner,AudioDeviceInfo[] devices,String auto){
        String[] labels=new String[devices.length+1];labels[0]=auto;
        for(int i=0;i<devices.length;i++)labels[i+1]=AudioRouteInventory.label(devices[i]);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);spinner.setAdapter(adapter);
    }
    private AudioDeviceInfo selectedRoute(Spinner spinner,AudioDeviceInfo[] devices){
        int i=spinner.getSelectedItemPosition()-1;return i>=0&&i<devices.length?devices[i]:null;
    }
    private void restoreLiveSession(){
        String name=getPreferences(MODE_PRIVATE).getString("last_complete_live_pcm","");
        if(name==null||!name.matches("rafaelia_raw_[A-Za-z0-9_-]+_48k\\.pcm"))return;
        File raw=new File(new File(getFilesDir(),"live_sessions"),name);
        File receipt=new File(raw.getParentFile(),name+".wavelab.csv");
        if(raw.isFile()&&receipt.isFile()){lastLiveRaw=raw;lastLiveReceipt=receipt;}
    }
    private void exportLiveSession(){
        final File raw=lastLiveRaw,receipt=lastLiveReceipt;
        if(liveExportRunning||recorder!=null||raw==null||receipt==null||!raw.isFile()||!receipt.isFile()){
            status.setText("Nenhuma sessão PCM + WaveLab fechada disponível.");return;
        }
        new android.app.AlertDialog.Builder(this).setTitle("Exportação local de áudio e instrumentação")
            .setMessage("Copiar a última sessão completa ("+raw.getName()+") e o CSV WaveLab para Downloads/RafaeliaAudio/Sessions? Sem upload.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Exportar",(d,w)->{
                if(liveExportRunning)return;liveExportRunning=true;
                new Thread(()->{
                    try{LiveWaveEvidence.verifyFiles(raw,receipt);
                        copyLiveFile(raw,"application/octet-stream");copyLiveFile(receipt,"text/csv");
                        runOnUiThread(()->status.setText("PCM original + CSV WaveLab exportados; SHA-256 e tamanho do PCM conferidos antes da cópia."));
                    }catch(Exception e){runOnUiThread(()->status.setText("Exportação parcial ou falha: "+e.getMessage()));}
                    finally{runOnUiThread(()->liveExportRunning=false);}
                },"rafaelia-live-export").start();
            }).show();
    }
    private void copyLiveFile(File file,String mime) throws java.io.IOException {
        ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.DISPLAY_NAME,file.getName());
        values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/RafaeliaAudio/Sessions");
        values.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new java.io.IOException("destino indisponível");
        try(java.io.InputStream in=new java.io.FileInputStream(file);java.io.OutputStream out=getContentResolver().openOutputStream(uri,"w")){
            if(out==null)throw new java.io.IOException("saída indisponível");
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
        }catch(java.io.IOException|RuntimeException e){getContentResolver().delete(uri,null,null);throw e;}
        publishOutput(uri);
    }

    private void buildAdvancedPanel(LinearLayout panel) {
        panel.addView(sectionLabel("EXECUTABLE TOOLS"));

        LinearLayout first = row();
        Button preflight = button("Pre-flight");
        preflight.setOnClickListener(v -> StudioWizard.show(this, this::refreshReadyState));
        Button stopPlayback = button("Stop playback");
        stopPlayback.setOnClickListener(v -> playback.stop());
        first.addView(preflight, weight());
        first.addView(stopPlayback, weight());
        panel.addView(first);

        Button waveLab = button("Wave physics lab · read-only");
        waveLab.setOnClickListener(v -> {
            if (recorder != null || processingGate.busy() || calibrationRunning || evidenceRunning) {
                status.setText("WAVE_LAB_BLOCKED — finish audio and evidence sessions first");
                return;
            }
            Intent intent = new Intent(this, WavePhysicsLabActivity.class);
            if (lastCalibrationResult != null) {
                intent.putExtra("calibrated", true);
                intent.putExtra("lag_samples", lastCalibrationResult.bestLag);
                intent.putExtra("rt60_relative_ms", lastCalibrationResult.preferredRt60Millis());
            }
            startActivity(intent);
        });
        panel.addView(waveLab);

        panel.addView(sectionLabel("LAB A/B · REPRODUZIR → CAPTAR → COMPARAR"));
        Button abCycle = button("▶ Orquestrar teste físico / 16 faixas");
        abCycle.setOnClickListener(v -> {
            guide.stop();
            if (comparisonPipelineBox != null) comparisonPipelineBox.setText(
                    "00_PREFLIGHT · microfone + exclusao de sessoes" +
                    "\nMETROLOGIA=RELATIVA · CAL_ABS=TOKEN_VAZIO_PHYSICAL_REFERENCE");
            ensurePermissionAndCalibrate();
        });
        panel.addView(abCycle);
        comparisonPipelineBox = new TextView(this);
        comparisonPipelineBox.setTextSize(11f);
        comparisonPipelineBox.setTextColor(Color.rgb(188, 200, 209));
        comparisonPipelineBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        comparisonPipelineBox.setText(
                "PIPELINE=READY · gerar sweep C → AudioTrack → AudioRecord → " +
                "sync → C observer → CFR → ZIPRAF\n" +
                "P0 DEVICE_REPLAY=NOT_RUN · P1 ABS_SPL=PENDING_PHYSICAL_REFERENCE");
        panel.addView(comparisonPipelineBox);
        comparisonMetricsBox = new TextView(this);
        comparisonMetricsBox.setTextSize(11f);
        comparisonMetricsBox.setTextColor(Color.rgb(188, 200, 209));
        comparisonMetricsBox.setText("REF/CAPTURE=NOT_RUN · fonte/medicao/recibo separados");
        panel.addView(comparisonMetricsBox);
        panel.addView(sectionLabel("REFERENCIA · ENERGIA/16 JANELAS DA VARREDURA"));
        comparisonReferenceView = new SpectrumView(this);
        panel.addView(comparisonReferenceView);
        panel.addView(sectionLabel("MICROFONE · ENERGIA/16 JANELAS ALINHADAS"));
        comparisonResponseView = new SpectrumView(this);
        panel.addView(comparisonResponseView);
        Button showLast = button("Rever a última comparação (sem nova execução)");
        showLast.setOnClickListener(v -> {
            if (lastCalibrationResult == null) {
                comparisonPipelineBox.setText(
                        "REVIEW=NOT_RUN · execute antes o teste físico com permissão");
                return;
            }
            showComparison(lastCalibrationResult);
            comparisonPipelineBox.setText(
                    "REVIEW=CACHED_RESULT_ONLY · não houve nova captura" +
                    "\nCFR=REFERENCIA+CAPTURA_PRESERVADAS · SHA=ZIPRAF_PROOF_ON_DEMAND");
        });
        panel.addView(showLast);
        Button persistCfr = button("Salvar CFR + SHA-256 nos Downloads");
        persistCfr.setOnClickListener(v -> exportComparisonCfr());
        panel.addView(persistCfr);
        panel.addView(sectionLabel(
                "CFR guarda áudio do microfone: exportação local explícita; sem upload"));

        panel.addView(sectionLabel("PCM EXPORT FORMATS"));

        LinearLayout exportPrimary = row();
        Button rawExport = button("RAW");
        rawExport.setOnClickListener(v -> exportMasterRaw());
        Button wavExport = button("WAV");
        wavExport.setOnClickListener(v -> exportMasterWav());
        Button aiffExport = button("AIFF");
        aiffExport.setOnClickListener(v -> exportMasterAiff());
        exportPrimary.addView(rawExport, weight());
        exportPrimary.addView(wavExport, weight());
        exportPrimary.addView(aiffExport, weight());
        panel.addView(exportPrimary);

        LinearLayout exportSecondary = row();
        Button auExport = button("AU / SND");
        auExport.setOnClickListener(v -> exportMasterAu());
        Button cafExport = button("CAF / LPCM");
        cafExport.setOnClickListener(v -> exportMasterCaf());
        exportSecondary.addView(auExport, weight());
        exportSecondary.addView(cafExport, weight());
        panel.addView(exportSecondary);

        LinearLayout share = row();
        Button shareAudio = button("Share processed audio");
        shareAudio.setOnClickListener(v -> shareLast());
        Button shareEvidence = button("Share ZIPRAF");
        shareEvidence.setOnClickListener(v -> shareEvidenceBundle());
        share.addView(shareAudio, weight());
        share.addView(shareEvidence, weight());
        panel.addView(share);
    }

    private LinearLayout verticalPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(4), dp(8), dp(4), dp(8));
        return panel;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private TextView sectionLabel(String label) {
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextSize(14f);
        text.setTextColor(Color.rgb(188, 200, 209));
        text.setAccessibilityHeading(true);
        text.setPadding(dp(5), dp(10), dp(5), dp(4));
        return text;
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16f);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setSingleLine(false);
        button.setTextColor(Color.rgb(235, 241, 245));
        button.setBackgroundTintList(ColorStateList.valueOf(Color.rgb(35, 49, 60)));
        return button;
    }

    private void togglePanel(
            View panel, Button trigger, String closedLabel, String openLabel) {
        boolean opening = panel.getVisibility() != View.VISIBLE;
        panel.setVisibility(opening ? View.VISIBLE : View.GONE);
        trigger.setText(opening ? openLabel : closedLabel);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void refreshReadyState() {
        if (status == null) return;
        status.setText(
                "Pronto. Escolha uma ação. Nenhuma gravação iniciada.");
        refreshSystemPanel();
    }

    private void refreshSystemPanel() {
        if (studioWorkspaceView == null) return;
        studioWorkspaceView.setSystemState(SystemAccessSnapshot.describe(this));
        studioWorkspaceView.setOriginState(SystemAccessSnapshot.originState());
        studioWorkspaceView.setSignatureState(SystemAccessSnapshot.signatureState());
    }

    private int currentWpm() {
        return 80 + speedSeek.getProgress();
    }

    private void updateSpeedLabel() {
        if (speedLabel != null && speedSeek != null) {
            speedLabel.setText("Teleprompter speed · " + currentWpm() + " WPM");
        }
    }

    private void loadPrompter() {
        String text = scriptEdit.getText().toString().trim();
        if (text.length() == 0) {
            status.setText("Script empty · write or paste text first.");
            return;
        }
        prompterText.setText(text + "\n\n");
        prompterScroll.scrollTo(0, 0);
        status.setText("Narration script loaded.");
    }

    private void startPrompter() {
        if (prompterRunning) return;
        prompterRunning = true;
        ui.removeCallbacks(prompterTick);
        ui.post(prompterTick);
    }

    private void stopPrompter() {
        prompterRunning = false;
        ui.removeCallbacks(prompterTick);
    }

    private void pickAudio() {
        new android.app.AlertDialog.Builder(this).setTitle("Importar e tratar áudio?").setMessage("O áudio selecionado será processado e uma versão tratada será salva na biblioteca de mídia. Escolha somente conteúdo autorizado.").setNegativeButton("Cancelar",null).setPositiveButton("Escolher áudio",(d,v)->{
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("audio/*");startActivityForResult(intent,REQ_PICK);
        }).show();
    }

    private void generateEvidenceBundle() {
        if (processingGate.busy() || calibrationRunning || recorder != null) {
            status.setText("PROOF_BLOCKED — audio session is still active");
            return;
        }
        if (evidenceRunning) {
            status.setText("Evidence / ZIPRAF generation is already running.");
            return;
        }

        evidenceRunning = true;
        // Do not contaminate microphone/sensor evidence with app playback.
        playback.stop();
        guide.stop();
        status.setText(
                "PROOF · ação explícita: coletando μ∆ local · bounded sensor window + evidence…");

        MicroDeltaVibrationProbe.run(this, 2200L, vibration -> {
            MicroDeltaMagnetometerProbe.run(this, 2200L, magnetometer -> {
                new Thread(() -> {
                    try {
                        EvidenceBundleWriter.Result rawResult = EvidenceBundleWriter.write(
                                this,
                                vibration,
                                magnetometer,
                                lastZrf,
                                lastCfr,
                                lastMasteredPcm,
                                lastCalibrationResult);
                        AssuranceZiprafWriter.Result result = AssuranceZiprafWriter.write(
                                this,
                                rawResult,
                                vibration,
                                magnetometer,
                                lastZrf,
                                lastCfr,
                                lastMasteredPcm,
                                lastCalibrationResult);
                        lastEvidenceUri = result.uri;
                        runOnUiThread(() -> status.setText(
                                "ZIPRAF GENERATED · " + result.displayName +
                                "\nstate=" + result.starState +
                                " · relations=" + result.relationCount +
                                " · gaps=" + result.gapCount +
                                "\nNORMATIVE_AUDIT=NOT_AUDITED · claim_allowed=false"));
                    } catch (Exception e) {
                        runOnUiThread(() ->
                                status.setText("ZIPRAF generation failed · " + e.getMessage()));
                    } finally {
                        evidenceRunning = false;
                    }
                }, "rafaelia-assurance-zipraf-writer").start();
            });
        });
    }

    private void shareEvidenceBundle() {
        if (lastEvidenceUri == null) {
            status.setText("Generate a ZIPRAF bundle before sharing.");
            return;
        }

        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/zip");
        send.putExtra(Intent.EXTRA_STREAM, lastEvidenceUri);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        confirmExternalShare("Compartilhar pacote de evidências?", "Pode conter informações do aparelho e medições. Revise antes de enviar a outro aplicativo.",send);
    }

    private void ensurePermissionAndRecord(boolean narration) {
        if(!foreground||recorder!=null||calibrationRunning||evidenceRunning||processingGate.busy())return;
        new android.app.AlertDialog.Builder(this).setTitle("Iniciar gravação?")
            .setMessage("O microfone será ativado. Grave outras pessoas somente com autorização. Para menores, use com um responsável. Parar guarda o original em área privada; criar versão tratada salva na biblioteca de mídia." + (liveOptions[1]?" A observação de movimento selecionada usa o acelerômetro durante REC.":""))
            .setNegativeButton("Cancelar",null).setPositiveButton("Gravar",(d,v)->requestRecordAfterConsent(narration)).show();
    }
    private void requestRecordAfterConsent(boolean narration) {
        if(!foreground)return;
        pendingCalibration = false;
        pendingNarration = narration;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }

        if (narration) {
            countdown(3);
        } else {
            startRecording(false);
        }
    }

    private void ensurePermissionAndCalibrate() {
        if(!foreground||recorder!=null||calibrationRunning||evidenceRunning||processingGate.busy())return;
        new android.app.AlertDialog.Builder(this).setTitle("Teste acústico com som e microfone")
            .setMessage("O aparelho emitirá sons de teste. Retire fones, mantenha distância dos ouvidos, use volume baixo e supervisão adulta para menores. O nível físico não é calibrado. Você pode solicitar parada na tela inicial.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Iniciar teste",(d,v)->requestCalibrationAfterConsent()).show();
    }
    private void requestCalibrationAfterConsent(){
        if(!foreground)return;
        if(!StudioHearingGuard.speakerOnlyCandidate(this)){status.setText("Teste bloqueado: desconecte saídas pessoais ou externas; use o alto-falante do aparelho.");return;}
        pendingNarration = false;
        pendingCalibration = true;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        pendingCalibration = false;
        runRelativeCalibration();
    }

    private void runRelativeCalibration() {
        if (processingGate.busy() || evidenceRunning) {
            status.setText("CAL_BLOCKED — master or ZIPRAF is active");
            return;
        }
        if (calibrationRunning) {
            status.setText("Relative calibration is already running.");
            return;
        }
        if (recorder != null) {
            status.setText("Stop recording before acoustic calibration.");
            return;
        }

        calibrationCancelled=false;
        calibrationRunning = true;
        simpleState.setText("Teste acústico ativo · Parar som solicita interrupção");
        playback.stop();
        status.setText("RELATIVE CAL · sync + sweep at conservative level…");
        if (comparisonPipelineBox != null) {
            comparisonPipelineBox.setText(
                    "00_LOCK=PASS_SCOPED · AudioTrack(0.25) + AudioRecord/48kHz" +
                    "\nMIC_PERMISSION=GRANTED · CLAIM_ALLOWED=false");
        }
        if (studioWorkspaceView != null) {
            studioWorkspaceView.setCalibrationState(
                    "CAL=RUNNING_RELATIVE | ABS_SPL=PENDING_PHYSICAL_REFERENCE");
        }

        new Thread(() -> {
            try {
                File cfr = new File(
                        getCacheDir(),
                        "rafaelia_cal_" + System.currentTimeMillis() + ".cfr");
                RelativeCalibrationEngine.Result result =
                        RelativeCalibrationEngine.run(this, cfr, phase -> {
                            runOnUiThread(() -> {
                                if (comparisonPipelineBox != null && !isFinishing()) {
                                    comparisonPipelineBox.setText(
                                            "PIPELINE=" + phase +
                                            "\nFISICO=EXECUTING_LOCAL · ABS_SPL=PENDING_PHYSICAL_REFERENCE");
                                }
                            });
                        }, () -> calibrationCancelled||!StudioHearingGuard.speakerOnlyCandidate(this));
                if(calibrationCancelled)throw new java.io.IOException("Teste interrompido");
                lastCfr = result.cfrFile;
                lastCalibrationResult = result;

                runOnUiThread(() -> {
                    showComparison(result);
                    if (comparisonPipelineBox != null) comparisonPipelineBox.setText(
                            "PIPELINE=CAPTURED_AND_ANALYZED_RELATIVE" +
                            "\nREF/CAPTURE=BUFFERED_IN_CFR · observer=JNI_C_EXECUTED" +
                            "\nNEXT=GERAR_ZIPRAF_RECEIPT · " +
                            "ABS_SPL=PENDING_PHYSICAL_REFERENCE · CLAIM_ALLOWED=false" +
                            "\nPCM_FULL_SCALE_SAMPLES=" + result.pcmFullScaleSamples +
                            " · PCM_RAIL_OBSERVATION=" + PcmRailGate.qualityState(result.pcmFullScaleSamples));
                    long rtMs = result.preferredRt60Millis();
                    String roomState = "ROOM=" + result.decayMethod() +
                            (rtMs >= 0L ? " | RT60_REL~" + rtMs + " ms" :
                                    " | RT60_REL=TOKEN_VAZIO_DYNAMIC_RANGE");
                    if (studioWorkspaceView != null) {
                        studioWorkspaceView.setCalibrationState(
                                "CAL=RELATIVE_ANALYZED | input=" + result.inputSource +
                                " | lag=" + result.bestLag + " samples");
                        studioWorkspaceView.setCalibrationAnalysis(
                                result.powerRatiosQ20(), result.validTransferBands(), roomState);
                        studioWorkspaceView.setContainerState(
                                "CFR=RECORDED+SPEC16+ROOM_RELATIVE | ABS_SPL=PENDING_PHYSICAL_REFERENCE");
                    }
                    status.setText(
                            "RELATIVE CFR ANALYZED" +
                            "\ninput=" + result.inputSource +
                            " · latency=" + result.latencyMicros() + " us" +
                            " · bands=" + result.validTransferBands() + "/16" +
                            "\n" + roomState +
                            " · EXTERNAL_STANDARD_AUDIT=NOT_AUDITED");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    lastCalibrationResult = null;
                    if (studioWorkspaceView != null) {
                        studioWorkspaceView.setCalibrationState(
                                "CAL=FAIL | ABS_SPL=TOKEN_VAZIO");
                        studioWorkspaceView.setCalibrationAnalysis(
                                null, 0, "ROOM=NOT_RUN_AFTER_CAL_FAIL");
                    }
                    if (comparisonPipelineBox != null) comparisonPipelineBox.setText(
                            "PIPELINE=FAIL_CLOSED · " + e.getClass().getSimpleName() +
                            "\nREF/CAPTURE=NOT_PROMOTED · preserve prior CFR");
                    status.setText(calibrationCancelled?"Teste interrompido; resultado não promovido.":"Falha no teste acústico · " + e.getMessage());
                });
            } finally {
                calibrationRunning = false;
                runOnUiThread(()->simpleState.setText("Microfone inativo"));
            }
        }, "rafaelia-relative-calibration").start();
    }

    /** Display the EXISTING sweep time-window energy profile.
     * This is not FFT spectral metrology and not certified sound pressure. */
    private void showComparison(RelativeCalibrationEngine.Result result) {
        if (result == null || comparisonMetricsBox == null ||
                comparisonReferenceView == null || comparisonResponseView == null) return;
        long[] ref = result.referenceBandEnergy();
        long[] mic = result.responseBandEnergy();
        long[] ratio = result.powerRatiosQ20();
        // Both bars share an identical full-scale denominator;
        // the Q20 ratios in the receipt carry the quantitative comparison.
        long commonMax = 1L;
        for (long sample : ref) if (sample > commonMax) commonMax = sample;
        for (long sample : mic) if (sample > commonMax) commonMax = sample;
        comparisonReferenceView.setBands(ref, commonMax);
        comparisonResponseView.setBands(mic, commonMax);
        long[] obs = result.observerMetrics;
        StringBuilder box = new StringBuilder(384);
        box.append("CAPTURE=OBSERVED_RELATIVE · input=").append(result.inputSource)
                .append(" · 48 kHz mono")
                .append("\nALIGN=").append(result.bestLag).append(" frames / ")
                .append(result.latencyMicros()).append(" us")
                .append(" · valid=").append(result.validTransferBands()).append("/16")
                .append("\nobserver_samples=").append(obs[3])
                .append(" · pauses=").append(obs[6])
                .append(" · glitches_candidate=").append(obs[8])
                .append(" · acoustic_shift_candidate=").append(obs[9])
                .append(" · observer_flags=").append(obs[10])
                .append("\nPCM_FULL_SCALE_SAMPLES=").append(result.pcmFullScaleSamples)
                .append(" · PCM_RAIL_OBSERVATION=").append(
                        PcmRailGate.qualityState(result.pcmFullScaleSamples))
                .append("\nRATIO Q20 (mic/ref): ");
        for (int i = 0; i < 16; ++i) {
            if (i > 0) box.append(',');
            box.append(ratio[i]);
        }
        box.append("\nBANDS=SWEEP_TIME_WINDOWS_NOT_FIXED_FREQUENCY_FFT")
                .append("\nPHYSICAL_REFERENCE=TOKEN_VAZIO · " +
                        "INDEPENDENT_REPLAY=NOT_RUN · CLAIM_ALLOWED=false");
        comparisonMetricsBox.setText(box.toString());
    }

    /** Explicit Android storage edge. Source CFR remains untouched on failure.
     * Publish only when a readback hash matches bytes copied to MediaStore. */
    private void exportComparisonCfr() {
        if (recorder != null || calibrationRunning || evidenceRunning ||
                processingGate.busy() || lastCfr == null || !lastCfr.isFile() ||
                lastCalibrationResult == null) {
            status.setText("CFR_EXPORT_BLOCKED · encerramento da captura requerido");
            return;
        }
        final File src = lastCfr;
        final RelativeCalibrationEngine.Result observed = lastCalibrationResult;
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                "Rafaelia_ReferenceCapture_" + stamp + ".cfr");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/RafaeliaAudio");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            status.setText("CFR_EXPORT=TOKEN_VAZIO_MEDIASTORE_DESTINATION");
            return;
        }
        new Thread(() -> {
            try {
                byte[] block = new byte[8192];
                LowSha256 sourceHash = new LowSha256();
                long count = 0L;
                try (java.io.InputStream in = new java.io.FileInputStream(src);
                     java.io.OutputStream out =
                             getContentResolver().openOutputStream(uri, "w")) {
                    if (out == null) throw new java.io.IOException("MediaStore output absent");
                    int n;
                    while ((n = in.read(block)) != -1) {
                        out.write(block, 0, n);
                        sourceHash.update(block, 0, n);
                        count += n;
                    }
                    out.flush();
                }
                String sha = shaHex(sourceHash.finish());
                LowSha256 verify = new LowSha256();
                long verified = 0L;
                try (java.io.InputStream in =
                             getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("MediaStore readback absent");
                    int n;
                    while ((n = in.read(block)) != -1) {
                        verify.update(block, 0, n);
                        verified += n;
                    }
                }
                if (count == 0L || verified != count ||
                        !sha.equals(shaHex(verify.finish()))) {
                    throw new java.io.IOException("CFR export readback mismatch");
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(uri, done, null, null);
                // This receipt accompanies the exported audio in Downloads.
                ContentValues receiptEntry = new ContentValues();
                receiptEntry.put(MediaStore.MediaColumns.DISPLAY_NAME,
                        "Rafaelia_ReferenceCapture_" + stamp + "_receipt.txt");
                receiptEntry.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                receiptEntry.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/RafaeliaAudio");
                receiptEntry.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri receiptUri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, receiptEntry);
                if (receiptUri == null) throw new java.io.IOException("receipt destination absent");
                try {
                    String version = getPackageManager().getPackageInfo(
                            getPackageName(), 0).versionName;
                    StringBuilder proof = new StringBuilder(840);
                    proof.append("schema=rafaelia.acoustic-ab/v1\n")
                            .append("source_app_version=").append(version).append('\n')
                            .append("cfr_sha256=").append(sha).append('\n')
                            .append("cfr_bytes=").append(count).append('\n')
                            .append("sample_rate_hz=48000\n")
                            .append("observer_boundary=JNI_TO_FREESTANDING_C\n")
                            .append("observer_sample_count=").append(
                                    observed.observerMetrics[3]).append('\n')
                            .append("observer_silence_runs=").append(
                                    observed.observerMetrics[6]).append('\n')
                            .append("observer_glitch_candidates=").append(
                                    observed.observerMetrics[8]).append('\n')
                            .append("observer_acoustic_shift_candidates=").append(
                                    observed.observerMetrics[9]).append('\n')
                            .append("lag_samples=").append(observed.bestLag).append('\n')
                            .append("valid_sweep_windows=").append(
                                    observed.validTransferBands()).append('\n')
                            .append("input_source=").append(observed.inputSource).append('\n')
                            .append("frequency_semantics=TIME_SLICED_SWEEP_NOT_FFT\n")
                            .append("recorded_pcm_privacy=USER_EXPLICIT_LOCAL_EXPORT\n")
                            .append("absolute_spl=TOKEN_VAZIO_PHYSICAL_REFERENCE\n")
                            .append("independent_device_review=NOT_RUN\n")
                            .append("claim_allowed=false\n");
                    try (java.io.OutputStream out =
                                 getContentResolver().openOutputStream(receiptUri, "w")) {
                        if (out == null) throw new java.io.IOException("receipt output absent");
                        out.write(proof.toString().getBytes(
                                java.nio.charset.StandardCharsets.UTF_8));
                    }
                    getContentResolver().update(receiptUri, done, null, null);
                } catch (Exception error) {
                    getContentResolver().delete(receiptUri, null, null);
                    throw error;
                }
                final long saved = count;
                runOnUiThread(() -> status.setText(
                        "CFR+RECEIPT SAVED · Downloads/RafaeliaAudio\n" +
                        "bytes=" + saved + " sha256=" + sha +
                        "\nDATA=LOCAL_ONLY · CLAIM_ALLOWED=false"));
            } catch (Exception error) {
                // The untrusted or incomplete new export is rolled back;
                // original captured CFR is preserved.
                runOnUiThread(() -> status.setText(
                        "CFR_EXPORT_FAIL_CLOSED · original cache preserved · " +
                                error.getClass().getSimpleName()));
            }
        }, "rafaelia-cfr-export").start();
    }

    private static String shaHex(byte[] bytes) {
        final char[] hex = "0123456789abcdef".toCharArray();
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; ++i) {
            int v = bytes[i] & 255;
            chars[i * 2] = hex[v >>> 4];
            chars[i * 2 + 1] = hex[v & 15];
        }
        return new String(chars);
    }

    private void countdown(int value) { countdownStep(value,++countdownGeneration); }
    private void countdownStep(int value,int generation) {
        if(!foreground||generation!=countdownGeneration)return;
        if(value<=0){startRecording(true);return;}
        status.setText("Narração inicia em "+value+"…");
        ui.postDelayed(()->countdownStep(value-1,generation),1000);
    }
    private void stopSoundAndCountdown(){
        countdownGeneration++;calibrationCancelled=true;guide.stop();playback.stop();stopPrompter();
        status.setText(calibrationRunning?"Interrupção solicitada; aguardando encerramento do teste.":"Som e contagem interrompidos.");
    }

    private void startRecording(boolean narration) {
        if(!foreground)return;
        if (processingGate.busy() || calibrationRunning || evidenceRunning) {
            status.setText("REC_BLOCKED — mastering, calibration or proof is active");
            return;
        }
        if (recorder != null) {
            status.setText("Recording is already active.");
            return;
        }

        try {
            // Prevent the previous master from contaminating a new microphone capture.
            playback.stop();
            // Every capture owns its PCM; second-resolution names could overwrite earlier evidence.
            File sessions=new File(getFilesDir(),"live_sessions");
            if(!sessions.isDirectory()&&!sessions.mkdirs())throw new java.io.IOException("diretório privado indisponível");
            recordedPcm = File.createTempFile("rafaelia_raw_", "_48k.pcm", sessions);
            recorder = new AudioRecorderEngine(this, recordedPcm);
            recorder.setPreferredInput(selectedRoute(inputRoute,inputDevices));
            recorder.start();
            liveWaveLab.clearSpectrum();liveMouth.update(0);
            inputRoute.setEnabled(false);outputRoute.setEnabled(false);sessionSettings.setEnabled(false);
            if(liveOptions[1]){voiceBodyProbe=VoiceBodyMotionProbe.begin(this);voiceBodyActive=true;}
            simpleState.setText("Microfone ativo · toque Parar para encerrar");

            telemetryRunning = true;
            ui.removeCallbacks(telemetryTick);
            ui.post(telemetryTick);

            if (narration) {
                if (scriptEdit.getText().toString().trim().length() > 0 &&
                        "Teleprompter".contentEquals(prompterText.getText())) {
                    loadPrompter();
                }
                prompterScroll.scrollTo(0, 0);
                startPrompter();
            }
        } catch (Exception e) {
            stopVoiceBodyObservation();
            if (recorder != null) recorder.stop();
            recorder = null;
            inputRoute.setEnabled(true);outputRoute.setEnabled(true);sessionSettings.setEnabled(true);
            telemetryRunning = false;
            simpleState.setText("Microfone inativo");
            status.setText("Não foi possível gravar · " + e.getMessage());
        }
    }

    private void stopAndMaster() {
        if(recorder==null){status.setText("Nenhuma gravação ativa.");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Criar áudio tratado?")
            .setMessage("Encerra a gravação e cria uma versão Ogg/Opus na biblioteca de mídia, acessível conforme as permissões do Android. O original permanece privado. Para apenas parar, use o botão de guardar original.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Parar e criar",(d,v)->closeCapture(true)).show();
    }
    private void stopPrivateCapture(){countdownGeneration++;closeCapture(false);}
    private void masterSavedOriginal(){
        final File raw=lastLiveRaw,receipt=lastLiveReceipt;
        if(!foreground||recorder!=null||calibrationRunning||evidenceRunning||processingGate.busy()||raw==null||receipt==null){status.setText("Nenhum original completo disponível ou outra operação ativa.");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Tratar original guardado?").setMessage("O arquivo original permanece privado. A versão tratada será criada na biblioteca de mídia.").setNegativeButton("Cancelar",null).setPositiveButton("Tratar",(dialog,which)->{
            if(!foreground||recorder!=null||calibrationRunning||evidenceRunning||processingGate.busy())return;
            new Thread(()->{try{LiveWaveEvidence.verifyFiles(raw,receipt);runOnUiThread(()->{if(foreground&&raw.equals(lastLiveRaw))runPipelineFromPcm(raw,48000,1,"saved microphone PCM");});}
                catch(Exception failure){runOnUiThread(()->status.setText("Original não verificado; tratamento não iniciado."));}},"rafaelia-private-master-verify").start();
        }).show();
    }
    private void closeCapture(boolean master) {
        if (recorder == null) {
            status.setText("No active recording.");
            return;
        }

        stopVoiceBodyObservation();
        int sampleRate = recorder.getSampleRate();
        int channels = recorder.getChannels();

        telemetryRunning = false;
        ui.removeCallbacks(telemetryTick);
        stopPrompter();
        boolean captureComplete = recorder.stop();
        AudioRecorderEngine.CaptureStats capture=recorder.getStats();
        if(captureComplete&&recorder.evidenceComplete()){
            lastLiveRaw=recordedPcm;lastLiveReceipt=recorder.evidenceFile();
            getPreferences(MODE_PRIVATE).edit().putString("last_complete_live_pcm",recordedPcm.getName()).apply();
        }
        String instrumentationState=recorder.instrumentationState();
        recorder = null;
        simpleState.setText("Microfone inativo");
        inputRoute.setEnabled(true);outputRoute.setEnabled(true);sessionSettings.setEnabled(true);
        if (!captureComplete) {
            status.setText("CAPTURE_INVALID — read/write failure or worker not drained. " +
                    "Raw PCM preserved for diagnostics; mastering blocked.");
            return;
        }

        if(!master){status.setText("Gravação encerrada. Original preservado em área privada. "+instrumentationState);return;}
        status.setText(
                "CAPTURE CLOSED · " + capture.source +
                "\npeak=" + capture.peak +
                " · rms=" + capture.rms +
                " · amostras nos limites PCM16=" + capture.clipped +
                "\nWaveLab=" + instrumentationState + "\nMasterização…");

        runPipelineFromPcm(recordedPcm, sampleRate, channels, "microphone");
    }

    private int selectedPreset() {
        int position = profileSpinner.getSelectedItemPosition();
        if (position == 0) return NativeDsp.PRESET_WHATSAPP_VOICE;
        if (position == 3) return NativeDsp.PRESET_MUSIC_CLEAN;
        return NativeDsp.PRESET_NATURAL_VOICE;
    }

    private long selectedTargetEnergy() {
        int position = profileSpinner.getSelectedItemPosition();
        if (position == 0) return NativeDsp.TARGET_MOBILE_Q36;
        if (position == 2) return NativeDsp.TARGET_EBU_R128_Q36;
        return NativeDsp.TARGET_NARRATION_Q36;
    }

    private String selectedTargetLabel() {
        int position = profileSpinner.getSelectedItemPosition();
        if (position == 0) return "MOBILE_VOICE_TARGET";
        if (position == 1) return "NARRATION_TARGET";
        if (position == 2) return "BROADCAST_TARGET_NOT_AUDITED";
        return "MUSIC_CLEAN_TARGET";
    }

    private void runPipelineFromPcm(
            File input, int sampleRate, int channels, String origin) {
        // Single-flight bounds the platform JNI global DSP and meter state.
        // Reject parallel master/calibration/proof; never overwrite the previous good master.
        if (recorder != null || calibrationRunning || evidenceRunning ||
                !processingGate.tryEnter()) {
            if ("imported audio".equals(origin) && input != null) input.delete();
            status.setText("MASTER_BLOCKED — another audio/proof session is active");
            return;
        }
        final int preset = selectedPreset();
        final long target = selectedTargetEnergy();
        final String targetLabel = selectedTargetLabel();
        status.setText("PROCESSING " + origin + " · " + targetLabel + "…");

        try {
            new Thread(() -> {
                File mastered = null;
                File zrf = null;
                Uri outputUri = null;
                boolean committed = false;

                try {
                    mastered = File.createTempFile("rafaelia_mastered_", "_48k.pcm", getCacheDir());
                    zrf = File.createTempFile("rafaelia_session_", ".zrf", getCacheDir());
                try {
                    lastZrf = SessionContainerWriter.wrapRawPcmAsZrf(
                            input, zrf, sampleRate, channels);
                    runOnUiThread(() -> {
                        if (studioWorkspaceView != null) {
                            studioWorkspaceView.setContainerState(
                                    "ZRF=RECORDED | CFR=FORMAT_READY_CAPTURE_PENDING");
                        }
                    });
                } catch (Exception containerError) {
                    if (zrf != null) zrf.delete();
                    lastZrf = null;
                    runOnUiThread(() -> {
                        if (studioWorkspaceView != null) {
                            studioWorkspaceView.setContainerState(
                                    "ZRF=FAIL | CFR=FORMAT_READY_CAPTURE_PENDING");
                        }
                    });
                }

                AudioPipeline.MasterResult result =
                        AudioPipeline.masterAndNormalize(
                                input, mastered, sampleRate, channels,
                                preset, target);

                outputUri = createPendingOutput();
                if (outputUri == null) {
                    throw new IllegalStateException("MediaStore insert returned null");
                }

                try (ParcelFileDescriptor pfd =
                             getContentResolver().openFileDescriptor(outputUri, "w")) {
                    if (pfd == null) {
                        throw new IllegalStateException("Output file descriptor unavailable");
                    }
                    AudioPipeline.encodeOpusOgg(
                            result.pcmFile,
                            pfd.getFileDescriptor(),
                            sampleRate,
                            channels);
                }

                publishOutput(outputUri);
                final Uri publishedUri = outputUri;
                final File completeMaster = result.pcmFile;
                committed = true;
                runOnUiThread(() -> {
                    lastOutput = publishedUri;
                    lastMasteredPcm = completeMaster;
                    lastMasteredRate = sampleRate;
                    lastMasteredChannels = channels;
                });

                int gainPct = (int) ((result.gainQ30 * 100L) >> 30);
                long fullScaleQ16 = 32768L << 16;
                long tpPermille = result.truePeakAfterQ16 <= 0 ? 0 :
                        result.truePeakAfterQ16 * 1000L / fullScaleQ16;

                final Uri finalOutputUri = outputUri;
                runOnUiThread(() -> {
                    if (studioWorkspaceView != null) {
                        studioWorkspaceView.setSpectrum(result.spectrum);
                        studioWorkspaceView.setMasterState(
                                "MASTER=" + targetLabel +
                                " | blocks=" + result.gatedBlocks +
                                " | gain=" + gainPct + "%");
                    }
                    status.setText(
                            "MASTER GENERATED · " + targetLabel +
                            "\ngain=" + gainPct + "% · gated_blocks=" + result.gatedBlocks +
                            " · PCM_true_peak_estimator=" + tpPermille + "‰ FS" +
                            "\nOPUS_TRUE_PEAK=NOT_MEASURED" +
                            "\nOgg/Opus=" + finalOutputUri +
                            "\nEXTERNAL_STANDARD_AUDIT=NOT_AUDITED");
                });
                } catch (Exception e) {
                    if (outputUri != null) {
                        getContentResolver().delete(outputUri, null, null);
                    }
                    runOnUiThread(() ->
                            status.setText("Pipeline failed · " + e.getMessage()));
                } finally {
                    if (!committed && mastered != null) mastered.delete();
                    if ("imported audio".equals(origin) && input != null) input.delete();
                    processingGate.leave();
                }
            }, "rafaelia-mastering").start();
        } catch (RuntimeException e) {
            processingGate.leave();
            status.setText("MASTER_START_FAILED — " + e.getClass().getSimpleName());
        }
    }

    private void playMaster() {
        if (recorder != null || calibrationRunning || evidenceRunning || processingGate.busy()) {
            status.setText("PLAYBACK_BLOCKED — capture, calibration, proof or master active");
            return;
        }
        if (lastMasteredPcm == null || !lastMasteredPcm.exists()) {
            status.setText("No master PCM is available for playback yet.");
            return;
        }
        try {
            playback.setPreferredOutput(selectedRoute(outputRoute,outputDevices));
            playback.play(
                    lastMasteredPcm, lastMasteredRate, lastMasteredChannels);
            status.setText("REPRODUZINDO · master PCM");
            ui.postDelayed(()->{if(playback.isPlaying())status.setText("REPRODUZINDO · saída efetiva: "+playback.activeRoute());},300);
        } catch (Exception e) {
            status.setText("Playback failed · " + e.getMessage());
        }
    }

    private Uri createPendingOutput() {
        String stamp = new SimpleDateFormat(
                "yyyyMMdd_HHmmss", Locale.US).format(new Date());

        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DISPLAY_NAME,
                "Rafaelia_Master_" + stamp + ".opus");
        values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/ogg");
        values.put(MediaStore.Audio.Media.RELATIVE_PATH,
                Environment.DIRECTORY_MUSIC + "/RafaeliaAudio");
        values.put(MediaStore.Audio.Media.IS_PENDING, 1);

        return getContentResolver().insert(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
    }

    private void publishOutput(Uri uri) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.IS_PENDING, 0);
        getContentResolver().update(uri, values, null, null);
    }

    private void exportMasterRaw() {
        exportMasterInterop(AudioInteropWriter.Format.RAW_PCM);
    }

    private void exportMasterWav() {
        exportMasterInterop(AudioInteropWriter.Format.WAV_PCM16);
    }

    private void exportMasterAiff() {
        exportMasterInterop(AudioInteropWriter.Format.AIFF_PCM16);
    }

    private void exportMasterAu() {
        exportMasterInterop(AudioInteropWriter.Format.AU_PCM16);
    }

    private void exportMasterCaf() {
        exportMasterInterop(AudioInteropWriter.Format.CAF_PCM16);
    }

    private void exportMasterInterop(AudioInteropWriter.Format format) {
        if (lastMasteredPcm == null || !lastMasteredPcm.isFile()) {
            status.setText("No master PCM is available to export yet.");
            return;
        }

        boolean raw = format == AudioInteropWriter.Format.RAW_PCM;
        String stamp = new SimpleDateFormat(
                "yyyyMMdd_HHmmss", Locale.US).format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                "Rafaelia_Master_" + stamp + format.extension);
        values.put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                raw ? Environment.DIRECTORY_DOWNLOADS + "/RafaeliaAudio/Raw" :
                        Environment.DIRECTORY_MUSIC + "/RafaeliaAudio");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri collection = raw ?
                MediaStore.Downloads.EXTERNAL_CONTENT_URI :
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        Uri uri = getContentResolver().insert(collection, values);
        if (uri == null) {
            status.setText("Export destination could not be created.");
            return;
        }

        new Thread(() -> {
            try (java.io.OutputStream out =
                         getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) throw new IllegalStateException("Output stream unavailable");
                long bytes = AudioInteropWriter.write(
                        format,
                        lastMasteredPcm,
                        out,
                        lastMasteredRate,
                        lastMasteredChannels);

                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(uri, done, null, null);
                runOnUiThread(() -> status.setText(
                        format.label + " exported · " + bytes + " bytes"));
            } catch (Exception e) {
                getContentResolver().delete(uri, null, null);
                runOnUiThread(() ->
                        status.setText(format.label + " export failed · " + e.getMessage()));
            }
        }, "rafaelia-" + format.name().toLowerCase(Locale.US) + "-export").start();
    }

    private void confirmExternalShare(String title,String message,Intent send){
        new android.app.AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("Cancelar",null)
            .setPositiveButton("Escolher aplicativo",(d,v)->startActivity(Intent.createChooser(send,title))).show();
    }
    private void shareLast() {
        if (lastOutput == null) {
            status.setText("No processed output is available to share yet.");
            return;
        }

        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("audio/ogg");
        send.putExtra(Intent.EXTRA_STREAM, lastOutput);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        confirmExternalShare("Compartilhar áudio tratado?", "Outro aplicativo poderá receber uma cópia. Revise vozes e dados pessoais antes de enviar.",send);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_PICK && resultCode == RESULT_OK &&
                data != null && data.getData() != null) {
            Uri uri = data.getData();
            status.setText("DECODING selected audio…");

            new Thread(() -> {
                try {
                    File pcm = File.createTempFile("rafaelia_imported_", ".pcm", getCacheDir());
                    AudioPipeline.DecodedAudio decoded =
                            AudioPipeline.decodeToPcm(this, uri, pcm);
                    runOnUiThread(() -> runPipelineFromPcm(
                            decoded.pcmFile,
                            decoded.sampleRate,
                            decoded.channels,
                            "imported audio"));
                } catch (Exception e) {
                    runOnUiThread(() ->
                            status.setText("Decode failed · " + e.getMessage()));
                }
            }, "rafaelia-decode").start();
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO &&
                grantResults.length > 0 &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            pendingCalibration=false;pendingNarration=false;
            status.setText("Microfone autorizado. Escolha novamente Gravar ou Teste acústico para iniciar.");
        } else if (requestCode == REQ_AUDIO) {
            pendingCalibration = false;
            pendingNarration = false;
            status.setText("Microphone permission denied.");
        }
    }

    private void stopVoiceBodyObservation() {
        voiceBodyActive = false;
        if (voiceBodyProbe != null) {
            voiceBodyProbe.stop();
            voiceBodyProbe = null;
        }
        if (voiceBodyToggle != null) {
            voiceBodyToggle.setText("▶ Observar voz + movimento (durante REC)");
        }
        if (voiceBodyField != null) voiceBodyField.finish();
    }

    @Override protected void onResume(){super.onResume();foreground=true;}
    @Override protected void onPause() {
        foreground=false;countdownGeneration++;calibrationCancelled=true;
        guide.stop();playback.stop();stopPrompter();
        stopVoiceBodyObservation(); // No sensor observation in background.
        if(recorder!=null)closeCapture(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopVoiceBodyObservation();
        guide.stop();
        telemetryRunning = false;
        stopPrompter();
        ui.removeCallbacks(telemetryTick);
        playback.stop();
        if (recorder != null) {
            recorder.stop();
            recorder = null;
        }
        super.onDestroy();
    }
}
