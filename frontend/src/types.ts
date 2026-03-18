export interface DocumentDTO {
  id: number;
  filename: string;
  uploadDate: string;
  isSigned: boolean;
  requiredSignatures: number;
  signatureCount: number;
  isPartiallySigned: boolean;
  signedDate?: string;
  signerName?: string;
  signerCertificateIssuer?: string;
  certificateSerialNumber?: string;
  signatureAlgorithm?: string;
  isQecCertificate?: boolean;
  isDemoSignature?: boolean;
  certificatePolicies?: string;
  verificationStatus?: string;
  ocspStatus?: string;
  ocspResponder?: string;
  ocspMessage?: string;
  fileSize: number;
}

export interface SignatureInfo {
  isSigned: boolean;
  requiredSignatures?: number;
  signatureCount?: number;
  isPartiallySigned?: boolean;
  signerName?: string;
  signerCertificateIssuer?: string;
  certificateSerialNumber?: string;
  signatureAlgorithm?: string;
  signDate?: string;
  isQecCertificate?: boolean;
  certificatePolicies?: string;
  isValid?: boolean;
  isDemoSignature?: boolean;
  verificationStatus?: string;
  ocspStatus?: string;
  ocspResponder?: string;
  ocspMessage?: string;
  errorMessage?: string;
}

export interface PrepareHashRequest {
  signerName?: string;
  reason?: string;
  hashAlgorithm?: 'SHA-256' | 'SHA-512';
}

export interface PrepareHashResponse {
  documentId: number;
  sessionId: string;
  hashAlgorithm: string;
  hashToSignBase64: string;
  signatureCount: number;
  requiredSignatures: number;
  expiresAt: string;
}

export interface FinalizeSignatureRequest {
  sessionId: string;
  signatureBase64: string;
  signerName?: string;
  reason?: string;
  certificateBase64?: string;
  certificateChainBase64?: string[];
}
