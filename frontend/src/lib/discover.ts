import type { Playlist } from './api';

/** Playlists whose name, description or categories contain every word of `query` (any case, ignoring accents). */
export function searchPlaylists(playlists: Playlist[], query: string): Playlist[] {
	const words = fold(query).split(/\s+/).filter(Boolean);
	if (words.length === 0) return [];
	return playlists.filter((p) => {
		const haystack = fold(`${p.name} ${p.description ?? ''} ${p.categories.join(' ')}`);
		return words.every((w) => haystack.includes(w));
	});
}

/** The playlists with these ids, in that order, skipping any the catalogue doesn't have. */
export function playlistsById(playlists: Playlist[], ids: number[]): Playlist[] {
	const byId = new Map(playlists.map((p) => [p.id, p]));
	return ids.flatMap((id) => byId.get(id) ?? []);
}

function fold(text: string): string {
	return text
		.normalize('NFD')
		.replace(/\p{Diacritic}/gu, '')
		.toLowerCase();
}
