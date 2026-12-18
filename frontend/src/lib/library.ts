import type { LibraryItem } from './api';

/** Every collection name, "Your uploads" first, then alphabetically. */
export function collectionsOf(items: LibraryItem[]): string[] {
	const names = new Set(items.flatMap((i) => i.collections));
	return [...names].sort((a, b) =>
		a === 'Your uploads' ? -1 : b === 'Your uploads' ? 1 : a.localeCompare(b)
	);
}

/** Items whose title or artist contains every word of `query` (any case, ignoring accents), in `collection` if given. */
export function filterLibrary(
	items: LibraryItem[],
	query: string,
	collection: string | null
): LibraryItem[] {
	const words = fold(query).split(/\s+/).filter(Boolean);
	return items.filter((item) => {
		if (collection && !item.collections.includes(collection)) return false;
		if (words.length === 0) return true;
		const haystack = fold(`${item.title ?? ''} ${item.artist ?? ''}`);
		return words.every((w) => haystack.includes(w));
	});
}

function fold(text: string): string {
	return text
		.normalize('NFD')
		.replace(/\p{Diacritic}/gu, '')
		.toLowerCase();
}

export type CollectionSummary = {
	name: string;
	count: number;
	/** Ids of a few items to preview the collection with. */
	previews: number[];
};

/** Each collection with its size and a few items to preview it, in `collectionsOf` order. */
export function collectionSummaries(items: LibraryItem[], previews = 4): CollectionSummary[] {
	const byName = new Map<string, CollectionSummary>();
	for (const item of items) {
		for (const name of item.collections) {
			const summary = byName.get(name) ?? { name, count: 0, previews: [] };
			summary.count++;
			if (summary.previews.length < previews) summary.previews.push(item.id);
			byName.set(name, summary);
		}
	}
	return collectionsOf(items).map((name) => byName.get(name)!);
}

export type Shape = {
	/** Only items of this orientation, or any. */
	orientation: 'any' | 'portrait' | 'landscape';
	/** Only still images, only videos, or either. */
	kind: 'any' | 'still' | 'video';
};

export const ANY_SHAPE: Shape = { orientation: 'any', kind: 'any' };

/** Items matching `shape`. Square or unknown orientations only match "any". */
export function filterByShape(items: LibraryItem[], shape: Shape): LibraryItem[] {
	return items.filter((item) => {
		if (shape.orientation !== 'any' && item.orientation !== shape.orientation) return false;
		const video = item.type === 'video';
		if (shape.kind === 'video' && !video) return false;
		if (shape.kind === 'still' && video) return false;
		return true;
	});
}
