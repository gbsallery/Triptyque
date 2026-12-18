import { api, type PlaylistDetail } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch, params }) => ({
	detail: await api<PlaylistDetail>(`discover/playlists/${params.id}`, { fetcher: fetch })
});
