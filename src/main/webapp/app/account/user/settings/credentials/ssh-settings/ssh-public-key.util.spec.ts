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
        ['text that is not a key', 'hello'],
    ])('should not accept the type of %s', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('keyTypeNotAccepted');
    });

    it.each([
        ['an ECDSA P-521 key', ECDSA_P521_CERTIFICATE],
        ['an ECDSA P-256 key', ECDSA_P256_CERTIFICATE],
        ['an RSA key with 3072 bits', RSA_3072_CERTIFICATE],
        ['an RSA key with 2048 bits', RSA_2048_CERTIFICATE],
        ['an ECDSA P-521 key, after an option', `restrict ${ECDSA_P521_CERTIFICATE}`],
    ])('should not accept a certificate for %s', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('certificateNotAccepted');
    });

    it.each([
        ['an RSA key with 2048 bits', RSA_2048],
        ['an RSA key with 2048 bits after an option', `no-pty ${RSA_2048}`],
    ])('should call %s too short', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBe('rsaKeyTooShort');
    });

    it.each([
        [1024, 'rsaKeyTooShort'],
        [3064, 'rsaKeyTooShort'],
        [3071, 'rsaKeyTooShort'],
        [3072, undefined],
        [3073, undefined],
        [8192, undefined],
    ])('should read an RSA modulus of %i bits exactly', (modulusBits, expected) => {
        expect(findSshPublicKeyProblem(rsaKeyLine(modulusBits))).toBe(expected);
    });

    it.each([
        ['nothing', ''],
        ['only whitespace', '  \n '],
        ['an RSA key type without a key', 'ssh-rsa'],
        ['an RSA key that is not Base64', 'ssh-rsa not*base64 student@laptop'],
        ['an RSA key that ends before its modulus does', RSA_2048.slice(0, 120)],
    ])('should leave %s to the server', (_description, keyLine) => {
        expect(findSshPublicKeyProblem(keyLine)).toBeUndefined();
    });
});
