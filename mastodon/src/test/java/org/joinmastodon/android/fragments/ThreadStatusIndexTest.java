package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.ThreadFragment.ActiveStatusIndex;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.AlternatingPostParityTracker;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.PostBlockCache;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ThreadStatusIndexTest{
	private static Status fakeStatus(String id, String inReplyToId){
		Status s=Status.ofFake(id, "body "+id, Instant.now());
		s.inReplyToId=inReplyToId;
		return s;
	}

	private static Status linearLookup(List<Status> data, List<Status> preloadedData, String id){
		if(id==null)
			return null;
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
	public void activeStatusIndexMatchesLinearLookupSemanticsAcrossDataAndPreloadedData(){
		Status s1=fakeStatus("1", null);
		Status s2=fakeStatus("2", "1");
		Status s2Preloaded=fakeStatus("2", "999");
		Status s3Preloaded=fakeStatus("3", "2");

		List<Status> data=new ArrayList<>(List.of(s1, s2));
		List<Status> preloaded=new ArrayList<>(List.of(s2Preloaded, s3Preloaded));

		ActiveStatusIndex index=new ActiveStatusIndex();
		index.rebuild(data, preloaded);

		assertEquals(3, index.size());
		assertSame(linearLookup(data, preloaded, "1"), index.get("1"));
		// data takes precedence over preloadedData on duplicate ID
		assertSame(s2, index.get("2"));
		assertSame(linearLookup(data, preloaded, "2"), index.get("2"));
		assertSame(s3Preloaded, index.get("3"));
		assertNull(index.get("missing"));
		assertNull(index.get(null));
	}

	@Test
	public void activeStatusIndexDoesNotLeakDeletedOrKnownOnlyStatuses(){
		Status parent=fakeStatus("p1", null);
		Status reply=fakeStatus("r1", "p1");
		Status foreignCached=fakeStatus("foreign", null);

		HashMap<String, Status> knownStatuses=new HashMap<>();
		knownStatuses.put(parent.id, parent);
		knownStatuses.put(reply.id, reply);
		knownStatuses.put(foreignCached.id, foreignCached);

		ActiveStatusIndex index=new ActiveStatusIndex();
		index.put(parent);
		index.put(reply);

		// Foreign status in knownStatuses is not present in active thread index
		assertNull(index.get(foreignCached.id));

		// Deleting parent removes it from active index even though knownStatuses still holds it
		index.remove(parent);
		assertNull(index.get(parent.id));
		assertSame(reply, index.get(reply.id));
		assertSame(parent, knownStatuses.get(parent.id));

		index.clear();
		assertEquals(0, index.size());
		assertNull(index.get(reply.id));
	}

	@Test
	public void activeStatusIndexPutAllAndRebuildReflectUpdates(){
		Status main=fakeStatus("main", null);
		Status anc1=fakeStatus("anc1", null);
		Status anc2=fakeStatus("anc2", "anc1");
		Status desc1=fakeStatus("desc1", "main");

		ActiveStatusIndex index=new ActiveStatusIndex();
		index.put(main);
		index.putAll(List.of(desc1));
		index.putAll(List.of(anc1, anc2));

		assertEquals(4, index.size());
		assertSame(anc1, index.get("anc1"));
		assertSame(anc2, index.get("anc2"));
		assertSame(main, index.get("main"));
		assertSame(desc1, index.get("desc1"));

		Status updatedDesc1=fakeStatus("desc1", "anc2");
		index.rebuild(List.of(anc1, anc2, main, updatedDesc1), Collections.emptyList());
		assertSame(updatedDesc1, index.get("desc1"));
	}

	@Test
	public void threadBlockSyncWithActiveStatusIndexMatchesLinearBaselineAndSkipsSteadyStateFrames(){
		int numStatuses=200;
		List<Status> threadData=new ArrayList<>(numStatuses);
		Status mainStatus=fakeStatus("s100", "s99");
		for(int i=0;i<numStatuses;i++){
			String id="s"+i;
			String replyTo=(i==0) ? null : ("s"+(i-1));
			Status s=(i==100) ? mainStatus : fakeStatus(id, replyTo);
			threadData.add(s);
		}
		List<Status> emptyPreloaded=Collections.emptyList();

		// 500 display items (2-3 rows per status)
		List<String> displayParentIds=new ArrayList<>(500);
		for(int i=0;i<500;i++){
			displayParentIds.add("s"+(i*numStatuses/500));
		}

		ActiveStatusIndex index=new ActiveStatusIndex();
		index.rebuild(threadData, emptyPreloaded);

		// Baseline: linear lookup + unconditional sync
		AlternatingPostParityTracker baselineTracker=new AlternatingPostParityTracker();
		PostBlockCache baselineCache=new PostBlockCache();
		baselineCache.syncIfDirty(
				displayParentIds,
				true,
				Objects::nonNull,
				(cur, next)->{
					if(Objects.equals(cur, next))
						return false;
					Status nextStatus=linearLookup(threadData, emptyPreloaded, next);
					if(nextStatus==null)
						return false;
					return !(Objects.equals(cur, nextStatus.inReplyToId) && nextStatus!=mainStatus && !Objects.equals(cur, mainStatus.id));
				},
				id->id,
				baselineTracker
		);

		// Optimized: O(1) index + dirty-flag cache
		AtomicInteger lookupCount=new AtomicInteger();
		AlternatingPostParityTracker optimizedTracker=new AlternatingPostParityTracker();
		PostBlockCache optimizedCache=new PostBlockCache();

		boolean firstSync=optimizedCache.syncIfDirty(
				displayParentIds,
				true,
				Objects::nonNull,
				(cur, next)->{
					if(Objects.equals(cur, next))
						return false;
					lookupCount.incrementAndGet();
					Status nextStatus=index.get(next);
					if(nextStatus==null)
						return false;
					return !(Objects.equals(cur, nextStatus.inReplyToId) && nextStatus!=mainStatus && !Objects.equals(cur, mainStatus.id));
				},
				id->id,
				optimizedTracker
		);
		assertTrue(firstSync);
		int lookupsOnInitialSync=lookupCount.get();
		assertTrue("Initial dirty sync should only perform O(D) lookups", lookupsOnInitialSync>0 && lookupsOnInitialSync<=displayParentIds.size());

		// Verify exact parity and block-key match across all 500 items
		assertEquals(baselineCache.size(), optimizedCache.size());
		for(int i=0;i<displayParentIds.size();i++){
			String expectedKey=baselineCache.getBlockKey(i);
			String actualKey=optimizedCache.getBlockKey(i);
			assertEquals("Block key mismatch at "+i, expectedKey, actualKey);
			assertEquals("Parity mismatch at "+i, baselineTracker.isTinted(expectedKey), optimizedTracker.isTinted(actualKey));
		}

		// Simulate 120 steady-state scroll frames: zero resyncs and zero lookups
		lookupCount.set(0);
		for(int frame=0;frame<120;frame++){
			boolean synced=optimizedCache.syncIfDirty(
					displayParentIds,
					true,
					Objects::nonNull,
					(cur, next)->{
						lookupCount.incrementAndGet();
						return true;
					},
					id->id,
					optimizedTracker
			);
			assertFalse("Steady-state frame must not resync", synced);
		}
		assertEquals(0, lookupCount.get());
	}
}
