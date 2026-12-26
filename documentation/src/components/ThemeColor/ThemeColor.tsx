import React from 'react';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';

const swatchStyle: React.CSSProperties = {
    display: 'inline-block',
    width: '1.25rem',
    height: '1.25rem',
    marginInlineEnd: '0.375rem',
    border: '1px solid var(--ifm-table-border-color)',
    borderRadius: '4px',
    verticalAlign: 'middle',
};

/** A central color of Artemis in the light and in the dark theme. `docusaurus.config.ts` reads the values from the theme files of the client. */
const ThemeColor: React.FC<{ name: string }> = ({ name }) => {
    const { light, dark } = useDocusaurusContext().siteConfig.customFields?.themeColors as Record<'light' | 'dark', Record<string, string>>;
    if (!light[name]) {
        throw new Error(`light.css defines no color --${name}`);
    }
    return (
        <>
            {[light[name], dark[name] ?? light[name]].map((value, index) => (
                <span key={index} style={{ display: 'inline-block', minWidth: '6.5rem', whiteSpace: 'nowrap' }}>
                    <span style={{ ...swatchStyle, background: value }} aria-hidden="true" />
                    <code>{value}</code>
                </span>
            ))}
        </>
    );
};

export default ThemeColor;
