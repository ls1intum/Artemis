import { HttpErrorResponse, HttpInterceptorFn, HttpResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BreakpointObserver, BreakpointState } from '@angular/cdk/layout';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiPopoverComponent } from '@tumaet/ui-angular/popover';
import { ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { AccountService } from 'app/core/auth/account.service';
import { MODULE_FEATURE_THEIA } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { Ide } from 'app/account/user/settings/exercises/ide-preferences/ide.model';
import { IdeSettingsService } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.service';
import { SshService } from 'app/account/user/settings/credentials/ssh-settings/ssh.service';
import { User } from 'app/account/user/user.model';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { CodeButtonComponent, type GitTokenSourceInfo } from './code-button.component';
import { RepositoryAuthenticationMethod } from './repository-authentication-method.model';
import { GetUserSshPublicKeyDTO } from 'app/account/user/settings/credentials/ssh-settings/dto/get-user-ssh-public-key.dto';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import dayjs from 'dayjs/esm';
import { BehaviorSubject, Observable, Subject, of, throwError } from 'rxjs';
import { Mock, Mocked, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';

const STUDENT_TOKEN_URL = '/api/account/student-git-token';
const LOAD_STUDENT_TOKEN = `GET text ${STUDENT_TOKEN_URL}?participationId=7`;
const CREATE_STUDENT_TOKEN = `PUT text ${STUDENT_TOKEN_URL}?participationId=7`;

describe('CodeButtonComponent', () => {
    let fixture: ComponentFixture<CodeButtonComponent>;
    let component: CodeButtonComponent;
    let accountService: Mocked<AccountService>;
    let profileService: Mocked<ProfileService>;
    let programmingExerciseService: Mocked<ProgrammingExerciseService>;
    let ideSettingsService: Mocked<IdeSettingsService>;
    let sshService: Mocked<SshService>;
    let featureToggleService: FeatureToggleService;
    let mediumBreakpoint: BehaviorSubject<BreakpointState>;
    let extraLargeBreakpoint: BehaviorSubject<BreakpointState>;

    const exerciseId = 42;
    const repositoryUri = 'https://vcs.example.com/course/exercise.git';
    const vcsToken = 'vcpat-test-token';
    const theiaPortalURL = 'https://theia.example.com';
    const theiaImage = 'ghcr.io/example/theia:latest';
    const user = Object.assign(new User(undefined, 'student', 'Student', 'Example', 'student@example.com'), { name: 'Student Example' });

    let theiaFeatureActive: boolean;
    /** Answers the requests for the Git token of a student; the argument is the method, the type in which the answer is read, and the URL. */
    let answerStudentTokenRequest: Mock<(request: string) => Observable<HttpResponse<string>>>;
    let profileInfo: ProfileInfo;

    beforeEach(async () => {
        mediumBreakpoint = new BehaviorSubject<BreakpointState>({ matches: false, breakpoints: {} });
        extraLargeBreakpoint = new BehaviorSubject<BreakpointState>({ matches: false, breakpoints: {} });
        answerStudentTokenRequest = vi.fn();
        const studentTokenInterceptor: HttpInterceptorFn = (request, next) =>
            request.url.startsWith(STUDENT_TOKEN_URL) ? answerStudentTokenRequest(`${request.method} ${request.responseType} ${request.urlWithParams}`) : next(request);
        await TestBed.configureTestingModule({
            imports: [CodeButtonComponent],
            providers: [
                provideRouter([{ path: 'course-management', component: CodeButtonComponent }]),
                provideHttpClient(withInterceptors([studentTokenInterceptor])),
                provideHttpClientTesting(),
                { provide: TranslateService, useClass: MockTranslateService },
                {
                    provide: AccountService,
                    useValue: {
                        identity: vi.fn(),
                    },
                },
                {
                    provide: ProfileService,
                    useValue: {
                        getProfileInfo: vi.fn(),
                        isModuleFeatureActive: vi.fn(),
                    },
                },
                { provide: SshService, useValue: { getCachedUserSshPublicKeys: vi.fn() } },
                {
                    provide: ProgrammingExerciseService,
                    useValue: {
                        getTheiaConfig: vi.fn(),
                        getStaffGitToken: vi.fn(),
                        createStaffGitToken: vi.fn(),
                    },
                },
                { provide: IdeSettingsService, useValue: { loadIdePreferences: vi.fn() } },
                {
                    provide: BreakpointObserver,
                    useValue: {
                        observe: vi.fn((breakpoint: string) => (breakpoint === '(min-width: 768px)' ? mediumBreakpoint : extraLargeBreakpoint)),
                        isMatched: vi.fn(() => false),
                    },
                },
            ],
        }).compileComponents();

        accountService = TestBed.inject(AccountService) as Mocked<AccountService>;
        profileService = TestBed.inject(ProfileService) as Mocked<ProfileService>;
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService) as Mocked<ProgrammingExerciseService>;
        ideSettingsService = TestBed.inject(IdeSettingsService) as Mocked<IdeSettingsService>;
        sshService = TestBed.inject(SshService) as Mocked<SshService>;
        featureToggleService = TestBed.inject(FeatureToggleService);

        theiaFeatureActive = true;
        profileInfo = {
            repositoryAuthenticationMechanisms: [RepositoryAuthenticationMethod.Token],
            theiaPortalURL,
        } as ProfileInfo;
        profileService.getProfileInfo.mockImplementation(() => profileInfo);
        profileService.isModuleFeatureActive.mockImplementation((feature) => feature === MODULE_FEATURE_THEIA && theiaFeatureActive);
        accountService.identity.mockResolvedValue(user);
        answerStudentTokenRequest.mockReturnValue(of(new HttpResponse({ body: vcsToken })));
        ideSettingsService.loadIdePreferences.mockResolvedValue(new Map());
        programmingExerciseService.getTheiaConfig.mockReturnValue(of({ theiaImage }));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    function createComponent(
        allowOnlineIde = true,
        programmingLanguage: ProgrammingLanguage | undefined = ProgrammingLanguage.JAVA,
        componentRepositoryUri = repositoryUri,
        gitTokenSourceInfo: GitTokenSourceInfo = { tokenType: 'student', participationId: 7 },
        openPopover = true,
    ): void {
        fixture = TestBed.createComponent(CodeButtonComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('exerciseId', exerciseId);
        fixture.componentRef.setInput('repositoryUri', componentRepositoryUri);
        fixture.componentRef.setInput('gitTokenSourceInfo', gitTokenSourceInfo);
        fixture.componentRef.setInput('repositoryViewLink', ['/courses', 1, 'exercises', exerciseId, 'repository']);
        fixture.componentRef.setInput('allowOnlineIde', allowOnlineIde);
        fixture.componentRef.setInput('programmingLanguage', programmingLanguage);
        fixture.detectChanges();
        if (openPopover) {
            const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
            trigger.click();
            fixture.detectChanges();
        }
    }

    it('keeps Code focused on repository access without a browser editor action', async () => {
        createComponent(false);
        await fixture.whenStable();
        expect(document.querySelector('[data-testid="edit-repository-button"]')).toBeNull();
        expect(document.querySelector('[data-testid="open-repository-button"]')?.getAttribute('href')).toBe('/courses/1/exercises/42/repository');
    });

    it('should defer resource loading until the popover trigger is clicked', async () => {
        createComponent(false, ProgrammingLanguage.JAVA, repositoryUri, { tokenType: 'student', participationId: 7 }, false);

        expect(accountService.identity).not.toHaveBeenCalled();
        expect(answerStudentTokenRequest).not.toHaveBeenCalled();
        expect(ideSettingsService.loadIdePreferences).not.toHaveBeenCalled();
        expect(component['loadingState']()).toEqual({ status: 'idle' });

        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
        trigger.click();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(accountService.identity).toHaveBeenCalledOnce();
        expect(answerStudentTokenRequest).toHaveBeenCalledExactlyOnceWith(LOAD_STUDENT_TOKEN);
        expect(ideSettingsService.loadIdePreferences).toHaveBeenCalledOnce();
    });

    it('should reset alternative options when the popover closes', async () => {
        createComponent(false);
        await fixture.whenStable();
        const popover = fixture.debugElement.query(By.directive(TumAetUiPopoverComponent)).componentInstance as TumAetUiPopoverComponent;

        component['showAlternatives'].set(true);
        expect(popover.isOpen()).toBe(true);
        expect(component['showAlternatives']()).toBe(true);

        popover.close();
        expect(popover.isOpen()).toBe(false);
        expect(component['showAlternatives']()).toBe(false);
    });

    it('should disable trigger if disabled input is set', async () => {
        createComponent(false);
        fixture.componentRef.setInput('disabled', true);
        fixture.detectChanges();
        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
        expect(trigger.disabled).toBe(true);

        fixture.componentRef.setInput('disabled', false);
        fixture.detectChanges();
        expect(trigger.disabled).toBe(false);
    });

    it('should disable trigger if programming exercises are disabled', () => {
        createComponent(false);
        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;

        featureToggleService.initializeFeatureToggles([]);
        fixture.detectChanges();
        expect(trigger.disabled).toBe(true);

        featureToggleService.initializeFeatureToggles([FeatureToggle.ProgrammingExercises]);
        fixture.detectChanges();
        expect(trigger.disabled).toBe(false);
    });

    it.each([
        { size: 'small', expectedClass: 'tumaet:text-sm' },
        { size: 'default', expectedClass: 'tumaet:text-base' },
    ] as const)('should render the $size trigger size', ({ size, expectedClass }) => {
        createComponent(false);
        fixture.componentRef.setInput('size', size);
        fixture.detectChanges();

        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
        expect(trigger.classList).toContain(expectedClass);
    });

    it('should show the label by default', () => {
        createComponent(false);

        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
        expect(trigger.textContent).toContain('artemisApp.exerciseActions.code');
    });

    it('should hide the label below the medium breakpoint', () => {
        createComponent(false);
        fixture.componentRef.setInput('hideLabelMobile', true);
        fixture.detectChanges();
        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
        expect(trigger.textContent).not.toContain('artemisApp.exerciseActions.code');

        mediumBreakpoint.next({ matches: true, breakpoints: { '(min-width: 768px)': true } });
        fixture.detectChanges();
        expect(trigger.textContent).toContain('artemisApp.exerciseActions.code');
    });

    it('should hide the label until the extra-large breakpoint when configured', () => {
        mediumBreakpoint.next({ matches: true, breakpoints: { '(min-width: 768px)': true } });
        createComponent(false);
        fixture.componentRef.setInput('hideLabelMobile', true);
        fixture.componentRef.setInput('hideLabelBreakpoint', 'xl');
        fixture.detectChanges();
        const trigger = fixture.debugElement.query(By.css('[data-testid="code-button"]')).nativeElement as HTMLButtonElement;
        expect(trigger.textContent).not.toContain('artemisApp.exerciseActions.code');

        extraLargeBreakpoint.next({ matches: true, breakpoints: { '(min-width: 1200px)': true } });
        fixture.detectChanges();
        expect(trigger.textContent).toContain('artemisApp.exerciseActions.code');
    });

    describe('git token', () => {
        const createdToken = 'new-vcpat-test-token';
        const repositoryTokenSourceInfoCases: {
            description: string;
            gitTokenSourceInfo: GitTokenSourceInfo;
            expectedRepositoryType: RepositoryType;
            expectedAuxiliaryRepositoryId: number | undefined;
            expectedParticipationId: number | undefined;
        }[] = [
            {
                description: 'student repository',
                gitTokenSourceInfo: { tokenType: 'staff', repositoryType: RepositoryType.USER, participationId: 17 },
                expectedRepositoryType: RepositoryType.USER,
                expectedAuxiliaryRepositoryId: undefined,
                expectedParticipationId: 17,
            },
            {
                description: 'template repository',
                gitTokenSourceInfo: { tokenType: 'staff', repositoryType: RepositoryType.TEMPLATE },
                expectedRepositoryType: RepositoryType.TEMPLATE,
                expectedAuxiliaryRepositoryId: undefined,
                expectedParticipationId: undefined,
            },
            {
                description: 'solution repository',
                gitTokenSourceInfo: { tokenType: 'staff', repositoryType: RepositoryType.SOLUTION },
                expectedRepositoryType: RepositoryType.SOLUTION,
                expectedAuxiliaryRepositoryId: undefined,
                expectedParticipationId: undefined,
            },
            {
                description: 'test repository',
                gitTokenSourceInfo: { tokenType: 'staff', repositoryType: RepositoryType.TESTS },
                expectedRepositoryType: RepositoryType.TESTS,
                expectedAuxiliaryRepositoryId: undefined,
                expectedParticipationId: undefined,
            },
            {
                description: 'auxiliary repository',
                gitTokenSourceInfo: { tokenType: 'staff', repositoryType: RepositoryType.AUXILIARY, auxiliaryRepositoryId: 23 },
                expectedRepositoryType: RepositoryType.AUXILIARY,
                expectedAuxiliaryRepositoryId: 23,
                expectedParticipationId: undefined,
            },
        ];

        it('should load an existing student git token without creating one', async () => {
            createComponent(false);
            await fixture.whenStable();

            expect(answerStudentTokenRequest).toHaveBeenCalledExactlyOnceWith(LOAD_STUDENT_TOKEN);
            expect(programmingExerciseService.getStaffGitToken).not.toHaveBeenCalled();
            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                authenticationMethodData: [{ authenticationMethod: RepositoryAuthenticationMethod.Token, url: `https://student:${vcsToken}@vcs.example.com/course/exercise.git` }],
            });
        });

        it('should create a student git token when none exists', async () => {
            answerStudentTokenRequest.mockImplementation((request) =>
                request === CREATE_STUDENT_TOKEN ? of(new HttpResponse({ body: createdToken })) : throwError(() => new HttpErrorResponse({ status: 404 })),
            );
            createComponent(false);
            await fixture.whenStable();

            expect(answerStudentTokenRequest.mock.calls).toEqual([[LOAD_STUDENT_TOKEN], [CREATE_STUDENT_TOKEN]]);
            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                authenticationMethodData: [
                    { authenticationMethod: RepositoryAuthenticationMethod.Token, url: `https://student:${createdToken}@vcs.example.com/course/exercise.git` },
                ],
            });
        });

        it.each(repositoryTokenSourceInfoCases)(
            'should load an existing staff git token for the $description',
            async ({ gitTokenSourceInfo, expectedRepositoryType, expectedAuxiliaryRepositoryId, expectedParticipationId }) => {
                programmingExerciseService.getStaffGitToken.mockReturnValue(of(new HttpResponse({ body: vcsToken })));
                createComponent(false, ProgrammingLanguage.JAVA, repositoryUri, gitTokenSourceInfo);
                await fixture.whenStable();

                expect(programmingExerciseService.getStaffGitToken).toHaveBeenCalledWith(
                    exerciseId,
                    expectedRepositoryType,
                    expectedAuxiliaryRepositoryId,
                    expectedParticipationId,
                );
                expect(programmingExerciseService.createStaffGitToken).not.toHaveBeenCalled();
                expect(answerStudentTokenRequest).not.toHaveBeenCalled();
                expect(component['loadingState']()).toMatchObject({
                    status: 'complete',
                    authenticationMethodData: [
                        { authenticationMethod: RepositoryAuthenticationMethod.Token, url: `https://student:${vcsToken}@vcs.example.com/course/exercise.git` },
                    ],
                });
            },
        );

        it('should create a staff git token for a solution repository when none exists', async () => {
            const gitTokenSourceInfo: GitTokenSourceInfo = { tokenType: 'staff', repositoryType: RepositoryType.SOLUTION };
            programmingExerciseService.getStaffGitToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
            programmingExerciseService.createStaffGitToken.mockReturnValue(of(new HttpResponse({ body: createdToken })));
            createComponent(false, ProgrammingLanguage.JAVA, repositoryUri, gitTokenSourceInfo);
            await fixture.whenStable();

            expect(programmingExerciseService.getStaffGitToken).toHaveBeenCalledWith(exerciseId, RepositoryType.SOLUTION, undefined, undefined);
            expect(programmingExerciseService.createStaffGitToken).toHaveBeenCalledWith(exerciseId, RepositoryType.SOLUTION, undefined, undefined);
            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                authenticationMethodData: [
                    { authenticationMethod: RepositoryAuthenticationMethod.Token, url: `https://student:${createdToken}@vcs.example.com/course/exercise.git` },
                ],
            });
        });

        it('should create a staff git token for a student repository when none exists', async () => {
            programmingExerciseService.getStaffGitToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
            programmingExerciseService.createStaffGitToken.mockReturnValue(of(new HttpResponse({ body: createdToken })));
            createComponent(false, ProgrammingLanguage.JAVA, repositoryUri, {
                tokenType: 'staff',
                repositoryType: RepositoryType.USER,
                participationId: 17,
            });
            await fixture.whenStable();

            expect(programmingExerciseService.getStaffGitToken).toHaveBeenCalledExactlyOnceWith(exerciseId, RepositoryType.USER, undefined, 17);
            expect(programmingExerciseService.createStaffGitToken).toHaveBeenCalledExactlyOnceWith(exerciseId, RepositoryType.USER, undefined, 17);
            expect(answerStudentTokenRequest).not.toHaveBeenCalled();
            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                authenticationMethodData: [
                    { authenticationMethod: RepositoryAuthenticationMethod.Token, url: `https://student:${createdToken}@vcs.example.com/course/exercise.git` },
                ],
            });
        });

        it('should expose an error when a successful token response has no token in its body', async () => {
            answerStudentTokenRequest.mockReturnValue(of(new HttpResponse<string>({ body: null })));
            createComponent(false);
            await fixture.whenStable();

            expect(answerStudentTokenRequest).toHaveBeenCalledExactlyOnceWith(LOAD_STUDENT_TOKEN);
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when a successful token creation response has no token in its body', async () => {
            answerStudentTokenRequest.mockImplementation((request) =>
                request === CREATE_STUDENT_TOKEN ? of(new HttpResponse<string>({ body: null })) : throwError(() => new HttpErrorResponse({ status: 404 })),
            );
            createComponent(false);
            await fixture.whenStable();

            expect(answerStudentTokenRequest.mock.calls).toEqual([[LOAD_STUDENT_TOKEN], [CREATE_STUDENT_TOKEN]]);
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error without creating a token when loading fails with a non-404 response', async () => {
            answerStudentTokenRequest.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            createComponent(false);
            await fixture.whenStable();

            expect(answerStudentTokenRequest).toHaveBeenCalledExactlyOnceWith(LOAD_STUDENT_TOKEN);
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error without creating a staff git token when loading fails with a non-404 response', async () => {
            programmingExerciseService.getStaffGitToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            createComponent(false, ProgrammingLanguage.JAVA, repositoryUri, { tokenType: 'staff', repositoryType: RepositoryType.TESTS });
            await fixture.whenStable();

            expect(programmingExerciseService.createStaffGitToken).not.toHaveBeenCalled();
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when creating a staff git token fails', async () => {
            programmingExerciseService.getStaffGitToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
            programmingExerciseService.createStaffGitToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
            createComponent(false, ProgrammingLanguage.JAVA, repositoryUri, { tokenType: 'staff', repositoryType: RepositoryType.SOLUTION });
            await fixture.whenStable();

            expect(programmingExerciseService.createStaffGitToken).toHaveBeenCalledExactlyOnceWith(exerciseId, RepositoryType.SOLUTION, undefined, undefined);
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });
    });

    describe('authentication method data', () => {
        const sshCloneURLTemplate = 'ssh://git@vcs.example.com:7999/';

        it('should expose an error when no user is logged in', async () => {
            accountService.identity.mockResolvedValue(undefined);
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when the user has no login, because the token URL cannot be built', async () => {
            accountService.identity.mockResolvedValue(Object.assign(new User(), user, { login: undefined }));
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose all supported authentication methods in profile order', async () => {
            profileInfo = {
                ...profileInfo,
                repositoryAuthenticationMechanisms: [
                    RepositoryAuthenticationMethod.SSH,
                    'unsupported',
                    RepositoryAuthenticationMethod.Token,
                    // Account passwords are not accepted for Git any more, so an old configuration that still lists one is ignored
                    'password',
                ],
                sshCloneURLTemplate,
            };
            sshService.getCachedUserSshPublicKeys.mockResolvedValue([]);
            createComponent(false, ProgrammingLanguage.JAVA, 'https://old-user@vcs.example.com/course/exercise.git');
            await fixture.whenStable();

            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                authenticationMethodData: [
                    {
                        authenticationMethod: RepositoryAuthenticationMethod.SSH,
                        url: 'ssh://git@vcs.example.com:7999/course/exercise.git',
                        sshKeyState: { status: 'missing' },
                    },
                    {
                        authenticationMethod: RepositoryAuthenticationMethod.Token,
                        url: `https://student:${vcsToken}@vcs.example.com/course/exercise.git`,
                    },
                ],
            });
        });

        it('should show SSH authentication when Token authentication is not configured', async () => {
            profileInfo = {
                ...profileInfo,
                repositoryAuthenticationMechanisms: [RepositoryAuthenticationMethod.SSH],
                sshCloneURLTemplate,
            };
            sshService.getCachedUserSshPublicKeys.mockResolvedValue([]);
            answerStudentTokenRequest.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
            createComponent(false);
            await fixture.whenStable();

            const repositoryUrl = document.querySelector('jhi-code-button-popover-content code')?.textContent;
            expect(repositoryUrl).toContain('ssh://git@vcs.example.com:7999/course/exercise.git');
        });

        const sshKey: GetUserSshPublicKeyDTO = {
            id: 1,
            label: 'Key 1',
            publicKey: 'ssh-rsa AAAA1',
            keyHash: 'hash1',
            creationDate: '2026-01-01T00:00:00Z',
        };

        it.each([
            {
                description: 'none of the configured keys are expired',
                sshKeys: [sshKey, { ...sshKey, id: 2, expiryDate: dayjs().add(1, 'day').toISOString() }],
                hasExpiredKeys: false,
            },
            {
                description: 'a configured key is expired',
                sshKeys: [{ ...sshKey, expiryDate: dayjs().subtract(1, 'day').toISOString() }],
                hasExpiredKeys: true,
            },
        ])('should expose configured SSH keys when $description', async ({ sshKeys, hasExpiredKeys }) => {
            profileInfo = {
                ...profileInfo,
                repositoryAuthenticationMechanisms: [RepositoryAuthenticationMethod.SSH],
                sshCloneURLTemplate,
            };
            sshService.getCachedUserSshPublicKeys.mockResolvedValue(sshKeys);
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                authenticationMethodData: [
                    {
                        authenticationMethod: RepositoryAuthenticationMethod.SSH,
                        sshKeyState: { status: 'configured', hasExpiredKeys },
                    },
                ],
            });
        });

        it('should expose an error when no supported authentication method is configured', async () => {
            profileInfo = { ...profileInfo, repositoryAuthenticationMechanisms: ['unsupported'] };
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when the SSH clone URL template is missing', async () => {
            profileInfo = { ...profileInfo, repositoryAuthenticationMechanisms: [RepositoryAuthenticationMethod.SSH] };
            Reflect.deleteProperty(profileInfo, 'sshCloneURLTemplate');
            sshService.getCachedUserSshPublicKeys.mockResolvedValue([]);
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when loading SSH keys fails', async () => {
            profileInfo = {
                ...profileInfo,
                repositoryAuthenticationMechanisms: [RepositoryAuthenticationMethod.SSH],
                sshCloneURLTemplate,
            };
            sshService.getCachedUserSshPublicKeys.mockRejectedValue(new Error('SSH key request failed'));
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toEqual({ status: 'error' });
        });
    });

    describe('preferred IDE', () => {
        const intellij: Ide = { name: 'IntelliJ IDEA', deepLink: 'jetbrains://idea/checkout/git?idea.required.plugins.id=Git4Idea&checkout.repo={cloneUrl}' };
        const eclipse: Ide = { name: 'Eclipse', deepLink: 'eclipse://clone?url={cloneUrl}' };
        const vsCodeFallback: Ide = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };

        it.each([
            {
                description: 'the programming language has a preference',
                programmingLanguage: ProgrammingLanguage.JAVA,
                preferences: new Map([[ProgrammingLanguage.JAVA, intellij]]),
                expectedIde: intellij,
            },
            {
                description: 'the programming language has no preference',
                programmingLanguage: ProgrammingLanguage.JAVA,
                preferences: new Map([[ProgrammingLanguage.EMPTY, eclipse]]),
                expectedIde: eclipse,
            },
            {
                description: 'no programming language is supplied',
                programmingLanguage: undefined,
                preferences: new Map([[ProgrammingLanguage.EMPTY, eclipse]]),
                expectedIde: eclipse,
            },
            {
                description: 'no matching or generic preference exists',
                programmingLanguage: ProgrammingLanguage.JAVA,
                preferences: new Map<ProgrammingLanguage, Ide>(),
                expectedIde: vsCodeFallback,
            },
        ])('should expose the expected IDE when $description', async ({ programmingLanguage, preferences, expectedIde }) => {
            ideSettingsService.loadIdePreferences.mockResolvedValue(preferences);
            createComponent(false, programmingLanguage);
            await fixture.whenStable();

            expect(ideSettingsService.loadIdePreferences).toHaveBeenCalledOnce();
            expect(component['loadingState']()).toMatchObject({ status: 'complete', preferredIde: expectedIde });
        });

        it('should expose an error when loading IDE preferences fails', async () => {
            ideSettingsService.loadIdePreferences.mockRejectedValue(new Error('IDE preferences request failed'));
            createComponent(false);
            await fixture.whenStable();

            expect(component['loadingState']()).toEqual({ status: 'error' });
        });
    });

    describe('Theia link data', () => {
        it('should expose loading and then complete with Theia link data from the resolved dependencies', async () => {
            const theiaConfigResponse = new Subject<{ theiaImage?: string }>();
            programmingExerciseService.getTheiaConfig.mockReturnValue(theiaConfigResponse);
            createComponent();

            await vi.waitFor(() => expect(programmingExerciseService.getTheiaConfig).toHaveBeenCalledWith(exerciseId));
            expect(component['loadingState']()).toEqual({ status: 'loading' });

            theiaConfigResponse.next({ theiaImage });
            theiaConfigResponse.complete();
            await fixture.whenStable();

            expect(component['loadingState']()).toMatchObject({
                status: 'complete',
                theiaLinkData: {
                    theiaPortalURL,
                    theiaImage,
                    repositoryUrl: `https://student:${vcsToken}@vcs.example.com/course/exercise.git`,
                    userName: user.name,
                    userEmail: user.email,
                },
            });
        });

        it.each([
            { description: 'online IDE use is disallowed', allowOnlineIde: false, featureActive: true },
            { description: 'the Theia module feature is inactive', allowOnlineIde: true, featureActive: false },
        ])('should complete without Theia link data when $description', async ({ allowOnlineIde, featureActive }) => {
            theiaFeatureActive = featureActive;
            createComponent(allowOnlineIde);
            await fixture.whenStable();

            expect(programmingExerciseService.getTheiaConfig).not.toHaveBeenCalled();
            expect(component['loadingState']()).toMatchObject({ status: 'complete', theiaLinkData: undefined });
        });

        it.each([
            { description: 'the profile has no Theia portal URL', profileOverrides: { theiaPortalURL: undefined }, userOverrides: {} },
            { description: 'the user has no name', profileOverrides: {}, userOverrides: { name: undefined } },
            { description: 'the user has no email address', profileOverrides: {}, userOverrides: { email: undefined } },
        ])('should expose an error when $description', async ({ profileOverrides, userOverrides }) => {
            profileInfo = { ...profileInfo, ...profileOverrides };
            accountService.identity.mockResolvedValue(Object.assign(new User(), user, userOverrides));
            createComponent();
            await fixture.whenStable();

            expect(programmingExerciseService.getTheiaConfig).not.toHaveBeenCalled();
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when loading the Theia configuration fails', async () => {
            programmingExerciseService.getTheiaConfig.mockReturnValue(throwError(() => new Error('Theia configuration request failed')));
            createComponent();
            await fixture.whenStable();

            expect(programmingExerciseService.getTheiaConfig).toHaveBeenCalledWith(exerciseId);
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });

        it('should expose an error when the Theia configuration has no image', async () => {
            programmingExerciseService.getTheiaConfig.mockReturnValue(of({}));
            createComponent();
            await fixture.whenStable();

            expect(programmingExerciseService.getTheiaConfig).toHaveBeenCalledWith(exerciseId);
            expect(component['loadingState']()).toEqual({ status: 'error' });
        });
    });
});
