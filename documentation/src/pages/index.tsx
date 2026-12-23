import type { ReactNode } from 'react';
import Link from '@docusaurus/Link';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import Heading from '@theme/Heading';
import Layout from '@theme/Layout';
import HomepageAudienceIcon, { type AudienceRole } from '../components/HomepageAudienceIcon';
import { SearchModalTrigger } from '../components/SearchModal';

import metisExample from '../../docs/student/exercises/assets/programming/metis-answering.png';
import styles from './index.module.css';

interface AudienceDestination {
    role: AudienceRole;
    title: string;
    description: string;
    to: string;
}

const audienceDestinations: AudienceDestination[] = [
    { role: 'student', title: 'Student', description: 'Learn with Artemis', to: '/student/intro' },
    { role: 'instructor', title: 'Instructor', description: 'Teach with Artemis', to: '/instructor/intro' },
    { role: 'developer', title: 'Developer', description: 'Build Artemis', to: '/developer/intro' },
    { role: 'administrator', title: 'Administrator', description: 'Run Artemis', to: '/admin/intro' },
];

interface QualityClaim {
    label: string;
    headline: string;
    detail: string;
}

// Performance, user experience and sustainability are core quality requirements rather than
// incidental properties, so they get stated on the landing page instead of only in the admin
// documentation. Every figure here comes from the published reference run, and the strip links to it
// so the claim can be checked rather than taken on trust.
const qualityClaims: QualityClaim[] = [
    {
        label: 'Performance',
        headline: '0.09s average',
        detail: 'Across 390,988 requests while 4,000 students sat a full exam, with zero failed requests.',
    },
    {
        label: 'User experience',
        headline: 'Fast where it counts',
        detail: 'Opening an exam takes 0.02s and handing one in 0.01s, because waiting on a page during an exam costs exam time.',
    },
    {
        label: 'Sustainability',
        headline: 'Small footprint',
        detail: 'That exam ran on eleven virtual machines with four CPUs each, every one weaker than a typical laptop.',
    },
];

interface ProjectDestination {
    title: string;
    description: string;
    action: string;
    to: string;
}

const projectDestinations: ProjectDestination[] = [
    { title: 'About Artemis', description: 'Mission, scope, and who develops the platform', action: 'Read about the project', to: '/about' },
    { title: 'Trust & Transparency', description: 'Security, privacy, accessibility, and AI data processing', action: 'Review the details', to: '/about/trust' },
    { title: 'Research & publications', description: 'The evidence behind the platform', action: 'Explore research', to: '/publications' },
    { title: 'Compare Artemis', description: 'See how Artemis compares with other learning platforms', action: 'Explore comparison', to: '/compare' },
];

function ArrowIcon(): ReactNode {
    return (
        <svg viewBox="0 0 20 20" aria-hidden="true" focusable="false">
            <path d="M5 15 15 5M7 5h8v8" />
        </svg>
    );
}

function AudienceCard({ destination }: { destination: AudienceDestination }): ReactNode {
    return (
        <Link to={destination.to} className={styles.audienceCard}>
            <span className={styles.cardTop}>
                <span className={styles.iconChip}>
                    <HomepageAudienceIcon role={destination.role} />
                </span>
                <span className={styles.cardArrow}>
                    <ArrowIcon />
                </span>
            </span>
            <span className={styles.cardCopy}>
                <Heading as="h2" className={styles.cardTitle}>
                    {destination.title}
                </Heading>
                <span className={styles.cardDescription}>{destination.description}</span>
            </span>
        </Link>
    );
}

function ArtemisMark(): ReactNode {
    return (
        <svg className={styles.mark} viewBox="72 58 135 112" aria-hidden="true" focusable="false">
            <defs>
                <linearGradient id="homepage-mark-blue" x1="72" y1="170" x2="156" y2="58" gradientUnits="userSpaceOnUse">
                    <stop offset="0" stopColor="#0065bd" />
                    <stop offset="0.58" stopColor="#3070b3" />
                    <stop offset="1" stopColor="#4c8ac6" />
                </linearGradient>
                <linearGradient id="homepage-mark-light" x1="135" y1="115" x2="199" y2="170" gradientUnits="userSpaceOnUse">
                    <stop offset="0" stopColor="#fffffc" />
                    <stop offset="0.62" stopColor="#f5fbff" />
                    <stop offset="1" stopColor="#d9edf9" />
                </linearGradient>
            </defs>
            <path d="M135 58 L72 170 L135 115 L156 95 Z" fill="url(#homepage-mark-blue)" />
            <path d="M156 95 L199 170 L135 115 Z" fill="url(#homepage-mark-light)" />
            <path className={styles.markEdge} d="M135 58 L72 170 L135 115 L199 170 L156 95 Z" />
            <path className={styles.markEdge} d="M135 115 L156 95" />
        </svg>
    );
}

function HomepageContent(): ReactNode {
    return (
        <main className={`${styles.homepage} homepage-landing`}>
            <section className={styles.hero} aria-labelledby="homepage-title">
                <div className={styles.heroDecoration} aria-hidden="true">
                    <ArtemisMark />
                </div>
                <div className="container">
                    <div className={styles.heroContent}>
                        <div className={styles.introduction}>
                            <div className={styles.eyebrow}>Artemis documentation</div>
                            <Heading as="h1" id="homepage-title" className={styles.headline}>
                                Find your way through <em>Artemis.</em>
                            </Heading>
                            <p className={styles.lead}>Guides for learning, teaching, developing, and operating the platform.</p>
                            <SearchModalTrigger variant="hero" />
                        </div>

                        <nav className={styles.audienceGrid} aria-label="Documentation by audience">
                            {audienceDestinations.map((destination) => (
                                <AudienceCard key={destination.role} destination={destination} />
                            ))}
                        </nav>
                    </div>
                </div>
            </section>

            <section className={styles.sectionStrip} aria-labelledby="homepage-metis-title">
                <div className={`container ${styles.metis}`}>
                    <div>
                        <Heading as="h2" id="homepage-metis-title" className={styles.metisTitle}>
                            Comprehension checks with Metis
                        </Heading>
                        <p>
                            Why can the next pass of Bubble Sort stop one position earlier? After the deadline, Metis asks students to explain their own code. Instructors can
                            review the questions and use the answers to plan the next tutorial. The check is ungraded.
                        </p>
                        <div className={styles.guideLinks}>
                            <Link to="/student/exercises/comprehension-checks" className={styles.guideLink}>
                                Answer a check <ArrowIcon />
                            </Link>
                            <Link to="/instructor/exercises/programming-exercise/comprehension-checks" className={styles.guideLink}>
                                Set up a check <ArrowIcon />
                            </Link>
                        </div>
                    </div>
                    <img
                        src={metisExample}
                        alt="A student’s Python submission beside a timed Metis question about the first pass of Bubble Sort"
                        width={1264}
                        height={508}
                        loading="lazy"
                    />
                </div>
            </section>

            <section className={styles.sectionStrip} aria-labelledby="homepage-quality-title">
                <div className="container">
                    <Heading as="h2" id="homepage-quality-title" className={styles.qualityTitle}>
                        Built for speed, measured in the open
                    </Heading>
                    <ul className={styles.qualityGrid}>
                        {qualityClaims.map((claim) => (
                            <li key={claim.label} className={styles.qualityCard}>
                                <span className={styles.qualityLabel}>{claim.label}</span>
                                <strong className={styles.qualityHeadline}>{claim.headline}</strong>
                                <span className={styles.qualityDetail}>{claim.detail}</span>
                            </li>
                        ))}
                    </ul>
                    <Link to="/admin/benchmarking-tool#reference-run" className={styles.guideLink}>
                        See the full reference run
                        <ArrowIcon />
                    </Link>
                </div>
            </section>

            <div className={styles.secondaryStrip}>
                <div className="container">
                    <nav className={styles.secondaryGrid} aria-label="About the Artemis project">
                        {projectDestinations.map((destination) => (
                            <Link key={destination.to} to={destination.to} className={styles.secondaryLink}>
                                <span className={styles.secondaryCopy}>
                                    <strong>{destination.title}</strong>
                                    <span>{destination.description}</span>
                                </span>
                                <span className={styles.secondaryAction}>
                                    {destination.action}
                                    <ArrowIcon />
                                </span>
                            </Link>
                        ))}
                    </nav>
                </div>
            </div>
        </main>
    );
}

export default function Home(): ReactNode {
    const { siteConfig } = useDocusaurusContext();

    return (
        <Layout title={String(siteConfig.customFields?.pageTitle ?? '')} description={siteConfig.tagline}>
            <HomepageContent />
        </Layout>
    );
}
