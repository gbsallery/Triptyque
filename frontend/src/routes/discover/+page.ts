import { redirect } from '@sveltejs/kit';
import { resolve } from '$app/paths';
import type { PageLoad } from './$types';

/** Discover is now the Library's Meural membership tab; this keeps old links working. */
export const load: PageLoad = () => redirect(308, resolve('/library/membership'));
