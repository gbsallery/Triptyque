import { describe, expect, it } from 'vitest';
import type { CuratedItem } from './api';
import { filterItems, sameSource, sourceKind } from './curation';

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
