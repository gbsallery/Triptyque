<script lang="ts">
	import { resolve } from '$app/paths';
	import { page } from '$app/state';
	import {
		CurateToggle,
		api,
		playlistsById,
		searchPlaylists,
		type DiscoverView,
		type Playlist
	} from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Seeded from the page load, then kept current by polling while a refresh runs.
	// svelte-ignore state_referenced_locally
	let discover = $state<DiscoverView>(data.discover);
	let query = $state('');
	let error = $state<string | null>(null);

	const catalogue = $derived(discover.catalogue);
	const playlists = $derived(catalogue?.playlists ?? []);
	const discoverUrl = resolve('/library/membership');

	/** ?category=… or ?channel=… narrows the page to that list of playlists. */
	const selection = $derived.by(() => {
		if (!catalogue) return null;
		const category = Number(page.url.searchParams.get('category'));
		if (category) {
			for (const group of catalogue.groups) {
				const found = group.categories.find((c) => c.id === category);
				if (found) return { title: found.name, parent: group.name, ids: found.playlistIds };
			}
		}
		const channel = Number(page.url.searchParams.get('channel'));
		const foundChannel = catalogue.channels.find((c) => c.id === channel);
		if (foundChannel) {
			return { title: foundChannel.name, parent: 'Channels', ids: foundChannel.playlistIds };
		}
		return null;
	});

	const results = $derived(searchPlaylists(playlists, query));
	const percent = $derived(
		discover.progress && discover.progress.expected > 0
			? Math.min(100, Math.round((100 * discover.progress.fetched) / discover.progress.expected))
			: 0
	);

	$effect(() => {
		if (discover.status !== 'refreshing') return;
		const timer = setInterval(() => {
			api<DiscoverView>('discover').then(
				(latest) => (discover = latest),
				(e: unknown) => (error = e instanceof Error ? e.message : String(e))
			);
		}, 1500);
		return () => clearInterval(timer);
	});

	async function refresh() {
		error = null;
		try {
			discover = await api<DiscoverView>('discover/refresh', { method: 'POST' });
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		}
	}
</script>

<!-- Links add ?category=/?channel= to the resolved /library/membership path, which resolve() can't express. -->
<!-- eslint-disable svelte/no-navigation-without-resolve -->
{#snippet card(playlist: Playlist)}
	<a
		class="group block"
		href={resolve('/library/membership/playlists/[id]', { id: String(playlist.id) })}
	>
		<div
			class="relative aspect-[4/3] overflow-hidden rounded bg-gray-100 ring-gray-300 group-hover:ring-2"
		>
			<img
				src={`/api/discover/covers/${playlist.id}`}
				alt=""
				loading="lazy"
				class="h-full w-full object-contain"
				onerror={(e) => e.currentTarget.classList.add('invisible')}
			/>
			{#if playlist.premium}
				<span
					class="absolute top-1.5 right-1.5 rounded bg-black/70 px-1.5 py-0.5 text-xs text-white"
				>
					Premium
				</span>
			{/if}
		</div>
		<p class="mt-1.5 line-clamp-2 text-sm font-medium" title={playlist.name}>{playlist.name}</p>
		{#if playlist.itemCount != null}
			<p class="text-xs text-gray-500">{playlist.itemCount} artworks</p>
		{/if}
	</a>
{/snippet}

{#snippet grid(list: Playlist[])}
	<ul class="mt-3 grid grid-cols-2 gap-5 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
		{#each list as playlist (playlist.id)}
			<li>
				{@render card(playlist)}
				<CurateToggle
					source={{ kind: 'meural-playlist', ref: String(playlist.id), title: playlist.name }}
				/>
			</li>
		{/each}
	</ul>
{/snippet}

<div class="flex flex-wrap items-baseline justify-between gap-4">
	<h1 class="text-2xl font-semibold">Meural membership</h1>
	<div class="flex items-center gap-4 text-sm text-gray-500">
		{#if catalogue}
			<span>
				{playlists.length} playlists · updated {new Date(
					catalogue.updatedAt * 1000
				).toLocaleDateString()}
			</span>
		{/if}
		<button
			type="button"
			class="rounded border border-gray-300 px-3 py-1 text-gray-700 hover:bg-gray-50 disabled:opacity-50"
			disabled={discover.status === 'refreshing'}
			onclick={refresh}
		>
			Refresh
		</button>
	</div>
</div>
<p class="mt-1 text-sm text-gray-600">
	Art available with your Meural membership, kept on this computer so browsing is quick.
</p>

{#if discover.status === 'refreshing'}
	<div class="mt-4" role="status" aria-live="polite">
		<div class="flex justify-between text-sm text-gray-600">
			<span>Fetching Meural's catalogue: {discover.progress?.phase ?? 'starting'}…</span>
			{#if discover.progress}
				<span>{discover.progress.fetched} of {discover.progress.expected} lists</span>
			{/if}
		</div>
		<div class="mt-1 h-1.5 overflow-hidden rounded bg-gray-200">
			<div class="h-full bg-gray-800 transition-all" style:width={`${percent}%`}></div>
		</div>
		<p class="mt-1 text-xs text-gray-500">
			{catalogue
				? 'Showing the last complete catalogue until this finishes.'
				: 'This takes a few minutes the first time; after that it is kept and refreshed weekly.'}
		</p>
	</div>
{/if}

{#if discover.status === 'failed' || error}
	<p class="mt-4 text-red-700" role="alert">
		Couldn't fetch Meural's catalogue: {error ?? discover.error}.
		{#if (discover.error ?? '').includes('No Meural account')}
			<a class="underline" href={resolve('/devices')}>Connect your Meural account</a>.
		{/if}
	</p>
{/if}

{#if catalogue}
	<div class="mt-6">
		<label class="sr-only" for="discover-search">Search playlists</label>
		<input
			id="discover-search"
			type="search"
			class="w-full rounded border border-gray-300 px-3 py-2"
			placeholder="Search playlists by name, description or category"
			bind:value={query}
		/>
	</div>

	{#if query.trim()}
		<p class="mt-4 text-sm text-gray-500">
			{results.length}
			{results.length === 1 ? 'playlist' : 'playlists'}
		</p>
		{@render grid(results)}
	{:else if selection}
		<nav class="mt-6 text-sm" aria-label="Breadcrumb">
			<a class="text-gray-600 underline hover:text-gray-900" href={discoverUrl}>
				Meural membership
			</a>
			<span class="text-gray-400">/ {selection.parent} /</span>
			<span class="font-medium">{selection.title}</span>
		</nav>
		{@render grid(playlistsById(playlists, selection.ids))}
	{:else}
		{#if catalogue.featured.length > 0}
			<section class="mt-8">
				<h2 class="text-lg font-semibold">Featured</h2>
				{@render grid(playlistsById(playlists, catalogue.featured).slice(0, 10))}
			</section>
		{/if}

		{#each catalogue.groups as group (group.id)}
			{@const categories = group.categories.filter((c) => c.playlistIds.length > 0)}
			{#if categories.length > 0}
				<section class="mt-8">
					<h2 class="text-lg font-semibold">{group.name}</h2>
					<ul class="mt-3 flex flex-wrap gap-2">
						{#each categories as category (category.id)}
							<li>
								<a
									class="block rounded-full bg-gray-100 px-3 py-1 text-sm text-gray-800 hover:bg-gray-200"
									href={`${discoverUrl}?category=${category.id}`}
								>
									{category.name}
									<span class="text-gray-500">{category.playlistIds.length}</span>
								</a>
							</li>
						{/each}
					</ul>
				</section>
			{/if}
		{/each}

		{#if catalogue.channels.length > 0}
			<section class="mt-8">
				<h2 class="text-lg font-semibold">Channels</h2>
				<ul class="mt-3 flex flex-wrap gap-2">
					{#each catalogue.channels as channel (channel.id)}
						<li>
							<a
								class="block rounded-full bg-gray-100 px-3 py-1 text-sm text-gray-800 hover:bg-gray-200"
								href={`${discoverUrl}?channel=${channel.id}`}
								title={channel.description ?? ''}
							>
								{channel.name}
								<span class="text-gray-500">{channel.playlistIds.length}</span>
							</a>
						</li>
					{/each}
				</ul>
			</section>
		{/if}
	{/if}
{/if}
<!-- eslint-enable svelte/no-navigation-without-resolve -->
