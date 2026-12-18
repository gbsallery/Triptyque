<script lang="ts">
	import { api, type CanvasNetwork, type Device } from './api';

	let { device }: { device: Device } = $props();

	let networks = $state<CanvasNetwork[] | null>(null);
	let loading = $state(false);
	let busy = $state<string | null>(null);
	let error = $state<string | null>(null);

	const saved = $derived(networks?.filter((n) => n.saved) ?? []);
	const inRange = $derived(networks?.filter((n) => !n.saved) ?? []);

	async function load() {
		loading = true;
		error = null;
		try {
			networks = await api<CanvasNetwork[]>(`devices/${device.id}/networks`);
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			loading = false;
		}
	}

	async function forget(network: CanvasNetwork) {
		if (!confirm(`Make ${device.name} forget the Wi-Fi network "${network.name}"?`)) return;
		busy = network.name;
		error = null;
		try {
			networks = await api<CanvasNetwork[]>(`devices/${device.id}/networks/forget`, {
				method: 'POST',
				body: { name: network.name }
			});
		} catch (e) {
			error = e instanceof Error ? e.message : String(e);
		} finally {
			busy = null;
		}
	}
</script>

<details
	class="mt-3 text-sm"
	ontoggle={(e) => {
		if (e.currentTarget.open && networks == null && !loading) void load();
	}}
>
	<summary class="cursor-pointer text-gray-600 hover:text-gray-900">Wi-Fi networks</summary>
	<div class="mt-2 space-y-3">
		{#if loading}
			<p class="text-gray-500">Asking the canvas…</p>
		{/if}
		{#if error}
			<p class="text-red-700" role="alert">{error}</p>
		{/if}
		{#if networks}
			<div>
				<h3 class="text-xs font-medium tracking-wide text-gray-500 uppercase">Saved</h3>
				{#if saved.length === 0}
					<p class="text-gray-500">None.</p>
				{:else}
					<ul class="mt-1 space-y-1">
						{#each saved as network (network.name)}
							<li class="flex items-center justify-between gap-2">
								<span class="min-w-0 truncate" title={network.name}>{network.name}</span>
								{#if network.connected}
									<span
										class="shrink-0 rounded-full bg-green-100 px-2 py-0.5 text-xs text-green-800"
										title="Forgetting the network in use would take the canvas offline"
									>
										In use
									</span>
								{:else if network.canForget}
									<button
										type="button"
										class="shrink-0 rounded border border-gray-300 px-2 py-0.5 text-xs hover:bg-gray-50 disabled:opacity-50"
										disabled={busy != null}
										onclick={() => forget(network)}
									>
										{busy === network.name ? 'Forgetting…' : 'Forget'}
									</button>
								{/if}
							</li>
						{/each}
					</ul>
				{/if}
			</div>
			{#if inRange.length > 0}
				<div>
					<h3 class="text-xs font-medium tracking-wide text-gray-500 uppercase">In range</h3>
					<p class="mt-1 text-gray-600">{inRange.map((n) => n.name).join(', ')}</p>
				</div>
			{/if}
		{/if}
	</div>
</details>
