import { api, type CurationSummary } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => ({
	collections: await api<CurationSummary[]>('curation', { fetcher: fetch })
});
