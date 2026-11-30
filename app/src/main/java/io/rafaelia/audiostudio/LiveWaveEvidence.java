/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.IOException;
import java.io.Writer;

/** One PCM stream, contiguous fixed windows; no second recorder or microphone. */
final class LiveWaveEvidence {
    static final int WINDOW=4096;
    private final Writer sink;
    private final LowSha256 hash=new LowSha256();
    private final short[] window=new short[WINDOW];
    private int used;
    private long total;
    private boolean finished;
    static final class Frame {
        final long endSample, observedNs;
        final double[] bands;
        final double peakFs, rmsFs;
        final int rails;
        Frame(long end, long ns, double[] b, double p, double r, int rails) {
            endSample=end; observedNs=ns; bands=b; peakFs=p; rmsFs=r; this.rails=rails;
        }
    }
    private volatile Frame latest;
    LiveWaveEvidence(Writer sink) throws IOException {
        this.sink=sink;
        sink.write("schema=rafaelia.live-wave/v1;pcm=PCM16LE_MONO_48000;clock=OBSERVATION_MONOTONIC_NOT_HARDWARE_SAMPLE_CLOCK\n");
        sink.write("start_sample,end_sample,observed_ns,peak_fs,rms_fs,full_scale_samples,125Hz_dBFS,250Hz_dBFS,500Hz_dBFS,1000Hz_dBFS,2000Hz_dBFS,4000Hz_dBFS\n");
    }
    Frame latest(){return latest;}
    void accept(short[] pcm, byte[] bytes, int count, long ns) throws IOException {
        if(finished || pcm==null || bytes==null || count<=0 || count>pcm.length || count>bytes.length/2)
            throw new IllegalArgumentException("invalid PCM block");
        hash.update(bytes,0,count*2);
        for(int i=0;i<count;i++){
            window[used++]=pcm[i]; total++;
            if(used==WINDOW){
                long energy=0; int peak=0,rails=0;
                for(short s:window){int a=Math.abs((int)s);if(a>peak)peak=a;
                    if(s==Short.MIN_VALUE||s==Short.MAX_VALUE)rails++;
                    energy+=(long)s*s;}
                double[] bands=new double[WaveLabCore.BANDS_HZ.length];
                double p=peak/32768.0,r=Math.sqrt(energy/(double)WINDOW)/32768.0;
                StringBuilder row=new StringBuilder().append(total-WINDOW).append(',').append(total)
                    .append(',').append(ns).append(',').append(p).append(',').append(r).append(',').append(rails);
                for(int j=0;j<bands.length;j++){bands[j]=WaveLabCore.relativeDbfs(window,WINDOW,WaveLabCore.BANDS_HZ[j]);
                    row.append(',').append(Double.isFinite(bands[j])?Double.toString(bands[j]):"TOKEN_VAZIO_NO_FINITE_BIN");}
                sink.write(row.append('\n').toString());
                latest=new Frame(total,ns,bands,p,r,rails); used=0;
            }
        }
    }
    void noteRoute(long sample,long ns,String route)throws IOException{
        if(finished||sample<0||sample!=total)throw new IllegalArgumentException("invalid route coordinate");
        sink.write("# route_observation;sample="+sample+";observed_ns="+ns+";route="+route.replace('\n',' ').replace('\r',' ')+"\n");
    }
    /** Re-read immutable closed PCM and terminal receipt; no promotion from file name alone. */
    static void verifyFiles(java.io.File raw,java.io.File receipt)throws IOException{
        if(raw==null||receipt==null||!raw.isFile()||!receipt.isFile())throw new IOException("session files missing");
        String last=null;
        try(java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(receipt),java.nio.charset.StandardCharsets.UTF_8))){
            String line;while((line=reader.readLine())!=null)last=line;
        }
        if(last==null)throw new IOException("receipt missing");
        java.util.regex.Matcher matcher=java.util.regex.Pattern.compile(
            "^# stream_pcm_sha256=([0-9a-f]{64});samples=([0-9]+);tail_samples_not_spectral=([0-9]+);.*;claim_allowed=false$").matcher(last);
        if(!matcher.matches())throw new IOException("terminal receipt invalid");
        long n,tail;try{n=Long.parseLong(matcher.group(2));tail=Long.parseLong(matcher.group(3));}
            catch(NumberFormatException ex){throw new IOException("invalid sample count",ex);}
        if(n<=0||n>Long.MAX_VALUE/2||tail!=n%WINDOW||raw.length()!=n*2)throw new IOException("PCM length/tail mismatch");
        LowSha256 digest=new LowSha256();long read=0;
        try(java.io.InputStream in=new java.io.FileInputStream(raw)){
            byte[] block=new byte[8192];int got;while((got=in.read(block))!=-1){digest.update(block,0,got);read+=got;}
        }
        StringBuilder hex=new StringBuilder(64);
        for(byte value:digest.finish()){int v=value&255;hex.append(Character.forDigit(v>>>4,16)).append(Character.forDigit(v&15,16));}
        if(read!=n*2||!matcher.group(1).equals(hex.toString()))throw new IOException("PCM SHA-256 mismatch");
    }
    void finish(String route) throws IOException {
        if(finished)throw new IllegalStateException("already finished");
        finished=true;
        StringBuilder hex=new StringBuilder(64);
        for(byte b:hash.finish()){int v=b&255;hex.append(Character.forDigit(v>>>4,16)).append(Character.forDigit(v&15,16));}
        sink.write("# stream_pcm_sha256="+hex+";samples="+total+";tail_samples_not_spectral="+used+
            ";route_last_observed="+route.replace('\n',' ').replace('\r',' ')+
            ";file_readback=NOT_RUN;absolute_spl=NOT_CALIBRATED;claim_allowed=false\n");
        sink.flush();
    }
}
