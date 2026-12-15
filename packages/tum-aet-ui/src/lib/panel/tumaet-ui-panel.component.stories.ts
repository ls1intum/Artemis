import { argsToTemplate, moduleMetadata } from '@storybook/angular-vite';
import type { Meta, StoryObj } from '@storybook/angular-vite';
import { TumAetUiTagComponent } from '../tag/tumaet-ui-tag.component';
import { TumAetUiPanelComponent } from './tumaet-ui-panel.component';

interface PanelStoryArgs {
    header: string;
    content: string;
    toggleable: boolean;
    collapsed: boolean;
    toggleAriaLabel?: string;
}

const meta = {
    title: 'Data Display/Panel',
    component: TumAetUiPanelComponent,
    args: {
        header: 'Exercise details',
        content: 'Review the problem statement, due date, and grading criteria.',
        toggleable: false,
        collapsed: false,
    },
    decorators: [moduleMetadata({ imports: [TumAetUiTagComponent] })],
    render: ({ content, ...args }) => {
        return {
            props: {
                ...args,
                content,
            },
            template: `
                <tumaet-ui-panel
                    [(collapsed)]="collapsed"
                    ${argsToTemplate(args, { exclude: ['collapsed'] })}
                    style="width: min(28rem, 100%);"
                >
                    <p style="margin: 0;">{{ content }}</p>
                </tumaet-ui-panel>
            `,
        };
    },
} satisfies Meta<PanelStoryArgs>;

export default meta;

type Story = StoryObj<PanelStoryArgs>;

export const Default: Story = {};

/** Header markup goes into an element with `tumAetUiPanelHeader`. It does not name the toggle, so `toggleAriaLabel` does. */
export const Toggleable: Story = {
    args: {
        toggleable: true,
    },
    // The example names the toggle after the header, so its own control would change nothing.
    argTypes: {
        toggleAriaLabel: { control: false },
    },
    render: (args) => ({
        props: args,
        template: `
            <tumaet-ui-panel [(collapsed)]="collapsed" [toggleable]="toggleable" [toggleAriaLabel]="header" style="width: min(28rem, 100%);">
                <span tumAetUiPanelHeader style="display: flex; align-items: center; gap: 0.5rem;">
                    {{ header }} <tumaet-ui-tag value="Due tomorrow" severity="warn" size="sm" />
                </span>
                <p style="margin: 0;">{{ content }}</p>
            </tumaet-ui-panel>
        `,
    }),
};

export const Collapsed: Story = {
    args: {
        collapsed: true,
        toggleable: true,
    },
};
