import { argsToTemplate, moduleMetadata } from '@storybook/angular-vite';
import type { Meta, StoryObj } from '@storybook/angular-vite';
import { fn } from 'storybook/test';
import { TumAetUiButtonDirective } from '../button/tumaet-ui-button.directive';
import { TumAetUiTableComponent } from './tumaet-ui-table.component';
import { ColumnDef } from './tumaet-ui-table.types';

interface Participant {
    id: number;
    name: string;
    score: number;
    status: string;
}

const columns: ColumnDef<Participant>[] = [
    { field: 'name', header: 'Participant', sort: true, width: '14rem' },
    { field: 'score', header: 'Score', sort: true },
    { field: 'status', header: 'Status', hideBelow: 'sm' },
];

const rows: Participant[] = [
    { id: 1, name: 'Ada Lovelace', score: 98, status: 'Submitted' },
    { id: 2, name: 'Grace Hopper', score: 94, status: 'Submitted' },
    { id: 3, name: 'Margaret Hamilton', score: 91, status: 'In review' },
];

const meta = {
    title: 'Data Display/Table',
    component: TumAetUiTableComponent<Participant>,
    args: {
        columns,
        dataRequest: fn(),
        pageSize: 20,
        rows,
        striped: true,
        totalRecords: 128,
    },
    parameters: {
        layout: 'padded',
    },
    argTypes: {
        rowActions: {
            control: false,
        },
        rowHighlighted: {
            control: false,
        },
        trackBy: {
            control: false,
        },
    },
} satisfies Meta<TumAetUiTableComponent<Participant>>;

export default meta;

type Story = StoryObj<TumAetUiTableComponent<Participant>>;

export const Default: Story = {};

/**
 * Row actions get a trailing column with a visually hidden "Actions" header. Controls for the whole table go into the toolbar, next to
 * the search field, with `[tumAetUiTableToolbar]`.
 */
export const RowActions: Story = {
    decorators: [
        moduleMetadata({
            imports: [TumAetUiButtonDirective],
        }),
    ],
    render: (args) => ({
        props: args,
        template: `
            <tumaet-ui-table ${argsToTemplate(args, { exclude: ['rowActions', 'rowHighlighted', 'trackBy'] })} [rowActions]="actions">
                <button tumAetUiButton tumAetUiTableToolbar size="small" severity="secondary" variant="outlined" type="button">Export</button>
                <ng-template #actions let-participant>
                    <button tumAetUiButton size="small" type="button" [attr.aria-label]="'Inspect ' + participant.name">Inspect</button>
                </ng-template>
            </tumaet-ui-table>
        `,
    }),
};

export const InitiallySorted: Story = {
    args: {
        initialSortDirection: 'asc',
        initialSortField: 'name',
    },
};

export const Loading: Story = {
    args: {
        loading: true,
    },
};

export const Empty: Story = {
    args: {
        rows: [],
        totalRecords: 0,
    },
};

export const CompactViewport: Story = {
    parameters: {
        viewport: {
            options: {
                compact: {
                    name: 'Compact',
                    styles: {
                        width: '360px',
                        height: '640px',
                    },
                },
            },
        },
    },
    globals: {
        viewport: {
            value: 'compact',
            isRotated: false,
        },
    },
};
