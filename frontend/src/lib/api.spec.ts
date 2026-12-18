import { describe, expect, it, vi } from 'vitest';
import { api, ApiError, type Status } from './api';

const respondWith = (response: Response) => vi.fn<typeof fetch>(() => Promise.resolve(response));

describe('api', () => {
	it('prefixes paths with /api and parses JSON', async () => {
		const body: Status = { name: 'Triptyque', status: 'ok' };
		const fetcher = respondWith(new Response(JSON.stringify(body)));

		const result = await api<Status>('/status', { fetcher });

		expect(fetcher).toHaveBeenCalledWith('/api/status', {
			method: 'GET',
			headers: undefined,
			body: undefined
		});
		expect(result).toEqual(body);
	});

	it('sends a JSON body', async () => {
		const fetcher = respondWith(new Response('[]'));

		await api('meural/account', { method: 'POST', body: { username: 'a' }, fetcher });

		expect(fetcher).toHaveBeenCalledWith('/api/meural/account', {
			method: 'POST',
			headers: { 'content-type': 'application/json' },
			body: '{"username":"a"}'
		});
	});

	it('returns undefined for 204 No Content', async () => {
		const fetcher = respondWith(new Response(null, { status: 204 }));

		await expect(api('meural/account', { method: 'DELETE', fetcher })).resolves.toBeUndefined();
	});

	it('throws an ApiError with the server message', async () => {
		const fetcher = respondWith(
			new Response(JSON.stringify({ error: 'Bad password' }), { status: 401 })
		);

		const error = await api('meural/account', { fetcher }).catch((e: unknown) => e);

		expect(error).toBeInstanceOf(ApiError);
		expect(error).toMatchObject({ status: 401, message: 'Bad password' });
	});

	it('falls back to a generic message for non-JSON errors', async () => {
		const fetcher = respondWith(new Response('nope', { status: 500 }));

		await expect(api('status', { fetcher })).rejects.toThrow('API status failed: 500');
	});
});
