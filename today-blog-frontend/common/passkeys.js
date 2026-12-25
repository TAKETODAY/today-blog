const base = '/api/auth/passkeys';

function decode(value) {
  return Uint8Array.from(atob(value.replace(/-/g, '+').replace(/_/g, '/')), char => char.charCodeAt(0));
}

function encode(value) {
  let binary = '';
  for (const byte of new Uint8Array(value)) {
    binary += String.fromCharCode(byte);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function decodeDescriptor(credential) {
  return { ...credential, id: decode(credential.id) };
}

function envelope(credential) {
  return {
    id: credential.id,
    type: credential.type,
    clientExtensionResults: credential.getClientExtensionResults(),
  };
}

export function supportsPasskeys() {
  return window.isSecureContext && typeof window.PublicKeyCredential === 'function' && !!navigator.credentials;
}

export async function passkeyStatus(http) {
  const { data } = await http.get(`${base}/status`);
  if (typeof data?.enabled !== 'boolean') {
    throw new Error('Invalid Passkey status response');
  }
  return data;
}

export async function signInWithPasskey(http) {
  const result = await http.post(`${base}/login/options`);
  if (result.status === 204) {
    return null;
  }
  return (await http.post(`${base}/login`, await getPasskeyAssertion(result.data))).data;
}

export async function getPasskeyAssertion({ publicKey: options }, signal = undefined) {
  const credential = await navigator.credentials.get({
    ...(signal ? { signal } : {}),
    publicKey: {
      ...options,
      challenge: decode(options.challenge),
      allowCredentials: options.allowCredentials?.map(decodeDescriptor),
    },
  });
  if (!credential) {
    throw new DOMException('No credential selected', 'NotAllowedError');
  }
  const response = credential.response;
  return {
    ...envelope(credential),
    response: {
      clientDataJSON: encode(response.clientDataJSON),
      authenticatorData: encode(response.authenticatorData),
      signature: encode(response.signature),
      userHandle: response.userHandle ? encode(response.userHandle) : null,
    },
  };
}

export async function addPasskey(http, name, password) {
  const { publicKey: options } = (await http.post(`${base}/registration/options`, { password })).data;
  const credential = await navigator.credentials.create({
    publicKey: {
      ...options,
      challenge: decode(options.challenge),
      user: { ...options.user, id: decode(options.user.id) },
      excludeCredentials: options.excludeCredentials?.map(decodeDescriptor),
    },
  });
  if (!credential) {
    throw new DOMException('No credential created', 'NotAllowedError');
  }
  const response = credential.response;
  await http.post(`${base}/registration`, {
    name,
    credential: JSON.stringify({
      ...envelope(credential),
      response: {
        clientDataJSON: encode(response.clientDataJSON),
        attestationObject: encode(response.attestationObject),
        transports: response.getTransports?.(),
      },
    }),
  });
}
