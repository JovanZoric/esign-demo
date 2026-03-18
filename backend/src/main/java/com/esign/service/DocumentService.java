package com.esign.service;

import com.esign.dto.DocumentDTO;
import com.esign.dto.FinalizeSignatureRequest;
import com.esign.dto.PrepareHashRequest;
import com.esign.dto.PrepareHashResponse;
import com.esign.dto.SignatureInfo;
import com.esign.model.Document;
import com.esign.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final FileStorageService fileStorageService;
    private final PdfSignatureVerificationService signatureVerificationService;
    private final RealSigningSessionService realSigningSessionService;
    private final OcspValidationService ocspValidationService;

    @Transactional
    public DocumentDTO uploadDocument(MultipartFile file, Integer requiredSignatures) {
        try {
            int normalizedRequiredSignatures = normalizeRequiredSignatures(requiredSignatures);

            // Store file
            String storedFilename = fileStorageService.store(file);

            // Create document entity
            Document document = Document.builder()
                    .filename(file.getOriginalFilename())
                    .filePath(storedFilename)
                    .uploadDate(LocalDateTime.now())
                    .isSigned(false)
                    .requiredSignatures(normalizedRequiredSignatures)
                    .signatureCount(0)
                    .isPartiallySigned(false)
                    .fileSize(file.getSize())
                    .build();

            // Check if PDF has existing signature
            byte[] fileBytes = file.getBytes();
            SignatureInfo signatureInfo = signatureVerificationService.verifyPdfSignature(fileBytes, normalizedRequiredSignatures);
            signatureInfo = applyOcspSoftCheck(signatureInfo);
            syncDocumentWithSignatureInfo(document, signatureInfo);

            document = documentRepository.save(document);
            log.info("Document uploaded: {} (ID: {})", file.getOriginalFilename(), document.getId());

            return toDTO(document);
        } catch (Exception e) {
            log.error("Error uploading document", e);
            throw new RuntimeException("Failed to upload document", e);
        }
    }

    @Transactional(readOnly = true)
    public DocumentDTO getDocumentMetadata(Long id) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Document not found: " + id));
        return toDTO(document);
    }

    @Transactional(readOnly = true)
    public byte[] getDocumentContent(Long id) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Document not found: " + id));
        return fileStorageService.readFileBytes(document.getFilePath());
    }

    @Transactional(readOnly = true)
    public List<DocumentDTO> getAllDocuments() {
        return documentRepository.findByOrderByUploadDateDesc().stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public SignatureInfo verifySignature(Long id) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Document not found: " + id));

        byte[] fileBytes = fileStorageService.readFileBytes(document.getFilePath());
        SignatureInfo signatureInfo = signatureVerificationService.verifyPdfSignature(fileBytes, document.getRequiredSignatures());
        signatureInfo = applyOcspSoftCheck(signatureInfo);

        // Update document with signature information
        syncDocumentWithSignatureInfo(document, signatureInfo);
        documentRepository.save(document);

        return signatureInfo;
    }

    @Transactional
    public DocumentDTO updateDocumentAfterSigning(Long id, MultipartFile signedFile) {
        try {
            Document document = documentRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("Document not found: " + id));

            // Delete old file
            fileStorageService.delete(document.getFilePath());

            // Store new signed file
            String storedFilename = fileStorageService.store(signedFile);
            document.setFilePath(storedFilename);
            document.setFileSize(signedFile.getSize());

            // Verify signature
            byte[] fileBytes = signedFile.getBytes();
            SignatureInfo signatureInfo = signatureVerificationService.verifyPdfSignature(fileBytes, document.getRequiredSignatures());
            signatureInfo = applyOcspSoftCheck(signatureInfo);
            syncDocumentWithSignatureInfo(document, signatureInfo);

            document = documentRepository.save(document);
            log.info("Document updated with signed version: {} (ID: {})", document.getFilename(), id);

            return toDTO(document);
        } catch (Exception e) {
            log.error("Error updating signed document", e);
            throw new RuntimeException("Failed to update signed document", e);
        }
    }

    @Transactional
    public void deleteDocument(Long id) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Document not found: " + id));

        fileStorageService.delete(document.getFilePath());
        documentRepository.delete(document);
        log.info("Document deleted: {} (ID: {})", document.getFilename(), id);
    }

    @Transactional
    public PrepareHashResponse prepareRealSignatureHash(Long id, PrepareHashRequest request) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Document not found: " + id));

        int requiredSignatures = normalizeRequiredSignatures(document.getRequiredSignatures());
        if (document.getSignatureCount() >= requiredSignatures) {
            throw new IllegalArgumentException("This document already has all required signatures");
        }

        byte[] pdfBytes = fileStorageService.readFileBytes(document.getFilePath());
        PrepareHashRequest effectiveRequest = request == null ? PrepareHashRequest.builder().build() : request;

        return realSigningSessionService.createSession(
                id,
                pdfBytes,
                Objects.requireNonNullElse(document.getSignatureCount(), 0),
                requiredSignatures,
                effectiveRequest.getSignerName(),
                effectiveRequest.getReason(),
                effectiveRequest.getHashAlgorithm()
        );
    }

    @Transactional
    public DocumentDTO finalizeRealSignature(Long id, FinalizeSignatureRequest request) {
        Document document = documentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Document not found: " + id));

        byte[] signedPdf = realSigningSessionService.finalizeSession(id, request.getSessionId(), request.getSignatureBase64());

        fileStorageService.overwrite(document.getFilePath(), signedPdf);
        document.setFileSize((long) signedPdf.length);

        SignatureInfo signatureInfo = signatureVerificationService.verifyPdfSignature(signedPdf, document.getRequiredSignatures());
        signatureInfo = applyOcspSoftCheck(signatureInfo);
        syncDocumentWithSignatureInfo(document, signatureInfo);

        document = documentRepository.save(document);
        log.info("REAL signature finalized for document {} (ID: {})", document.getFilename(), id);
        return toDTO(document);
    }

    private SignatureInfo applyOcspSoftCheck(SignatureInfo signatureInfo) {
        if (signatureInfo == null) {
            return null;
        }

        if (Boolean.TRUE.equals(signatureInfo.getIsDemoSignature())) {
            return signatureInfo.toBuilder()
                    .ocspStatus("NOT_APPLICABLE")
                    .ocspResponder(null)
                    .ocspMessage("OCSP is not applicable for DEMO signatures")
                    .build();
        }

        if (!Boolean.TRUE.equals(signatureInfo.getIsValid())) {
            return signatureInfo.toBuilder()
                    .ocspStatus("SKIPPED")
                    .ocspResponder(null)
                    .ocspMessage("OCSP check skipped because signature is not valid")
                    .build();
        }

        OcspValidationService.OcspResult ocsp = ocspValidationService.performSoftCheck();
        String updatedStatus = signatureInfo.getVerificationStatus();
        if ("WARNING".equalsIgnoreCase(ocsp.getStatus())) {
            String baseStatus = updatedStatus == null ? "Valid signature" : updatedStatus;
            updatedStatus = baseStatus + " (OCSP warning)";
        }

        return signatureInfo.toBuilder()
                .verificationStatus(updatedStatus)
                .ocspStatus(ocsp.getStatus())
                .ocspResponder(ocsp.getResponder())
                .ocspMessage(ocsp.getMessage())
                .build();
    }

    private void syncDocumentWithSignatureInfo(Document document, SignatureInfo signatureInfo) {
        int requiredSignatures = normalizeRequiredSignatures(
                Objects.requireNonNullElse(signatureInfo.getRequiredSignatures(), document.getRequiredSignatures())
        );
        int signatureCount = Math.max(0, Objects.requireNonNullElse(signatureInfo.getSignatureCount(), 0));
        boolean isSigned = Boolean.TRUE.equals(signatureInfo.getIsSigned()) && signatureCount >= requiredSignatures;
        boolean isPartiallySigned = signatureCount > 0 && signatureCount < requiredSignatures;

        document.setRequiredSignatures(requiredSignatures);
        document.setSignatureCount(signatureCount);
        document.setIsSigned(isSigned);
        document.setIsPartiallySigned(isPartiallySigned);
        document.setSignerName(signatureInfo.getSignerName());
        document.setSignerCertificateIssuer(signatureInfo.getSignerCertificateIssuer());
        document.setCertificateSerialNumber(signatureInfo.getCertificateSerialNumber());
        document.setSignatureAlgorithm(signatureInfo.getSignatureAlgorithm());
        document.setIsQecCertificate(signatureInfo.getIsQecCertificate());
        document.setIsDemoSignature(signatureInfo.getIsDemoSignature());
        document.setCertificatePolicies(signatureInfo.getCertificatePolicies());
        document.setVerificationStatus(signatureInfo.getVerificationStatus());
        document.setOcspStatus(signatureInfo.getOcspStatus());
        document.setOcspResponder(signatureInfo.getOcspResponder());
        document.setOcspMessage(signatureInfo.getOcspMessage());

        if (signatureInfo.getSignDate() != null) {
            try {
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
                document.setSignedDate(LocalDateTime.parse(signatureInfo.getSignDate(), formatter));
            } catch (Exception e) {
                log.warn("Could not parse sign date: {}", signatureInfo.getSignDate());
                document.setSignedDate(LocalDateTime.now());
            }
        } else if (signatureCount == 0) {
            document.setSignedDate(null);
        }
    }

    private int normalizeRequiredSignatures(Integer requiredSignatures) {
        if (requiredSignatures == null) {
            return 1;
        }
        if (requiredSignatures < 1 || requiredSignatures > 4) {
            throw new IllegalArgumentException("Required signatures must be between 1 and 4");
        }
        return requiredSignatures;
    }

    private DocumentDTO toDTO(Document document) {
        return DocumentDTO.builder()
                .id(document.getId())
                .filename(document.getFilename())
                .uploadDate(document.getUploadDate())
                .isSigned(document.getIsSigned())
                .requiredSignatures(document.getRequiredSignatures())
                .signatureCount(document.getSignatureCount())
                .isPartiallySigned(document.getIsPartiallySigned())
                .signedDate(document.getSignedDate())
                .signerName(document.getSignerName())
                .signerCertificateIssuer(document.getSignerCertificateIssuer())
                .certificateSerialNumber(document.getCertificateSerialNumber())
                .signatureAlgorithm(document.getSignatureAlgorithm())
                .isQecCertificate(document.getIsQecCertificate())
                .isDemoSignature(document.getIsDemoSignature())
                .certificatePolicies(document.getCertificatePolicies())
                .verificationStatus(document.getVerificationStatus())
                .ocspStatus(document.getOcspStatus())
                .ocspResponder(document.getOcspResponder())
                .ocspMessage(document.getOcspMessage())
                .fileSize(document.getFileSize())
                .build();
    }
}
