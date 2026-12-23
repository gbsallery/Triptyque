<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import { resolve } from '$app/paths';
	import { api, DevicePreview, orderByName, roomTabs, type Room } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	const tabs = $derived(data.devices ? roomTabs(data.rooms, data.devices) : []);
	const current = $derived(tabs.find((t) => t.id === data.selected) ?? tabs[0]);

	const room = $derived(data.rooms.find((r) => r.id === current?.id));

	let sleepError = $state<string | null>(null);
	async function setAsleep(room: Room, asleep: boolean) {
		sleepError = null;
		try {
			await api<Room>(`rooms/${room.id}/sleep`, { method: 'PUT', body: { asleep } });
			await invalidateAll();
		} catch (e) {
			sleepError = e instanceof Error ? e.message : String(e);
		}
	}

	/** Canvases take a moment to report their new image to Meural, so refresh a little later. */
	let refresh: ReturnType<typeof setTimeout> | undefined;
	function refreshSoon() {
		clearTimeout(refresh);
		refresh = setTimeout(() => void invalidateAll(), 4000);
	}
</script>

{#snippet grid(devices: NonNullable<typeof data.devices>)}
	<ul class="grid grid-cols-1 items-center gap-10 sm:grid-cols-2 md:grid-cols-3">
		{#each devices as device (device.id)}
			<li class="self-start">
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
		<a class="underline" href={resolve('/devices')}>Create rooms</a> to group your canvases.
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
	</nav>
	<!-- eslint-enable svelte/no-navigation-without-resolve -->
	{#if current.devices.length > 0}
		{#if room}
			<p class="mb-6 flex items-center gap-3 text-sm text-gray-600">
				{room.asleep ? 'These canvases are asleep.' : 'These canvases are awake.'}
				<button
					type="button"
					class="rounded border border-gray-300 px-3 py-1 hover:bg-gray-50"
					onclick={() => setAsleep(room, !room.asleep)}
				>
					{room.asleep ? 'Wake' : 'Sleep'}
				</button>
				{#if sleepError}<span class="text-red-700">{sleepError}</span>{/if}
			</p>
		{/if}
		{@render grid(current.devices)}
	{:else}
		<p class="text-gray-600">
			No canvases in {current.name} yet.
			<a class="underline" href={resolve('/devices')}>Assign some</a>, or arrange them, on the
			Devices page.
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
