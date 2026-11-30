/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
final class StudyAudioReplayTest {
    public static void main(String[] args)throws Exception{
        File raw=File.createTempFile("study-",".pcm"),receipt=File.createTempFile("study-",".csv");
        raw.deleteOnExit();receipt.deleteOnExit();
        long[] starts={0,4_000_000_000L,8_000_000_000L},ends={4_000_000_000L,8_000_000_000L,12_000_000_000L};
        try(FileOutputStream out=new FileOutputStream(raw);Writer writer=new OutputStreamWriter(new FileOutputStream(receipt),StandardCharsets.UTF_8)){
            LiveWaveEvidence evidence=new LiveWaveEvidence(writer);
            short[] pcm=new short[4096];byte[] bytes=new byte[8192];
            evidence.noteRoute(0,0,"mic");
            for(int i=0;i<140;i++){
                int amplitude=i<47?1000:i<94?2000:1000;
                Arrays.fill(pcm,(short)amplitude);
                for(int j=0;j<pcm.length;j++){bytes[j*2]=(byte)amplitude;bytes[j*2+1]=(byte)(amplitude>>>8);}
                long t=(i+1)*4096L*1_000_000_000L/48000L;
                out.write(bytes);evidence.accept(pcm,bytes,pcm.length,t);
            }
            evidence.finish("mic");
        }
        StudyAudioReplay.Result r=StudyAudioReplay.read(raw,receipt,starts,ends);
        if(!r.adequate()||r.all!=140||r.excluded==0||r.phases[1].metrics().get("audio.pooled_rms_fs").mean<=r.phases[0].metrics().get("audio.pooled_rms_fs").mean)throw new AssertionError("replay");
        String original=new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.UTF_8);
        String tampered=original.replaceFirst("0,4096,85333333,[^,]+,","0,4096,85333333,0.9,");
        if(tampered.equals(original))throw new AssertionError("fixture");
        Files.write(receipt.toPath(),tampered.getBytes(StandardCharsets.UTF_8));
        boolean rejected=false;try{StudyAudioReplay.read(raw,receipt,starts,ends);}catch(IOException ex){rejected=true;}
        if(!rejected)throw new AssertionError("tampered metrics accepted");
        Files.write(receipt.toPath(),original.getBytes(StandardCharsets.UTF_8));
        String missing=original.replaceFirst("(?m)^4096,8192,.*\\n","");
        Files.write(receipt.toPath(),missing.getBytes(StandardCharsets.UTF_8));rejected=false;
        try{StudyAudioReplay.read(raw,receipt,starts,ends);}catch(IOException ex){rejected=true;}if(!rejected)throw new AssertionError("missing row accepted");
        Files.write(receipt.toPath(),original.getBytes(StandardCharsets.UTF_8));
        long[] shifted={20_000_000_000L,24_000_000_000L,28_000_000_000L},shiftEnd={24_000_000_000L,28_000_000_000L,32_000_000_000L};
        if(StudyAudioReplay.read(raw,receipt,shifted,shiftEnd).adequate())throw new AssertionError("empty phase");
        List<ControlledWaveStudy.Effect> effects=new ArrayList<>();
        for(int block=0;block<2;block++)for(ControlledWaveStudy.Group group:new ControlledWaveStudy.Group[]{ControlledWaveStudy.Group.QUIET,ControlledWaveStudy.Group.HZ250}){
            Map<String,ControlledWaveStudy.Metric> pre=new HashMap<>(),during=new HashMap<>();
            pre.put("x",new ControlledWaveStudy.Metric("x","FS",32,1));during.put("x",new ControlledWaveStudy.Metric("x","FS",32,group==ControlledWaveStudy.Group.QUIET?2:4+block));
            effects.addAll(ControlledWaveStudy.effects(new ControlledWaveStudy.Trial(block,group),pre,during,pre,"mic",group==ControlledWaveStudy.Group.QUIET?null:"speaker"));
        }
        String changed=original.replaceFirst("(?m)^# route_observation;sample=0;observed_ns=0;route=mic\\n",
            "# route_observation;sample=0;observed_ns=0;route=other\n");
        if(changed.equals(original))throw new AssertionError("route fixture");
        Files.write(receipt.toPath(),changed.getBytes(StandardCharsets.UTF_8));rejected=false;
        try{StudyAudioReplay.read(raw,receipt,starts,ends);}catch(IOException ex){rejected=true;}
        if(!rejected)throw new AssertionError("route inconsistency accepted");
        String repeat=ControlledWaveStudy.repeatabilityCsv(effects);
        if(!repeat.contains("DURING-PRE_MINUS_QUIET,2,2.5,2.0,3.0,POSITIVE,DESCRIPTIVE_NOT_INFERENCE")||!repeat.contains("INSUFFICIENT_INDEPENDENT_BLOCKS"))throw new AssertionError("repeatability");
        List<ControlledWaveStudy.Effect> different=new ArrayList<>();
        for(ControlledWaveStudy.Effect e:effects)different.add(new ControlledWaveStudy.Effect(e.block,e.group,e.key,e.unit,e.phase,e.label,e.block==0?"mic":"other",e.output,e.value));
        if(!ControlledWaveStudy.repeatabilityCsv(different).contains("BLOCK_ROUTE_MISMATCH"))throw new AssertionError("block route");
        System.out.println("STUDY_AUDIO_REPLAY_HOST=PASS_SCOPED");
    }
}
