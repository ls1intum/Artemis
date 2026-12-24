import { Component, InputSignal, ModelSignal, WritableSignal, inject, input, model, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faFileExport } from '@fortawesome/free-solid-svg-icons/faFileExport';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExamUserApi } from 'app/openapi/api/exam-user-api';
import { ExportExamUser } from 'app/openapi/model/export-exam-user';
import { TranslateService } from '@ngx-translate/core';
import Papa from 'papaparse';

@Component({
    selector: 'jhi-students-export-dialog',
    templateUrl: './students-export-dialog.component.html',
    imports: [FormsModule, TranslateDirective, ArtemisTranslatePipe, FaIconComponent, TumAetUiButtonDirective, TumAetUiDialogComponent, TumAetUiMessageComponent],
})
export class StudentsExportDialogComponent {
    private readonly translateService: TranslateService = inject(TranslateService);
    private readonly examUserApi: ExamUserApi = inject(ExamUserApi);

    protected readonly faBan = faBan;
    protected readonly faFileExport = faFileExport;

    protected dialogVisible: ModelSignal<boolean> = model(false);
    protected lastExportAttemptFailed: WritableSignal<boolean> = signal(false);

    courseId: InputSignal<number> = input.required();
    exam: InputSignal<Exam> = input.required();

    openDialog(): void {
        this.lastExportAttemptFailed.set(false);
        this.dialogVisible.set(true);
    }

    closeDialog(): void {
        this.lastExportAttemptFailed.set(false);
        this.dialogVisible.set(false);
    }

    private downloadBlob(blob: Blob, filename: string): void {
        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = filename;
        anchor.click();
        URL.revokeObjectURL(url);
    }

    exportUsers(): void {
        this.examUserApi.exportExamUsers(this.courseId(), this.exam().id!).subscribe({
            next: (exportExamUsers: ExportExamUser[]) => {
                const csvBlob: Blob = this.createCsv(exportExamUsers);
                this.downloadBlob(csvBlob, `exam-${this.exam().id}-students.csv`);
                this.closeDialog();
            },
            error: (_error) => {
                this.lastExportAttemptFailed.set(true);
            },
        });
    }

    /**
     * Sanitizes a csv entry to avoid accidental or malicious spreadsheet execution
     *
     * OWASP recommends prepending a tab to avoid spreadsheet, and especially Excel, formula execution:
     * https://owasp.org/www-community/attacks/CSV_Injection
     *
     * @param value a field of a csv row
     * @private
     */
    private sanitizeCsvValue(value?: string): string | undefined {
        return value && /^[=+\-@]/.test(value) ? `\t${value}` : value;
    }

    private createCsv(data: ExportExamUser[]): Blob {
        const header: string[] = [
            this.translateService.instant('artemisApp.exam.examUsers.export.header.matriculationNumber'),
            this.translateService.instant('artemisApp.exam.examUsers.export.header.login'),
            this.translateService.instant('artemisApp.exam.examUsers.export.header.name'),
            this.translateService.instant('artemisApp.exam.examUsers.export.header.email'),
            this.translateService.instant('artemisApp.exam.examUsers.export.header.room'),
            this.translateService.instant('artemisApp.exam.examUsers.export.header.seat'),
            this.translateService.instant('artemisApp.exam.examUsers.export.header.fullLocation'),
        ];

        const rows = data.map((examUser) => [
            this.sanitizeCsvValue(examUser.matriculationNumber),
            this.sanitizeCsvValue(examUser.login),
            this.sanitizeCsvValue(examUser.name),
            this.sanitizeCsvValue(examUser.email),
            this.sanitizeCsvValue(examUser.room),
            this.sanitizeCsvValue(examUser.seat),
            this.sanitizeCsvValue(examUser.room ? `${this.exam().title}: ${examUser.fullLocation ?? ''}: ${examUser.seat ?? ''}` : undefined),
        ]);

        const csv: string = Papa.unparse([header, ...rows], {
            quotes: true,
            delimiter: ';',
        });

        return new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    }
}
