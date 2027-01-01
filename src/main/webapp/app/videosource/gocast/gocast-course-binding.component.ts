import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { finalize } from 'rxjs';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTagComponent, TumAetUiTagSeverity } from '@tumaet/ui-angular/tag';

import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { GocastIntegrationApi } from 'app/openapi/api/gocast-integration-api';
import { GocastBinding } from 'app/openapi/model/gocast-binding';
import { GocastBindingConnectionStatus } from 'app/openapi/model/gocast-binding-connection-status';

const STATUS_SEVERITY: Record<GocastBindingConnectionStatus, TumAetUiTagSeverity> = {
    UNLINKED: 'secondary',
    PENDING: 'info',
    EXPIRED: 'warn',
    ACTIVE: 'success',
    REVOKED: 'danger',
};

@Component({
    selector: 'jhi-gocast-course-binding',
    templateUrl: './gocast-course-binding.component.html',
    imports: [
        TumAetUiButtonComponent,
        TumAetUiDialogComponent,
        TumAetUiMessageComponent,
        TumAetUiTagComponent,
        FaIconComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TranslateDirective,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GocastCourseBindingComponent {
    private readonly gocastIntegrationApi = inject(GocastIntegrationApi);
    private readonly destroyRef = inject(DestroyRef);

    readonly courseId = input.required<number>();
    private requestSequence = 0;
    private courseGeneration = 0;

    readonly binding = signal<GocastBinding | undefined>(undefined);
    readonly loading = signal(false);
    readonly action = signal<'connect' | 'disconnect' | undefined>(undefined);
    readonly error = signal(false);
    readonly disconnectDialogVisible = signal(false);
    readonly statusAnnouncement = signal<string | undefined>(undefined);
    readonly statusSeverity = computed(() => STATUS_SEVERITY[this.binding()?.status ?? 'UNLINKED']);
    readonly isRestricted = computed(() => this.binding()?.courseVisibility === 'loggedin' || this.binding()?.courseVisibility === 'enrolled');
    protected readonly faSpinner = faSpinner;

    constructor() {
        effect(() => {
            const courseId = this.courseId();
            const courseGeneration = ++this.courseGeneration;
            ++this.requestSequence;
            this.binding.set(undefined);
            this.loading.set(false);
            this.action.set(undefined);
            this.error.set(false);
            this.disconnectDialogVisible.set(false);
            this.statusAnnouncement.set(undefined);
            untracked(() => this.refresh(courseId, courseGeneration));
        });
    }

    refresh(courseId = this.courseId(), courseGeneration = this.courseGeneration): void {
        const sequence = ++this.requestSequence;
        const announceCompletion = this.binding() !== undefined;
        this.loading.set(true);
        this.error.set(false);
        this.statusAnnouncement.set(announceCompletion ? 'artemisApp.gocast.checking' : undefined);
        this.gocastIntegrationApi
            .refreshBinding(courseId)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => sequence === this.requestSequence && this.isCurrentCourse(courseId, courseGeneration) && this.loading.set(false)),
            )
            .subscribe({
                next: (binding) => {
                    if (sequence === this.requestSequence && this.isCurrentCourse(courseId, courseGeneration)) {
                        this.binding.set(binding);
                        if (announceCompletion) {
                            this.statusAnnouncement.set(binding.upstreamUnavailable ? 'artemisApp.gocast.refreshUnavailable' : 'artemisApp.gocast.refreshComplete');
                        }
                    }
                },
                error: () => {
                    if (sequence === this.requestSequence && this.isCurrentCourse(courseId, courseGeneration)) {
                        this.error.set(true);
                        this.statusAnnouncement.set(undefined);
                    }
                },
            });
    }

    connect(): void {
        if (this.action()) {
            return;
        }
        const courseId = this.courseId();
        const courseGeneration = this.courseGeneration;
        this.invalidateRefresh();
        this.action.set('connect');
        this.error.set(false);
        this.statusAnnouncement.set(undefined);
        this.gocastIntegrationApi
            .startApproval(courseId)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => {
                    if (this.isCurrentCourse(courseId, courseGeneration) && this.action() === 'connect') {
                        this.action.set(undefined);
                    }
                }),
            )
            .subscribe({
                next: ({ approvalUrl }) => {
                    if (this.isCurrentCourse(courseId, courseGeneration)) {
                        this.navigateToApproval(approvalUrl);
                    }
                },
                error: () => {
                    if (this.isCurrentCourse(courseId, courseGeneration)) {
                        this.error.set(true);
                    }
                },
            });
    }

    showDisconnectDialog(): void {
        this.disconnectDialogVisible.set(true);
    }

    cancelDisconnect(): void {
        this.disconnectDialogVisible.set(false);
    }

    disconnect(): void {
        if (this.action()) {
            return;
        }
        const courseId = this.courseId();
        const courseGeneration = this.courseGeneration;
        this.invalidateRefresh();
        this.disconnectDialogVisible.set(false);
        this.action.set('disconnect');
        this.error.set(false);
        this.statusAnnouncement.set(undefined);
        this.gocastIntegrationApi
            .unlink(courseId)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => {
                    if (this.isCurrentCourse(courseId, courseGeneration) && this.action() === 'disconnect') {
                        this.action.set(undefined);
                    }
                }),
            )
            .subscribe({
                next: () => {
                    if (this.isCurrentCourse(courseId, courseGeneration)) {
                        this.binding.set({ available: true, status: 'UNLINKED', upstreamUnavailable: false });
                        this.statusAnnouncement.set('artemisApp.gocast.disconnectComplete');
                    }
                },
                error: () => {
                    if (this.isCurrentCourse(courseId, courseGeneration)) {
                        this.error.set(true);
                    }
                },
            });
    }

    protected navigateToApproval(approvalUrl: string): void {
        window.location.assign(approvalUrl);
    }

    private isCurrentCourse(courseId: number, courseGeneration: number): boolean {
        return courseId === this.courseId() && courseGeneration === this.courseGeneration;
    }

    private invalidateRefresh(): void {
        ++this.requestSequence;
        this.loading.set(false);
    }
}
