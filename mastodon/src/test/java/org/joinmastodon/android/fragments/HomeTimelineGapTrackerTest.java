package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.HomeTimelineFragment.GapAdapterNotifier;
import org.joinmastodon.android.fragments.HomeTimelineFragment.GapTracker;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.GapStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.junit.Test;

import java.time.Instant;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HomeTimelineGapTrackerTest{

	private static final class DummyDisplayItem extends StatusDisplayItem{
		DummyDisplayItem(String parentID){
			super(parentID, null, null);
		}

		@Override
		public Type getType(){
			return Type.TEXT;
		}
	}

	private static StatusDisplayItem nonGap(String parentID){
		return new DummyDisplayItem(parentID);
	}

	private static GapStatusDisplayItem gap(String parentID){
		return new GapStatusDisplayItem(parentID, null, null);
	}

	private static Set<GapStatusDisplayItem> expectedGaps(List<StatusDisplayItem> displayItems){
		Set<GapStatusDisplayItem> result=new HashSet<>();
		for(StatusDisplayItem item:displayItems){
			if(item instanceof GapStatusDisplayItem g){
				result.add(g);
			}
		}
		return result;
	}

	private static void assertTrackerMatchesList(GapTracker tracker, List<StatusDisplayItem> displayItems){
		Set<GapStatusDisplayItem> expected=expectedGaps(displayItems);
		assertEquals(expected.size(), tracker.size());
		assertEquals(expected.isEmpty(), tracker.isEmpty());
		for(GapStatusDisplayItem g:expected){
			assertTrue("Expected tracker to contain gap for "+g.parentID, tracker.contains(g));
		}
	}

	@Test
	public void zeroGapEarlyReturnSkipsDisplayItemsAndChildren(){
		List<StatusDisplayItem> backing=new ArrayList<>(5000);
		for(int i=0; i<5000; i++){
			backing.add(nonGap("status-"+(i/4)));
		}

		GapTracker tracker=new GapTracker();
		tracker.addAll(backing);
		assertTrue(tracker.isEmpty());
		assertEquals(0, tracker.size());

		AtomicInteger listReadsDuringScroll=new AtomicInteger();
		List<StatusDisplayItem> guardedList=new AbstractList<>(){
			@Override
			public StatusDisplayItem get(int index){
				listReadsDuringScroll.incrementAndGet();
				return backing.get(index);
			}

			@Override
			public int size(){
				listReadsDuringScroll.incrementAndGet();
				return backing.size();
			}
		};

		AtomicInteger childInspections=new AtomicInteger();
		// Mirror HomeTimelineFragment's onScrolled fast-path
		if(tracker.beginVisibilityPass()){
			for(int i=0; i<guardedList.size(); i++){
				childInspections.incrementAndGet();
			}
			tracker.finishVisibilityPass();
		}

		assertEquals("Zero-gap scroll must not read displayItems", 0, listReadsDuringScroll.get());
		assertEquals("Zero-gap scroll must not inspect children", 0, childInspections.get());
	}

	@Test
	public void viewportEntryAndExitTransitionsFromTopAndBottom(){
		GapTracker tracker=new GapTracker();
		GapStatusDisplayItem gapA=gap("s1");
		GapStatusDisplayItem gapB=gap("s2");
		tracker.addAll(List.of(nonGap("s1"), gapA, nonGap("s2"), gapB));

		int listHeight=1000;

		// Pass 1: gapA enters from bottom (childTop >= listHeight/2), gapB stays offscreen
		assertTrue(tracker.beginVisibilityPass());
		assertTrue(tracker.markVisible(gapA, 800, listHeight));
		tracker.finishVisibilityPass();

		assertTrue(gapA.visible);
		assertFalse("Entering below midpoint must set enteredFromTop=false", gapA.enteredFromTop);
		assertFalse(gapB.visible);

		// Pass 2: gapA stays visible as it scrolls above midpoint; enteredFromTop must not flip
		assertTrue(tracker.beginVisibilityPass());
		assertFalse("Already-visible gap must not re-trigger label transition", tracker.markVisible(gapA, 150, listHeight));
		tracker.finishVisibilityPass();

		assertTrue(gapA.visible);
		assertFalse(gapA.enteredFromTop);

		// Pass 3: gapA leaves viewport, gapB enters at exact midpoint (500 is not < 500 -> bottom)
		assertTrue(tracker.beginVisibilityPass());
		assertTrue(tracker.markVisible(gapB, 500, listHeight));
		tracker.finishVisibilityPass();

		assertFalse("Offscreen gap must be marked visible=false", gapA.visible);
		assertTrue(gapB.visible);
		assertFalse(gapB.enteredFromTop);

		// Pass 4: gapA re-enters from top (childTop < listHeight/2), gapB leaves viewport
		assertTrue(tracker.beginVisibilityPass());
		assertTrue(tracker.markVisible(gapA, 499, listHeight));
		tracker.finishVisibilityPass();

		assertTrue(gapA.visible);
		assertTrue("Entering above midpoint must set enteredFromTop=true", gapA.enteredFromTop);
		assertFalse(gapB.visible);

		// Pass 5: both offscreen
		assertTrue(tracker.beginVisibilityPass());
		tracker.finishVisibilityPass();

		assertFalse(gapA.visible);
		assertFalse(gapB.visible);
	}

	@Test
	public void mutationSyncAcrossAppendPrependClearRebuildUpdateRemoveAndGapClicks(){
		List<StatusDisplayItem> displayItems=new ArrayList<>();
		GapTracker tracker=new GapTracker();

		// 1. Append items without gaps
		List<StatusDisplayItem> page1=List.of(nonGap("1"), nonGap("1"), nonGap("2"));
		displayItems.addAll(page1);
		tracker.addAll(page1);
		assertTrackerMatchesList(tracker, displayItems);
		assertTrue(tracker.isEmpty());

		// 2. Append items containing a gap
		GapStatusDisplayItem gap2=gap("3");
		List<StatusDisplayItem> page2=List.of(nonGap("3"), gap2);
		displayItems.addAll(page2);
		tracker.addAll(page2);
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(1, tracker.size());

		// 3. Prepend items containing a gap (e.g. loadNewPosts)
		GapStatusDisplayItem gapTop=gap("0");
		List<StatusDisplayItem> prepended=List.of(nonGap("0"), gapTop);
		displayItems.addAll(0, prepended);
		tracker.addAll(prepended);
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(2, tracker.size());

		// 4. Status update (e.g. debug "Make a gap" on status "1")
		int start1=displayItems.indexOf(page1.get(0));
		int end1=start1+2;
		List<StatusDisplayItem> slice1=displayItems.subList(start1, end1);
		tracker.removeAll(slice1);
		slice1.clear();
		GapStatusDisplayItem debugGap=gap("1");
		List<StatusDisplayItem> rebuilt1=List.of(nonGap("1"), debugGap);
		slice1.addAll(rebuilt1);
		tracker.addAll(rebuilt1);
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(3, tracker.size());

		// 5. Status update replacing an existing gap with a new gap instance
		int start3=displayItems.indexOf(page2.get(0));
		int end3=start3+2;
		List<StatusDisplayItem> slice3=displayItems.subList(start3, end3);
		tracker.removeAll(slice3);
		slice3.clear();
		GapStatusDisplayItem replacedGap3=gap("3");
		List<StatusDisplayItem> rebuilt3=List.of(nonGap("3"), replacedGap3);
		slice3.addAll(rebuilt3);
		tracker.addAll(rebuilt3);
		assertFalse(tracker.contains(gap2));
		assertTrue(tracker.contains(replacedGap3));
		assertTrackerMatchesList(tracker, displayItems);

		// 6. removeStatus removing a status slice that contains a gap
		int start0=0;
		int end0=2;
		List<StatusDisplayItem> slice0=displayItems.subList(start0, end0);
		tracker.removeAll(slice0);
		slice0.clear();
		assertFalse(tracker.contains(gapTop));
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(2, tracker.size());

		// 7. removeDisplayItem single removal
		assertTrue(displayItems.remove(debugGap));
		tracker.removeAll(Collections.singletonList(debugGap));
		assertFalse(tracker.contains(debugGap));
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(1, tracker.size());

		// 8. onGapClick error leaves gap in displayItems and tracker
		assertTrue(tracker.contains(replacedGap3));
		assertTrackerMatchesList(tracker, displayItems);

		// 9. onGapClick insertBelowGap without intersection: removes old gap, adds new trailing gap
		int gapPos=displayItems.indexOf(replacedGap3);
		List<StatusDisplayItem> targetBelow=displayItems.subList(gapPos, gapPos+1);
		targetBelow.clear();
		tracker.remove(replacedGap3);
		GapStatusDisplayItem newTrailingGap=gap("3b");
		List<StatusDisplayItem> insertedBelow=List.of(nonGap("3a"), nonGap("3b"), newTrailingGap);
		targetBelow.addAll(insertedBelow);
		tracker.addAll(insertedBelow);
		assertFalse(tracker.contains(replacedGap3));
		assertTrue(tracker.contains(newTrailingGap));
		assertTrackerMatchesList(tracker, displayItems);

		// 10. onGapClick insertAbove (!insertBelowGap) without intersection: inserts items, keeps gap
		int aboveGapPos=displayItems.indexOf(newTrailingGap);
		List<StatusDisplayItem> targetAbove=displayItems.subList(aboveGapPos+1, aboveGapPos+1);
		List<StatusDisplayItem> insertedAbove=List.of(nonGap("3c"));
		targetAbove.addAll(0, insertedAbove);
		tracker.addAll(insertedAbove);
		assertTrue(tracker.contains(newTrailingGap));
		assertTrackerMatchesList(tracker, displayItems);

		// 11. onGapClick insertAbove with intersection: removes gap
		int intersectGapPos=displayItems.indexOf(newTrailingGap);
		displayItems.remove(intersectGapPos);
		tracker.remove(newTrailingGap);
		assertTrackerMatchesList(tracker, displayItems);
		assertTrue(tracker.isEmpty());

		// 12. rebuildAllDisplayItems clears old state and tracks rebuilt gaps
		GapStatusDisplayItem rebuiltGap=gap("rebuilt");
		displayItems.clear();
		tracker.clear();
		List<StatusDisplayItem> rebuiltAll=List.of(nonGap("r1"), rebuiltGap, nonGap("r2"));
		displayItems.addAll(rebuiltAll);
		tracker.addAll(rebuiltAll);
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(1, tracker.size());

		// 13. onClearItems empties tracker
		displayItems.clear();
		tracker.clear();
		assertTrackerMatchesList(tracker, displayItems);
		assertTrue(tracker.isEmpty());
	}

	@Test
	public void benchmarkZeroGapScrollCheckBeatsFullScanOver5000Items(){
		int itemCount=5000;
		List<StatusDisplayItem> displayItems=new ArrayList<>(itemCount);
		GapTracker tracker=new GapTracker();
		for(int i=0; i<itemCount; i++){
			displayItems.add(nonGap("post-"+(i/4)));
		}
		tracker.addAll(displayItems);
		assertTrue(tracker.isEmpty());

		HashSet<GapStatusDisplayItem> scratch=new HashSet<>();

		// Warmup JIT
		int sink=0;
		for(int w=0; w<500; w++){
			for(StatusDisplayItem item:displayItems){
				if(item instanceof GapStatusDisplayItem gap){
					scratch.add(gap);
				}
			}
			if(!scratch.isEmpty()){
				sink++;
				scratch.clear();
			}
			if(!tracker.beginVisibilityPass()){
				sink++;
			}
		}

		int frames=2000;

		long linearStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			for(StatusDisplayItem item:displayItems){
				if(item instanceof GapStatusDisplayItem gap){
					scratch.add(gap);
				}
			}
			if(scratch.isEmpty()){
				sink++;
			}else{
				scratch.clear();
			}
		}
		long linearNs=System.nanoTime()-linearStart;

		long trackedStart=System.nanoTime();
		for(int f=0; f<frames; f++){
			if(!tracker.beginVisibilityPass()){
				sink++;
			}
		}
		long trackedNs=System.nanoTime()-trackedStart;

		assertTrue("Prevent dead-code elimination", sink>0);
		assertTrue("Expected GapTracker zero-gap check ("+trackedNs+" ns) to be much faster than full 5000-item scan ("+linearNs+" ns)",
				trackedNs*10<linearNs);
	}

	@Test
	public void batchedGapInsertionsKeepGapTrackerInSync(){
		GapTracker tracker=new GapTracker();
		List<Status> data=new ArrayList<>();
		List<StatusDisplayItem> displayItems=new ArrayList<>();

		Status top=Status.ofFake("s1", "top", Instant.now());
		Status bottom=Status.ofFake("s2", "bottom", Instant.now());
		data.add(top);
		data.add(bottom);

		GapStatusDisplayItem initialGap=gap("s1");
		displayItems.add(nonGap("s1"));
		displayItems.add(initialGap);
		displayItems.add(nonGap("s2"));
		tracker.addAll(displayItems);
		assertTrackerMatchesList(tracker, displayItems);

		GapAdapterNotifier noopNotifier=new GapAdapterNotifier(){
			@Override
			public void notifyItemRemoved(int position){}

			@Override
			public void notifyItemChanged(int position){}

			@Override
			public void notifyItemRangeInserted(int positionStart, int itemCount){}
		};

		// Below-gap insertion removes initialGap and registers replacement trailing gap
		Status mid1=Status.ofFake("s1a", "mid1", Instant.now());
		Status mid2=Status.ofFake("s1b", "mid2", Instant.now());
		GapStatusDisplayItem trailingGap=gap("s1b");
		HomeTimelineFragment.applyBelowGapInsertion(
				List.of(mid1, mid2),
				Set.of("s2"),
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				0,
				s->s==mid2 ? List.of(nonGap(s.id), trailingGap) : List.of(nonGap(s.id)),
				tracker,
				noopNotifier
		);
		assertFalse(tracker.contains(initialGap));
		assertTrue(tracker.contains(trailingGap));
		assertTrackerMatchesList(tracker, displayItems);

		// Top-gap insertion without intersection keeps trailingGap tracked
		Status mid3=Status.ofFake("s1c", "mid3", Instant.now());
		HomeTimelineFragment.applyTopGapInsertion(
				List.of(mid3),
				false,
				displayItems,
				data,
				displayItems.indexOf(trailingGap),
				2,
				0,
				s->List.of(nonGap(s.id)),
				null,
				null,
				tracker,
				noopNotifier
		);
		assertTrue(tracker.contains(trailingGap));
		assertTrackerMatchesList(tracker, displayItems);

		// Top-gap insertion with intersection removes trailingGap from tracker
		Status mid4=Status.ofFake("s1d", "mid4", Instant.now());
		HomeTimelineFragment.applyTopGapInsertion(
				List.of(mid4),
				true,
				displayItems,
				data,
				displayItems.indexOf(trailingGap),
				2,
				0,
				s->List.of(nonGap(s.id)),
				null,
				null,
				tracker,
				noopNotifier
		);
		assertFalse(tracker.contains(trailingGap));
		assertTrue(tracker.isEmpty());
		assertTrackerMatchesList(tracker, displayItems);
	}

	private static final class RecordingGapNotifier implements GapAdapterNotifier{
		final List<String> events=new ArrayList<>();

		@Override
		public void notifyItemRemoved(int position){
			events.add("removed:"+position);
		}

		@Override
		public void notifyItemChanged(int position){
			events.add("changed:"+position);
		}

		@Override
		public void notifyItemRangeInserted(int positionStart, int itemCount){
			events.add("inserted:"+positionStart+":"+itemCount);
		}
	}

	@Test
	public void belowGapInsertionFiltersDisplayItemsWhileKeepingAllStatusesInData(){
		GapTracker tracker=new GapTracker();
		List<Status> data=new ArrayList<>();
		List<StatusDisplayItem> displayItems=new ArrayList<>();

		Status top=Status.ofFake("s1", "top", Instant.now());
		Status bottom=Status.ofFake("s2", "bottom", Instant.now());
		data.add(top);
		data.add(bottom);

		GapStatusDisplayItem initialGap=gap("s1");
		displayItems.add(nonGap("s1"));
		displayItems.add(initialGap);
		displayItems.add(nonGap("s2"));
		tracker.addAll(displayItems);

		Status midKeep1=Status.ofFake("s1a", "keep1", Instant.now());
		Status midSkip=Status.ofFake("s1b", "skip", Instant.now());
		Status midKeep2=Status.ofFake("s1c", "keep2", Instant.now());
		RecordingGapNotifier notifier=new RecordingGapNotifier();

		ArrayList<Status> inserted=HomeTimelineFragment.applyBelowGapInsertion(
				List.of(midKeep1, midSkip, midKeep2),
				Set.of("s2"),
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				2,
				s->!s.id.equals("s1b"),
				s->List.of(nonGap(s.id), nonGap(s.id)),
				tracker,
				notifier
		);

		assertEquals(List.of(midKeep1, midSkip, midKeep2), inserted);
		assertEquals(List.of(top, midKeep1, midSkip, midKeep2, bottom), data);
		assertEquals(6, displayItems.size());
		assertEquals("s1", displayItems.get(0).parentID);
		assertEquals("s1a", displayItems.get(1).parentID);
		assertEquals("s1a", displayItems.get(2).parentID);
		assertEquals("s1c", displayItems.get(3).parentID);
		assertEquals("s1c", displayItems.get(4).parentID);
		assertEquals("s2", displayItems.get(5).parentID);
		assertFalse(tracker.contains(initialGap));
		assertTrue(tracker.isEmpty());
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("changed:3", "inserted:4:3"), notifier.events);
	}

	@Test
	public void belowGapInsertionAllFilteredWithoutTrailingGapRemovesGapAndStoresData(){
		GapTracker tracker=new GapTracker();
		List<Status> data=new ArrayList<>();
		List<StatusDisplayItem> displayItems=new ArrayList<>();

		Status top=Status.ofFake("s1", "top", Instant.now());
		Status bottom=Status.ofFake("s2", "bottom", Instant.now());
		data.add(top);
		data.add(bottom);

		GapStatusDisplayItem initialGap=gap("s1");
		displayItems.add(nonGap("s1"));
		displayItems.add(initialGap);
		displayItems.add(nonGap("s2"));
		tracker.addAll(displayItems);

		Status midSkip1=Status.ofFake("s1a", "skip1", Instant.now());
		Status midSkip2=Status.ofFake("s1b", "skip2", Instant.now());
		RecordingGapNotifier notifier=new RecordingGapNotifier();

		ArrayList<Status> inserted=HomeTimelineFragment.applyBelowGapInsertion(
				List.of(midSkip1, midSkip2),
				Set.of("s2"),
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				1,
				s->false,
				s->List.of(nonGap(s.id)),
				tracker,
				notifier
		);

		assertEquals(List.of(midSkip1, midSkip2), inserted);
		assertEquals(List.of(top, midSkip1, midSkip2, bottom), data);
		assertEquals(2, displayItems.size());
		assertEquals("s1", displayItems.get(0).parentID);
		assertEquals("s2", displayItems.get(1).parentID);
		assertFalse(tracker.contains(initialGap));
		assertTrue(tracker.isEmpty());
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("removed:2"), notifier.events);
	}

	@Test
	public void belowGapInsertionPreservesTrailingGapWhenLastStatusIsFilteredOut(){
		GapTracker tracker=new GapTracker();
		List<Status> data=new ArrayList<>();
		List<StatusDisplayItem> displayItems=new ArrayList<>();

		Status top=Status.ofFake("s1", "top", Instant.now());
		Status bottom=Status.ofFake("s2", "bottom", Instant.now());
		data.add(top);
		data.add(bottom);

		GapStatusDisplayItem initialGap=gap("s1");
		initialGap.fullWidth=true;
		displayItems.add(nonGap("s1"));
		displayItems.add(initialGap);
		displayItems.add(nonGap("s2"));
		tracker.addAll(displayItems);

		// Case 1: All statuses on page are filtered out, last has hasGapAfter=true -> 1 staged item (trailing gap), no 0-count insert
		Status skip1=Status.ofFake("s1a", "skip1", Instant.now());
		Status skipLast=Status.ofFake("s1b", "skipLast", Instant.now());
		skipLast.hasGapAfter=true;
		RecordingGapNotifier notifier1=new RecordingGapNotifier();

		ArrayList<Status> inserted1=HomeTimelineFragment.applyBelowGapInsertion(
				List.of(skip1, skipLast),
				Set.of("s2"),
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				3,
				s->false,
				s->List.of(nonGap(s.id)),
				tracker,
				notifier1
		);

		assertEquals(List.of(skip1, skipLast), inserted1);
		assertEquals(List.of(top, skip1, skipLast, bottom), data);
		assertEquals(3, displayItems.size());
		assertTrue("Trailing gap must be preserved when last status is filtered out", displayItems.get(1) instanceof GapStatusDisplayItem);
		GapStatusDisplayItem preservedGap1=(GapStatusDisplayItem)displayItems.get(1);
		assertEquals("s1b", preservedGap1.parentID);
		assertTrue(preservedGap1.fullWidth);
		assertFalse(tracker.contains(initialGap));
		assertTrue(tracker.contains(preservedGap1));
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("changed:4"), notifier1.events);

		// Case 2: Partial filtering where first status is shown and last status (with hasGapAfter=true) is filtered out
		Status keep=Status.ofFake("s1c", "keep", Instant.now());
		Status skipLast2=Status.ofFake("s1d", "skipLast2", Instant.now());
		skipLast2.hasGapAfter=true;
		RecordingGapNotifier notifier2=new RecordingGapNotifier();

		ArrayList<Status> inserted2=HomeTimelineFragment.applyBelowGapInsertion(
				List.of(keep, skipLast2),
				Set.of("s2"),
				displayItems,
				data,
				displayItems.indexOf(preservedGap1),
				2,
				3,
				s->s==keep,
				s->List.of(nonGap(s.id)),
				tracker,
				notifier2
		);

		assertEquals(List.of(keep, skipLast2), inserted2);
		assertEquals(List.of(top, skip1, skipLast, keep, skipLast2, bottom), data);
		assertEquals(4, displayItems.size());
		assertEquals("s1c", displayItems.get(1).parentID);
		assertTrue(displayItems.get(2) instanceof GapStatusDisplayItem);
		GapStatusDisplayItem preservedGap2=(GapStatusDisplayItem)displayItems.get(2);
		assertEquals("s1d", preservedGap2.parentID);
		assertFalse(tracker.contains(preservedGap1));
		assertTrue(tracker.contains(preservedGap2));
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("changed:4", "inserted:5:1"), notifier2.events);
	}

	@Test
	public void topGapInsertionFiltersDisplayItemsAndGuardsZeroCountNotification(){
		GapTracker tracker=new GapTracker();
		List<Status> data=new ArrayList<>();
		List<StatusDisplayItem> displayItems=new ArrayList<>();

		Status top=Status.ofFake("s1", "top", Instant.now());
		Status bottom=Status.ofFake("s2", "bottom", Instant.now());
		data.add(top);
		data.add(bottom);

		GapStatusDisplayItem initialGap=gap("s1");
		displayItems.add(nonGap("s1"));
		displayItems.add(initialGap);
		displayItems.add(nonGap("s2"));
		tracker.addAll(displayItems);

		// Case 1: All-filtered page without intersection -> data updated, gap kept, no notifyItemRangeInserted
		Status skip1=Status.ofFake("s1a", "skip1", Instant.now());
		Status skip2=Status.ofFake("s1b", "skip2", Instant.now());
		RecordingGapNotifier notifier1=new RecordingGapNotifier();

		HomeTimelineFragment.TopGapInsertionResult res1=HomeTimelineFragment.applyTopGapInsertion(
				List.of(skip1, skip2),
				false,
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				2,
				s->false,
				s->List.of(nonGap(s.id)),
				null,
				null,
				tracker,
				notifier1
		);

		assertEquals(List.of(skip1, skip2), res1.insertedPosts);
		assertEquals(0, res1.addedItemCount);
		assertFalse(res1.gapRemoved);
		assertEquals(List.of(top, skip1, skip2, bottom), data);
		assertEquals(3, displayItems.size());
		assertTrue(tracker.contains(initialGap));
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("changed:3"), notifier1.events);

		// Case 2: Partial filtering without intersection -> only included statuses added to displayItems
		Status keep=Status.ofFake("s1c", "keep", Instant.now());
		Status skip3=Status.ofFake("s1d", "skip3", Instant.now());
		RecordingGapNotifier notifier2=new RecordingGapNotifier();

		HomeTimelineFragment.TopGapInsertionResult res2=HomeTimelineFragment.applyTopGapInsertion(
				List.of(keep, skip3),
				false,
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				2,
				s->s==keep,
				s->List.of(nonGap(s.id), nonGap(s.id)),
				null,
				null,
				tracker,
				notifier2
		);

		assertEquals(List.of(keep, skip3), res2.insertedPosts);
		assertEquals(2, res2.addedItemCount);
		assertFalse(res2.gapRemoved);
		assertEquals(List.of(top, keep, skip3, skip1, skip2, bottom), data);
		assertEquals(5, displayItems.size());
		assertEquals("s1c", displayItems.get(2).parentID);
		assertEquals("s1c", displayItems.get(3).parentID);
		assertTrue(tracker.contains(initialGap));
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("changed:3", "inserted:4:2"), notifier2.events);

		// Case 3: All-filtered page with intersection -> gap removed, data updated, no notifyItemRangeInserted
		Status skip4=Status.ofFake("s1e", "skip4", Instant.now());
		RecordingGapNotifier notifier3=new RecordingGapNotifier();

		HomeTimelineFragment.TopGapInsertionResult res3=HomeTimelineFragment.applyTopGapInsertion(
				List.of(skip4),
				true,
				displayItems,
				data,
				displayItems.indexOf(initialGap),
				0,
				2,
				s->false,
				s->List.of(nonGap(s.id)),
				null,
				null,
				tracker,
				notifier3
		);

		assertEquals(List.of(skip4), res3.insertedPosts);
		assertEquals(0, res3.addedItemCount);
		assertTrue(res3.gapRemoved);
		assertEquals(List.of(top, skip4, keep, skip3, skip1, skip2, bottom), data);
		assertEquals(4, displayItems.size());
		assertFalse(tracker.contains(initialGap));
		assertTrue(tracker.isEmpty());
		assertTrackerMatchesList(tracker, displayItems);
		assertEquals(List.of("removed:3"), notifier3.events);
	}
}
