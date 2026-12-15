import { faFileImport, faList, faMagnifyingGlass, faPlus } from '@fortawesome/free-solid-svg-icons';
import { moduleMetadata } from '@storybook/angular-vite';
import type { Meta, StoryObj } from '@storybook/angular-vite';

import { TumAetUiButtonComponent } from '../button/tumaet-ui-button.component';
import { TumAetUiEmptyStateComponent } from './tumaet-ui-empty-state.component';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateDocumentationDirective } from './tumaet-ui-empty-state-slot.directive';
import type { TumAetUiEmptyStateVariant } from './tumaet-ui-empty-state.variants';

const variants: TumAetUiEmptyStateVariant[] = ['outlined', 'solid', 'plain'];

interface EmptyStateStoryArgs {
    title: string;
    description: string;
    variant: TumAetUiEmptyStateVariant;
    actions?: never;
    documentation?: never;
}

const meta = {
    title: 'Data Display/Empty State',
    component: TumAetUiEmptyStateComponent,
    subcomponents: { EmptyStateActions: TumAetUiEmptyStateActionsDirective, EmptyStateDocumentation: TumAetUiEmptyStateDocumentationDirective },
    args: {
        title: 'No exercises yet',
        description: 'Exercises you create for this course will be listed here. You can also import exercises from an existing course.',
        variant: 'outlined',
    },
    argTypes: {
        variant: {
            control: 'select',
            options: variants,
        },
        actions: {
            description: 'Optional actions, each in an `<ng-template tumAetUiEmptyStateActions>`.',
            control: false,
            table: {
                category: 'Content projection',
                type: { summary: 'HTML content' },
                defaultValue: { summary: 'optional' },
            },
        },
        documentation: {
            description: 'Optional link below the actions, in an `<ng-template tumAetUiEmptyStateDocumentation>`.',
            control: false,
            table: {
                category: 'Content projection',
                type: { summary: 'HTML link' },
                defaultValue: { summary: 'optional' },
            },
        },
    },
    decorators: [
        moduleMetadata({
            imports: [TumAetUiButtonComponent, TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateDocumentationDirective],
        }),
    ],
    render: (args) => ({
        props: {
            ...args,
            icon: faList,
        },
        template: `<tumaet-ui-empty-state [icon]="icon" [title]="title" [description]="description" [variant]="variant" />`,
    }),
} satisfies Meta<EmptyStateStoryArgs>;

export default meta;

type Story = StoryObj<EmptyStateStoryArgs>;

export const Default: Story = {};

export const Solid: Story = {
    args: {
        variant: 'solid',
    },
};

export const Plain: Story = {
    args: {
        variant: 'plain',
    },
};

export const EmptySearchResults: Story = {
    args: {
        title: 'No matching exercises',
        description: 'Try adjusting your search or filters to find what you are looking for.',
    },
    render: (args) => ({
        props: {
            ...args,
            icon: faMagnifyingGlass,
        },
        template: `<tumaet-ui-empty-state [icon]="icon" [title]="title" [description]="description" [variant]="variant" />`,
    }),
};

const renderWithProjectedContent = (args: EmptyStateStoryArgs, content: string) => ({
    props: {
        ...args,
        icon: faList,
        addIcon: faPlus,
        importIcon: faFileImport,
    },
    template: `
        <tumaet-ui-empty-state [icon]="icon" [title]="title" [description]="description" [variant]="variant">
            ${content}
        </tumaet-ui-empty-state>
    `,
});

const actionsContent = `
    <ng-template tumAetUiEmptyStateActions>
        <tumaet-ui-button [icon]="addIcon">Add exercise</tumaet-ui-button>
    </ng-template>
    <ng-template tumAetUiEmptyStateActions>
        <tumaet-ui-button [icon]="importIcon" variant="outlined">Import from course</tumaet-ui-button>
    </ng-template>
`;

const documentationContent = `
    <ng-template tumAetUiEmptyStateDocumentation>
        <a href="https://docs.artemis.tum.de/instructor/exercises/intro" target="_blank" rel="noopener noreferrer">
            Learn about exercises
        </a>
    </ng-template>
`;

export const WithActions: Story = {
    render: (args) => renderWithProjectedContent(args, actionsContent),
};

export const WithDocumentation: Story = {
    render: (args) => renderWithProjectedContent(args, documentationContent),
};

export const WithActionsAndDocumentation: Story = {
    name: 'With Actions & Documentation',
    render: (args) => renderWithProjectedContent(args, actionsContent + documentationContent),
};
