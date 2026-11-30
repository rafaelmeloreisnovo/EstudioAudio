/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.ArrayList;
import java.util.List;

/** Descriptive blocked experiment; no significance or causality from two repetitions. */
final class ControlledWaveStudy {
    static final int PHASE_MS=4000, TONE_SECONDS=3, RATE=48000, PEAK=512;
    static final int REPEATS=2;
    enum Group {
        QUIET(-1), SHAM(0), HZ250(250), HZ1000(1000), HZ4000(4000);
        final int hz; Group(int hz){this.hz=hz;}
    }
    enum Phase { PRE, DURING, POST }
    static final class Trial {
        final int block; final Group group;
        Trial(int b,Group g){block=b;group=g;}
    }
    static Trial[] plan(long seed){
        Trial[] result=new Trial[REPEATS*Group.values().length];Random rng=new Random(seed);int pos=0;
        for(int b=0;b<REPEATS;b++){
            Group[] groups=Group.values();
            for(int i=groups.length-1;i>0;i--){int j=rng.nextInt(i+1);Group tmp=groups[i];groups[i]=groups[j];groups[j]=tmp;}
            for(Group g:groups)result[pos++]=new Trial(b,g);
        }
        return result;
    }
    static short[] stimulus(Group g){
        if(g==Group.QUIET)throw new IllegalArgumentException("no playback control");
        short[] pcm=new short[RATE*TONE_SECONDS];if(g==Group.SHAM)return pcm;
        for(int i=0;i<pcm.length;i++){
            double fade=Math.min(1,Math.min(i,pcm.length-1-i)/480.0);
            pcm[i]=(short)StrictMath.round(PEAK*fade*StrictMath.sin(2*StrictMath.PI*g.hz*i/RATE));
        }
        return pcm;
    }
    static final class Metric {
        final String key,unit,label; final long n; final double mean;
        Metric(String k,String u,long n,double mean){this(k,u,k,n,mean);}
        Metric(String k,String u,String label,long n,double mean){key=k;unit=u;this.label=label;this.n=n;this.mean=mean;}
        boolean valid(){return n>=2&&Double.isFinite(mean);}
    }
    static final class Acc {
        long n;double mean;
        void add(double x){if(!Double.isFinite(x))return;n++;mean+=(x-mean)/n;}
    }
    static final class Effect {
        final int block;final Group group;final String key,unit,phase,label,input,output;final double value;
        Effect(int block,Group group,String key,String unit,String phase,String label,String input,String output,double value){
            this.block=block;this.group=group;this.key=key;this.unit=unit;this.phase=phase;this.label=label;this.input=input;this.output=output;this.value=value;
        }
    }
    static List<Effect> effects(Trial t,Map<String,Metric> pre,Map<String,Metric> during,Map<String,Metric> post,String input,String output){
        List<Effect> out=new ArrayList<>();for(Metric p:pre.values()){
            if(!p.valid())continue;
            append(out,t,p,during.get(p.key),"DURING-PRE",input,output);append(out,t,p,post.get(p.key),"POST-PRE",input,output);
        }return out;
    }
    private static void append(List<Effect> out,Trial t,Metric p,Metric q,String phase,String input,String output){
        if(q!=null&&q.valid()&&p.unit.equals(q.unit)&&Double.isFinite(q.mean-p.mean))
            out.add(new Effect(t.block,t.group,p.key,p.unit,phase,p.label,input,output,q.mean-p.mean));
    }
    static String csv(List<Effect> effects){
        StringBuilder b=new StringBuilder("block,group,metric,unit,contrast,value,claim,label\n");
        for(Effect e:effects){row(b,e,e.phase,e.value);
            if(e.group!=Group.QUIET)contrast(b,e,effects,Group.QUIET);
            if(e.group!=Group.SHAM&&e.group!=Group.QUIET)contrast(b,e,effects,Group.SHAM);
        }
        return b.toString();
    }
    private static void contrast(StringBuilder b,Effect e,List<Effect> all,Group control){
        for(Effect c:all)if(c.block==e.block&&c.group==control&&c.key.equals(e.key)&&c.unit.equals(e.unit)&&c.phase.equals(e.phase)&&java.util.Objects.equals(c.input,e.input)&&
                (control==Group.QUIET||java.util.Objects.equals(c.output,e.output))){
            double delta=e.value-c.value;if(Double.isFinite(delta))row(b,e,e.phase+"_MINUS_"+control,delta);return;
        }
        b.append(e.block).append(',').append(e.group).append(',').append(e.key).append(',').append(e.unit).append(',')
            .append(e.phase).append("_MINUS_").append(control).append(",TOKEN_VAZIO,CONTROL_NOT_COMPARABLE,").append(csvLabel(e.label)).append('\n');
    }
    private static void row(StringBuilder b,Effect e,String contrast,double value){
        b.append(e.block).append(',').append(e.group).append(',').append(e.key).append(',').append(e.unit).append(',')
            .append(contrast).append(',').append(value).append(",DESCRIPTIVE_ONLY,").append(csvLabel(e.label)).append('\n');
    }
    private static String csvLabel(String label){
        String clean=label.replace('\n',' ').replace('\r',' ');
        if(!clean.isEmpty()&&"=+-@\t".indexOf(clean.charAt(0))>=0)clean="'"+clean;
        return "\""+clean.replace("\"","\"\"")+"\"";
    }
    static Map<String,Metric> audioMetrics(Map<String,Acc> source){
        Map<String,Metric> out=new LinkedHashMap<>();for(Map.Entry<String,Acc> e:source.entrySet()){
            String k=e.getKey(),unit=k.endsWith("_dBFS")?"dBFS":k.endsWith("_count")?"count":"FS";
            out.put(k,new Metric(k,unit,e.getValue().n,e.getValue().mean));
        }return out;
    }
}
