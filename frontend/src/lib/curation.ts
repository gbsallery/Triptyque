import type { CuratedItem, CurationSource, SourceKind, TriptyqueCollection } from './api';

const KINDS: Record<SourceKind, string> = {
	'library-collection': 'Library collection',
	'meural-playlist': 'Meural playlist',
	'meural-item': 'Meural artwork',
	'photoprism-album': 'Photoprism',
	'sd-card': 'SD card'
};

/** What kind of thing a source is, in words. */
export function sourceKind(source: CurationSource): string {
	return KINDS[source.kind];
}

/** Whether two sources are the same thing. */
export function sameSource(a: CurationSource, b: CurationSource): boolean {
	return a.kind === b.kind && a.ref === b.ref;
}

export type ItemFilter = 'all' | 'in' | 'out';

/** A collection's items, narrowed to those left in, left out, or all of them. */
export function filterItems(
	items: CuratedItem[],
	excluded: string[],
	filter: ItemFilter
): CuratedItem[] {
	if (filter === 'all') return items;
	const out = new Set(excluded);
	return items.filter((item) => out.has(item.key) === (filter === 'out'));
}

/** The collection that holds [source] and nothing else: the one its Curate checkbox stands for. */
export function curatedOnly(
	collections: TriptyqueCollection[],
	source: CurationSource
): TriptyqueCollection | undefined {
	return collections.find((c) => c.sources.length === 1 && sameSource(c.sources[0], source));
}
