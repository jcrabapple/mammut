package org.joinmastodon.android.ui.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.ui.utils.UnreadNotificationStore.Tracker;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Regression tests for Fix 4 of the 1.3.5 audit (docs/AUDIT-1.3.5-TRIAGE.md §Fix 4):
 * R3 F3 (unread state keyed by account with a generation guard — interleaved A/B
 * refresh/switch/push isolation, stale responses rejected), R3 F9 (push between the
 * bell long-press fetch and the marker save keeps the badge at 1), and R3 F11 (the
 * shared mark-all helper commits local state only after server success).
 */
public class UnreadTrackerTest{
	private static final String A="acct-a", B="acct-b";

	// R3 F3: account isolation

	@Test
	public void pushForAccountBDoesNotTouchAccountA(){
		Tracker tracker=new Tracker();
		tracker.push(A);
		Tracker.State a=tracker.snapshot(A);
		Tracker.State b=tracker.snapshot(B);
		assertEquals(1, a.count);
		assertTrue(a.known);
		assertFalse(b.known);
		assertEquals(0, b.count);
	}

	@Test
	public void markReadIsScopedToItsAccount(){
		Tracker tracker=new Tracker();
		tracker.push(A);
		tracker.push(B);
		tracker.markRead(A);
		assertEquals(0, tracker.snapshot(A).count);
		assertEquals(1, tracker.snapshot(B).count);
	}

	@Test
	public void switchToBThenLateAResponseCannotOverwriteB(){
		Tracker tracker=new Tracker();
		long aGen=tracker.beginEpoch(A);       // A refresh starts
		tracker.beginEpoch(B);                 // account switch: B refresh starts
		tracker.complete(B, tracker.snapshot(B).generation, 4, false);
		// A's slow response lands after the switch; it still records into A's own slot
		tracker.complete(A, aGen, 9, true);
		assertEquals(9, tracker.snapshot(A).count);
		assertEquals(4, tracker.snapshot(B).count);
	}

	@Test
	public void newerRefreshInvalidatesOlderInFlightRefresh(){
		Tracker tracker=new Tracker();
		long first=tracker.beginEpoch(A);
		long second=tracker.beginEpoch(A);
		assertFalse(tracker.complete(A, first, 5, false));
		assertTrue(tracker.complete(A, second, 2, false));
		assertEquals(2, tracker.snapshot(A).count);
	}

	@Test
	public void pushBetweenFetchAndSaveKeepsBadgeAtOne(){
		Tracker tracker=new Tracker();
		// refresh begins (e.g. Home onShow), then the bell flow fetches id N and saves;
		// while the save is in flight a push for N+1 arrives
		tracker.beginEpoch(A);
		tracker.push(A);
		assertEquals(1, tracker.snapshot(A).count);
		// the save succeeds and the handler refreshes: the server count (which includes
		// N+1) lands; even a stale pre-push server snapshot would be rejected
		long gen=tracker.beginEpoch(A);
		assertTrue(tracker.complete(A, gen, 1, false));
		assertEquals("push between fetch and save must survive the save", 1, tracker.snapshot(A).count);
		// contrast: the old force-zero behavior would have erased it
		tracker.markRead(A);
		assertEquals(0, tracker.snapshot(A).count);
	}

	@Test
	public void pushDuringRefreshIsNotClobberedByTheOlderServerSnapshot(){
		Tracker tracker=new Tracker();
		long gen=tracker.beginEpoch(A);
		tracker.push(A); // invalidates the in-flight refresh
		assertFalse(tracker.complete(A, gen, 0, false));
		assertEquals(1, tracker.snapshot(A).count);
	}

	// R3 F9: the bell's post-save policy

	@Test
	public void bellRefreshesAfterSaveButClearsOnEmptyList(){
		assertEquals(NavToolbarUtils.StoreUpdateAfterSave.REFRESH, NavToolbarUtils.storeUpdateAfterSave(false));
		assertEquals(NavToolbarUtils.StoreUpdateAfterSave.CLEAR, NavToolbarUtils.storeUpdateAfterSave(true));
	}

	// R3 F11: server-success-only marker commit through the shared helper

	@Test
	public void markerFailureLeavesLocalStateUntouched(){
		AtomicBoolean committed=new AtomicBoolean(false);
		AtomicBoolean failed=new AtomicBoolean(false);
		NavToolbarUtils.commitMarkerAfterServerSuccess(A, "100", (id, onSuccess, onError)->onError.run(),
				()->committed.set(true), ()->failed.set(true));
		assertFalse("local state committed despite server failure", committed.get());
		assertTrue(failed.get());
	}

	@Test
	public void markerSuccessCommitsOnce(){
		AtomicReference<String> savedId=new AtomicReference<>();
		AtomicBoolean committed=new AtomicBoolean(false);
		NavToolbarUtils.commitMarkerAfterServerSuccess(A, "100", (id, onSuccess, onError)->{
					savedId.set(id);
					onSuccess.run();
				},
				()->committed.set(true), ()->{});
		assertEquals("100", savedId.get());
		assertTrue(committed.get());
	}

	// Per-account TTL cooldown, in-flight coalescing, error release, and cache seeding

	@Test
	public void cooldownSkipsWithinTtlAndAllowsAfterExpiryPerAccount(){
		long[] now={1_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		long gen1=tracker.tryBeginRefresh(A, now[0], ttl, false);
		assertTrue(gen1>0);
		assertTrue(tracker.snapshot(A).inFlight);
		assertTrue(tracker.complete(A, gen1, 3, false, now[0]));
		assertFalse(tracker.snapshot(A).inFlight);
		assertEquals(1_000L, tracker.snapshot(A).lastSuccessMs);
		assertTrue(tracker.isFresh(A, now[0], ttl));

		// Within 30s TTL: account A is skipped, but account B is unaffected.
		now[0]=30_999L;
		assertEquals(Tracker.SKIPPED, tracker.tryBeginRefresh(A, now[0], ttl, false));
		assertTrue(tracker.isFresh(A, now[0], ttl));
		long genB=tracker.tryBeginRefresh(B, now[0], ttl, false);
		assertTrue(genB>0);
		assertTrue(tracker.complete(B, genB, 1, false, now[0]));

		// At exact 30s expiry: account A is allowed again.
		now[0]=31_000L;
		assertFalse(tracker.isFresh(A, now[0], ttl));
		long gen2=tracker.tryBeginRefresh(A, now[0], ttl, false);
		assertTrue(gen2>gen1);
	}

	@Test
	public void firstRefreshAtEarlyBootTimeLessThanTtlIsNotSkipped(){
		Tracker tracker=new Tracker(()->5_000L);
		long gen=tracker.tryBeginRefresh(A, 0L, 30_000L, false);
		assertTrue(gen>0);
		assertFalse(tracker.isFresh(A, 0L, 30_000L));
	}

	@Test
	public void inFlightCoalescingSkipsConcurrentNonForcedRefreshes(){
		long[] now={10_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		long gen1=tracker.tryBeginRefresh(A, now[0], ttl, false);
		assertTrue(gen1>0);
		assertTrue(tracker.snapshot(A).inFlight);

		// Concurrent non-forced refresh for A is coalesced (skipped), even well after TTL.
		now[0]=100_000L;
		assertEquals(Tracker.SKIPPED, tracker.tryBeginRefresh(A, now[0], ttl, false));

		// Account B is isolated and can still start its own refresh.
		long genB=tracker.tryBeginRefresh(B, now[0], ttl, false);
		assertTrue(genB>0);
	}

	@Test
	public void forcedRefreshBypassesCooldownAndInFlightAndSupersedesOldRequest(){
		long[] now={10_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		// Bypass in-flight.
		long gen1=tracker.tryBeginRefresh(A, now[0], ttl, false);
		assertTrue(gen1>0);
		long forcedGen=tracker.tryBeginRefresh(A, now[0]+500L, ttl, true);
		assertTrue(forcedGen>gen1);
		assertFalse("stale in-flight request must be rejected", tracker.complete(A, gen1, 9, false, now[0]+600L));
		assertTrue(tracker.complete(A, forcedGen, 0, false, now[0]+700L));
		assertEquals(0, tracker.snapshot(A).count);

		// Bypass active cooldown immediately after completion.
		long forcedAfterComplete=tracker.tryBeginRefresh(A, now[0]+800L, ttl, true);
		assertTrue(forcedAfterComplete>forcedGen);
	}

	@Test
	public void failReleasesInFlightWithoutAdvancingLastSuccessMs(){
		long[] now={50_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		long gen1=tracker.tryBeginRefresh(A, now[0], ttl, false);
		assertTrue(gen1>0);
		assertEquals(Tracker.SKIPPED, tracker.tryBeginRefresh(A, now[0]+100L, ttl, false));

		// Transient error clears inFlight without stamping lastSuccessMs.
		assertTrue(tracker.fail(A, gen1));
		Tracker.State afterFail=tracker.snapshot(A);
		assertFalse(afterFail.inFlight);
		assertEquals(Tracker.NO_TIMESTAMP, afterFail.lastSuccessMs);
		assertFalse(tracker.isFresh(A, now[0]+200L, ttl));

		// Next navigation event immediately retries.
		long gen2=tracker.tryBeginRefresh(A, now[0]+200L, ttl, false);
		assertTrue(gen2>gen1);

		// Stale fail from gen1 must not clear gen2's inFlight flag.
		assertFalse(tracker.fail(A, gen1));
		assertTrue(tracker.snapshot(A).inFlight);
	}

	@Test
	public void pushAndMarkReadInvalidateInFlightAndReleaseInFlightGuard(){
		long[] now={50_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		long gen1=tracker.tryBeginRefresh(A, now[0], ttl, false);
		tracker.push(A);
		assertFalse(tracker.snapshot(A).inFlight);
		assertFalse(tracker.complete(A, gen1, 0, false, now[0]+100L));
		assertEquals(1, tracker.snapshot(A).count);

		// Because push released inFlight and did not stamp lastSuccessMs, a subsequent refresh can run.
		long gen2=tracker.tryBeginRefresh(A, now[0]+200L, ttl, false);
		assertTrue(gen2>gen1);
		tracker.markRead(A);
		assertFalse(tracker.snapshot(A).inFlight);
		assertFalse(tracker.complete(A, gen2, 4, false, now[0]+300L));
		assertEquals(0, tracker.snapshot(A).count);
	}

	@Test
	public void coldStartCacheSeedSetsCountWithoutStampingFreshnessOrInvalidatingInFlight(){
		long[] now={20_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		// Cold start: network refresh starts before SQLite unread count returns.
		long gen=tracker.tryBeginRefresh(A, now[0], ttl, false);
		assertTrue(gen>0);
		assertFalse(tracker.snapshot(A).known);

		// SQLite cache count returns 3 while network request is still in flight.
		assertTrue(tracker.seedIfUnknown(A, 3, false));
		Tracker.State seeded=tracker.snapshot(A);
		assertTrue(seeded.known);
		assertEquals(3, seeded.count);
		assertFalse(seeded.more);
		assertEquals(Tracker.NO_TIMESTAMP, seeded.lastSuccessMs);
		assertFalse(tracker.isFresh(A, now[0], ttl));

		// In-flight network refresh still succeeds and updates count + freshness.
		assertTrue(tracker.complete(A, gen, 5, true, now[0]+500L));
		Tracker.State completed=tracker.snapshot(A);
		assertEquals(5, completed.count);
		assertTrue(completed.more);
		assertTrue(tracker.isFresh(A, now[0]+500L, ttl));

		// Subsequent cache seed is a no-op once known.
		assertFalse(tracker.seedIfUnknown(A, 1, false));
		assertEquals(5, tracker.snapshot(A).count);
	}

	@Test
	public void publishFromNetworkMarksFreshWhileLocalMutationDoesNot(){
		long[] now={40_000L};
		Tracker tracker=new Tracker(()->now[0]);
		long ttl=30_000L;

		// Local mutation (e.g. markConversationRead or cached list load) invalidates older in-flight refresh
		// so stale network response cannot clobber SQLite, without falsely stamping lastSuccessMs.
		long inFlightGen=tracker.tryBeginRefresh(A, now[0], ttl, false);
		tracker.publish(A, 2, false, false, now[0]+100L);
		assertFalse(tracker.isFresh(A, now[0]+100L, ttl));
		assertFalse("stale badge refresh must not complete after local mutation",
				tracker.complete(A, inFlightGen, 3, false, now[0]+200L));

		// Fresh network publish stamps lastSuccessMs.
		tracker.publish(A, 1, false, true, now[0]+300L);
		assertTrue(tracker.isFresh(A, now[0]+300L, ttl));
		assertEquals(Tracker.SKIPPED, tracker.tryBeginRefresh(A, now[0]+1_000L, ttl, false));
	}

	@Test
	public void twentyHomeThreadRoundTripsWithinThirtySecondsExecuteAtMostOneRequestPerStore(){
		long[] now={100_000L};
		long ttl=30_000L;
		Tracker notificationTracker=new Tracker(()->now[0]);
		Tracker conversationTracker=new Tracker(()->now[0]);

		int notificationRequests=0;
		int conversationRequests=0;

		for(int i=0;i<20;i++){
			// HomeFragment.onShown() -> refreshes both notifications and conversations
			long notifGen=notificationTracker.tryBeginRefresh(A, now[0], ttl, false);
			if(notifGen!=Tracker.SKIPPED){
				notificationRequests++;
				assertTrue(notificationTracker.complete(A, notifGen, 2, false, now[0]+50L));
			}
			long convGen=conversationTracker.tryBeginRefresh(A, now[0], ttl, false);
			if(convGen!=Tracker.SKIPPED){
				conversationRequests++;
				assertTrue(conversationTracker.complete(A, convGen, 1, false, now[0]+50L));
			}

			// ThreadFragment.onShown() -> refreshes notifications again
			now[0]+=500L;
			long threadNotifGen=notificationTracker.tryBeginRefresh(A, now[0], ttl, false);
			if(threadNotifGen!=Tracker.SKIPPED){
				notificationRequests++;
				assertTrue(notificationTracker.complete(A, threadNotifGen, 2, false, now[0]+50L));
			}
			now[0]+=500L; // 1s per round trip -> 20s total (< 30s TTL)
		}

		// Down from 40 notification refreshes and 20 GetConversations requests to 1 each.
		assertEquals(1, notificationRequests);
		assertEquals(1, conversationRequests);

		// Explicit mark-as-read forced refresh still executes immediately within the 30s window.
		long forcedGen=notificationTracker.tryBeginRefresh(A, now[0], ttl, true);
		assertTrue(forcedGen>0);
		assertTrue(notificationTracker.complete(A, forcedGen, 0, false, now[0]+50L));
		assertEquals(0, notificationTracker.snapshot(A).count);
	}
}
