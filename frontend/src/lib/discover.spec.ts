import { describe, expect, it } from 'vitest';
import type { Playlist } from './api';
import { playlistsById, searchPlaylists } from './discover';

const playlist = (
	id: number,
	name: string,
	description: string | null,
	categories: string[]
): Playlist => ({
	id,
	name,
	description,
	itemCount: 20,
	orientation: 'mixed',
	categories,
	premium: false
});

const playlists = [
	playlist(1, 'Hopper: Sea and Shore', 'Edward Hopper by the water', ['Painting']),
	playlist(2, 'Key Works: Georgia O’Keeffe', null, ['Modernism', 'Painting']),
	playlist(3, 'Musée d’Orsay Picks', 'Impressionists', ['Museums'])
];

describe('searchPlaylists', () => {
	it('matches name, description and categories, every word, ignoring case and accents', () => {
		expect(searchPlaylists(playlists, 'hopper water').map((p) => p.id)).toEqual([1]);
		expect(searchPlaylists(playlists, 'modernism').map((p) => p.id)).toEqual([2]);
		expect(searchPlaylists(playlists, 'musee').map((p) => p.id)).toEqual([3]);
		expect(searchPlaylists(playlists, 'painting').map((p) => p.id)).toEqual([1, 2]);
	});

	it('finds nothing for an empty query', () => {
		expect(searchPlaylists(playlists, '  ')).toEqual([]);
	});
});

describe('playlistsById', () => {
	it('keeps the given order and skips unknown ids', () => {
		expect(playlistsById(playlists, [3, 99, 1]).map((p) => p.id)).toEqual([3, 1]);
	});
});
