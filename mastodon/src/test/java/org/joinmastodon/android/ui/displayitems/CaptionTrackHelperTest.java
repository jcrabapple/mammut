package org.joinmastodon.android.ui.displayitems;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for caption track width calculation and multi-attachment labeling helpers
 * in {@link MediaGridStatusDisplayItem}.
 */
public class CaptionTrackHelperTest{

	@Test
	public void usesParentWidthWhenMeasuredAndSubtractsAllHorizontalPadding(){
		// 1080px parent - (192px + 48px wrapper padding) - (36px + 36px caption padding) = 768px
		int width=MediaGridStatusDisplayItem.computeCaptionTextWidth(1080, 1440, 240, 72);
		assertEquals(768, width);
	}

	@Test
	public void fallsBackToDisplayWidthWhenParentWidthIsZeroOrNegative(){
		int widthWhenZero=MediaGridStatusDisplayItem.computeCaptionTextWidth(0, 1080, 96, 72);
		assertEquals(912, widthWhenZero);

		int widthWhenNegative=MediaGridStatusDisplayItem.computeCaptionTextWidth(-10, 1080, 96, 72);
		assertEquals(912, widthWhenNegative);
	}

	@Test
	public void guardsAgainstZeroAndNegativeWidthsOrExcessivePadding(){
		assertEquals(0, MediaGridStatusDisplayItem.computeCaptionTextWidth(0, 0, 96, 72));
		assertEquals(0, MediaGridStatusDisplayItem.computeCaptionTextWidth(0, -100, 96, 72));
		assertEquals(0, MediaGridStatusDisplayItem.computeCaptionTextWidth(120, 1080, 100, 72));
		assertEquals(0, MediaGridStatusDisplayItem.computeCaptionTextWidth(172, 1080, 100, 72));
	}

	@Test
	public void ignoresNegativePaddingValues(){
		int width=MediaGridStatusDisplayItem.computeCaptionTextWidth(1080, 1080, -20, -10);
		assertEquals(1080, width);
	}

	@Test
	public void hidesLabelForSingleAttachmentAndShowsForMultiple(){
		assertFalse(MediaGridStatusDisplayItem.shouldShowCaptionIndexLabel(0));
		assertFalse(MediaGridStatusDisplayItem.shouldShowCaptionIndexLabel(1));
		assertTrue(MediaGridStatusDisplayItem.shouldShowCaptionIndexLabel(2));
		assertTrue(MediaGridStatusDisplayItem.shouldShowCaptionIndexLabel(4));
	}

	@Test
	public void showsDividerOnlyBetweenStackedBands(){
		assertFalse(MediaGridStatusDisplayItem.shouldShowCaptionDivider(0));
		assertTrue(MediaGridStatusDisplayItem.shouldShowCaptionDivider(1));
		assertTrue(MediaGridStatusDisplayItem.shouldShowCaptionDivider(2));
	}

	@Test
	public void formatsOneBasedIndexForSparseMultiAttachmentPosts(){
		String pattern="Media %1$d";
		// Single attachment: no label
		assertNull(MediaGridStatusDisplayItem.formatCaptionIndexLabel(pattern, 0, 1));

		// Sparse 4-attachment post where only attachments at indices 1 and 3 have alt text:
		// must preserve 1-based attachment positions (2 and 4), not sequential band counts.
		assertEquals("Media 2", MediaGridStatusDisplayItem.formatCaptionIndexLabel(pattern, 1, 4));
		assertEquals("Media 4", MediaGridStatusDisplayItem.formatCaptionIndexLabel(pattern, 3, 4));
	}

	@Test
	public void returnsNullForOutOfRangeIndicesOrNullPattern(){
		String pattern="Media %1$d";
		assertNull(MediaGridStatusDisplayItem.formatCaptionIndexLabel(pattern, -1, 3));
		assertNull(MediaGridStatusDisplayItem.formatCaptionIndexLabel(pattern, 3, 3));
		assertNull(MediaGridStatusDisplayItem.formatCaptionIndexLabel(null, 0, 3));
	}
}
