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
}
