package org.joinmastodon.android.fragments;

import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.junit.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ExpandPostTargetTest{

	private static final class StubDisplayItem extends StatusDisplayItem{
		private final Type type;

		StubDisplayItem(String parentID, Type type){
			super(parentID, null, null);
			this.type=type;
		}

		@Override
		public Type getType(){
			return type;
		}
	}

	@Test
	public void findsExactItemForBoostedPostAfterReblogAndHeaderRows(){
		StubDisplayItem reblogLine=new StubDisplayItem("boost-1", StatusDisplayItem.Type.REBLOG_OR_REPLY_LINE);
		StubDisplayItem header=new StubDisplayItem("boost-1", StatusDisplayItem.Type.HEADER);
		StubDisplayItem text=new StubDisplayItem("boost-1", StatusDisplayItem.Type.TEXT);
		StubDisplayItem footer=new StubDisplayItem("boost-1", StatusDisplayItem.Type.FOOTER);

		List<StatusDisplayItem> items=List.of(reblogLine, header, text, footer);
		assertEquals(2, BaseStatusListFragment.findDisplayItemIndex(items, text));
	}

	@Test
	public void distinguishesOuterAndQuotedTextSharingParentIdInBoostedQuotePost(){
		StubDisplayItem reblogLine=new StubDisplayItem("boost-2", StatusDisplayItem.Type.REBLOG_OR_REPLY_LINE);
		StubDisplayItem outerHeader=new StubDisplayItem("boost-2", StatusDisplayItem.Type.HEADER);
		StubDisplayItem outerText=new StubDisplayItem("boost-2", StatusDisplayItem.Type.TEXT);
		StubDisplayItem quoteHeader=new StubDisplayItem("boost-2", StatusDisplayItem.Type.HEADER_COMPACT);
		StubDisplayItem quoteText=new StubDisplayItem("boost-2", StatusDisplayItem.Type.TEXT);
		quoteText.isQuote=true;
		StubDisplayItem footer=new StubDisplayItem("boost-2", StatusDisplayItem.Type.FOOTER);

		List<StatusDisplayItem> items=List.of(reblogLine, outerHeader, outerText, quoteHeader, quoteText, footer);
		assertEquals(2, BaseStatusListFragment.findDisplayItemIndex(items, outerText));
		assertEquals(4, BaseStatusListFragment.findDisplayItemIndex(items, quoteText));
	}

	@Test
	public void findsExactItemWhenSameParentIdAppearsMultipleTimes(){
		StubDisplayItem firstCopy=new StubDisplayItem("boost-3", StatusDisplayItem.Type.TEXT);
		StubDisplayItem separator=new StubDisplayItem("other", StatusDisplayItem.Type.HEADER);
		StubDisplayItem secondCopy=new StubDisplayItem("boost-3", StatusDisplayItem.Type.TEXT);

		List<StatusDisplayItem> items=List.of(firstCopy, separator, secondCopy);
		assertEquals(0, BaseStatusListFragment.findDisplayItemIndex(items, firstCopy));
		assertEquals(2, BaseStatusListFragment.findDisplayItemIndex(items, secondCopy));
		assertEquals(-1, BaseStatusListFragment.findDisplayItemIndex(items, new StubDisplayItem("boost-3", StatusDisplayItem.Type.TEXT)));
	}

	@Test
	public void togglingExpandedStateUpdatesInnerContentStatusOnBoost(){
		Status inner=Status.ofFake("orig-1", "long text", Instant.now());
		Status boost=Status.ofFake("boost-1", "", Instant.now());
		boost.reblog=inner;

		assertFalse(boost.getContentStatus().textExpanded);
		boost.getContentStatus().textExpanded=!boost.getContentStatus().textExpanded;
		assertTrue(inner.textExpanded);
		assertFalse(boost.textExpanded);
	}
}
