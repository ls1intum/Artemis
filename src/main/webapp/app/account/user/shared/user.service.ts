import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { UserApi } from 'app/openapi/api/user-api';

@Service()
export class UserService {
    private readonly userApi = inject(UserApi);

    /**
     * Updates the user's AI experience selection.
     */
    updateLLMSelectionDecision(selection: LLMSelectionDecision): Observable<void> {
        return this.userApi.setSelectedLLMUsageToTimestampAndEnum({ selection });
    }
}
