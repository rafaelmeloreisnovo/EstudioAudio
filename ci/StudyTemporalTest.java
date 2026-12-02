/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

final class StudyTemporalTest {
    public static void main(String[] args){
        StudyTemporal.Series a=new StudyTemporal.Series("FS"),s=new StudyTemporal.Series("m/s2");
        double[] x={0,1,4,2,7,1,9,3,8,2,6,5,1,4,9,0};
        for(int i=1;i<15;i++){a.add(1,i*StudyTemporal.BIN_NS,x[i]);s.add(1,i*StudyTemporal.BIN_NS,x[i-1]);}
        StudyTemporal.Lag lag=StudyTemporal.correlate(a,s,1,1);
        if(lag.pairs!=10||Math.abs(lag.r-1)>1e-12)throw new AssertionError("known lag");
        StudyTemporal.Series constant=new StudyTemporal.Series("C");
        for(int i=1;i<15;i++)constant.add(1,i*StudyTemporal.BIN_NS,5);
        if(Double.isFinite(StudyTemporal.correlate(a,constant,1,0).r))throw new AssertionError("constant");
        s.n[1][8]=0;
        if(Double.isFinite(StudyTemporal.correlate(a,s,1,1).r))throw new AssertionError("missing common support");
        StudyTemporal.Series recovery=new StudyTemporal.Series("FS");
        for(int i=1;i<15;i++){recovery.add(0,i*StudyTemporal.BIN_NS,2);recovery.add(2,i*StudyTemporal.BIN_NS,i<8?6:3);}
        StudyTemporal.Recovery v=new StudyTemporal.Recovery(recovery);
        if(v.pre!=2||v.early!=6||v.late!=3)throw new AssertionError("recovery");
        if(StudyTemporal.eligible("wifi.rssi","dBm")||StudyTemporal.eligible("sensor.0.x","1")||!StudyTemporal.eligible("sensor.0.x","m/s2"))throw new AssertionError("typed scope");
        java.util.Map<String,StudyTemporal.Recovery> map=new java.util.LinkedHashMap<>();map.put("audio.rms_fs",v);
        ControlledWaveStudy.Trial q=new ControlledWaveStudy.Trial(0,ControlledWaveStudy.Group.QUIET);
        ControlledWaveStudy.Trial t=new ControlledWaveStudy.Trial(0,ControlledWaveStudy.Group.HZ250);
        if(!StudyTemporal.residualRows(1,q,t,map,map,false,123).contains("TOKEN_VAZIO,NOT_COMPARABLE"))throw new AssertionError("residual guard");
        if(!StudyTemporal.residualRows(1,q,t,map,map,true,123).contains("0.0,ORDER_ASSOCIATION_NOT_CARRYOVER_PROOF"))throw new AssertionError("residual zero");
        StudyTemporal temp=new StudyTemporal();
        java.util.Map<String,String> expected=new java.util.LinkedHashMap<>();expected.put("sensor.0.x","m/s2");
        if(!temp.coverageRows(0,q,expected).contains("NO_ADMITTED_INTERIOR_SAMPLE"))throw new AssertionError("unavailable coverage");
        temp.observe("sensor.0.x@sector-1","m/s2",1,StudyTemporal.BIN_NS,3);
        if(!temp.coverageRows(0,q,expected).contains("DURING,1,1,OBSERVED_NOT_CALIBRATED"))throw new AssertionError("coverage");
        java.util.List<ControlledWaveStudy.Effect> re=StudyTemporal.recoveryEffects(t,map,"mic","speaker");
        if(re.size()!=3||!ControlledWaveStudy.csv(re).contains("CONTROL_NOT_COMPARABLE"))throw new AssertionError("recovery no control");
        re.addAll(StudyTemporal.recoveryEffects(q,map,"mic",null));
        if(!ControlledWaveStudy.csv(re).contains("EARLY_POST-PRE_MINUS_QUIET,0.0,DESCRIPTIVE_ONLY"))throw new AssertionError("recovery control");
        System.out.println("STUDY_TEMPORAL_HOST=PASS_SCOPED");
    }
}
