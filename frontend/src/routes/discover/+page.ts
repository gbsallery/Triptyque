import { api, type DiscoverView } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => ({
	discover: await api<DiscoverView>('discover', { fetcher: fetch })
});
