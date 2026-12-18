import { api, type CurationSummary, type MeuralStorage } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const [collections, storage] = await Promise.all([
		api<CurationSummary[]>('curation', { fetcher: fetch }),
		// Not signed in to Meural, or Meural is slow: the page works without it.
		api<MeuralStorage>('meural/storage', { fetcher: fetch }).catch(() => null)
	]);
	return { collections, storage };
};
