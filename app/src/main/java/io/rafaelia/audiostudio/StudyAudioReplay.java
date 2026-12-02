/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Closed-trial replay from every recorded full window, independent of UI refresh.
 * The observation clock is not the ADC sample clock. Guard bands are conservative
 * engineering exclusions, not a measured bound on hardware latency.
 */
final class StudyAudioReplay {
    static final long GUARD_NS=150_000_000L;
    static final int MIN_WINDOWS=32, MAX_WINDOWS=352;
    private static final int W=LiveWaveEvidence.WINDOW;
    static final class Phase {
        final Map<String,ControlledWaveStudy.Acc> acc=new LinkedHashMap<>();
        int windows,rails;
        double sumRmsSquared,peak;
        long first=-1,last=-1;
        void add(long coordinate,double p,double r,int rail,double[] bands){
            if(first<0)first=coordinate-W;last=coordinate;windows++;rails+=rail;
            sumRmsSquared+=r*r;peak=Math.max(peak,p);
            add("audio.peak_fs",p);add("audio.rms_fs",r);add("audio.rail_count",rail);
            for(int k=0;k<bands.length;k++)add("audio."+WaveLabCore.BANDS_HZ[k]+"Hz_dBFS",bands[k]);
        }
        private void add(String key,double x){acc.computeIfAbsent(key,k->new ControlledWaveStudy.Acc()).add(x);}
        Map<String,ControlledWaveStudy.Metric> metrics(){
            Map<String,ControlledWaveStudy.Metric> result=ControlledWaveStudy.audioMetrics(acc);
            if(windows>=MIN_WINDOWS){
                result.put("audio.pooled_rms_fs",new ControlledWaveStudy.Metric("audio.pooled_rms_fs","FS","RMS agrupado das amostras selecionadas",windows,Math.sqrt(sumRmsSquared/windows)));
                result.put("audio.maximum_peak_fs",new ControlledWaveStudy.Metric("audio.maximum_peak_fs","FS","Pico máximo das janelas selecionadas",windows,peak));
                result.put("audio.rail_fraction",new ControlledWaveStudy.Metric("audio.rail_fraction","1","Fração de amostras nos limites PCM16",windows,rails/(double)(windows*W)));
            }
            result.entrySet().removeIf(e->e.getValue().n<MIN_WINDOWS);
            return result;
        }
        boolean adequate(){return windows>=MIN_WINDOWS;}
    }
    static final class Result {
        final Phase[] phases={new Phase(),new Phase(),new Phase()};
        final StudyTemporal.Series temporalAudio=new StudyTemporal.Series("FS");
        int excluded,all;
        boolean routeStable=true;
        String route;
        boolean adequate(){return routeStable&&route!=null&&phases[0].adequate()&&phases[1].adequate()&&phases[2].adequate();}
        String coverageCsv(){
            StringBuilder b=new StringBuilder("phase,windows,selected_samples,first_sample,last_sample_exclusive,minimum_windows,state\n");
            for(int i=0;i<3;i++){Phase p=phases[i];b.append(ControlledWaveStudy.Phase.values()[i]).append(',').append(p.windows)
                .append(',').append(p.windows*W).append(',').append(p.first<0?"TOKEN_VAZIO":Long.toString(p.first))
                .append(',').append(p.last<0?"TOKEN_VAZIO":Long.toString(p.last)).append(',').append(MIN_WINDOWS).append(',')
                .append(p.adequate()?"COVERAGE_THRESHOLD_MET":"INSUFFICIENT_WINDOWS").append('\n');}
            return b.append("# all_windows=").append(all).append(";excluded=").append(excluded)
                .append(";route_stable=").append(routeStable).append(";clock=OBSERVATION_ONLY;claim_allowed=false\n").toString();
        }
    }
    static Result read(File raw,File receipt,long[] begin,long[] end)throws IOException{
        if(begin==null||end==null||begin.length!=3||end.length!=3)throw new IOException("phase coordinates missing");
        for(int i=0;i<3;i++)if(begin[i]<0||end[i]-begin[i]!=ControlledWaveStudy.PHASE_MS*1_000_000L||
                (i>0&&begin[i]<end[i-1]))throw new IOException("phase coordinates invalid");
        if(raw.length()>MAX_WINDOWS*(long)W*2||receipt.length()>512*1024L)throw new IOException("trial replay bound");
        LiveWaveEvidence.verifyFiles(raw,receipt);
        Result out=new Result();long coordinate=0,previous=-1,lastRouteSample=-1,lastRouteTime=-1;
        String lastRoute=null;
        boolean terminal=false;short[] pcm=new short[W];byte[] bytes=new byte[W*2];double[] bands=new double[WaveLabCore.BANDS_HZ.length];
        try(BufferedReader rows=new BufferedReader(new InputStreamReader(new FileInputStream(receipt),StandardCharsets.UTF_8));
            DataInputStream samples=new DataInputStream(new BufferedInputStream(new FileInputStream(raw)))){
            if(!"schema=rafaelia.live-wave/v1;pcm=PCM16LE_MONO_48000;clock=OBSERVATION_MONOTONIC_NOT_HARDWARE_SAMPLE_CLOCK".equals(rows.readLine())||
               !"start_sample,end_sample,observed_ns,peak_fs,rms_fs,full_scale_samples,125Hz_dBFS,250Hz_dBFS,500Hz_dBFS,1000Hz_dBFS,2000Hz_dBFS,4000Hz_dBFS".equals(rows.readLine()))throw new IOException("schema mismatch");
            String line;while((line=rows.readLine())!=null){
                if(terminal)throw new IOException("data after terminal");
                if(line.startsWith("# stream_pcm_sha256=")){
                    if(lastRoute==null||!line.contains(";route_last_observed="+lastRoute+";file_readback="))throw new IOException("terminal route mismatch");
                    terminal=true;continue;
                }
                if(line.startsWith("# route_observation;")){
                    String[] f=line.split(";",4);
                    if(f.length!=4||!f[1].startsWith("sample=")||!f[2].startsWith("observed_ns=")||!f[3].startsWith("route="))throw new IOException("route marker");
                    long sc=Long.parseLong(f[1].substring(7)),ns=Long.parseLong(f[2].substring(12));
                    if((lastRouteSample<0&&sc!=0)||sc<coordinate||sc>=coordinate+W||sc<lastRouteSample||ns<0||ns<lastRouteTime||ns<previous)throw new IOException("route chronology");
                    lastRouteSample=sc;lastRouteTime=ns;
                    String route=f[3].substring(6);if(route.isEmpty())throw new IOException("empty route");lastRoute=route;
                    if(route.startsWith("TOKEN_VAZIO")){if(out.route!=null)out.routeStable=false;}
                    else if(out.route==null)out.route=route;
                    else if(!out.route.equals(route))out.routeStable=false;
                    continue;
                }
                String[] f=line.split(",",-1);
                if(f.length!=12||out.all>=MAX_WINDOWS)throw new IOException("window row invalid");
                long start=Long.parseLong(f[0]),stop=Long.parseLong(f[1]),ns=Long.parseLong(f[2]);
                if(start!=coordinate||stop!=start+W||ns<0||ns<previous||ns<lastRouteTime)throw new IOException("window chronology");
                coordinate=stop;previous=ns;out.all++;
                samples.readFully(bytes);long energy=0;int peak=0,rails=0;
                for(int j=0;j<W;j++){
                    short v=(short)((bytes[2*j]&255)|((bytes[2*j+1]&255)<<8));pcm[j]=v;
                    peak=Math.max(peak,Math.abs((int)v));energy+=(long)v*v;
                    if(v==Short.MIN_VALUE||v==Short.MAX_VALUE)rails++;
                }
                double p=peak/32768.0,r=Math.sqrt(energy/(double)W)/32768.0;
                match(f[3],p);match(f[4],r);if(Integer.parseInt(f[5])!=rails)throw new IOException("rail mismatch");
                for(int k=0;k<bands.length;k++){bands[k]=WaveLabCore.relativeDbfs(pcm,W,WaveLabCore.BANDS_HZ[k]);match(f[6+k],bands[k]);}
                int selected=-1;
                for(int i=0;i<3;i++)if(ns>=begin[i]+GUARD_NS&&ns<end[i]-GUARD_NS){selected=i;break;}
                if(selected<0)out.excluded++;else {out.phases[selected].add(stop,p,r,rails,bands);out.temporalAudio.add(selected,ns-begin[selected],r);}
            }
            if(!terminal||out.all!=raw.length()/(2L*W))throw new IOException("missing or extra windows");
        }catch(NumberFormatException ex){throw new IOException("non-numeric receipt",ex);}
        return out;
    }
    private static void match(String field,double actual)throws IOException{
        if(!Double.isFinite(actual)){
            if(!"TOKEN_VAZIO_NO_FINITE_BIN".equals(field))throw new IOException("missing bin mismatch");
            return;
        }
        double recorded=Double.parseDouble(field);
        if(!Double.isFinite(recorded)||Math.abs(recorded-actual)>1e-9*Math.max(1,Math.abs(actual)))throw new IOException("window value mismatch");
    }
}
