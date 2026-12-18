export type Status = {
	name: string;
	status: string;
	meuralApi: string;
};

/** Calls the Kotlin server. Paths are relative to /api, which Vite proxies in development. */
export async function api<T>(path: string, fetcher: typeof fetch = fetch): Promise<T> {
	const response = await fetcher(`/api/${path.replace(/^\//, '')}`);
	if (!response.ok) {
		throw new Error(`API ${path} failed: ${response.status}`);
	}
	return (await response.json()) as T;
}
