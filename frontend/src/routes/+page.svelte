<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import { resolve } from '$app/paths';
	import { api, DevicePreview, move, orderByName, roomTabs, UNASSIGNED, type Room } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	/** Rooms as last saved, updated straight away when canvases are rearranged here. */
	let rooms = $derived<Room[]>(data.rooms);

	const tabs = $derived(data.devices ? roomTabs(rooms, data.devices) : []);
	const current = $derived(tabs.find((t) => t.id === data.selected) ?? tabs[0]);
	const canArrange = $derived(
		current != null && current.id !== UNASSIGNED && current.devices.length > 1
	);

	let arranging = $state(false);
	let dragging = $state<number | null>(null);
	let arrangeError = $state<string | null>(null);

	/** Moves the canvas at `from` to `to` in the current room, shows it at once, then saves it. */
	async function rearrange(from: number, to: number) {
		if (!current || from === to) return;
		const roomId = current.id;
		const deviceIds = move(
			current.devices.map((d) => d.id),
			from,
			to
		);
		const before = rooms;
		rooms = rooms.map((r) => (r.id === roomId ? { ...r, deviceIds, ordered: true } : r));
		arrangeError = null;
		try {
			await api<Room>(`rooms/${encodeURIComponent(roomId)}/order`, {
				method: 'PUT',
				body: { deviceIds }
			});
		} catch (e) {
			rooms = before;
			arrangeError = e instanceof Error ? e.message : String(e);
		}
	}

	function dropOn(index: number) {
		if (dragging != null) void rearrange(dragging, index);
		dragging = null;
	}

	/** Canvases take a moment to report their new image to Meural, so refresh a little later. */
	let refresh: ReturnType<typeof setTimeout> | undefined;
	function refreshSoon() {
		clearTimeout(refresh);
		refresh = setTimeout(() => void invalidateAll(), 4000);
	}
</script>

{#snippet grid(devices: NonNullable<typeof data.devices>, arrangeable = false)}
	<ul class="grid grid-cols-1 items-center gap-10 sm:grid-cols-2 md:grid-cols-3">
		{#each devices as device, i (device.id)}
			<li
				class={[
					'self-start rounded-lg transition',
					arrangeable && 'cursor-grab ring-2 ring-gray-200 ring-offset-8',
					arrangeable && dragging === i && 'opacity-40'
				]}
				draggable={arrangeable}
				ondragstart={(e) => {
					dragging = i;
					e.dataTransfer?.setData('text/plain', String(device.id));
				}}
				ondragend={() => (dragging = null)}
				ondragover={(e) => {
					if (arrangeable && dragging != null) e.preventDefault();
				}}
				ondrop={(e) => {
					e.preventDefault();
					dropOn(i);
				}}
				aria-label={arrangeable
					? `${device.name}, position ${i + 1} of ${devices.length}`
					: undefined}
			>
				{#if arrangeable}
					<div class="mb-3 flex justify-between text-sm">
						<button
							type="button"
							class="rounded border border-gray-300 px-2 py-0.5 hover:bg-gray-50 disabled:opacity-30"
							disabled={i === 0}
							onclick={() => rearrange(i, i - 1)}
							aria-label={`Move ${device.name} left`}
						>
							← Move left
						</button>
						<button
							type="button"
							class="rounded border border-gray-300 px-2 py-0.5 hover:bg-gray-50 disabled:opacity-30"
							disabled={i === devices.length - 1}
							onclick={() => rearrange(i, i + 1)}
							aria-label={`Move ${device.name} right`}
						>
							Move right →
						</button>
					</div>
				{/if}
				<DevicePreview
					{device}
					controls
					nowShowing={data.nowShowing[device.id]}
					onswiped={refreshSoon}
				/>
			</li>
		{/each}
	</ul>
{/snippet}

{#if data.devices && data.devices.length === 0}
	<p class="text-gray-600">
		Your Meural account has no canvases. <a class="underline" href={resolve('/devices')}>
			Check devices
		</a>.
	</p>
{:else if data.devices && data.rooms.length === 0}
	<p class="mb-6 text-gray-600">
		<a class="underline" href={resolve('/rooms')}>Create rooms</a> to group your canvases.
	</p>
	{@render grid(orderByName(data.devices))}
{:else if data.devices && current}
	<!-- The path is resolved; only the ?room= query is appended, which resolve() can't express. -->
	<!-- eslint-disable svelte/no-navigation-without-resolve -->
	<nav class="mb-6 flex flex-wrap items-center gap-2" aria-label="Rooms">
		{#each tabs as tab (tab.id)}
			<a
				href={`${resolve('/')}?room=${encodeURIComponent(tab.id)}`}
				data-sveltekit-noscroll
				class={[
					'rounded-full px-4 py-1.5 text-sm',
					tab.id === current.id
						? 'bg-gray-900 text-white'
						: 'bg-gray-100 text-gray-700 hover:bg-gray-200'
				]}
				aria-current={tab.id === current.id ? 'page' : undefined}
			>
				{tab.name} <span class="opacity-60">{tab.devices.length}</span>
			</a>
		{/each}
		{#if canArrange}
			<button
				type="button"
				class="ml-auto rounded border border-gray-300 px-3 py-1 text-sm text-gray-700 hover:bg-gray-50"
				aria-pressed={arranging}
				onclick={() => (arranging = !arranging)}
			>
				{arranging ? 'Done' : 'Arrange'}
			</button>
		{/if}
	</nav>
	<!-- eslint-enable svelte/no-navigation-without-resolve -->
	{#if arranging && canArrange}
		<p class="-mt-3 mb-6 text-sm text-gray-600">
			Drag the canvases, or use the buttons, to match how they hang on the wall.
		</p>
	{/if}
	{#if arrangeError}
		<p class="mb-4 text-red-700" role="alert">Couldn't save the new order: {arrangeError}</p>
	{/if}
	{#if current.devices.length > 0}
		{@render grid(current.devices, arranging && canArrange)}
	{:else}
		<p class="text-gray-600">
			No canvases in {current.name} yet.
			<a class="underline" href={resolve('/rooms')}>Assign some</a>.
		</p>
	{/if}
{:else if data.problem === 'not-connected'}
	<p class="text-gray-600">
		No Meural account connected yet. <a class="underline" href={resolve('/devices')}>
			Connect your devices
		</a>.
	</p>
{:else}
	<p class="text-red-700">Couldn't load devices: {data.problem}</p>
	<p class="mt-2 text-gray-600">
		If the server isn't running, start it with <code>./gradlew :server:run</code>. If your Meural
		sign-in has expired, <a class="underline" href={resolve('/devices')}>sign in again</a>.
	</p>
{/if}
