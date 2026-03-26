interface NexuCertificate {
  [key: string]: unknown;
}

interface NexuSignResult {
  signatureBase64: string;
  certificateBase64?: string;
}

declare global {
  interface Window {
    nexu_get_certificates?: (
      onSuccess: (result: unknown) => void,
      onError: (error: unknown) => void
    ) => void;
    nexu_sign_with_token_infos?: (
      tokenId: string,
      keyId: string,
      hashToSignBase64: string,
      digestAlgorithm: string,
      onSuccess: (result: unknown) => void,
      onError: (error: unknown) => void
    ) => void;
    nexu_sign?: (
      hashToSignBase64: string,
      digestAlgorithm: string,
      onSuccess: (result: unknown) => void,
      onError: (error: unknown) => void
    ) => void;
  }
}

export class NexuSigningService {
  private readonly nexuScriptUrl = this.resolveNexuScriptUrl();

  async signHash(hashToSignBase64: string, digestAlgorithm = 'SHA-256'): Promise<NexuSignResult> {
    await this.ensureBridgeLoaded();

    const selectedCertificate = await this.getCertificateFromToken();
    const signatureResult = await this.signWithToken(selectedCertificate, hashToSignBase64, digestAlgorithm);
    return signatureResult;
  }

  private async ensureBridgeLoaded(): Promise<void> {
    if (window.nexu_get_certificates && (window.nexu_sign_with_token_infos || window.nexu_sign)) {
      return;
    }

    await this.injectScript(this.nexuScriptUrl);

    if (!window.nexu_get_certificates || (!window.nexu_sign_with_token_infos && !window.nexu_sign)) {
      throw new Error(
        `NexU bridge is not available. Install NexU and provide a compatible nexu.js bridge script at ${this.nexuScriptUrl}.`
      );
    }
  }

  private injectScript(src: string): Promise<void> {
    return new Promise((resolve, reject) => {
      const existing = document.querySelector(`script[data-nexu-bridge="${src}"]`);
      if (existing) {
        resolve();
        return;
      }

      const script = document.createElement('script');
      script.src = src;
      script.async = true;
      script.dataset.nexuBridge = src;
      script.onload = () => resolve();
      script.onerror = () => reject(new Error(`Unable to load NexU bridge script from ${src}`));
      document.head.appendChild(script);
    });
  }

  private resolveNexuScriptUrl(): string {
    const baseUrl = import.meta.env.BASE_URL || '/';
    const normalizedBaseUrl = baseUrl.endsWith('/') ? baseUrl : `${baseUrl}/`;

    return new URL('nexu.js', window.location.origin + normalizedBaseUrl).toString();
  }

  private getCertificateFromToken(): Promise<NexuCertificate> {
    return new Promise((resolve, reject) => {
      if (!window.nexu_get_certificates) {
        reject(new Error('nexu_get_certificates is not available'));
        return;
      }

      window.nexu_get_certificates(
        (result) => {
          const certificate = this.pickCertificate(result);
          if (!certificate) {
            reject(new Error('No certificates returned by NexU token'));
            return;
          }
          resolve(certificate);
        },
        (error) => reject(new Error(this.stringifyError(error, 'Unable to access certificates from NexU')))
      );
    });
  }

  private signWithToken(certificate: NexuCertificate, hashToSignBase64: string, digestAlgorithm: string): Promise<NexuSignResult> {
    return new Promise((resolve, reject) => {
      const tokenInfo = this.extractTokenInfo(certificate);

      const handleSuccess = (result: unknown) => {
        const normalized = this.normalizeSignResult(result, certificate);
        if (!normalized.signatureBase64) {
          reject(new Error('NexU returned an empty signature payload'));
          return;
        }
        resolve(normalized);
      };

      const handleError = (error: unknown) => reject(new Error(this.stringifyError(error, 'NexU token signing failed')));

      if (tokenInfo && window.nexu_sign_with_token_infos) {
        window.nexu_sign_with_token_infos(
          tokenInfo.tokenId,
          tokenInfo.keyId,
          hashToSignBase64,
          digestAlgorithm,
          handleSuccess,
          handleError
        );
        return;
      }

      if (window.nexu_sign) {
        window.nexu_sign(hashToSignBase64, digestAlgorithm, handleSuccess, handleError);
        return;
      }

      reject(new Error('No compatible NexU sign function is available'));
    });
  }

  private extractTokenInfo(certificate: NexuCertificate): { tokenId: string; keyId: string } | null {
    const tokenIdObject = certificate.tokenId;
    const tokenId =
      this.readString((tokenIdObject as Record<string, unknown> | undefined)?.id) ??
      this.readString(certificate.tokenId) ??
      this.readString(certificate.token);
    const keyId =
      this.readString(certificate.keyId) ??
      this.readString(certificate.id);

    if (!tokenId || !keyId) {
      return null;
    }

    return { tokenId, keyId };
  }

  private pickCertificate(result: unknown): NexuCertificate | null {
    if (Array.isArray(result) && result.length > 0 && typeof result[0] === 'object' && result[0] !== null) {
      return result[0] as NexuCertificate;
    }

    if (typeof result === 'object' && result !== null) {
      const typedResult = result as Record<string, unknown>;
      const certificates = typedResult.certificates;
      if (Array.isArray(certificates) && certificates.length > 0 && typeof certificates[0] === 'object' && certificates[0] !== null) {
        return certificates[0] as NexuCertificate;
      }
      return typedResult as NexuCertificate;
    }

    return null;
  }

  private normalizeSignResult(result: unknown, certificate: NexuCertificate): NexuSignResult {
    if (typeof result === 'string') {
      return {
        signatureBase64: result,
        certificateBase64: this.extractCertificateBase64(certificate),
      };
    }

    if (typeof result === 'object' && result !== null) {
      const typedResult = result as Record<string, unknown>;
      const signatureValue =
        this.readString(typedResult.signatureBase64) ??
        this.readString(typedResult.signature) ??
        this.readString(typedResult.value);

      return {
        signatureBase64: signatureValue ?? '',
        certificateBase64:
          this.readString(typedResult.certificateBase64) ??
          this.extractCertificateBase64(certificate),
      };
    }

    return {
      signatureBase64: '',
      certificateBase64: this.extractCertificateBase64(certificate),
    };
  }

  private extractCertificateBase64(certificate: NexuCertificate): string | undefined {
    const cert = this.readString(certificate.certificateBase64) ?? this.readString(certificate.certificate);
    return cert;
  }

  private stringifyError(error: unknown, fallback: string): string {
    if (typeof error === 'string') {
      return error;
    }

    if (typeof error === 'object' && error !== null) {
      const message = this.readString((error as Record<string, unknown>).message);
      if (message) {
        return message;
      }
      return JSON.stringify(error);
    }

    return fallback;
  }

  private readString(value: unknown): string | undefined {
    if (typeof value !== 'string') {
      return undefined;
    }
    const trimmed = value.trim();
    return trimmed.length > 0 ? trimmed : undefined;
  }
}
