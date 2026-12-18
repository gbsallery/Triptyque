import { describe, expect, it } from 'vitest';
import { paragraphs } from './markdown';

describe('paragraphs', () => {
	it('splits on blank lines and joins wrapped lines', () => {
		expect(paragraphs('Goðafoss Waterfall,\nIceland\n\nPhoto by Trevor')).toEqual([
			[{ text: 'Goðafoss Waterfall, Iceland' }],
			[{ text: 'Photo by Trevor' }]
		]);
	});

	it('turns links into segments', () => {
		expect(
			paragraphs('[El Greco](https://my.meural.com/artists/143/el-greco) (‘the Greek’) was')
		).toEqual([
			[
				{ text: 'El Greco', href: 'https://my.meural.com/artists/143/el-greco' },
				{ text: ' (‘the Greek’) was' }
			]
		]);
	});

	it('keeps the text but not the link for non-http URLs', () => {
		expect(paragraphs('see [this](ftp://files.test/a) or [that](javascript:void) now')).toEqual([
			[{ text: 'see ' }, { text: 'this' }, { text: ' or ' }, { text: 'that' }, { text: ' now' }]
		]);
	});

	it('drops emphasis markers', () => {
		expect(paragraphs('A **bold** and _quiet_ claim')).toEqual([
			[{ text: 'A bold and quiet claim' }]
		]);
	});

	it('handles missing text', () => {
		expect(paragraphs(null)).toEqual([]);
		expect(paragraphs('  \n\n ')).toEqual([]);
	});
});
