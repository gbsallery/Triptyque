<script lang="ts">
	import { api, ago, describeFailure, percent, type CanvasHealth, type Diagnostics } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();

	// Seeded from the page load, then refreshed every 30 seconds.
	// svelte-ignore state_referenced_locally
	let diagnostics = $state<Diagnostics | null>(data.diagnostics);
	let now = $state(Date.now() / 1000);

	$effect(() => {
		const timer = setInterval(() => {
			now = Date.now() / 1000;
			api<Diagnostics>('diagnostics').then(
				(latest) => (diagnostics = latest),
				() => {}
			);
		}, 30_000);
		return () => clearInterval(timer);
	});

	const BADGES: Record<CanvasHealth['verdict']['cause'], { label: string; tone: string }> = {
		ok: { label: 'Healthy', tone: 'bg-green-100 text-green-800' },
		wifi: { label: 'Wi-Fi', tone: 'bg-amber-100 text-amber-800' },
		device: { label: 'Canvas', tone: 'bg-red-100 text-red-800' },
		network: { label: 'Network', tone: 'bg-red-100 text-red-800' },
		cloud: { label: 'Meural service', tone: 'bg-sky-100 text-sky-800' },
		unknown: { label: 'Checking', tone: 'bg-gray-100 text-gray-700' }
	};

	const SLOTS = 60;

	/** The last hour of checks, oldest first. */
	function timeline(canvas: CanvasHealth) {
		return canvas.recent.slice(0, SLOTS).reverse();
	}
</script>

<h1 class="text-2xl font-semibold">Health</h1>
<p class="mt-1 text-sm text-gray-600">
	Each canvas is checked over the local network every
	{diagnostics?.intervalSeconds ?? 60} seconds, and compared with what Meural's online service last heard
	from it, to tell a weak Wi-Fi signal from a canvas that has dropped off the network.
	{#if diagnostics}Monitoring since {new Date(
			diagnostics.monitoringSince * 1000
		).toLocaleTimeString()}.{/if}
</p>

{#if !diagnostics}
	<p class="mt-6 text-red-700" role="alert">Couldn't load diagnostics: {data.error}.</p>
{:else if diagnostics.canvases.length === 0}
	<p class="mt-6 text-gray-600">No canvases yet; the first check runs within a minute.</p>
{:else}
	<ul class="mt-6 grid gap-5 md:grid-cols-2">
		{#each diagnostics.canvases as canvas (canvas.id)}
			{@const badge = BADGES[canvas.verdict.cause]}
			{@const hour = percent(canvas.lastHour.successes, canvas.lastHour.probes)}
			{@const day = percent(canvas.lastDay.successes, canvas.lastDay.probes)}
			<li class="rounded-lg border border-gray-200 p-5">
				<div class="flex items-start justify-between gap-3">
					<div>
						<h2 class="font-semibold">{canvas.name}</h2>
						<p class="text-xs text-gray-500">
							{canvas.localIp ?? 'no local address'}{canvas.firmware
								? ` · firmware ${canvas.firmware}`
								: ''}
						</p>
					</div>
					<span class={`shrink-0 rounded-full px-2.5 py-0.5 text-xs font-medium ${badge.tone}`}>
						{badge.label}
					</span>
				</div>

				<p class="mt-3 text-sm">{canvas.verdict.summary}</p>

				<div class="mt-4 flex h-5 gap-px" aria-label="Checks over the last hour, oldest first">
					{#each timeline(canvas) as probe (probe.at)}
						<span
							class={`flex-1 rounded-sm ${probe.ok ? 'bg-green-500' : 'bg-red-500'}`}
							title={`${new Date(probe.at * 1000).toLocaleTimeString()}: ${
								probe.ok ? `answered in ${probe.latencyMs} ms` : describeFailure(probe.failure)
							}`}
						></span>
					{/each}
					{#each { length: Math.max(0, SLOTS - canvas.recent.length) }, i (i)}
						<span class="flex-1 rounded-sm bg-gray-100"></span>
					{/each}
				</div>
				<p class="mt-1 flex justify-between text-xs text-gray-400">
					<span>1 h ago</span><span>now</span>
				</p>

				<dl class="mt-3 grid grid-cols-[auto_1fr] gap-x-6 gap-y-1 text-sm">
					<dt class="text-gray-500">Answered</dt>
					<dd>
						{hour == null ? '—' : `${hour}% last hour`}{day != null &&
						canvas.lastDay.probes > canvas.lastHour.probes
							? ` · ${day}% today`
							: ''}
					</dd>
					<dt class="text-gray-500">Response time</dt>
					<dd>
						{canvas.lastHour.medianMs == null
							? '—'
							: `${canvas.lastHour.medianMs} ms typical, ${canvas.lastHour.p95Ms} ms slowest`}
					</dd>
					<dt class="text-gray-500">Wi-Fi</dt>
					<dd>
						{#if canvas.wifi}
							{canvas.wifi.signalDbm} dBm ({canvas.wifi.quality}){canvas.wifi.band
								? `, ${canvas.wifi.band}`
								: ''}{canvas.wifi.network ? ` on ${canvas.wifi.network}` : ''}
						{:else}
							not reported yet
						{/if}
					</dd>
					<dt class="text-gray-500">Last answered</dt>
					<dd>{ago(canvas.lastSuccessAt, now)}</dd>
					<dt class="text-gray-500">Meural last heard</dt>
					<dd>{ago(canvas.cloudLastSeenAt, now)}</dd>
				</dl>
			</li>
		{/each}
	</ul>
{/if}
