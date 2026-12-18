import { api, type Account, type Device } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const account = await api<Account>('meural/account', { fetcher: fetch });
	let devices: Device[] = [];
	let problem: string | null = null;
	if (account.connected) {
		try {
			devices = await api<Device[]>('devices', { fetcher: fetch });
		} catch (e) {
			problem = e instanceof Error ? e.message : String(e);
		}
	}
	return { account, devices, problem };
};
