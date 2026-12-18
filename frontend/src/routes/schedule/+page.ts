import {
	api,
	type Account,
	type CurationSummary,
	type Device,
	type Room,
	type ScheduleView
} from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => {
	const [account, rooms, schedules, curation] = await Promise.all([
		api<Account>('meural/account', { fetcher: fetch }),
		api<Room[]>('rooms', { fetcher: fetch }),
		api<ScheduleView[]>('schedules', { fetcher: fetch }),
		api<CurationSummary[]>('curation', { fetcher: fetch })
	]);
	let devices: Device[] = [];
	if (account.connected) {
		devices = await api<Device[]>('devices', { fetcher: fetch }).catch(() => []);
	}
	return { rooms, schedules, curation, devices };
};
