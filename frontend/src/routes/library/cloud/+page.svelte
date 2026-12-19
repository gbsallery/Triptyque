<script lang="ts">
	import { resolve } from '$app/paths';
	import { page } from '$app/state';
	import {
		api,
		ANY_SHAPE,
		CropPreview,
		CurateToggle,
		collectionSummaries,
		filterByShape,
		filterLibrary,
		LibraryItemDialog,
		MetadataOverview,
		type LibraryItem,
		type Shape,
		type LibraryView
	} from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Seeded from the page load, then kept current by polling while a refresh runs.
	// svelte-ignore state_referenced_locally
	let library = $state<LibraryView>(data.library);
	let query = $state('');
	/** The collection being browsed (?collection=…), or all items (?all), or neither: the collections. */
	const collection = $derived(page.url.searchParams.get('collection'));
	const all = $derived(page.url.searchParams.has('all'));
	/** Collections come first; searching from there looks through every item. */
	const showingCollections = $derived(collection == null && !all && query.trim() === '');
	let error = $state<string | null>(null);
	let open = $state<LibraryItem | null>(null);
	let showOverview = $state(false);

	const PAGE = 120;
	let shown = $state(PAGE);

	/** Orientation and still/video filters, kept while moving between collections. */
	let shape = $state<Shape>({ ...ANY_SHAPE });
	const shaped = $derived(filterByShape(library.items, shape));
	const filtered = $derived(shape.orientation !== 'any' || shape.kind !== 'any');
	const collections = $derived(collectionSummaries(shaped));
	/** A picture from each of the first few collections, so "All items" looks like the mix it is. */
	const allPreviews = $derived([...new Set(collections.map((c) => c.previews[0]))].slice(0, 4));
	const libraryUrl = resolve('/library/cloud');
	const collectionUrl = (name: string) => `${libraryUrl}?collection=${encodeURIComponent(name)}`;
	const matches = $derived(filterLibrary(shaped, query, collection));
	const visible = $derived(matches.slice(0, shown));
	const percent = $derived(
		library.progress && library.progress.expected > 0
			? Math.min(100, Math.round((100 * library.progress.fetched) / library.progress.expected))
			: 0
	);
	const updated = $derived(
		library.updatedAt ? new Date(library.updatedAt * 1000).toLocaleString() : null
	);

	// Start again from the top whenever the filter changes.
	$effect(() => {
		void query;
		void collection;
		void shape.orientation;
		void shape.kind;
		shown = PAGE;
	});

	// Poll for progress while the server is refreshing.
	$effect(() => {
		if (library.status !== 'refreshing') return;
		const timer = setInterval(() => {
			api<LibraryView>('library').then(
				(latest) => (library = latest),
				(e: unknown) => (error = e instanceof Error ? e.message : String(e))
			);
		}, 1000);
		return () => clearInterval(timer);
	});

	async function refresh() {
		error = null;
		try {
			library = await api<LibraryView>('library/refresh', { method: 'POST' });
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		}
	}

	/** Shows more cards when the end of the grid scrolls into view. */
	function more(node: HTMLElement) {
		const observer = new IntersectionObserver(
			(entries) => {
				if (entries.some((e) => e.isIntersecting)) shown += PAGE;
			},
			{ rootMargin: '800px' }
		);
		observer.observe(node);
		return { destroy: () => observer.disconnect() };
	}
</script>

<div class="flex flex-wrap items-baseline justify-between gap-4">
	<h1 class="text-2xl font-semibold">Meural cloud</h1>
	<div class="flex items-center gap-4 text-sm text-gray-500">
		{#if updated}<span>Updated {updated}</span>{/if}
		<button
			type="button"
			class="rounded border border-gray-300 px-3 py-1 text-gray-700 hover:bg-gray-50 disabled:opacity-50"
			disabled={library.status === 'refreshing'}
			onclick={refresh}
		>
			Refresh
		</button>
		<button
			type="button"
			class="rounded border border-gray-300 px-3 py-1 text-gray-700 hover:bg-gray-50"
			aria-expanded={showOverview}
			onclick={() => (showOverview = !showOverview)}
		>
			Metadata
		</button>
	</div>
</div>

{#if library.status === 'refreshing'}
	<div class="mt-4" role="status" aria-live="polite">
		<div class="flex justify-between text-sm text-gray-600">
			<span>Fetching from Meural: {library.progress?.phase ?? 'starting'}…</span>
			{#if library.progress}
				<span>{library.progress.fetched} of {library.progress.expected} so far</span>
			{/if}
		</div>
		<div class="mt-1 h-1.5 overflow-hidden rounded bg-gray-200">
			<div class="h-full bg-gray-800 transition-all" style:width={`${percent}%`}></div>
		</div>
		{#if library.updatedAt}
			<p class="mt-1 text-xs text-gray-500">
				Showing the last complete listing until this finishes.
			</p>
		{/if}
	</div>
{/if}

{#if library.status === 'failed' || error}
	<p class="mt-4 text-red-700" role="alert">
		Couldn't fetch the library: {error ?? library.error}.
		{#if (library.error ?? '').includes('No Meural account')}
			<a class="underline" href={resolve('/devices')}>Connect your Meural account</a>.
		{/if}
	</p>
{/if}

{#if showOverview && library.items.length > 0}
	<MetadataOverview />
{/if}

{#if library.items.length > 0}
	<!-- Collection links add a query to the resolved /library/cloud path, which resolve() can't express. -->
	<!-- eslint-disable svelte/no-navigation-without-resolve -->
	{#if collection != null || all}
		<nav class="mt-6 text-sm" aria-label="Breadcrumb">
			<a class="text-gray-600 underline hover:text-gray-900" href={libraryUrl}>Collections</a>
			<span class="text-gray-400">/</span>
			<span class="font-medium">{collection ?? 'All items'}</span>
		</nav>
	{/if}
	<div class="mt-4 flex flex-wrap gap-3">
		<label class="sr-only" for="library-search">Search titles and artists</label>
		<input
			id="library-search"
			type="search"
			class="min-w-60 flex-1 rounded border border-gray-300 px-3 py-2"
			placeholder={collection
				? `Search ${collection}`
				: 'Search titles and artists in every collection'}
			bind:value={query}
		/>
		<label class="sr-only" for="library-orientation">Orientation</label>
		<select
			id="library-orientation"
			class="rounded border border-gray-300 px-3 py-2"
			bind:value={shape.orientation}
		>
			<option value="any">Portrait and landscape</option>
			<option value="portrait">Portrait only</option>
			<option value="landscape">Landscape only</option>
		</select>
		<label class="sr-only" for="library-kind">Stills or video</label>
		<select
			id="library-kind"
			class="rounded border border-gray-300 px-3 py-2"
			bind:value={shape.kind}
		>
			<option value="any">Stills and video</option>
			<option value="still">Stills only</option>
			<option value="video">Video only</option>
		</select>
		{#if filtered}
			<button
				type="button"
				class="text-sm text-gray-600 underline"
				onclick={() => (shape = { ...ANY_SHAPE })}
			>
				Clear filters
			</button>
		{/if}
	</div>

	{#if showingCollections}
		<p class="mt-3 text-sm text-gray-500">
			{collections.length} collections · {shaped.length} items{filtered
				? ` match (of ${library.items.length})`
				: ''}
		</p>
		<ul class="mt-3 grid grid-cols-2 gap-5 sm:grid-cols-3 md:grid-cols-4">
			<li>
				{@render collectionCard('All items', shaped.length, allPreviews, `${libraryUrl}?all`)}
			</li>
			{#each collections as c (c.name)}
				<li>
					{@render collectionCard(c.name, c.count, c.previews, collectionUrl(c.name))}
					<CurateToggle source={{ kind: 'library-collection', ref: c.name, title: c.name }} />
				</li>
			{/each}
			{#if shape.kind !== 'still'}
				<li>
					<a class="group block" href={resolve('/library/cloud/sd-cards')}>
						<div
							class="flex aspect-square items-center justify-center rounded bg-gray-800 text-5xl text-white ring-gray-300 group-hover:ring-2"
							aria-hidden="true"
						>
							▶
						</div>
						<p class="mt-1.5 text-sm font-medium">SD cards</p>
						<p class="text-xs text-gray-500">Videos on the canvases themselves</p>
					</a>
				</li>
			{/if}
		</ul>
	{:else}
		<p class="mt-3 text-sm text-gray-500">
			{matches.length}
			{matches.length === 1 ? 'item' : 'items'}
		</p>

		<ul class="mt-3 grid grid-cols-2 gap-5 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6">
			{#each visible as item (item.id)}
				<li class="min-w-0">
					<button
						type="button"
						class="block w-full text-left"
						onclick={() => (open = item)}
						aria-label={`Details of ${item.title ?? 'Untitled'}`}
					>
						<div class="relative aspect-square overflow-hidden rounded bg-gray-100">
							<CropPreview src={`/api/library/thumbs/${item.id}`} />
							{#if item.type === 'video'}
								<span
									class="absolute top-1.5 right-1.5 rounded bg-black/70 px-1.5 py-0.5 text-xs text-white"
								>
									Video
								</span>
							{/if}
						</div>
						<p class="mt-1.5 truncate text-sm font-medium" title={item.title ?? ''}>
							{item.title ?? 'Untitled'}
						</p>
						<p class="truncate text-xs text-gray-500" title={item.artist ?? ''}>
							{item.artist ?? '—'}
						</p>
					</button>
				</li>
			{/each}
		</ul>
		{#if visible.length < matches.length}
			<div use:more class="py-8 text-center text-sm text-gray-400">Loading more…</div>
		{/if}
	{/if}
	<!-- eslint-enable svelte/no-navigation-without-resolve -->
{:else if library.status === 'ready'}
	<p class="mt-6 text-gray-600">Nothing in the library yet.</p>
{/if}

{#if open}
	<LibraryItemDialog item={open} onclose={() => (open = null)} />
{/if}

<!-- Collection links are the resolved /library/cloud path plus a query; see above. -->
<!-- eslint-disable svelte/no-navigation-without-resolve -->
{#snippet collectionCard(name: string, count: number, previews: number[], href: string)}
	<a class="group block" {href}>
		<div
			class="grid aspect-square grid-cols-2 grid-rows-2 gap-0.5 overflow-hidden rounded bg-gray-100 ring-gray-300 group-hover:ring-2"
		>
			{#each previews as id (id)}
				<img
					src={`/api/library/thumbs/${id}`}
					alt=""
					loading="lazy"
					class={[
						'h-full w-full object-contain',
						previews.length === 1 && 'col-span-2 row-span-2',
						previews.length === 2 && 'row-span-2'
					]}
					onerror={(e) => e.currentTarget.classList.add('invisible')}
				/>
			{/each}
		</div>
		<p class="mt-1.5 truncate text-sm font-medium" title={name}>{name}</p>
		<p class="text-xs text-gray-500">{count} {count === 1 ? 'item' : 'items'}</p>
	</a>
{/snippet}
<!-- eslint-enable svelte/no-navigation-without-resolve -->
