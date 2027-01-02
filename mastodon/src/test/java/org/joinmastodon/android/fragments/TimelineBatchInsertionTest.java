package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.HomeTimelineFragment.GapAdapterNotifier;
import org.joinmastodon.android.fragments.HomeTimelineFragment.TopGapInsertionResult;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit and regression tests for batched timeline list insertions in
 * {@link BaseStatusListFragment#prependItems} and both branches of
 * {@link HomeTimelineFragment#onGapClick}.
 */
public class TimelineBatchInsertionTest{

	private static final class FakeDisplayItem extends StatusDisplayItem{
		final String label;
		final Type type;

		FakeDisplayItem(String parentID, String label, Type type){
			super(parentID, null, null);
			this.label=label;
			this.type=type;
		}

		@Override
		public Type getType(){
			return type;
		}

		@Override
		public String toString(){
			return label;
		}
	}

	/**
	 * ArrayList subclass that counts structural shift operations and total shifted trailing elements.
	 * Disallows subList mutations by throwing if a subList is used to mutate the backing list.
	 */
	private static final class ShiftCountingArrayList<E> extends ArrayList<E>{
		int shiftOperationCount;
		long totalShiftedElements;
		int addAllAtIndexCalls;

		ShiftCountingArrayList(){
			super();
		}

		ShiftCountingArrayList(int initialCapacity){
			super(initialCapacity);
		}

		ShiftCountingArrayList(Collection<? extends E> c){
			super(c);
		}

		void resetCounters(){
			shiftOperationCount=0;
			totalShiftedElements=0;
			addAllAtIndexCalls=0;
		}

		@Override
		public void add(int index, E element){
			int shifted=size()-index;
			if(shifted>0){
				shiftOperationCount++;
				totalShiftedElements+=shifted;
			}
			super.add(index, element);
		}

		@Override
		public boolean addAll(int index, Collection<? extends E> c){
			addAllAtIndexCalls++;
			int shifted=size()-index;
			if(shifted>0 && !c.isEmpty()){
				shiftOperationCount++;
				totalShiftedElements+=shifted;
			}
			return super.addAll(index, c);
		}

		@Override
		public E remove(int index){
			int shifted=size()-index-1;
			if(shifted>0){
				shiftOperationCount++;
				totalShiftedElements+=shifted;
			}
			return super.remove(index);
		}

		@Override
		public List<E> subList(int fromIndex, int toIndex){
			throw new AssertionError("Direct subList mutation must not be used in batched insertion paths");
		}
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

	private static Status fakeStatus(String id){
		return Status.ofFake(id, "body "+id, Instant.now());
	}

	private static List<StatusDisplayItem> buildRows(Status s, int rowsPerStatus){
		List<StatusDisplayItem> rows=new ArrayList<>(rowsPerStatus);
		for(int i=0; i<rowsPerStatus; i++){
			rows.add(new FakeDisplayItem(s.id, s.id+"#"+i, StatusDisplayItem.Type.TEXT));
		}
		return rows;
	}

	private static List<String> labelsOf(List<StatusDisplayItem> items){
		List<String> out=new ArrayList<>(items.size());
		for(StatusDisplayItem item:items){
			out.add(((FakeDisplayItem)item).label);
		}
		return out;
	}

	private static List<String> idsOf(List<Status> statuses){
		List<String> out=new ArrayList<>(statuses.size());
		for(Status s:statuses){
			out.add(s.id);
		}
		return out;
	}

	// ---- BaseStatusListFragment.batchPrependDisplayItems ----

	@Test
	public void prependItemsPreservesOrderPopulatesNestedQuotesAndNotifiesOnce(){
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>();
		displayItems.add(new FakeDisplayItem("old1", "old1#0", StatusDisplayItem.Type.TEXT));
		displayItems.add(new FakeDisplayItem("old1", "old1#1", StatusDisplayItem.Type.TEXT));
		displayItems.resetCounters();

		List<Status> incoming=List.of(fakeStatus("new1"), fakeStatus("skip"), fakeStatus("new2"));
		List<StatusDisplayItem> populated=new ArrayList<>();
		List<String> notifications=new ArrayList<>();

		ArrayList<StatusDisplayItem> added=BaseStatusListFragment.batchPrependDisplayItems(
				incoming,
				displayItems,
				s->!"skip".equals(s.id),
				s->buildRows(s, 3),
				populated::addAll,
				true,
				(start, count)->notifications.add(start+":"+count)
		);

		assertEquals(6, added.size());
		assertEquals(
				List.of("new1#0", "new1#1", "new1#2", "new2#0", "new2#1", "new2#2", "old1#0", "old1#1"),
				labelsOf(displayItems)
		);
		assertEquals(labelsOf(added), labelsOf(populated));
		assertEquals(List.of("0:6"), notifications);
		assertEquals(1, displayItems.addAllAtIndexCalls);
		assertEquals(1, displayItems.shiftOperationCount);
		assertEquals(2L, displayItems.totalShiftedElements);
	}

	@Test
	public void prependItemsSkipsNotificationWhenNotifyIsFalse(){
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>();
		displayItems.add(new FakeDisplayItem("old1", "old1#0", StatusDisplayItem.Type.TEXT));
		displayItems.resetCounters();

		List<String> notifications=new ArrayList<>();
		AtomicInteger populatedCount=new AtomicInteger();

		BaseStatusListFragment.batchPrependDisplayItems(
				List.of(fakeStatus("new1")),
				displayItems,
				s->true,
				s->buildRows(s, 2),
				items->populatedCount.addAndGet(items.size()),
				false,
				(start, count)->notifications.add(start+":"+count)
		);

		assertEquals(List.of("new1#0", "new1#1", "old1#0"), labelsOf(displayItems));
		assertEquals(2, populatedCount.get());
		assertTrue(notifications.isEmpty());
	}

	@Test
	public void prependItemsSkipsAddAllWhenBatchIsEmptyOrAllFilteredOut(){
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>();
		displayItems.add(new FakeDisplayItem("old1", "old1#0", StatusDisplayItem.Type.TEXT));
		displayItems.resetCounters();

		AtomicBoolean populatedCalled=new AtomicBoolean();
		List<String> notifications=new ArrayList<>();

		// Empty input
		ArrayList<StatusDisplayItem> emptyResult=BaseStatusListFragment.batchPrependDisplayItems(
				Collections.emptyList(),
				displayItems,
				s->true,
				s->buildRows((Status)s, 2),
				items->populatedCalled.set(true),
				true,
				(start, count)->notifications.add(start+":"+count)
		);
		assertTrue(emptyResult.isEmpty());
		assertEquals(0, displayItems.addAllAtIndexCalls);
		assertEquals(0, displayItems.shiftOperationCount);
		assertFalse(populatedCalled.get());
		assertTrue(notifications.isEmpty());

		// All excluded by shouldIncludeItemInList
		ArrayList<StatusDisplayItem> filteredResult=BaseStatusListFragment.batchPrependDisplayItems(
				List.of(fakeStatus("f1"), fakeStatus("f2")),
				displayItems,
				s->false,
				s->buildRows(s, 2),
				items->populatedCalled.set(true),
				true,
				(start, count)->notifications.add(start+":"+count)
		);
		assertTrue(filteredResult.isEmpty());
		assertEquals(List.of("old1#0"), labelsOf(displayItems));
		assertEquals(0, displayItems.addAllAtIndexCalls);
		assertEquals(0, displayItems.shiftOperationCount);
		assertFalse(populatedCalled.get());
		assertTrue(notifications.isEmpty());
	}

	// ---- HomeTimelineFragment.applyBelowGapInsertion ----

	@Test
	public void belowGapInsertionPreservesOrderStopsAtIntersectionAndNotifiesAdapter(){
		ShiftCountingArrayList<Status> data=new ShiftCountingArrayList<>(List.of(
				fakeStatus("above1"),
				fakeStatus("gapPost"),
				fakeStatus("below1")
		));
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>(List.of(
				new FakeDisplayItem("above1", "above1#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP),
				new FakeDisplayItem("below1", "below1#0", StatusDisplayItem.Type.TEXT)
		));
		data.resetCounters();
		displayItems.resetCounters();

		RecordingGapNotifier notifier=new RecordingGapNotifier();
		int gapPos=2;
		int gapPostIndex=1;
		Set<String> idsBelowGap=Set.of("below1");
		List<Status> filteredResult=List.of(fakeStatus("mid1"), fakeStatus("mid2"), fakeStatus("below1"), fakeStatus("ignoredAfter"));

		ArrayList<Status> inserted=HomeTimelineFragment.applyBelowGapInsertion(
				filteredResult,
				idsBelowGap,
				displayItems,
				data,
				gapPos,
				gapPostIndex,
				s->buildRows(s, 2),
				notifier
		);

		assertEquals(List.of("mid1", "mid2"), idsOf(inserted));
		assertEquals(List.of("above1", "gapPost", "mid1", "mid2", "below1"), idsOf(data));
		assertEquals(
				List.of("above1#0", "gapPost#0", "mid1#0", "mid1#1", "mid2#0", "mid2#1", "below1#0"),
				labelsOf(displayItems)
		);
		assertEquals(List.of("changed:2", "inserted:3:3"), notifier.events);
		assertEquals(1, displayItems.addAllAtIndexCalls);
		assertEquals(1, data.addAllAtIndexCalls);
	}

	@Test
	public void belowGapInsertionRemovesGapAndSkipsAddAllWhenFilteredEmpty(){
		ShiftCountingArrayList<Status> data=new ShiftCountingArrayList<>(List.of(
				fakeStatus("gapPost"),
				fakeStatus("below1")
		));
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP),
				new FakeDisplayItem("below1", "below1#0", StatusDisplayItem.Type.TEXT)
		));
		data.resetCounters();
		displayItems.resetCounters();

		RecordingGapNotifier notifier=new RecordingGapNotifier();
		ArrayList<Status> inserted=HomeTimelineFragment.applyBelowGapInsertion(
				Collections.emptyList(),
				Set.of("below1"),
				displayItems,
				data,
				1,
				0,
				s->buildRows(s, 2),
				notifier
		);

		assertTrue(inserted.isEmpty());
		assertEquals(List.of("gapPost", "below1"), idsOf(data));
		assertEquals(List.of("gapPost#0", "below1#0"), labelsOf(displayItems));
		assertEquals(List.of("removed:1"), notifier.events);
		assertEquals(0, displayItems.addAllAtIndexCalls);
		assertEquals(0, data.addAllAtIndexCalls);
	}

	// ---- HomeTimelineFragment.applyTopGapInsertion ----

	@Test
	public void topGapInsertionMatchesLegacyReverseOrderWithIntersection(){
		ShiftCountingArrayList<Status> data=new ShiftCountingArrayList<>(List.of(
				fakeStatus("above1"),
				fakeStatus("gapPost"),
				fakeStatus("below1")
		));
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>(List.of(
				new FakeDisplayItem("above1", "above1#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP),
				new FakeDisplayItem("below1", "below1#0", StatusDisplayItem.Type.TEXT)
		));
		data.resetCounters();
		displayItems.resetCounters();

		List<Status> toInsert=List.of(fakeStatus("mid1"), fakeStatus("mid2"), fakeStatus("mid3"));

		// Compute legacy reverse-loop expected order for comparison
		List<Status> legacyData=new ArrayList<>(data);
		List<StatusDisplayItem> legacyDisplay=new ArrayList<>(displayItems);
		List<StatusDisplayItem> legacyTarget=legacyDisplay.subList(3, 3);
		List<Status> legacyPosts=legacyData.subList(2, 2);
		for(int i=toInsert.size()-1; i>=0; i--){
			Status s=toInsert.get(i);
			legacyTarget.addAll(0, buildRows(s, 2));
			legacyPosts.add(0, s);
		}
		legacyDisplay.remove(2);

		RecordingGapNotifier notifier=new RecordingGapNotifier();
		AtomicBoolean gapRemovedCallbackRan=new AtomicBoolean();
		AtomicBoolean gapKeptCallbackRan=new AtomicBoolean();

		TopGapInsertionResult result=HomeTimelineFragment.applyTopGapInsertion(
				toInsert,
				true,
				displayItems,
				data,
				2,
				1,
				s->buildRows(s, 2),
				()->gapRemovedCallbackRan.set(true),
				()->gapKeptCallbackRan.set(true),
				notifier
		);

		assertTrue(result.gapRemoved);
		assertEquals(6, result.addedItemCount);
		assertEquals(List.of("mid1", "mid2", "mid3"), idsOf(result.insertedPosts));
		assertEquals(idsOf(legacyData), idsOf(data));
		assertEquals(labelsOf(legacyDisplay), labelsOf(displayItems));
		assertTrue(gapRemovedCallbackRan.get());
		assertFalse(gapKeptCallbackRan.get());
		assertEquals(List.of("removed:2", "inserted:2:6"), notifier.events);
		assertEquals(1, displayItems.addAllAtIndexCalls);
		assertEquals(1, data.addAllAtIndexCalls);
	}

	@Test
	public void topGapInsertionKeepsGapWhenNoIntersection(){
		ShiftCountingArrayList<Status> data=new ShiftCountingArrayList<>(List.of(
				fakeStatus("gapPost"),
				fakeStatus("below1")
		));
		ShiftCountingArrayList<StatusDisplayItem> displayItems=new ShiftCountingArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP),
				new FakeDisplayItem("below1", "below1#0", StatusDisplayItem.Type.TEXT)
		));
		data.resetCounters();
		displayItems.resetCounters();

		RecordingGapNotifier notifier=new RecordingGapNotifier();
		AtomicBoolean gapKeptCallbackRan=new AtomicBoolean();

		TopGapInsertionResult result=HomeTimelineFragment.applyTopGapInsertion(
				List.of(fakeStatus("mid1"), fakeStatus("mid2")),
				false,
				displayItems,
				data,
				1,
				0,
				s->buildRows(s, 2),
				null,
				()->gapKeptCallbackRan.set(true),
				notifier
		);

		assertFalse(result.gapRemoved);
		assertEquals(4, result.addedItemCount);
		assertTrue(gapKeptCallbackRan.get());
		assertEquals(List.of("gapPost", "mid1", "mid2", "below1"), idsOf(data));
		assertEquals(
				List.of("gapPost#0", "GAP", "mid1#0", "mid1#1", "mid2#0", "mid2#1", "below1#0"),
				labelsOf(displayItems)
		);
		assertEquals(List.of("changed:1", "inserted:2:4"), notifier.events);
		assertEquals(1, displayItems.addAllAtIndexCalls);
		assertEquals(1, displayItems.shiftOperationCount);
		assertEquals(1, data.addAllAtIndexCalls);
	}

	@Test
	public void topGapInsertionSkipsAddAllWhenFilteredEmpty(){
		// Case 1: foundIntersection = true
		ShiftCountingArrayList<Status> data1=new ShiftCountingArrayList<>(List.of(fakeStatus("gapPost"), fakeStatus("below1")));
		ShiftCountingArrayList<StatusDisplayItem> display1=new ShiftCountingArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP),
				new FakeDisplayItem("below1", "below1#0", StatusDisplayItem.Type.TEXT)
		));
		data1.resetCounters();
		display1.resetCounters();
		RecordingGapNotifier notifier1=new RecordingGapNotifier();

		TopGapInsertionResult res1=HomeTimelineFragment.applyTopGapInsertion(
				Collections.emptyList(), true, display1, data1, 1, 0, s->buildRows(s, 2), null, null, notifier1
		);
		assertTrue(res1.gapRemoved);
		assertEquals(0, res1.addedItemCount);
		assertTrue(res1.insertedPosts.isEmpty());
		assertEquals(List.of("gapPost#0", "below1#0"), labelsOf(display1));
		assertEquals(List.of("removed:1"), notifier1.events);
		assertEquals(0, display1.addAllAtIndexCalls);
		assertEquals(0, data1.addAllAtIndexCalls);

		// Case 2: foundIntersection = false
		ShiftCountingArrayList<Status> data2=new ShiftCountingArrayList<>(List.of(fakeStatus("gapPost"), fakeStatus("below1")));
		ShiftCountingArrayList<StatusDisplayItem> display2=new ShiftCountingArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP),
				new FakeDisplayItem("below1", "below1#0", StatusDisplayItem.Type.TEXT)
		));
		data2.resetCounters();
		display2.resetCounters();
		RecordingGapNotifier notifier2=new RecordingGapNotifier();

		TopGapInsertionResult res2=HomeTimelineFragment.applyTopGapInsertion(
				Collections.emptyList(), false, display2, data2, 1, 0, s->buildRows(s, 2), null, null, notifier2
		);
		assertFalse(res2.gapRemoved);
		assertEquals(0, res2.addedItemCount);
		assertTrue(res2.insertedPosts.isEmpty());
		assertEquals(List.of("gapPost#0", "GAP", "below1#0"), labelsOf(display2));
		assertEquals(List.of("changed:1"), notifier2.events);
		assertEquals(0, display2.addAllAtIndexCalls);
		assertEquals(0, data2.addAllAtIndexCalls);
	}

	@Test
	public void lastGapExpansionNotifiesUnOffsetChildIndicesWithinBounds(){
		// Empty below-gap removal at the final child adapter index
		List<Status> emptyData=new ArrayList<>(List.of(fakeStatus("gapPost")));
		List<StatusDisplayItem> emptyDisplay=new ArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP)
		));
		RecordingGapNotifier emptyNotifier=new RecordingGapNotifier();
		HomeTimelineFragment.applyBelowGapInsertion(
				Collections.emptyList(),
				Collections.emptySet(),
				emptyDisplay,
				emptyData,
				1,
				0,
				s->buildRows(s, 2),
				emptyNotifier
		);
		assertEquals(List.of("gapPost#0"), labelsOf(emptyDisplay));
		assertEquals(List.of("removed:1"), emptyNotifier.events);

		// Non-empty below-gap insertion at the final child adapter index
		List<Status> belowData=new ArrayList<>(List.of(fakeStatus("gapPost")));
		List<StatusDisplayItem> belowDisplay=new ArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP)
		));
		RecordingGapNotifier belowNotifier=new RecordingGapNotifier();
		HomeTimelineFragment.applyBelowGapInsertion(
				List.of(fakeStatus("tail1")),
				Collections.emptySet(),
				belowDisplay,
				belowData,
				1,
				0,
				s->buildRows(s, 2),
				belowNotifier
		);
		assertEquals(List.of("gapPost#0", "tail1#0", "tail1#1"), labelsOf(belowDisplay));
		assertEquals(List.of("changed:1", "inserted:2:1"), belowNotifier.events);

		// Top-gap insertion with intersection at the final child adapter index
		List<Status> topData=new ArrayList<>(List.of(fakeStatus("gapPost")));
		List<StatusDisplayItem> topDisplay=new ArrayList<>(List.of(
				new FakeDisplayItem("gapPost", "gapPost#0", StatusDisplayItem.Type.TEXT),
				new FakeDisplayItem("gapPost", "GAP", StatusDisplayItem.Type.GAP)
		));
		RecordingGapNotifier topNotifier=new RecordingGapNotifier();
		TopGapInsertionResult topResult=HomeTimelineFragment.applyTopGapInsertion(
				List.of(fakeStatus("tail1")),
				true,
				topDisplay,
				topData,
				1,
				0,
				s->buildRows(s, 2),
				null,
				null,
				topNotifier
		);
		assertTrue(topResult.gapRemoved);
		assertEquals(List.of("gapPost#0", "tail1#0", "tail1#1"), labelsOf(topDisplay));
		assertEquals(List.of("removed:1", "inserted:1:2"), topNotifier.events);
	}

	// ---- Shift-count regression tests (fail if per-status shifts return) ----

	@Test
	public void shiftCountRegressionPrependAndBothGapPathsStayLinearInBatch(){
		int existingStatuses=400;
		int rowsPerStatus=3;
		int existingDisplayCount=existingStatuses*rowsPerStatus; // 1200
		int batchSize=40;

		List<Status> batch=new ArrayList<>(batchSize);
		for(int i=0; i<batchSize; i++){
			batch.add(fakeStatus("new_"+i));
		}

		// 1) prependItems: must perform exactly 1 shift of existingDisplayCount elements
		ShiftCountingArrayList<StatusDisplayItem> prependDisplay=new ShiftCountingArrayList<>(existingDisplayCount);
		for(int i=0; i<existingStatuses; i++){
			prependDisplay.addAll(buildRows(fakeStatus("old_"+i), rowsPerStatus));
		}
		prependDisplay.resetCounters();

		BaseStatusListFragment.batchPrependDisplayItems(
				batch, prependDisplay, s->true, s->buildRows(s, rowsPerStatus), items->{}, true, (start, count)->{}
		);
		assertEquals("prependItems must batch into a single displayItems.addAll", 1, prependDisplay.shiftOperationCount);
		assertEquals("prependItems must shift existing tail only once (O(M), not O(K*M))",
				existingDisplayCount, prependDisplay.totalShiftedElements);

		// 2) below-gap insertion: at most 2 displayItems shifts (1 remove + 1 batch addAll) and 1 data shift
		ShiftCountingArrayList<Status> belowData=new ShiftCountingArrayList<>(existingStatuses);
		ShiftCountingArrayList<StatusDisplayItem> belowDisplay=new ShiftCountingArrayList<>(existingDisplayCount+1);
		int gapPostIdx=5;
		for(int i=0; i<existingStatuses; i++){
			Status s=fakeStatus("old_"+i);
			belowData.add(s);
			belowDisplay.addAll(buildRows(s, rowsPerStatus));
			if(i==gapPostIdx)
				belowDisplay.add(new FakeDisplayItem(s.id, "GAP", StatusDisplayItem.Type.GAP));
		}
		int gapPos=(gapPostIdx+1)*rowsPerStatus;
		int tailDisplayCount=belowDisplay.size()-gapPos-1;
		int tailDataCount=belowData.size()-(gapPostIdx+1);
		belowData.resetCounters();
		belowDisplay.resetCounters();

		HomeTimelineFragment.applyBelowGapInsertion(
				batch, new HashSet<>(), belowDisplay, belowData, gapPos, gapPostIdx,
				s->buildRows(s, rowsPerStatus), new RecordingGapNotifier()
		);
		assertEquals("below-gap must do 1 remove + 1 batch addAll on displayItems", 2, belowDisplay.shiftOperationCount);
		assertEquals("below-gap displayItems element shifts must be 2 * tail, not O(K * tail)",
				2L*tailDisplayCount, belowDisplay.totalShiftedElements);
		assertEquals("below-gap must do 1 batch addAll on data", 1, belowData.shiftOperationCount);
		assertEquals(tailDataCount, belowData.totalShiftedElements);

		// 3) top-gap insertion (foundIntersection = true): 1 batch addAll + 1 remove on displayItems, 1 batch addAll on data
		ShiftCountingArrayList<Status> topData=new ShiftCountingArrayList<>(existingStatuses);
		ShiftCountingArrayList<StatusDisplayItem> topDisplay=new ShiftCountingArrayList<>(existingDisplayCount+1);
		for(int i=0; i<existingStatuses; i++){
			Status s=fakeStatus("old_"+i);
			topData.add(s);
			topDisplay.addAll(buildRows(s, rowsPerStatus));
			if(i==gapPostIdx)
				topDisplay.add(new FakeDisplayItem(s.id, "GAP", StatusDisplayItem.Type.GAP));
		}
		topData.resetCounters();
		topDisplay.resetCounters();

		HomeTimelineFragment.applyTopGapInsertion(
				batch, true, topDisplay, topData, gapPos, gapPostIdx,
				s->buildRows(s, rowsPerStatus), null, null, new RecordingGapNotifier()
		);
		assertEquals("top-gap with intersection must do 1 batch addAll + 1 remove on displayItems", 2, topDisplay.shiftOperationCount);
		assertTrue("top-gap displayItems shifts must stay O(M + B), not O(K * M)",
				topDisplay.totalShiftedElements<=2L*tailDisplayCount+(long)batchSize*rowsPerStatus);
		assertEquals("top-gap must do 1 batch addAll on data", 1, topData.shiftOperationCount);
		assertEquals(tailDataCount, topData.totalShiftedElements);
	}

	@Test
	public void batchedPathsEliminateQuadraticElementShiftsComparedToPerStatusBaseline(){
		int existingStatuses=400;
		int rowsPerStatus=4;
		int batchSize=40;

		List<Status> existingList=new ArrayList<>(existingStatuses);
		List<StatusDisplayItem> existingDisplayTemplate=new ArrayList<>(existingStatuses*rowsPerStatus);
		for(int i=0; i<existingStatuses; i++){
			Status s=fakeStatus("old_"+i);
			existingList.add(s);
			existingDisplayTemplate.addAll(buildRows(s, rowsPerStatus));
		}
		List<Status> batch=new ArrayList<>(batchSize);
		for(int i=0; i<batchSize; i++){
			batch.add(fakeStatus("new_"+i));
		}

		// Legacy per-status prepend baseline
		ShiftCountingArrayList<StatusDisplayItem> baselinePrepend=new ShiftCountingArrayList<>(existingDisplayTemplate);
		baselinePrepend.resetCounters();
		int offset=0;
		for(Status s:batch){
			List<StatusDisplayItem> rows=buildRows(s, rowsPerStatus);
			baselinePrepend.addAll(offset, rows);
			offset+=rows.size();
		}

		// Batched prepend
		ShiftCountingArrayList<StatusDisplayItem> batchedPrepend=new ShiftCountingArrayList<>(existingDisplayTemplate);
		batchedPrepend.resetCounters();
		BaseStatusListFragment.batchPrependDisplayItems(
				batch, batchedPrepend, s->true, s->buildRows(s, rowsPerStatus), items->{}, true, (start, count)->{}
		);

		assertEquals(labelsOf(baselinePrepend), labelsOf(batchedPrepend));
		assertEquals(batchSize, baselinePrepend.shiftOperationCount);
		assertEquals(1, batchedPrepend.shiftOperationCount);
		assertEquals((long)batchSize*existingDisplayTemplate.size(), baselinePrepend.totalShiftedElements);
		assertEquals((long)existingDisplayTemplate.size(), batchedPrepend.totalShiftedElements);
		assertTrue("Batched prepend must reduce shifted elements by at least "+batchSize+"x",
				batchedPrepend.totalShiftedElements*batchSize<=baselinePrepend.totalShiftedElements);
	}
}
