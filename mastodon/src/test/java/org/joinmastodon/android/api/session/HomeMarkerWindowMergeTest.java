package org.joinmastodon.android.api.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.api.session.AccountSession.HomeMarkerResolution;
import org.joinmastodon.android.api.session.AccountSession.HomeMarkerResolution.Action;
import org.joinmastodon.android.api.session.AccountSession.HomeMarkerResolution.Result;
import org.joinmastodon.android.api.session.HomeMarkerWindowHelper.MergeResult;
import org.joinmastodon.android.api.session.HomeMarkerWindowHelper.PageParams;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class HomeMarkerWindowMergeTest{

	private static Status status(String id){
		return status(id, false);
	}

	private static Status status(String id, boolean hasGapAfter){
		Status s=new Status();
		s.id=id;
		s.hasGapAfter=hasGapAfter;
		return s;
	}

	private static List<Status> rangeDesc(int fromInclusive, int toInclusive){
		List<Status> list=new ArrayList<>();
		for(int id=fromInclusive; id>=toInclusive; id--){
			list.add(status(String.valueOf(id)));
		}
		return list;
	}

	private static List<String> idsOf(List<Status> statuses){
		return statuses.stream().map(s->s.id).collect(Collectors.toList());
	}

	private static List<Boolean> gapsOf(List<Status> statuses){
		return statuses.stream().map(s->s.hasGapAfter).collect(Collectors.toList());
	}

	@Test
	public void anchoredRequestParamsUseMinIdThenMaxIdFromOldestNewerPost(){
		PageParams newerParams=HomeMarkerWindowHelper.buildNewerPageParams("180");
		assertNull(newerParams.maxID);
		assertEquals("180", newerParams.minID);
		assertEquals(HomeMarkerWindowHelper.ANCHORED_HALF_WINDOW_LIMIT, newerParams.limit);
		assertNull(newerParams.sinceID);

		List<Status> newerPage=rangeDesc(200, 181);
		PageParams olderParams=HomeMarkerWindowHelper.buildOlderPageParams(newerPage);
		assertEquals("181", olderParams.maxID);
		assertNull(olderParams.minID);
		assertEquals(HomeMarkerWindowHelper.ANCHORED_HALF_WINDOW_LIMIT, olderParams.limit);
		assertNull(olderParams.sinceID);
	}

	@Test
	public void anchoredRequestParamsFallbackToLatestWindowWhenNoNewerPostsExist(){
		PageParams olderParams=HomeMarkerWindowHelper.buildOlderPageParams(Collections.emptyList());
		assertNull(olderParams.maxID);
		assertNull(olderParams.minID);
		assertEquals(HomeMarkerWindowHelper.FALLBACK_FULL_WINDOW_LIMIT, olderParams.limit);
		assertNull(olderParams.sinceID);
	}

	@Test
	public void startupTwentyFiveNewPostsClosesBothGapsAndRestoresMarker(){
		// Cached [100..91], startup loadNewPosts prepends [125..106] with gap after 106.
		List<Status> existing=new ArrayList<>();
		existing.addAll(rangeDesc(125, 106));
		existing.get(existing.size()-1).hasGapAfter=true; // 106 hasGapAfter=true
		existing.addAll(rangeDesc(100, 91));

		// Anchored fetch around marker 103: newer=[123..104], older=[103..84]
		List<Status> rawWindow=HomeMarkerWindowHelper.combineRawWindow(rangeDesc(123, 104), rangeDesc(103, 84));
		MergeResult merge=HomeMarkerWindowHelper.mergeWindow(existing, rawWindow, rawWindow);

		// Chronological 125..84 with no duplicates and no remaining gaps.
		assertEquals(idsOf(rangeDesc(125, 84)), idsOf(merge.merged));
		for(Status s:merge.merged){
			assertFalse("Expected no gap after "+s.id, s.hasGapAfter);
		}

		// 106 had its gap cleared so it must be in changedForCache along with newly added posts.
		Set<String> cachedIds=merge.changedForCache.stream().map(s->s.id).collect(Collectors.toSet());
		assertTrue(cachedIds.contains("106"));
		assertTrue(cachedIds.contains("103"));
		assertTrue(cachedIds.contains("105"));

		// Resolution lands directly on 103 (below index 0 -> new-posts button shown when pref enabled).
		Result res=HomeMarkerResolution.resolve("103", "100", idsOf(merge.merged), gapsOf(merge.merged));
		assertEquals(Action.SCROLL_TO_INDEX, res.action);
		assertEquals(22, res.targetIndex);
		assertTrue(HomeMarkerWindowHelper.shouldShowNewPostsButton(res.targetIndex, true));
		assertFalse(HomeMarkerWindowHelper.shouldShowNewPostsButton(res.targetIndex, false));
	}

	@Test
	public void moreThanFortyNewPostsInsertsAnchoredWindowInsideGapWithIntactBoundaries(){
		// Cached [100..91], startup prepends [250..231 (gap)]. Marker is 180 (70 posts below top).
		List<Status> existing=new ArrayList<>();
		existing.addAll(rangeDesc(250, 231));
		existing.get(existing.size()-1).hasGapAfter=true; // 231 hasGapAfter=true
		existing.addAll(rangeDesc(100, 91));

		// Anchored fetch around 180: newer=[200..181], older=[180..161]
		List<Status> rawWindow=HomeMarkerWindowHelper.combineRawWindow(rangeDesc(200, 181), rangeDesc(180, 161));
		MergeResult merge=HomeMarkerWindowHelper.mergeWindow(existing, rawWindow, rawWindow);

		// Expected order: [250..231 (gap), 200..161 (gap), 100..91]
		List<String> expectedIds=new ArrayList<>();
		expectedIds.addAll(idsOf(rangeDesc(250, 231)));
		expectedIds.addAll(idsOf(rangeDesc(200, 161)));
		expectedIds.addAll(idsOf(rangeDesc(100, 91)));
		assertEquals(expectedIds, idsOf(merge.merged));

		for(Status s:merge.merged){
			boolean expectedGap="231".equals(s.id) || "161".equals(s.id);
			assertEquals("Gap mismatch on "+s.id, expectedGap, s.hasGapAfter);
		}

		// Resolution lands directly on 180!
		Result res=HomeMarkerResolution.resolve("180", "100", idsOf(merge.merged), gapsOf(merge.merged));
		assertEquals(Action.SCROLL_TO_INDEX, res.action);
		assertEquals("180", merge.merged.get(res.targetIndex).id);
		assertTrue(res.targetIndex>0);
		assertTrue(HomeMarkerWindowHelper.shouldShowNewPostsButton(res.targetIndex, true));
	}

	@Test
	public void partialIntersectionClearsOnlyIntersectedGapBoundary(){
		// Existing: [250, 231 (gap), 100]
		// Case 1: Window [235..195] intersects top (231) but not bottom (100).
		List<Status> existingTop=Arrays.asList(status("250"), status("231", true), status("100"));
		List<Status> topWindow=rangeDesc(235, 195);
		MergeResult topMerge=HomeMarkerWindowHelper.mergeWindow(existingTop, topWindow, topWindow);
		for(Status s:topMerge.merged){
			boolean expectedGap="195".equals(s.id);
			assertEquals("Top-intersect gap mismatch on "+s.id, expectedGap, s.hasGapAfter);
		}

		// Case 2: Window [120..98] intersects bottom (100) but not top (231).
		List<Status> existingBottom=Arrays.asList(status("250"), status("231", true), status("100"));
		List<Status> bottomWindow=rangeDesc(120, 98);
		MergeResult bottomMerge=HomeMarkerWindowHelper.mergeWindow(existingBottom, bottomWindow, bottomWindow);
		for(Status s:bottomMerge.merged){
			boolean expectedGap="231".equals(s.id);
			assertEquals("Bottom-intersect gap mismatch on "+s.id, expectedGap, s.hasGapAfter);
		}
	}

	@Test
	public void deletedOrFilteredMarkerResolvesToNearestOlderSurvivingPost(){
		// Existing: [250..231 (gap), 100..91]. Marker 180 was deleted or filtered out.
		List<Status> existing=new ArrayList<>();
		existing.addAll(rangeDesc(250, 231));
		existing.get(existing.size()-1).hasGapAfter=true;
		existing.addAll(rangeDesc(100, 91));

		// Raw window has newer=[200..181] and older=[180..161], then FilterContext.HOME removes 180.
		List<Status> rawWindow=HomeMarkerWindowHelper.combineRawWindow(rangeDesc(200, 181), rangeDesc(180, 161));
		List<Status> filteredWindow=new ArrayList<>(rawWindow);
		filteredWindow.removeIf(s->"180".equals(s.id));

		MergeResult merge=HomeMarkerWindowHelper.mergeWindow(existing, rawWindow, filteredWindow);
		// 181 must NOT have a gap after it because 180 was filtered within the contiguous window.
		Status post181=merge.merged.stream().filter(s->"181".equals(s.id)).findFirst().orElseThrow();
		assertFalse(post181.hasGapAfter);

		Result res=HomeMarkerResolution.resolve("180", "100", idsOf(merge.merged), gapsOf(merge.merged));
		assertEquals(Action.SCROLL_TO_INDEX, res.action);
		assertEquals("179", merge.merged.get(res.targetIndex).id);
	}

	@Test
	public void prependingWindowAboveExistingWithoutIntersectionAddsGapAtWindowBottom(){
		// loadNewPosts disabled: cached [100..91], marker 180 (>40 posts newer).
		List<Status> existing=rangeDesc(100, 91);
		List<Status> rawWindow=HomeMarkerWindowHelper.combineRawWindow(rangeDesc(200, 181), rangeDesc(180, 161));
		MergeResult merge=HomeMarkerWindowHelper.mergeWindow(existing, rawWindow, rawWindow);

		for(Status s:merge.merged){
			boolean expectedGap="161".equals(s.id);
			assertEquals("Gap mismatch on "+s.id, expectedGap, s.hasGapAfter);
		}

		Result res=HomeMarkerResolution.resolve("180", "100", idsOf(merge.merged), gapsOf(merge.merged));
		assertEquals(Action.SCROLL_TO_INDEX, res.action);
		assertEquals(20, res.targetIndex);
		assertEquals("180", merge.merged.get(res.targetIndex).id);
	}

	@Test
	public void appendingWindowBelowExistingWithoutIntersectionAddsGapAfterOldestExisting(){
		// Existing has only newest [300..281] (no gap on 281). Marker is 200.
		List<Status> existing=rangeDesc(300, 281);
		List<Status> rawWindow=HomeMarkerWindowHelper.combineRawWindow(rangeDesc(220, 201), rangeDesc(200, 181));
		MergeResult merge=HomeMarkerWindowHelper.mergeWindow(existing, rawWindow, rawWindow);

		for(Status s:merge.merged){
			boolean expectedGap="281".equals(s.id);
			assertEquals("Gap mismatch on "+s.id, expectedGap, s.hasGapAfter);
		}
		// 281 changed from hasGapAfter=false to true -> must be persisted to SQLite cache.
		Set<String> cachedIds=merge.changedForCache.stream().map(s->s.id).collect(Collectors.toSet());
		assertTrue(cachedIds.contains("281"));
		// Last post 181 must never have hasGapAfter=true.
		assertFalse(merge.merged.get(merge.merged.size()-1).hasGapAfter);
	}

	@Test
	public void singleAttemptRetryGuardAndNewPostsButtonPolicy(){
		assertFalse(HomeMarkerWindowHelper.shouldAttemptFetch(null, null));
		assertFalse(HomeMarkerWindowHelper.shouldAttemptFetch("", null));
		assertTrue(HomeMarkerWindowHelper.shouldAttemptFetch("180", null));
		assertFalse(HomeMarkerWindowHelper.shouldAttemptFetch("180", "180"));
		assertTrue(HomeMarkerWindowHelper.shouldAttemptFetch("190", "180"));

		assertFalse(HomeMarkerWindowHelper.shouldShowNewPostsButton(0, true));
		assertFalse(HomeMarkerWindowHelper.shouldShowNewPostsButton(0, false));
		assertTrue(HomeMarkerWindowHelper.shouldShowNewPostsButton(1, true));
		assertFalse(HomeMarkerWindowHelper.shouldShowNewPostsButton(1, false));
	}
}
