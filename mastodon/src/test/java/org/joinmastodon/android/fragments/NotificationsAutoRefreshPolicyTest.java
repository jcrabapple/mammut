package org.joinmastodon.android.fragments;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.ui.utils.UnreadNotificationStore;
import org.junit.Test;

public class NotificationsAutoRefreshPolicyTest{
	private static final long TTL=NotificationsListFragment.AUTO_REFRESH_TTL_MS;
	private static final long NEVER=NotificationsListFragment.NO_REFRESH_TIMESTAMP;

	@Test
	public void usesSharedThirtySecondTtl(){
		assertEquals(UnreadNotificationStore.REFRESH_TTL_MS, TTL);
		assertEquals(30_000L, TTL);
	}

	@Test
	public void skipsAutoRefreshWithinCooldownAndRefreshesAtOrAfterTtl(){
		long lastRefresh=10_000L;
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, lastRefresh, lastRefresh, TTL, false));
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, lastRefresh, lastRefresh+TTL-1, TTL, false));
		assertTrue(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, lastRefresh, lastRefresh+TTL, TTL, false));
		assertTrue(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, lastRefresh, lastRefresh+TTL+5_000L, TTL, false));
	}

	@Test
	public void coalescesWhenLoadIsAlreadyInFlight(){
		// Cold open: maybeTriggerLoading() started loadData() so dataLoading is true
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, true, NEVER, 1_000L, TTL, false));
		// Expired TTL while loading
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, true, 1_000L, 1_000L+TTL+10_000L, TTL, false));
		// Unread invalidation while loading
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, true, 1_000L, 2_000L, TTL, true));
	}

	@Test
	public void unreadInvalidationOverridesCooldownWhenNotLoading(){
		long lastRefresh=10_000L;
		assertTrue(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, lastRefresh, lastRefresh+1_000L, TTL, true));
	}

	@Test
	public void failedInitialLoadRetriesOnNextShown(){
		// onError() leaves lastRefreshElapsedMs at NO_REFRESH_TIMESTAMP and clears dataLoading
		assertTrue(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, NEVER, 5_000L, TTL, false));
	}

	@Test
	public void scrollPositionGatingBlocksAutoRefreshEvenWhenStaleOrInvalidated(){
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				false, false, NEVER, 5_000L, TTL, false));
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				false, false, 1_000L, 1_000L+TTL+10_000L, TTL, false));
		assertFalse(NotificationsListFragment.shouldAutoRefreshOnShown(
				false, false, 1_000L, 2_000L, TTL, true));
	}

	@Test
	public void unreadListenerInvalidatesOnlyWhenUnreadCountIncreasesAfterRegistration(){
		// Initial synchronous callback from UnreadNotificationStore.addListener() must not invalidate
		assertFalse(NotificationsListFragment.shouldInvalidateForUnreadUpdate(-1, 5, true));
		assertFalse(NotificationsListFragment.shouldInvalidateForUnreadUpdate(-1, 0, true));

		// Subsequent updates when previously unknown: only count > 0 invalidates
		assertFalse(NotificationsListFragment.shouldInvalidateForUnreadUpdate(-1, 0, false));
		assertTrue(NotificationsListFragment.shouldInvalidateForUnreadUpdate(-1, 1, false));

		// Equal or lower counts (e.g. duplicate dispatch or markRead) must not invalidate
		assertFalse(NotificationsListFragment.shouldInvalidateForUnreadUpdate(3, 3, false));
		assertFalse(NotificationsListFragment.shouldInvalidateForUnreadUpdate(3, 2, false));
		assertFalse(NotificationsListFragment.shouldInvalidateForUnreadUpdate(3, 0, false));

		// Strictly higher counts invalidate immediately
		assertTrue(NotificationsListFragment.shouldInvalidateForUnreadUpdate(0, 1, false));
		assertTrue(NotificationsListFragment.shouldInvalidateForUnreadUpdate(3, 4, false));
	}

	@Test
	public void verifiesColdOpenAndRepeatTabSwitchRequestReduction(){
		// Cold open: maybeTriggerLoading() starts 1 load (up to 2 HTTP calls: GetNotificationsPolicy + GetNotificationsV2;
		// at most 3 if markers are also fetched). While dataLoading is true, onShown() coalesces and adds 0 requests
		// instead of queuing a second forced refresh (3 more requests: GetMarkers + GetNotificationsPolicy + GetNotificationsV2).
		int coldOpenHttpRequests=2; // initial doLoadData(0, 20): policy + notifications
		boolean onShownDuringColdOpen=NotificationsListFragment.shouldAutoRefreshOnShown(
				true, true, NEVER, 1_000L, TTL, false);
		if(onShownDuringColdOpen)
			coldOpenHttpRequests+=3;
		assertFalse(onShownDuringColdOpen);
		assertTrue("Cold open must stay at most 3 HTTP requests", coldOpenHttpRequests<=3);

		// After initial load succeeds at t=1_500ms, repeat tab switches within 30s issue 0 HTTP requests
		long lastRefresh=1_500L;
		int repeatSwitchHttpRequests=0;
		long[] visitTimes={5_000L, 12_000L, 25_000L, 31_499L};
		for(long now : visitTimes){
			if(NotificationsListFragment.shouldAutoRefreshOnShown(true, false, lastRefresh, now, TTL, false))
				repeatSwitchHttpRequests+=3;
		}
		assertEquals("Repeat tab switches within 30s must issue 0 HTTP requests", 0, repeatSwitchHttpRequests);

		// Visiting once TTL expires triggers a single refresh (3 HTTP requests)
		assertTrue(NotificationsListFragment.shouldAutoRefreshOnShown(
				true, false, lastRefresh, lastRefresh+TTL, TTL, false));
	}
}
