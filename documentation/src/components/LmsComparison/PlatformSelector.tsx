import type { ReactNode } from 'react';

import type { PlatformId } from './data/types';
import { platforms, selectablePlatforms } from './data/comparisonData';
import styles from './LmsComparison.module.css';

interface PlatformSelectorProps {
    label: string;
    value: PlatformId;
    other: PlatformId;
    onChange: (id: PlatformId) => void;
}

export default function PlatformSelector({ label, value, other, onChange }: PlatformSelectorProps): ReactNode {
    return (
        <select aria-label={label} className={styles.platformSelect} value={value} onChange={(event) => onChange(event.target.value as PlatformId)}>
            {selectablePlatforms.map((id) => (
                <option key={id} value={id} disabled={id === other}>
                    {platforms[id].name}
                </option>
            ))}
        </select>
    );
}
