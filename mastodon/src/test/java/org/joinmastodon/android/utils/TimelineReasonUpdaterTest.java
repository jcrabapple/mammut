package org.joinmastodon.android.utils;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TimelineReasonUpdaterTest{

	private enum FakeKind{
		HEADER,
		TEXT,
		FOOTER,
		REPLY_LINE,
		FOLLOWED_HASHTAG_LINE
	}

	private static final class FakeDisplayItem{
		final String parentID;
		final FakeKind kind;
		@Nullable
		final String followedHashtagKey;
		@Nullable
		final FakeDisplayItem extra;

		FakeDisplayItem(String parentID, FakeKind kind, @Nullable String followedHashtagKey, @Nullable FakeDisplayItem extra){
			this.parentID=parentID;
			this.kind=kind;
			this.followedHashtagKey=followedHashtagKey;
			this.extra=extra;
		}

		static FakeDisplayItem header(String parentID){
			return new FakeDisplayItem(parentID, FakeKind.HEADER, null, null);
		}

		static FakeDisplayItem text(String parentID){
			return new FakeDisplayItem(parentID, FakeKind.TEXT, null, null);
		}

		static FakeDisplayItem footer(String parentID){
			return new FakeDisplayItem(parentID, FakeKind.FOOTER, null, null);
		}

		static FakeDisplayItem replyLine(String parentID){
			return new FakeDisplayItem(parentID, FakeKind.REPLY_LINE, null, null);
		}

		static FakeDisplayItem hashtagLine(String parentID, String key, @Nullable FakeDisplayItem extra){
			return new FakeDisplayItem(parentID, FakeKind.FOLLOWED_HASHTAG_LINE, key, extra);
		}

		@Override
		public boolean equals(Object o){
			if(this==o)
				return true;
			if(!(o instanceof FakeDisplayItem other))
				return false;
			return Objects.equals(parentID, other.parentID)
					&& kind==other.kind
					&& Objects.equals(followedHashtagKey, other.followedHashtagKey)
					&& Objects.equals(extra, other.extra);
		}

		@Override
		public int hashCode(){
			return Objects.hash(parentID, kind, followedHashtagKey, extra);
		}

		@Override
		public String toString(){
			return kind+"("+parentID+(followedHashtagKey!=null ? ","+followedHashtagKey : "")+(extra!=null ? ",extra="+extra : "")+")";
		}
	}

	private static final TimelineReasonUpdater.DisplayItemBridge<FakeDisplayItem> FAKE_BRIDGE=new TimelineReasonUpdater.DisplayItemBridge<>(){
		@Override
		public String getParentID(@NonNull FakeDisplayItem item){
			return item.parentID;
		}

		@Override
		public boolean isFollowedHashtagLine(@NonNull FakeDisplayItem item){
			return item.kind==FakeKind.FOLLOWED_HASHTAG_LINE;
		}

		@Override
		public String getFollowedHashtagKey(@NonNull FakeDisplayItem item){
			return item.followedHashtagKey;
		}

		@Override
		public FakeDisplayItem getExtra(@NonNull FakeDisplayItem followedHashtagLine){
			return followedHashtagLine.extra;
		}

		@Override
		public boolean canWrapAsExtra(@NonNull FakeDisplayItem item){
			return item.kind==FakeKind.REPLY_LINE;
		}

		@Override
		public FakeDisplayItem buildFollowedHashtagLine(@NonNull String parentID, @NonNull List<String> matchedTags, @Nullable FakeDisplayItem extra){
			String summary=TimelineReasonResolver.formatFollowedHashtagsSummary(matchedTags);
			return FakeDisplayItem.hashtagLine(parentID, summary, extra);
		}
	};

	private static Status makeStatus(String statusID, String authorID, String... tagNames){
		Status s=new Status();
		s.id=statusID;
		Account a=new Account();
		a.id=authorID;
		s.account=a;
		s.tags=new ArrayList<>();
		for(String name:tagNames){
			Hashtag h=new Hashtag();
			h.name=name;
			s.tags.add(h);
		}
		return s;
	}

	private static Relationship makeRelationship(String accountID, boolean following){
		Relationship r=new Relationship();
		r.id=accountID;
		r.following=following;
		return r;
	}

	/**
	 * Reference implementation of the original legacy algorithm (linear getStatusByID scan
	 * and per-row ArrayList.add/remove) for differential verification and benchmarking.
	 */
	private static List<TimelineReasonUpdater.AdapterOp> legacyUpdateTimelineReasonIndicators(
			List<FakeDisplayItem> displayItems,
			List<Status> data,
			List<Status> preloadedData,
			String selfID,
			Map<String, Relationship> relationships,
			Set<String> followedHashtags){
		List<TimelineReasonUpdater.AdapterOp> ops=new ArrayList<>();
		int i=0;
		while(i<displayItems.size()){
			String parentID=displayItems.get(i).parentID;
			int start=i;
			while(i<displayItems.size() && Objects.equals(displayItems.get(i).parentID, parentID)){
				i++;
			}
			Status s=legacyGetStatusByID(data, preloadedData, parentID);
			if(s==null)
				continue;
			List<String> matchedTags=TimelineReasonResolver.findFollowedHashtagsForHomePost(
					s, selfID, s.account!=null ? relationships.get(s.account.id) : null, followedHashtags);
			String desiredKey=matchedTags.isEmpty() ? null : TimelineReasonResolver.formatFollowedHashtagsSummary(matchedTags);
			FakeDisplayItem first=displayItems.get(start);
			if(first.kind==FakeKind.FOLLOWED_HASHTAG_LINE){
				if(Objects.equals(first.followedHashtagKey, desiredKey))
					continue;
				if(desiredKey==null){
					if(first.extra!=null){
						displayItems.set(start, first.extra);
						ops.add(TimelineReasonUpdater.AdapterOp.changed(start));
					}else{
						displayItems.remove(start);
						ops.add(TimelineReasonUpdater.AdapterOp.removed(start));
						i--;
					}
				}else{
					FakeDisplayItem replacement=FakeDisplayItem.hashtagLine(s.id, desiredKey, first.extra);
					displayItems.set(start, replacement);
					ops.add(TimelineReasonUpdater.AdapterOp.changed(start));
				}
			}else if(desiredKey!=null){
				if(first.kind==FakeKind.REPLY_LINE){
					FakeDisplayItem hashtagLine=FakeDisplayItem.hashtagLine(s.id, desiredKey, first);
					displayItems.set(start, hashtagLine);
					ops.add(TimelineReasonUpdater.AdapterOp.changed(start));
				}else{
					FakeDisplayItem hashtagLine=FakeDisplayItem.hashtagLine(s.id, desiredKey, null);
					displayItems.add(start, hashtagLine);
					ops.add(TimelineReasonUpdater.AdapterOp.inserted(start));
					i++;
				}
			}
		}
		return ops;
	}

	@Nullable
	private static Status legacyGetStatusByID(List<Status> data, List<Status> preloadedData, String id){
		for(Status s:data){
			if(s.id.equals(id))
				return s;
		}
		for(Status s:preloadedData){
			if(s.id.equals(id))
				return s;
		}
		return null;
	}

	@Test
	public void indexStatusesPrefersDataOverPreloadedDataAndFirstOccurrence(){
		Status dataFirst=makeStatus("s-1", "a-1", "DataFirst");
		Status dataDup=makeStatus("s-1", "a-dup", "DataDup");
		Status preloadedShadowed=makeStatus("s-1", "a-pre", "PreloadedShadowed");
		Status preloadedOnlyFirst=makeStatus("s-2", "a-2", "PreloadedFirst");
		Status preloadedOnlyDup=makeStatus("s-2", "a-2-dup", "PreloadedDup");

		Map<String, Status> index=TimelineReasonUpdater.indexStatuses(
				List.of(dataFirst, dataDup),
				List.of(preloadedShadowed, preloadedOnlyFirst, preloadedOnlyDup));

		assertEquals(2, index.size());
		assertSame(dataFirst, index.get("s-1"));
		assertSame(preloadedOnlyFirst, index.get("s-2"));
	}

	@Test
	public void verifiesAllFiveIndicatorTransitions(){
		Status sInsert=makeStatus("s-insert", "a-1", "Photography");
		Status sWrap=makeStatus("s-wrap", "a-2", "Linux");
		Status sUpdateKey=makeStatus("s-update", "a-3", "Photography", "Linux");
		Status sUnwrap=makeStatus("s-unwrap", "a-4", "Photography");
		Status sRemove=makeStatus("s-remove", "a-5", "Photography");

		List<Status> data=List.of(sInsert, sWrap, sUpdateKey, sUnwrap, sRemove);
		Map<String, Status> index=TimelineReasonUpdater.indexStatuses(data, Collections.emptyList());

		Map<String, Relationship> rels=new HashMap<>();
		rels.put("a-1", makeRelationship("a-1", false));
		rels.put("a-2", makeRelationship("a-2", false));
		rels.put("a-3", makeRelationship("a-3", false));
		rels.put("a-4", makeRelationship("a-4", true));  // now followed -> unwrap extra
		rels.put("a-5", makeRelationship("a-5", true));  // now followed -> remove row

		Set<String> followedTags=Set.of("photography", "linux");

		FakeDisplayItem wrapReply=FakeDisplayItem.replyLine("s-wrap");
		FakeDisplayItem updateReply=FakeDisplayItem.replyLine("s-update");
		FakeDisplayItem unwrapReply=FakeDisplayItem.replyLine("s-unwrap");

		ArrayList<FakeDisplayItem> items=new ArrayList<>(List.of(
				// 1. Insert before header (idx 0..1)
				FakeDisplayItem.header("s-insert"),
				FakeDisplayItem.text("s-insert"),
				// 2. Wrap existing reply line in place (orig idx 2..3 -> post-edit idx 3)
				wrapReply,
				FakeDisplayItem.header("s-wrap"),
				// 3. Update existing hashtag line key while preserving extra (orig idx 4..5 -> post-edit idx 5)
				FakeDisplayItem.hashtagLine("s-update", "#Photography", updateReply),
				FakeDisplayItem.header("s-update"),
				// 4. Unwrap existing hashtag line back to extra (orig idx 6..7 -> post-edit idx 7)
				FakeDisplayItem.hashtagLine("s-unwrap", "#Photography", unwrapReply),
				FakeDisplayItem.header("s-unwrap"),
				// 5. Remove existing hashtag line with no extra (orig idx 8..9 -> post-edit idx 9)
				FakeDisplayItem.hashtagLine("s-remove", "#Photography", null),
				FakeDisplayItem.header("s-remove")
		));

		ArrayList<FakeDisplayItem> legacyItems=new ArrayList<>(items);

		List<TimelineReasonUpdater.AdapterOp> ops=TimelineReasonUpdater.reconcileDisplayItems(
				items, index, "self-0", rels, followedTags, null, FAKE_BRIDGE);
		List<TimelineReasonUpdater.AdapterOp> legacyOps=legacyUpdateTimelineReasonIndicators(
				legacyItems, data, Collections.emptyList(), "self-0", rels, followedTags);

		assertEquals(List.of(
				TimelineReasonUpdater.AdapterOp.inserted(0),
				TimelineReasonUpdater.AdapterOp.changed(3),
				TimelineReasonUpdater.AdapterOp.changed(5),
				TimelineReasonUpdater.AdapterOp.changed(7),
				TimelineReasonUpdater.AdapterOp.removed(9)
		), ops);
		assertEquals(legacyOps, ops);
		assertEquals(legacyItems, items);

		// Verify exact resulting items for all 5 transitions
		assertEquals(FakeDisplayItem.hashtagLine("s-insert", "#Photography", null), items.get(0));
		assertEquals(FakeDisplayItem.header("s-insert"), items.get(1));
		assertEquals(FakeDisplayItem.hashtagLine("s-wrap", "#Linux", wrapReply), items.get(3));
		assertEquals(FakeDisplayItem.hashtagLine("s-update", "#Photography, #Linux", updateReply), items.get(5));
		assertSame(unwrapReply, items.get(7));
		assertEquals(FakeDisplayItem.header("s-remove"), items.get(9));
		assertEquals(10, items.size());
	}

	@Test
	public void preservesEarlierInPlaceChangesWhenLazyCopyStartsOnLaterStructuralEdit(){
		Status sChangeFirst=makeStatus("s-0", "a-0", "Photography");
		Status sUnchanged=makeStatus("s-1", "a-1", "Other");
		Status sRemoveMid=makeStatus("s-2", "a-2", "Photography");
		Status sInsertLate=makeStatus("s-3", "a-3", "Linux");
		Status sChangeLast=makeStatus("s-4", "a-4", "Linux");

		List<Status> data=List.of(sChangeFirst, sUnchanged, sRemoveMid, sInsertLate, sChangeLast);
		Map<String, Status> index=TimelineReasonUpdater.indexStatuses(data, Collections.emptyList());

		Map<String, Relationship> rels=new HashMap<>();
		rels.put("a-0", makeRelationship("a-0", false));
		rels.put("a-1", makeRelationship("a-1", false));
		rels.put("a-2", makeRelationship("a-2", true));
		rels.put("a-3", makeRelationship("a-3", false));
		rels.put("a-4", makeRelationship("a-4", false));

		Set<String> followedTags=Set.of("photography", "linux");

		FakeDisplayItem reply0=FakeDisplayItem.replyLine("s-0");
		FakeDisplayItem reply4=FakeDisplayItem.replyLine("s-4");

		ArrayList<FakeDisplayItem> items=new ArrayList<>(List.of(
				// s-0: in-place change BEFORE any structural edit (idx 0)
				reply0,
				FakeDisplayItem.header("s-0"),
				// s-1: unchanged (idx 2..3)
				FakeDisplayItem.header("s-1"),
				FakeDisplayItem.text("s-1"),
				// s-2: first structural edit -> REMOVE (idx 4)
				FakeDisplayItem.hashtagLine("s-2", "#Photography", null),
				FakeDisplayItem.header("s-2"),
				// s-3: second structural edit -> INSERT (orig idx 6, post-edit idx 5)
				FakeDisplayItem.header("s-3"),
				FakeDisplayItem.text("s-3"),
				// s-4: in-place change AFTER structural edits (orig idx 8, post-edit idx 8)
				reply4,
				FakeDisplayItem.header("s-4")
		));

		ArrayList<FakeDisplayItem> legacyItems=new ArrayList<>(items);

		List<TimelineReasonUpdater.AdapterOp> ops=TimelineReasonUpdater.reconcileDisplayItems(
				items, index, "self-0", rels, followedTags, null, FAKE_BRIDGE);
		List<TimelineReasonUpdater.AdapterOp> legacyOps=legacyUpdateTimelineReasonIndicators(
				legacyItems, data, Collections.emptyList(), "self-0", rels, followedTags);

		assertEquals(List.of(
				TimelineReasonUpdater.AdapterOp.changed(0),
				TimelineReasonUpdater.AdapterOp.removed(4),
				TimelineReasonUpdater.AdapterOp.inserted(5),
				TimelineReasonUpdater.AdapterOp.changed(8)
		), ops);
		assertEquals(legacyOps, ops);
		assertEquals(legacyItems, items);
	}

	@Test
	public void scopesUpdatesToUpdatedAccountIDsAndExitsEarlyWhenEmpty(){
		Status s1=makeStatus("s-1", "a-1", "Photography");
		Status s2=makeStatus("s-2", "a-2", "Photography");
		Map<String, Status> index=TimelineReasonUpdater.indexStatuses(List.of(s1, s2), Collections.emptyList());

		Map<String, Relationship> rels=new HashMap<>();
		rels.put("a-1", makeRelationship("a-1", false));
		rels.put("a-2", makeRelationship("a-2", false));

		Set<String> followedTags=Set.of("photography");

		ArrayList<FakeDisplayItem> items=new ArrayList<>(List.of(
				FakeDisplayItem.header("s-1"),
				FakeDisplayItem.text("s-1"),
				FakeDisplayItem.header("s-2"),
				FakeDisplayItem.text("s-2")
		));

		// Empty updatedAccountIDs must exit immediately without scanning displayItems
		AtomicInteger parentIdReads=new AtomicInteger();
		TimelineReasonUpdater.DisplayItemBridge<FakeDisplayItem> countingBridge=new TimelineReasonUpdater.DisplayItemBridge<>(){
			@Override
			public String getParentID(@NonNull FakeDisplayItem item){
				parentIdReads.incrementAndGet();
				return FAKE_BRIDGE.getParentID(item);
			}

			@Override
			public boolean isFollowedHashtagLine(@NonNull FakeDisplayItem item){
				return FAKE_BRIDGE.isFollowedHashtagLine(item);
			}

			@Override
			public String getFollowedHashtagKey(@NonNull FakeDisplayItem item){
				return FAKE_BRIDGE.getFollowedHashtagKey(item);
			}

			@Override
			public FakeDisplayItem getExtra(@NonNull FakeDisplayItem followedHashtagLine){
				return FAKE_BRIDGE.getExtra(followedHashtagLine);
			}

			@Override
			public boolean canWrapAsExtra(@NonNull FakeDisplayItem item){
				return FAKE_BRIDGE.canWrapAsExtra(item);
			}

			@Override
			public FakeDisplayItem buildFollowedHashtagLine(@NonNull String parentID, @NonNull List<String> matchedTags, @Nullable FakeDisplayItem extra){
				return FAKE_BRIDGE.buildFollowedHashtagLine(parentID, matchedTags, extra);
			}
		};

		List<TimelineReasonUpdater.AdapterOp> emptyOps=TimelineReasonUpdater.reconcileDisplayItems(
				items, index, "self-0", rels, followedTags, Collections.emptySet(), countingBridge);
		assertTrue(emptyOps.isEmpty());
		assertEquals(0, parentIdReads.get());

		// Scoped to a-2 only: s-1 must be skipped, s-2 gets its indicator inserted at index 2
		List<TimelineReasonUpdater.AdapterOp> scopedOps=TimelineReasonUpdater.reconcileDisplayItems(
				items, index, "self-0", rels, followedTags, Collections.singleton("a-2"), FAKE_BRIDGE);
		assertEquals(List.of(TimelineReasonUpdater.AdapterOp.inserted(2)), scopedOps);
		assertEquals(FakeDisplayItem.header("s-1"), items.get(0));
		assertEquals(FakeDisplayItem.hashtagLine("s-2", "#Photography", null), items.get(2));

		// Full pass (null) picks up s-1 at index 0 and leaves s-2 unchanged
		List<TimelineReasonUpdater.AdapterOp> fullOps=TimelineReasonUpdater.reconcileDisplayItems(
				items, index, "self-0", rels, followedTags, null, FAKE_BRIDGE);
		assertEquals(List.of(TimelineReasonUpdater.AdapterOp.inserted(0)), fullOps);
		assertEquals(FakeDisplayItem.hashtagLine("s-1", "#Photography", null), items.get(0));
	}

	@Test
	public void coalescesDeferredUpdatesAndClearsOnReset(){
		TimelineReasonUpdater.PendingUpdateBatch batch=new TimelineReasonUpdater.PendingUpdateBatch();
		assertFalse(batch.hasPending());

		// Empty set does not schedule
		assertFalse(batch.recordDeferred(Collections.emptySet()));
		assertFalse(batch.hasPending());

		// First scoped batch schedules; second coalesces without rescheduling
		assertTrue(batch.recordDeferred(Set.of("a-1", "a-2")));
		assertFalse(batch.recordDeferred(Set.of("a-2", "a-3")));
		assertTrue(batch.hasPending());

		Set<String> consumed=batch.consumePending();
		assertEquals(Set.of("a-1", "a-2", "a-3"), consumed);
		assertFalse(batch.hasPending());

		// Scoped batch followed by full pass (null) promotes to full pass
		assertTrue(batch.recordDeferred(Set.of("a-4")));
		assertFalse(batch.recordDeferred(null));
		assertFalse(batch.recordDeferred(Set.of("a-5")));
		assertTrue(batch.hasPending());
		assertNull(batch.consumePending());
		assertFalse(batch.hasPending());

		// clear() discards pending state and allows rescheduling afterwards
		assertTrue(batch.recordDeferred(Set.of("a-6")));
		batch.clear();
		assertFalse(batch.hasPending());
		assertTrue(batch.recordDeferred(Set.of("a-7")));
		assertEquals(Set.of("a-7"), batch.consumePending());
	}

	@Test
	public void scalingBenchmarkShowsLinearScalingAcross40AccountBatches(){
		int[] sizes={200, 1000, 2000};
		long legacy2000Ns=0;
		long indexed2000Ns=0;

		// Warm up JIT
		for(int w=0;w<3;w++){
			runBenchmarkPair(400);
		}

		for(int n:sizes){
			long[] pair=runBenchmarkPair(n);
			int batches=(n+39)/40;
			double legacyMs=pair[0]/1_000_000.0;
			double indexedMs=pair[1]/1_000_000.0;
			double legacyPerBatchMs=legacyMs/batches;
			double indexedPerBatchMs=indexedMs/batches;
			double speedup=pair[1]>0 ? (double) pair[0]/pair[1] : 0.0;
			System.out.printf(
					"BENCHMARK TimelineReasonUpdater N=%d (%d batches of 40): legacy=%.3f ms (%.3f ms/batch), indexed=%.3f ms (%.3f ms/batch), speedup=%.1fx%n",
					n, batches, legacyMs, legacyPerBatchMs, indexedMs, indexedPerBatchMs, speedup);
			if(n==2000){
				legacy2000Ns=pair[0];
				indexed2000Ns=pair[1];
			}
		}

		assertTrue("Expected indexed linear updater to outperform legacy O(N^2 + D^2) at N=2000",
				indexed2000Ns<legacy2000Ns);
	}

	private static long[] runBenchmarkPair(int statusCount){
		final int batchSize=40;
		Set<String> followedTags=Set.of("photography", "linux");
		List<Status> data=new ArrayList<>(statusCount);
		ArrayList<FakeDisplayItem> legacyItems=new ArrayList<>(statusCount*3);
		ArrayList<FakeDisplayItem> indexedItems=new ArrayList<>(statusCount*3);

		for(int i=0;i<statusCount;i++){
			String statusID="s-"+i;
			String authorID="a-"+i;
			// Every 2nd post matches a followed hashtag so structural inserts exercise ArrayList shifts
			Status s=(i%2==0)
					? makeStatus(statusID, authorID, "Photography")
					: makeStatus(statusID, authorID, "General");
			data.add(s);
			FakeDisplayItem h=FakeDisplayItem.header(statusID);
			FakeDisplayItem t=FakeDisplayItem.text(statusID);
			FakeDisplayItem f=FakeDisplayItem.footer(statusID);
			legacyItems.add(h);
			legacyItems.add(t);
			legacyItems.add(f);
			indexedItems.add(h);
			indexedItems.add(t);
			indexedItems.add(f);
		}

		// Legacy: unscoped full pass after every 40-account batch
		Map<String, Relationship> legacyRels=new HashMap<>(statusCount);
		long legacyStart=System.nanoTime();
		for(int start=0;start<statusCount;start+=batchSize){
			int end=Math.min(statusCount, start+batchSize);
			for(int j=start;j<end;j++){
				String authorID="a-"+j;
				legacyRels.put(authorID, makeRelationship(authorID, false));
			}
			legacyUpdateTimelineReasonIndicators(
					legacyItems, data, Collections.emptyList(), "self-0", legacyRels, followedTags);
		}
		long legacyElapsed=System.nanoTime()-legacyStart;

		// New: indexed + scoped single-pass reconciliation after every 40-account batch
		Map<String, Relationship> indexedRels=new HashMap<>(statusCount);
		long indexedStart=System.nanoTime();
		for(int start=0;start<statusCount;start+=batchSize){
			int end=Math.min(statusCount, start+batchSize);
			Set<String> batchIDs=new HashSet<>(end-start);
			for(int j=start;j<end;j++){
				String authorID="a-"+j;
				indexedRels.put(authorID, makeRelationship(authorID, false));
				batchIDs.add(authorID);
			}
			Map<String, Status> index=TimelineReasonUpdater.indexStatuses(data, Collections.emptyList());
			TimelineReasonUpdater.reconcileDisplayItems(
					indexedItems, index, "self-0", indexedRels, followedTags, batchIDs, FAKE_BRIDGE);
		}
		long indexedElapsed=System.nanoTime()-indexedStart;

		assertEquals(legacyItems, indexedItems);
		return new long[]{legacyElapsed, indexedElapsed};
	}
}
