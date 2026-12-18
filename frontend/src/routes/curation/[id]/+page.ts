import { api, type CollectionItems, type CurationSummary, type LibraryView } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch, params }) => {
	const [detail, all, library] = await Promise.all([
		api<CollectionItems>(`curation/${params.id}`, { fetcher: fetch }),
		api<CurationSummary[]>('curation', { fetcher: fetch }),
		api<LibraryView>('library', { fetcher: fetch })
	]);
	const summary = all.find((c) => c.collection.id === params.id);
	return { detail, problems: summary?.problems ?? [], library };
};
