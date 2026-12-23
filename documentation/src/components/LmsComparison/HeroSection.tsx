import type { ReactNode } from 'react';
import Link from '@docusaurus/Link';
import Heading from '@theme/Heading';

import styles from './LmsComparison.module.css';

export default function HeroSection(): ReactNode {
    return (
        <header className={styles.hero}>
            <Heading as="h1">Compare learning platforms</Heading>
            <p>Choose two platforms to compare with Artemis. Expand a feature for details.</p>
            <details>
                <summary>How we compare</summary>
                <p>
                    The Artemis team compares built-in features using each platform’s public documentation. Supported features may need setup. Limited means a platform offers part
                    of the feature or needs an add-on. Not supported means we found no built-in support. Recent releases may change these results.
                </p>
                <p>
                    Read about security, privacy, accessibility and AI data processing in <Link to="/about/trust">Trust &amp; Transparency</Link>.
                </p>
            </details>
        </header>
    );
}
