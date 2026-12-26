import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiConfirmationRequest, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { MockPipe } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { InteractiveSlidesApi } from 'app/openapi/api/interactive-slides-api';
import { InteractiveSlides } from 'app/openapi/model/interactive-slides';
import { InteractiveSlidesUploadComponent } from './interactive-slides-upload.component';

const SLIDES: InteractiveSlides = {
    entryPath: 's/deck',
    sizeBytes: 2_500_000,
    fileCount: 43,
    uploadedDate: '2026-12-08T10:00:00Z',
    url: '/api/lecture/public/interactive-slides/t/s/deck',
};

describe('InteractiveSlidesUploadComponent', () => {
    let fixture: ComponentFixture<InteractiveSlidesUploadComponent>;
    let api: { getInteractiveSlides: ReturnType<typeof vi.fn>; uploadInteractiveSlides: ReturnType<typeof vi.fn>; deleteInteractiveSlides: ReturnType<typeof vi.fn> };
    let confirm: ReturnType<typeof vi.fn>;

    function create(): void {
        TestBed.configureTestingModule({
            imports: [InteractiveSlidesUploadComponent],
            providers: [
                { provide: InteractiveSlidesApi, useValue: api },
                { provide: TumAetUiConfirmationService, useValue: { confirm } },
                { provide: TranslateService, useValue: { instant: (key: string) => key } },
            ],
        }).overrideComponent(InteractiveSlidesUploadComponent, {
            remove: { imports: [ArtemisTranslatePipe, ArtemisDatePipe] },
            add: { imports: [MockPipe(ArtemisTranslatePipe, (value) => value ?? ''), MockPipe(ArtemisDatePipe, (value) => String(value ?? ''))] },
        });
        fixture = TestBed.createComponent(InteractiveSlidesUploadComponent);
        fixture.componentRef.setInput('lectureId', 7);
        fixture.componentRef.setInput('unitId', 11);
        fixture.detectChanges();
    }

    function query<T extends HTMLElement>(testId: string): T | null {
        return fixture.nativeElement.querySelector(`[data-testid=${testId}]`);
    }

    function choose(file: File): void {
        const input = query<HTMLInputElement>('interactive-slides-file')!;
        Object.defineProperty(input, 'files', { configurable: true, value: [file] });
        input.dispatchEvent(new Event('change'));
        fixture.detectChanges();
    }

    beforeEach(() => {
        api = {
            getInteractiveSlides: vi.fn().mockReturnValue(of(null)),
            uploadInteractiveSlides: vi.fn().mockReturnValue(of(SLIDES)),
            deleteInteractiveSlides: vi.fn().mockReturnValue(of(undefined)),
        };
        confirm = vi.fn();
    });

    it('shows that the unit has no interactive slides, and allows no upload before a file is chosen', () => {
        create();

        expect(api.getInteractiveSlides).toHaveBeenCalledWith(7, 11);
        expect(query('interactive-slides-none')).not.toBeNull();
        expect(query<HTMLButtonElement>('interactive-slides-upload-button')!.disabled).toBe(true);
        expect(query('interactive-slides-remove')).toBeNull();
    });

    it('shows a failure with a retry, not the empty state, when the slides cannot be loaded', () => {
        api.getInteractiveSlides.mockReturnValue(throwError(() => new Error('failed')));
        create();

        expect(query('interactive-slides-error')).not.toBeNull();
        // An upload or a removal would act on a state the editor has not seen
        expect(query('interactive-slides-none')).toBeNull();
        expect(query('interactive-slides-upload-button')).toBeNull();

        api.getInteractiveSlides.mockReturnValue(of(SLIDES));
        query<HTMLButtonElement>('interactive-slides-retry')!.click();
        fixture.detectChanges();

        expect(api.getInteractiveSlides).toHaveBeenCalledTimes(2);
        expect(query('interactive-slides-error')).toBeNull();
        expect(query('interactive-slides-current')).not.toBeNull();
    });

    it('shows the slides the unit already has', () => {
        api.getInteractiveSlides.mockReturnValue(of(SLIDES));
        create();

        expect(query('interactive-slides-current')).not.toBeNull();
        expect(query('interactive-slides-none')).toBeNull();
        expect(query('interactive-slides-remove')).not.toBeNull();
    });

    it.each([
        ['a file that is not a zip archive', new File(['content'], 'slides.pdf')],
        ['an empty archive', new File([], 'slides.zip')],
    ])('rejects %s', (_description, file) => {
        create();

        choose(file);

        expect(query('interactive-slides-file-name')).toBeNull();
        expect(query<HTMLButtonElement>('interactive-slides-upload-button')!.disabled).toBe(true);
        expect(fixture.nativeElement.querySelector('tumaet-ui-message')).not.toBeNull();
    });

    it('uploads the chosen archive with the start page and shows the result', () => {
        create();
        const file = new File(['zip'], 'Deck.ZIP');
        choose(file);
        const entry = query<HTMLInputElement>('interactive-slides-entry-path')!;
        entry.value = ' s/deck ';
        entry.dispatchEvent(new Event('input'));

        query<HTMLButtonElement>('interactive-slides-upload-button')!.click();
        fixture.detectChanges();

        expect(api.uploadInteractiveSlides).toHaveBeenCalledWith(7, 11, file, 's/deck');
        expect(query('interactive-slides-current')).not.toBeNull();
        expect(query('interactive-slides-file-name')).toBeNull();
    });

    it('sends no start page when the field is empty', () => {
        create();
        const file = new File(['zip'], 'deck.zip');
        choose(file);

        query<HTMLButtonElement>('interactive-slides-upload-button')!.click();

        expect(api.uploadInteractiveSlides).toHaveBeenCalledWith(7, 11, file, undefined);
    });

    it('keeps the chosen file when the server refuses it, so the editor can fix the entry path', () => {
        api.uploadInteractiveSlides.mockReturnValue(throwError(() => new Error('refused')));
        create();
        choose(new File(['zip'], 'deck.zip'));

        query<HTMLButtonElement>('interactive-slides-upload-button')!.click();
        fixture.detectChanges();

        expect(query('interactive-slides-file-name')).not.toBeNull();
        expect(query<HTMLButtonElement>('interactive-slides-upload-button')!.disabled).toBe(false);
    });

    it('shows slides that use the start page of the archive and lets the editor remove them', () => {
        api.getInteractiveSlides.mockReturnValue(of({ ...SLIDES, entryPath: undefined }));
        create();

        expect(query('interactive-slides-current')).not.toBeNull();
        expect(query('interactive-slides-current')!.textContent).not.toContain('s/deck');
        expect(query('interactive-slides-none')).toBeNull();
        expect(query('interactive-slides-remove')).not.toBeNull();
    });

    it('removes the slides only after the editor confirmed', () => {
        api.getInteractiveSlides.mockReturnValue(of(SLIDES));
        create();

        query<HTMLButtonElement>('interactive-slides-remove')!.click();
        expect(api.deleteInteractiveSlides).not.toHaveBeenCalled();
        expect(confirm).toHaveBeenCalledOnce();

        (confirm.mock.calls[0][0] as TumAetUiConfirmationRequest).accept!();
        fixture.detectChanges();

        expect(api.deleteInteractiveSlides).toHaveBeenCalledWith(7, 11);
        expect(query('interactive-slides-none')).not.toBeNull();
    });
});
