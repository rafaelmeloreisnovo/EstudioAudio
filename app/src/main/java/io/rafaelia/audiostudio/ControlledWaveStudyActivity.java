/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Foreground-only, explicit bounded block experiment. Existing recorder and survey are producers. */
public final class ControlledWaveStudyActivity extends Activity {
    private static final int PERMISSIONS=881, EXPORT=882;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Set<String> selection=new LinkedHashSet<>();
    private final Set<String> invalidContext=new LinkedHashSet<>();
    private final Map<String,String> temporalUnits=new LinkedHashMap<>();
    private StudyTemporal temporal;
    private Map<String,StudyTemporal.Recovery> priorRecovery;
    private String priorInput,priorOutput;
    private long priorEnd=-1;
    private boolean priorComparable;
    private final StringBuilder lagLedger=new StringBuilder(),recoveryLedger=new StringBuilder(),residualLedger=new StringBuilder(),temporalCoverage=new StringBuilder();
    private final List<ControlledWaveStudy.Effect> recoveryEffects=new ArrayList<>();
    private final List<ControlledWaveStudy.Effect> effects=new ArrayList<>();
    private final long[] phaseStarts=new long[3],phaseEnds=new long[3];
    private final StringBuilder trialLedger=new StringBuilder("trial,block,group,phase,start_ns,planned_end_ns,observed_close_ns,pcm_samples,state\n");
    private InstrumentSurveyCollector collector;
    private InstrumentSurveyModel phaseModel;
    private ControlledWaveStudy.Trial[] plan;
    private Map<String,ControlledWaveStudy.Metric> pre,during;
    private AudioRecorderEngine recorder;
    private AudioTrack track;
    private File folder,raw,report,exportSource;
    private TextView status,results;
    private WaveLabPlotView plot;
    private final boolean[] studySelection={true,true,false}; // sensors, power, passive radios/GNSS
    private Button studyConfigure;
    private Button start,stop,export,history;
    private boolean reportIo;
    private int exportIndex=-1;
    private File exportFolder;
    private boolean running,trialEligible;
    private int index,phase;
    private long phaseStart,deadline,lastFrame=-1,nextSnapshot,seed,playCommandNs;
    private int playedFrames;
    private boolean radioPermissionAsked;
    private String inputRoute,outputRoute;
    private int stimulusFrames;
    private int completed;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);int pad=(int)(12*getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,pad);scroll.addView(box);setContentView(scroll);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView heading=label(box,"WaveLab Ω · Experimento controlado",22);heading.setAccessibilityHeading(true);
        TextView safety=label(box,"Dois blocos aleatorizados: ambiente sem reprodução, reprodução silenciosa (sham), 250, 1000 e 4000 Hz. Pré / durante / pós: 4 s cada. Volume baixo; retire fones, não aproxime o aparelho do ouvido. Interrompa se desconfortável. Sem SPL calibrado.",14);
        plot=new WaveLabPlotView(this);plot.setSpectralOnly();box.addView(plot,new LinearLayout.LayoutParams(-1,pad*17));
        studyConfigure=button(box,"Configurar estudo");
        studyConfigure.setOnClickListener(v->{
            if(running||reportIo)return;
            final boolean[] chosen=studySelection.clone();
            new android.app.AlertDialog.Builder(this).setTitle("O que cruzar com o áudio?")
                .setMultiChoiceItems(new String[]{"Sensores disponíveis","Energia e temperatura do aparelho","Rádio/GNSS passivos (opcional)"},chosen,
                    (dialog,which,checked)->chosen[which]=checked)
                .setNegativeButton("Cancelar",null).setPositiveButton("Aplicar",(dialog,which)->{
                    System.arraycopy(chosen,0,studySelection,0,chosen.length);
                }).show();
        });
        safety.setVisibility(android.view.View.GONE);
        Button help=button(box,"Manual do estudo");help.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle("Protocolo e segurança").setMessage(safety.getText()).setPositiveButton("Fechar",null).show());
        collector=new InstrumentSurveyCollector(this,(id,epoch,elapsed,source,value,accuracy,sector,stateCode)->{
            if(!running)return;
            if(stateCode.contains("CONTEXT_CHANGED")||stateCode.contains("HANDOVER"))invalidContext.add(id);
            if(phaseModel==null)return;
            String effective="OBSERVED".equals(stateCode)&&(source<phaseStart||source>=deadline||elapsed>=deadline)?"SOURCE_OUTSIDE_PHASE":stateCode;
            boolean accepted=phaseModel.observeForStudy(id,epoch,elapsed,source,value,accuracy,sector,effective);
            if(accepted&&temporal!=null&&temporalUnits.containsKey(id))temporal.observe(id+"@sector"+sector,temporalUnits.get(id),phase,source-phaseStart,value);
        });
        start=button(box,"Iniciar estudo · 10 tomadas");
        start.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle("Iniciar estudo com microfone e som?").setMessage("Serão 10 tomadas com sons de teste e controles silenciosos. Use volume baixo, sem fones, longe do ouvido. Menores devem ter supervisão de responsável. O original fica privado. Você pode interromper a qualquer momento.").setNegativeButton("Cancelar",null).setPositiveButton("Iniciar",(d,k)->requestStart()).show());
        stop=button(box,"Interromper e preservar");stop.setEnabled(false);stop.setOnClickListener(v->finishStudy("USER_STOP"));
        export=button(box,"Exportar relatório comparativo");export.setEnabled(false);
        export.setOnClickListener(v->{if(report!=null&&!running&&!reportIo)chooseReport(folder);});
        history=button(box,"Histórico · últimos 20 estudos com manifesto");
        history.setOnClickListener(v->showHistory());
        status=label(box,"Pronto · nenhum microfone ou rádio iniciado.",14);
        results=label(box,"Resultados: aguardando execução.",13);
        box.removeView(start);box.removeView(stop);
        LinearLayout transport=new LinearLayout(this);transport.setOrientation(LinearLayout.HORIZONTAL);
        transport.addView(start,new LinearLayout.LayoutParams(0,-2,1));transport.addView(stop,new LinearLayout.LayoutParams(0,-2,1));
        box.addView(transport,1);
    }
    private void chooseReport(File selectedFolder){
        if(running||reportIo)return;
        new android.app.AlertDialog.Builder(this).setTitle("Resultado experimental · "+selectedFolder.getName())
            .setItems(StudyReportArchive.LABELS,(dialog,which)->{
                if(running||reportIo)return;
                exportFolder=selectedFolder;exportIndex=which;exportSource=new File(selectedFolder,StudyReportArchive.REPORTS[which]);
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("text/csv");
                i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,selectedFolder.getName()+"_"+exportSource.getName());
                startActivityForResult(i,EXPORT);
            }).show();
    }
    private void showHistory(){
        if(running||reportIo)return;
        File[] entries=StudyReportArchive.recent(getFilesDir());
        if(entries.length==0){status.setText("Nenhum estudo com manifesto disponível. Arquivos anteriores preservados.");return;}
        String[] labels=new String[entries.length];for(int i=0;i<entries.length;i++)labels[i]=entries[i].getName();
        new android.app.AlertDialog.Builder(this).setTitle("Histórico local · verificação antes da exportação")
            .setItems(labels,(dialog,which)->chooseReport(entries[which])).show();
    }
    private void reportBusy(boolean busy){
        reportIo=busy;studyConfigure.setEnabled(!busy&&!running);start.setEnabled(!busy&&!running);history.setEnabled(!busy&&!running);export.setEnabled(!busy&&!running&&report!=null);
    }
    private TextView label(LinearLayout box,String value,int size){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);box.addView(v);return v;}
    private Button button(LinearLayout box,String text){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(16f);b.setMinHeight((int)(48*getResources().getDisplayMetrics().density+.5f));box.addView(b);return b;}
    private boolean has(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private void requestStart(){
        if(running||reportIo)return;
        List<String> permissions=new ArrayList<>();
        if(!has(Manifest.permission.RECORD_AUDIO))permissions.add(Manifest.permission.RECORD_AUDIO);
        if(studySelection[2]&&!radioPermissionAsked){
            radioPermissionAsked=true;
            if(!has(Manifest.permission.ACCESS_FINE_LOCATION)){permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);}
            if(Build.VERSION.SDK_INT>=31&&!has(Manifest.permission.BLUETOOTH_CONNECT))permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if(permissions.isEmpty())begin();else requestPermissions(permissions.toArray(new String[0]),PERMISSIONS);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){
        super.onRequestPermissionsResult(req,p,g);
        if(req==PERMISSIONS){if(has(Manifest.permission.RECORD_AUDIO))status.setText("Permissões conferidas. Toque novamente Iniciar estudo para começar.");else status.setText("Microfone não autorizado. Nenhuma coleta iniciada.");}
    }
    private void save(String name,String value)throws IOException{
        File file=new File(folder,name);if(!file.createNewFile())throw new IOException("file exists "+name);
        Files.write(file.toPath(),value.getBytes(StandardCharsets.UTF_8));
    }
    private void begin(){
        if(running||reportIo||!has(Manifest.permission.RECORD_AUDIO)){status.setText("Microfone não autorizado.");return;}
        if(!StudioHearingGuard.speakerOnlyCandidate(this)){status.setText("Teste bloqueado: desconecte fones e saídas externas.");return;}
        try{
            folder=null;report=null;invalidContext.clear();temporalUnits.clear();priorRecovery=null;priorEnd=-1;priorComparable=false;
            lagLedger.setLength(0);recoveryLedger.setLength(0);residualLedger.setLength(0);temporalCoverage.setLength(0);recoveryEffects.clear();
            folder=Files.createTempDirectory(getFilesDir().toPath(),"controlled-wave-").toFile();
            effects.clear();selection.clear();trialLedger.setLength(0);trialLedger.append("trial,block,group,phase,start_ns,planned_end_ns,observed_close_ns,pcm_samples,state\n");
            completed=0;index=0;report=null;export.setEnabled(false);
            boolean radios=studySelection[2];
            for(InstrumentSurveyModel.Item item:collector.inventory()){
                String k=item.id;
                if((studySelection[0]&&k.startsWith("sensor."))||
                    (studySelection[1]&&k.startsWith("power."))||k.startsWith("capability.")||
                    (radios&&(k.equals("wifi.rssi")||k.equals("wifi.frequency")||k.equals("wifi.count")||k.equals("cell.dbm")||k.equals("bluetooth.enabled")||k.startsWith("gnss.")))){
                    selection.add(k);if(StudyTemporal.eligible(k,item.unit))temporalUnits.put(k,item.unit);
                }
            }
            seed=SystemClock.elapsedRealtimeNanos();plan=ControlledWaveStudy.plan(seed);
            StringBuilder p=new StringBuilder("schema=controlled-wave/v3\nsource="+BuildConfig.SOURCE_SHA+"\nseed="+seed+"\nphase_ms=4000\nreplay=ALL_FULL_WINDOWS_GUARD_150MS_MIN_32\ntemporal=250MS_COMMON_SUPPORT_LAG_500MS_OBSERVATION_ONLY\npeak_pcm=512\nmodel="+Build.MODEL+"\nradio="+radios+"\nselection="+selection+"\n");
            for(int i=0;i<plan.length;i++)p.append(i).append(',').append(plan[i].block).append(',').append(plan[i].group).append('\n');
            save("plan.txt",p.toString());
            running=true;start.setEnabled(false);history.setEnabled(false);studyConfigure.setEnabled(false);stop.setEnabled(true);
            startTrial();
            if(running){collector.start(selection,50000);save("sensor_metadata.csv",collector.selectedSensorMetadata());handler.post(tick);}
        }catch(Exception e){finishStudy("START_FAILED_"+e.getClass().getSimpleName());}
    }
    private void startTrial()throws IOException{
        raw=File.createTempFile("trial-"+index+"-", ".pcm",folder);
        recorder=new AudioRecorderEngine(this,raw);recorder.start();
        temporal=new StudyTemporal();inputRoute=null;outputRoute=null;playCommandNs=-1;playedFrames=-1;trialEligible=true;phase=0;pre=null;during=null;plot.clearSpectrum();
        startPhase();
    }
    private void startPhase(){
        phaseModel=new InstrumentSurveyModel(new InstrumentSurveyModel.Config(10000,8192,2,2,4000,100));
        for(InstrumentSurveyModel.Item item:collector.inventory())if(selection.contains(item.id))phaseModel.register(item);
        phaseStart=SystemClock.elapsedRealtimeNanos();deadline=phaseStart+ControlledWaveStudy.PHASE_MS*1000000L;
        phaseStarts[phase]=phaseStart;phaseEnds[phase]=deadline;nextSnapshot=0;lastFrame=-1;
    }
    private final Runnable tick=new Runnable(){@Override public void run(){
        if(!running)return;
        try{
            if(!StudioHearingGuard.speakerOnlyCandidate(ControlledWaveStudyActivity.this)){finishStudy("OUTPUT_ROUTE_SAFETY_STOP");return;}
            long now=SystemClock.elapsedRealtimeNanos();
            if(now>=deadline){
                closePhase(now);
                if(!running||recorder==null)return;
                now=SystemClock.elapsedRealtimeNanos();
            }
            if(now>=nextSnapshot){collector.snapshot();nextSnapshot=now+1000000000L;}
            String in=recorder.activeRoute();
            if(!in.startsWith("TOKEN_VAZIO")){
                if(inputRoute==null)inputRoute=in;else if(!inputRoute.equals(in))trialEligible=false;
            }
            if(track!=null){String current=AudioRouteInventory.label(track.getRoutedDevice());
                if(!current.startsWith("TOKEN_VAZIO")){if(outputRoute==null)outputRoute=current;else if(!outputRoute.equals(current))trialEligible=false;}}
            LiveWaveEvidence.Frame f=recorder.waveFrame();
            if(f!=null&&f.endSample>lastFrame&&f.observedNs>=phaseStart+150000000L&&f.observedNs<deadline){
                lastFrame=f.endSample;plot.setSpectrum(f.bands); // Display only; replay supplies statistics.
            }
            status.setText("Tomada "+(index+1)+"/"+plan.length+" · bloco "+(plan[index].block+1)+"\n"+plan[index].group+" · "+ControlledWaveStudy.Phase.values()[phase]+" · "+Math.max(0,(deadline-now)/1000000000L)+" s\nEntrada: "+in+"\nInstrumentos selecionados: "+selection.size()+"\nComparação relativa; sem controle de rádio.");
            handler.postDelayed(this,200);
        }catch(Exception e){finishStudy("EXPERIMENT_FAILED_"+e.getClass().getSimpleName());}
    }};
    private void playStimulus()throws IOException{
        ControlledWaveStudy.Group group=plan[index].group;if(group==ControlledWaveStudy.Group.QUIET)return;
        short[] pcm=ControlledWaveStudy.stimulus(group);stimulusFrames=pcm.length;
        byte[] bytes=new byte[pcm.length*2];for(int i=0;i<pcm.length;i++){bytes[2*i]=(byte)pcm[i];bytes[2*i+1]=(byte)(pcm[i]>>>8);}
        File ref=new File(folder,"trial-"+index+"-stimulus.pcm");if(!ref.createNewFile())throw new IOException("stimulus exists");Files.write(ref.toPath(),bytes);
        track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(ControlledWaveStudy.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(bytes.length).setTransferMode(AudioTrack.MODE_STATIC).build();
        if(track.getState()!=AudioTrack.STATE_NO_STATIC_DATA&&track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("track init");
        if(track.write(pcm,0,pcm.length)!=pcm.length||track.getState()!=AudioTrack.STATE_INITIALIZED)throw new IOException("track write");
        track.setVolume(.10f);playCommandNs=SystemClock.elapsedRealtimeNanos();track.play();
        if(playCommandNs-phaseStart>500000000L)trialEligible=false;
    }
    private void releaseTrack(){AudioTrack t=track;track=null;if(t!=null){try{t.stop();}catch(RuntimeException ignored){}try{t.release();}catch(RuntimeException ignored){}}}
    private void closePhase(long now)throws IOException{
        ControlledWaveStudy.Phase label=ControlledWaveStudy.Phase.values()[phase];
        if(now-deadline>500000000L)trialEligible=false;
        Map<String,ControlledWaveStudy.Metric> values=new LinkedHashMap<>();
        for(InstrumentSurveyModel.StudyMetric v:phaseModel.studyMetrics())values.put(v.key,new ControlledWaveStudy.Metric(v.key,v.unit,v.label,v.n,v.mean));
        String stem="trial-"+index+"-"+label;
        save(stem+"-summary.csv",phaseModel.exportSummaryCsv(true));
        save(stem+"-sensor-raw.csv",phaseModel.exportCsv(false));
        StringBuilder a=new StringBuilder("metric,unit,n,mean\n");for(ControlledWaveStudy.Metric v:values.values())a.append(v.key).append(',').append(v.unit).append(',').append(v.n).append(',').append(v.mean).append('\n');
        save(stem+"-sensor-metrics.csv",a.toString());
        trialLedger.append(index).append(',').append(plan[index].block).append(',').append(plan[index].group).append(',').append(label).append(',').append(phaseStart).append(',').append(deadline).append(',').append(now).append(',').append(recorder.getStats().samples).append(',').append(trialEligible?"OBSERVED":"REVIEW").append('\n');
        if(phase==0){pre=values;phase=1;startPhase();playStimulus();return;}
        if(phase==1){
            if(track!=null){playedFrames=track.getPlaybackHeadPosition();if(playedFrames<stimulusFrames||outputRoute==null)trialEligible=false;releaseTrack();}
            during=values;phase=2;startPhase();return;
        }
        boolean captureOk=recorder.stop()&&recorder.evidenceComplete();
        final File receipt=recorder.evidenceFile(),trialRaw=raw,studyFolder=folder;
        final int trialIndex=index;
        final long[] starts=phaseStarts.clone(),ends=phaseEnds.clone();
        recorder=null;phaseModel=null;
        status.setText("Conferindo todas as janelas PCM da tomada "+(index+1)+"…");
        new Thread(()->{
            StudyAudioReplay.Result result=null;String state="NOT_RUN";
            if(captureOk)try{
                result=StudyAudioReplay.read(trialRaw,receipt,starts,ends);
                state=result.adequate()?"ALL_ROWS_REPLAYED_COVERAGE_MET":"ALL_ROWS_REPLAYED_REVIEW";
            }catch(IOException|RuntimeException failure){state="REPLAY_REJECTED_"+failure.getClass().getSimpleName();}
            final StudyAudioReplay.Result verified=result;final String replayStatus=state;
            handler.post(()->{
                if(!running||folder!=studyFolder||index!=trialIndex)return;
                try{completeTrial(captureOk,verified,replayStatus,values);}catch(IOException|RuntimeException e){finishStudy("TRIAL_FINALIZE_FAILED");}
            });
        },"rafaelia-study-replay").start();
    }
    private void completeTrial(boolean captureOk,StudyAudioReplay.Result replay,String replayState,
            Map<String,ControlledWaveStudy.Metric> values)throws IOException{
        boolean ok=captureOk&&replay!=null;
        if(ok){
            save("trial-"+index+"-coverage.csv",replay.coverageCsv());
            if(!replay.adequate()||!java.util.Objects.equals(inputRoute,replay.route))trialEligible=false;
            for(int i=0;i<3;i++){
                Map<String,ControlledWaveStudy.Metric> audioValues=replay.phases[i].metrics();
                StringBuilder metrics=new StringBuilder("metric,unit,windows,mean\n");
                for(ControlledWaveStudy.Metric v:audioValues.values())metrics.append(v.key).append(',').append(v.unit).append(',').append(v.n).append(',').append(v.mean).append('\n');
                save("trial-"+index+"-"+ControlledWaveStudy.Phase.values()[i]+"-audio-replay.csv",metrics.toString());
                (i==0?pre:i==1?during:values).putAll(audioValues);
            }
        }
        boolean comparable=ok&&inputRoute!=null&&trialEligible;
        temporalCoverage.append(temporal.coverageRows(index,plan[index],temporalUnits));
        if(comparable){
            effects.addAll(ControlledWaveStudy.effects(plan[index],pre,during,values,inputRoute,outputRoute));completed++;
            save("trial-"+index+"-temporal-bins.csv",temporal.binsCsv(index,plan[index],replay.temporalAudio));
            lagLedger.append(temporal.lagRows(index,plan[index],replay.temporalAudio));
            Map<String,StudyTemporal.Recovery> current=temporal.recovery(replay.temporalAudio);
            recoveryLedger.append(StudyTemporal.recoveryRows(index,plan[index],current));
            recoveryEffects.addAll(StudyTemporal.recoveryEffects(plan[index],current,inputRoute,outputRoute));
            if(index>0&&priorRecovery!=null)residualLedger.append(StudyTemporal.residualRows(index,plan[index-1],plan[index],
                priorRecovery,current,priorComparable&&java.util.Objects.equals(priorInput,inputRoute)&&
                (priorOutput==null||outputRoute==null||java.util.Objects.equals(priorOutput,outputRoute)),phaseStarts[0]-priorEnd));
            priorRecovery=current;priorInput=inputRoute;priorOutput=outputRoute;priorEnd=phaseEnds[2];
        }else{priorRecovery=null;priorEnd=-1;}
        priorComparable=comparable;
        save("trial-"+index+"-state.txt","capture_complete="+captureOk+"\npcm_readback="+(ok?"SHA256_LENGTH_AND_WINDOWS_MATCH":"UNVERIFIED")+"\nreplay="+replayState+"\ncomparability="+(ok&&inputRoute!=null&&trialEligible?"DESCRIPTIVE":"REJECTED")+"\ninput="+inputRoute+"\noutput="+outputRoute+"\nplay_command_ns="+playCommandNs+"\nplayed_frames="+playedFrames+"\nraw="+raw.getName()+"\nclaim_allowed=false\n");
        index++;if(index==plan.length){finishStudy("COMPLETE");return;}phaseModel=null;
        status.setText("Intervalo de 2 s · preservação das tomadas; sem reprodução.");
        handler.postDelayed(()->{if(running)try{startTrial();handler.post(tick);}catch(Exception e){finishStudy("NEXT_TRIAL_FAILED");}},2000);
    }
    private void finishStudy(String reason){
        running=false;handler.removeCallbacksAndMessages(null);phaseModel=null;releaseTrack();if(collector!=null)collector.stop();
        if(recorder!=null){recorder.stop();recorder=null;}
        if(folder!=null&&report==null)try{
            save("phase-ledger.csv",trialLedger.toString());save("study-state.txt","reason="+reason+"\ncomparable_trials="+completed+"\nclaim_allowed=false\n");
            effects.removeIf(e->{int at=e.key.indexOf("@sector");return at>=0&&invalidContext.contains(e.key.substring(0,at));});
            save("invalid-context.txt",invalidContext.toString()+"\n");
            save("contrasts.csv",ControlledWaveStudy.csv(effects));
            save("repeatability.csv",ControlledWaveStudy.repeatabilityCsv(effects));
            save("temporal-lags.csv","trial,block,group,metric,unit,phase,lag_ms,pairs,r,state\n"+lagLedger);
            save("recovery.csv","trial,block,group,metric,unit,pre_bins,early_bins,late_bins,early_minus_pre,late_minus_pre,late_minus_early,state\n"+recoveryLedger);
            save("residual.csv","prior_trial,trial,prior_group,group,metric,unit,planned_post_end_to_next_pre_ns,pre_minus_prior_pre,state\n"+residualLedger);
            save("recovery-contrasts.csv",ControlledWaveStudy.csv(recoveryEffects));
            save("recovery-repeatability.csv",ControlledWaveStudy.repeatabilityCsv(recoveryEffects));
            save("temporal-coverage.csv","trial,block,group,metric,unit,phase,admitted_samples,occupied_sector_bins,state\n"+temporalCoverage);
            StudyReportArchive.seal(folder);
            report=new File(folder,"contrasts.csv");
        }catch(IOException e){reason+=" · REPORT_IO_FAILED";}
        start.setEnabled(true);history.setEnabled(true);stop.setEnabled(false);studyConfigure.setEnabled(true);export.setEnabled(report!=null);
        status.setText(reason+" · tomadas comparáveis "+completed+"/10. Arquivos privados preservados. "+(report!=null?"Manifesto verificado.":"Manifesto não confirmado."));
        StringBuilder preview=new StringBuilder("Δ durante−pré e pós−pré; contrastes por bloco contra silêncio e sham. ").append(effects.size()).append(" efeitos descritivos. Ausência de controle comparável = TOKEN_VAZIO. Sem inferência causal ou diagnóstico.\n");
        int shown=0;for(ControlledWaveStudy.Effect e:effects)if(e.key.equals("audio.rms_fs")&&shown++<20)preview.append("\nBloco ").append(e.block+1).append(" · ").append(e.group).append(" · ").append(e.phase).append(": ").append(String.format(java.util.Locale.US,"%.5f",e.value)).append(" FS");
        results.setText(preview.toString());
    }
    @Override protected void onPause(){if(running)finishStudy("FOREGROUND_LEFT");super.onPause();}
    @Override protected void onDestroy(){if(running)finishStudy("DESTROYED");super.onDestroy();}
    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);if(req!=EXPORT)return;
        final File source=exportSource,selectedFolder=exportFolder;final int selectedIndex=exportIndex;
        exportSource=null;exportFolder=null;exportIndex=-1;
        if(res!=RESULT_OK||data==null||data.getData()==null||source==null||selectedFolder==null||selectedIndex<0||running||reportIo)return;
        final android.net.Uri destination=data.getData();reportBusy(true);status.setText("Verificando manifesto e bytes do relatório...");
        new Thread(()->{
            String result;boolean written=false;StudyReportArchive.Digest expected=null,actual=null;
            try{
                expected=StudyReportArchive.verify(selectedFolder)[selectedIndex];
                try(java.io.InputStream in=new java.io.FileInputStream(source);java.io.OutputStream out=getContentResolver().openOutputStream(destination,"wt")){
                    if(out==null)throw new IOException("export destination");
                    if(!expected.same(StudyReportArchive.digest(in,out)))throw new IOException("source changed");
                }
                written=true;
                try(java.io.InputStream in=getContentResolver().openInputStream(destination)){
                    actual=StudyReportArchive.digest(in,null);
                    result=expected.same(actual)?"EXPORT_READBACK_MATCH":"EXPORT_READBACK_MISMATCH";
                }
            }catch(IOException|RuntimeException e){result=written?"EXPORT_READBACK_UNVERIFIED":"EXPORT_FAILED_OR_PARTIAL";}
            try{StudyReportArchive.recordExport(selectedFolder,selectedIndex,result,expected,actual);result+=" · recibo local conferido";}
            catch(IOException|RuntimeException e){result+=" · EXPORT_RECEIPT_UNVERIFIED";}
            final String message=result;
            handler.post(()->{if(!isDestroyed()){reportBusy(false);status.setText(message);}});
        },"rafaelia-study-export").start();
    }
}
