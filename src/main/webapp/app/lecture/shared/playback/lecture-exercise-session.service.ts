import { Service, inject } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';

/** Only the last open exercise unit ID is local. Home resolves its title and access afresh. */
@Service()
export class LectureExerciseSessionService {
    private readonly account = inject(AccountService);
    private readonly storage = inject(LocalStorageService);

    private key(courseId: number) {
        const id = this.account.userIdentity()?.id;
        return id && courseId ? 'lecture.exercise.' + id + '.' + courseId : undefined;
    }

    current(courseId: number): number | undefined {
        const key = this.key(courseId);
        const id = key ? this.storage.retrieve<number>(key) : undefined;
        return id && Number.isSafeInteger(id) && id > 0 ? id : undefined;
    }

    select(courseId: number, unitId?: number): void {
        const key = this.key(courseId);
        if (key) {
            if (unitId) {
                this.storage.store(key, unitId);
            } else {
                this.storage.remove(key);
            }
        }
    }
}
