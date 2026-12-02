/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
final class StudyReportArchiveTest {
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("study-archive-").toFile();
        try{
            for(String name:StudyReportArchive.REPORTS)Files.write(new File(dir,name).toPath(),"abc".getBytes(StandardCharsets.UTF_8));
            for(String name:StudyReportArchive.PROVENANCE)Files.write(new File(dir,name).toPath(),"meta".getBytes(StandardCharsets.UTF_8));
            StudyReportArchive.seal(dir);
            StudyReportArchive.Digest[] d=StudyReportArchive.verify(dir);
            if(d.length!=8||d[0].bytes!=3||!d[0].sha.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))throw new AssertionError("digest");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            if(!d[0].same(StudyReportArchive.digest(new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)),out))||!out.toString("UTF-8").equals("abc"))throw new AssertionError("copy");
            File f=new File(dir,StudyReportArchive.REPORTS[1]);Files.write(f.toPath(),"abd".getBytes(StandardCharsets.UTF_8));
            reject(dir);Files.write(f.toPath(),"abc".getBytes(StandardCharsets.UTF_8));
            File manifest=new File(dir,StudyReportArchive.MANIFEST);byte[] original=Files.readAllBytes(manifest.toPath());
            Files.write(manifest.toPath(),new String(original,StandardCharsets.UTF_8).replace("contrasts.csv,","../contrasts.csv,").getBytes(StandardCharsets.UTF_8));reject(dir);
            Files.write(manifest.toPath(),original);if(!f.delete())throw new AssertionError("fixture");reject(dir);
            Files.write(f.toPath(),"abc".getBytes(StandardCharsets.UTF_8));StudyReportArchive.verify(dir);
            File state=new File(dir,"study-state.txt");Files.write(state.toPath(),"tamper".getBytes(StandardCharsets.UTF_8));reject(dir);
            Files.write(state.toPath(),"meta".getBytes(StandardCharsets.UTF_8));StudyReportArchive.verify(dir);
            File receipt=StudyReportArchive.recordExport(dir,0,"EXPORT_READBACK_MATCH",d[0],d[0]);
            if(!new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.UTF_8).contains("readback_sha256="+d[0].sha))throw new AssertionError("receipt");
            boolean duplicate=false;try{StudyReportArchive.seal(dir);}catch(IOException e){duplicate=true;}if(!duplicate)throw new AssertionError("overwrite");
            System.out.println("STUDY_REPORT_ARCHIVE_HOST=PASS_SCOPED");
        }finally{File[] files=dir.listFiles();if(files!=null)for(File file:files)file.delete();dir.delete();}
    }
    private static void reject(File dir)throws Exception{
        boolean failed=false;try{StudyReportArchive.verify(dir);}catch(IOException e){failed=true;}if(!failed)throw new AssertionError("invalid accepted");
    }
}
