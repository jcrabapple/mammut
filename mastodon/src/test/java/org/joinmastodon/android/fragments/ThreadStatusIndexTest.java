package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.ThreadFragment.ActiveStatusIndex;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.AlternatingPostParityTracker;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy.PostBlockCache;
import org.junit.Test;

import java.time.Instant;
import java.util.AbstractList;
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

	private static Status linearFindPrevious(List<Status> data, String id){
		if(data==null || id==null)
			return null;
		for(int i=0;i<data.size();i++){
			if(data.get(i).id.equals(id))
				return i>0 ? data.get(i-1) : null;
		}
		return null;
	}

	private static Status linearFindNext(List<Status> data, String id){
		if(data==null || id==null)
			return null;
		for(int i=0;i<data.size();i++){
			if(data.get(i).id.equals(id))
				return i<data.size()-1 ? data.get(i+1) : null;
		}
		return null;
	}

	private static void assertNeighborsMatchLinear(ActiveStatusIndex index, List<Status> data){
		for(Status s:data){
			assertSame("Previous mismatch for "+s.id, linearFindPrevious(data, s.id), index.findPrevious(data, s.id));
			assertSame("Next mismatch for "+s.id, linearFindNext(data, s.id), index.findNext(data, s.id));
		}
		assertNull(index.findPrevious(data, "missing"));
		assertNull(index.findNext(data, "missing"));
	}

	private static final class CountingStatusList extends AbstractList<Status>{
		private final List<Status> delegate;
		long getCalls;

		CountingStatusList(List<Status> delegate){
			this.delegate=delegate;
		}

		@Override
		public Status get(int index){
			getCalls++;
			return delegate.get(index);
		}

		@Override
		public int size(){
			return delegate.size();
		}
	}

	@Test
	public void activeStatusIndexNeighborLookupsMatchLinearBaselineAcrossThreadMutations(){
		Status main=fakeStatus("main", "anc2");
		Status desc1=fakeStatus("desc1", "main");
		Status desc2=fakeStatus("desc2", "desc1");
		Status anc1=fakeStatus("anc1", null);
		Status anc2=fakeStatus("anc2", "anc1");
		Status newReply=fakeStatus("reply3", "desc2");
		Status updatedDesc1=fakeStatus("desc1", "main");
		Status preloadedOnly=fakeStatus("preloaded1", "desc2");

		List<Status> data=new ArrayList<>();
		List<Status> preloaded=new ArrayList<>(List.of(preloadedOnly));
		ActiveStatusIndex index=new ActiveStatusIndex();

		// 1. onCreate: initial main status
		data.add(main);
		index.put(main, data.size()-1);
		assertNeighborsMatchLinear(index, data);

		// 2. doLoadData: append descendants
		int startIndex=data.size();
		List<Status> descendants=List.of(desc1, desc2);
		data.addAll(descendants);
		index.putAll(descendants, startIndex);
		assertNeighborsMatchLinear(index, data);

		// 3. prependItems: putAll before super.prependItems, rebuild after
		List<Status> ancestors=List.of(anc1, anc2);
		index.putAll(ancestors);
		assertSame(anc1, index.get("anc1"));
		assertSame(anc2, index.get("anc2"));
		data.addAll(0, ancestors);
		index.rebuild(data, preloaded);
		assertNeighborsMatchLinear(index, data);
		assertSame(preloadedOnly, index.get("preloaded1"));
		assertNull(index.findPrevious(data, "preloaded1"));
		assertNull(index.findNext(data, "preloaded1"));

		// 4. onStatusCreated: single append
		data.add(newReply);
		index.put(newReply, data.size()-1);
		assertNeighborsMatchLinear(index, data);

		// 5. onStatusUpdated: replace in place + rebuild
		int desc1Pos=data.indexOf(desc1);
		data.set(desc1Pos, updatedDesc1);
		index.rebuild(data, preloaded);
		assertSame(updatedDesc1, index.get("desc1"));
		assertNeighborsMatchLinear(index, data);

		// 6. removeStatus: remove middle element + rebuild
		data.remove(main);
		index.rebuild(data, preloaded);
		assertNull(index.get("main"));
		assertNull(index.findPrevious(data, "main"));
		assertNull(index.findNext(data, "main"));
		assertNeighborsMatchLinear(index, data);

		// 7. onClearItems: clear
		data.clear();
		index.clear();
		assertEquals(0, index.size());
		assertNull(index.findPrevious(data, "anc1"));
		assertNull(index.findNext(data, "anc1"));
	}

	@Test
	public void activeStatusIndexNeighborLookupsHandleDuplicatesPreloadedOnlyAndEdgeCases(){
		Status s0=fakeStatus("s0", null);
		Status s1=fakeStatus("s1", "s0");
		Status s1Dup=fakeStatus("s1", "other");
		Status s2=fakeStatus("s2", "s1");
		Status preloadedOnly=fakeStatus("pOnly", "s2");
		Status preloadedDup=fakeStatus("s1", "preloaded");

		List<Status> data=new ArrayList<>(List.of(s0, s1, s2, s1Dup));
		List<Status> preloaded=new ArrayList<>(List.of(preloadedDup, preloadedOnly));

		ActiveStatusIndex index=new ActiveStatusIndex();
		index.rebuild(data, preloaded);

		// Duplicate IDs in data keep the first index (index 1, not index 3)
		assertSame(s0, index.findPrevious(data, "s1"));
		assertSame(s2, index.findNext(data, "s1"));
		assertSame(linearFindPrevious(data, "s1"), index.findPrevious(data, "s1"));
		assertSame(linearFindNext(data, "s1"), index.findNext(data, "s1"));

		// Appending another duplicate via put(status, index) preserves first index
		Status s1Dup2=fakeStatus("s1", "another");
		data.add(s1Dup2);
		index.put(s1Dup2, data.size()-1);
		assertSame(s0, index.findPrevious(data, "s1"));
		assertSame(s2, index.findNext(data, "s1"));

		// preloadedData-only status is in byID, not in indexByID
		assertSame(preloadedOnly, index.get("pOnly"));
		assertNull(index.findPrevious(data, "pOnly"));
		assertNull(index.findNext(data, "pOnly"));

		// Boundary indices
		assertNull(index.findPrevious(data, "s0"));
		assertSame(s1, index.findNext(data, "s0"));
		assertSame(s1, index.findPrevious(data, "s2"));
		assertSame(s1Dup, index.findNext(data, "s2"));

		// Null and empty inputs
		assertNull(index.findPrevious(null, "s1"));
		assertNull(index.findNext(null, "s1"));
		assertNull(index.findPrevious(data, null));
		assertNull(index.findNext(data, null));
		assertNull(index.findPrevious(Collections.emptyList(), "s1"));
		assertNull(index.findNext(Collections.emptyList(), "s1"));

		// Direct remove clears indexByID entry
		index.remove(s2);
		assertNull(index.get("s2"));
		assertNull(index.findPrevious(data, "s2"));
		assertNull(index.findNext(data, "s2"));

		// Stale out-of-bounds index (data shrunk without rebuild) returns null safely
		List<Status> shrunk=new ArrayList<>(List.of(s0));
		assertNull(index.findPrevious(shrunk, "s1"));
		assertNull(index.findNext(shrunk, "s1"));
	}

	@Test
	public void replyLineNeighborLookupsAvoidLinearScansAcross200StatusThreadScrollFrames(){
		int numStatuses=200;
		int numFrames=120;
		int visiblePerFrame=6;

		List<Status> rawData=new ArrayList<>(numStatuses);
		for(int i=0;i<numStatuses;i++){
			String id="s"+i;
			String replyTo=i==0 ? null : ("s"+(i-1));
			rawData.add(fakeStatus(id, replyTo));
		}

		ActiveStatusIndex index=new ActiveStatusIndex();
		index.rebuild(rawData, Collections.emptyList());

		CountingStatusList baselineData=new CountingStatusList(rawData);
		CountingStatusList indexedData=new CountingStatusList(rawData);

		// Verify exact parity and count list element accesses over 120 scroll frames
		for(int frame=0;frame<numFrames;frame++){
			int start=frame % (numStatuses-visiblePerFrame);
			for(int v=0;v<visiblePerFrame;v++){
				String id="s"+(start+v);
				Status expectedPrev=linearFindPrevious(baselineData, id);
				Status expectedNext=linearFindNext(baselineData, id);
				Status actualPrev=index.findPrevious(indexedData, id);
				Status actualNext=index.findNext(indexedData, id);
				assertSame("Previous mismatch at frame "+frame+" id "+id, expectedPrev, actualPrev);
				assertSame("Next mismatch at frame "+frame+" id "+id, expectedNext, actualNext);
			}
		}

		long totalLookups=(long)numFrames*visiblePerFrame*2;
		assertTrue("Indexed lookups should perform at most 1 data.get() per lookup (got "+indexedData.getCalls+" for "+totalLookups+" lookups)",
				indexedData.getCalls<=totalLookups);
		assertTrue("Linear baseline should perform O(V*N) scans (got "+baselineData.getCalls+")",
				baselineData.getCalls>totalLookups*20);

		// Pre-compute visible IDs per frame so timing measures lookup cost, not String allocation
		String[] frameVisibleIds=new String[numFrames*visiblePerFrame];
		for(int frame=0;frame<numFrames;frame++){
			int start=frame % (numStatuses-visiblePerFrame);
			for(int v=0;v<visiblePerFrame;v++){
				frameVisibleIds[frame*visiblePerFrame+v]="s"+(start+v);
			}
		}

		// Warmup + timing comparison (120 frames x 6 visible posts)
		int checksum=0;
		for(int w=0;w<20;w++){
			for(String id:frameVisibleIds){
				Status p1=linearFindPrevious(rawData, id);
				Status n1=linearFindNext(rawData, id);
				Status p2=index.findPrevious(rawData, id);
				Status n2=index.findNext(rawData, id);
				if(p1!=null) checksum++;
				if(n1!=null) checksum++;
				if(p2!=null) checksum++;
				if(n2!=null) checksum++;
			}
		}

		int iterations=50;
		long baselineStart=System.nanoTime();
		for(int it=0;it<iterations;it++){
			for(String id:frameVisibleIds){
				if(linearFindPrevious(rawData, id)!=null) checksum++;
				if(linearFindNext(rawData, id)!=null) checksum++;
			}
		}
		long baselineNs=(System.nanoTime()-baselineStart)/iterations;

		long indexedStart=System.nanoTime();
		for(int it=0;it<iterations;it++){
			for(String id:frameVisibleIds){
				if(index.findPrevious(rawData, id)!=null) checksum++;
				if(index.findNext(rawData, id)!=null) checksum++;
			}
		}
		long indexedNs=(System.nanoTime()-indexedStart)/iterations;

		assertTrue("Checksum should be non-zero", checksum>0);
		System.out.println("Reply-line 120-frame (200 statuses, 6 visible/frame) neighbor lookups: "
				+"baseline="+(baselineNs/1000)+"us ("+baselineData.getCalls+" gets), "
				+"indexed="+(indexedNs/1000)+"us ("+indexedData.getCalls+" gets)");
	}
}
