import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockPipe, MockProvider } from 'ng-mocks';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { of } from 'rxjs';
import { Competency, CompetencyLectureUnitLink, CompetencyProgress, CompetencyStatus, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { ActivatedRoute } from '@angular/router';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseCompetenciesComponent } from 'app/atlas/overview/course-competencies/course-competencies.component';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { CompetencyCardStubComponent } from 'test/helpers/stubs/atlas/competency-card-stub.component';
import { CompetencyCardComponent } from 'app/atlas/overview/competency-card/competency-card.component';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ScienceService } from 'app/foundation/science/science.service';

class MockActivatedRoute {
    parent: any;
    params: any;

    constructor(options: { parent?: any; params?: any }) {
        this.parent = options.parent;
        this.params = options.params;
    }
}

const mockActivatedRoute = new MockActivatedRoute({
    parent: new MockActivatedRoute({
        parent: new MockActivatedRoute({
            params: of({ courseId: '1' }),
        }),
    }),
});
describe('CourseCompetencies', () => {
    let courseCompetenciesComponentFixture: ComponentFixture<CourseCompetenciesComponent>;
    let courseCompetenciesComponent: CourseCompetenciesComponent;
    let courseCompetencyService: CourseCompetencyService;
    const mockCourseStorageService = {
        getCourse: () => {},
        setCourses: () => {},
        subscribeToCourseUpdates: () => of(),
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CourseCompetenciesComponent, MockPipe(ArtemisTranslatePipe), CompetencyCardStubComponent],
            declarations: [],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(AlertService),
                { provide: CourseStorageService, useValue: mockCourseStorageService },
                MockProvider(CompetencyService),
                { provide: AccountService, useClass: MockAccountService },
                {
                    provide: ActivatedRoute,
                    useValue: mockActivatedRoute,
                },
                { provide: TranslateService, useClass: MockTranslateService },
                MockProvider(ScienceService),
            ],
        })
            .overrideComponent(CourseCompetenciesComponent, {
                remove: { imports: [CompetencyCardComponent] },
                add: { imports: [CompetencyCardStubComponent] },
            })
            .compileComponents();

        courseCompetenciesComponentFixture = TestBed.createComponent(CourseCompetenciesComponent);
        courseCompetenciesComponent = courseCompetenciesComponentFixture.componentInstance;
        courseCompetenciesComponentFixture.componentRef.setInput('courseId', 1);
        courseCompetencyService = TestBed.inject(CourseCompetencyService);
        const accountService = TestBed.inject(AccountService);
        const user = new User();
        user.login = 'testUser';
        accountService.userIdentity.set(user);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        courseCompetenciesComponentFixture.detectChanges();
        expect(courseCompetenciesComponent).toBeDefined();
        // Input is now a signal; route param is used directly for logging only
    });

    it('should filter competencies by status and count them per status', () => {
        const notStarted = { id: 1 } as Competency;
        const inProgress = { id: 2, userProgress: [{ progress: 40, confidence: 1 }] } as Competency;
        const mastered = { id: 3, userProgress: [{ progress: 100, confidence: 1 }] } as Competency;
        courseCompetenciesComponent.competencies.set([notStarted, inProgress, mastered]);

        expect(courseCompetenciesComponent.statusFilterOptions().map((option) => option.count)).toEqual([3, 1, 1, 1]);
        expect(courseCompetenciesComponent.filteredCompetencies()).toEqual([notStarted, inProgress, mastered]);

        courseCompetenciesComponent.statusFilter.set(CompetencyStatus.IN_PROGRESS);
        expect(courseCompetenciesComponent.filteredCompetencies()).toEqual([inProgress]);
    });

    it('should apply the status filter to prerequisites and include them in the counts', () => {
        const inProgress = { id: 1, userProgress: [{ progress: 40, confidence: 1 }] } as Competency;
        const notStartedPrerequisite = { id: 2 } as Prerequisite;
        const masteredPrerequisite = { id: 3, userProgress: [{ progress: 100, confidence: 1 }] } as Prerequisite;
        courseCompetenciesComponent.competencies.set([inProgress]);
        courseCompetenciesComponent.prerequisites.set([notStartedPrerequisite, masteredPrerequisite]);

        expect(courseCompetenciesComponent.statusFilterOptions().map((option) => option.count)).toEqual([3, 1, 1, 1]);
        expect(courseCompetenciesComponent.filteredPrerequisites()).toEqual([notStartedPrerequisite, masteredPrerequisite]);

        courseCompetenciesComponent.statusFilter.set(CompetencyStatus.MASTERED);
        expect(courseCompetenciesComponent.filteredPrerequisites()).toEqual([masteredPrerequisite]);

        courseCompetenciesComponent.statusFilter.set(CompetencyStatus.IN_PROGRESS);
        expect(courseCompetenciesComponent.filteredPrerequisites()).toEqual([]);
    });

    it('should count mastered prerequisites apart from the competencies', () => {
        const masteredCompetency = { id: 1, type: CourseCompetencyType.COMPETENCY, masteryThreshold: 80, userProgress: [{ progress: 85, confidence: 1 }] } as Competency;
        const masteredPrerequisite = { id: 2, type: CourseCompetencyType.PREREQUISITE, userProgress: [{ progress: 100, confidence: 1 }] } as Prerequisite;
        const openPrerequisite = { id: 3, type: CourseCompetencyType.PREREQUISITE } as Prerequisite;
        vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(
            of(new HttpResponse({ body: [masteredCompetency, masteredPrerequisite, openPrerequisite], status: 200 })),
        );
        courseCompetenciesComponentFixture.detectChanges();

        const element: HTMLElement = courseCompetenciesComponentFixture.nativeElement;
        expect(element.querySelector('[data-testid="competencies-mastered-count"]')?.textContent?.trim()).toBe('1 / 1');
        expect(element.querySelector('[data-testid="prerequisites-mastered-count"]')?.textContent?.trim()).toBe('1 / 2');
    });

    it('should not show a prerequisite count in courses without prerequisites', () => {
        vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(
            of(new HttpResponse({ body: [{ id: 1, type: CourseCompetencyType.COMPETENCY } as Competency], status: 200 })),
        );
        courseCompetenciesComponentFixture.detectChanges();

        expect(courseCompetenciesComponentFixture.nativeElement.querySelector('[data-testid="prerequisites-mastered-count"]')).toBeNull();
    });

    it('should show a message when no competency or prerequisite has the selected status', () => {
        vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(
            of(new HttpResponse({ body: [{ id: 1, type: CourseCompetencyType.COMPETENCY } as Competency], status: 200 })),
        );
        courseCompetenciesComponentFixture.detectChanges();
        expect(courseCompetenciesComponentFixture.nativeElement.querySelector('[data-testid="competency-filter-empty"]')).toBeNull();

        courseCompetenciesComponent.statusFilter.set(CompetencyStatus.MASTERED);
        courseCompetenciesComponentFixture.detectChanges();
        expect(courseCompetenciesComponentFixture.nativeElement.querySelector('[data-testid="competency-filter-empty"]')).not.toBeNull();
    });

    it('should create all cards anew when the status filter changes, so every progress ring animates', () => {
        const mastered = { id: 1, type: CourseCompetencyType.COMPETENCY, userProgress: [{ progress: 100, confidence: 1 }] } as Competency;
        const notStarted = { id: 2, type: CourseCompetencyType.COMPETENCY } as Competency;
        vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(of(new HttpResponse({ body: [mastered, notStarted], status: 200 })));
        courseCompetenciesComponentFixture.detectChanges();
        const firstCard = () => courseCompetenciesComponentFixture.nativeElement.querySelector('jhi-competency-card');
        const cardShownForAll = firstCard();

        courseCompetenciesComponent.statusFilter.set(CompetencyStatus.MASTERED);
        courseCompetenciesComponentFixture.detectChanges();

        expect(courseCompetenciesComponentFixture.nativeElement.querySelectorAll('jhi-competency-card')).toHaveLength(1);
        expect(firstCard()).not.toBe(cardShownForAll);
    });

    it('should show prerequisites expanded by default and let the student collapse them', () => {
        vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(
            of(new HttpResponse({ body: [{ id: 1, type: CourseCompetencyType.PREREQUISITE } as Prerequisite], status: 200 })),
        );
        courseCompetenciesComponentFixture.detectChanges();

        const toggle: HTMLElement = courseCompetenciesComponentFixture.nativeElement.querySelector('[data-testid="prerequisites-toggle"]');
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(courseCompetenciesComponentFixture.nativeElement.querySelectorAll('jhi-competency-card')).toHaveLength(1);

        toggle.click();
        courseCompetenciesComponentFixture.detectChanges();

        expect(toggle.getAttribute('aria-expanded')).toBe('false');
        expect(courseCompetenciesComponentFixture.nativeElement.querySelectorAll('jhi-competency-card')).toHaveLength(0);
    });

    it('should load prerequisites and competencies (with associated progress) and display a card for each of them', () => {
        const competency: Competency = new Competency();
        const textUnit = new TextUnit();
        competency.id = 1;
        competency.description = 'test';
        competency.lectureUnitLinks = [new CompetencyLectureUnitLink(competency, textUnit, 1)];
        competency.userProgress = [{ progress: 70, confidence: 45 } as CompetencyProgress];

        const getAllCourseCompetenciesForCourseSpy = vi.spyOn(courseCompetencyService, 'getAllForCourse').mockReturnValue(
            of(
                new HttpResponse({
                    body: [competency, { type: CourseCompetencyType.COMPETENCY }, { type: CourseCompetencyType.PREREQUISITE } as Prerequisite],
                    status: 200,
                }),
            ),
        );
        vi.spyOn(mockCourseStorageService, 'getCourse').mockReturnValue({} as any);

        courseCompetenciesComponentFixture.detectChanges();

        expect(getAllCourseCompetenciesForCourseSpy).toHaveBeenCalledOnce();
        expect(courseCompetenciesComponent.competencies()).toHaveLength(2);
    });
});
