<!--
	Rooms and the canvases in them, for the Devices page: create, rename and delete rooms, move canvases
	between rooms, and arrange each room's canvases to match the wall (by dragging, or with buttons).
-->
<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import { api, type Device } from './api';
	import { move, roomOf, roomTabs, type Room } from './rooms';
	import CanvasNetworks from './CanvasNetworks.svelte';
	import DevicePreview from './DevicePreview.svelte';

	let { rooms: saved, devices }: { rooms: Room[]; devices: Device[] } = $props();

	/** Rooms as last saved, updated straight away when canvases are rearranged here. */
	let rooms = $derived<Room[]>(saved);
	const sections = $derived(roomTabs(rooms, devices));

	let newName = $state('');
	/** Room being renamed, and the name being typed for it. */
	let editing = $state<{ id: string; name: string } | null>(null);
	/** Room whose canvases are being arranged. */
	let arranging = $state<string | null>(null);
	let dragging = $state<{ room: string; index: number } | null>(null);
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

	/** Moves a canvas within a room, shows it at once, then saves it (undoing it if that fails). */
	async function rearrange(roomId: string, shown: Device[], from: number, to: number) {
		if (from === to) return;
		const deviceIds = move(
			shown.map((d) => d.id),
			from,
			to
		);
		const before = rooms;
		rooms = rooms.map((r) => (r.id === roomId ? { ...r, deviceIds, ordered: true } : r));
		error = null;
		try {
			await api<Room>(`rooms/${encodeURIComponent(roomId)}/order`, {
				method: 'PUT',
				body: { deviceIds }
			});
		} catch (e) {
			rooms = before;
			error = `Couldn't save the new order: ${e instanceof Error ? e.message : String(e)}`;
		}
	}
</script>

<section class="mt-10">
	<div class="flex flex-wrap items-end justify-between gap-4">
		<h2 class="text-lg font-semibold">Rooms</h2>
		<form class="flex gap-2" onsubmit={create}>
			<label class="sr-only" for="new-room">New room name</label>
			<input
				id="new-room"
				class="w-64 rounded border border-gray-300 px-3 py-1.5"
				placeholder="New room, e.g. Dining room"
				maxlength="60"
				required
				bind:value={newName}
			/>
			<button
				type="submit"
				class="rounded bg-gray-900 px-4 py-1.5 text-white disabled:opacity-50"
				disabled={busy}
			>
				Add room
			</button>
		</form>
	</div>

	{#if error}
		<p class="mt-4 text-sm text-red-700" role="alert">{error}</p>
	{/if}

	{#each sections as section (section.id)}
		{@const room = rooms.find((r) => r.id === section.id)}
		{@const arrangeable = arranging === section.id && section.devices.length > 1}
		<div class="mt-6 rounded-lg border border-gray-200 p-5">
			<div class="flex flex-wrap items-center gap-3">
				{#if room && editing?.id === room.id}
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
					<h3 class="font-medium">{section.name}</h3>
					<span class="text-sm text-gray-500">
						{section.devices.length} canvas{section.devices.length === 1 ? '' : 'es'}
					</span>
					<span class="flex-1"></span>
					{#if room}
						{#if section.devices.length > 1}
							<button
								type="button"
								class="rounded border border-gray-300 px-3 py-1 text-sm text-gray-700 hover:bg-gray-50"
								aria-pressed={arranging === room.id}
								onclick={() => (arranging = arranging === room.id ? null : room.id)}
							>
								{arranging === room.id ? 'Done' : 'Arrange'}
							</button>
						{/if}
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
				{/if}
			</div>

			{#if arrangeable}
				<p class="mt-2 text-sm text-gray-600">
					Drag the canvases, or use the buttons, to match how they hang on the wall.
				</p>
			{/if}

			{#if section.devices.length === 0}
				<p class="mt-3 text-sm text-gray-500">No canvases yet; choose this room for one below.</p>
			{:else}
				<ul class="mt-4 grid grid-cols-1 gap-8 sm:grid-cols-2 md:grid-cols-3">
					{#each section.devices as device, i (device.id)}
						<li
							class={[
								'self-start rounded-lg transition',
								arrangeable && 'cursor-grab ring-2 ring-gray-200 ring-offset-8',
								arrangeable && dragging?.room === section.id && dragging.index === i && 'opacity-40'
							]}
							draggable={arrangeable}
							ondragstart={(e) => {
								dragging = { room: section.id, index: i };
								e.dataTransfer?.setData('text/plain', String(device.id));
							}}
							ondragend={() => (dragging = null)}
							ondragover={(e) => {
								if (arrangeable && dragging?.room === section.id) e.preventDefault();
							}}
							ondrop={(e) => {
								e.preventDefault();
								if (dragging?.room === section.id) {
									void rearrange(section.id, section.devices, dragging.index, i);
								}
								dragging = null;
							}}
							aria-label={arrangeable
								? `${device.name}, position ${i + 1} of ${section.devices.length}`
								: undefined}
						>
							{#if arrangeable}
								<div class="mb-3 flex justify-between text-sm">
									<button
										type="button"
										class="rounded border border-gray-300 px-2 py-0.5 hover:bg-gray-50 disabled:opacity-30"
										disabled={i === 0}
										onclick={() => rearrange(section.id, section.devices, i, i - 1)}
										aria-label={`Move ${device.name} left`}
									>
										← Left
									</button>
									<button
										type="button"
										class="rounded border border-gray-300 px-2 py-0.5 hover:bg-gray-50 disabled:opacity-30"
										disabled={i === section.devices.length - 1}
										onclick={() => rearrange(section.id, section.devices, i, i + 1)}
										aria-label={`Move ${device.name} right`}
									>
										Right →
									</button>
								</div>
							{/if}
							<DevicePreview {device} />
							<label class="mt-3 flex items-center gap-2 text-sm">
								<span class="text-gray-600">Room</span>
								<select
									class="min-w-0 flex-1 rounded border border-gray-300 px-2 py-1"
									value={roomOf(rooms, device.id)?.id ?? ''}
									disabled={busy}
									onchange={(e) => assign(device.id, e.currentTarget.value)}
								>
									<option value="">No room</option>
									{#each rooms as r (r.id)}
										<option value={r.id}>{r.name}</option>
									{/each}
								</select>
							</label>
							<CanvasNetworks {device} />
						</li>
					{/each}
				</ul>
			{/if}
		</div>
	{/each}

	{#if sections.length === 0}
		<p class="mt-4 text-gray-600">No canvases or rooms yet.</p>
	{/if}
</section>
