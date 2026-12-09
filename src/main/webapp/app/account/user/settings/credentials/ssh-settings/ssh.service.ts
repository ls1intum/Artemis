import { Service, inject } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable, firstValueFrom } from 'rxjs';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import { CreateUserSshPublicKeyDTO } from './dto/create-user-ssh-public-key.dto';

@Service()
export class SshService {
    private http = inject(HttpClient);
    private userSshPublicKeysRequest?: Promise<GetUserSshPublicKeyDTO[]>;

    private userSshPublicKeys?: GetUserSshPublicKeyDTO[];

    setCachedUserSshPublicKeys(keys: GetUserSshPublicKeyDTO[]): void {
        this.userSshPublicKeys = keys;
    }

    getCachedUserSshPublicKeys(): Promise<GetUserSshPublicKeyDTO[]> {
        if (this.userSshPublicKeys) {
            return Promise.resolve(this.userSshPublicKeys);
        }

        this.userSshPublicKeysRequest ??= firstValueFrom(this.getUserSshPublicKeys())
            .then((keys) => {
                if (!Array.isArray(keys)) {
                    throw new Error('Expected an array of SSH public keys');
                }
                this.setCachedUserSshPublicKeys(keys);
                return keys;
            })
            .finally(() => {
                this.userSshPublicKeysRequest = undefined;
            });

        return this.userSshPublicKeysRequest;
    }

    getUserSshPublicKeys(): Observable<GetUserSshPublicKeyDTO[]> {
        return this.http.get<GetUserSshPublicKeyDTO[]>('api/programming/ssh-settings/public-keys');
    }

    addUserSshPublicKey(userSshPublicKey: CreateUserSshPublicKeyDTO): Observable<HttpResponse<void>> {
        return this.http.post<void>('api/programming/ssh-settings/public-keys', userSshPublicKey, { observe: 'response' });
    }

    deleteUserSshPublicKey(keyId: number): Observable<void> {
        return this.http.delete<void>(`api/programming/ssh-settings/public-keys/${keyId}`);
    }

    getServerSshFingerprints(): Promise<Record<string, string>> {
        return firstValueFrom(this.http.get<Record<string, string>>('api/localvc/ssh-fingerprints'));
    }
}
