/* SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1 */
package io.rafaelia.audiostudio;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;

final class InstrumentEvidenceIndexTest {
    private static void check(boolean b) { if (!b) throw new AssertionError(); }
    private static String hex(byte[] x) {
        StringBuilder s = new StringBuilder();
        for (byte b : x) s.append(String.format("%02x", b & 255));
        return s.toString();
    }
    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        RfaStoredZip zip = new RfaStoredZip(out);
        InstrumentEvidenceIndex index = new InstrumentEvidenceIndex();
        byte[] bytes = "abc".getBytes(StandardCharsets.UTF_8);
        index.add(zip, "10_samples.csv", bytes);
        try { index.add(zip, "10_samples.csv", bytes); throw new AssertionError("duplicate"); }
        catch (IOException expected) { }
        index.add(zip, "22_audit_queue.csv", new byte[0]);
        index.finish(zip);
        try { index.add(zip, "late", bytes); throw new AssertionError("late"); }
        catch (IOException expected) { }
        zip.finish();
        StringBuilder expected = new StringBuilder();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
            ZipEntry e;
            int entries = 0;
            while ((e = in.getNextEntry()) != null) {
                byte[] content = in.readAllBytes();
                if (e.getName().equals("99_sha256.txt")) {
                    check(new String(content, StandardCharsets.US_ASCII).equals(expected.toString()));
                    check(entries == 2);
                } else {
                    expected.append(hex(MessageDigest.getInstance("SHA-256").digest(content)))
                            .append("  ").append(e.getName()).append('\n');
                }
                ++entries;
            }
            check(entries == 3);
        }
        System.out.println("INSTRUMENT_EVIDENCE_INDEX=PASS_HOST");
    }
}
