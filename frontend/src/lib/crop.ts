/** Where a canvas's 16:9 screen falls on an image, as percentages of the image's width and height. */
export type CropBox = { left: number; top: number; width: number; height: number };

/**
 * What a Meural canvas shows of a [width] × [height] image: it fills its 16:9 screen, turned the image's way
 * up (a square image goes on a landscape canvas), centring the image and cutting off what overflows.
 */
export function cropBox(width: number, height: number): CropBox {
	const aspect = width / height;
	const screen = aspect >= 1 ? 16 / 9 : 9 / 16;
	if (aspect > screen) {
		const shown = (screen / aspect) * 100;
		return { left: (100 - shown) / 2, top: 0, width: shown, height: 100 };
	}
	const shown = (aspect / screen) * 100;
	return { left: 0, top: (100 - shown) / 2, width: 100, height: shown };
}
