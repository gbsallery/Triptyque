import { describe, expect, it } from 'vitest';
import type { CuratedItem } from './api';
import { curatedOnly, filterItems, groupTriptychs, sameSource, sourceKind } from './curation';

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

describe('groupTriptychs', () => {
	const item = (key: string) =>
		({
			key,
			title: key,
			artist: null,
			type: 'image',
			orientation: null,
			thumb: null,
			meuralId: 1,
			source: ''
		}) as const;
	const items = ['a', 'b', 'c', 'd', 'e'].map(item);

	it('pulls each triptych together where its first item is, in its own order', () => {
		const groups = groupTriptychs(items, [['d', 'b']]);
		expect(groups.map((g) => [g.triptych, g.items.map((i) => i.key)])).toEqual([
			[null, ['a']],
			[0, ['d', 'b']],
			[null, ['c']],
			[null, ['e']]
		]);
	});

	it('leaves out triptych items not in the list (filtered away)', () => {
		const groups = groupTriptychs(items.slice(0, 2), [['b', 'z']]);
		expect(groups.map((g) => g.items.map((i) => i.key))).toEqual([['a'], ['b']]);
	});
});
