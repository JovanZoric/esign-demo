package com.esign.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrepareHashResponse {
    private Long documentId;
    private String sessionId;
    private String hashAlgorithm;
    private String hashToSignBase64;
    private Integer signatureCount;
    private Integer requiredSignatures;
    private LocalDateTime expiresAt;
}
