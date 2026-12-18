<script lang="ts">
	import { api, type MetadataOverview } from './api';

	let overview = $state<MetadataOverview | null>(null);
	let error = $state<string | null>(null);

	$effect(() => {
		api<MetadataOverview>('library/metadata').then(
			(o) => (overview = o),
			(e: unknown) => (error = e instanceof Error ? e.message : String(e))
		);
	});

	function share(n: number, total: number) {
		if (total === 0) return '';
		const p = (100 * n) / total;
		return p > 0 && p < 1 ? '<1%' : `${Math.round(p)}%`;
	}
</script>

<section class="mt-6 rounded-lg border border-gray-200 p-5" aria-labelledby="metadata-overview">
	<h2 id="metadata-overview" class="font-semibold">Metadata overview</h2>
	{#if error}
		<p class="mt-2 text-red-700" role="alert">Couldn't load the overview: {error}</p>
	{:else if !overview}
		<p class="mt-2 text-gray-500">Loading…</p>
	{:else}
		<p class="mt-1 text-sm text-gray-600">
			What Meural records across all {overview.items} items, and how many items have each field.
		</p>
		<div class="mt-4 overflow-x-auto">
			<table class="w-full min-w-[40rem] table-fixed text-left text-sm">
				<thead class="text-gray-500">
					<tr class="border-b border-gray-200">
						<th class="w-44 py-2 pr-4 font-medium">Field</th>
						<th class="w-28 py-2 pr-4 text-right font-medium">Items</th>
						<th class="w-24 py-2 pr-4 text-right font-medium">Different values</th>
						<th class="py-2 font-medium">Commonest values</th>
					</tr>
				</thead>
				<tbody>
					{#each overview.fields as field (field.key)}
						<tr class="border-b border-gray-100 align-top">
							<td class="py-2 pr-4 whitespace-nowrap" title={field.key}>{field.label}</td>
							<td class="py-2 pr-4 text-right whitespace-nowrap tabular-nums">
								{field.items}
								<span class="text-gray-400">{share(field.items, overview.items)}</span>
							</td>
							<td class="py-2 pr-4 text-right tabular-nums">{field.distinct}</td>
							<td class="py-2 text-gray-600">
								<span class="line-clamp-2 break-words">{field.common.join(' · ')}</span>
							</td>
						</tr>
					{/each}
				</tbody>
			</table>
		</div>
	{/if}
</section>
