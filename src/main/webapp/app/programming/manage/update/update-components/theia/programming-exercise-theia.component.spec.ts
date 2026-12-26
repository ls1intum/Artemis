import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MockDirective, MockPipe } from 'ng-mocks';
import { ActivatedRoute } from '@angular/router';
import { Subject, of } from 'rxjs';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { OnlineIdeExperienceLevel } from 'app/programming/shared/entities/programming-exercise-build.config';
import { ProgrammingExerciseTheiaComponent } from 'app/programming/manage/update/update-components/theia/programming-exercise-theia.component';
import { TheiaService } from 'app/programming/shared/services/theia.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ProgrammingExerciseTheiaComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseTheiaComponent>;
    let comp: ProgrammingExerciseTheiaComponent;

    let theiaServiceMock!: { getTheiaImages: ReturnType<typeof vi.fn> };

    beforeEach(() => {
        theiaServiceMock = {
            // Default to an empty observable so the reload effect, which runs on the first
            // change detection, has a valid observable to subscribe to.
            getTheiaImages: vi.fn().mockReturnValue(of({})),
        };
        TestBed.configureTestingModule({
            imports: [ProgrammingExerciseTheiaComponent, MockPipe(ArtemisTranslatePipe), MockDirective(TranslateDirective)],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: { queryParams: of({}) },
                },
                {
                    provide: TheiaService,
                    useValue: theiaServiceMock,
                },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });

        fixture = TestBed.createComponent(ProgrammingExerciseTheiaComponent);
        comp = fixture.componentInstance;
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.allowOnlineIde = true;
        fixture.componentRef.setInput('programmingLanguage', ProgrammingLanguage.JAVA);
        fixture.componentRef.setInput('programmingExercise', programmingExercise);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it('should have no selectedImage when no image is available', () => {
        theiaServiceMock.getTheiaImages.mockReturnValue(of({}));
        fixture.detectChanges();
        comp.loadTheiaImages();
        expect(comp.programmingExercise().buildConfig?.theiaImage).toBeUndefined();
    });

    it('should explain in the closed image picker that no image is available', () => {
        theiaServiceMock.getTheiaImages.mockReturnValue(of({}));
        fixture.detectChanges();
        comp.loadTheiaImages();
        fixture.detectChanges();
        const trigger: HTMLElement = fixture.nativeElement.querySelector('#field_theiaImage');
        expect(trigger.textContent).toContain('artemisApp.programmingExercise.theiaImage.noImageAvailable');
    });

    it('should show the selected image, not the explanation, when images are available', () => {
        theiaServiceMock.getTheiaImages.mockReturnValue(of({ 'Java-17': 'test-url' }));
        fixture.detectChanges();
        comp.loadTheiaImages();
        fixture.detectChanges();
        const trigger: HTMLElement = fixture.nativeElement.querySelector('#field_theiaImage');
        expect(trigger.textContent).not.toContain('noImageAvailable');
    });

    it('should select first image when none was selected', () => {
        theiaServiceMock.getTheiaImages.mockReturnValue(
            of({
                'Java-17': 'test-url',
                'Java-Test': 'test-url-2',
            }),
        );
        fixture.detectChanges();
        comp.loadTheiaImages();
        expect(comp.programmingExercise().buildConfig?.theiaImage).toMatch('test-url');
    });

    it('should not overwrite selected image when others are loaded', () => {
        comp.programmingExercise().buildConfig!.theiaImage = 'test-url-2';
        theiaServiceMock.getTheiaImages.mockReturnValue(
            of({
                'Java-17': 'test-url',
                'Java-Test': 'test-url-2',
            }),
        );
        fixture.detectChanges();
        comp.loadTheiaImages();
        expect(comp.programmingExercise().buildConfig?.theiaImage).toMatch('test-url-2');
    });

    it('ignores a late response for the previous language', () => {
        const [javaImages, pythonImages] = [new Subject<object>(), new Subject<object>()];
        theiaServiceMock.getTheiaImages.mockImplementation((language) => (language === ProgrammingLanguage.JAVA ? javaImages : pythonImages));
        fixture.detectChanges();
        fixture.componentRef.setInput('programmingLanguage', ProgrammingLanguage.PYTHON);
        fixture.detectChanges();
        javaImages.next({ 'Java 17': 'java-17' });
        pythonImages.next({ 'Python 3': 'python-3' });
        expect(comp.programmingExercise().buildConfig?.theiaImage).toBe('python-3');
    });

    it('labels the image select', () => {
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('label[for="field_theiaImage"]').getAttribute('jhiTranslate')).toBe('artemisApp.programmingExercise.theiaImage.title');
    });

    it('should offer every experience level and leave the level unset by default', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        expect(fixture.nativeElement.querySelector('[data-testid="online-ide-experience-level"]')).not.toBeNull();
        expect(comp.experienceLevelOptions()).toHaveLength(4);
        expect(comp.experienceLevels).toEqual([OnlineIdeExperienceLevel.BEGINNER, OnlineIdeExperienceLevel.ADVANCED, OnlineIdeExperienceLevel.EXPERT]);
        expect(comp.programmingExercise().buildConfig?.onlineIdeExperienceLevel).toBeUndefined();
    });

    it('should store the selected experience level in the build config', () => {
        fixture.detectChanges();

        comp.onExperienceLevelChange(OnlineIdeExperienceLevel.BEGINNER);
        expect(comp.programmingExercise().buildConfig?.onlineIdeExperienceLevel).toBe(OnlineIdeExperienceLevel.BEGINNER);

        comp.onExperienceLevelChange(undefined);
        expect(comp.programmingExercise().buildConfig?.onlineIdeExperienceLevel).toBeUndefined();
    });
});
