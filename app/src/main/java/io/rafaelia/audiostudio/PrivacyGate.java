/*
 * Copyright (c) 2026 Rafael Melo Reis.
 * SPDX-License-Identifier: LicenseRef-RAFCODE-Research-Commercial-0.1
 * Research/evaluation use: see LICENSE_RESEARCH_COMMERCIAL.md.
 * Commercial use requires a separate written agreement with the rights holder.
 *
 * Deterministic privacy preflight. This is not an anonymizer, medical device,
 * diagnostic model, or substitute for legal/clinical review.
 */
package io.rafaelia.audiostudio;

import java.util.Locale;

/**
 * Fail-closed policy boundary for future report/AI integrations.
 *
 * The V2 activity has no external-report path. Any future integration must call
 * this gate before sending data outside the local process.
 */
final class PrivacyGate {
    enum Decision {
        ALLOW_LOCAL_AGGREGATE,
        REDACT_REQUIRED,
        MEDICAL_REVIEW_REQUIRED,
        BLOCKED_HIGH_RISK
    }

    private PrivacyGate() {}

    static Decision beforeExternalAnalysis(
            boolean rawAudio,
            boolean rawGeneticData,
            boolean rawMedicalImage,
            boolean directIdentifiers,
            boolean voiceOrFaceTemplate,
            boolean locationData,
            boolean diagnosticClaim) {
        if (rawAudio || rawGeneticData || voiceOrFaceTemplate
                || directIdentifiers || locationData) {
            return Decision.BLOCKED_HIGH_RISK;
        }
        if (rawMedicalImage || diagnosticClaim) {
            return Decision.MEDICAL_REVIEW_REQUIRED;
        }
        return Decision.ALLOW_LOCAL_AGGREGATE;
    }

    /**
     * Conservative text preflight for a future AI/report boundary.
     * Heuristics are not proof of anonymization; uncertain input must be blocked.
     */
    static Decision inspectText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return Decision.REDACT_REQUIRED;
        }
        String value = text.toLowerCase(Locale.ROOT);
        if (containsAny(value,
                "cpf", "rg ", "nome completo", "endereço", "telefone",
                "e-mail", "email", "qr code", "qr-code", "código do laudo",
                "numero do laudo", "número do laudo", "data de nascimento",
                "whatsapp", "latitude", "longitude", "placa")) {
            return Decision.BLOCKED_HIGH_RISK;
        }
        if (containsAny(value,
                "genoma", "dado genético", "dado genetico", "biometria",
                "voz", "timbre", "rosto", "face", "tomografia", "radiografia",
                "fratura", "doença", "doenca", "diagnóstico", "diagnostico",
                "prognóstico", "prognostico", "tratamento")) {
            return Decision.MEDICAL_REVIEW_REQUIRED;
        }
        return Decision.ALLOW_LOCAL_AGGREGATE;
    }

    static String localOnlyBanner() {
        return "PRIVACY_GATE=LOCAL_ONLY\n"
                + "EXTERNAL_EXPORT=BLOCKED · RAW_AUDIO=RAM_ONLY\n"
                + "GENETIC_LINKING=BLOCKED · MEDICAL_CLAIM=REVIEW_REQUIRED";
    }

    private static boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) return true;
        }
        return false;
    }
}
