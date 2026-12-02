/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Local report byte custody. Not a signature, timestamp authority or validation of science. */
final class StudyReportArchive {
    static final String MANIFEST="report-manifest.txt";
    static final String[] REPORTS={"contrasts.csv","repeatability.csv","temporal-lags.csv","recovery.csv",
        "residual.csv","recovery-contrasts.csv","recovery-repeatability.csv","temporal-coverage.csv"};
    static final String[] LABELS={"Contrastes por tomada","Repetibilidade entre blocos","Defasagens observacionais",
        "Recuperação pós-estímulo","Resíduos entre tomadas","Recuperação vs controles","Repetibilidade da recuperação","Cobertura dos sensores"};
    static final long MAX_BYTES=8L*1024*1024;
    private static final String HEADER="schema=rafaelia.study-report-manifest/v1;claim_allowed=false";
    static final class Digest {
        final long bytes;final String sha;
        Digest(long b,String s){bytes=b;sha=s;}
        boolean same(Digest other){return other!=null&&bytes==other.bytes&&sha.equals(other.sha);}
    }
    static Digest digest(InputStream in,OutputStream copy)throws IOException{
        if(in==null)throw new IOException("input unavailable");
        LowSha256 h=new LowSha256();byte[] buf=new byte[8192];long total=0;int n,zero=0;
        while((n=in.read(buf))!=-1){
            if(n==0){if(++zero>8)throw new IOException("stream stalled");continue;}zero=0;
            if(total+n>MAX_BYTES)throw new IOException("report size limit");
            h.update(buf,0,n);if(copy!=null)copy.write(buf,0,n);total+=n;
        }
        StringBuilder hex=new StringBuilder(64);for(byte b:h.finish()){int v=b&255;hex.append(Character.forDigit(v>>>4,16)).append(Character.forDigit(v&15,16));}
        return new Digest(total,hex.toString());
    }
    private static File child(File folder,String name)throws IOException{
        File f=new File(folder,name);
        if(!f.getCanonicalFile().getParentFile().equals(folder.getCanonicalFile())||!f.getCanonicalFile().getName().equals(name))
            throw new IOException("report path mismatch");
        return f;
    }
    private static Digest digestFile(File folder,String name)throws IOException{
        File f=child(folder,name);if(!f.isFile()||f.length()<=0||f.length()>MAX_BYTES)throw new IOException("report missing or size");
        try(InputStream in=new FileInputStream(f)){Digest d=digest(in,null);if(d.bytes!=f.length())throw new IOException("report size changed");return d;}
    }
    static void seal(File folder)throws IOException{
        StringBuilder b=new StringBuilder(HEADER).append('\n');long total=0;
        for(String name:REPORTS){Digest d=digestFile(folder,name);total+=d.bytes;if(total>MAX_BYTES)throw new IOException("bundle size limit");b.append(name).append(',').append(d.bytes).append(',').append(d.sha).append('\n');}
        File manifest=child(folder,MANIFEST);
        if(!manifest.createNewFile())throw new IOException("manifest already exists");
        try(FileOutputStream out=new FileOutputStream(manifest)){out.write(b.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        verify(folder);
    }
    static Digest[] verify(File folder)throws IOException{
        File manifest=child(folder,MANIFEST);if(!manifest.isFile()||manifest.length()>4096||manifest.length()==0)throw new IOException("manifest absent or invalid");
        Digest[] result=new Digest[REPORTS.length];long total=0;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(manifest),StandardCharsets.UTF_8))){
            if(!HEADER.equals(in.readLine()))throw new IOException("manifest schema");
            for(int i=0;i<REPORTS.length;i++){
                String line=in.readLine();if(line==null)throw new IOException("manifest incomplete");
                String[] f=line.split(",",-1);
                if(f.length!=3||!REPORTS[i].equals(f[0])||!f[1].matches("[1-9][0-9]{0,7}")||!f[2].matches("[0-9a-f]{64}"))throw new IOException("manifest row");
                long bytes=Long.parseLong(f[1]);total+=bytes;if(total>MAX_BYTES)throw new IOException("bundle size limit");
                result[i]=new Digest(bytes,f[2]);
                if(!result[i].same(digestFile(folder,REPORTS[i])))throw new IOException("report bytes mismatch "+REPORTS[i]);
            }
            if(in.readLine()!=null)throw new IOException("manifest extra rows");
        }return result;
    }
    static File[] recent(File root){
        File[] all=root.listFiles(f->f.isDirectory()&&f.getName().startsWith("controlled-wave-")&&new File(f,MANIFEST).isFile());
        if(all==null)return new File[0];
        Arrays.sort(all,(x,y)->{int c=Long.compare(y.lastModified(),x.lastModified());return c!=0?c:y.getName().compareTo(x.getName());});
        return Arrays.copyOf(all,Math.min(20,all.length));
    }
}
