package org.joinmastodon.android.fragments;

import org.joinmastodon.android.fragments.BaseStatusListFragment.RelationshipLoader;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.TopLinksGrouping;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Unit and regression tests for {@link BaseStatusListFragment.RelationshipLoader}
 * and deferred snapshot relationship loading in {@link HomeSnapshotFillFragment},
 * {@link CatchUpFragment}, and {@link TopLinksFragment}.
 */
public class RelationshipLoaderTest{

	private static final class DispatchedChunk{
		final List<String> ids;
		final int generation;

		DispatchedChunk(List<String> ids, int generation){
			this.ids=ids;
			this.generation=generation;
		}
	}

	private static Relationship makeRelationship(String id, boolean following){
		Relationship r=new Relationship();
		r.id=id;
		r.following=following;
		return r;
	}

	private static Account makeAccount(String id, String username){
		Account a=new Account();
		a.id=id;
		a.username=username;
		a.displayName=username;
		a.acct=username+"@example.social";
		a.url="https://example.social/@"+username;
		return a;
	}

	private static Card makeCard(String url){
		Card c=new Card();
		c.url=url;
		c.title="Article";
		c.description="";
		c.type=Card.Type.LINK;
		return c;
	}

	private static Status makeStatus(String id, Account account, long epochMillis, Card card, String inReplyToId){
		Status s=new Status();
		s.id=id;
		s.account=account;
		s.createdAt=Instant.ofEpochMilli(epochMillis);
		s.url="https://example.social/@"+account.username+"/"+id;
		s.uri="https://example.social/users/"+account.username+"/statuses/"+id;
		s.card=card;
		s.content="";
		s.inReplyToId=inReplyToId;
		s.mentions=new ArrayList<>();
		s.tags=new ArrayList<>();
		s.mediaAttachments=new ArrayList<>();
		s.emojis=new ArrayList<>();
		return s;
	}

	private static Status makeBoost(String boostId, Account booster, long epochMillis, Status original){
		Status boost=makeStatus(boostId, booster, epochMillis, null, null);
		boost.reblog=original;
		boost.url=original.url;
		return boost;
	}

	private static String readSource(String relative) throws IOException{
		Path direct=Paths.get(relative);
		Path resolved=Files.exists(direct) ? direct : Paths.get("mastodon", relative);
		return new String(Files.readAllBytes(resolved), StandardCharsets.UTF_8);
	}

	private static String extractMethodBody(String source, String methodSignature){
		int start=source.indexOf(methodSignature);
		assertTrue("Expected method signature not found: "+methodSignature, start>=0);
		int openBrace=source.indexOf('{', start);
		assertTrue("Expected opening brace for: "+methodSignature, openBrace>=0);
		int depth=0;
		for(int i=openBrace;i<source.length();i++){
			char c=source.charAt(i);
			if(c=='{'){
				depth++;
			}else if(c=='}'){
				depth--;
				if(depth==0)
					return source.substring(openBrace+1, i);
			}
		}
		throw new AssertionError("Unclosed method body for: "+methodSignature);
	}

	// ---- RelationshipLoader unit tests ----

	@Test
	public void exactChunkBoundariesMatchCeilDiv40(){
		int[] counts={0, 1, 39, 40, 41, 80, 200};
		int[] expectedChunks={0, 1, 1, 1, 2, 2, 5};
		for(int c=0;c<counts.length;c++){
			HashMap<String, Relationship> relationships=new HashMap<>();
			RelationshipLoader loader=new RelationshipLoader(relationships);
			List<String> ids=new ArrayList<>(counts[c]);
			for(int i=0;i<counts[c];i++){
				ids.add("acct_"+i);
			}
			List<List<String>> chunks=new ArrayList<>();
			loader.load(ids, (chunk, gen)->chunks.add(chunk));

			assertEquals("chunk count for N="+counts[c], expectedChunks[c], chunks.size());
			Set<String> seen=new HashSet<>();
			for(List<String> chunk:chunks){
				assertTrue("chunk exceeded 40 IDs", chunk.size()<=BaseStatusListFragment.RELATIONSHIP_BATCH_SIZE);
				seen.addAll(chunk);
			}
			assertEquals(counts[c], seen.size());
			assertEquals(counts[c], loader.inFlightIdCount());
		}
	}

	@Test
	public void cachedRelationshipsSkipNetworkCalls(){
		HashMap<String, Relationship> relationships=new HashMap<>();
		relationships.put("a1", makeRelationship("a1", true));
		relationships.put("a2", makeRelationship("a2", false));

		RelationshipLoader loader=new RelationshipLoader(relationships);
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.load(List.of("a1", "a2", "a3"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));

		assertEquals(1, dispatched.size());
		assertEquals(List.of("a3"), dispatched.get(0).ids);
		assertEquals(1, loader.inFlightIdCount());
		assertTrue(loader.isInFlight("a3"));
		assertFalse(loader.isInFlight("a1"));
	}

	@Test
	public void overlappingCallsDeduplicateInFlightIds(){
		HashMap<String, Relationship> relationships=new HashMap<>();
		RelationshipLoader loader=new RelationshipLoader(relationships);
		List<DispatchedChunk> dispatched=new ArrayList<>();

		// First call requests a1 and a2
		loader.load(List.of("a1", "a2"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());
		assertEquals(List.of("a1", "a2"), dispatched.get(0).ids);
		assertEquals(2, loader.inFlightIdCount());

		// Overlapping call for a1 (in flight), a2 (in flight), and a3 (new) only requests a3
		loader.load(List.of("a1", "a2", "a3"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(List.of("a3"), dispatched.get(1).ids);
		assertEquals(3, loader.inFlightIdCount());

		// Third overlapping call with only in-flight IDs issues zero requests
		loader.load(List.of("a1", "a3"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());

		// Complete first chunk
		Relationship r1=makeRelationship("a1", true);
		Relationship r2=makeRelationship("a2", false);
		List<String> recorded=new ArrayList<>();
		Set<String> updated=loader.onChunkSuccess(
				dispatched.get(0).ids,
				List.of(r1, r2),
				dispatched.get(0).generation,
				r->recorded.add(r.id));

		assertNotNull(updated);
		assertEquals(Set.of("a1", "a2"), updated);
		assertEquals(List.of("a1", "a2"), recorded);
		assertSame(r1, relationships.get("a1"));
		assertSame(r2, relationships.get("a2"));
		assertEquals(1, loader.inFlightIdCount());
		assertTrue(loader.isInFlight("a3"));

		// Complete second chunk
		Relationship r3=makeRelationship("a3", true);
		Set<String> updated2=loader.onChunkSuccess(
				dispatched.get(1).ids,
				List.of(r3),
				dispatched.get(1).generation,
				r->recorded.add(r.id));
		assertEquals(Set.of("a3"), updated2);
		assertEquals(0, loader.inFlightIdCount());
	}

	@Test
	public void partialServerResponseCleansUpOmittedInFlightIds(){
		HashMap<String, Relationship> relationships=new HashMap<>();
		RelationshipLoader loader=new RelationshipLoader(relationships);
		List<DispatchedChunk> dispatched=new ArrayList<>();

		loader.load(List.of("found", "omitted"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, loader.inFlightIdCount());

		Relationship found=makeRelationship("found", true);
		Set<String> updated=loader.onChunkSuccess(dispatched.get(0).ids, List.of(found), dispatched.get(0).generation, null);
		assertEquals(Set.of("found"), updated);
		assertEquals(0, loader.inFlightIdCount());
		assertSame(found, relationships.get("found"));
		assertNull(relationships.get("omitted"));
	}

	@Test
	public void errorClearsFailedChunkTrackingWithoutAffectingOtherInFlightChunks(){
		HashMap<String, Relationship> relationships=new HashMap<>();
		RelationshipLoader loader=new RelationshipLoader(relationships);
		List<String> ids=new ArrayList<>();
		for(int i=0;i<45;i++){
			ids.add("acct_"+i);
		}
		List<DispatchedChunk> dispatched=new ArrayList<>();
		loader.load(ids, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(45, loader.inFlightIdCount());

		// Fail chunk 0 (40 IDs); chunk 1 (5 IDs) remains in flight
		loader.onChunkError(dispatched.get(0).ids, dispatched.get(0).generation);
		assertEquals(5, loader.inFlightIdCount());
		assertFalse(loader.isInFlight("acct_0"));
		assertTrue(loader.isInFlight("acct_42"));

		// Retry an ID from chunk 0 alongside an in-flight ID from chunk 1
		loader.load(List.of("acct_0", "acct_42"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(3, dispatched.size());
		assertEquals(List.of("acct_0"), dispatched.get(2).ids);
	}

	@Test
	public void cancelClearsInFlightIdsIgnoresStaleCallbacksAndAllowsRetry(){
		HashMap<String, Relationship> relationships=new HashMap<>();
		RelationshipLoader loader=new RelationshipLoader(relationships);
		List<DispatchedChunk> dispatched=new ArrayList<>();

		loader.load(List.of("acct_1", "acct_2"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());
		assertEquals(2, loader.inFlightIdCount());

		// Cancel in-flight requests
		loader.cancel();
		assertEquals(0, loader.inFlightIdCount());

		// Stale success callback after cancel must be ignored completely
		List<String> recorded=new ArrayList<>();
		Set<String> staleResult=loader.onChunkSuccess(
				dispatched.get(0).ids,
				List.of(makeRelationship("acct_1", true)),
				dispatched.get(0).generation,
				r->recorded.add(r.id));
		assertNull(staleResult);
		assertTrue(relationships.isEmpty());
		assertTrue(recorded.isEmpty());

		// Retry after cancel dispatches a fresh request
		loader.load(List.of("acct_1"), (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(List.of("acct_1"), dispatched.get(1).ids);
		assertEquals(1, loader.inFlightIdCount());

		// Stale error callback from generation 0 must NOT clear generation 1's in-flight entry
		loader.onChunkError(dispatched.get(0).ids, dispatched.get(0).generation);
		assertEquals(1, loader.inFlightIdCount());
		assertTrue(loader.isInFlight("acct_1"));

		// Completing the new generation succeeds cleanly
		Relationship fresh=makeRelationship("acct_1", true);
		Set<String> freshResult=loader.onChunkSuccess(
				dispatched.get(1).ids,
				List.of(fresh),
				dispatched.get(1).generation,
				r->recorded.add(r.id));
		assertEquals(Set.of("acct_1"), freshResult);
		assertSame(fresh, relationships.get("acct_1"));
		assertEquals(List.of("acct_1"), recorded);
		assertEquals(0, loader.inFlightIdCount());
	}

	// ---- Snapshot relationship selection & regression tests ----

	@Test
	public void catchUpSelectionExcludesBoostsAndReplies(){
		Account authorKeep=makeAccount("author_keep", "keep");
		Account booster=makeAccount("booster_drop", "booster");
		Account boostedAuthor=makeAccount("boosted_drop", "boosted");
		Account replier=makeAccount("replier_drop", "replier");

		Status original=makeStatus("1", authorKeep, 3000L, null, null);
		Status boost=makeBoost("2", booster, 2000L, makeStatus("20", boostedAuthor, 1500L, null, null));
		Status reply=makeStatus("3", replier, 1000L, null, "999");

		List<Status> filtered=CatchUpFragment.filterStatusesForCatchUp(List.of(original, boost, reply));
		Set<String> requestedIDs=HomeSnapshotFillFragment.collectAccountIDs(filtered);

		assertEquals(Set.of("author_keep"), requestedIDs);
	}

	@Test
	public void topLinksSelectionExcludesLinklessPostsAndHandlesTogglesWithoutRefetching(){
		Account linkAuthor1=makeAccount("link_1", "link1");
		Account linkAuthor2=makeAccount("link_2", "link2");
		Account singleAuthor=makeAccount("single_1", "single1");
		Account booster=makeAccount("booster_1", "booster1");
		Account boostedLinkAuthor=makeAccount("boosted_link", "boostedlink");
		Account plainAuthor=makeAccount("plain_drop", "plain");

		Status multi1=makeStatus("1", linkAuthor1, 5000L, makeCard("https://example.com/shared"), null);
		Status multi2=makeStatus("2", linkAuthor2, 4000L, makeCard("https://example.com/shared"), null);
		Status single=makeStatus("3", singleAuthor, 3000L, makeCard("https://example.com/solo"), null);
		Status boostedLink=makeBoost("4", booster, 2000L,
				makeStatus("40", boostedLinkAuthor, 1900L, makeCard("https://example.com/boosted-article"), null));
		Status plainPost=makeStatus("5", plainAuthor, 1000L, null, null);

		List<Status> rawData=List.of(multi1, multi2, single, boostedLink, plainPost);
		HashMap<String, Relationship> relationships=new HashMap<>();
		RelationshipLoader loader=new RelationshipLoader(relationships);
		List<DispatchedChunk> dispatched=new ArrayList<>();

		// 1. Initial load: includeBoosts=false, hideSingleSharerLinks=true -> only multiShared authors
		TopLinksGrouping.Result noBoostsResult=TopLinksGrouping.group(rawData, false, null);
		Set<String> multiOnlyIDs=HomeSnapshotFillFragment.collectAccountIDs(
				TopLinksFragment.collectVisiblePosts(noBoostsResult, true));
		assertEquals(Set.of("link_1", "link_2"), multiOnlyIDs);
		loader.load(multiOnlyIDs, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(1, dispatched.size());
		assertEquals(Set.of("link_1", "link_2"), new HashSet<>(dispatched.get(0).ids));

		// Complete initial batch so link_1 and link_2 are cached
		loader.onChunkSuccess(dispatched.get(0).ids,
				List.of(makeRelationship("link_1", true), makeRelationship("link_2", false)),
				dispatched.get(0).generation, null);

		// 2. Show single-sharer links -> loads only single_1 without re-fetching link_1/link_2
		Set<String> withSingleIDs=HomeSnapshotFillFragment.collectAccountIDs(
				TopLinksFragment.collectVisiblePosts(noBoostsResult, false));
		assertEquals(Set.of("link_1", "link_2", "single_1"), withSingleIDs);
		loader.load(withSingleIDs, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(2, dispatched.size());
		assertEquals(List.of("single_1"), dispatched.get(1).ids);
		loader.onChunkSuccess(dispatched.get(1).ids,
				List.of(makeRelationship("single_1", true)),
				dispatched.get(1).generation, null);

		// 3. Enable boosts -> loads only boosted_link without re-fetching existing authors or plain_drop
		TopLinksGrouping.Result withBoostsResult=TopLinksGrouping.group(rawData, true, null);
		Set<String> withBoostsIDs=HomeSnapshotFillFragment.collectAccountIDs(
				TopLinksFragment.collectVisiblePosts(withBoostsResult, false));
		assertEquals(Set.of("link_1", "link_2", "single_1", "boosted_link"), withBoostsIDs);
		assertFalse(withBoostsIDs.contains("plain_drop"));
		loader.load(withBoostsIDs, (chunk, gen)->dispatched.add(new DispatchedChunk(chunk, gen)));
		assertEquals(3, dispatched.size());
		assertEquals(List.of("boosted_link"), dispatched.get(2).ids);
	}

	@Test
	public void ingestDoesNotCallLoadRelationshipsAndLifecycleCancelsAreWired() throws IOException{
		String snapshotFillSrc=readSource("src/main/java/org/joinmastodon/android/fragments/HomeSnapshotFillFragment.java");
		String ingestBody=extractMethodBody(snapshotFillSrc, "protected void ingest(List<Status> page)");
		assertFalse("HomeSnapshotFillFragment.ingest must not call loadRelationships on unfiltered pages",
				ingestBody.contains("loadRelationships"));

		String snapshotDestroyBody=extractMethodBody(snapshotFillSrc, "public void onDestroyView()");
		assertTrue("HomeSnapshotFillFragment.onDestroyView must cancel relationship requests",
				snapshotDestroyBody.contains("cancelRelationshipRequests()"));

		String startFillBody=extractMethodBody(snapshotFillSrc, "protected void startFill()");
		assertTrue("HomeSnapshotFillFragment.startFill must cancel relationship requests",
				startFillBody.contains("cancelRelationshipRequests()"));

		String baseSrc=readSource("src/main/java/org/joinmastodon/android/fragments/BaseStatusListFragment.java");
		String baseDestroyBody=extractMethodBody(baseSrc, "public void onDestroyView()");
		assertTrue("BaseStatusListFragment.onDestroyView must cancel relationship requests",
				baseDestroyBody.contains("cancelRelationshipRequests()"));
		String baseClearBody=extractMethodBody(baseSrc, "public void onClearItems()");
		assertTrue("BaseStatusListFragment.onClearItems must cancel relationship requests",
				baseClearBody.contains("cancelRelationshipRequests()"));

		String homeSrc=readSource("src/main/java/org/joinmastodon/android/fragments/HomeTimelineFragment.java");
		String homeRefreshBody=extractMethodBody(homeSrc, "public void onRefresh()");
		assertTrue("HomeTimelineFragment.onRefresh must cancel relationship requests",
				homeRefreshBody.contains("cancelRelationshipRequests()"));
	}

	// ---- Before-and-after request count measurement tests ----

	@Test
	public void simulated15PageTopLinksFillDropsFrom15PerPageCallsToMinimalRetainedBatches(){
		// 15 pages x 40 posts = 600 posts, 10% (60 posts) contain external links -> 60 unique retained authors
		final int pages=15;
		final int pageSize=40;
		List<List<Status>> timelinePages=new ArrayList<>(pages);
		long baseTime=1_700_000_000_000L;
		int postSeq=0;
		for(int p=0;p<pages;p++){
			List<Status> page=new ArrayList<>(pageSize);
			for(int i=0;i<pageSize;i++){
				int id=postSeq++;
				Account author=makeAccount("tl_acct_"+id, "user_"+id);
				// 10% of posts (4 per page = 60 total) have an external link
				Card card=(i%10==0) ? makeCard("https://news.example.org/story-"+id) : null;
				page.add(makeStatus("tl_status_"+id, author, baseTime-(id*1000L), card, null));
			}
			timelinePages.add(page);
		}

		// Baseline (before): eager per-page loadRelationships during ingest
		HashMap<String, Relationship> beforeCache=new HashMap<>();
		RelationshipLoader beforeLoader=new RelationshipLoader(beforeCache);
		List<DispatchedChunk> beforeCalls=new ArrayList<>();
		for(List<Status> page:timelinePages){
			beforeLoader.load(HomeSnapshotFillFragment.collectAccountIDs(page),
					(chunk, gen)->beforeCalls.add(new DispatchedChunk(chunk, gen)));
		}
		assertEquals("Baseline eager per-page Top Links fill issues 15 requests", 15, beforeCalls.size());
		assertEquals(600, beforeLoader.inFlightIdCount());

		// After: zero relationship calls during page ingestion, then batched after TopLinksGrouping.group
		HashMap<String, Relationship> afterCache=new HashMap<>();
		RelationshipLoader afterLoader=new RelationshipLoader(afterCache);
		List<DispatchedChunk> afterCalls=new ArrayList<>();
		List<Status> ingested=new ArrayList<>(pages*pageSize);
		for(List<Status> page:timelinePages){
			ingested.addAll(page);
			assertEquals("Zero relationship requests may fire during Top Links fill ingestion", 0, afterCalls.size());
		}
		TopLinksGrouping.Result grouped=TopLinksGrouping.group(ingested, true, null);
		Set<String> retainedIDs=HomeSnapshotFillFragment.collectAccountIDs(
				TopLinksFragment.collectVisiblePosts(grouped, false));
		assertEquals(60, retainedIDs.size());

		afterLoader.load(retainedIDs, (chunk, gen)->afterCalls.add(new DispatchedChunk(chunk, gen)));
		// ceil(60 / 40) = 2 batches (40 + 20) instead of 15 per-page requests
		assertEquals(2, afterCalls.size());
		assertEquals(40, afterCalls.get(0).ids.size());
		assertEquals(20, afterCalls.get(1).ids.size());
		assertEquals(60, afterLoader.inFlightIdCount());
	}

	@Test
	public void simulated5PageCatchUpFillDropsFrom5PerPageCallsToMinimalRetainedBatches(){
		// 5 pages x 40 posts = 200 posts, 50% boosts or replies (100 discarded, 100 retained originals)
		final int pages=5;
		final int pageSize=40;
		List<List<Status>> timelinePages=new ArrayList<>(pages);
		long baseTime=1_700_000_000_000L;
		int postSeq=0;
		for(int p=0;p<pages;p++){
			List<Status> page=new ArrayList<>(pageSize);
			for(int i=0;i<pageSize;i++){
				int id=postSeq++;
				Account author=makeAccount("cu_acct_"+id, "user_"+id);
				if(i%4==0){
					// 25% boosts (discarded)
					Account boosted=makeAccount("cu_boosted_"+id, "boosted_"+id);
					Status orig=makeStatus("cu_orig_"+id, boosted, baseTime-(id*1000L)-500L, null, null);
					page.add(makeBoost("cu_status_"+id, author, baseTime-(id*1000L), orig));
				}else if(i%4==1){
					// 25% replies (discarded)
					page.add(makeStatus("cu_status_"+id, author, baseTime-(id*1000L), null, "parent_"+id));
				}else{
					// 50% original posts (retained)
					page.add(makeStatus("cu_status_"+id, author, baseTime-(id*1000L), null, null));
				}
			}
			timelinePages.add(page);
		}

		// Baseline (before): eager per-page loadRelationships during ingest
		HashMap<String, Relationship> beforeCache=new HashMap<>();
		RelationshipLoader beforeLoader=new RelationshipLoader(beforeCache);
		List<DispatchedChunk> beforeCalls=new ArrayList<>();
		for(List<Status> page:timelinePages){
			beforeLoader.load(HomeSnapshotFillFragment.collectAccountIDs(page),
					(chunk, gen)->beforeCalls.add(new DispatchedChunk(chunk, gen)));
		}
		assertEquals("Baseline eager per-page Catch Up fill issues 5 requests", 5, beforeCalls.size());
		assertEquals(200, beforeLoader.inFlightIdCount());

		// After: zero relationship calls during page ingestion, then batched after shouldShowStatus filtering
		HashMap<String, Relationship> afterCache=new HashMap<>();
		RelationshipLoader afterLoader=new RelationshipLoader(afterCache);
		List<DispatchedChunk> afterCalls=new ArrayList<>();
		List<Status> ingested=new ArrayList<>(pages*pageSize);
		for(List<Status> page:timelinePages){
			ingested.addAll(page);
			assertEquals("Zero relationship requests may fire during Catch Up fill ingestion", 0, afterCalls.size());
		}
		List<Status> retained=CatchUpFragment.filterStatusesForCatchUp(ingested);
		Set<String> retainedIDs=HomeSnapshotFillFragment.collectAccountIDs(retained);
		assertEquals(100, retainedIDs.size());

		afterLoader.load(retainedIDs, (chunk, gen)->afterCalls.add(new DispatchedChunk(chunk, gen)));
		// ceil(100 / 40) = 3 batches (40 + 40 + 20) instead of 5 per-page requests
		assertEquals(3, afterCalls.size());
		assertEquals(40, afterCalls.get(0).ids.size());
		assertEquals(40, afterCalls.get(1).ids.size());
		assertEquals(20, afterCalls.get(2).ids.size());
		assertEquals(100, afterLoader.inFlightIdCount());
	}
}
