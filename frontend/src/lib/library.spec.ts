import { describe, expect, it } from 'vitest';
import type { LibraryItem } from './api';
import { collectionSummaries, collectionsOf, filterLibrary } from './library';

const item = (
	id: number,
	title: string,
	artist: string | null,
	collections: string[]
): LibraryItem => ({
	id,
	title,
	artist,
	year: null,
	type: 'image',
	orientation: null,
	collections
});

const items = [
	item(1, 'The Dance Lesson', 'Edgar Degas', ['Meural Sampler']),
	item(2, 'Côte d’Azur sunset', null, ['Your uploads', 'Holidays']),
	item(3, 'St. Louis and His Page', 'El Greco', ['The Louvre Museum: Curated Picks'])
];

describe('collectionsOf', () => {
	it('lists uploads first, then the rest alphabetically', () => {
		expect(collectionsOf(items)).toEqual([
			'Your uploads',
			'Holidays',
			'Meural Sampler',
			'The Louvre Museum: Curated Picks'
		]);
	});
});

describe('filterLibrary', () => {
	it('returns everything for an empty query and no collection', () => {
		expect(filterLibrary(items, '  ', null)).toHaveLength(3);
	});

	it('matches title or artist, every word, any case, ignoring accents', () => {
		expect(filterLibrary(items, 'degas lesson', null).map((i) => i.id)).toEqual([1]);
		expect(filterLibrary(items, 'cote', null).map((i) => i.id)).toEqual([2]);
		expect(filterLibrary(items, 'GRECO', null).map((i) => i.id)).toEqual([3]);
		expect(filterLibrary(items, 'degas greco', null)).toEqual([]);
	});

	it('restricts to a collection', () => {
		expect(filterLibrary(items, '', 'Holidays').map((i) => i.id)).toEqual([2]);
		expect(filterLibrary(items, 'degas', 'Holidays')).toEqual([]);
	});
});

describe('collectionSummaries', () => {
	it('counts each collection and picks a few items to preview it', () => {
		const more = [
			...items,
			item(4, 'Beach', null, ['Holidays']),
			item(5, 'Pier', null, ['Holidays'])
		];

		expect(collectionSummaries(more, 2)).toEqual([
			{ name: 'Your uploads', count: 1, previews: [2] },
			{ name: 'Holidays', count: 3, previews: [2, 4] },
			{ name: 'Meural Sampler', count: 1, previews: [1] },
			{ name: 'The Louvre Museum: Curated Picks', count: 1, previews: [3] }
		]);
	});

	it('is empty for an empty library', () => {
		expect(collectionSummaries([])).toEqual([]);
	});
});
