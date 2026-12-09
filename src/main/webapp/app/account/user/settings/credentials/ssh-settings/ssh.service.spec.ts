import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import dayjs from 'dayjs/esm';
import { SshService } from 'app/account/user/settings/credentials/ssh-settings/ssh.service';

describe('SshService', () => {
    let sshService: SshService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        sshService = TestBed.inject(SshService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    describe('getCachedUserSshPublicKeys', () => {
        it('should return cached keys immediately if already available', async () => {
            const testKeys: GetUserSshPublicKeyDTO[] = [{ id: 1, label: 'key1', publicKey: 'ssh-rsa AAAA1', keyHash: 'hash1', creationDate: dayjs().toISOString() }];
            sshService.setCachedUserSshPublicKeys(testKeys);

            const result = await sshService.getCachedUserSshPublicKeys();

            expect(result).toEqual(testKeys);
        });

        it('should fetch keys from server if not cached', async () => {
            const testKeys: GetUserSshPublicKeyDTO[] = [{ id: 1, label: 'key1', publicKey: 'ssh-rsa AAAA1', keyHash: 'hash1', creationDate: dayjs().toISOString() }];

            const promise = sshService.getCachedUserSshPublicKeys();

            const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/ssh-settings/public-keys' });
            req.flush(testKeys);

            const result = await promise;
            expect(result).toEqual(testKeys);
        });

        it('should return the same promise if a request is already in progress', async () => {
            const testKeys: GetUserSshPublicKeyDTO[] = [{ id: 1, label: 'key1', publicKey: 'ssh-rsa AAAA1', keyHash: 'hash1', creationDate: dayjs().toISOString() }];

            const promise1 = sshService.getCachedUserSshPublicKeys();
            const promise2 = sshService.getCachedUserSshPublicKeys();

            expect(promise1).toBe(promise2);

            const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/ssh-settings/public-keys' });
            req.flush(testKeys);

            const result1 = await promise1;
            const result2 = await promise2;
            expect(result1).toEqual(result2);
        });

        it('should reject when loading fails', async () => {
            const promise = sshService.getCachedUserSshPublicKeys();

            const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/ssh-settings/public-keys' });
            req.error(new ProgressEvent('error'));

            await expect(promise).rejects.toMatchObject({ status: 0 });
        });

        it('should handle empty keys response', async () => {
            const promise = sshService.getCachedUserSshPublicKeys();

            const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/ssh-settings/public-keys' });
            req.flush([]);

            const result = await promise;
            expect(result).toEqual([]);
        });

        it('should reject a null keys response', async () => {
            const promise = sshService.getCachedUserSshPublicKeys();

            const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/ssh-settings/public-keys' });
            req.flush(null);

            await expect(promise).rejects.toThrow('Expected an array of SSH public keys');
        });
    });

    describe('test SSH user settings API calls', () => {
        afterEach(() => {
            httpMock.verify();
        });

        it('should send a new SSH public key', () => {
            const body = {
                publicKey: 'ssh-key 1234',
                label: 'key 1',
                expiryDate: dayjs().add(5, 'day').toISOString(),
            };
            sshService.addUserSshPublicKey(body).subscribe((response) => {
                expect(response.body).toBeNull();
            });

            const req = httpMock.expectOne({ method: 'POST', url: 'api/programming/ssh-settings/public-keys' });
            expect(req.request.body).toEqual(body);
            req.flush(null, { status: 200, statusText: 'OK' });
        });

        it('should retrieve all SSH public keys', () => {
            sshService.getUserSshPublicKeys().subscribe(() => {});

            const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/ssh-settings/public-keys' });
            req.flush([]);
            expect(req.request.method).toBe('GET');
        });

        it('should delete a specific SSH public key', () => {
            const keyId = 1;

            sshService.deleteUserSshPublicKey(keyId).subscribe(() => {});

            const req = httpMock.expectOne({ method: 'DELETE', url: `api/programming/ssh-settings/public-keys/${keyId}` });
            req.flush(null);
        });
    });

    it('retrieves the server fingerprints', async () => {
        const fingerprints = { RSA: 'SHA256:rsa' };
        const promise = sshService.getServerSshFingerprints();

        httpMock.expectOne({ method: 'GET', url: 'api/localvc/ssh-fingerprints' }).flush(fingerprints);

        await expect(promise).resolves.toEqual(fingerprints);
    });
});
