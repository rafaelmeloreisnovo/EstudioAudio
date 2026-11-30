/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.StringWriter;
final class LiveWaveEvidenceTest {
    public static void main(String[] args)throws Exception{
        StringWriter w=new StringWriter();LiveWaveEvidence e=new LiveWaveEvidence(w);
        short[] a=new short[4097];byte[] b=new byte[a.length*2];
        a[0]=Short.MIN_VALUE;a[1]=Short.MAX_VALUE;b[1]=(byte)128;b[2]=(byte)255;b[3]=127;
        e.noteRoute(0,120L,"auto");e.accept(a,b,4097,123L);
        LiveWaveEvidence.Frame f=e.latest();
        if(f.endSample!=4096||f.rails!=2||f.peakFs!=1.0||f.observedNs!=123L)throw new AssertionError("window");
        e.finish("route");
        String s=w.toString();
        java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
        StringBuilder h=new StringBuilder();for(byte x:md.digest(b))h.append(String.format("%02x",x&255));
        if(!s.contains("stream_pcm_sha256="+h)||!s.contains("samples=4097;tail_samples_not_spectral=1")||!s.contains("route_observation;sample=0"))throw new AssertionError("receipt");
        boolean rejected=false;try{e.accept(a,b,1,0);}catch(IllegalArgumentException ex){rejected=true;}if(!rejected)throw new AssertionError("post finish");
        StringWriter q=new StringWriter();LiveWaveEvidence e2=new LiveWaveEvidence(q);
        e2.accept(new short[2048],new byte[4096],2048,1);if(e2.latest()!=null)throw new AssertionError("partial");
        e2.accept(new short[2048],new byte[4096],2048,2);if(e2.latest().endSample!=4096)throw new AssertionError("split");
        e2.finish("auto");
        java.io.File raw=java.io.File.createTempFile("live-test",".pcm"),receipt=java.io.File.createTempFile("live-test",".csv");
        raw.deleteOnExit();receipt.deleteOnExit();
        java.nio.file.Files.write(raw.toPath(),b);
        java.nio.file.Files.write(receipt.toPath(),s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        LiveWaveEvidence.verifyFiles(raw,receipt);
        b[4]=1;java.nio.file.Files.write(raw.toPath(),b);
        rejected=false;try{LiveWaveEvidence.verifyFiles(raw,receipt);}catch(java.io.IOException ex){rejected=true;}
        if(!rejected)throw new AssertionError("tamper accepted");
        System.out.println("LIVE_WAVE_HOST=PASS_SCOPED");
    }
}
