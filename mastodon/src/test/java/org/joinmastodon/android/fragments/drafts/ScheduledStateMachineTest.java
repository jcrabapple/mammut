package org.joinmastodon.android.fragments.drafts;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.fragments.drafts.DraftsListFragment.ScheduledStateMachine;
import org.joinmastodon.android.fragments.drafts.DraftsListFragment.ScheduledStateMachine.PaginationState;
import org.joinmastodon.android.fragments.drafts.DraftsListFragment.ScheduledStateMachine.UiState;
import org.junit.Test;

public class ScheduledStateMachineTest{

	@Test
	public void startsInInitialLoadingWithIdlePagination(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		assertEquals(UiState.INITIAL_LOADING, sm.getUiState());
		assertEquals(PaginationState.IDLE, sm.getPaginationState());
		assertFalse(sm.isLoaded());
		assertFalse(sm.hasFooter());
	}

	@Test
	public void initialLoadFailureTransitionsToInitialErrorNeverEmpty(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		sm.onStartPageOne(false);
		assertEquals(UiState.INITIAL_LOADING, sm.getUiState());
		assertTrue(sm.isRefreshing());

		sm.onPageOneError(false);
		assertEquals(UiState.INITIAL_ERROR, sm.getUiState());
		assertFalse(sm.isRefreshing());
		assertFalse(sm.isLoaded());
		assertFalse(sm.hasFooter());
	}

	@Test
	public void retryFromInitialErrorTransitionsToLoadingThenContentOrEmpty(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		sm.onStartPageOne(false);
		sm.onPageOneError(false);
		assertEquals(UiState.INITIAL_ERROR, sm.getUiState());

		sm.onStartPageOne(false);
		assertEquals(UiState.INITIAL_LOADING, sm.getUiState());

		sm.onPageOneSuccess(false, "cursor-2");
		assertEquals(UiState.CONTENT, sm.getUiState());
		assertTrue(sm.isLoaded());
		assertEquals("cursor-2", sm.getNextMaxID());
		assertEquals(PaginationState.IDLE, sm.getPaginationState());

		// Refresh returning empty list transitions cleanly to EMPTY
		sm.onStartPageOne(true);
		assertEquals(UiState.CONTENT, sm.getUiState());
		sm.onPageOneSuccess(true, null);
		assertEquals(UiState.EMPTY, sm.getUiState());
		assertNull(sm.getNextMaxID());
	}

	@Test
	public void pullToRefreshErrorPreservesExistingContent(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		sm.onStartPageOne(false);
		sm.onPageOneSuccess(false, "cursor-2");
		assertEquals(UiState.CONTENT, sm.getUiState());

		sm.onStartPageOne(true);
		assertEquals(UiState.CONTENT, sm.getUiState());
		assertTrue(sm.isRefreshing());

		sm.onPageOneError(true);
		assertEquals(UiState.CONTENT, sm.getUiState());
		assertFalse(sm.isRefreshing());
		assertEquals("cursor-2", sm.getNextMaxID());
	}

	@Test
	public void paginationErrorStopsAutoScrollAndRecoversOnManualRetry(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		sm.onStartPageOne(false);
		sm.onPageOneSuccess(false, "cursor-2");

		// Reaching end of list triggers auto load more
		assertFalse(sm.canAutoLoadMore(18, 20));
		assertTrue(sm.canAutoLoadMore(19, 20));

		sm.onStartLoadMore();
		assertEquals(PaginationState.LOADING_MORE, sm.getPaginationState());
		assertTrue(sm.hasFooter());
		assertFalse(sm.canAutoLoadMore(19, 20));
		assertFalse(sm.canStartLoadMore());

		// Pagination fails -> footer shows ERROR, scroll listener must NOT re-fire
		sm.onLoadMoreError();
		assertEquals(UiState.CONTENT, sm.getUiState());
		assertEquals(PaginationState.ERROR, sm.getPaginationState());
		assertTrue(sm.hasFooter());
		assertEquals("cursor-2", sm.getNextMaxID());
		assertFalse(sm.canAutoLoadMore(19, 20));

		// Manual Retry is allowed and transitions back to LOADING_MORE
		assertTrue(sm.canStartLoadMore());
		sm.onStartLoadMore();
		assertEquals(PaginationState.LOADING_MORE, sm.getPaginationState());

		// Page 2 succeeds with no more pages
		sm.onLoadMoreSuccess(null);
		assertEquals(PaginationState.IDLE, sm.getPaginationState());
		assertFalse(sm.hasFooter());
		assertNull(sm.getNextMaxID());
		assertFalse(sm.canAutoLoadMore(39, 40));
	}

	@Test
	public void removingLastItemTransitionsToEmptyAndClearsFooter(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		sm.onStartPageOne(false);
		sm.onPageOneSuccess(false, "cursor-2");
		sm.onStartLoadMore();
		sm.onLoadMoreError();
		assertTrue(sm.hasFooter());

		sm.onItemRemoved(false);
		assertEquals(UiState.CONTENT, sm.getUiState());

		sm.onItemRemoved(true);
		assertEquals(UiState.EMPTY, sm.getUiState());
		assertEquals(PaginationState.IDLE, sm.getPaginationState());
		assertFalse(sm.hasFooter());
		assertNull(sm.getNextMaxID());
	}

	@Test
	public void emptyLoadMoreAndErrorAfterDeleteNeverReturnToBlankContent(){
		ScheduledStateMachine sm=new ScheduledStateMachine();
		sm.onStartPageOne(false);
		sm.onPageOneSuccess(false, "cursor-2");
		sm.onStartLoadMore();
		sm.onItemRemoved(true);
		assertEquals(UiState.EMPTY, sm.getUiState());

		// Stale empty loadMore completion must keep EMPTY, never blank CONTENT.
		sm.onLoadMoreSuccess(true, "cursor-3");
		assertEquals(UiState.EMPTY, sm.getUiState());
		assertEquals(PaginationState.IDLE, sm.getPaginationState());
		assertNull(sm.getNextMaxID());
		assertFalse(sm.hasFooter());

		// Stale loadMore error while EMPTY must not enter pagination ERROR state.
		sm.onLoadMoreError();
		assertEquals(UiState.EMPTY, sm.getUiState());
		assertEquals(PaginationState.IDLE, sm.getPaginationState());
		assertFalse(sm.hasFooter());
	}
}
