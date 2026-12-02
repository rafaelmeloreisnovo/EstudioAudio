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
    static final String[] PROVENANCE={"plan.txt","study-state.txt","phase-ledger.csv","invalid-context.txt"};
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
    private static String[] entries(){String[] names=Arrays.copyOf(REPORTS,REPORTS.length+PROVENANCE.length);System.arraycopy(PROVENANCE,0,names,REPORTS.length,PROVENANCE.length);return names;}
    static void seal(File folder)throws IOException{
        StringBuilder b=new StringBuilder(HEADER).append('\n');long total=0;
        for(String name:entries()){Digest d=digestFile(folder,name);total+=d.bytes;if(total>MAX_BYTES)throw new IOException("bundle size limit");b.append(name).append(',').append(d.bytes).append(',').append(d.sha).append('\n');}
        File manifest=child(folder,MANIFEST);
        if(!manifest.createNewFile())throw new IOException("manifest already exists");
        try(FileOutputStream out=new FileOutputStream(manifest)){out.write(b.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        verify(folder);
    }
    static Digest[] verify(File folder)throws IOException{
        File manifest=child(folder,MANIFEST);if(!manifest.isFile()||manifest.length()>4096||manifest.length()==0)throw new IOException("manifest absent or invalid");
        String[] names=entries();Digest[] result=new Digest[REPORTS.length];long total=0;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(manifest),StandardCharsets.UTF_8))){
            if(!HEADER.equals(in.readLine()))throw new IOException("manifest schema");
            for(int i=0;i<names.length;i++){
                String line=in.readLine();if(line==null)throw new IOException("manifest incomplete");
                String[] f=line.split(",",-1);
                if(f.length!=3||!names[i].equals(f[0])||!f[1].matches("[1-9][0-9]{0,7}")||!f[2].matches("[0-9a-f]{64}"))throw new IOException("manifest row");
                long bytes=Long.parseLong(f[1]);total+=bytes;if(total>MAX_BYTES)throw new IOException("bundle size limit");
                Digest expected=new Digest(bytes,f[2]);
                if(!expected.same(digestFile(folder,names[i])))throw new IOException("report bytes mismatch "+names[i]);
                if(i<result.length)result[i]=expected;
            }
            if(in.readLine()!=null)throw new IOException("manifest extra rows");
        }return result;
    }
    /** New private receipt per export; never store the external URI. */
    static File recordExport(File folder,int index,String state,Digest expected,Digest actual)throws IOException{
        if(index<0||index>=REPORTS.length||!state.matches("[A-Z_]+"))throw new IOException("export receipt fields");
        File target=File.createTempFile("export-receipt-", ".txt",folder);
        String text="schema=rafaelia.study-export/v1\nlocal_epoch_ms="+System.currentTimeMillis()+"\nreport="+REPORTS[index]+
            "\nstate="+state+"\nexpected_bytes="+(expected==null?"TOKEN_VAZIO":Long.toString(expected.bytes))+
            "\nexpected_sha256="+(expected==null?"TOKEN_VAZIO":expected.sha)+"\nreadback_bytes="+(actual==null?"TOKEN_VAZIO":Long.toString(actual.bytes))+
            "\nreadback_sha256="+(actual==null?"TOKEN_VAZIO":actual.sha)+"\nclaim_allowed=false\n";
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        try(FileOutputStream out=new FileOutputStream(target)){out.write(bytes);out.getFD().sync();}
        if(!Arrays.equals(bytes,Files.readAllBytes(target.toPath())))throw new IOException("receipt readback mismatch");
        return target;
    }
    static File[] recent(File root){
        File[] all=root.listFiles(f->f.isDirectory()&&f.getName().startsWith("controlled-wave-")&&new File(f,MANIFEST).isFile());
        if(all==null)return new File[0];
        Arrays.sort(all,(x,y)->{int c=Long.compare(y.lastModified(),x.lastModified());return c!=0?c:y.getName().compareTo(x.getName());});
        return Arrays.copyOf(all,Math.min(20,all.length));
    }
}
