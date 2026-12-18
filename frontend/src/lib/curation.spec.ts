import { describe, expect, it } from 'vitest';
import type { CuratedItem } from './api';
import { curatedOnly, filterItems, sameSource, sourceKind } from './curation';

const item = (key: string): CuratedItem => ({
	key,
	title: key,
	artist: null,
	type: 'image',
	orientation: null,
	thumb: null,
	meuralId: null,
	source: 'S'
});

describe('filterItems', () => {
	const items = [item('a'), item('b'), item('c')];
	it('keeps everything for all', () => expect(filterItems(items, ['b'], 'all')).toHaveLength(3));
	it('keeps the items left in', () =>
		expect(filterItems(items, ['b'], 'in').map((i) => i.key)).toEqual(['a', 'c']));
	it('keeps the items left out', () =>
		expect(filterItems(items, ['b'], 'out').map((i) => i.key)).toEqual(['b']));
});

describe('sources', () => {
	it('names their kind', () =>
		expect(sourceKind({ kind: 'photoprism-album', ref: 'x', title: 'X' })).toBe('Photoprism'));
	it('matches on kind and ref, not title', () =>
		expect(
			sameSource(
				{ kind: 'meural-item', ref: '1', title: 'A' },
				{ kind: 'meural-item', ref: '1', title: 'B' }
			)
		).toBe(true));
});

describe('curatedOnly', () => {
	const album = { kind: 'photoprism-album', ref: 'abc12345', title: 'Morocco' } as const;
	const other = { kind: 'meural-playlist', ref: '7', title: 'Hopper' } as const;
	const collection = (id: string, sources: (typeof album | typeof other)[]) => ({
		id,
		name: id,
		sources: [...sources],
		excluded: []
	});

	it('finds the collection holding just that source, not one mixing it with others', () => {
		const mixed = collection('mixed', [album, other]);
		const own = collection('own', [album]);
		expect(curatedOnly([mixed], album)).toBeUndefined();
		expect(curatedOnly([mixed, own], album)).toBe(own);
		expect(curatedOnly([own], other)).toBeUndefined();
	});
});
