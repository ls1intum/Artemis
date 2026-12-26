import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProvider } from 'ng-mocks';
import { ActivatedRoute } from '@angular/router';
import { of } from 'rxjs';

import { ProgrammingExerciseInformationComponent } from 'app/programming/manage/update/update-components/information/programming-exercise-information.component';
import { By } from '@angular/platform-browser';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { MockExerciseService } from 'test/helpers/mocks/service/mock-exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';

describe('ProgrammingExerciseInformationComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseInformationComponent>;
    let comp: ProgrammingExerciseInformationComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                MockProvider(AlertService),
                { provide: ActivatedRoute, useValue: { queryParams: of({}) } },
                { provide: ExerciseService, useValue: MockExerciseService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        fixture = TestBed.createComponent(ProgrammingExerciseInformationComponent);
        comp = fixture.componentInstance;

        fixture.componentRef.setInput('programmingExercise', new ProgrammingExercise(undefined, undefined));
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', {
            shortName: true,
            categories: true,
        });
        fixture.componentRef.setInput('isSimpleMode', false);
        fixture.componentRef.setInput('isExamMode', false);
        fixture.componentRef.setInput('isImport', false);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', programmingExerciseCreationConfigMock);
        comp.programmingExercise().buildConfig = new ProgrammingExerciseBuildConfig();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it('has the fields in the order in which they are shown', async () => {
        const exercise = comp.programmingExercise();
        exercise.course = { courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING };
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { title: true, channelName: true, shortName: true, categories: true, difficulty: true });
        await fixture.whenStable();
        const grid = fixture.nativeElement.querySelector('.form-fields') as HTMLElement;
        const fields = Array.from(grid.querySelectorAll('input, [data-testid="difficulty-picker"]')).map((field) => field.id || field.getAttribute('data-testid'));
        expect(fields).toEqual(['field_title', 'field_shortName', 'field_channel_name', 'field_categories', 'difficulty-picker']);
    });

    it.each([true, false])('shows the difficulty in both modes (simple: %s)', (simple) => {
        fixture.componentRef.setInput('isSimpleMode', simple);
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { shortName: !simple, difficulty: true });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelectorAll('jhi-programming-exercise-difficulty')).toHaveLength(1);
        expect(fixture.nativeElement.querySelector('jhi-programming-exercise-repository-and-build-plan-details')).toBeNull();
    });

    it('tells the form whether the short name is valid', async () => {
        fixture.componentRef.setInput('programmingExerciseCreationConfig', { ...programmingExerciseCreationConfigMock, shortNamePattern: /^[A-Za-z]+$/ });
        fixture.detectChanges();
        await fixture.whenStable();
        const shortName = fixture.nativeElement.querySelector('#field_shortName') as HTMLInputElement;
        for (const [value, valid] of [
            ['Target', true],
            ['no spaces', false],
        ] as const) {
            shortName.value = value;
            shortName.dispatchEvent(new Event('input'));
            await fixture.whenStable();
            expect(comp.isShortNameFieldValid()).toBe(valid);
        }
    });

    describe('shortName generation effect', () => {
        it('should use name from import', () => {
            comp.programmingExercise().shortName = 'l01e01';
            fixture.componentRef.setInput('isSimpleMode', false);
            fixture.componentRef.setInput('isImport', true);

            comp.programmingExercise().title = 'Test Exercise';
            fixture.changeDetectorRef.detectChanges();

            expect(comp.programmingExercise().shortName).toBe('l01e01');
        });

        it('should derive shortname from title', () => {
            fixture.componentRef.setInput('isSimpleMode', true);

            comp.programmingExercise().title = 'Test Exercise';
            fixture.changeDetectorRef.detectChanges();

            expect(comp.programmingExercise().shortName).toMatch('TestExercise');
        });

        it('should derive shortname when the title changes via the title component output (simple mode)', () => {
            // Regression: typing a title must auto-generate the short name in simple mode. This goes through the real
            // (onTitleChange) output binding of jhi-exercise-title-channel-name instead of setting the title property
            // directly, so it covers the reactive wiring (output binding -> updateShortName -> generation effect).
            fixture.componentRef.setInput('isSimpleMode', true);
            fixture.detectChanges();

            const titleComponent = fixture.debugElement.query(By.directive(ExerciseTitleChannelNameComponent)).componentInstance as ExerciseTitleChannelNameComponent;
            titleComponent.updateTitle('My New Exercise');
            fixture.detectChanges();

            expect(comp.programmingExercise().shortName).toMatch('MyNewExercise');
        });

        describe('field in the simple mode', () => {
            const shortName = () => fixture.nativeElement.querySelector('#field_shortName') as HTMLInputElement | null;
            const enterTitle = async (title: string) => {
                comp.programmingExercise().title = title;
                comp.updateShortName(title);
                await fixture.whenStable();
                await fixture.whenStable();
            };

            beforeEach(async () => {
                fixture.componentRef.setInput('isSimpleMode', true);
                fixture.componentRef.setInput('isEditFieldDisplayedRecord', { shortName: false });
                comp.programmingExercise().title = undefined;
                comp.programmingExercise().shortName = undefined;
                fixture.detectChanges();
                await fixture.whenStable();
            });

            it('is hidden without a title and while the title yields a short name', async () => {
                expect(shortName()).toBeNull();
                await enterTitle('Sorting Lists');
                expect(comp.programmingExercise().shortName).toBe('SortingLists');
                expect(shortName()).toBeNull();
            });

            it('never appears while an ordinary title is typed', async () => {
                const title = 'Sorting';
                for (let length = 1; length <= title.length; length++) {
                    await enterTitle(title.slice(0, length));
                    expect(shortName(), title.slice(0, length)).toBeNull();
                }
                expect(comp.programmingExercise().shortName).toBe('Sorting');
            });

            it('derives a name from a title of three characters', async () => {
                await enterTitle('Abc');
                expect(comp.programmingExercise().shortName).toBe('Abc');
                expect(shortName()).toBeNull();
            });

            it.each(['日本語', '日本語の課題', '123 Sorting'])('is shown for the title %s, which yields none', async (title) => {
                await enterTitle(title);
                expect(comp.programmingExercise().shortName).toBeUndefined();
                expect(shortName()).not.toBeNull();
            });

            const enterShortName = async (value: string) => {
                shortName()!.value = value;
                shortName()!.dispatchEvent(new Event('input'));
                await fixture.whenStable();
            };
            const leaveShortName = async () => {
                shortName()!.dispatchEvent(new Event('blur'));
                await fixture.whenStable();
            };

            // An unfinished or taken name is reported by the field and not changed silently.
            it.each(['kadai', 'ka', 'ka-dai', 'taken'])('keeps the short name %s that the user enters when the title yields another one', async (name) => {
                comp.alreadyUsedShortNames.set(new Set(['taken']));
                await enterTitle('日本語の課題');
                await enterShortName(name);
                await leaveShortName();
                for (const title of ['日本語の課題 1', '日本語の課題 Teil A', 'Sorting Lists']) {
                    await enterTitle(title);
                    expect(comp.programmingExercise().shortName).toBe(name);
                    expect(shortName()!.value).toBe(name);
                }
            });

            it('returns to the derived short name when the user leaves the field empty', async () => {
                await enterTitle('日本語の課題');
                await enterShortName('kadai');
                await enterTitle('Sorting Lists');
                await enterShortName('');
                expect(shortName()).not.toBeNull();
                await leaveShortName();
                expect(comp.programmingExercise().shortName).toBe('SortingLists');
                expect(shortName()).toBeNull();
                await enterTitle('Sorting Numbers');
                expect(comp.programmingExercise().shortName).toBe('SortingNumbers');
            });

            it('stays when the user leaves it empty and the title yields no short name', async () => {
                await enterTitle('日本語の課題');
                await enterShortName('kadai');
                await enterShortName('');
                await leaveShortName();
                expect(comp.programmingExercise().shortName).toBeFalsy();
                expect(shortName()).not.toBeNull();
            });

            it('hides a short name that was entered in the advanced mode', async () => {
                fixture.componentRef.setInput('programmingExerciseCreationConfig', { ...programmingExerciseCreationConfigMock, shortNamePattern: /^[A-Za-z]+$/ });
                fixture.componentRef.setInput('isSimpleMode', false);
                fixture.componentRef.setInput('isEditFieldDisplayedRecord', { shortName: true });
                await fixture.whenStable();
                await enterShortName('advanced');
                fixture.componentRef.setInput('isSimpleMode', true);
                fixture.componentRef.setInput('isEditFieldDisplayedRecord', { shortName: false });
                await fixture.whenStable();
                expect(shortName()).toBeNull();
                await enterTitle('Sorting Lists');
                expect(comp.programmingExercise().shortName).toBe('advanced');
                expect(shortName()).toBeNull();
            });

            it('is not shown for a saved exercise, whose short name cannot change', async () => {
                fixture.componentRef.setInput('programmingExerciseCreationConfig', { ...programmingExerciseCreationConfigMock, isEdit: true });
                await enterTitle('Abc');
                expect(shortName()).toBeNull();
            });
        });

        it('should derive shortname from title when directly derived shortname is already taken', () => {
            fixture.componentRef.setInput('isSimpleMode', true);
            comp.alreadyUsedShortNames.set(new Set(['TestExercise']));

            comp.programmingExercise().title = 'Test Exercise';
            fixture.changeDetectorRef.detectChanges();

            expect(comp.programmingExercise().shortName).toMatch('TestExercise1');
        });

        it('should truncate auto-generated short names to PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH', () => {
            fixture.componentRef.setInput('isSimpleMode', true);

            // 50-char title sanitises to 50 chars, must be truncated to 36.
            comp.programmingExercise().title = 'A'.repeat(50);
            fixture.changeDetectorRef.detectChanges();

            expect(comp.programmingExercise().shortName!).toHaveLength(36);
            expect(comp.programmingExercise().shortName).toBe('A'.repeat(36));
        });

        it('should truncate the base when adding a uniqueness suffix would exceed the max length', () => {
            fixture.componentRef.setInput('isSimpleMode', true);
            // Pre-load the truncated 36-char base so the generator must add a numeric suffix while keeping length <= 36.
            comp.alreadyUsedShortNames.set(new Set(['A'.repeat(36)]));

            comp.programmingExercise().title = 'A'.repeat(50);
            fixture.changeDetectorRef.detectChanges();

            expect(comp.programmingExercise().shortName!).toHaveLength(36);
            expect(comp.programmingExercise().shortName).toBe('A'.repeat(35) + '1');
        });
    });
});
