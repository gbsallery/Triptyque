<script lang="ts">
	import { resolve } from '$app/paths';
	import {
		api,
		collectionsOf,
		filterLibrary,
		LibraryItemDialog,
		MetadataOverview,
		type LibraryItem,
		type LibraryView
	} from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Seeded from the page load, then kept current by polling while a refresh runs.
	// svelte-ignore state_referenced_locally
	let library = $state<LibraryView>(data.library);
	let query = $state('');
	let collection = $state<string | null>(null);
	let error = $state<string | null>(null);
	let open = $state<LibraryItem | null>(null);
	let showOverview = $state(false);

	const PAGE = 120;
	let shown = $state(PAGE);

	const collections = $derived(collectionsOf(library.items));
	const matches = $derived(filterLibrary(library.items, query, collection));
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
	<h1 class="text-2xl font-semibold">Library</h1>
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
	<div class="mt-6 flex flex-wrap gap-3">
		<label class="sr-only" for="library-search">Search titles and artists</label>
		<input
			id="library-search"
			type="search"
			class="min-w-60 flex-1 rounded border border-gray-300 px-3 py-2"
			placeholder="Search titles and artists"
			bind:value={query}
		/>
		<label class="sr-only" for="library-collection">Collection</label>
		<select
			id="library-collection"
			class="rounded border border-gray-300 px-3 py-2"
			bind:value={collection}
		>
			<option value={null}>All collections ({library.items.length})</option>
			{#each collections as name (name)}
				<option value={name}>{name}</option>
			{/each}
		</select>
	</div>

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
						<img
							src={`/api/library/thumbs/${item.id}`}
							alt=""
							loading="lazy"
							class="h-full w-full object-cover"
							onerror={(e) => e.currentTarget.classList.add('invisible')}
						/>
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
{:else if library.status === 'ready'}
	<p class="mt-6 text-gray-600">Nothing in the library yet.</p>
{/if}

{#if open}
	<LibraryItemDialog item={open} onclose={() => (open = null)} />
{/if}
