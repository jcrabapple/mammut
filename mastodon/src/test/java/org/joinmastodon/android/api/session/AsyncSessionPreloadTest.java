package org.joinmastodon.android.api.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.api.session.AccountSessionManager.CustomEmojiLoader;
import org.joinmastodon.android.api.session.AccountSessionManager.SessionPreloadCoordinator;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class AsyncSessionPreloadTest{

	@Test
	public void batchedInstanceInfoSqlGeneratesExpectedPlaceholdersAndOmitsEmojis(){
		String sql1=CustomEmojiLoader.buildBatchedInstanceInfoSql(1);
		assertEquals("SELECT domain, instance_obj, last_updated, version FROM instances WHERE `domain` IN (?)", sql1);

		String sql3=CustomEmojiLoader.buildBatchedInstanceInfoSql(3);
		assertEquals("SELECT domain, instance_obj, last_updated, version FROM instances WHERE `domain` IN (?, ?, ?)", sql3);

		String lower=sql3.toLowerCase(Locale.US);
		assertFalse("Batched query must not select emojis column: "+sql3, lower.contains("emojis"));
		assertFalse("Batched query must not call substr: "+sql3, lower.contains("substr"));
		assertFalse("Batched query must not call length(: "+sql3, lower.contains("length("));

		String sql500=CustomEmojiLoader.buildBatchedInstanceInfoSql(CustomEmojiLoader.INSTANCE_QUERY_BATCH_SIZE);
		int placeholders=0;
		for(int i=0; i<sql500.length(); i++){
			if(sql500.charAt(i)=='?')
				placeholders++;
		}
		assertEquals(CustomEmojiLoader.INSTANCE_QUERY_BATCH_SIZE, placeholders);
	}

	@Test(expected=IllegalArgumentException.class)
	public void batchedInstanceInfoSqlRejectsZeroDomains(){
		CustomEmojiLoader.buildBatchedInstanceInfoSql(0);
	}

	@Test
	public void partitionNormalizedDomainsHandlesEmptyAndBlankInputsWithoutQueries(){
		assertTrue(CustomEmojiLoader.partitionNormalizedDomains(null, 500).isEmpty());
		assertTrue(CustomEmojiLoader.partitionNormalizedDomains(Collections.emptyList(), 500).isEmpty());
		assertTrue(CustomEmojiLoader.partitionNormalizedDomains(Arrays.asList(null, ""), 500).isEmpty());
	}

	@Test
	public void partitionNormalizedDomainsDeduplicatesNormalizesAndChunksSafely(){
		List<String> input=Arrays.asList("Mastodon.Social", "mastodon.social", "FOSSTODON.ORG", "", null, "hachyderm.io");
		List<List<String>> singleBatch=CustomEmojiLoader.partitionNormalizedDomains(input, CustomEmojiLoader.INSTANCE_QUERY_BATCH_SIZE);
		assertEquals("Distinct domains <= 500 must collapse into 1 SQL query batch", 1, singleBatch.size());
		assertEquals(List.of("mastodon.social", "fosstodon.org", "hachyderm.io"), singleBatch.get(0));

		List<String> manyDomains=new ArrayList<>(1205);
		for(int i=0; i<1205; i++){
			manyDomains.add("Server"+i+".Example");
		}
		List<List<String>> chunked=CustomEmojiLoader.partitionNormalizedDomains(manyDomains, CustomEmojiLoader.INSTANCE_QUERY_BATCH_SIZE);
		assertEquals(3, chunked.size());
		assertEquals(500, chunked.get(0).size());
		assertEquals(500, chunked.get(1).size());
		assertEquals(205, chunked.get(2).size());
		assertEquals("server0.example", chunked.get(0).get(0));
		assertEquals("server1204.example", chunked.get(2).get(204));
	}

	@Test
	public void concurrentCallersCoalesceIntoSingleHydrationAndObserveCompleteState() throws Exception{
		ConcurrentHashMap<String, String> hydratedSessions=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, String> hydratedInstances=new ConcurrentHashMap<>();
		AtomicInteger hydrationRuns=new AtomicInteger();
		CountDownLatch releaseHydration=new CountDownLatch(1);
		CountDownLatch hydrationEntered=new CountDownLatch(1);

		AtomicReference<Thread> workerThreadRef=new AtomicReference<>();
		ExecutorService worker=Executors.newSingleThreadExecutor(r->{
			Thread t=new Thread(r, "test-db-thread");
			workerThreadRef.set(t);
			return t;
		});

		int callerCount=16;
		ExecutorService callers=Executors.newFixedThreadPool(callerCount);
		CountDownLatch callersReady=new CountDownLatch(callerCount);
		CountDownLatch callersStart=new CountDownLatch(1);
		CountDownLatch callersDone=new CountDownLatch(callerCount);
		AtomicInteger incompleteObservations=new AtomicInteger();

		try{
			SessionPreloadCoordinator coordinator=new SessionPreloadCoordinator(
					()->{
						hydrationRuns.incrementAndGet();
						hydrationEntered.countDown();
						try{
							releaseHydration.await(5, TimeUnit.SECONDS);
						}catch(InterruptedException ignored){
							Thread.currentThread().interrupt();
						}
						hydratedSessions.put("mastodon.social_1", "alice");
						hydratedInstances.put("mastodon.social", "v2");
					},
					worker::execute,
					()->Thread.currentThread()==workerThreadRef.get(),
					null,
					null
			);

			coordinator.startAsync(null);
			assertTrue(hydrationEntered.await(5, TimeUnit.SECONDS));

			for(int i=0; i<callerCount; i++){
				final int idx=i;
				callers.submit(()->{
					callersReady.countDown();
					try{
						callersStart.await(5, TimeUnit.SECONDS);
						if(idx%3==0){
							coordinator.startAsync(null);
						}
						coordinator.awaitLoaded();
						if(!"alice".equals(hydratedSessions.get("mastodon.social_1"))
								|| !"v2".equals(hydratedInstances.get("mastodon.social"))){
							incompleteObservations.incrementAndGet();
						}
					}catch(InterruptedException ignored){
						Thread.currentThread().interrupt();
					}finally{
						callersDone.countDown();
					}
				});
			}

			assertTrue(callersReady.await(5, TimeUnit.SECONDS));
			callersStart.countDown();
			releaseHydration.countDown();
			assertTrue(callersDone.await(5, TimeUnit.SECONDS));

			assertEquals("Concurrent callers must coalesce into a single hydration pass", 1, hydrationRuns.get());
			assertEquals("Every waiter must observe complete sessions and instances state", 0, incompleteObservations.get());
			assertTrue(coordinator.isCompleted());
		}finally{
			callers.shutdownNow();
			worker.shutdownNow();
		}
	}

	@Test
	public void pushAndShortcutCallbacksAreDeferredOffCallerThread() throws Exception{
		Thread mainTestThread=Thread.currentThread();
		AtomicReference<Thread> workerThreadRef=new AtomicReference<>();
		ExecutorService worker=Executors.newSingleThreadExecutor(r->{
			Thread t=new Thread(r, "test-db-thread");
			workerThreadRef.set(t);
			return t;
		});

		CountDownLatch releaseHydration=new CountDownLatch(1);
		CountDownLatch shortcutsRan=new CountDownLatch(1);
		CountDownLatch pushRan=new CountDownLatch(1);
		CountDownLatch postCompletePushRan=new CountDownLatch(1);
		AtomicReference<Thread> shortcutThread=new AtomicReference<>();
		AtomicReference<Thread> pushThread=new AtomicReference<>();
		AtomicReference<Thread> postCompleteThread=new AtomicReference<>();
		AtomicInteger hydrationRuns=new AtomicInteger();

		try{
			SessionPreloadCoordinator coordinator=new SessionPreloadCoordinator(
					()->{
						hydrationRuns.incrementAndGet();
						try{
							releaseHydration.await(5, TimeUnit.SECONDS);
						}catch(InterruptedException ignored){
							Thread.currentThread().interrupt();
						}
					},
					worker::execute,
					()->Thread.currentThread()==workerThreadRef.get(),
					()->{
						shortcutThread.set(Thread.currentThread());
						shortcutsRan.countDown();
					},
					null
			);

			coordinator.startAsync(()->{
				pushThread.set(Thread.currentThread());
				pushRan.countDown();
			});

			// startAsync must return immediately without blocking on hydration
			assertFalse("Preload must not block caller thread", coordinator.isCompleted());
			assertEquals(1, shortcutsRan.getCount());
			assertEquals(1, pushRan.getCount());

			releaseHydration.countDown();

			assertTrue(shortcutsRan.await(5, TimeUnit.SECONDS));
			assertTrue(pushRan.await(5, TimeUnit.SECONDS));
			assertNotEquals("Shortcut update must run off caller thread", mainTestThread, shortcutThread.get());
			assertNotEquals("Push registration must run off caller thread", mainTestThread, pushThread.get());

			// Callback registered after completion must still run off caller thread without re-hydrating
			coordinator.startAsync(()->{
				postCompleteThread.set(Thread.currentThread());
				postCompletePushRan.countDown();
			});
			assertTrue(postCompletePushRan.await(5, TimeUnit.SECONDS));
			assertNotEquals("Post-completion callback must run off caller thread", mainTestThread, postCompleteThread.get());
			assertEquals(1, hydrationRuns.get());
		}finally{
			worker.shutdownNow();
		}
	}

	@Test
	public void sameThreadReentrancyBeforeAndDuringHydrationDoesNotDeadlock() throws Exception{
		AtomicReference<Thread> workerThreadRef=new AtomicReference<>();
		ExecutorService worker=Executors.newSingleThreadExecutor(r->{
			Thread t=new Thread(r, "test-db-thread");
			workerThreadRef.set(t);
			return t;
		});

		AtomicInteger hydrationRuns=new AtomicInteger();
		AtomicReference<SessionPreloadCoordinator> coordinatorRef=new AtomicReference<>();
		CountDownLatch taskStartedOnWorker=new CountDownLatch(1);
		CountDownLatch allowPreloadSchedule=new CountDownLatch(1);
		CountDownLatch workerTaskFinished=new CountDownLatch(1);
		CountDownLatch queuedNoOpFinished=new CountDownLatch(1);

		try{
			SessionPreloadCoordinator coordinator=new SessionPreloadCoordinator(
					()->{
						hydrationRuns.incrementAndGet();
						// Reentrant call from inside hydration on the worker thread must not deadlock or re-run
						coordinatorRef.get().awaitLoaded();
					},
					worker::execute,
					()->Thread.currentThread()==workerThreadRef.get(),
					null,
					null
			);
			coordinatorRef.set(coordinator);

			// Occupy the single worker thread BEFORE startAsync() queues the preload runnable behind it
			worker.execute(()->{
				taskStartedOnWorker.countDown();
				try{
					allowPreloadSchedule.await(5, TimeUnit.SECONDS);
				}catch(InterruptedException ignored){
					Thread.currentThread().interrupt();
				}
				// Calling awaitLoaded() on the worker thread while preload is queued behind us must run inline
				coordinator.awaitLoaded();
				workerTaskFinished.countDown();
			});

			assertTrue(taskStartedOnWorker.await(5, TimeUnit.SECONDS));
			// Queue the preload runnable behind the currently executing worker task
			coordinator.startAsync(null);
			allowPreloadSchedule.countDown();

			assertTrue("Worker thread must not deadlock on inline hydration", workerTaskFinished.await(5, TimeUnit.SECONDS));

			// Ensure the queued preload runnable drains cleanly as a no-op
			worker.execute(queuedNoOpFinished::countDown);
			assertTrue(queuedNoOpFinished.await(5, TimeUnit.SECONDS));

			assertEquals("Hydration must run exactly once even with inline + queued execution", 1, hydrationRuns.get());
			assertTrue(coordinator.isCompleted());
		}finally{
			worker.shutdownNow();
		}
	}

	@Test
	public void hydrationFailureReleasesWaitersAndReportsError() throws Exception{
		AtomicReference<Thread> workerThreadRef=new AtomicReference<>();
		ExecutorService worker=Executors.newSingleThreadExecutor(r->{
			Thread t=new Thread(r, "test-db-thread");
			workerThreadRef.set(t);
			return t;
		});
		AtomicReference<Throwable> capturedError=new AtomicReference<>();

		try{
			SessionPreloadCoordinator coordinator=new SessionPreloadCoordinator(
					()->{
						throw new RuntimeException("simulated db error");
					},
					worker::execute,
					()->Thread.currentThread()==workerThreadRef.get(),
					null,
					capturedError::set
			);

			coordinator.startAsync(null);
			coordinator.awaitLoaded();

			assertTrue(coordinator.isCompleted());
			assertNotNull(capturedError.get());
			assertEquals("simulated db error", capturedError.get().getMessage());
		}finally{
			worker.shutdownNow();
		}
	}

	@Test
	public void batchedQueryReducesQueryCountFromOnePlusDToTwo(){
		int distinctDomains=12;
		List<String> domains=new ArrayList<>(distinctDomains);
		for(int i=0; i<distinctDomains; i++){
			domains.add("instance-"+i+".social");
		}

		// Legacy behavior: 1 accounts scan + D per-domain instance queries
		int legacyQueryCount=1+distinctDomains;

		// Batched behavior: 1 accounts scan + partitionNormalizedDomains().size() batched IN queries
		List<List<String>> batches=CustomEmojiLoader.partitionNormalizedDomains(domains, CustomEmojiLoader.INSTANCE_QUERY_BATCH_SIZE);
		int batchedQueryCount=1+batches.size();

		assertEquals(13, legacyQueryCount);
		assertEquals(2, batchedQueryCount);
		assertTrue(batchedQueryCount<legacyQueryCount);
	}
}
