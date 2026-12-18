<script lang="ts">
	import { resolve } from '$app/paths';
	import { ScheduleEditor, api, type ScheduleView } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Seeded from the page load, then refreshed so running schedules show what's up now.
	// svelte-ignore state_referenced_locally
	let schedules = $state<ScheduleView[]>(data.schedules);

	const collections = $derived(
		data.curation.map((c) => ({
			id: c.collection.id,
			name: c.collection.name,
			count: c.playableCount
		}))
	);
	const byRoom = $derived(new Map(schedules.map((s) => [s.schedule.roomId, s])));

	$effect(() => {
		const timer = setInterval(() => {
			api<ScheduleView[]>('schedules').then(
				(latest) => (schedules = latest),
				() => {}
			);
		}, 10_000);
		return () => clearInterval(timer);
	});

	function saved(view: ScheduleView) {
		schedules = schedules.map((s) => (s.schedule.roomId === view.schedule.roomId ? view : s));
	}
</script>

<h1 class="text-2xl font-semibold">Schedule</h1>
<p class="mt-1 max-w-prose text-sm text-gray-600">
	Each room plays its collections in order, giving every canvas in the room something new on a
	timer. The collections are the ones you make on the <a
		class="underline"
		href={resolve('/curation')}
	>
		Curation
	</a> page. Anything up for half a minute or more is counted in the Library.
</p>

{#if data.rooms.length === 0}
	<p class="mt-6">
		Schedules belong to rooms, and there are none yet.
		<a class="underline" href={resolve('/devices')}>Make a room on the Devices page</a>.
	</p>
{:else}
	<div class="mt-6 space-y-6">
		{#each data.rooms as room (room.id)}
			{@const view = byRoom.get(room.id)}
			{#if view}
				<ScheduleEditor {room} {view} {collections} devices={data.devices} onsaved={saved} />
			{/if}
		{/each}
	</div>
{/if}
