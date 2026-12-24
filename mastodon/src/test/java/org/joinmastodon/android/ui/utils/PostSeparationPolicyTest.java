package org.joinmastodon.android.ui.utils;

import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.AlternatingPostParityTracker;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PostSeparationPolicyTest{
	@Test
	public void extraSpacingDpMatchesEnum(){
		assertEquals(0, PostSeparationPolicy.extraSpacingDp(PostSpacing.DEFAULT));
		assertEquals(8, PostSeparationPolicy.extraSpacingDp(PostSpacing.COMFORTABLE));
		assertEquals(16, PostSeparationPolicy.extraSpacingDp(PostSpacing.SPACIOUS));
		assertEquals(0, PostSeparationPolicy.extraSpacingDp(null));
	}

	@Test
	public void bandHeightDpOnlyPositiveForBand(){
		assertEquals(0, PostSeparationPolicy.bandHeightDp(PostDividerStyle.NONE));
		assertEquals(0, PostSeparationPolicy.bandHeightDp(PostDividerStyle.SUBTLE));
		assertEquals(0, PostSeparationPolicy.bandHeightDp(PostDividerStyle.HIGH_CONTRAST));
		assertEquals(6, PostSeparationPolicy.bandHeightDp(PostDividerStyle.BAND));
		assertEquals(0, PostSeparationPolicy.bandHeightDp(null));
	}

	@Test
	public void dividerStrokeDpMatchesStyle(){
		assertEquals(0f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.NONE, 0.75f), 0.001f);
		assertEquals(0.75f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.SUBTLE, 0.75f), 0.001f);
		assertEquals(2f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.HIGH_CONTRAST, 0.75f), 0.001f);
		assertEquals(6f, PostSeparationPolicy.dividerStrokeDp(PostDividerStyle.BAND, 0.75f), 0.001f);
		assertEquals(0f, PostSeparationPolicy.dividerStrokeDp(null, 0.75f), 0.001f);
	}

	@Test
	public void boundaryBottomOffsetCombinesSpacingAndBand(){
		assertEquals(0, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.NONE, PostSpacing.DEFAULT));
		assertEquals(8, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.SUBTLE, PostSpacing.COMFORTABLE));
		assertEquals(16, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.HIGH_CONTRAST, PostSpacing.SPACIOUS));
		assertEquals(6, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.BAND, PostSpacing.DEFAULT));
		assertEquals(14, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.BAND, PostSpacing.COMFORTABLE));
		assertEquals(22, PostSeparationPolicy.boundaryBottomOffsetDp(PostDividerStyle.BAND, PostSpacing.SPACIOUS));
	}

	@Test
	public void alternatingTintAlphaDiffersForLightAndDark(){
		assertEquals(13, PostSeparationPolicy.alternatingTintAlpha(false));
		assertEquals(16, PostSeparationPolicy.alternatingTintAlpha(true));
	}

	@Test
	public void parityTrackerInitialLoadAlternatesStartingUntinted(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2", "p3", "p4"));

		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
		assertFalse(tracker.isTinted("p3"));
		assertTrue(tracker.isTinted("p4"));
	}

	@Test
	public void parityTrackerAppendContinuesAlternatingWithoutFlippingExisting(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2", "p3"));

		tracker.syncBlockOrder(List.of("p1", "p2", "p3", "p4", "p5"));

		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
		assertFalse(tracker.isTinted("p3"));
		assertTrue(tracker.isTinted("p4"));
		assertFalse(tracker.isTinted("p5"));
	}

	@Test
	public void parityTrackerPrependSingleItemPreservesExistingParity(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2", "p3"));

		tracker.syncBlockOrder(List.of("p0", "p1", "p2", "p3"));

		assertTrue(tracker.isTinted("p0"));
		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
		assertFalse(tracker.isTinted("p3"));
	}

	@Test
	public void parityTrackerPrependMultipleItemsWalksBackwards(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(List.of("p1", "p2"));

		tracker.syncBlockOrder(List.of("p-2", "p-1", "p0", "p1", "p2"));

		// p1 stays false -> p0=true, p-1=false, p-2=true
		assertTrue(tracker.isTinted("p-2"));
		assertFalse(tracker.isTinted("p-1"));
		assertTrue(tracker.isTinted("p0"));
		assertFalse(tracker.isTinted("p1"));
		assertTrue(tracker.isTinted("p2"));
	}

	@Test
	public void parityTrackerHandlesEmptyNullAndClear(){
		AlternatingPostParityTracker tracker=new AlternatingPostParityTracker();
		tracker.syncBlockOrder(null);
		tracker.syncBlockOrder(Collections.emptyList());
		assertFalse(tracker.isTinted(null));
		assertFalse(tracker.isTinted("missing"));

		tracker.syncBlockOrder(Arrays.asList("a", null, "b"));
		assertFalse(tracker.isTinted("a"));
		assertTrue(tracker.isTinted("b"));

		tracker.clear();
		assertFalse(tracker.isTinted("b"));

		tracker.syncBlockOrder(List.of("b", "a"));
		assertFalse(tracker.isTinted("b"));
		assertTrue(tracker.isTinted("a"));
	}
}
