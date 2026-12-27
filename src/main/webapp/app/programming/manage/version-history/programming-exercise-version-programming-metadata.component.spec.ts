import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProgrammingExerciseVersionProgrammingMetadataComponent } from 'app/programming/manage/version-history/programming-exercise-version-programming-metadata.component';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ActivatedRoute } from '@angular/router';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { vi } from 'vitest';
import dayjs from 'dayjs/esm';

describe('ProgrammingExerciseVersionProgrammingMetadataComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseVersionProgrammingMetadataComponent>;
    let component: ProgrammingExerciseVersionProgrammingMetadataComponent;

    const courseRoute = {
        snapshot: { params: { courseId: '1', exerciseId: '42' } },
        parent: null,
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ProgrammingExerciseVersionProgrammingMetadataComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: courseRoute },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ProgrammingExerciseVersionProgrammingMetadataComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            projectType: 'PLAIN_GRADLE',
            packageName: 'de.test',
            projectKey: 'PROG',
            allowOfflineIde: true,
            staticCodeAnalysisEnabled: true,
            testsCommitId: 'abc12345deadbeef',
            templateParticipation: { id: 10, repositoryUri: 'https://repo/template', commitId: 'tmpl1234abcd5678' },
            solutionParticipation: { id: 11, repositoryUri: 'https://repo/solution', commitId: 'sol12345abcd5678' },
            testRepositoryUri: 'https://repo/tests',
        });
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should render programming-specific metadata', () => {
        const text = fixture.nativeElement.textContent;
        expect(text).toContain('JAVA');
        expect(text).toContain('PLAIN_GRADLE');
        expect(text).toContain('de.test');
        expect(text).toContain('PROG');
    });

    it('should show the build script as a code block', async () => {
        fixture.componentRef.setInput('programmingData', { programmingLanguage: 'JAVA', buildConfig: { buildScript: './gradlew test' } });
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.markdown-preview pre code')?.textContent?.trim()).toBe('./gradlew test');
        }, 5000);
    });

    it('should pre-compute commit link for course route in repositoryFields', () => {
        const commitField = component.repositoryFields().find((f) => f.kind === 'commit' && f.fullCommitHash === 'abc12345deadbeef');
        expect(commitField).toBeDefined();
        expect(commitField!.commitLink).toEqual(['/course-management', 1, 'programming-exercises', 42, 'repository', RepositoryType.TESTS, 'commit-history', 'abc12345deadbeef']);
    });

    it('should pre-compute repository view link for course route in repositoryFields', () => {
        const repoField = component.repositoryFields().find((f) => f.kind === 'repository' && f.repositoryUri === 'https://repo/template');
        expect(repoField).toBeDefined();
        expect(repoField!.repositoryViewLink).toEqual(['/course-management', 1, 'programming-exercises', 42, 'repository', RepositoryType.TEMPLATE]);
    });

    it('should pre-compute repository editor link for course route in repositoryFields', () => {
        const repoField = component.repositoryFields().find((f) => f.kind === 'repository' && f.repositoryUri === 'https://repo/template');
        expect(repoField).toBeDefined();
        expect(repoField!.repositoryEditorLink).toEqual(['/course-management', 1, 'programming-exercises', 42, 'code-editor', RepositoryType.TEMPLATE, 10]);
    });

    it('should set commitLink to undefined when commit hash is missing', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            templateParticipation: { commitId: undefined },
        });
        fixture.detectChanges();

        const commitField = component.repositoryFields().find((f) => f.kind === 'commit' && f.translatedLabel.includes('template'));
        expect(commitField).toBeDefined();
        expect(commitField!.commitLink).toBeUndefined();
    });

    it('should set repositoryEditorLink to undefined when repositoryId is missing', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            templateParticipation: { repositoryUri: 'https://repo/template' },
        });
        fixture.detectChanges();

        const repoField = component.repositoryFields().find((f) => f.kind === 'repository' && f.repositoryUri === 'https://repo/template');
        expect(repoField).toBeDefined();
        expect(repoField!.repositoryEditorLink).toBeUndefined();
    });

    it('should shorten commit hash to 8 characters in shortCommitHash', () => {
        const commitField = component.repositoryFields().find((f) => f.kind === 'commit' && f.fullCommitHash === 'abc12345deadbeef');
        expect(commitField).toBeDefined();
        expect(commitField!.shortCommitHash).toBe('abc12345');
    });

    it('should set shortCommitHash to dash for missing commit hash', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            templateParticipation: { commitId: undefined },
        });
        fixture.detectChanges();

        const commitField = component.repositoryFields().find((f) => f.kind === 'commit' && f.translatedLabel.includes('template'));
        expect(commitField).toBeDefined();
        expect(commitField!.shortCommitHash).toBe('-');
    });

    it('should use fallback label when translation key is not found', () => {
        const branchField = component.buildConfigurationFields().find((f) => f.translatedLabel === 'Branch');
        expect(branchField).toBeDefined();
    });

    it('should show the build time window of the snapshot', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            buildConfig: { advancedSettings: { buildTimeWindow: { start: '2026-10-01T10:00:00Z', end: '2026-10-01T12:00:00Z' } } },
        });
        fixture.detectChanges();

        const fields = component.buildConfigurationFields();
        const startField = fields.find((f) => f.translatedLabel.includes('buildTimeWindow.start'));
        const endField = fields.find((f) => f.translatedLabel.includes('buildTimeWindow.end'));
        expect(startField?.isEmpty).toBe(false);
        expect(startField?.displayValue).toBe(dayjs('2026-10-01T10:00:00Z').format('MMM D, YYYY HH:mm'));
        expect(endField?.displayValue).toBe(dayjs('2026-10-01T12:00:00Z').format('MMM D, YYYY HH:mm'));
    });

    it('should show dash placeholders when the snapshot has no build time window', () => {
        const fields = component.buildConfigurationFields();

        const windowFields = fields.filter((f) => f.translatedLabel.includes('buildTimeWindow'));
        expect(windowFields).toHaveLength(2);
        expect(windowFields.every((f) => f.isEmpty && f.displayValue === '-')).toBe(true);
    });

    it('should show dash placeholder for missing values', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            projectType: undefined,
        });
        fixture.detectChanges();

        const emptyField = component.languageFields().find((f) => f.translatedLabel.includes('projectType'));
        expect(emptyField).toBeDefined();
        expect(emptyField!.isEmpty).toBeTruthy();
        expect(emptyField!.displayValue).toBe('-');

        const javaField = component.languageFields().find((f) => f.displayValue === 'JAVA');
        expect(javaField).toBeDefined();
        expect(javaField!.isEmpty).toBeFalsy();
    });

    it('should detect empty values correctly via isEmpty', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            projectType: undefined,
            packageName: '',
        });
        fixture.detectChanges();

        const fields = component.languageFields();
        const langField = fields.find((f) => f.displayValue === 'JAVA');
        expect(langField!.isEmpty).toBeFalsy();

        const projectTypeField = fields.find((f) => f.translatedLabel.includes('projectType'));
        expect(projectTypeField!.isEmpty).toBeTruthy();
    });
});

describe('ProgrammingExerciseVersionProgrammingMetadataComponent (exam route)', () => {
    let fixture: ComponentFixture<ProgrammingExerciseVersionProgrammingMetadataComponent>;
    let component: ProgrammingExerciseVersionProgrammingMetadataComponent;

    beforeEach(async () => {
        const examRoute = {
            snapshot: { params: { courseId: '1', exerciseId: '42', examId: '5', exerciseGroupId: '3' } },
            parent: null,
        };

        await TestBed.configureTestingModule({
            imports: [ProgrammingExerciseVersionProgrammingMetadataComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: examRoute },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ProgrammingExerciseVersionProgrammingMetadataComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            testsCommitId: 'abc12345deadbeef',
        });
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should pre-compute commit link for exam route', () => {
        const commitField = component.repositoryFields().find((f) => f.kind === 'commit' && f.fullCommitHash === 'abc12345deadbeef');
        expect(commitField).toBeDefined();
        expect(commitField!.commitLink).toEqual([
            '/course-management',
            1,
            'exams',
            5,
            'exercise-groups',
            3,
            'programming-exercises',
            42,
            'repository',
            RepositoryType.TESTS,
            'commit-history',
            'abc12345deadbeef',
        ]);
    });

    it('should pre-compute repository view link for exam route', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            templateParticipation: { repositoryUri: 'https://repo/template' },
        });
        fixture.detectChanges();

        const repoField = component.repositoryFields().find((f) => f.kind === 'repository' && f.repositoryUri === 'https://repo/template');
        expect(repoField).toBeDefined();
        expect(repoField!.repositoryViewLink).toEqual([
            '/course-management',
            1,
            'exams',
            5,
            'exercise-groups',
            3,
            'programming-exercises',
            42,
            'repository',
            RepositoryType.TEMPLATE,
        ]);
    });

    it('should pre-compute repository editor link for exam route', () => {
        fixture.componentRef.setInput('programmingData', {
            programmingLanguage: 'JAVA',
            solutionParticipation: { id: 11, repositoryUri: 'https://repo/sol' },
        });
        fixture.detectChanges();

        const repoField = component.repositoryFields().find((f) => f.kind === 'repository' && f.repositoryUri === 'https://repo/sol');
        expect(repoField).toBeDefined();
        expect(repoField!.repositoryEditorLink).toEqual([
            '/course-management',
            1,
            'exams',
            5,
            'exercise-groups',
            3,
            'programming-exercises',
            42,
            'code-editor',
            RepositoryType.SOLUTION,
            11,
        ]);
    });
});
