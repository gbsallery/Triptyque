import { api, type Account, type Device, type Room } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const [account, rooms] = await Promise.all([
		api<Account>('meural/account', { fetcher: fetch }),
		api<Room[]>('rooms', { fetcher: fetch })
	]);
	let devices: Device[] = [];
	let problem: string | null = null;
	if (account.connected) {
		try {
			devices = await api<Device[]>('devices', { fetcher: fetch });
		} catch (e) {
			problem = e instanceof Error ? e.message : String(e);
		}
	}
	return { account, rooms, devices, problem };
};
