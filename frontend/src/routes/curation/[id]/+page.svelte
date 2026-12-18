<script lang="ts">
	import { goto, invalidateAll } from '$app/navigation';
	import { resolve } from '$app/paths';
	import {
		CropPreview,
		api,
		collectionSummaries,
		filterItems,
		sourceKind,
		type CurationSource,
		type ItemFilter,
		type TriptyqueCollection
	} from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	const collection = $derived(data.detail.collection);
	const items = $derived(data.detail.items);
	let excluded = $derived(collection.excluded);
	let filter = $state<ItemFilter>('all');
	const shown = $derived(filterItems(items, excluded, filter));
	const playable = $derived(
		items.filter((i) => i.meuralId != null && !excluded.includes(i.key)).length
	);
	const libraryChoices = $derived(
		collectionSummaries(data.library.items, 0)
			.map((c) => c.name)
			.filter(
				(n) => !collection.sources.some((s) => s.kind === 'library-collection' && s.ref === n)
			)
	);

	// svelte-ignore state_referenced_locally
	let name = $state(data.detail.collection.name);
	let libraryChoice = $state('');
	let busy = $state<string | null>(null);
	let error = $state<string | null>(null);

	async function run(what: string, action: () => Promise<unknown>) {
		busy = what;
		error = null;
		try {
			await action();
			await invalidateAll();
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			busy = null;
		}
	}

	const rename = () =>
		run('rename', () =>
			api<TriptyqueCollection>(`curation/${collection.id}`, { method: 'PATCH', body: { name } })
		);

	const addLibrary = () =>
		run('add', async () => {
			await api(`curation/${collection.id}/sources`, {
				method: 'POST',
				body: { kind: 'library-collection', ref: libraryChoice, title: libraryChoice }
			});
			libraryChoice = '';
		});

	const removeSource = (source: CurationSource) =>
		run('remove', () =>
			api(`curation/${collection.id}/sources/remove`, { method: 'POST', body: source })
		);

	async function toggle(key: string) {
		const out = !excluded.includes(key);
		excluded = out ? [...excluded, key] : excluded.filter((k) => k !== key);
		try {
			await api(`curation/${collection.id}/exclusions`, {
				method: 'POST',
				body: { key, excluded: out }
			});
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
			await invalidateAll();
		}
	}

	async function remove() {
		if (!confirm(`Delete ${collection.name}? Its sources are kept where they came from.`)) return;
		error = null;
		try {
			await api(`curation/${collection.id}`, { method: 'DELETE' });
			await goto(resolve('/curation'));
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		}
	}
</script>

<nav class="text-sm" aria-label="Breadcrumb">
	<a class="text-gray-600 underline hover:text-gray-900" href={resolve('/curation')}>Curation</a>
	<span class="text-gray-400">/</span>
	<span class="font-medium">{collection.name}</span>
</nav>

<form
	class="mt-4 flex flex-wrap items-center gap-2"
	onsubmit={(e) => {
		e.preventDefault();
		void rename();
	}}
>
	<label class="sr-only" for="collection-name">Name</label>
	<input
		id="collection-name"
		class="rounded border border-gray-300 px-2 py-1 text-2xl font-semibold"
		bind:value={name}
	/>
	{#if name.trim() !== collection.name}
		<button class="rounded bg-gray-900 px-3 py-1 text-sm text-white" disabled={busy != null}>
			Rename
		</button>
	{/if}
	<button
		type="button"
		class="ml-auto rounded border border-gray-300 px-3 py-1 text-sm text-red-700"
		onclick={remove}
	>
		Delete
	</button>
</form>
<p class="mt-1 text-sm text-gray-500">
	{playable} to show of {items.length} items
</p>
{#if error}<p class="mt-2 text-sm text-red-700">{error}</p>{/if}

<section class="mt-6">
	<h2 class="text-lg font-semibold">Made from</h2>
	{#if collection.sources.length === 0}
		<p class="mt-1 text-sm text-gray-500">Nothing yet.</p>
	{:else}
		<ul class="mt-2 divide-y divide-gray-200 rounded border border-gray-200 text-sm">
			{#each collection.sources as source (`${source.kind}:${source.ref}`)}
				<li class="flex items-center justify-between gap-4 px-3 py-2">
					<span>
						<span class="font-medium">{source.title}</span>
						<span class="text-gray-500"> · {sourceKind(source)}</span>
					</span>
					<button
						class="text-gray-600 underline disabled:opacity-40"
						disabled={busy != null}
						aria-label={`Remove ${source.title}`}
						onclick={() => removeSource(source)}
					>
						Remove
					</button>
				</li>
			{/each}
		</ul>
	{/if}
	{#each data.problems as problem (problem)}
		<p class="mt-2 text-sm text-amber-700">Couldn't read {problem}</p>
	{/each}
	<form
		class="mt-3 flex flex-wrap items-center gap-2 text-sm"
		onsubmit={(e) => {
			e.preventDefault();
			void addLibrary();
		}}
	>
		<label for="library-source">Add a Library collection</label>
		<select
			id="library-source"
			class="rounded border border-gray-300 px-2 py-1"
			bind:value={libraryChoice}
		>
			<option value="" disabled>Choose…</option>
			{#each libraryChoices as choice (choice)}
				<option value={choice}>{choice}</option>
			{/each}
		</select>
		<button
			class="rounded bg-gray-900 px-3 py-1 text-white disabled:opacity-40"
			disabled={!libraryChoice || busy != null}
		>
			{busy === 'add' ? 'Adding…' : 'Add'}
		</button>
	</form>
	<p class="mt-2 text-sm text-gray-500">
		To add a Meural playlist or a Photoprism album, moment or place, open it in <a
			class="underline"
			href={resolve('/discover')}
		>
			Discover
		</a> and choose this collection there. Single artworks can be added from the Library.
	</p>
</section>

<section class="mt-8">
	<div class="flex flex-wrap items-baseline gap-3">
		<h2 class="text-lg font-semibold">Items</h2>
		<div class="flex gap-1 text-sm" role="group" aria-label="Show">
			{#each [['all', 'All'], ['in', 'Shown'], ['out', 'Left out']] as [value, label] (value)}
				<button
					class={`rounded-full px-3 py-0.5 ${filter === value ? 'bg-gray-900 text-white' : 'bg-gray-100'}`}
					aria-pressed={filter === value}
					onclick={() => (filter = value as ItemFilter)}
				>
					{label}
				</button>
			{/each}
		</div>
	</div>
	<p class="mt-1 text-sm text-gray-500">Click an item to leave it out, or to put it back.</p>
	<ul class="mt-3 grid grid-cols-2 gap-4 sm:grid-cols-4 lg:grid-cols-6">
		{#each shown as item (item.key)}
			{@const out = excluded.includes(item.key)}
			<li>
				<button
					class="block w-full text-left"
					aria-pressed={!out}
					aria-label={`${out ? 'Put back' : 'Leave out'} ${item.title ?? 'Untitled'}`}
					onclick={() => toggle(item.key)}
				>
					<div class="relative">
						<div class="aspect-square w-full overflow-hidden rounded bg-gray-100">
							{#if item.thumb}
								<CropPreview src={`/api/${item.thumb}`} class={out ? 'opacity-30 grayscale' : ''} />
							{:else if item.sdCanvas != null}
								<div
									class="flex h-full w-full items-center justify-center bg-gray-800 text-4xl text-white"
									class:opacity-30={out}
									aria-hidden="true"
								>
									▶
								</div>
							{/if}
						</div>
						{#if out}
							<span
								class="absolute top-1 left-1 rounded bg-gray-900/80 px-1.5 py-0.5 text-xs text-white"
							>
								Left out
							</span>
						{:else if item.meuralId == null && !item.photoHash && item.sdCanvas == null}
							<span
								class="absolute top-1 left-1 rounded bg-white/90 px-1.5 py-0.5 text-xs text-gray-700"
							>
								Not on Meural
							</span>
						{/if}
					</div>
					<p class="mt-1 truncate text-sm">{item.title ?? 'Untitled'}</p>
					<p class="truncate text-xs text-gray-500">{item.source}</p>
				</button>
			</li>
		{/each}
	</ul>
	{#if shown.length === 0}
		<p class="mt-2 text-sm text-gray-500">Nothing here.</p>
	{/if}
</section>
