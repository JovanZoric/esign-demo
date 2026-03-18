package com.esign.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinalizeSignatureRequest {
    private String sessionId;
    private String signatureBase64;
    private String signerName;
    private String reason;
    private String certificateBase64;
    private List<String> certificateChainBase64;
}
