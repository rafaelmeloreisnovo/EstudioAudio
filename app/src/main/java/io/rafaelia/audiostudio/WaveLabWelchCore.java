/*
 * Copyright (c) 2026 Rafael Melo Reis.
 * SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1
 */
package io.rafaelia.audiostudio;

/**
 * Platform-free bounded single-channel FFT/Welch relative band powers.
 * Hosted Java implementation pending native-core equivalence tests.
 * FFT != calibrated RTA; no Pa, dB SPL or physical loudspeaker correction.
 */
final class WaveLabWelchCore {
    static final int SAMPLE_RATE = 48000;
    static final int WINDOW = 8192;
    static final int HOP = WINDOW / 2;
    static final String ESTIMATOR = "WELCH_HANN_8192_HOP4096_BANDPOWER_V1";
    static final int[] CENTERS_HZ = {
        63, 80, 100, 125, 160, 200, 250, 315, 400, 500,
        630, 800, 1000, 1250, 1600, 2000, 2500, 3150,
        4000, 5000, 6300, 8000, 10000, 12500, 16000
    };
    private WaveLabWelchCore() {}

    static final class Result {
        final double[] frequenciesHz;
        final double[] bandPowers;
        final int windowCount;
        Result(double[] hz, double[] powers, int windows) {
            frequenciesHz = hz;
            bandPowers = powers;
            windowCount = windows;
        }
    }
    /** Whole-record band-power comparison: differing capture/lead/tail windows prohibit transfer claims. */
    static double[] bandPowerRatioDb(Result source,Result capture) {
        if(source==null || capture==null || source.bandPowers.length!=capture.bandPowers.length)
            throw new IllegalArgumentException("SPECTRUM_CONTEXT");
        double[] out=new double[source.bandPowers.length];
        for(int i=0;i<out.length;i++){
            if(source.frequenciesHz[i]!=capture.frequenciesHz[i])
                throw new IllegalArgumentException("SPECTRUM_GRID");
            double x=source.bandPowers[i],y=capture.bandPowers[i];
            out[i]=Double.isFinite(x)&&Double.isFinite(y)&&x>0&&y>0?
                    10*(Math.log10(y)-Math.log10(x)):Double.NaN;
        }
        return out;
    }

    // Reuse the existing FFT for a bounded, normalized correlation of the known reference.
    // The result is a signal lag candidate, never a calibrated acoustic flight time.
    static final int MATCH_FRAMES=8192;
    static final int MATCH_MAX_LAG=SAMPLE_RATE;
    static final int MATCH_FFT=65536*2;
    static final class LagResult {
        final int lagSamples, secondLagSamples;
        final double correlation, secondCorrelation;
        final String state;
        LagResult(int lag,int second,double score,double score2,String state) {
            this.lagSamples=lag; this.secondLagSamples=second;
            this.correlation=score; this.secondCorrelation=score2; this.state=state;
        }
    }
    private static LagResult missingLag(String reason){
        return new LagResult(-1,-1,Double.NaN,Double.NaN,reason);
    }
    static LagResult matchReference(short[] reference,short[] capture,int offset,int maxLag) {
        if(reference==null || capture==null || offset<0 || maxLag<1 || maxLag>MATCH_MAX_LAG ||
                offset>reference.length-MATCH_FRAMES ||
                (long)offset+maxLag+MATCH_FRAMES>capture.length)
            return missingLag("MATCH_INPUT_OR_COVERAGE_MISSING");
        final int n=MATCH_FFT;
        final int count=MATCH_FRAMES+maxLag;
        double[] ar=new double[n],ai=new double[n],br=new double[n],bi=new double[n];
        double mean=0, refEnergy=0;
        for(int i=0;i<MATCH_FRAMES;i++)mean+=reference[offset+i]/32768.0;
        mean/=MATCH_FRAMES;
        for(int i=0;i<MATCH_FRAMES;i++){
            double v=reference[offset+i]/32768.0-mean;
            ar[MATCH_FRAMES-1-i]=v; refEnergy+=v*v;
        }
        if(refEnergy<1e-8)return missingLag("MATCH_REFERENCE_ENERGY_MISSING");
        double[] sum=new double[count+1],sq=new double[count+1];
        for(int i=0;i<count;i++){
            double v=capture[offset+i]/32768.0;
            br[i]=v; sum[i+1]=sum[i]+v; sq[i+1]=sq[i]+v*v;
        }
        fft(ar,ai); fft(br,bi);
        for(int i=0;i<n;i++){
            double re=ar[i]*br[i]-ai[i]*bi[i];
            double im=ar[i]*bi[i]+ai[i]*br[i];
            ar[i]=re; ai[i]=-im;
        }
        fft(ar,ai); // conjugated inverse: real part divided by n
        double[] score=new double[maxLag+1];
        int best=-1; double bestAbs=0;
        for(int lag=0;lag<=maxLag;lag++){
            int end=lag+MATCH_FRAMES;
            double total=sum[end]-sum[lag];
            double energy=sq[end]-sq[lag]-total*total/MATCH_FRAMES;
            if(energy<=1e-8){score[lag]=Double.NaN;continue;}
            double corr=ar[lag+MATCH_FRAMES-1]/(n*Math.sqrt(refEnergy*energy));
            if(!Double.isFinite(corr)){score[lag]=Double.NaN;continue;}
            score[lag]=Math.max(-1,Math.min(1,corr));
            if(Math.abs(score[lag])>bestAbs){bestAbs=Math.abs(score[lag]);best=lag;}
        }
        if(best<0 || bestAbs<0.20)return missingLag("MATCH_LOW_CORRELATION");
        int second=-1; double secondAbs=0;
        for(int lag=0;lag<=maxLag;lag++){
            // Suppress adjacent samples of the same peak. Not physical resolution.
            if(Math.abs(lag-best)<48 || !Double.isFinite(score[lag]))continue;
            if(Math.abs(score[lag])>secondAbs){secondAbs=Math.abs(score[lag]);second=lag;}
        }
        boolean ambiguous=second>=0 && secondAbs>=0.8*bestAbs;
        return new LagResult(best,second,score[best],second<0?Double.NaN:score[second],
                ambiguous?"MATCH_AMBIGUOUS_REVIEW_REQUIRED":"MATCH_CANDIDATE_NOT_CALIBRATED");
    }

    private static void fft(double[] re, double[] im) {
        final int n = re.length;
        int j = 0;
        for (int i=1;i<n;i++) {
            int bit=n>>1;
            while ((j&bit)!=0) {
                j^=bit;
                bit>>=1;
            }
            j^=bit;
            if (i<j) {
                double t=re[i];re[i]=re[j];re[j]=t;
                t=im[i];im[i]=im[j];im[j]=t;
            }
        }
        for(int span=2;span<=n;span<<=1) {
            int half=span/2;
            double ang=-2*Math.PI/span;
            double wrStep=Math.cos(ang), wiStep=Math.sin(ang);
            for(int start=0;start<n;start+=span) {
                double wr=1,wi=0;
                for(int k=0;k<half;k++) {
                    int u=start+k, v=u+half;
                    double vr=re[v]*wr-im[v]*wi;
                    double vi=re[v]*wi+im[v]*wr;
                    double ur=re[u],ui=im[u];
                    re[u]=ur+vr;im[u]=ui+vi;
                    re[v]=ur-vr;im[v]=ui-vi;
                    double next=wr*wrStep-wi*wiStep;
                    wi=wr*wiStep+wi*wrStep;
                    wr=next;
                }
            }
        }
    }

    static Result analyze(short[] pcm, int count) {
        if (pcm==null || count<WINDOW || count>pcm.length ||
                count>SAMPLE_RATE*31) return null;
        final double[] window=new double[WINDOW];
        double w2=0;
        for(int n=0;n<WINDOW;n++) {
            double w=0.5*(1-Math.cos(2*Math.PI*n/(WINDOW-1)));
            window[n]=w;
            w2+=w*w;
        }
        double[] hz=new double[CENTERS_HZ.length];
        double[] sum=new double[CENTERS_HZ.length];
        for(int b=0;b<hz.length;b++)hz[b]=CENTERS_HZ[b];
        double[] real=new double[WINDOW], imag=new double[WINDOW];
        final double lower=Math.pow(2, -1.0/6.0);
        final double upper=Math.pow(2, 1.0/6.0);
        int frames=0;
        for (int offset=0;offset+WINDOW<=count;offset+=HOP) {
            for (int n=0;n<WINDOW;n++){
                real[n]=(pcm[offset+n]/32768.0)*window[n];
                imag[n]=0;
            }
            fft(real,imag);
            for(int bin=1;bin<WINDOW/2;bin++) {
                double frequency=(double)bin*SAMPLE_RATE/WINDOW;
                double power=2*(real[bin]*real[bin]+imag[bin]*imag[bin])
                        /(WINDOW*w2);
                for (int b=0;b<CENTERS_HZ.length;b++) {
                    if (frequency>=hz[b]*lower && frequency<hz[b]*upper)
                        sum[b]+=power;
                }
            }
            ++frames;
        }
        if(frames==0)return null;
        for(int b=0;b<sum.length;b++) {
            sum[b]/=frames;
            if (!Double.isFinite(sum[b]) || sum[b]<0) return null;
        }
        return new Result(hz,sum,frames);
    }
}
