<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import { resolve } from '$app/paths';
	import { api, roomOf, type Room } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	let newName = $state('');
	/** Room being renamed, and the name being typed for it. */
	let editing = $state<{ id: string; name: string } | null>(null);
	let busy = $state(false);
	let error = $state<string | null>(null);

	async function run(action: () => Promise<unknown>) {
		busy = true;
		error = null;
		try {
			await action();
			await invalidateAll();
			return true;
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
			return false;
		} finally {
			busy = false;
		}
	}

	async function create(event: SubmitEvent) {
		event.preventDefault();
		if (await run(() => api<Room>('rooms', { method: 'POST', body: { name: newName } }))) {
			newName = '';
		}
	}

	async function rename(event: SubmitEvent) {
		event.preventDefault();
		const { id, name } = editing!;
		if (await run(() => api<Room>(`rooms/${id}`, { method: 'PATCH', body: { name } }))) {
			editing = null;
		}
	}

	function remove(room: Room) {
		const count = room.deviceIds.length;
		const note =
			count > 0 ? ` Its ${count} canvas${count === 1 ? '' : 'es'} will be unassigned.` : '';
		if (confirm(`Delete ${room.name}?${note}`)) {
			void run(() => api(`rooms/${room.id}`, { method: 'DELETE' }));
		}
	}

	function assign(deviceId: number, roomId: string) {
		void run(() =>
			api<Room[]>(`devices/${deviceId}/room`, {
				method: 'PUT',
				body: { roomId: roomId === '' ? null : roomId }
			})
		);
	}
</script>

<h1 class="text-2xl font-semibold">Rooms</h1>

{#if error}
	<p class="mt-4 text-sm text-red-700" role="alert">{error}</p>
{/if}

<section class="mt-6 max-w-lg">
	<form class="flex gap-2" onsubmit={create}>
		<label class="sr-only" for="new-room">New room name</label>
		<input
			id="new-room"
			class="flex-1 rounded border border-gray-300 px-3 py-2"
			placeholder="New room, e.g. Dining room"
			maxlength="60"
			required
			bind:value={newName}
		/>
		<button
			type="submit"
			class="rounded bg-gray-900 px-4 py-2 text-white disabled:opacity-50"
			disabled={busy}
		>
			Add room
		</button>
	</form>

	{#if data.rooms.length > 0}
		<ul class="mt-4 divide-y divide-gray-200 rounded border border-gray-200 bg-white">
			{#each data.rooms as room (room.id)}
				<li class="flex items-center gap-3 px-4 py-3">
					{#if editing?.id === room.id}
						<form class="flex flex-1 gap-2" onsubmit={rename}>
							<label class="sr-only" for={`rename-${room.id}`}>Room name</label>
							<input
								id={`rename-${room.id}`}
								class="flex-1 rounded border border-gray-300 px-2 py-1"
								maxlength="60"
								required
								bind:value={editing.name}
							/>
							<button type="submit" class="text-sm underline" disabled={busy}>Save</button>
							<button type="button" class="text-sm text-gray-600" onclick={() => (editing = null)}>
								Cancel
							</button>
						</form>
					{:else}
						<span class="flex-1 font-medium">{room.name}</span>
						<span class="text-sm text-gray-500">
							{room.deviceIds.length} canvas{room.deviceIds.length === 1 ? '' : 'es'}
						</span>
						<button
							type="button"
							class="text-sm underline"
							onclick={() => (editing = { id: room.id, name: room.name })}
						>
							Rename
						</button>
						<button
							type="button"
							class="text-sm text-red-700 underline"
							onclick={() => remove(room)}
							disabled={busy}
						>
							Delete
						</button>
					{/if}
				</li>
			{/each}
		</ul>
	{:else}
		<p class="mt-4 text-gray-600">No rooms yet.</p>
	{/if}
</section>

<section class="mt-10 max-w-lg">
	<h2 class="text-lg font-semibold">Canvases</h2>
	{#if data.problem === 'not-connected'}
		<p class="mt-2 text-gray-600">
			<a class="underline" href={resolve('/devices')}>Connect your Meural account</a> to assign canvases
			to rooms.
		</p>
	{:else if data.problem}
		<p class="mt-2 text-red-700">Couldn't load canvases: {data.problem}</p>
	{:else}
		<ul class="mt-4 divide-y divide-gray-200 rounded border border-gray-200 bg-white">
			{#each data.devices as device (device.id)}
				<li class="flex items-center gap-4 px-4 py-3">
					{#if device.currentImage}
						<img src={device.currentImage} alt="" class="h-12 w-9 rounded object-cover" />
					{/if}
					<label class="flex-1 font-medium" for={`room-${device.id}`}>{device.name}</label>
					<select
						id={`room-${device.id}`}
						class="rounded border border-gray-300 px-2 py-1"
						value={roomOf(data.rooms, device.id)?.id ?? ''}
						disabled={busy || data.rooms.length === 0}
						onchange={(e) => assign(device.id, e.currentTarget.value)}
					>
						<option value="">No room</option>
						{#each data.rooms as room (room.id)}
							<option value={room.id}>{room.name}</option>
						{/each}
					</select>
				</li>
			{/each}
		</ul>
	{/if}
</section>
