import type { ReactNode } from 'react';
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome';

import { type FeatureCategory, PlatformId } from './data/types';
import FeatureRow from './FeatureRow';
import PlatformSelector from './PlatformSelector';
import styles from './LmsComparison.module.css';

interface ComparisonTableProps {
    selected: [PlatformId, PlatformId];
    onChange: (next: [PlatformId, PlatformId]) => void;
    categories: FeatureCategory[];
    onReset: () => void;
}

export default function ComparisonTable({ selected, onChange, categories, onReset }: ComparisonTableProps): ReactNode {
    const count = categories.reduce((total, category) => total + category.features.length, 0);
    return (
        <table className={styles.table} aria-label="Feature support by platform">
            <thead>
                <tr>
                    <th scope="col">
                        <span role="status">
                            {count} {count === 1 ? 'feature' : 'features'}
                        </span>
                    </th>
                    <th scope="col" className={styles.artemis}>
                        <img src="/img/artemis-favicon.svg" width="22" height="22" alt="" /> Artemis
                    </th>
                    <th scope="col">
                        <PlatformSelector label="First comparison platform" value={selected[0]} other={selected[1]} onChange={(id) => onChange([id, selected[1]])} />
                    </th>
                    <th scope="col">
                        <PlatformSelector label="Second comparison platform" value={selected[1]} other={selected[0]} onChange={(id) => onChange([selected[0], id])} />
                    </th>
                </tr>
            </thead>
            {categories.map((category) => (
                <tbody key={category.id}>
                    <tr>
                        <th scope="rowgroup" colSpan={4} className={styles.category}>
                            <FontAwesomeIcon icon={category.icon} aria-hidden="true" />
                            {category.name}
                        </th>
                    </tr>
                    {category.features.map((feature) => (
                        <FeatureRow key={feature.id} feature={feature} platforms={[PlatformId.Artemis, ...selected]} />
                    ))}
                </tbody>
            ))}
            {!count && (
                <tbody>
                    <tr>
                        <td colSpan={4} className={styles.empty}>
                            No features match these filters.{' '}
                            <button type="button" onClick={onReset}>
                                Clear filters
                            </button>
                        </td>
                    </tr>
                </tbody>
            )}
        </table>
    );
}
