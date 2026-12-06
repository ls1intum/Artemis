/**
 * The shortest RSA modulus, in bits, of a key that can be added. Must be the same as MINIMUM_RSA_KEY_BITS in SshPublicKeyTypes on the server side.
 */
const MINIMUM_RSA_KEY_BITS = 3072;

const ACCEPTED_ECDSA_KEY_TYPES = ['ecdsa-sha2-nistp384', 'ecdsa-sha2-nistp521'];
const RSA_KEY_TYPE = 'ssh-rsa';
const CERTIFICATE_SUFFIX = '-cert-v01@openssh.com';

export type SshPublicKeyProblem = 'keyTypeNotAccepted' | 'rsaKeyTooShort';

/**
 * Tells why a public key line cannot be added, before it is sent. The server stays the authority and applies the same rule; this only tells the user earlier.
 * A key can be added if it is an ECDSA key on P-384 or P-521 or an RSA key with at least {@link MINIMUM_RSA_KEY_BITS} bits. For a certificate, the key of its
 * subject decides.
 *
 * @param keyLine the line a user pasted, as in a .pub file: the key type, the encoded key and an optional comment
 * @returns the reason the key cannot be added, or undefined for an empty line, an accepted key and an RSA key whose length cannot be read
 */
export function findSshPublicKeyProblem(keyLine: string): SshPublicKeyProblem | undefined {
    const [keyType, encodedKey] = keyLine.trim().split(/\s+/, 2);
    if (!keyType) {
        return undefined;
    }
    const isCertificate = keyType.endsWith(CERTIFICATE_SUFFIX);
    const subjectKeyType = isCertificate ? keyType.slice(0, -CERTIFICATE_SUFFIX.length) : keyType;
    if (ACCEPTED_ECDSA_KEY_TYPES.includes(subjectKeyType)) {
        return undefined;
    }
    if (subjectKeyType !== RSA_KEY_TYPE) {
        return 'keyTypeNotAccepted';
    }
    const modulusBits = readRsaModulusBits(encodedKey, isCertificate);
    return modulusBits !== undefined && modulusBits < MINIMUM_RSA_KEY_BITS ? 'rsaKeyTooShort' : undefined;
}

/**
 * Reads the length of the modulus from an encoded RSA key. The key is a sequence of fields, each a length of four bytes followed by that many bytes: the key
 * type, for a certificate a nonce, the public exponent and the modulus.
 *
 * @returns the number of bits of the modulus, or undefined if the key is not valid Base64 or ends before the modulus does
 */
function readRsaModulusBits(encodedKey: string | undefined, isCertificate: boolean): number | undefined {
    let bytes: Uint8Array;
    try {
        bytes = Uint8Array.from(window.atob(encodedKey ?? ''), (character) => character.charCodeAt(0));
    } catch {
        return undefined;
    }
    const view = new DataView(bytes.buffer);
    let offset = 0;
    const readField = (): Uint8Array | undefined => {
        if (offset + 4 > bytes.length) {
            return undefined;
        }
        const end = offset + 4 + view.getUint32(offset);
        if (end > bytes.length) {
            return undefined;
        }
        const field = bytes.subarray(offset + 4, end);
        offset = end;
        return field;
    };
    const fieldsBeforeModulus = isCertificate ? 3 : 2;
    for (let field = 0; field < fieldsBeforeModulus; field++) {
        if (!readField()) {
            return undefined;
        }
    }
    const modulus = readField();
    if (!modulus) {
        return undefined;
    }
    // The modulus is a big-endian number that may start with zero bytes, and its first other byte with zero bits.
    const firstNonZero = modulus.findIndex((byte) => byte !== 0);
    if (firstNonZero < 0) {
        return 0;
    }
    return (modulus.length - firstNonZero) * 8 - (Math.clz32(modulus[firstNonZero]) - 24);
}
