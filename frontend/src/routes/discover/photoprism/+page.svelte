<script lang="ts">
	import { resolve } from '$app/paths';
	import { page } from '$app/state';
	import { CurateToggle, DiscoverTabs } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	let query = $state('');
	const types = $derived(data.collections?.types ?? []);
	const selected = $derived(
		types.find((t) => t.type === page.url.searchParams.get('type')) ?? types[0]
	);
	const shown = $derived.by(() => {
		const words = query.toLowerCase().split(/\s+/).filter(Boolean);
		const albums = selected?.albums ?? [];
		return words.length === 0
			? albums
			: albums.filter((a) => words.every((w) => a.title.toLowerCase().includes(w)));
	});
	const here = resolve('/discover/photoprism');
</script>

<DiscoverTabs current="photoprism" />

<h1 class="text-2xl font-semibold">Photoprism</h1>

{#if !data.status.connected}
	<p class="mt-4">
		No Photoprism server is connected yet.
		<a class="underline" href={resolve('/devices')}>Connect one on the Devices page</a> with an app password.
	</p>
{:else if data.problem}
	<p class="mt-4 text-red-700" role="alert">
		Couldn't load Photoprism's collections: {data.problem}
	</p>
{:else}
	<p class="mt-1 text-sm text-gray-600">From {data.status.url}.</p>
	<!-- Tabs add ?type= to the resolved path, which resolve() can't express. -->
	<!-- eslint-disable svelte/no-navigation-without-resolve -->
	<nav class="mt-5 flex flex-wrap gap-2" aria-label="Kinds of collection">
		{#each types as kind (kind.type)}
			<a
				href={`${here}?type=${kind.type}`}
				aria-current={kind === selected ? 'page' : undefined}
				class={kind === selected
					? 'rounded-full bg-gray-900 px-3 py-1 text-sm text-white'
					: 'rounded-full bg-gray-100 px-3 py-1 text-sm text-gray-800 hover:bg-gray-200'}
			>
				{kind.label} <span class="opacity-60">{kind.albums.length}</span>
			</a>
		{/each}
	</nav>
	<!-- eslint-enable svelte/no-navigation-without-resolve -->

	<label class="sr-only" for="photoprism-search">Search {selected?.label}</label>
	<input
		id="photoprism-search"
		type="search"
		class="mt-4 w-full rounded border border-gray-300 px-3 py-2"
		placeholder={`Search ${selected?.label.toLowerCase() ?? 'collections'} by name`}
		bind:value={query}
	/>

	{#if shown.length === 0}
		<p class="mt-6 text-gray-500">Nothing here.</p>
	{:else}
		<ul class="mt-5 grid grid-cols-2 gap-5 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
			{#each shown as album (album.uid)}
				<li>
					<a class="group block" href={resolve('/discover/photoprism/[uid]', { uid: album.uid })}>
						<div
							class="aspect-square overflow-hidden rounded bg-gray-100 ring-gray-300 group-hover:ring-2"
						>
							<img
								src={`/api/photoprism/cover-previews/${album.uid}`}
								alt=""
								loading="lazy"
								class="h-full w-full object-contain"
								onerror={(e) => e.currentTarget.classList.add('invisible')}
							/>
						</div>
						<p class="mt-1.5 line-clamp-2 text-sm font-medium" title={album.title}>{album.title}</p>
						{#if album.photoCount != null}
							<p class="text-xs text-gray-500">{album.photoCount} items</p>
						{/if}
					</a>
					<CurateToggle source={{ kind: 'photoprism-album', ref: album.uid, title: album.title }} />
				</li>
			{/each}
		</ul>
	{/if}
{/if}
