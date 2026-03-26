package com.esign.service;

import lombok.Builder;
import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.HttpURLConnection;
import java.net.URL;

@Service
public class OcspValidationService {

    @Value("${app.signature.ocsp-enabled:true}")
    private boolean ocspEnabled;

    @Value("${app.signature.ocsp-url:https://ocsp.mup.gov.rs}")
    private String ocspUrl;

    @Value("${app.signature.ocsp-timeout-ms:2500}")
    private int timeoutMs;

    public OcspResult performSoftCheck() {
        if (!ocspEnabled) {
            return OcspResult.builder()
                    .status("OFFLINE")
                    .responder(ocspUrl)
                    .message("OCSP check disabled (offline mode)")
                    .build();
        }

        HttpURLConnection connection = null;
        try {
            URL url = new URL(ocspUrl);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestMethod("HEAD");
            int responseCode = connection.getResponseCode();

            if (responseCode >= 200 && responseCode < 500) {
                return OcspResult.builder()
                        .status("REACHABLE")
                        .responder(ocspUrl)
                        .message("OCSP endpoint reachable")
                        .build();
            }

            return OcspResult.builder()
                    .status("WARNING")
                    .responder(ocspUrl)
                    .message("OCSP endpoint returned unexpected HTTP " + responseCode)
                    .build();
        } catch (Exception ex) {
            return OcspResult.builder()
                    .status("WARNING")
                    .responder(ocspUrl)
                    .message("OCSP soft-check failed: " + ex.getMessage())
                    .build();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    @Data
    @Builder
    public static class OcspResult {
        private String status;
        private String responder;
        private String message;
    }
}
