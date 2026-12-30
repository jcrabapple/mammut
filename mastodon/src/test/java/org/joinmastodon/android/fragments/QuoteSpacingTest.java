package org.joinmastodon.android.fragments;

import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class QuoteSpacingTest{

	private static final class StubItem extends StatusDisplayItem{
		private final Type type;

		StubItem(String parentID, Type type, boolean isQuote, boolean fullWidth){
			super(parentID, null, null);
			this.type=type;
			this.isQuote=isQuote;
			this.fullWidth=fullWidth;
		}

		@Override
		public Type getType(){
			return type;
		}
	}

	@Test
	public void fullWidthFooterAfterQuoteReceivesBottomPaddingAndGap(){
		List<StatusDisplayItem> items=Arrays.asList(
				new StubItem("p1", StatusDisplayItem.Type.HEADER, false, true),
				new StubItem("p1", StatusDisplayItem.Type.TEXT, false, true),
				new StubItem("p1", StatusDisplayItem.Type.HEADER_COMPACT, true, true),
				new StubItem("p1", StatusDisplayItem.Type.TEXT, true, true),
				new StubItem("p1", StatusDisplayItem.Type.FOOTER, false, true)
		);

		int offsetDp=BaseStatusListFragment.computeQuoteFollowupTopOffsetDp(items, 4);
		assertEquals(
				BaseStatusListFragment.quoteInnerBottomExtraDp(StatusDisplayItem.Type.TEXT)
						+BaseStatusListFragment.QUOTE_GAP_BELOW_CARD_DP,
				offsetDp
		);
		assertTrue("Full-width footer after a quote must reserve room for inner padding plus gap",
				offsetDp>BaseStatusListFragment.QUOTE_GAP_BELOW_CARD_DP);
		assertEquals(0, BaseStatusListFragment.computeTrailingQuoteBottomOffsetDp(items, 3));
	}

	@Test
	public void nonFullWidthFooterAndExtendedFooterAfterQuoteReceiveSameOffset(){
		List<StatusDisplayItem> standard=Arrays.asList(
				new StubItem("p1", StatusDisplayItem.Type.HEADER_COMPACT, true, false),
				new StubItem("p1", StatusDisplayItem.Type.MEDIA_GRID, true, false),
				new StubItem("p1", StatusDisplayItem.Type.FOOTER, false, false)
		);
		assertEquals(18, BaseStatusListFragment.computeQuoteFollowupTopOffsetDp(standard, 2));

		List<StatusDisplayItem> threadMain=Arrays.asList(
				new StubItem("p1", StatusDisplayItem.Type.HEADER_COMPACT, true, true),
				new StubItem("p1", StatusDisplayItem.Type.SPOILER, true, true),
				new StubItem("p1", StatusDisplayItem.Type.EXTENDED_FOOTER, false, true),
				new StubItem("p1", StatusDisplayItem.Type.FOOTER, false, true)
		);
		assertEquals(26, BaseStatusListFragment.computeQuoteFollowupTopOffsetDp(threadMain, 2));
		// Thread footer follows EXTENDED_FOOTER, not the quote itself
		assertEquals(0, BaseStatusListFragment.computeQuoteFollowupTopOffsetDp(threadMain, 3));
	}

	@Test
	public void quoteWithoutFooterReservesTrailingBottomOffsetOnLastQuoteItem(){
		List<StatusDisplayItem> items=Arrays.asList(
				new StubItem("p1", StatusDisplayItem.Type.HEADER, false, true),
				new StubItem("p1", StatusDisplayItem.Type.HEADER_COMPACT, true, true),
				new StubItem("p1", StatusDisplayItem.Type.NESTED_QUOTE, true, true),
				new StubItem("p2", StatusDisplayItem.Type.HEADER, false, true)
		);

		assertEquals(26, BaseStatusListFragment.computeTrailingQuoteBottomOffsetDp(items, 2));
		// Next post's header does not inherit the previous post's quote followup offset
		assertEquals(0, BaseStatusListFragment.computeQuoteFollowupTopOffsetDp(items, 3));
	}

	@Test
	public void quoteAtEndOfListReservesTrailingBottomOffset(){
		List<StatusDisplayItem> items=Arrays.asList(
				new StubItem("p1", StatusDisplayItem.Type.HEADER_COMPACT, true, true),
				new StubItem("p1", StatusDisplayItem.Type.TEXT, true, true)
		);

		assertEquals(18, BaseStatusListFragment.computeTrailingQuoteBottomOffsetDp(items, 1));
		assertEquals(0, BaseStatusListFragment.computeTrailingQuoteBottomOffsetDp(items, 0));
	}

	@Test
	public void quoteInnerPaddingIsGenerousAndSymmetricEnoughForAccentRail(){
		assertTrue(BaseStatusListFragment.QUOTE_INNER_START_PADDING_DP>BaseStatusListFragment.QUOTE_INNER_END_PADDING_DP);
		assertTrue(BaseStatusListFragment.QUOTE_INNER_END_PADDING_DP>=16);
		assertTrue(BaseStatusListFragment.QUOTE_GAP_BELOW_CARD_DP>=10);
	}
}
