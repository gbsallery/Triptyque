<script lang="ts">
	import { resolve } from '$app/paths';
	import { api, type PhotoprismStatus } from './api';

	let status = $state<PhotoprismStatus | null>(null);
	let url = $state('http://bender:2342');
	let appPassword = $state('');
	let busy = $state(false);
	let error = $state<string | null>(null);

	$effect(() => {
		api<PhotoprismStatus>('photoprism').then(
			(s) => (status = s),
			(e: unknown) => (error = e instanceof Error ? e.message : String(e))
		);
	});

	async function connect(e: SubmitEvent) {
		e.preventDefault();
		busy = true;
		error = null;
		try {
			status = await api<PhotoprismStatus>('photoprism', {
				method: 'PUT',
				body: { url, appPassword }
			});
			appPassword = '';
		} catch (err) {
			error = err instanceof Error ? err.message : String(err);
		} finally {
			busy = false;
		}
	}

	async function disconnect() {
		if (!confirm('Disconnect Photoprism? Triptyque will forget its app password.')) return;
		status = await api<PhotoprismStatus>('photoprism', { method: 'DELETE' });
	}
</script>

<section class="mt-10 border-t border-gray-200 pt-6">
	<h2 class="text-lg font-semibold">Photoprism</h2>
	{#if status?.connected}
		<p class="mt-2 text-gray-700">
			Connected to <span class="font-medium">{status.url}</span>. Its albums, moments, places,
			months and folders are on the
			<a class="underline" href={resolve('/library/photoprism')}>Library</a>'s Photoprism tab.
		</p>
		<button
			type="button"
			class="mt-3 rounded border border-gray-300 px-3 py-1 text-sm hover:bg-gray-50"
			onclick={disconnect}
		>
			Disconnect
		</button>
	{:else if status}
		<p class="mt-2 max-w-prose text-sm text-gray-600">
			To browse a Photoprism server, create an app password in Photoprism (Settings → Account → Apps
			and Devices) and enter it here. Triptyque keeps it on this computer, readable only by you, and
			never shows it again.
		</p>
		<form class="mt-4 grid max-w-md gap-3" onsubmit={connect}>
			<label class="block text-sm">
				<span class="text-gray-700">Server address</span>
				<input
					class="mt-1 w-full rounded border border-gray-300 px-3 py-2"
					required
					bind:value={url}
				/>
			</label>
			<label class="block text-sm">
				<span class="text-gray-700">App password</span>
				<input
					class="mt-1 w-full rounded border border-gray-300 px-3 py-2"
					type="password"
					autocomplete="off"
					required
					bind:value={appPassword}
				/>
			</label>
			<div>
				<button
					class="rounded bg-gray-900 px-4 py-2 text-sm text-white disabled:opacity-50"
					disabled={busy}
				>
					{busy ? 'Checking…' : 'Connect'}
				</button>
			</div>
		</form>
	{/if}
	{#if error}
		<p class="mt-3 text-sm text-red-700" role="alert">{error}</p>
	{/if}
</section>
