import { api, type SdCards } from '#lib';
import type { PageLoad } from './$types';

export const load: PageLoad = async ({ fetch }) => ({
	sdCards: await api<SdCards>('sd-cards', { fetcher: fetch })
});
