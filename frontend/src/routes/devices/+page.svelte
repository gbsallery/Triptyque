<script lang="ts">
	import { invalidateAll } from '$app/navigation';
	import { api, DevicePreview, type Device } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	let username = $state('');
	let password = $state('');
	let busy = $state(false);
	let error = $state<string | null>(null);

	const showForm = $derived(!data.account.connected || data.problem !== null);

	async function connect(event: SubmitEvent) {
		event.preventDefault();
		busy = true;
		error = null;
		try {
			await api<Device[]>('meural/account', { method: 'POST', body: { username, password } });
			password = '';
			await invalidateAll();
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			busy = false;
		}
	}

	async function disconnect() {
		busy = true;
		error = null;
		try {
			await api('meural/account', { method: 'DELETE' });
			await invalidateAll();
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			busy = false;
		}
	}
</script>

<h1 class="text-2xl font-semibold">Devices</h1>

{#if data.account.connected}
	<div class="mt-4 flex items-center gap-4">
		<p class="text-gray-700">Connected to Meural as <strong>{data.account.username}</strong>.</p>
		<button
			type="button"
			class="rounded border border-gray-300 px-3 py-1 text-sm hover:bg-gray-50 disabled:opacity-50"
			onclick={disconnect}
			disabled={busy}
		>
			Disconnect
		</button>
	</div>
{/if}

{#if data.problem}
	<p class="mt-4 text-red-700">{data.problem}</p>
{/if}

{#if showForm}
	<form class="mt-6 max-w-sm space-y-4" onsubmit={connect}>
		<p class="text-gray-600">
			Sign in with your Meural account to find your canvases. Triptyque keeps the resulting access
			token on this computer; your password is not stored.
		</p>
		<label class="block">
			<span class="text-sm font-medium">Email</span>
			<input
				class="mt-1 block w-full rounded border border-gray-300 px-3 py-2"
				type="email"
				autocomplete="username"
				required
				bind:value={username}
			/>
		</label>
		<label class="block">
			<span class="text-sm font-medium">Password</span>
			<input
				class="mt-1 block w-full rounded border border-gray-300 px-3 py-2"
				type="password"
				autocomplete="current-password"
				required
				bind:value={password}
			/>
		</label>
		{#if error}
			<p class="text-sm text-red-700" role="alert">{error}</p>
		{/if}
		<button
			type="submit"
			class="rounded bg-gray-900 px-4 py-2 text-white disabled:opacity-50"
			disabled={busy}
		>
			{busy ? 'Connecting…' : 'Find my devices'}
		</button>
	</form>
{:else if error}
	<p class="mt-4 text-sm text-red-700" role="alert">{error}</p>
{/if}

{#if data.account.connected && !data.problem}
	<h2 class="mt-8 text-lg font-semibold">
		{data.devices.length}
		{data.devices.length === 1 ? 'canvas' : 'canvases'} found
	</h2>
	<ul class="mt-4 grid grid-cols-2 gap-6 sm:grid-cols-4">
		{#each data.devices as device (device.id)}
			<li><DevicePreview {device} /></li>
		{/each}
	</ul>
{/if}
