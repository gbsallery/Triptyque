import { api, ApiError, type Device } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	try {
		return { devices: await api<Device[]>('devices', { fetcher: fetch }), problem: null };
	} catch (e) {
		if (e instanceof ApiError && e.status === 409) {
			return { devices: null, problem: 'not-connected' as const };
		}
		return { devices: null, problem: e instanceof Error ? e.message : String(e) };
	}
};
