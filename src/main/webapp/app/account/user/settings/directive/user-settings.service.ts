import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { AccountApi } from 'app/openapi/api/account-api';
import { User } from 'app/openapi/model/user';

@Service()
export class UserSettingsService {
    private readonly accountApi = inject(AccountApi);

    updateProfilePicture(picture: Blob): Observable<User> {
        return this.accountApi.updateProfilePicture(new File([picture], 'placeholderName.jpeg', { type: picture.type }));
    }
}
