import { type ReactNode, useState } from 'react';
import Layout from '@theme/Layout';
import { FontAwesomeIcon } from '@fortawesome/react-fontawesome';
import { faMagnifyingGlass } from '@fortawesome/free-solid-svg-icons';

import { PlatformId } from '../../components/LmsComparison/data/types';
import { defaultSelections, featureCategories, highlightCards } from '../../components/LmsComparison/data/comparisonData';
import HeroSection from '../../components/LmsComparison/HeroSection';
import HighlightCards from '../../components/LmsComparison/HighlightCards';
import ComparisonTable from '../../components/LmsComparison/ComparisonTable';
import styles from './compare.module.css';

export default function ComparePage(): ReactNode {
    const [selected, setSelected] = useState<[PlatformId, PlatformId]>(defaultSelections);
    const [query, setQuery] = useState('');
    const [categoryId, setCategoryId] = useState('');
    const [differencesOnly, setDifferencesOnly] = useState(false);

    const search = query.trim().toLowerCase();
    const categories = featureCategories
        .filter((category) => !categoryId || category.id === categoryId)
        .map((category) => ({
            ...category,
            features: category.features.filter(({ name, support, notes, tooltip }) => {
                const differs = selected.some((id) => support[id] !== support[PlatformId.Artemis]);
                const matches = !search || [name, tooltip, notes?.[PlatformId.Artemis], ...selected.map((id) => notes?.[id])].some((text) => text?.toLowerCase().includes(search));
                return matches && (!differencesOnly || differs);
            }),
        }))
        .filter((category) => category.features.length > 0);

    function clearFilters() {
        setQuery('');
        setCategoryId('');
        setDifferencesOnly(false);
    }

    return (
        <Layout title="Compare learning platforms" description="Compare Artemis with Canvas, Moodle, Blackboard, ILIAS and OpenOlat by feature.">
            <main className={styles.compareMain}>
                <HeroSection />
                <div className={styles.filters}>
                    <label className={styles.search}>
                        <FontAwesomeIcon icon={faMagnifyingGlass} aria-hidden="true" />
                        <input type="search" aria-label="Search features" placeholder="Search features" value={query} onChange={(event) => setQuery(event.target.value)} />
                    </label>
                    <select aria-label="Feature category" value={categoryId} onChange={(event) => setCategoryId(event.target.value)}>
                        <option value="">All categories</option>
                        {featureCategories.map(({ id, name }) => (
                            <option key={id} value={id}>
                                {name}
                            </option>
                        ))}
                    </select>
                    <label className={styles.differences}>
                        <input type="checkbox" checked={differencesOnly} onChange={(event) => setDifferencesOnly(event.target.checked)} />
                        Differences only
                    </label>
                </div>
                <ComparisonTable selected={selected} onChange={setSelected} categories={categories} onReset={clearFilters} />
                <HighlightCards cards={highlightCards} />
            </main>
        </Layout>
    );
}
