<script lang="ts">
	import { resolve } from '$app/paths';
	import { api, type CurationSource, type CurationSummary, type TriptyqueCollection } from './api';
	import { sameSource } from './curation';

	/** Offers to put [source] (a playlist, a Photoprism collection or an artwork) into a Triptyque Collection. */
	let { source }: { source: CurationSource } = $props();

	const NEW = '__new__';
	let collections = $state<CurationSummary[] | null>(null);
	let chosen = $state('');
	let name = $state('');
	let busy = $state(false);
	let error = $state<string | null>(null);

	const holding = $derived(
		(collections ?? []).filter((c) => c.collection.sources.some((s) => sameSource(s, source)))
	);
	const others = $derived(
		(collections ?? []).filter((c) => !c.collection.sources.some((s) => sameSource(s, source)))
	);

	$effect(() => {
		api<CurationSummary[]>('curation').then(
			(all) => {
				collections = all;
				chosen = all.find((c) => !c.collection.sources.some((s) => sameSource(s, source)))
					? ''
					: NEW;
			},
			(e: unknown) => (error = e instanceof Error ? e.message : String(e))
		);
	});

	async function add() {
		busy = true;
		error = null;
		try {
			let id = chosen;
			if (chosen === NEW) {
				id = (await api<TriptyqueCollection>('curation', { method: 'POST', body: { name } })).id;
			}
			await api(`curation/${id}/sources`, { method: 'POST', body: source });
			collections = await api<CurationSummary[]>('curation');
			chosen = '';
			name = '';
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			busy = false;
		}
	}
</script>

<div class="text-sm">
	{#if holding.length > 0}
		<p class="text-gray-600">
			In
			{#each holding as c, i (c.collection.id)}
				{i > 0 ? ', ' : ''}<a
					class="underline"
					href={resolve('/curation/[id]', { id: c.collection.id })}
				>
					{c.collection.name}
				</a>
			{/each}
		</p>
	{/if}
	{#if collections}
		<form
			class="mt-2 flex flex-wrap items-center gap-2"
			onsubmit={(e) => {
				e.preventDefault();
				void add();
			}}
		>
			<label class="sr-only" for={`add-${source.kind}-${source.ref}`}>Add to a collection</label>
			<select
				id={`add-${source.kind}-${source.ref}`}
				class="rounded border border-gray-300 px-2 py-1"
				bind:value={chosen}
			>
				{#if others.length > 0}
					<option value="" disabled>Add to a collection…</option>
				{/if}
				{#each others as c (c.collection.id)}
					<option value={c.collection.id}>{c.collection.name}</option>
				{/each}
				<option value={NEW}>A new collection…</option>
			</select>
			{#if chosen === NEW}
				<input
					class="rounded border border-gray-300 px-2 py-1"
					placeholder="Its name"
					aria-label="New collection's name"
					bind:value={name}
				/>
			{/if}
			<button
				class="rounded bg-gray-900 px-3 py-1 text-white disabled:opacity-40"
				disabled={busy || !chosen || (chosen === NEW && !name.trim())}
			>
				{busy ? 'Adding…' : 'Add'}
			</button>
		</form>
	{/if}
	{#if error}<p class="mt-1 text-red-700">{error}</p>{/if}
</div>
