/**
 * The shortest RSA modulus, in bits, of a key that can be added. Must be the same as MINIMUM_RSA_KEY_BITS in SshPublicKeyTypes on the server side.
 */
const MINIMUM_RSA_KEY_BITS = 3072;

const ACCEPTED_ECDSA_KEY_TYPES = ['ecdsa-sha2-nistp384', 'ecdsa-sha2-nistp521'];
const RSA_KEY_TYPE = 'ssh-rsa';
const CERTIFICATE_SUFFIX = '-cert-v01@openssh.com';

export type SshPublicKeyProblem = 'certificateNotAccepted' | 'keyTypeNotAccepted' | 'rsaKeyTooShort';

/**
 * Tells why a public key line cannot be added, before it is sent. The server stays the authority and applies the same rule; this only tells the user earlier.
 * A key can be added if it is an ECDSA key on P-384 or P-521 or an RSA key with at least {@link MINIMUM_RSA_KEY_BITS} bits. A certificate cannot be added,
 * whatever key it names.
 *
 * @param keyLine the line a user pasted, as in a .pub file: the key type, the encoded key and an optional comment, possibly after options
 * @returns the reason the key cannot be added, or undefined for an empty line, an accepted key and an RSA key whose length cannot be read
 */
export function findSshPublicKeyProblem(keyLine: string): SshPublicKeyProblem | undefined {
    const [keyType, encodedKey] = findKeyTypeAndEncodedKey(keyLine);
    if (!keyType) {
        return undefined;
    }
    if (keyType.endsWith(CERTIFICATE_SUFFIX)) {
        return 'certificateNotAccepted';
    }
    if (ACCEPTED_ECDSA_KEY_TYPES.includes(keyType)) {
        return undefined;
    }
    if (keyType !== RSA_KEY_TYPE) {
        return 'keyTypeNotAccepted';
    }
    const modulusBits = readRsaModulusBits(encodedKey);
    return modulusBits !== undefined && modulusBits < MINIMUM_RSA_KEY_BITS ? 'rsaKeyTooShort' : undefined;
}

/**
 * Finds the key type and the encoded key in a line. The line can start with options as in an authorized_keys file, for example
 * `restrict,command="git upload-pack" ssh-rsa AAAA...`, which the server skips as well. An encoded key always starts with AAAA, because it begins with the
 * length of its key type, so the key type is the word in front of the first word that starts that way. The values of options are emptied first, because they
 * are quoted and may contain spaces.
 *
 * @returns the key type and the encoded key, or the first two words of a line that has no encoded key after its first word
 */
function findKeyTypeAndEncodedKey(keyLine: string): [string | undefined, string | undefined] {
    const words = keyLine
        .replace(/"(?:[^"\\]|\\.)*"/g, '""')
        .trim()
        .split(/\s+/);
    const keyIndex = words.findIndex((word, index) => index > 0 && word.startsWith('AAAA'));
    return keyIndex > 0 ? [words[keyIndex - 1], words[keyIndex]] : [words[0] || undefined, words[1]];
}

/**
 * Reads the length of the modulus from an encoded RSA key. The key is a sequence of fields, each a length of four bytes followed by that many bytes: the key
 * type, the public exponent and the modulus.
 *
 * @returns the number of bits of the modulus, or undefined if the key is not valid Base64 or ends before the modulus does
 */
function readRsaModulusBits(encodedKey: string | undefined): number | undefined {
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
    if (!readField() || !readField()) {
        return undefined;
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
