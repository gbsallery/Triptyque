import { describe, expect, it, vi } from 'vitest';
import { api, type Status } from './api';

describe('api', () => {
	it('prefixes paths with /api and parses JSON', async () => {
		const body: Status = { name: 'Triptyque', status: 'ok', meuralApi: 'x' };
		const fetcher = vi.fn<typeof fetch>(() => Promise.resolve(new Response(JSON.stringify(body))));

		const result = await api<Status>('/status', fetcher);

		expect(fetcher).toHaveBeenCalledWith('/api/status');
		expect(result).toEqual(body);
	});

	it('throws on an error response', async () => {
		const fetcher = vi.fn<typeof fetch>(() =>
			Promise.resolve(new Response('nope', { status: 500 }))
		);

		await expect(api('status', fetcher)).rejects.toThrow('500');
	});
});
