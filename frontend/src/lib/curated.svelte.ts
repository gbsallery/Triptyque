import { api, type CurationSource, type CurationSummary, type TriptyqueCollection } from './api';
import { curatedOnly } from './curation';

/**
 * The Triptyque Collections, shared by every Curate checkbox on a page so a page of cards asks the server once.
 * Ticking makes a source a collection of its own; unticking removes that collection.
 */
class Curated {
	collections = $state<TriptyqueCollection[] | null>(null);
	error = $state<string | null>(null);
	private loading: Promise<void> | null = null;

	load(): Promise<void> {
		this.loading ??= api<CurationSummary[]>('curation').then(
			(all) => {
				this.collections = all.map((s) => s.collection);
			},
			(e: unknown) => {
				this.loading = null;
				this.error = message(e);
			}
		);
		return this.loading;
	}

	of(source: CurationSource): TriptyqueCollection | undefined {
		return this.collections ? curatedOnly(this.collections, source) : undefined;
	}

	async set(source: CurationSource, on: boolean): Promise<void> {
		this.error = null;
		try {
			if (on) {
				const made = await api<TriptyqueCollection>('curation/curated', {
					method: 'POST',
					body: source
				});
				this.collections = [...(this.collections ?? []).filter((c) => c.id !== made.id), made];
			} else {
				await api('curation/curated/remove', { method: 'POST', body: source });
				const gone = this.of(source);
				this.collections = (this.collections ?? []).filter((c) => c !== gone);
			}
		} catch (e) {
			this.error = message(e);
			throw e;
		}
	}
}

function message(e: unknown): string {
	return e instanceof Error ? e.message : String(e);
}

export const curated = new Curated();
