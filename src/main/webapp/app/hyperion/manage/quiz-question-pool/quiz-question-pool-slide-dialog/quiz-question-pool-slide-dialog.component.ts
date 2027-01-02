import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, linkedSignal, model, signal } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { Subscription } from 'rxjs';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { addPublicFilePrefix } from 'app/app.constants';
import { FileService } from 'app/foundation/service/file.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { PdfViewerComponent } from 'app/lecture/shared/pdf-viewer/pdf-viewer.component';
import { PoolQuestion } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

/**
 * Shows the PDF of a pool question's lecture unit at the first page the question tests. The page creates the dialog only while it is open,
 * so the PDF loads when the dialog opens. The PDF loads as the lecture page loads it: by its versioned link, and as a blob when that fails.
 * The original PDF is shown rather than the students' version, since the pool numbers the pages of the original.
 */
@Component({
    selector: 'jhi-quiz-question-pool-slide-dialog',
    templateUrl: './quiz-question-pool-slide-dialog.component.html',
    imports: [TumAetUiDialogComponent, TumAetUiMessageComponent, PdfViewerComponent, ArtemisTranslatePipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolSlideDialogComponent {
    private readonly fileService = inject(FileService);
    private readonly translateService = inject(TranslateService);
    private readonly destroyRef = inject(DestroyRef);
    /** The language of the header, so that it follows a language switch. */
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly visible = model.required<boolean>();
    /** The question whose slides are shown; it tests at least one page of a stored PDF. */
    readonly question = input.required<PoolQuestion>();

    /** The link of the unit's PDF under the public file path, with its version so that a replaced PDF is not served from the cache. */
    private readonly slidesUrl = computed(() => {
        const question = this.question();
        const link = addPublicFilePrefix(question.slidesLink);
        return link ? this.fileService.addAttachmentVersionToUrl(link, question.slidesVersion) : undefined;
    });
    /** The URL the viewer loads: the versioned link, or a blob of the PDF once loading by the link failed. */
    readonly pdfUrl = linkedSignal(() => this.slidesUrl());
    readonly loadFailed = signal(false);
    readonly firstPage = computed(() => this.question().testedPages[0]);
    /** The lecture, the lecture unit and the pages the question tests, such as "Lecture 3 · Loops · slides 50, 53". */
    readonly header = computed(() => {
        this.currentLocale();
        const question = this.question();
        const pages = question.testedPages;
        const slides = this.translateService.instant(`artemisApp.hyperion.quizQuestionPool.list.${pages.length > 1 ? 'slides' : 'slide'}`, { pages: pages.join(', ') });
        return [question.lectureTitle, question.lectureUnitName, slides].filter((part) => !!part).join(' · ');
    });

    private blobLoad?: Subscription;

    constructor() {
        this.destroyRef.onDestroy(() => {
            this.blobLoad?.unsubscribe();
            this.revokeBlobUrl();
        });
    }

    /**
     * Loads the PDF as a blob when loading it by its link failed, as the lecture page does, and gives up when the blob fails as well.
     *
     * @param event the URL the viewer failed to load
     */
    onLoadError(event: { pdfUrl: string }): void {
        const current = this.pdfUrl();
        if (!current || event.pdfUrl !== current || this.blobLoad?.closed === false) {
            return;
        }
        if (current.startsWith('blob:')) {
            this.fail();
            return;
        }
        this.blobLoad = this.fileService.getBlobFromUrl(current).subscribe({
            next: (blob) => this.pdfUrl.set(URL.createObjectURL(blob)),
            error: () => this.fail(),
        });
    }

    /** Downloads the PDF the dialog shows. */
    download(): void {
        const url = this.slidesUrl();
        if (url) {
            this.fileService.downloadFile(url);
        }
    }

    private fail(): void {
        this.revokeBlobUrl();
        this.pdfUrl.set(undefined);
        this.loadFailed.set(true);
    }

    private revokeBlobUrl(): void {
        const url = this.pdfUrl();
        if (url?.startsWith('blob:')) {
            URL.revokeObjectURL(url);
        }
    }
}
