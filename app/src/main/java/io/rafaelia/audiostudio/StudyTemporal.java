/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.util.LinkedHashMap;
import java.util.Map;

/** Hosted statistical join, not hardware-clock calibration or DSP. Fixed phase bins;
 * no interpolation, no filling missing bins and no significance from correlated samples.
 */
final class StudyTemporal {
    static final long BIN_NS=250_000_000L;
    static final int BINS=16, MAX_LAG=2, MIN_PAIRS=8, MAX_SERIES=576;
    static final class Series {
        final String unit;
        final int[][] n=new int[3][BINS];
        final double[][] mean=new double[3][BINS];
        Series(String u){unit=u;}
        void add(int phase,long offset,double value){
            if(phase<0||phase>=3||offset<0||offset>=BINS*BIN_NS||!Double.isFinite(value))return;
            int bin=(int)(offset/BIN_NS);if(bin==0||bin==BINS-1)return;
            int count=++n[phase][bin];mean[phase][bin]+=(value-mean[phase][bin])/count;
        }
        double get(int phase,int bin){return n[phase][bin]>0?mean[phase][bin]:Double.NaN;}
        double average(int phase,int from,int to,int minimum){
            double sum=0;int count=0;for(int i=from;i<to;i++)if(n[phase][i]>0){sum+=mean[phase][i];count++;}
            return count>=minimum?sum/count:Double.NaN;
        }
        int count(int phase,int from,int to){int count=0;for(int i=from;i<to;i++)if(n[phase][i]>0)count++;return count;}
    }
    private final Map<String,Series> sensors=new LinkedHashMap<>();
    boolean capacityExceeded;
    void observe(String key,String unit,int phase,long offset,double value){
        Series s=sensors.get(key);
        if(s==null){if(sensors.size()>=MAX_SERIES){capacityExceeded=true;return;}s=new Series(unit);sensors.put(key,s);}
        if(!s.unit.equals(unit))throw new IllegalArgumentException("unit changed");
        s.add(phase,offset,value);
    }
    static boolean eligible(String id,String unit){
        return id.startsWith("sensor.")&&("m/s2".equals(unit)||"rad/s".equals(unit)||"uT".equals(unit)||
                "lux".equals(unit)||"hPa".equals(unit)||"cm".equals(unit)||"C".equals(unit)||"%".equals(unit));
    }
    static final class Lag {
        final int pairs;final double r;
        Lag(int pairs,double r){this.pairs=pairs;this.r=r;}
    }
    /** Common support for every lag: same audio indices, sensor exists at all offsets.
     * Positive lag means sensor observed later. Phase-local only.
     */
    static Lag correlate(Series audio,Series sensor,int phase,int lag){
        if(lag<-MAX_LAG||lag>MAX_LAG)throw new IllegalArgumentException("lag");
        double mx=0,my=0,xx=0,yy=0,xy=0;int n=0;
        for(int i=1+MAX_LAG;i<BINS-1-MAX_LAG;i++){
            double x=audio.get(phase,i);if(!Double.isFinite(x))continue;
            boolean common=true;for(int j=-MAX_LAG;j<=MAX_LAG;j++)if(!Double.isFinite(sensor.get(phase,i+j)))common=false;
            if(!common)continue;
            double y=sensor.get(phase,i+lag);n++;
            double dx=x-mx,dy=y-my;mx+=dx/n;my+=dy/n;
            xx+=dx*(x-mx);yy+=dy*(y-my);xy+=dx*(y-my);
        }
        double result=n>=MIN_PAIRS&&xx>0&&yy>0?xy/Math.sqrt(xx*yy):Double.NaN;
        return new Lag(n,Double.isFinite(result)?Math.max(-1,Math.min(1,result)):Double.NaN);
    }
    String binsCsv(int trial,ControlledWaveStudy.Trial t,Series audio){
        StringBuilder b=new StringBuilder("trial,block,group,metric,unit,phase,bin,offset_ms,observations,mean,state\n");
        bins(b,trial,t,"audio.rms_fs",audio);
        for(Map.Entry<String,Series> e:sensors.entrySet())bins(b,trial,t,e.getKey(),e.getValue());
        return b.toString();
    }
    private static void bins(StringBuilder b,int trial,ControlledWaveStudy.Trial t,String key,Series s){
        for(int p=0;p<3;p++)for(int i=1;i<BINS-1;i++)b.append(trial).append(',').append(t.block).append(',').append(t.group).append(',')
            .append(key).append(',').append(s.unit).append(',').append(ControlledWaveStudy.Phase.values()[p]).append(',').append(i).append(',')
            .append(i*250).append(',').append(s.n[p][i]).append(',').append(number(s.get(p,i))).append(',')
            .append(s.n[p][i]>0?"OBSERVATION_BIN":"MISSING_BIN").append('\n');
    }
    String lagRows(int trial,ControlledWaveStudy.Trial t,Series audio){
        StringBuilder b=new StringBuilder();
        for(Map.Entry<String,Series> e:sensors.entrySet())for(int p=0;p<3;p++)for(int l=-MAX_LAG;l<=MAX_LAG;l++){
            Lag v=correlate(audio,e.getValue(),p,l);
            b.append(trial).append(',').append(t.block).append(',').append(t.group).append(',').append(e.getKey()).append(',')
                .append(e.getValue().unit).append(',').append(ControlledWaveStudy.Phase.values()[p]).append(',').append(l*250)
                .append(',').append(v.pairs).append(',').append(number(v.r)).append(',')
                .append(capacityExceeded?"CAPACITY_REVIEW":v.pairs<MIN_PAIRS?"INSUFFICIENT_COMMON_BINS":!Double.isFinite(v.r)?"CONSTANT_OR_INVALID":"DESCRIPTIVE_OBSERVATION_CLOCK").append('\n');
        }return b.toString();
    }
    static final class Recovery {
        final double pre,early,late;final int nPre,nEarly,nLate;final String unit;
        Recovery(Series s){unit=s.unit;pre=s.average(0,1,15,8);early=s.average(2,1,8,4);late=s.average(2,8,15,4);
            nPre=s.count(0,1,15);nEarly=s.count(2,1,8);nLate=s.count(2,8,15);}
    }
    Map<String,Recovery> recovery(Series audio){
        Map<String,Recovery> result=new LinkedHashMap<>();
        result.put("audio.rms_fs",new Recovery(audio));
        for(Map.Entry<String,Series> e:sensors.entrySet())result.put(e.getKey(),new Recovery(e.getValue()));
        return result;
    }
    static String recoveryRows(int trial,ControlledWaveStudy.Trial t,Map<String,Recovery> data){
        StringBuilder b=new StringBuilder();
        for(Map.Entry<String,Recovery> e:data.entrySet()){
            Recovery x=e.getValue();b.append(trial).append(',').append(t.block).append(',').append(t.group).append(',').append(e.getKey()).append(',').append(x.unit)
                .append(',').append(x.nPre).append(',').append(x.nEarly).append(',').append(x.nLate).append(',')
                .append(number(x.early-x.pre)).append(',').append(number(x.late-x.pre)).append(',').append(number(x.late-x.early)).append(',')
                .append(Double.isFinite(x.pre)&&Double.isFinite(x.early)&&Double.isFinite(x.late)?"DESCRIPTIVE_NOT_RECOVERY_PROOF":"INSUFFICIENT_BINS").append('\n');
        }return b.toString();
    }
    static String residualRows(int trial,ControlledWaveStudy.Trial prior,ControlledWaveStudy.Trial next,
            Map<String,Recovery> before,Map<String,Recovery> current,boolean comparable,long intervalNs){
        StringBuilder b=new StringBuilder();
        for(Map.Entry<String,Recovery> e:current.entrySet()){
            Recovery a=before.get(e.getKey()),c=e.getValue();
            double d=comparable&&a!=null&&a.unit.equals(c.unit)?c.pre-a.pre:Double.NaN;
            b.append(trial-1).append(',').append(trial).append(',').append(prior.group).append(',').append(next.group).append(',')
                .append(e.getKey()).append(',').append(c.unit).append(',').append(intervalNs>=0?Long.toString(intervalNs):"TOKEN_VAZIO").append(',').append(number(d)).append(',')
                .append(Double.isFinite(d)?"ORDER_ASSOCIATION_NOT_CARRYOVER_PROOF":"NOT_COMPARABLE").append('\n');
        }return b.toString();
    }
    /** Numeric recovery contrasts use the already established block and route contract.
     * A lag coefficient is not a response amplitude and is kept as a separate profile.
     */
    static java.util.List<ControlledWaveStudy.Effect> recoveryEffects(ControlledWaveStudy.Trial trial,Map<String,Recovery> values,String input,String output){
        java.util.List<ControlledWaveStudy.Effect> out=new java.util.ArrayList<>();
        for(Map.Entry<String,Recovery> e:values.entrySet()){
            Recovery v=e.getValue();String k=e.getKey();
            if(Double.isFinite(v.pre)&&Double.isFinite(v.early))
                out.add(new ControlledWaveStudy.Effect(trial.block,trial.group,k,v.unit,"EARLY_POST-PRE",k,input,output,v.early-v.pre));
            if(Double.isFinite(v.pre)&&Double.isFinite(v.late))
                out.add(new ControlledWaveStudy.Effect(trial.block,trial.group,k,v.unit,"LATE_POST-PRE",k,input,output,v.late-v.pre));
            if(Double.isFinite(v.early)&&Double.isFinite(v.late))
                out.add(new ControlledWaveStudy.Effect(trial.block,trial.group,k,v.unit,"LATE_POST-EARLY_POST",k,input,output,v.late-v.early));
        }return out;
    }
    String coverageRows(int trial,ControlledWaveStudy.Trial t,Map<String,String> expected){
        StringBuilder b=new StringBuilder();
        for(Map.Entry<String,String> item:expected.entrySet())for(int p=0;p<3;p++){
            int total=0,occupied=0;
            for(Map.Entry<String,Series> e:sensors.entrySet())if(e.getKey().startsWith(item.getKey()+"@sector")){
                Series s=e.getValue();for(int i=1;i<15;i++)total+=s.n[p][i];occupied+=s.count(p,1,15);
            }
            b.append(trial).append(',').append(t.block).append(',').append(t.group).append(',').append(item.getKey()).append(',')
                .append(item.getValue()).append(',').append(ControlledWaveStudy.Phase.values()[p]).append(',').append(total).append(',')
                .append(occupied).append(',').append(total==0?"NO_ADMITTED_INTERIOR_SAMPLE":capacityExceeded?"CAPACITY_REVIEW":"OBSERVED_NOT_CALIBRATED").append('\n');
        }
        return b.toString();
    }
    static String number(double x){return Double.isFinite(x)?Double.toString(x):"TOKEN_VAZIO";}
}
