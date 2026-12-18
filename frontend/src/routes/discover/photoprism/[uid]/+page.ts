import { api, type PhotoprismAlbumPage } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch, params }) => ({
	first: await api<PhotoprismAlbumPage>(`photoprism/albums/${params.uid}`, { fetcher: fetch })
});
