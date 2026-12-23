import type { ReactNode } from 'react';
import type { IconDefinition } from '@fortawesome/free-solid-svg-icons';
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome';
import { faCircleCheck, faCircleMinus, faCircleXmark } from '@fortawesome/free-solid-svg-icons';

import { SupportLevel } from './data/types';
import styles from './LmsComparison.module.css';

interface SupportConfig {
    icon: IconDefinition;
    label: string;
    className: string;
}

const config: Record<SupportLevel, SupportConfig> = {
    [SupportLevel.Supported]: { icon: faCircleCheck, label: 'Supported', className: styles.supportSupported },
    [SupportLevel.Partial]: { icon: faCircleMinus, label: 'Limited', className: styles.supportPartial },
    [SupportLevel.None]: { icon: faCircleXmark, label: 'Not supported', className: styles.supportNone },
};

export default function SupportBadge({ level }: { level: SupportLevel }): ReactNode {
    const { icon, label, className } = config[level];
    return (
        <span className={`${styles.badge} ${className}`}>
            <FontAwesomeIcon icon={icon} aria-hidden="true" />
            {label}
        </span>
    );
}
