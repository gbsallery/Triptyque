import { api, type PhotoprismCollections, type PhotoprismStatus } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const status = await api<PhotoprismStatus>('photoprism', { fetcher: fetch });
	let collections: PhotoprismCollections | null = null;
	let problem: string | null = null;
	if (status.connected) {
		try {
			collections = await api<PhotoprismCollections>('photoprism/collections', { fetcher: fetch });
		} catch (e) {
			problem = e instanceof Error ? e.message : String(e);
		}
	}
	return { status, collections, problem };
};
