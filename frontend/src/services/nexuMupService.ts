function resolveNexuBaseUrl(): string {
  const configured = import.meta.env.VITE_NEXU_BASE_URL?.trim();

  if (!configured) {
    throw new Error('[NexU] Missing VITE_NEXU_BASE_URL. Define it in frontend/.env.development.');
  }

  let parsed: URL;
  try {
    parsed = new URL(configured);
  } catch {
    throw new Error(`[NexU] Invalid VITE_NEXU_BASE_URL: "${configured}"`);
  }

  if (!['http:', 'https:'].includes(parsed.protocol)) {
    throw new Error('[NexU] VITE_NEXU_BASE_URL must use http/https.');
  }

  if (parsed.pathname.startsWith('/api')) {
    console.warn('[NexU] VITE_NEXU_BASE_URL points to /api and may be proxy-routed. Use direct NexU endpoint.');
  }

  return parsed.toString().replace(/\/$/, '');
}

const NEXU_BASE_URL = resolveNexuBaseUrl();

export type NexuStatus = 'checking' | 'available' | 'unavailable';

export interface SignWithPhraseRequest {
  attachedResponse: false;
  autoSignatureLocation: true;
  documentData: string;
  documentName: string;
  documentOriginalUrl: '';
  encodedResponse: true;
  errorRedirectUrl: '';
  signatureParameters: null;
  phrase: string;
}

export interface SignWithPhraseResponse {
  success: boolean;
  signedContentDigest: string;
  signedContent: string;
}

export async function checkNexuStatus(): Promise<boolean> {
  try {
    const response = await fetch(`${NEXU_BASE_URL}/status`, {
      method: 'GET',
      mode: 'cors'
    });
    return response.ok;
  } catch {
    return false;
  }
}

export async function signWithPhrase(
  documentData: string,
  documentName: string,
): Promise<Uint8Array> {
  const body: SignWithPhraseRequest = {
    attachedResponse: false,
    autoSignatureLocation: true,
    documentData,
    documentName,
    documentOriginalUrl: '',
    encodedResponse: true,
    errorRedirectUrl: '',
    signatureParameters: null,
    phrase: '!!!111!!!',
  };

  const response = await fetch(`${NEXU_BASE_URL}/sign-with-phrase`, {
    method: 'POST',
    cache: 'no-cache',
    mode: 'cors',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(body),
  });

  if (!response.ok) {
    const text = await response.text().catch(() => '');
    throw new Error(`NexU sign-with-phrase failed (${response.status}): ${text}`);
  }

  const json: SignWithPhraseResponse = await response.json();

  if (!json.success) {
    throw new Error('NexU sign-with-phrase returned success=false');
  }

  if (!json.signedContent) {
    throw new Error('NexU response did not contain a signed document payload');
  }

  const binaryString = atob(json.signedContent);
  const bytes = new Uint8Array(binaryString.length);
  for (let i = 0; i < binaryString.length; i++) {
    bytes[i] = binaryString.charCodeAt(i);
  }
  return bytes;
}
