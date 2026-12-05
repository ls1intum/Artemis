import { Signal, computed, effect, inject, signal } from '@angular/core';
import dayjs from 'dayjs/esm';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';

/** React when the deadline passes in an open editor, even if no further action triggers change detection. */
export function repositoryDeadlinePassed(deadline: () => string | dayjs.Dayjs | undefined): Signal<boolean> {
    const clock = inject(ArtemisServerDateService);
    const tick = signal(0);
    const expired = computed(() => {
        tick();
        const end = deadline();
        return !!end && clock.now().isAfter(dayjs(end));
    });
    effect((onCleanup) => {
        tick();
        const end = deadline();
        if (!end || expired()) {
            return;
        }
        const delay = Math.min(Math.max(1, dayjs(end).diff(clock.now()) + 1), 2_147_483_647);
        const handle = setTimeout(() => tick.update((n) => n + 1), delay);
        onCleanup(() => clearTimeout(handle));
    });
    return expired;
}
