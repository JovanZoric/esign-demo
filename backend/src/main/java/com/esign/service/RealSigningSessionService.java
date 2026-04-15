package com.esign.service;

import com.esign.dto.PrepareHashResponse;
import jakarta.annotation.PreDestroy;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.ExternalSigningSupport;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Calendar;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class RealSigningSessionService {

    private final Map<String, SigningSession> sessions = new ConcurrentHashMap<>();

    @Value("${app.signature.session-ttl-seconds:180}")
    private long sessionTtlSeconds;

    public PrepareHashResponse createSession(
            Long documentId,
            byte[] pdfBytes,
            int signatureCount,
            int requiredSignatures,
            String signerName,
            String reason,
            String hashAlgorithm
    ) {
        cleanupExpiredSessions();

        try {
            String normalizedHashAlgorithm = normalizeHashAlgorithm(hashAlgorithm);
            PDDocument document = Loader.loadPDF(pdfBytes);

            PDSignature signature = new PDSignature();
            signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
            signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
            signature.setName((signerName == null || signerName.isBlank()) ? "NexU Signer" : signerName.trim());
            signature.setReason((reason == null || reason.isBlank()) ? "Real smart-card signature via NexU" : reason.trim());
            signature.setSignDate(Calendar.getInstance());

            document.addSignature(signature);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ExternalSigningSupport externalSigning = document.saveIncrementalForExternalSigning(output);

            byte[] bytesToSign;
            try (InputStream content = externalSigning.getContent()) {
                bytesToSign = content.readAllBytes();
            }

            byte[] digest = MessageDigest.getInstance(normalizedHashAlgorithm).digest(bytesToSign);

            String sessionId = UUID.randomUUID().toString();
            LocalDateTime expiresAt = LocalDateTime.now().plusSeconds(sessionTtlSeconds);

            SigningSession session = SigningSession.builder()
                    .documentId(documentId)
                    .sessionId(sessionId)
                    .document(document)
                    .output(output)
                    .externalSigning(externalSigning)
                    .hashAlgorithm(normalizedHashAlgorithm)
                    .hashToSign(Base64.getEncoder().encodeToString(digest))
                    .createdAt(LocalDateTime.now())
                    .expiresAt(expiresAt)
                    .build();

            sessions.put(sessionId, session);

            return PrepareHashResponse.builder()
                    .documentId(documentId)
                    .sessionId(sessionId)
                    .hashAlgorithm(normalizedHashAlgorithm)
                    .hashToSignBase64(session.getHashToSign())
                    .signatureCount(signatureCount)
                    .requiredSignatures(requiredSignatures)
                    .expiresAt(expiresAt)
                    .build();
        } catch (Exception ex) {
            throw new RuntimeException("Failed to prepare PDF for external signing", ex);
        }
    }

    public byte[] finalizeSession(Long documentId, String sessionId, String signatureBase64) {
        cleanupExpiredSessions();

        SigningSession session = sessions.remove(sessionId);
        if (session == null) {
            throw new IllegalArgumentException("Signing session not found or expired");
        }

        if (!session.getDocumentId().equals(documentId)) {
            closeQuietly(session);
            throw new IllegalArgumentException("Signing session does not belong to this document");
        }

        if (LocalDateTime.now().isAfter(session.getExpiresAt())) {
            closeQuietly(session);
            throw new IllegalArgumentException("Signing session expired");
        }

        try {
            byte[] cmsSignature = Base64.getDecoder().decode(signatureBase64);
            session.getExternalSigning().setSignature(cmsSignature);
            session.getDocument().close();
            return session.getOutput().toByteArray();
        } catch (Exception ex) {
            closeQuietly(session);
            throw new RuntimeException("Failed to finalize signed PDF", ex);
        }
    }

    private void cleanupExpiredSessions() {
        LocalDateTime now = LocalDateTime.now();
        sessions.entrySet().removeIf(entry -> {
            SigningSession session = entry.getValue();
            if (now.isAfter(session.getExpiresAt())) {
                closeQuietly(session);
                return true;
            }
            return false;
        });
    }

    private String normalizeHashAlgorithm(String hashAlgorithm) {
        if (hashAlgorithm == null || hashAlgorithm.isBlank()) {
            return "SHA-256";
        }

        String normalized = hashAlgorithm.trim().toUpperCase();
        if ("SHA256".equals(normalized) || "SHA-256".equals(normalized)) {
            return "SHA-256";
        }
        if ("SHA512".equals(normalized) || "SHA-512".equals(normalized)) {
            return "SHA-512";
        }
        throw new IllegalArgumentException("Unsupported hash algorithm: " + hashAlgorithm);
    }

    private void closeQuietly(SigningSession session) {
        try {
            session.getDocument().close();
        } catch (Exception ignored) {
            // Best effort cleanup
        }
    }

    @PreDestroy
    public void dispose() {
        sessions.values().forEach(this::closeQuietly);
        sessions.clear();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    private static class SigningSession {
        private Long documentId;
        private String sessionId;
        private PDDocument document;
        private ByteArrayOutputStream output;
        private ExternalSigningSupport externalSigning;
        private String hashAlgorithm;
        private String hashToSign;
        private LocalDateTime createdAt;
        private LocalDateTime expiresAt;
    }
}
