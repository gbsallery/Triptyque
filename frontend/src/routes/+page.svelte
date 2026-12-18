<script lang="ts">
	import { resolve } from '$app/paths';
	import { DevicePreview } from '#lib';
	import type { PageProps } from './$types';

	let { data }: PageProps = $props();
</script>

{#if data.devices && data.devices.length > 0}
	<ul class="grid grid-cols-2 gap-6 sm:grid-cols-4">
		{#each data.devices as device (device.id)}
			<li><DevicePreview {device} /></li>
		{/each}
	</ul>
{:else if data.devices}
	<p class="text-gray-600">
		Your Meural account has no canvases. <a class="underline" href={resolve('/devices')}>
			Check devices
		</a>.
	</p>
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
