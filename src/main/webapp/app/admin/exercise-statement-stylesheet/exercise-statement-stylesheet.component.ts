import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { Observable, finalize } from 'rxjs';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { createScopedExerciseStatementSheet } from 'app/foundation/util/exercise-statement-styles.util';
import { ExerciseStatementStylesheetPreviewComponent, StylesheetPreview } from './exercise-statement-stylesheet-preview.component';
import { ExerciseStatementStylesheet, ExerciseStatementStylesheetService } from './exercise-statement-stylesheet.service';

@Component({
    selector: 'jhi-exercise-statement-stylesheet',
    templateUrl: './exercise-statement-stylesheet.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [AdminTitleBarTitleDirective, ArtemisTranslatePipe, ExerciseStatementStylesheetPreviewComponent, TranslateDirective, TumAetUiButtonDirective, TumAetUiInputDirective],
    host: { '(window:beforeunload)': 'onBeforeUnload($event)' },
})
export class ExerciseStatementStylesheetComponent implements OnInit, ComponentCanDeactivate {
    private readonly service = inject(ExerciseStatementStylesheetService);
    private readonly destroyRef = inject(DestroyRef);

    protected readonly stylesheet = signal<ExerciseStatementStylesheet | undefined>(undefined);
    protected readonly draft = signal('');
    protected readonly operation = signal<'load' | 'save' | undefined>(undefined);
    protected readonly errorKey = signal<string | undefined>(undefined);
    protected readonly justSaved = signal(false);
    private readonly saveBlocked = signal<'conflict' | 'readOnly' | undefined>(undefined);
    protected readonly dirty = computed(() => !!this.stylesheet() && this.draft() !== this.stylesheet()?.css);
    protected readonly writable = computed(() => this.stylesheet()?.writable && this.saveBlocked() !== 'readOnly');
    // Save and preview read the same computed result, even if a click arrives before the new draft has rendered.
    protected readonly preview = computed<StylesheetPreview>(() => {
        const css = this.draft();
        if (typeof CSSScopeRule === 'undefined' || !('adoptedStyleSheets' in ShadowRoot.prototype)) {
            return 'unavailable';
        }
        try {
            return css.trim() ? [createScopedExerciseStatementSheet(css)] : [];
        } catch {
            return 'invalid';
        }
    });
    protected readonly canSave = computed(() => this.writable() && this.dirty() && !this.operation() && !this.saveBlocked() && this.preview() !== 'invalid');

    ngOnInit(): void {
        this.reload();
    }

    protected reload(): void {
        if (!this.operation()) {
            this.request('load', this.service.get());
        }
    }

    protected edit(css: string): void {
        this.draft.set(css);
        this.justSaved.set(false);
    }

    protected save(): void {
        const stylesheet = this.stylesheet();
        if (stylesheet && this.canSave()) {
            this.request('save', this.service.update(this.draft(), stylesheet.revision));
        }
    }

    private request(operation: 'load' | 'save', request: Observable<ExerciseStatementStylesheet>): void {
        this.operation.set(operation);
        this.justSaved.set(false);
        this.errorKey.set(undefined);
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.operation.set(undefined)),
            )
            .subscribe({
                next: (stylesheet) => {
                    this.stylesheet.set(stylesheet);
                    this.draft.set(stylesheet.css);
                    this.saveBlocked.set(undefined);
                    this.justSaved.set(operation === 'save');
                },
                error: (error: HttpErrorResponse) => {
                    if (operation === 'load') {
                        this.errorKey.set('artemisApp.exerciseStatementStylesheet.loadFailed');
                    } else if (error.status === 409) {
                        this.saveBlocked.set('conflict');
                        this.errorKey.set('artemisApp.exerciseStatementStylesheet.conflict');
                    } else if (error.status === 403) {
                        this.saveBlocked.set('readOnly');
                        this.errorKey.set('artemisApp.exerciseStatementStylesheet.writeDenied');
                    } else {
                        this.errorKey.set('artemisApp.exerciseStatementStylesheet.saveFailed');
                    }
                },
            });
    }

    canDeactivate(): boolean {
        return !this.dirty();
    }

    protected onBeforeUnload(event: BeforeUnloadEvent): void {
        if (!this.canDeactivate()) {
            event.preventDefault();
        }
    }
}
