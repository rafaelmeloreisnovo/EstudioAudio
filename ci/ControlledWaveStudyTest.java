/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.util.*;
final class ControlledWaveStudyTest{
    public static void main(String[] args){
        ControlledWaveStudy.Trial[] a=ControlledWaveStudy.plan(77),b=ControlledWaveStudy.plan(77);
        if(a.length!=10)throw new AssertionError("count");
        for(int block=0;block<2;block++){Set<ControlledWaveStudy.Group> seen=new HashSet<>();
            for(int i=block*5;i<block*5+5;i++){if(a[i].group!=b[i].group||a[i].block!=block)throw new AssertionError("seed");seen.add(a[i].group);}
            if(seen.size()!=5)throw new AssertionError("balance");}
        for(short s:ControlledWaveStudy.stimulus(ControlledWaveStudy.Group.SHAM))if(s!=0)throw new AssertionError("sham");
        short[] tone=ControlledWaveStudy.stimulus(ControlledWaveStudy.Group.HZ1000);int max=0;
        for(short s:tone)max=Math.max(max,Math.abs((int)s));if(max!=512||tone[0]!=0||tone[tone.length-1]!=0)throw new AssertionError("tone");
        Map<String,ControlledWaveStudy.Metric> p=new HashMap<>(),d=new HashMap<>(),q=new HashMap<>();
        p.put("a",new ControlledWaveStudy.Metric("a","FS",4,1));d.put("a",new ControlledWaveStudy.Metric("a","FS",3,3));q.put("a",new ControlledWaveStudy.Metric("a","FS",1,8));
        List<ControlledWaveStudy.Effect> e=ControlledWaveStudy.effects(new ControlledWaveStudy.Trial(0,ControlledWaveStudy.Group.HZ1000),p,d,q,"mic","speaker");
        if(e.size()!=1||e.get(0).value!=2)throw new AssertionError("phase");
        if(!ControlledWaveStudy.csv(e).contains("CONTROL_NOT_COMPARABLE"))throw new AssertionError("missing control");
        d.put("a",new ControlledWaveStudy.Metric("a","FS",3,2));e.addAll(ControlledWaveStudy.effects(new ControlledWaveStudy.Trial(0,ControlledWaveStudy.Group.QUIET),p,d,q,"mic",null));
        if(!ControlledWaveStudy.csv(e).contains("DURING-PRE_MINUS_QUIET,1.0,DESCRIPTIVE_ONLY"))throw new AssertionError("contrast");
        List<ControlledWaveStudy.Effect> wrong=ControlledWaveStudy.effects(new ControlledWaveStudy.Trial(0,ControlledWaveStudy.Group.QUIET),p,d,q,"other",null);
        wrong.addAll(ControlledWaveStudy.effects(new ControlledWaveStudy.Trial(0,ControlledWaveStudy.Group.HZ250),p,d,q,"mic","speaker"));
        if(!ControlledWaveStudy.csv(wrong).contains("DURING-PRE_MINUS_QUIET,TOKEN_VAZIO,CONTROL_NOT_COMPARABLE"))throw new AssertionError("route mismatch");
        System.out.println("CONTROLLED_WAVE_HOST=PASS_SCOPED");
    }
}
