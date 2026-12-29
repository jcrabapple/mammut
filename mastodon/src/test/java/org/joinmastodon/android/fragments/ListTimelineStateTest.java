package org.joinmastodon.android.fragments;

import org.joinmastodon.android.events.ListDeletedEvent;
import org.joinmastodon.android.events.ListUpdatedEvent;
import org.joinmastodon.android.fragments.ListTimelineCustomFragment.ListEventPolicy;
import org.joinmastodon.android.fragments.ListTimelineCustomFragment.ListMetadata;
import org.joinmastodon.android.model.FollowList;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ListTimelineStateTest{

	@Test
	public void resolvesMetadataFromFollowListParcelable(){
		FollowList list=new FollowList();
		list.id="42";
		list.title="Tech";
		list.exclusive=true;
		list.repliesPolicy=FollowList.RepliesPolicy.NONE;

		ListMetadata meta=ListMetadata.fromFollowList(list);
		assertEquals("42", meta.id);
		assertEquals("Tech", meta.title);
		assertTrue(meta.exclusive);
		assertEquals(FollowList.RepliesPolicy.NONE, meta.repliesPolicy);
	}

	@Test
	public void resolvesMetadataFromFollowListDefaultsNullRepliesPolicyToList(){
		FollowList list=new FollowList();
		list.id="42";
		list.title="Tech";
		list.repliesPolicy=null;

		ListMetadata meta=ListMetadata.fromFollowList(list);
		assertEquals(FollowList.RepliesPolicy.LIST, meta.repliesPolicy);
	}

	@Test
	public void resolvesMetadataFromDiscreteArgsAndClampsInvalidOrdinal(){
		ListMetadata valid=ListMetadata.fromDiscreteArgs("7", "News", true, FollowList.RepliesPolicy.FOLLOWED.ordinal());
		assertEquals("7", valid.id);
		assertEquals("News", valid.title);
		assertTrue(valid.exclusive);
		assertEquals(FollowList.RepliesPolicy.FOLLOWED, valid.repliesPolicy);

		ListMetadata invalidLow=ListMetadata.fromDiscreteArgs("7", "News", false, -1);
		assertEquals(FollowList.RepliesPolicy.LIST, invalidLow.repliesPolicy);

		ListMetadata invalidHigh=ListMetadata.fromDiscreteArgs("7", "News", false, 99);
		assertEquals(FollowList.RepliesPolicy.LIST, invalidHigh.repliesPolicy);
	}

	@Test
	public void matchesListUpdatedEventOnlyForSameAccountAndList(){
		FollowList updated=new FollowList();
		updated.id="42";
		updated.title="Renamed";

		assertTrue(ListEventPolicy.matchesUpdate("acc1", "42", new ListUpdatedEvent("acc1", updated)));
		assertFalse(ListEventPolicy.matchesUpdate("acc1", "42", new ListUpdatedEvent("acc2", updated)));
		assertFalse(ListEventPolicy.matchesUpdate("acc1", "99", new ListUpdatedEvent("acc1", updated)));
		assertFalse(ListEventPolicy.matchesUpdate("acc1", "42", new ListUpdatedEvent("acc1", null)));
		assertFalse(ListEventPolicy.matchesUpdate("acc1", "42", null));
	}

	@Test
	public void finishesStandaloneOnlyOnMatchingListDeletedEvent(){
		ListDeletedEvent match=new ListDeletedEvent("acc1", "42");
		ListDeletedEvent otherAccount=new ListDeletedEvent("acc2", "42");
		ListDeletedEvent otherList=new ListDeletedEvent("acc1", "99");

		assertTrue(ListEventPolicy.shouldFinishOnDelete("acc1", "42", match, false));
		assertFalse(ListEventPolicy.shouldFinishOnDelete("acc1", "42", match, true));
		assertFalse(ListEventPolicy.shouldFinishOnDelete("acc1", "42", otherAccount, false));
		assertFalse(ListEventPolicy.shouldFinishOnDelete("acc1", "42", otherList, false));
		assertFalse(ListEventPolicy.shouldFinishOnDelete("acc1", "42", null, false));
	}

	@Test
	public void detectsEmbeddedTabFromArgOrParentFragment(){
		assertFalse(ListEventPolicy.isEmbeddedTab(false, false));
		assertTrue(ListEventPolicy.isEmbeddedTab(true, false));
		assertTrue(ListEventPolicy.isEmbeddedTab(false, true));
		assertTrue(ListEventPolicy.isEmbeddedTab(true, true));
	}
}
