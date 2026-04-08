const NEXU_BASE_URL = 'https://localhost:9889/rest/mup';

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

export async function checkNexuStatus(): Promise<boolean> {
  try {
    const response = await fetch(`${NEXU_BASE_URL}/status`, {
      method: 'GET',
      mode: 'cors',
      headers: {
        'Sec-Fetch-Dest': 'empty',
        'Sec-Fetch-Mode': 'cors',
        'Sec-Fetch-Site': 'cross-site',
      },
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
      'Sec-Fetch-Dest': 'empty',
      'Sec-Fetch-Mode': 'cors',
      'Sec-Fetch-Site': 'cross-site',
    },
    body: JSON.stringify(body),
  });

  if (!response.ok) {
    const text = await response.text().catch(() => '');
    throw new Error(`NexU sign-with-phrase failed (${response.status}): ${text}`);
  }

  const json = await response.json();

  // encodedResponse=true → signed document comes back as base64 string
  const signedBase64: string =
    json.signedDocumentData ?? json.documentData ?? json.data ?? '';

  if (!signedBase64) {
    throw new Error('NexU response did not contain a signed document payload');
  }

  const binaryString = atob(signedBase64);
  const bytes = new Uint8Array(binaryString.length);
  for (let i = 0; i < binaryString.length; i++) {
    bytes[i] = binaryString.charCodeAt(i);
  }
  return bytes;
}
