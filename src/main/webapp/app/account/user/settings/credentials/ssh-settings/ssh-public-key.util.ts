/**
 * The shortest RSA modulus, in bits, of a key that can be added. Must be the same as MINIMUM_RSA_KEY_BITS in SshPublicKeyTypes on the server side.
 */
const MINIMUM_RSA_KEY_BITS = 3072;

/**
 * The longest key line, in characters, that can be added. Must be the same as MAX_PUBLIC_KEY_LENGTH in UserSshPublicKey on the server side.
 */
const MAX_PUBLIC_KEY_LENGTH = 1000;

// The server reads an RSA key under each of these names, although ssh-keygen only writes the first.
const RSA_KEY_TYPES = ['ssh-rsa', 'rsa-sha2-256', 'rsa-sha2-512'];
// The server reads an ECDSA key under each of these names, and the name inside the key data says which curve it is.
const ECDSA_KEY_TYPES = ['ecdsa-sha2-nistp256', 'ecdsa-sha2-nistp384', 'ecdsa-sha2-nistp521'];
const ACCEPTED_ECDSA_KEY_TYPES = ['ecdsa-sha2-nistp384', 'ecdsa-sha2-nistp521'];
const CERTIFICATE_SUFFIX = '-cert-v01@openssh.com';
// Every kind of line break, as the server looks for them: line feed, vertical tab, form feed, carriage return, next line and the two separators.
const LINE_BREAKS = ['\n', '\u000B', '\f', '\r', '\u0085', '\u2028', '\u2029'];

export type SshPublicKeyProblem = 'keyTooLong' | 'invalidKeyFormat' | 'certificateNotAccepted' | 'keyTypeNotAccepted' | 'rsaKeyTooShort';

/**
 * Tells why a pasted public key cannot be added, before it is sent. The server stays the authority and applies the same rules; this only tells the user earlier.
 * A key is one line of at most {@link MAX_PUBLIC_KEY_LENGTH} characters, apart from blank space around it. It can be added if it is an ECDSA key on P-384 or
 * P-521 or an RSA key with at least {@link MINIMUM_RSA_KEY_BITS} bits. A certificate cannot be added, whatever key it names.
 *
 * @param pastedKey what a user pasted, as in a .pub file: the key type, the encoded key and an optional comment, possibly after options
 * @returns the reason the key cannot be added, or undefined for an accepted key or an empty field
 */
export function findSshPublicKeyProblem(pastedKey: string): SshPublicKeyProblem | undefined {
    // The server removes the blank space around the line before it looks at it.
    const keyLine = pastedKey.trim();
    // Checked first, as on the server, so that a very long text is never searched for a key.
    if (keyLine.length > MAX_PUBLIC_KEY_LENGTH) {
        return 'keyTooLong';
    }
    // One key is one line. The server would read a second line as the comment of the first key, so it refuses a text with a line break in it.
    if (keyLine.includes('\0') || LINE_BREAKS.some((lineBreak) => keyLine.includes(lineBreak))) {
        return 'invalidKeyFormat';
    }
    const [declaredKeyType, encodedKey] = findKeyTypeAndEncodedKey(keyLine);

    if (!declaredKeyType || !encodedKey) {
        return keyLine ? 'invalidKeyFormat' : undefined;
    }
    // The server reads the name of a key type in any case.
    const keyType = declaredKeyType.toLowerCase();
    if (keyType.endsWith(CERTIFICATE_SUFFIX)) {
        return 'certificateNotAccepted';
    }
    const keyTypeFamily = [RSA_KEY_TYPES, ECDSA_KEY_TYPES].find((keyTypes) => keyTypes.includes(keyType));
    if (!keyTypeFamily) {
        return 'keyTypeNotAccepted';
    }
    // The key data names its key type again, and that name decides. The server refuses data that names a type of another family than the line does.
    const keyData = readFields(encodedKey);
    const keyTypeInData = keyData[0] ? String.fromCharCode(...keyData[0]) : undefined;
    if (keyTypeInData === undefined || !keyTypeFamily.includes(keyTypeInData)) {
        return 'invalidKeyFormat';
    }
    if (keyTypeFamily === ECDSA_KEY_TYPES) {
        if (!keyData[1]?.length || !keyData[2]?.length) {
            return 'invalidKeyFormat';
        }
        return ACCEPTED_ECDSA_KEY_TYPES.includes(keyTypeInData) ? undefined : 'keyTypeNotAccepted';
    }
    // The fields of an RSA key after its type are the public exponent and the modulus.
    const modulus = keyData[2];
    if (!keyData[1]?.length || !modulus?.length) {
        return 'invalidKeyFormat';
    }
    return countBits(modulus) < MINIMUM_RSA_KEY_BITS ? 'rsaKeyTooShort' : undefined;
}

/**
 * Finds the key type and the encoded key in a line. The line can start with options as in an authorized_keys file, for example
 * `restrict,command="git upload-pack" ssh-rsa AAAA...`, which the server skips as well. An encoded key always starts with AAAA, because it begins with the
 * length of its key type, so the key type is the word in front of the first word that starts that way. The values of options are emptied first, because they
 * are quoted and may contain spaces. The line is at most {@link MAX_PUBLIC_KEY_LENGTH} characters long here, which bounds the cost of that search.
 *
 * @returns the key type and the encoded key, or the first two words of a line that has no encoded key after its first word
 */
function findKeyTypeAndEncodedKey(keyLine: string): [string | undefined, string | undefined] {
    const words = keyLine.replace(/"(?:[^"\\]|\\.)*"/g, '""').split(/\s+/);
    const keyIndex = words.findIndex((word, index) => index > 0 && word.startsWith('AAAA'));
    return keyIndex > 0 ? [words[keyIndex - 1], words[keyIndex]] : [words[0] || undefined, words[1]];
}

/**
 * Reads the fields of an encoded key. Each field is a length of four bytes followed by that many bytes, and the first field is the key type.
 *
 * @returns the fields that are complete, which are none if the key is not valid Base64
 */
function readFields(encodedKey: string): Uint8Array[] {
    let bytes: Uint8Array;
    try {
        bytes = Uint8Array.from(window.atob(encodedKey), (character) => character.charCodeAt(0));
    } catch {
        return [];
    }
    const view = new DataView(bytes.buffer);
    const fields: Uint8Array[] = [];
    let offset = 0;
    while (offset + 4 <= bytes.length) {
        const end = offset + 4 + view.getUint32(offset);
        if (end > bytes.length) {
            break;
        }
        fields.push(bytes.subarray(offset + 4, end));
        offset = end;
    }
    return fields;
}

/**
 * Counts the bits of a number in the encoding of SSH: big-endian, possibly with zero bytes in front, and with zero bits in front of its first other byte.
 */
function countBits(number: Uint8Array): number {
    const firstNonZero = number.findIndex((byte) => byte !== 0);
    if (firstNonZero < 0) {
        return 0;
    }
    return (number.length - firstNonZero) * 8 - (Math.clz32(number[firstNonZero]) - 24);
}
