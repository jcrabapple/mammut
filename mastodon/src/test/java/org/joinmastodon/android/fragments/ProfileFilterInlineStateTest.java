package org.joinmastodon.android.fragments;

import org.joinmastodon.android.api.requests.accounts.GetAccountStatuses;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ProfileFilterInlineStateTest{

	@Test
	public void initialStateHidesBothInlineLoadingAndEmptyViews(){
		ProfileFilterInlineState<GetAccountStatuses.Filter> state=
				new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);

		assertEquals(GetAccountStatuses.Filter.DEFAULT, state.getCurrentFilter());
		assertFalse(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());
		assertNull(state.getNextPageMaxID());
	}

	@Test
	public void filterSwitchShowsLoadingAndHidesEmptyUntilDataLoads(){
		ProfileFilterInlineState<GetAccountStatuses.Filter> state=
				new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);

		// Initial empty load shows empty view
		state.onDataLoaded(true, true, false);
		assertFalse(state.isLoadingVisible());
		assertTrue(state.isEmptyVisible());

		// Switching filter hides empty and shows inline loader
		assertTrue(state.selectFilter(GetAccountStatuses.Filter.MEDIA));
		assertEquals(GetAccountStatuses.Filter.MEDIA, state.getCurrentFilter());
		assertTrue(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		// Non-empty response hides both
		state.onDataLoaded(false, false, true);
		assertFalse(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		// Switching to another filter with empty response shows empty view
		assertTrue(state.selectFilter(GetAccountStatuses.Filter.INCLUDE_REPLIES));
		assertTrue(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		state.onDataLoaded(true, true, false);
		assertFalse(state.isLoadingVisible());
		assertTrue(state.isEmptyVisible());
	}

	@Test
	public void repeatedClickOnSelectedChipIsIgnored(){
		ProfileFilterInlineState<SavedPostsTimelineFragment.Mode> state=
				new ProfileFilterInlineState<>(SavedPostsTimelineFragment.Mode.FAVORITES);
		state.setNextPageMaxID("cursor-123");
		state.onDataLoaded(false, false, true);

		assertFalse(state.selectFilter(SavedPostsTimelineFragment.Mode.FAVORITES));
		assertEquals(SavedPostsTimelineFragment.Mode.FAVORITES, state.getCurrentFilter());
		assertFalse(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());
		assertEquals("cursor-123", state.getNextPageMaxID());
	}

	@Test
	public void rapidFilterSwitchesKeepInlineLoaderVisibleUntilLatestCompletes(){
		ProfileFilterInlineState<GetAccountStatuses.Filter> state=
				new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);

		assertTrue(state.selectFilter(GetAccountStatuses.Filter.INCLUDE_REPLIES));
		assertTrue(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		assertTrue(state.selectFilter(GetAccountStatuses.Filter.MEDIA));
		assertEquals(GetAccountStatuses.Filter.MEDIA, state.getCurrentFilter());
		assertTrue(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		state.onDataLoaded(true, true, false);
		assertFalse(state.isLoadingVisible());
		assertTrue(state.isEmptyVisible());
	}

	@Test
	public void errorHidesInlineLoaderAndKeepsEmptyHidden(){
		ProfileFilterInlineState<GetAccountStatuses.Filter> state=
				new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);

		assertTrue(state.selectFilter(GetAccountStatuses.Filter.MEDIA));
		assertTrue(state.isLoadingVisible());

		state.onError();
		assertFalse(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());
	}

	@Test
	public void savedPostsModeSwitchResetsNextPageMaxId(){
		ProfileFilterInlineState<SavedPostsTimelineFragment.Mode> state=
				new ProfileFilterInlineState<>(SavedPostsTimelineFragment.Mode.FAVORITES);
		state.setNextPageMaxID("fav-max-id-42");

		assertTrue(state.selectFilter(SavedPostsTimelineFragment.Mode.BOOKMARKS));
		assertEquals(SavedPostsTimelineFragment.Mode.BOOKMARKS, state.getCurrentFilter());
		assertNull(state.getNextPageMaxID());
		assertTrue(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		state.onDataLoaded(false, false, true);
		state.setNextPageMaxID("bookmark-max-id-99");
		assertEquals("bookmark-max-id-99", state.getNextPageMaxID());
	}

	@Test
	public void autoPagingPendingKeepsInlineEmptyHiddenUntilPagingEnds(){
		ProfileFilterInlineState<GetAccountStatuses.Filter> state=
				new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);

		assertTrue(state.selectFilter(GetAccountStatuses.Filter.MEDIA));
		// Raw page non-empty, more=true, but all items hidden by view filters -> auto-paging pending
		state.onDataLoaded(true, false, true);
		assertFalse(state.isLoadingVisible());
		assertFalse(state.isEmptyVisible());

		// Final page arrives with no more data -> empty view now shown
		state.onDataLoaded(true, false, false);
		assertFalse(state.isLoadingVisible());
		assertTrue(state.isEmptyVisible());
	}

	@Test
	public void prependingNewPostHidesInlineEmptyView(){
		ProfileFilterInlineState<GetAccountStatuses.Filter> state=
				new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);

		state.onDataLoaded(true, true, false);
		assertTrue(state.isEmptyVisible());

		// If prepended item was filtered out, displayItems remains empty
		state.onItemsPrepended(true);
		assertTrue(state.isEmptyVisible());

		// Once displayItems is non-empty, inline empty view hides
		state.onItemsPrepended(false);
		assertFalse(state.isEmptyVisible());
	}
}
