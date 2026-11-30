/*
 * Copyright (c) 2026 Rafael Melo Reis.
 * SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1
 */
package io.rafaelia.audiostudio;

import java.util.Arrays;
import java.io.IOException;
import java.io.InputStream;

/**
 * Strict bounded PCM16 mono WAV reader for user-selected test stimuli.
 * This does NOT calibrate SPL or verify a loudspeaker/microphone.
 */
final class WaveLabReferencePcm {
    static final int SAMPLE_RATE = 48000;
    static final int MIN_SECONDS = 3;
    static final int MAX_SECONDS = 30;
    static final int MAX_WAV_BYTES = SAMPLE_RATE * MAX_SECONDS * 2 + 65536;
    private WaveLabReferencePcm() {}

    static final class Parsed {
        final short[] pcm;
        final int sampleRate;
        Parsed(short[] pcm, int sampleRate) {
            this.pcm = pcm;
            this.sampleRate = sampleRate;
        }
    }
    // Deterministic reference construction. Hosted Java, no audio I/O.
    enum Stimulus {
        WHITE, PINK_APPROX, BROWN_APPROX, LOG_SWEEP, REVERSE_SWEEP,
        MULTITONE, HARMONICS, BINARY_SEQUENCE, TONE_BURSTS
    }
    static final int GENERATOR_REV = 1;
    static final int MAX_REFERENCE_PEAK = 4096;
    private static final int FADE = 480;
    private static int step(int s) {
        s ^= s << 13; s ^= s >>> 17; s ^= s << 5; return s;
    }
    private static double uniform(int s) {
        return (s >>> 8) / 8388608.0 - 1.0;
    }
    private static void put16(byte[] b,int p,int v) {
        b[p]=(byte)v; b[p+1]=(byte)(v>>>8);
    }
    private static void put32(byte[] b,int p,int v) {
        put16(b,p,v); put16(b,p+2,v>>>16);
    }
    private static void putTag(byte[] b,int p,String s) {
        for(int i=0;i<4;i++) b[p+i]=(byte)s.charAt(i);
    }
    static byte[] generate(Stimulus family,int seconds,int seed,int peak) {
        if(family==null || seconds<MIN_SECONDS || seconds>MAX_SECONDS ||
                seed==0 || peak<1 || peak>MAX_REFERENCE_PEAK)
            throw new IllegalArgumentException("REFERENCE_PARAMETERS");
        int n=seconds*SAMPLE_RATE;
        byte[] b=new byte[44+n*2];
        putTag(b,0,"RIFF"); put32(b,4,b.length-8); putTag(b,8,"WAVE");
        putTag(b,12,"fmt "); put32(b,16,16); put16(b,20,1); put16(b,22,1);
        put32(b,24,SAMPLE_RATE); put32(b,28,SAMPLE_RATE*2);
        put16(b,32,2); put16(b,34,16); putTag(b,36,"data"); put32(b,40,n*2);
        // Initial/final 100 ms silence, 10 ms fade within the active interval.
        int edge=SAMPLE_RATE/10, active=n-2*edge;
        double[] octave=new double[12]; double pinkSum=0, brown=0, phase=0;
        int rng=seed;
        for(int k=0;k<octave.length;k++){ rng=step(rng); octave[k]=uniform(rng); pinkSum+=octave[k]; }
        final double logRatio=StrictMath.log(16000.0/80.0);
        int binary=seed;
        for(int i=0;i<active;i++){
            double x;
            switch(family){
                case WHITE:
                    rng=step(rng); x=uniform(rng); break;
                case PINK_APPROX:
                    int row=Integer.numberOfTrailingZeros(i+1);
                    if(row<octave.length){
                        rng=step(rng); double v=uniform(rng);
                        pinkSum+=v-octave[row]; octave[row]=v;
                    }
                    rng=step(rng); x=(pinkSum+uniform(rng))/(octave.length+1); break;
                case BROWN_APPROX:
                    rng=step(rng); brown=.995*brown+.005*uniform(rng); x=brown; break;
                case LOG_SWEEP: case REVERSE_SWEEP:
                    double q=(double)i/(active-1);
                    if(family==Stimulus.REVERSE_SWEEP)q=1-q;
                    double f=80.0*StrictMath.exp(logRatio*q);
                    phase+=2*StrictMath.PI*f/SAMPLE_RATE;
                    x=StrictMath.sin(phase); break;
                case MULTITONE:
                    double time=(double)i/SAMPLE_RATE;
                    x=(StrictMath.sin(2*StrictMath.PI*125*time)+
                       StrictMath.sin(2*StrictMath.PI*503*time+.7)+
                       StrictMath.sin(2*StrictMath.PI*2003*time+1.4)+
                       StrictMath.sin(2*StrictMath.PI*8009*time+2.1))/4; break;
                case HARMONICS:
                    double p=2*StrictMath.PI*220*i/SAMPLE_RATE;
                    x=(StrictMath.sin(p)+.5*StrictMath.sin(2*p)+
                       .25*StrictMath.sin(3*p)+.125*StrictMath.sin(4*p))/1.875; break;
                case BINARY_SEQUENCE:
                    binary=step(binary); x=(binary&1)==0?-1:1; break;
                case TONE_BURSTS:
                    int period=SAMPLE_RATE/4, on=SAMPLE_RATE/10, j=i%period;
                    double env=j<on?StrictMath.min(1,StrictMath.min(j,on-1-j)/(double)FADE):0;
                    x=env*StrictMath.sin(2*StrictMath.PI*1000*j/SAMPLE_RATE); break;
                default: throw new IllegalArgumentException("REFERENCE_FAMILY");
            }
            double fade=StrictMath.min(1,StrictMath.min(i,active-1-i)/(double)FADE);
            int value=(int)StrictMath.round(peak*fade*StrictMath.max(-1,StrictMath.min(1,x)));
            put16(b,44+(edge+i)*2,value);
        }
        return b;
    }

    private static int u16(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8);
    }
    private static long u32(byte[] b, int p) {
        return ((long) u16(b, p) & 65535L) |
                (((long) u16(b, p + 2) & 65535L) << 16);
    }
    private static boolean tag(byte[] b, int p, String tag) {
        for (int i = 0; i < 4; i++)
            if ((b[p + i] & 255) != tag.charAt(i)) return false;
        return true;
    }

    static byte[] readBounded(InputStream source) throws IOException {
        if (source == null) throw new IOException("MISSING_SOURCE");
        // Fixed bounded arena; no extensible stream or unbounded allocation.
        byte[] arena = new byte[MAX_WAV_BYTES];
        int used = 0, zeroReads = 0;
        while (used < arena.length) {
            int read = source.read(arena, used, arena.length - used);
            if (read < 0) return Arrays.copyOf(arena, used);
            if (read == 0) {
                if (++zeroReads > 8) throw new IOException("STALL_READING_WAV");
                continue;
            }
            used += read;
            zeroReads = 0;
        }
        if (source.read() >= 0) throw new IOException("WAV_TOO_LARGE");
        return arena;
    }

    static Parsed parse(byte[] b) throws IOException {
        if (b == null || b.length < 44 || b.length > MAX_WAV_BYTES ||
                !tag(b, 0, "RIFF") || !tag(b, 8, "WAVE"))
            throw new IOException("UNSUPPORTED_WAV_CONTAINER");
        if (u32(b, 4) + 8L != b.length) throw new IOException("RIFF_SIZE_MISMATCH");
        int cursor = 12, fmtCount = 0, dataCount = 0;
        int format = -1, channels = -1, rate = -1, bits = -1, align = -1;
        int dataOffset = -1, dataBytes = -1, chunks = 0;
        while (cursor + 8 <= b.length) {
            if (++chunks > 128) throw new IOException("TOO_MANY_WAV_CHUNKS");
            long size = u32(b, cursor + 4);
            long payload = (long) cursor + 8;
            long end = payload + size;
            long paddedEnd = end + (size & 1L);
            if (size > MAX_WAV_BYTES || end > b.length || paddedEnd > b.length)
                throw new IOException("WAV_CHUNK_OUT_OF_BOUNDS");
            if (tag(b, cursor, "fmt ")) {
                if (++fmtCount != 1 || size < 16) throw new IOException("DUPLICATE_OR_SHORT_FMT");
                int pos = (int) payload;
                format = u16(b, pos);
                channels = u16(b, pos + 2);
                long rate32 = u32(b, pos + 4);
                rate = rate32 > Integer.MAX_VALUE ? -1 : (int) rate32;
                long byteRate = u32(b, pos + 8);
                align = u16(b, pos + 12);
                bits = u16(b, pos + 14);
                if (format != 1 || channels != 1 || rate != SAMPLE_RATE ||
                        bits != 16 || align != 2 || byteRate != (long) SAMPLE_RATE * 2)
                    throw new IOException("UNSUPPORTED_PCM_FORMAT");
            }
            if (tag(b, cursor, "data")) {
                if (++dataCount != 1 || (size & 1L) != 0)
                    throw new IOException("DUPLICATE_OR_ODD_DATA");
                dataOffset = (int) payload;
                dataBytes = (int) size;
            }
            cursor = (int) paddedEnd;
        }
        if (cursor != b.length || fmtCount != 1 || dataCount != 1)
            throw new IOException("WAV_INCOMPLETE");
        int samples = dataBytes / 2;
        if (samples < SAMPLE_RATE * MIN_SECONDS ||
                samples > SAMPLE_RATE * MAX_SECONDS)
            throw new IOException("WAV_DURATION_OUT_OF_RANGE");
        short[] pcm = new short[samples];
        for (int i = 0, p = dataOffset; i < samples; i++, p += 2) {
            pcm[i] = (short) u16(b, p);
        }
        return new Parsed(pcm, rate);
    }
}
