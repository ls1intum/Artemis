import { Service } from '@angular/core';
import { AdminPasskeyDTO } from './admin-passkey.dto';
import { Passkey } from 'app/openapi/model/passkey';
import { BaseApiHttpService } from 'app/foundation/service/base-api-http.service';

@Service()
export class AdminPasskeyManagementService extends BaseApiHttpService {
    private resourceUrl = 'account/passkeys';

    /**
     * Get all passkeys with user information for super admin management
     */
    async getAllPasskeys(): Promise<AdminPasskeyDTO[]> {
        return await this.get<AdminPasskeyDTO[]>(`${this.resourceUrl}/admin`);
    }

    /**
     * Update the super admin approval status of a passkey
     * @param credentialId The credential ID of the passkey
     * @param isSuperAdminApproved The new approval status
     */
    async updatePasskeyApproval(credentialId: string, isSuperAdminApproved: boolean): Promise<Passkey> {
        return await this.put<Passkey>(`${this.resourceUrl}/${credentialId}/approval`, isSuperAdminApproved);
    }
}
