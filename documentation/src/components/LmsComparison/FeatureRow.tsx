import { type ReactNode, useState } from 'react';
import Link from '@docusaurus/Link';
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome';
import { faChevronDown, faChevronRight } from '@fortawesome/free-solid-svg-icons';

import { type Feature, PlatformId } from './data/types';
import { platforms as platformInfo } from './data/comparisonData';
import SupportBadge from './SupportBadge';
import styles from './LmsComparison.module.css';

interface FeatureRowProps {
    feature: Feature;
    platforms: PlatformId[];
}

export default function FeatureRow({ feature, platforms }: FeatureRowProps): ReactNode {
    const [expanded, setExpanded] = useState(false);
    const { name, tooltip, notes, tutorial } = feature;
    const annotated = platforms.filter((id) => notes?.[id]);
    const hasDetails = tooltip || annotated.length > 0 || tutorial;

    return (
        <>
            <tr className={styles.featureRow}>
                <th scope="row">
                    {hasDetails ? (
                        <button type="button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
                            <FontAwesomeIcon icon={expanded ? faChevronDown : faChevronRight} aria-hidden="true" />
                            {name}
                        </button>
                    ) : (
                        <span>{name}</span>
                    )}
                </th>
                {platforms.map((id) => (
                    <td key={id} className={id === PlatformId.Artemis ? styles.artemis : undefined}>
                        <SupportBadge level={feature.support[id]} />
                    </td>
                ))}
            </tr>
            {expanded && hasDetails && (
                <tr>
                    <td className={styles.details} colSpan={4}>
                        {tooltip && <p>{tooltip}</p>}
                        {annotated.map((id) => (
                            <p key={id}>
                                <strong>{platformInfo[id].name}</strong> — {notes?.[id]}
                            </p>
                        ))}
                        {tutorial && <Link to={tutorial.link}>{tutorial.label}</Link>}
                    </td>
                </tr>
            )}
        </>
    );
}
