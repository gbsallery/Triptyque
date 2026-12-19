<script lang="ts">
	import { api, type Device, type ScheduleUpdate, type ScheduleView } from './api';
	import type { Room } from './rooms';
	import MeuralFrame from './MeuralFrame.svelte';
	import { move, roomTabs } from './rooms';
	import { MODES, ORDERS, draftOf, isChanged, until } from './schedule';

	let {
		room,
		view,
		collections,
		devices,
		onsaved
	}: {
		room: Room;
		view: ScheduleView;
		/** Every collection in the Library, with its size. */
		/** Every Triptyque Collection, with how many items a schedule can play from it. */
		collections: { id: string; name: string; count: number }[];
		devices: Device[];
		onsaved: (view: ScheduleView) => void;
	} = $props();

	// The form starts from the saved schedule and is reset to it after each save.
	// svelte-ignore state_referenced_locally
	let draft = $state<ScheduleUpdate>(draftOf(view.schedule));
	let saving = $state(false);
	let error = $state<string | null>(null);
	let now = $state(Date.now());

	const changed = $derived(isChanged(draft, view.schedule));
	const sizes = $derived(new Map(collections.map((c) => [c.id, c.count])));
	const names = $derived(new Map(collections.map((c) => [c.id, c.name])));
	const nameOf = (id: string) => names.get(id) ?? 'A collection that has been deleted';
	const choices = $derived(
		collections
			.filter((c) => !draft.collections.includes(c.id))
			.sort((a, b) => a.name.localeCompare(b.name))
	);
	/** What each canvas shows, in the order the canvases hang (as on the home page). */
	const shown = $derived.by(() => {
		const byDevice = new Map(view.displays.map((d) => [d.deviceId, d]));
		const ordered = roomTabs([room], devices).find((t) => t.id === room.id)?.devices ?? [];
		return ordered.flatMap((device) => {
			const display = byDevice.get(device.id);
			return display ? [{ device, display }] : [];
		});
	});

	$effect(() => {
		const timer = setInterval(() => (now = Date.now()), 1000);
		return () => clearInterval(timer);
	});

	/** Choosing a collection in the picker adds it straight away, and the picker goes back to its prompt. */
	function add(e: Event & { currentTarget: HTMLSelectElement }) {
		const name = e.currentTarget.value;
		if (name && !draft.collections.includes(name)) {
			draft.collections.push(name); // name: the collection's id
			draft.plays = { ...draft.plays, [name]: { order: draft.order, mode: draft.mode } };
		}
		e.currentTarget.value = '';
	}

	let advancing = $state(false);

	/**
	 * Changes the pictures now, saving any unsaved changes first; Meural takes a few seconds per canvas. Given a
	 * collection, jumps to it: it starts from its beginning on every canvas.
	 */
	async function advance(collection?: string) {
		advancing = true;
		error = null;
		try {
			if (changed) {
				const saved = await api<ScheduleView>(`schedules/${room.id}`, {
					method: 'PUT',
					body: draft
				});
				draft = draftOf(saved.schedule);
				onsaved(saved);
			}
			const jump = collection ? `?collection=${encodeURIComponent(collection)}` : '';
			onsaved(await api<ScheduleView>(`schedules/${room.id}/advance${jump}`, { method: 'POST' }));
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			advancing = false;
		}
	}

	async function save(next: ScheduleUpdate) {
		if (next.enabled && !view.schedule.enabled) {
			const ok = confirm(
				`Start this schedule on ${room.name}'s canvases?\n\n` +
					"While it runs, Triptyque turns off each canvas's own playlist rotation and Meural's scheduler, " +
					'and keeps the items it sends up for longer. Switching the schedule off puts those settings back.'
			);
			if (!ok) return;
		}
		saving = true;
		error = null;
		try {
			const saved = await api<ScheduleView>(`schedules/${room.id}`, { method: 'PUT', body: next });
			draft = draftOf(saved.schedule);
			onsaved(saved);
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			saving = false;
		}
	}
</script>

<section class="rounded border border-gray-200 p-5">
	<div class="flex flex-wrap items-center justify-between gap-3">
		<h2 class="text-lg font-semibold">{room.name}</h2>
		<div class="flex items-center gap-3">
			<span
				class={view.schedule.enabled
					? 'rounded-full bg-green-100 px-2.5 py-0.5 text-sm text-green-800'
					: 'rounded-full bg-gray-100 px-2.5 py-0.5 text-sm text-gray-600'}
			>
				{view.schedule.enabled ? 'Running' : 'Off'}
			</span>
			{#if view.schedule.enabled}
				<button
					type="button"
					class="rounded border border-gray-300 px-3 py-1 text-sm hover:bg-gray-50 disabled:opacity-50"
					disabled={advancing || saving}
					title={changed
						? 'Save your changes, then change the pictures now'
						: 'Change the pictures now, as if the timer had run out'}
					onclick={() => advance()}
				>
					{advancing ? 'Advancing…' : changed ? 'Save and advance' : 'Advance'}
				</button>
			{/if}
			<button
				type="button"
				class="rounded border border-gray-300 px-3 py-1 text-sm hover:bg-gray-50 disabled:opacity-50"
				disabled={saving || (!view.schedule.enabled && draft.collections.length === 0)}
				onclick={() => save({ ...draft, enabled: !view.schedule.enabled })}
			>
				{view.schedule.enabled ? 'Switch off' : 'Switch on'}
			</button>
		</div>
	</div>
	{#if !view.schedule.enabled && draft.collections.length === 0}
		<p class="mt-1 text-sm text-gray-500">Add a collection below to switch this schedule on.</p>
	{/if}
	{#if room.deviceIds.length === 0}
		<p class="mt-1 text-sm text-gray-500">This room has no canvases yet.</p>
	{/if}

	{#if view.schedule.enabled}
		<div class="mt-3 text-sm text-gray-700">
			{#if view.collection}
				Playing <span class="font-medium">{nameOf(view.collection)}</span>: {view.shown} of {view.collectionSize}
				shown.
			{/if}
			{#if view.nextChangeAt}
				Next change {until(view.nextChangeAt, now)}.
			{/if}
		</div>
		{#if shown.length > 0}
			<ul class="mt-3 grid grid-cols-2 items-end gap-4 sm:grid-cols-3 md:grid-cols-4">
				{#each shown as { device, display } (device.id)}
					<li class="min-w-0">
						<MeuralFrame
							orientation={display.orientation ?? device.orientation}
							wood={device.frameColor}
							fillMode={device.fillMode}
							background={device.backgroundColor}
							image={`/api/library/thumbs/${display.itemId}`}
							alt={display.title ?? ''}
						/>
						<p class="mt-2 truncate text-xs text-gray-500">{device.name}</p>
						<p class="truncate text-sm" title={display.title ?? ''}>
							{display.title ?? 'Untitled'}
						</p>
					</li>
				{/each}
			</ul>
		{/if}
	{/if}
	{#if view.error}
		<p class="mt-3 text-sm text-red-700" role="alert">Last problem: {view.error}</p>
	{/if}

	<h3 class="mt-5 text-sm font-medium text-gray-700">Collections, played in this order</h3>
	{#if draft.collections.length === 0}
		<p class="mt-2 text-sm text-gray-500">None yet: add one below.</p>
	{:else}
		<ol class="mt-2 divide-y divide-gray-100 rounded border border-gray-200">
			{#each draft.collections as id, i (id)}
				{@const name = nameOf(id)}
				{@const playing = view.schedule.enabled && view.collection === id}
				<li
					class={[
						'flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 text-sm',
						playing && 'bg-green-50'
					]}
					aria-current={playing ? 'true' : undefined}
				>
					<span class="w-5 text-gray-400">{i + 1}</span>
					<span class="min-w-0 flex-1 truncate">
						{#if playing}
							<span class="mr-1 rounded-full bg-green-100 px-2 py-0.5 text-xs text-green-800">
								Now playing
							</span>
						{/if}
						{name}
						<span class="text-gray-500">
							{sizes.has(id) ? `${sizes.get(id)} items to play` : ''}
						</span>
					</span>
					{#if view.schedule.enabled && !playing}
						<button
							type="button"
							class="rounded border border-gray-300 px-2 py-0.5 text-xs hover:bg-gray-50 disabled:opacity-50"
							title="Start this collection now, on every canvas"
							disabled={advancing || saving}
							onclick={() => advance(id)}
						>
							Play now
						</button>
					{/if}
					{#if draft.plays?.[id]}
						<label class="sr-only" for={`order-${room.id}-${id}`}>Pick items from {name}</label>
						<select
							id={`order-${room.id}-${id}`}
							class="rounded border border-gray-300 px-1.5 py-0.5 text-xs"
							bind:value={draft.plays[id].order}
						>
							{#each ORDERS as order (order.value)}
								<option value={order.value}>{order.label}</option>
							{/each}
						</select>
						<label class="sr-only" for={`mode-${room.id}-${id}`}>Then, for {name}</label>
						<select
							id={`mode-${room.id}-${id}`}
							class="rounded border border-gray-300 px-1.5 py-0.5 text-xs"
							bind:value={draft.plays[id].mode}
						>
							{#each MODES as mode (mode.value)}
								<option value={mode.value}>{mode.label}</option>
							{/each}
						</select>
					{/if}
					<button
						type="button"
						class="px-1 text-gray-600 disabled:opacity-30"
						aria-label={`Move ${name} up`}
						disabled={i === 0}
						onclick={() => (draft.collections = move(draft.collections, i, i - 1))}
					>
						↑
					</button>
					<button
						type="button"
						class="px-1 text-gray-600 disabled:opacity-30"
						aria-label={`Move ${name} down`}
						disabled={i === draft.collections.length - 1}
						onclick={() => (draft.collections = move(draft.collections, i, i + 1))}
					>
						↓
					</button>
					<button
						type="button"
						class="px-1 text-red-700"
						aria-label={`Remove ${name}`}
						onclick={() => {
							draft.collections.splice(i, 1);
							if (draft.plays) delete draft.plays[id];
						}}
					>
						✕
					</button>
				</li>
			{/each}
		</ol>
	{/if}
	<div class="mt-2 flex gap-2">
		<label class="sr-only" for={`add-${room.id}`}>Add a collection</label>
		<select
			id={`add-${room.id}`}
			class="min-w-0 flex-1 rounded border border-gray-300 px-2 py-1.5 text-sm"
			onchange={add}
		>
			<option value="">Add a collection to play…</option>
			{#each choices as c (c.id)}
				<option value={c.id}>{c.name} ({c.count})</option>
			{/each}
		</select>
	</div>

	{#if draft.collections.length > 0}
		<p class="mt-1 text-xs text-gray-500">
			Beside each collection: how its items are picked, then which canvases change each time.
		</p>
	{/if}

	<div class="mt-5 grid gap-4 text-sm sm:grid-cols-3">
		<label class="block">
			<span class="font-medium text-gray-700">Every</span>
			<span class="mt-1 flex items-center gap-2">
				<input
					type="number"
					min="1"
					max="1440"
					class="w-20 rounded border border-gray-300 px-2 py-1"
					bind:value={draft.intervalMinutes}
				/>
				minutes
			</span>
		</label>
	</div>

	<div class="mt-5 flex items-center gap-3">
		<button
			type="button"
			class="rounded bg-gray-900 px-4 py-1.5 text-sm text-white disabled:opacity-40"
			disabled={!changed || saving}
			onclick={() => save(draft)}
		>
			Save
		</button>
		{#if changed}
			<button
				type="button"
				class="text-sm text-gray-600 underline"
				onclick={() => (draft = draftOf(view.schedule))}
			>
				Undo changes
			</button>
		{/if}
		{#if error}
			<p class="text-sm text-red-700" role="alert">{error}</p>
		{/if}
	</div>
</section>
