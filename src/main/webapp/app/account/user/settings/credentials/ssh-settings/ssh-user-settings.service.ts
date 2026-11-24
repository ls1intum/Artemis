import { Service, inject } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable, lastValueFrom, of } from 'rxjs';
import { catchError, map } from 'rxjs/operators';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import { CreateUserSshPublicKeyDTO } from './dto/create-user-ssh-public-key.dto';

export interface IASshUserSettingsService {
    getCachedSshKeys: () => Promise<GetUserSshPublicKeyDTO[] | undefined>;
    getSshPublicKeys: () => Observable<GetUserSshPublicKeyDTO[]>;
    addNewSshPublicKey: (userKey: CreateUserSshPublicKeyDTO) => Observable<HttpResponse<void>>;
    deleteSshPublicKey: (keyId: number) => Observable<void>;
}

@Service()
export class SshUserSettingsService implements IASshUserSettingsService {
    private http = inject(HttpClient);

    private userSshKeysValue?: GetUserSshPublicKeyDTO[];
    private sshKeysRequest?: Promise<GetUserSshPublicKeyDTO[] | undefined>;

    get sshKeys() {
        return this.userSshKeysValue;
    }

    set sshKeys(sshKeys: GetUserSshPublicKeyDTO[] | undefined) {
        this.userSshKeysValue = sshKeys;
    }

    /**
     * Gets all ssh keys of a user from the server, but only if they have not yet been requested before, or aren't already present
     */
    getCachedSshKeys(): Promise<GetUserSshPublicKeyDTO[] | undefined> {
        // check and see if we have retrieved the sshKeys data from the server already
        // if we have, reuse it by immediately resolving
        if (this.sshKeys) {
            return Promise.resolve(this.sshKeys);
        }

        // If a request is already in progress, return the same promise
        if (this.sshKeysRequest) {
            return this.sshKeysRequest;
        }

        this.sshKeysRequest = lastValueFrom(
            this.getSshPublicKeys().pipe(
                map((keys: GetUserSshPublicKeyDTO[]) => {
                    if (keys) {
                        this.sshKeys = keys ? keys : undefined;
                        this.sshKeysRequest = undefined;
                        return this.sshKeys;
                    }
                    return this.sshKeys;
                }),
                catchError(() => {
                    this.sshKeys = undefined;
                    this.sshKeysRequest = undefined;
                    return of(undefined);
                }),
            ),
        );
        return this.sshKeysRequest;
    }

    /**
     * Retrieves all public SSH keys of a user
     */
    getSshPublicKeys(): Observable<GetUserSshPublicKeyDTO[]> {
        return this.http.get<GetUserSshPublicKeyDTO[]>('api/programming/ssh-settings/public-keys');
    }

    /**
     * Sends the added SSH key to the server
     *
     * @param userSshPublicKey The userSshPublicKey DTO containing the details for the new key which should be created
     */
    addNewSshPublicKey(userSshPublicKey: CreateUserSshPublicKeyDTO): Observable<HttpResponse<void>> {
        return this.http.post<void>('api/programming/ssh-settings/public-keys', userSshPublicKey, { observe: 'response' });
    }

    /**
     * Sends a request to the server to delete the user's current SSH key
     */
    deleteSshPublicKey(keyId: number): Observable<void> {
        return this.http.delete<void>(`api/programming/ssh-settings/public-keys/${keyId}`);
    }
}
