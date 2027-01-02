package org.joinmastodon.android.fragments;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ThreadDecorationRtlTest{

	private static final float EPSILON=0.001f;

	@Test
	public void replyLineXStaysOnLeadingEdgeInLtrAndMirrorsInRtl(){
		int parentWidth=1080;
		float offsetPx=108f; // 36dp at 3x density

		float ltrX=ThreadFragment.computeReplyLineX(parentWidth, offsetPx, false);
		float rtlX=ThreadFragment.computeReplyLineX(parentWidth, offsetPx, true);

		assertEquals(108f, ltrX, EPSILON);
		assertEquals(972f, rtlX, EPSILON);
		assertEquals("LTR and RTL reply lines must mirror symmetrically across parentWidth",
				parentWidth, ltrX+rtlX, EPSILON);
	}

	@Test
	public void unrollGutterInsetAppliesToLeftInLtrAndRightInRtl(){
		int gutterWidthPx=132; // 44dp at 3x density

		assertEquals(132, ThreadFragment.computeUnrollGutterLeftInset(gutterWidthPx, false));
		assertEquals(0, ThreadFragment.computeUnrollGutterRightInset(gutterWidthPx, false));

		assertEquals(0, ThreadFragment.computeUnrollGutterLeftInset(gutterWidthPx, true));
		assertEquals(132, ThreadFragment.computeUnrollGutterRightInset(gutterWidthPx, true));
	}

	@Test
	public void unrollReadingLineXMirrorsInsideGutterInRtl(){
		int parentWidth=1080;
		int gutterWidthPx=132; // 44dp at 3x density
		float lineOffsetPx=90f; // 30dp at 3x density

		float ltrLineX=ThreadFragment.computeUnrollReadingLineX(parentWidth, lineOffsetPx, false);
		float rtlLineX=ThreadFragment.computeUnrollReadingLineX(parentWidth, lineOffsetPx, true);

		assertEquals(90f, ltrLineX, EPSILON);
		assertEquals(990f, rtlLineX, EPSILON);
		assertEquals(parentWidth, ltrLineX+rtlLineX, EPSILON);
		assertTrue("LTR reading line must sit inside left gutter", ltrLineX>0 && ltrLineX<gutterWidthPx);
		assertTrue("RTL reading line must sit inside right gutter",
				rtlLineX>parentWidth-gutterWidthPx && rtlLineX<parentWidth);
	}

	@Test
	public void unrollNumberXSitsInOuterGutterMarginWithoutCollidingWithLineOrPost(){
		int parentWidth=1080;
		int gutterWidthPx=132; // 44dp at 3x density
		float lineOffsetPx=90f; // 30dp at 3x density
		float gapPx=18f; // 6dp at 3x density
		float textWidthPx=45f; // e.g. "1/4" at 11dp on 3x density

		// LTR: text sits to the left of lineX with gapPx separation
		float ltrLineX=ThreadFragment.computeUnrollReadingLineX(parentWidth, lineOffsetPx, false);
		float ltrNumberX=ThreadFragment.computeUnrollNumberX(ltrLineX, gapPx, textWidthPx, false);
		assertEquals(27f, ltrNumberX, EPSILON);
		assertTrue("LTR number must stay inside left outer margin", ltrNumberX>=0f);
		assertEquals("LTR number right edge must sit gapPx left of reading line",
				ltrLineX-gapPx, ltrNumberX+textWidthPx, EPSILON);

		// RTL: text sits to the right of lineX with gapPx separation inside the 30dp outer right margin
		float rtlLineX=ThreadFragment.computeUnrollReadingLineX(parentWidth, lineOffsetPx, true);
		float rtlNumberX=ThreadFragment.computeUnrollNumberX(rtlLineX, gapPx, textWidthPx, true);
		assertEquals(1008f, rtlNumberX, EPSILON);
		assertEquals("RTL number left edge must sit gapPx right of reading line",
				rtlLineX+gapPx, rtlNumberX, EPSILON);
		assertTrue("RTL number must stay within parent right edge",
				rtlNumberX+textWidthPx<=parentWidth);
		assertTrue("RTL number must stay clear of post content boundary",
				rtlNumberX>parentWidth-gutterWidthPx);

		// Outer-edge margin symmetry: distance from left edge in LTR == distance from right edge in RTL
		float ltrOuterMargin=ltrNumberX;
		float rtlOuterMargin=parentWidth-(rtlNumberX+textWidthPx);
		assertEquals(ltrOuterMargin, rtlOuterMargin, EPSILON);
	}
}
