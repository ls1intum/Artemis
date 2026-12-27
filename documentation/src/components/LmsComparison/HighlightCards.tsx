import type { ReactNode } from 'react';
import Link from '@docusaurus/Link';
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome';

import type { HighlightCardData } from './data/types';
import styles from './LmsComparison.module.css';

interface HighlightCardsProps {
    cards: HighlightCardData[];
}

export default function HighlightCards({ cards }: HighlightCardsProps): ReactNode {
    return (
        <section className={styles.highlights}>
            <h2>Artemis highlights</h2>
            <div className={styles.highlightGrid}>
                {cards.map((card) => (
                    <div key={card.title}>
                        <h3 className={styles.highlightTitle}>
                            <FontAwesomeIcon icon={card.icon} className={styles.highlightIcon} />
                            {card.link ? <Link to={card.link}>{card.title}</Link> : card.title}
                        </h3>
                        <p className={styles.highlightDesc}>{card.description}</p>
                    </div>
                ))}
            </div>
        </section>
    );
}
