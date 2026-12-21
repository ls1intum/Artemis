import { describe, expect, it } from 'vitest';
import { findSshPublicKeyProblem } from 'app/account/user/settings/credentials/ssh-settings/ssh-public-key.util';
import {
    ECDSA_P256,
    ECDSA_P256_CERTIFICATE,
    ECDSA_P384,
    ECDSA_P521,
    ECDSA_P521_CERTIFICATE,
    ED25519,
    RSA_2048,
    RSA_2048_CERTIFICATE,
    RSA_3072,
    RSA_3072_CERTIFICATE,
    RSA_4096,
} from 'test/helpers/sample/ssh-public-keys';

/**
 * Builds the key line of an RSA key whose modulus has exactly the given number of bits, in the encoding that OpenSSH uses: each field is a length of four
 * bytes followed by that many bytes, and a number whose first bit is set is preceded by a zero byte.
 */
function rsaKeyLine(modulusBits: number): string {
    const field = (bytes: number[]) => [(bytes.length >>> 24) & 0xff, (bytes.length >>> 16) & 0xff, (bytes.length >>> 8) & 0xff, bytes.length & 0xff, ...bytes];
    const text = (value: string) => field(Array.from(value, (character) => character.charCodeAt(0)));
    const firstByte = 1 << ((modulusBits - 1) % 8);
    const modulus = [firstByte, ...new Array(Math.ceil(modulusBits / 8) - 1).fill(0xab)];
    const bytes = [...text('ssh-rsa'), ...field([1, 0, 1]), ...field(firstByte >= 0x80 ? [0, ...modulus] : modulus)];
    return `ssh-rsa ${btoa(String.fromCharCode(...bytes))} student@laptop`;
}

describe('findSshPublicKeyProblem', () => {
    it.each([
        ['an ECDSA P-521 key', ECDSA_P521],
        ['an ECDSA P-384 key', ECDSA_P384],
        ['an RSA key with 3072 bits', RSA_3072],
        ['an RSA key with 4096 bits', RSA_4096],
        ['a key without a comment', ECDSA_P521.split(' ').slice(0, 2).join(' ')],
        ['a key with surrounding whitespace', `  \n${ECDSA_P521}\n`],
        ['a key after an option', `restrict ${ECDSA_P521}`],
        ['a key after several options', `restrict,pty ${RSA_4096}`],
        ['a key after an option with a quoted value', `command="echo AAAA and more",no-pty ${RSA_3072}`],
        ['an ECDSA key whose type is written in upper case', ECDSA_P521.replace('ecdsa-sha2-nistp521', 'ECDSA-SHA2-NISTP521')],
        ['an RSA key whose type is written in upper case', RSA_4096.replace('ssh-rsa', 'SSH-RSA')],
        ['an RSA key under the name rsa-sha2-256', RSA_3072.replace('ssh-rsa', 'rsa-sha2-256')],
        ['an RSA key under the name rsa-sha2-512', RSA_3072.replace('ssh-rsa', 'rsa-sha2-512')],
        ['a line of exactly 1000 characters', ECDSA_P521.padEnd(1000, 'c')],
        ['a line of 1000 characters with a line break after it', `${ECDSA_P521.padEnd(1000, 'c')}\r\n`],
        ['a key with a line break after it, as in a pasted file', `${ECDSA_P521}\n`],
        ['a key with the line break of Windows after it', `${ECDSA_P521}\r\n`],
        ['a key with tabs between its parts', ECDSA_P521.replace(/ /g, '\t')],
        // The name inside the key data says which curve it is, so the server reads this key as the P-521 key it is.
        ['an ECDSA P-521 key in a line that names P-256', ECDSA_P521.replace('ecdsa-sha2-nistp521', 'ecdsa-sha2-nistp256')],
    ])('should find no problem with %s', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBeUndefined();
    });

    it.each([
        ['an Ed25519 key', ED25519],
        ['an ECDSA P-256 key', ECDSA_P256],
        ['an Ed25519 key after an option', `restrict ${ED25519}`],
        ['a security key on P-256', 'sk-ecdsa-sha2-nistp256@openssh.com AAAA student@laptop'],
        ['a security key on Ed25519', 'sk-ssh-ed25519@openssh.com AAAA student@laptop'],
        ['a DSA key', 'ssh-dss AAAA student@laptop'],
        ['a key type that does not exist', 'ssh-unknown AAAA student@laptop'],
        ['an Ed25519 key whose type is written in upper case', ED25519.replace('ssh-ed25519', 'SSH-ED25519')],
        ['words that are not a key', 'hello world'],
        ['an ECDSA P-256 key in a line that names P-521', ECDSA_P256.replace('ecdsa-sha2-nistp256', 'ecdsa-sha2-nistp521')],
        ['an RSA key in a line that names Ed25519', RSA_3072.replace('ssh-rsa', 'ssh-ed25519')],
    ])('should not accept the type of %s', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('keyTypeNotAccepted');
    });

    it.each([
        ['an ECDSA P-521 key', ECDSA_P521_CERTIFICATE],
        ['an ECDSA P-256 key', ECDSA_P256_CERTIFICATE],
        ['an ECDSA P-521 key, after an option', `restrict ${ECDSA_P521_CERTIFICATE}`],
        ['an ECDSA P-521 key, with its type in upper case', ECDSA_P521_CERTIFICATE.replace('ecdsa-sha2-nistp521-cert-v01@openssh.com', 'ECDSA-SHA2-NISTP521-CERT-V01@OPENSSH.COM')],
    ])('should not accept a certificate for %s', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('certificateNotAccepted');
    });

    it.each([
        ['an RSA key with 2048 bits', RSA_2048],
        ['an RSA key with 2048 bits after an option', `no-pty ${RSA_2048}`],
        ['an RSA key with 2048 bits under the name rsa-sha2-512', RSA_2048.replace('ssh-rsa', 'rsa-sha2-512')],
    ])('should call %s too short', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('rsaKeyTooShort');
    });

    it.each([
        [1024, 'rsaKeyTooShort'],
        [3064, 'rsaKeyTooShort'],
        [3071, 'rsaKeyTooShort'],
        [3072, undefined],
        [3073, undefined],
        [4097, undefined],
        // The line of such a key is longer than 1000 characters.
        [8192, 'keyTooLong'],
    ])('should read an RSA modulus of %i bits exactly', (modulusBits, expected) => {
        expect(findSshPublicKeyProblem(rsaKeyLine(modulusBits))).toBe(expected);
    });

    it.each([
        ['a line of 1001 characters', ECDSA_P521.padEnd(1001, 'c')],
        ['a certificate for an RSA key with 2048 bits, which is longer than 1000 characters', RSA_2048_CERTIFICATE],
        ['a certificate for an RSA key with 3072 bits, which is longer than 1000 characters', RSA_3072_CERTIFICATE],
        // Without the limit, the search for quoted values takes seconds on a text like this one.
        ['a very long text of quotation marks', '\\"'.repeat(80000)],
    ])('should call %s too long', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('keyTooLong');
    });

    it.each([
        ['an accepted key followed by a second key', `${ECDSA_P521}\n${ED25519}`],
        ['two accepted keys', `${ECDSA_P521}\r\n${ECDSA_P384}\r\n`],
        ['two keys that a form feed separates', `${ECDSA_P521}\f${ECDSA_P384}`],
        ['an RSA key type without a key', 'ssh-rsa'],
        ['an Ed25519 key type without a key', 'ssh-ed25519'],
        ['a single word that is not a key type', 'hello'],
        ['a key after a comment line, as in an authorized_keys file', `# my keys\n${ECDSA_P521}`],
        ['an RSA key that is not Base64', 'ssh-rsa not*base64 student@laptop'],
        ['an RSA key that ends before its modulus does', RSA_2048.slice(0, 120)],
        ['an RSA key that ends in its key type', 'ssh-rsa AAAA'],
        ['an ECDSA key that ends in its key type', 'ecdsa-sha2-nistp521 AAAA student@laptop'],
        ['an ECDSA key in a line that names RSA', ECDSA_P521.replace('ecdsa-sha2-nistp521', 'ssh-rsa')],
        ['an Ed25519 key in a line that names RSA', ED25519.replace('ssh-ed25519', 'ssh-rsa')],
        ['an RSA key in a line that names ECDSA', RSA_3072.replace('ssh-rsa', 'ecdsa-sha2-nistp521')],
        ['a certificate in a line that names a key', ECDSA_P256_CERTIFICATE.replace('ecdsa-sha2-nistp256-cert-v01@openssh.com', 'ecdsa-sha2-nistp256')],
    ])('should call %s invalid', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('invalidKeyFormat');
    });

    it.each([
        ['nothing', ''],
        ['only whitespace', '  \n '],
    ])('should give no reason for %s, which is not a key yet', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBeUndefined();
    });
});
