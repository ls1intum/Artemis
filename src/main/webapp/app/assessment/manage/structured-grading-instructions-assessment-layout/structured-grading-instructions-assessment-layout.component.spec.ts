import { beforeEach, describe, expect, it, vi } from 'vitest';
import { computed, signal } from '@angular/core';
import { By } from '@angular/platform-browser';
import { GradingInstructionSelectionHost, GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { StructuredGradingInstructionsAssessmentLayoutComponent } from 'app/assessment/manage/structured-grading-instructions-assessment-layout/structured-grading-instructions-assessment-layout.component';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { ExpandableSectionComponent } from 'app/assessment/manage/assessment-instructions/expandable-section/expandable-section.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { DeleteDialogData, triggerDeleteDialogDelete } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { provideHttpClient } from '@angular/common/http';

describe('StructuredGradingInstructionsAssessmentLayoutComponent', () => {
    let comp: StructuredGradingInstructionsAssessmentLayoutComponent;
    let fixture: ComponentFixture<StructuredGradingInstructionsAssessmentLayoutComponent>;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [
                MockDirective(TumAetUiTooltipDirective),
                FaIconComponent,
                StructuredGradingInstructionsAssessmentLayoutComponent,
                MockComponent(HelpIconComponent),
                ExpandableSectionComponent,
                MockPipe(ArtemisTranslatePipe),
            ],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }, { provide: TumAetUiDialogService, useClass: MockDialogService }, provideHttpClient()],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(StructuredGradingInstructionsAssessmentLayoutComponent);
                comp = fixture.componentInstance;
                fixture.componentRef.setInput('readonly', undefined);
                fixture.componentRef.setInput('criteria', undefined);
            });
    });

    it('should initialize', () => {
        fixture.componentRef.setInput('readonly', true);

        expect(comp.allowDrop()).toBe(false);
    });

    it('should hand over the title of the criterion with a dragged instruction', () => {
        const instruction = { id: 5, credits: 1, feedback: 'Correct association' } as GradingInstruction;
        fixture.componentRef.setInput('criteria', [{ title: 'Associations', structuredGradingInstructions: [instruction] }]);
        fixture.detectChanges();
        const dataTransfer = { setData: vi.fn() };

        comp.drag({ dataTransfer, preventDefault: vi.fn() } as unknown as DragEvent, instruction);

        expect(dataTransfer.setData).toHaveBeenCalledOnce();
        expect(JSON.parse(dataTransfer.setData.mock.calls[0][1])).toEqual({ id: 5, credits: 1, feedback: 'Correct association', criterionTitle: 'Associations' });
    });

    it('shows the instruction, feedback wording and signed points in each card', async () => {
        const instruction = { id: 1, feedback: 'Tutor feedback', instructionDescription: 'Assessment instruction', credits: 1 } as GradingInstruction;
        fixture.componentRef.setInput('criteria', [{ title: 'Criterion', structuredGradingInstructions: [instruction] }]);
        fixture.componentRef.setInput('readonly', true);
        fixture.detectChanges();

        await fixture.whenStable();
        const card: HTMLElement = fixture.nativeElement.querySelector('#criterion-0-instruction-0');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(card.textContent).toContain('Assessment instruction');
            expect(card.textContent).toContain('Tutor feedback');
        });
        expect(card.querySelector('tumaet-ui-tag')?.textContent).toContain('+1');
    });

    it('should expand and collapse all criteria', () => {
        const gradingCriterionOne = {
            id: 1,
            title: 'title',
            structuredGradingInstructions: [{ id: 1, feedback: 'feedback', credits: 1 } as GradingInstruction],
        } as GradingCriterion;
        const gradingCriterionTwo = {
            id: 2,
            title: 'title',
            structuredGradingInstructions: [{ id: 2, feedback: 'feedback', credits: 1 } as GradingInstruction],
        } as GradingCriterion;
        fixture.componentRef.setInput('criteria', [gradingCriterionOne, gradingCriterionTwo]);
        fixture.detectChanges();

        expect(comp.expandableSections()).toHaveLength(2);
        comp.expandableSections().forEach((section) => {
            expect(section.isCollapsed()).toBe(false);
        });
        comp.collapseAll();
        comp.expandableSections().forEach((section) => {
            expect(section.isCollapsed()).toBe(true);
        });
        comp.expandAll();
        comp.expandableSections().forEach((section) => {
            expect(section.isCollapsed()).toBe(false);
        });
    });

    it('should preserve the instructor order of criteria and their instructions', () => {
        const documentation = {
            id: 1,
            title: 'Documentation',
            structuredGradingInstructions: [
                { id: 1, instructionDescription: 'Not all methods have proper JavaDoc.', credits: 0 } as GradingInstruction,
                { id: 2, instructionDescription: 'All methods have proper JavaDoc.', credits: 4 } as GradingInstruction,
            ],
        } as GradingCriterion;
        const camera = {
            id: 2,
            title: 'Camera',
            structuredGradingInstructions: [{ id: 3, instructionDescription: 'The camera follows.', credits: 4 } as GradingInstruction],
        } as GradingCriterion;
        fixture.componentRef.setInput('criteria', [documentation, camera]);

        expect(comp.sortedCriteria().map((criterion) => criterion.title)).toEqual(['Documentation', 'Camera']);
        expect(comp.sortedCriteria()[0].instructions.map((instruction) => instruction.instructionDescription)).toEqual([
            'Not all methods have proper JavaDoc.',
            'All methods have proper JavaDoc.',
        ]);
    });

    describe('with an editable feedback list registered', () => {
        const instruction = { id: 7, instructionDescription: 'description', feedback: 'feedback', credits: 4 } as GradingInstruction;
        const criterion = { id: 1, title: 'Documentation', structuredGradingInstructions: [instruction] } as GradingCriterion;
        let host: GradingInstructionSelectionHost;
        let appliedIds: ReturnType<typeof signal<ReadonlySet<number>>>;
        let appliedCounts: ReturnType<typeof signal<ReadonlyMap<number, number>>>;
        /** Set by the tests in which the instruction is applied to a referenced element the feedback list does not own. */
        let notRemovableIds: ReturnType<typeof signal<ReadonlySet<number>>>;

        beforeEach(() => {
            appliedIds = signal<ReadonlySet<number>>(new Set());
            appliedCounts = signal<ReadonlyMap<number, number>>(new Map());
            notRemovableIds = signal<ReadonlySet<number>>(new Set());
            // Tests mutate usageCount; reset so they cannot leak into each other.
            delete instruction.usageCount;
            host = {
                appliedInstructionIds: appliedIds,
                appliedInstructionCounts: appliedCounts,
                removableInstructionIds: computed(() => new Set([...appliedIds()].filter((id) => !notRemovableIds().has(id)))),
                applyInstruction: vi.fn(),
                unapplyOneInstruction: vi.fn(),
                unapplyInstruction: vi.fn(),
            };
            TestBed.inject(GradingInstructionSelectionService).register(host);
            fixture.componentRef.setInput('readonly', false);
            fixture.componentRef.setInput('criteria', [criterion]);
            fixture.detectChanges();
        });

        /** Marks the instruction as applied the given number of times (and therefore as present in appliedIds). */
        function setApplicationCount(count: number): void {
            if (count <= 0) {
                appliedIds.set(new Set());
                appliedCounts.set(new Map());
            } else {
                appliedIds.set(new Set([instruction.id!]));
                appliedCounts.set(new Map([[instruction.id!, count]]));
            }
            fixture.detectChanges();
        }

        /** The kit checkbox renders a real, visually hidden input that covers it, so a click always lands there. */
        function checkboxInput(): HTMLInputElement {
            return fixture.debugElement.query(By.directive(TumAetUiCheckboxComponent)).query(By.css('input[type="checkbox"]')).nativeElement;
        }

        function clickCheckbox(): void {
            checkboxInput().click();
            fixture.detectChanges();
        }

        it('hides unsupported arming while keeping instruction applications and dragging available', () => {
            fixture.componentRef.setInput('allowArming', false);
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="arm-instruction"]')).toBeNull();
            expect(comp.isDraggable(instruction)).toBe(true);
            fixture.nativeElement.querySelector('[data-testid="increase-instruction-usage"]').click();
            expect(host.applyInstruction).toHaveBeenCalledExactlyOnceWith(instruction);
        });

        it('keeps the arming button available without a registered feedback list', () => {
            fixture.componentRef.setInput('allowArming', true);
            TestBed.inject(GradingInstructionSelectionService).unregister(host);
            fixture.detectChanges();
            const card = fixture.nativeElement.querySelector('#criterion-0-instruction-0') as HTMLElement;
            expect(card.getAttribute('role')).toBeNull();
            expect(card.getAttribute('tabindex')).toBeNull();
            expect(card.querySelector('tumaet-ui-checkbox')).toBeNull();
            const arm = card.querySelector<HTMLButtonElement>('[data-testid="arm-instruction"]')!;
            expect(arm.disabled).toBe(false);
            expect(arm.tabIndex).toBe(0);
            // Screen readers announce the keyboard hint that sighted users get from the tooltip
            const hint = fixture.nativeElement.querySelector(`#${arm.getAttribute('aria-describedby')}`) as HTMLElement;
            expect(hint.classList).toContain('sr-only');
            expect(hint.textContent?.trim()).toBe('artemisApp.exercise.armInstructionTooltip');
            arm.focus();
            expect(document.activeElement).toBe(arm);
            arm.click();
            expect(TestBed.inject(GradingInstructionSelectionService).hasArmedInstruction()).toBe(true);
            fixture.componentRef.setInput('readonly', true);
            fixture.detectChanges();
            expect(card.querySelector('[data-testid="arm-instruction"]')).toBeNull();
        });

        it('supports arming, unarming and single-application stepper actions', () => {
            const arm = fixture.nativeElement.querySelector('[data-testid="arm-instruction"]') as HTMLButtonElement;
            const name = arm.getAttribute('aria-label');
            arm.click();
            fixture.detectChanges();
            expect(arm.getAttribute('aria-pressed')).toBe('true');
            // A toggle keeps its name; aria-pressed tells whether it is armed
            expect(arm.getAttribute('aria-label')).toBe(name);
            arm.click();
            fixture.detectChanges();
            expect(arm.getAttribute('aria-pressed')).toBe('false');
            expect(arm.getAttribute('aria-label')).toBe(name);
            fixture.nativeElement.querySelector('[data-testid="increase-instruction-usage"]').click();
            expect(host.applyInstruction).toHaveBeenCalledExactlyOnceWith(instruction);
            setApplicationCount(2);
            fixture.detectChanges();
            fixture.nativeElement.querySelector('[data-testid="decrease-instruction-usage"]').click();
            expect(host.unapplyOneInstruction).toHaveBeenCalledExactlyOnceWith(instruction);
        });

        it('lets the tutor unarm an instruction whose last application the checkbox used', () => {
            instruction.usageCount = 1;
            fixture.detectChanges();
            const arm = fixture.nativeElement.querySelector('[data-testid="arm-instruction"]') as HTMLButtonElement;
            arm.click();
            fixture.detectChanges();

            clickCheckbox();
            setApplicationCount(1);

            // The armed instruction can no longer be applied, but the tutor can still take back the selection
            expect(arm.getAttribute('aria-pressed')).toBe('true');
            expect(arm.disabled).toBe(false);
            arm.click();
            fixture.detectChanges();
            expect(arm.getAttribute('aria-pressed')).toBe('false');
            expect(arm.disabled).toBe(true);
        });

        it('should render a checkbox instead of the usage count', () => {
            expect(fixture.debugElement.query(By.directive(TumAetUiCheckboxComponent))).not.toBeNull();
            expect(fixture.debugElement.query(By.css('jhi-help-icon'))).toBeNull();
        });

        it('should count the applied instructions of the criterion', () => {
            expect(comp.appliedCountPerCriterion()).toEqual([0]);

            appliedIds.set(new Set([instruction.id!]));
            expect(comp.appliedCountPerCriterion()).toEqual([1]);
            expect(comp.isApplied(instruction)).toBe(true);
        });

        it('should apply the instruction immediately when the checkbox is ticked', () => {
            clickCheckbox();

            expect(host.applyInstruction).toHaveBeenCalledWith(instruction);
            // The box follows the applied instructions rather than ticking itself.
            appliedIds.set(new Set([instruction.id!]));
            fixture.detectChanges();
            expect(checkboxInput().checked).toBe(true);
        });

        it('should ask for confirmation before un-applying, and not un-apply until confirmed', () => {
            const openDeleteDialogSpy = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog').mockImplementation(() => {});
            appliedIds.set(new Set([instruction.id!]));
            fixture.detectChanges();

            clickCheckbox();

            // Unticking must not remove the feedback before the tutor confirms — same as the trash icon.
            expect(host.unapplyInstruction).not.toHaveBeenCalled();
            expect(openDeleteDialogSpy).toHaveBeenCalledOnce();
            const dialogData: DeleteDialogData = openDeleteDialogSpy.mock.calls[0][0];
            expect(dialogData.deleteQuestion).toBe('artemisApp.feedback.delete.allInstances');

            // Simulate the tutor confirming in the dialog.
            triggerDeleteDialogDelete(dialogData.delete, {});
            expect(host.unapplyInstruction).toHaveBeenCalledWith(instruction);
        });

        it('should keep the checkbox ticked while the confirmation is open and when the tutor cancels', () => {
            const openDeleteDialogSpy = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog').mockImplementation(() => {});
            appliedIds.set(new Set([instruction.id!]));
            fixture.detectChanges();
            expect(checkboxInput().checked).toBe(true);

            // Cancelling means the dialog closes without ever invoking its `delete` callback.
            clickCheckbox();

            expect(host.unapplyInstruction).not.toHaveBeenCalled();
            expect(checkboxInput().checked).toBe(true);
            expect(fixture.debugElement.query(By.css('.tumaet-ui-checkbox-icon'))).not.toBeNull();

            // Clicking again must ask to un-apply once more instead of applying a duplicate feedback.
            clickCheckbox();

            expect(host.applyInstruction).not.toHaveBeenCalled();
            expect(openDeleteDialogSpy).toHaveBeenCalledTimes(2);
        });

        it('should untick the checkbox once the un-apply is confirmed', () => {
            const openDeleteDialogSpy = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog').mockImplementation(() => {});
            appliedIds.set(new Set([instruction.id!]));
            fixture.detectChanges();

            clickCheckbox();
            triggerDeleteDialogDelete(openDeleteDialogSpy.mock.calls[0][0].delete, {});
            appliedIds.set(new Set());
            fixture.detectChanges();

            expect(checkboxInput().checked).toBe(false);
            expect(fixture.debugElement.query(By.css('.tumaet-ui-checkbox-icon'))).toBeNull();
        });

        /** The draggable attribute of the row that carries the instruction. */
        function instructionRowDraggable(): string | null {
            return fixture.debugElement.query(By.css('#criterion-0-instruction-0')).nativeElement.getAttribute('draggable');
        }

        it('should keep drag enabled after an application when the usage limit is unlimited', () => {
            // No usageCount / usageCount 0 means unlimited — ticking must not lock drag onto further targets.
            expect(comp.isDraggable(instruction)).toBe(true);
            expect(instructionRowDraggable()).toBe('true');

            setApplicationCount(1);

            expect(comp.isDraggable(instruction)).toBe(true);
            expect(instructionRowDraggable()).toBe('true');
        });

        it('should keep drag enabled until a finite usage limit is reached', () => {
            instruction.usageCount = 2;
            setApplicationCount(1);

            expect(comp.isDraggable(instruction)).toBe(true);
            expect(instructionRowDraggable()).toBe('true');

            setApplicationCount(2);

            expect(comp.isDraggable(instruction)).toBe(false);
            expect(instructionRowDraggable()).toBe('false');
        });

        it('should hand over the title of the criterion with the dragged instruction', () => {
            TestBed.inject(GradingInstructionSelectionService).setCriteria([{ title: 'Domain Quality', structuredGradingInstructions: [instruction] } as GradingCriterion]);
            const dataTransfer = { setData: vi.fn() };

            comp.drag({ dataTransfer, preventDefault: vi.fn() } as unknown as DragEvent, instruction);

            expect(JSON.parse(dataTransfer.setData.mock.calls[0][1])).toMatchObject({ id: instruction.id, criterionTitle: 'Domain Quality' });
        });

        it('should not hand over any instruction data once its usage limit is exhausted', () => {
            instruction.usageCount = 1;
            setApplicationCount(1);
            const dataTransfer = { setData: vi.fn() };
            const dragEvent = { dataTransfer, preventDefault: vi.fn() } as unknown as DragEvent;

            comp.drag(dragEvent, instruction);

            expect(dataTransfer.setData).not.toHaveBeenCalled();
            expect(dragEvent.preventDefault).toHaveBeenCalledOnce();
        });

        it('should show an instruction applied to a referenced element as ticked but locked', () => {
            const openDeleteDialogSpy = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog').mockImplementation(() => {});
            setApplicationCount(1);
            notRemovableIds.set(new Set([instruction.id!]));
            fixture.detectChanges();

            expect(comp.isLockedByReferencedFeedback(instruction)).toBe(true);
            expect(checkboxInput().checked).toBe(true);
            expect(checkboxInput().disabled).toBe(true);

            // Even a click that reaches the host element must not offer to delete feedback this list does not own.
            comp.toggleApplied(new Event('click'), instruction);

            expect(openDeleteDialogSpy).not.toHaveBeenCalled();
            expect(host.unapplyInstruction).not.toHaveBeenCalled();
            expect(host.applyInstruction).not.toHaveBeenCalled();
        });
    });

    it('should keep the usage count when no editable feedback list is mounted', () => {
        fixture.componentRef.setInput('readonly', false);
        fixture.componentRef.setInput('criteria', [
            {
                id: 1,
                title: 'Documentation',
                structuredGradingInstructions: [{ id: 1, instructionDescription: 'description', credits: 4, usageCount: 2 } as GradingInstruction],
            } as GradingCriterion,
        ]);
        fixture.detectChanges();

        expect(comp.selectable()).toBe(false);
        expect(fixture.debugElement.query(By.directive(TumAetUiCheckboxComponent))).toBeNull();
        expect(fixture.debugElement.query(By.css('jhi-help-icon'))).not.toBeNull();
    });
});
