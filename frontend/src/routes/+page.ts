import { api, type Status } from '#lib';
import type { PageLoad } from './$types';

export const ssr = false;

export const load: PageLoad = async ({ fetch }) => {
	try {
		return { status: await api<Status>('status', fetch) };
	} catch {
		return { status: null };
	}
};
