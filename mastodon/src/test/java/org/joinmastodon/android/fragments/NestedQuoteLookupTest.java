package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.BaseStatusListFragment.NestedQuoteLoader;
import org.joinmastodon.android.model.Quote;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.NestedQuoteStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.SpoilerStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link BaseStatusListFragment.NestedQuoteLoader}: batched lookup,
 * 40-ID chunking, spoiler recursion, in-flight deduplication, error cleanup, and
 * cancellation on list clear.
 */
public class NestedQuoteLookupTest{

	private static final class DispatchedChunk{
		final List<String> ids;
		final int generation;

		DispatchedChunk(List<String> ids, int generation){
			this.ids=ids;
			this.generation=generation;
		}
	}

	private static Status fakeStatus(String id){
		return Status.ofFake(id, "body "+id, Instant.now());
	}

	private static NestedQuoteStatusDisplayItem unresolvedQuoteItem(String parentID, String quotedStatusID){
		Quote quote=new Quote();
		quote.state=Quote.State.ACCEPTED;
		quote.quotedStatusId=quotedStatusID;
		return new NestedQuoteStatusDisplayItem(parentID, null, null, quotedStatusID, quote);
	}

	private static SpoilerStatusDisplayItem spoilerWrapping(String parentID, StatusDisplayItem... children){
		Status host=fakeStatus(parentID);
		SpoilerStatusDisplayItem spoiler=new SpoilerStatusDisplayItem(
				parentID, null, null, "CW", host, host, StatusDisplayItem.Type.SPOILER, Status.SpoilerType.CONTENT_WARNING);
		for(StatusDisplayItem child:children){
			spoiler.contentItems.add(child);
		}
		return spoiler;
	}

	@Test
	public void batchesPageIntoChunksOfAtMost40AndResolvesAllItemsIncludingSpoilers(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		List<StatusDisplayItem> items=new ArrayList<>();
		List<NestedQuoteStatusDisplayItem> allQuoteItems=new ArrayList<>();
		// 85 unique unresolved IDs: 80 top-level + 5 inside nested spoilers -> ceil(85 / 40) = 3 chunks (40, 40, 5)
		for(int i=0;i<80;i++){
			NestedQuoteStatusDisplayItem nq=unresolvedQuoteItem("post_"+i, "q_"+i);
			items.add(nq);
			allQuoteItems.add(nq);
		}
		for(int i=80;i<85;i++){
			NestedQuoteStatusDisplayItem nq=unresolvedQuoteItem("post_"+i, "q_"+i);
			// Wrap last two inside a nested spoiler to verify deep recursion
			StatusDisplayItem wrapped=i>=83
					? spoilerWrapping("post_"+i, spoilerWrapping("post_"+i+"_inner", nq))
					: spoilerWrapping("post_"+i, nq);
			items.add(wrapped);
			allQuoteItems.add(nq);
		}

		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.populate(items, rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));

		assertEquals(0, rebound.size());
		assertEquals(3, dispatched.size());
		assertEquals(40, dispatched.get(0).ids.size());
		assertEquals(40, dispatched.get(1).ids.size());
		assertEquals(5, dispatched.get(2).ids.size());
		assertEquals(85, loader.inFlightIdCount());

		// Complete all 3 chunks
		for(DispatchedChunk dc:dispatched){
			List<Status> response=new ArrayList<>(dc.ids.size());
			for(String id:dc.ids){
				response.add(fakeStatus(id));
			}
			loader.onChunkSuccess(dc.ids, response, dc.generation, rebound::add);
		}

		assertEquals(0, loader.inFlightIdCount());
		assertEquals(85, knownStatuses.size());
		assertEquals(85, rebound.size());
		for(NestedQuoteStatusDisplayItem nq:allQuoteItems){
			Status expected=knownStatuses.get(nq.statusID);
			assertSame(expected, nq.status);
			assertSame(expected, nq.quote.quotedStatus);
		}
	}

	@Test
	public void exactChunkBoundariesMatchCeilDiv40(){
		int[] counts={0, 1, 39, 40, 41, 80, 200};
		int[] expectedChunks={0, 1, 1, 1, 2, 2, 5};
		for(int c=0;c<counts.length;c++){
			HashMap<String, Status> knownStatuses=new HashMap<>();
			NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);
			List<StatusDisplayItem> items=new ArrayList<>();
			for(int i=0;i<counts[c];i++){
				items.add(unresolvedQuoteItem("p_"+i, "q_"+i));
			}
			List<List<String>> chunks=new ArrayList<>();
			loader.populate(items, nq->{}, (chunk, gen)->chunks.add(chunk));

			assertEquals("chunk count for U="+counts[c], expectedChunks[c], chunks.size());
			Set<String> seen=new HashSet<>();
			for(List<String> chunk:chunks){
				assertTrue("chunk exceeded 40 IDs", chunk.size()<=BaseStatusListFragment.NESTED_QUOTE_BATCH_SIZE);
				seen.addAll(chunk);
			}
			assertEquals(counts[c], seen.size());
		}
	}

	@Test
	public void cachedStatusesResolveSynchronouslyWithoutNetworkCalls(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		Status cached1=fakeStatus("q_1");
		Status cached2=fakeStatus("q_2");
		knownStatuses.put(cached1.id, cached1);
		knownStatuses.put(cached2.id, cached2);

		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);
		NestedQuoteStatusDisplayItem nq1=unresolvedQuoteItem("p1", "q_1");
		NestedQuoteStatusDisplayItem nq2=unresolvedQuoteItem("p2", "q_2");
		List<StatusDisplayItem> items=List.of(nq1, spoilerWrapping("p2", nq2));

		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.populate(items, rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));

		assertEquals(0, dispatched.size());
		assertEquals(0, loader.inFlightIdCount());
		assertEquals(List.of(nq1, nq2), rebound);
		assertSame(cached1, nq1.status);
		assertSame(cached1, nq1.quote.quotedStatus);
		assertSame(cached2, nq2.status);
		assertSame(cached2, nq2.quote.quotedStatus);
	}

	@Test
	public void duplicateIdsInSinglePassFetchOnceAndRebindEveryItem(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		NestedQuoteStatusDisplayItem nq1=unresolvedQuoteItem("p1", "shared_q");
		NestedQuoteStatusDisplayItem nq2=unresolvedQuoteItem("p2", "shared_q");
		NestedQuoteStatusDisplayItem nq3=unresolvedQuoteItem("p3", "shared_q");
		List<StatusDisplayItem> items=List.of(nq1, nq2, spoilerWrapping("p3", nq3));

		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.populate(items, rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));

		assertEquals(1, dispatched.size());
		assertEquals(List.of("shared_q"), dispatched.get(0).ids);

		Status resolved=fakeStatus("shared_q");
		loader.onChunkSuccess(dispatched.get(0).ids, List.of(resolved), dispatched.get(0).generation, rebound::add);

		assertEquals(0, loader.inFlightIdCount());
		assertEquals(List.of(nq1, nq2, nq3), rebound);
		assertSame(resolved, nq1.status);
		assertSame(resolved, nq2.status);
		assertSame(resolved, nq3.status);
	}

	@Test
	public void overlappingCallsDeduplicateInFlightIdsAndRebindAllWaiters(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		NestedQuoteStatusDisplayItem firstCallItem=unresolvedQuoteItem("p1", "q_shared");
		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();

		// First call triggers fetch for q_shared
		loader.populate(List.of(firstCallItem), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());
		assertEquals(List.of("q_shared"), dispatched.get(0).ids);

		// Second overlapping call references q_shared (in flight) AND q_new (not yet in flight)
		NestedQuoteStatusDisplayItem secondCallShared=unresolvedQuoteItem("p2", "q_shared");
		NestedQuoteStatusDisplayItem secondCallNew=unresolvedQuoteItem("p3", "q_new");
		loader.populate(List.of(secondCallShared, secondCallNew), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));

		assertEquals(2, dispatched.size());
		assertEquals(List.of("q_new"), dispatched.get(1).ids);
		assertEquals(2, loader.inFlightIdCount());

		// Third overlapping call with only q_shared issues NO network request
		NestedQuoteStatusDisplayItem thirdCallShared=unresolvedQuoteItem("p4", "q_shared");
		loader.populate(List.of(thirdCallShared), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());

		// Completing first chunk populates and rebinds all three waiters for q_shared
		Status sharedStatus=fakeStatus("q_shared");
		loader.onChunkSuccess(dispatched.get(0).ids, List.of(sharedStatus), dispatched.get(0).generation, rebound::add);
		assertEquals(List.of(firstCallItem, secondCallShared, thirdCallShared), rebound);
		assertSame(sharedStatus, firstCallItem.status);
		assertSame(sharedStatus, secondCallShared.status);
		assertSame(sharedStatus, thirdCallShared.status);
		assertNull(secondCallNew.status);
		assertEquals(1, loader.inFlightIdCount());

		// Completing second chunk resolves q_new
		Status newStatus=fakeStatus("q_new");
		loader.onChunkSuccess(dispatched.get(1).ids, List.of(newStatus), dispatched.get(1).generation, rebound::add);
		assertEquals(4, rebound.size());
		assertSame(newStatus, secondCallNew.status);
		assertEquals(0, loader.inFlightIdCount());
	}

	@Test
	public void partialServerResponseCleansUpOmittedInFlightIds(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		NestedQuoteStatusDisplayItem nqFound=unresolvedQuoteItem("p1", "q_found");
		NestedQuoteStatusDisplayItem nqDeleted=unresolvedQuoteItem("p2", "q_deleted");
		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();

		loader.populate(List.of(nqFound, nqDeleted), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, loader.inFlightIdCount());

		Status found=fakeStatus("q_found");
		loader.onChunkSuccess(dispatched.get(0).ids, List.of(found), dispatched.get(0).generation, rebound::add);

		assertEquals(0, loader.inFlightIdCount());
		assertEquals(List.of(nqFound), rebound);
		assertSame(found, nqFound.status);
		assertNull(nqDeleted.status);
	}

	@Test
	public void errorClearsFailedChunkTrackingWithoutAffectingOtherInFlightChunks(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		List<StatusDisplayItem> items=new ArrayList<>();
		for(int i=0;i<45;i++){
			items.add(unresolvedQuoteItem("p_"+i, "q_"+i));
		}
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.populate(items, nq->{}, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(45, loader.inFlightIdCount());

		// Fail chunk 0 (40 IDs); chunk 1 (5 IDs) remains in flight
		loader.onChunkError(dispatched.get(0).ids, dispatched.get(0).generation);
		assertEquals(5, loader.inFlightIdCount());

		// Retrying an item from chunk 0 dispatches a new request, while an item from chunk 1 stays deduplicated
		NestedQuoteStatusDisplayItem retryFromChunk0=unresolvedQuoteItem("p_retry_0", "q_0");
		NestedQuoteStatusDisplayItem overlapFromChunk1=unresolvedQuoteItem("p_retry_42", "q_42");
		loader.populate(List.of(retryFromChunk0, overlapFromChunk1), nq->{}, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));

		assertEquals(3, dispatched.size());
		assertEquals(List.of("q_0"), dispatched.get(2).ids);
	}

	@Test
	public void clearCancelsInFlightTrackingIgnoresLateCallbacksAndAllowsCleanReload(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		NestedQuoteStatusDisplayItem oldItem=unresolvedQuoteItem("p_old", "q_1");
		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();

		loader.populate(List.of(oldItem), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());
		assertEquals(1, loader.inFlightIdCount());

		// Simulate BaseStatusListFragment.onClearItems()
		knownStatuses.clear();
		loader.clear();
		assertEquals(0, loader.inFlightIdCount());

		// Late callback from canceled request must be ignored
		loader.onChunkSuccess(dispatched.get(0).ids, List.of(fakeStatus("q_1")), dispatched.get(0).generation, rebound::add);
		assertTrue(knownStatuses.isEmpty());
		assertTrue(rebound.isEmpty());
		assertNull(oldItem.status);

		// Subsequent reload fetches q_1 cleanly
		NestedQuoteStatusDisplayItem newItem=unresolvedQuoteItem("p_new", "q_1");
		loader.populate(List.of(newItem), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(List.of("q_1"), dispatched.get(1).ids);

		Status reloaded=fakeStatus("q_1");
		loader.onChunkSuccess(dispatched.get(1).ids, List.of(reloaded), dispatched.get(1).generation, rebound::add);
		assertEquals(List.of(newItem), rebound);
		assertSame(reloaded, newItem.status);
		assertSame(reloaded, knownStatuses.get("q_1"));
	}

	@Test
	public void staleErrorCallbackAfterClearDoesNotClobberReloadedInFlightState(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		NestedQuoteStatusDisplayItem oldItem=unresolvedQuoteItem("p_old", "q_1");
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.populate(List.of(oldItem), nq->{}, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());

		// Clear and start a fresh fetch for the same ID
		loader.clear();
		NestedQuoteStatusDisplayItem newItem=unresolvedQuoteItem("p_new", "q_1");
		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		loader.populate(List.of(newItem), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(1, loader.inFlightIdCount());

		// Late error from the canceled generation must NOT remove the new in-flight entry
		loader.onChunkError(dispatched.get(0).ids, dispatched.get(0).generation);
		assertEquals(1, loader.inFlightIdCount());

		// Overlapping call for q_1 must still deduplicate against the new in-flight request
		NestedQuoteStatusDisplayItem overlapItem=unresolvedQuoteItem("p_overlap", "q_1");
		loader.populate(List.of(overlapItem), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());

		// Completing the new generation resolves both newItem and overlapItem
		Status reloaded=fakeStatus("q_1");
		loader.onChunkSuccess(dispatched.get(1).ids, List.of(reloaded), dispatched.get(1).generation, rebound::add);
		assertEquals(List.of(newItem, overlapItem), rebound);
		assertEquals(0, loader.inFlightIdCount());
	}

	@Test
	public void sameDisplayItemPassedTwiceWhileInFlightRebindsOnlyOnce(){
		HashMap<String, Status> knownStatuses=new HashMap<>();
		NestedQuoteLoader loader=new NestedQuoteLoader(knownStatuses);

		NestedQuoteStatusDisplayItem item=unresolvedQuoteItem("p1", "q_1");
		List<NestedQuoteStatusDisplayItem> rebound=new ArrayList<>();
		List<DispatchedChunk> dispatched=new ArrayList<>();

		loader.populate(List.of(item), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		loader.populate(List.of(item), rebound::add, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());

		Status resolved=fakeStatus("q_1");
		loader.onChunkSuccess(dispatched.get(0).ids, List.of(resolved), dispatched.get(0).generation, rebound::add);
		assertEquals(1, rebound.size());
		assertSame(item, rebound.get(0));
	}
}
