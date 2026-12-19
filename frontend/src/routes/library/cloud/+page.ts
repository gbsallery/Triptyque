import { api, type LibraryView } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => ({
	library: await api<LibraryView>('library', { fetcher: fetch })
});
