import { api, ApiError, type Diagnostics } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	try {
		return { diagnostics: await api<Diagnostics>('diagnostics', { fetcher: fetch }) };
	} catch (e) {
		if (e instanceof ApiError) return { diagnostics: null, error: e.message };
		throw e;
	}
};
