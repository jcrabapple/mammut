package org.joinmastodon.android.api.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.api.session.AccountSession.HomeMarkerResolution;
import org.joinmastodon.android.api.session.AccountSession.HomeMarkerResolution.Action;
import org.joinmastodon.android.api.session.AccountSession.HomeMarkerResolution.Result;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class HomeMarkerResolutionTest{

	private static List<String> ids(String... ids){
		return Arrays.asList(ids);
	}

	@Test
	public void isNewerComparesIdsNumerically(){
		assertTrue(HomeMarkerResolution.isNewer("120", "100"));
		assertTrue(HomeMarkerResolution.isNewer("1100", "950"));
		assertTrue(HomeMarkerResolution.isNewer("100", null));
		assertTrue(HomeMarkerResolution.isNewer("100", ""));
		assertFalse(HomeMarkerResolution.isNewer("100", "100"));
		assertFalse(HomeMarkerResolution.isNewer("90", "100"));
		assertFalse(HomeMarkerResolution.isNewer("950", "1100"));
		assertFalse(HomeMarkerResolution.isNewer(null, "100"));
		assertFalse(HomeMarkerResolution.isNewer("", "100"));
		assertFalse(HomeMarkerResolution.isNewer(null, null));
	}

	@Test
	public void newerServerMarkerMatchesExactLoadedPost(){
		Result result=HomeMarkerResolution.resolve("250", "100", ids("300", "250", "200", "100"));
		assertEquals(Action.SCROLL_TO_INDEX, result.action);
		assertEquals(1, result.targetIndex);
		assertEquals("250", result.markerId);
	}

	@Test
	public void newerServerMarkerAtTopOfLoadedWindow(){
		Result result=HomeMarkerResolution.resolve("300", "100", ids("300", "250", "200", "100"));
		assertEquals(Action.SCROLL_TO_INDEX, result.action);
		assertEquals(0, result.targetIndex);
	}

	@Test
	public void newerServerMarkerWhenLocalIsNull(){
		Result result=HomeMarkerResolution.resolve("200", null, ids("300", "250", "200", "100"));
		assertEquals(Action.SCROLL_TO_INDEX, result.action);
		assertEquals(2, result.targetIndex);
	}

	@Test
	public void deletedMarkerPostFallsBackToNearestOlderPost(){
		Result result=HomeMarkerResolution.resolve("225", "100", ids("300", "250", "200", "100"));
		assertEquals(Action.SCROLL_TO_INDEX, result.action);
		assertEquals(2, result.targetIndex);
	}

	@Test
	public void olderOrEqualServerMarkerDoesNotJumpBackward(){
		Result equal=HomeMarkerResolution.resolve("200", "200", ids("300", "250", "200", "100"));
		assertEquals(Action.NONE, equal.action);
		assertEquals(-1, equal.targetIndex);

		Result older=HomeMarkerResolution.resolve("150", "200", ids("300", "250", "200", "150", "100"));
		assertEquals(Action.NONE, older.action);
		assertEquals(-1, older.targetIndex);
	}

	@Test
	public void nullOrEmptyServerMarkerIsNoOp(){
		Result nullMarker=HomeMarkerResolution.resolve(null, "100", ids("300", "200", "100"));
		assertEquals(Action.NONE, nullMarker.action);
		assertEquals(-1, nullMarker.targetIndex);

		Result emptyMarker=HomeMarkerResolution.resolve("", "100", ids("300", "200", "100"));
		assertEquals(Action.NONE, emptyMarker.action);
		assertEquals(-1, emptyMarker.targetIndex);
	}

	@Test
	public void serverMarkerNewerThanCachedWindowSignalsFetch(){
		Result result=HomeMarkerResolution.resolve("500", "100", ids("300", "250", "200", "100"));
		assertEquals(Action.FETCH_MARKER_WINDOW, result.action);
		assertEquals(-1, result.targetIndex);
		assertEquals("500", result.markerId);
	}

	@Test
	public void serverMarkerWithEmptyLoadedListSignalsFetch(){
		Result result=HomeMarkerResolution.resolve("500", "100", Collections.emptyList());
		assertEquals(Action.FETCH_MARKER_WINDOW, result.action);
		assertEquals(-1, result.targetIndex);
	}

	@Test
	public void serverMarkerOlderThanLoadedWindowSignalsFetch(){
		Result result=HomeMarkerResolution.resolve("150", "100", ids("300", "250", "200"));
		assertEquals(Action.FETCH_MARKER_WINDOW, result.action);
		assertEquals(-1, result.targetIndex);
	}

	@Test
	public void differentLengthSnowflakeIdsResolveNumerically(){
		Result exact=HomeMarkerResolution.resolve("1000", "900", ids("1100", "1000", "950", "900"));
		assertEquals(Action.SCROLL_TO_INDEX, exact.action);
		assertEquals(1, exact.targetIndex);

		Result deleted=HomeMarkerResolution.resolve("1050", "900", ids("1100", "950", "900"));
		assertEquals(Action.SCROLL_TO_INDEX, deleted.action);
		assertEquals(1, deleted.targetIndex);
	}

	@Test
	public void markerInsideUnloadedGapSignalsFetchInsteadOfSkippingGap(){
		List<Boolean> hasGapAfter=Arrays.asList(false, true, false);
		Result inGap=HomeMarkerResolution.resolve("200", "50", ids("300", "250", "100"), hasGapAfter);
		assertEquals(Action.FETCH_MARKER_WINDOW, inGap.action);
		assertEquals(-1, inGap.targetIndex);
		assertEquals("200", inGap.markerId);
	}

	@Test
	public void exactMatchAfterGapStillScrollsToIndex(){
		List<Boolean> hasGapAfter=Arrays.asList(false, true, false);
		Result exact=HomeMarkerResolution.resolve("100", "50", ids("300", "250", "100"), hasGapAfter);
		assertEquals(Action.SCROLL_TO_INDEX, exact.action);
		assertEquals(2, exact.targetIndex);
		assertEquals("100", exact.markerId);
	}

	@Test
	public void deletedMarkerWithoutGapStillFallsBackToNearestOlderPost(){
		List<Boolean> hasGapAfter=Arrays.asList(false, false, false);
		Result deleted=HomeMarkerResolution.resolve("200", "50", ids("300", "250", "100"), hasGapAfter);
		assertEquals(Action.SCROLL_TO_INDEX, deleted.action);
		assertEquals(2, deleted.targetIndex);
		assertEquals("200", deleted.markerId);
	}

	@Test
	public void startupTwentyPostPrependWithGapRequestsAnchoredWindowInsteadOfAborting(){
		// Simulates loadNewPosts() prepending 20 posts [125..106] with hasGapAfter=true on 106
		// above cached posts [100..96], while synced marker 103 sits inside the gap.
		List<String> loadedIds=new java.util.ArrayList<>();
		List<Boolean> gaps=new java.util.ArrayList<>();
		for(int id=125; id>=106; id--){
			loadedIds.add(String.valueOf(id));
			gaps.add(id==106);
		}
		for(int id=100; id>=96; id--){
			loadedIds.add(String.valueOf(id));
			gaps.add(false);
		}
		Result resolution=HomeMarkerResolution.resolve("103", "100", loadedIds, gaps);
		assertEquals(Action.FETCH_MARKER_WINDOW, resolution.action);
		assertEquals(-1, resolution.targetIndex);
		assertEquals("103", resolution.markerId);
		assertTrue(HomeMarkerWindowHelper.shouldAttemptFetch(resolution.markerId, null));
		assertFalse(HomeMarkerWindowHelper.shouldAttemptFetch(resolution.markerId, "103"));
	}

	@Test
	public void markerMoreThanFortyPostsBelowTopInsideGapRequestsFetchAndAllowsSingleAttempt(){
		// 20 newest posts [250..231 (gap)] above cached [100..91]; marker 180 is 70 posts below top.
		List<String> loadedIds=new java.util.ArrayList<>();
		List<Boolean> gaps=new java.util.ArrayList<>();
		for(int id=250; id>=231; id--){
			loadedIds.add(String.valueOf(id));
			gaps.add(id==231);
		}
		for(int id=100; id>=91; id--){
			loadedIds.add(String.valueOf(id));
			gaps.add(false);
		}
		Result resolution=HomeMarkerResolution.resolve("180", "100", loadedIds, gaps);
		assertEquals(Action.FETCH_MARKER_WINDOW, resolution.action);
		assertEquals("180", resolution.markerId);
		assertTrue(HomeMarkerWindowHelper.shouldAttemptFetch("180", null));
		assertFalse(HomeMarkerWindowHelper.shouldAttemptFetch("180", "180"));
		// A newer marker ID is still allowed one attempt.
		assertTrue(HomeMarkerWindowHelper.shouldAttemptFetch("190", "180"));
	}
}
