/*
 * Copyright (c) 2026 Rafael Melo Reis.
 * SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1
 */
package io.rafaelia.audiostudio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Evidence member digest index; not a signature, not proof of sensor truth. */
final class InstrumentEvidenceIndex {
    private final StringBuilder rows = new StringBuilder();
    private int count;
    private boolean finished;
    void add(RfaStoredZip zip, String path, byte[] bytes) throws IOException {
        if (finished || count >= RfaStoredZip.MAX_ENTRIES - 1
                || "99_sha256.txt".equals(path)) throw new IOException("evidence_index_limit");
        // ZIP validates path, entry size, duplicates and total size before accepting.
        zip.add(path, bytes);
        LowSha256 sha = new LowSha256();
        sha.update(bytes, 0, bytes.length);
        for (byte b : sha.finish()) {
            int v = b & 255;
            rows.append("0123456789abcdef".charAt(v >>> 4));
            rows.append("0123456789abcdef".charAt(v & 15));
        }
        rows.append("  ").append(path).append('\n');
        ++count;
    }
    void finish(RfaStoredZip zip) throws IOException {
        if (finished) throw new IOException("evidence_index_finished");
        zip.add("99_sha256.txt", rows.toString().getBytes(StandardCharsets.US_ASCII));
        finished = true;
    }
}
