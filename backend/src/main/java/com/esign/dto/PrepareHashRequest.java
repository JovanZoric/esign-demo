package com.esign.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrepareHashRequest {
    private String signerName;
    private String reason;
    @Builder.Default
    private String hashAlgorithm = "SHA-256";
}
