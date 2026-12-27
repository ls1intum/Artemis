import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CompetencyNodeComponent } from 'app/atlas/manage/competency-node/competency-node.component';
import { CompetencyGraphNode } from 'app/openapi/model/competency-graph-node';
import { CompetencyNodeValueType } from 'app/openapi/model/competency-node-value-type';

describe('CompetencyNodeComponent', () => {
    let component: CompetencyNodeComponent;
    let fixture: ComponentFixture<CompetencyNodeComponent>;
    let sizeUpdateEmitSpy: ReturnType<typeof vi.spyOn>;

    const competencyNode: CompetencyGraphNode = {
        id: '1',
        label: 'Competency',
        value: 71,
        valueType: CompetencyNodeValueType.MasteryProgress,
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CompetencyNodeComponent],
            providers: [],
        }).compileComponents();

        fixture = TestBed.createComponent(CompetencyNodeComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('competencyNode', competencyNode);

        sizeUpdateEmitSpy = vi.spyOn(component.onSizeSet, 'emit');

        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize and emit size update', async () => {
        expect(component).toBeTruthy();
        expect(component.competencyNode()).toEqual(competencyNode);
        expect(component.value()).toBe(71);
        expect(component.valueType()).toBe(competencyNode.valueType);
        expect(sizeUpdateEmitSpy).toHaveBeenCalled();
    });

    it('should show the progress of a student as it arrives', () => {
        expect(fixture.nativeElement.textContent).toContain('71 %');
    });

    it('should show the average of a course, which arrives as a fraction, as a whole percentage', () => {
        fixture.componentRef.setInput('competencyNode', { ...competencyNode, value: 0.57142857, valueType: 'AVERAGE_MASTERY_PROGRESS' });
        fixture.detectChanges();

        expect(fixture.nativeElement.textContent).toContain('57 %');
    });

    it('should show no percentage for a node without a value', () => {
        fixture.componentRef.setInput('competencyNode', { id: '1', label: 'Competency' });
        fixture.detectChanges();

        expect(fixture.nativeElement.textContent.trim()).toBe('Competency');
    });

    it('should check if competency is green', () => {
        expect(component.isGreen()).toBeFalsy();
    });

    it('should check if competency is yellow', () => {
        expect(component.isYellow()).toBeTruthy();
    });

    it('should check if competency is gray', () => {
        expect(component.isGray()).toBeFalsy();
    });

    it('should set dimensions', () => {
        component.setDimensions();
        expect(sizeUpdateEmitSpy).toHaveBeenCalled();
    });
});
