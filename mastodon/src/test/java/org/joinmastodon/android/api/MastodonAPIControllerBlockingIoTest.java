package org.joinmastodon.android.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.joinmastodon.android.api.MastodonAPIController.BlockingIoDispatcher;
import org.joinmastodon.android.api.requests.accounts.UpdateAccountCredentials;
import org.joinmastodon.android.api.requests.statuses.UploadAttachment;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Concurrency regression tests for {@link MastodonAPIController}'s bounded blocking I/O
 * executor and request routing seam ({@link BlockingIoDispatcher}).
 */
public class MastodonAPIControllerBlockingIoTest{

	private ExecutorService singleApiExecutor;
	private ThreadPoolExecutor blockingIoExecutor;
	private BlockingIoDispatcher dispatcher;

	@Before
	public void setUp(){
		singleApiExecutor=Executors.newSingleThreadExecutor(r->{
			Thread t=new Thread(r, "Test-MastodonAPIController");
			t.setDaemon(true);
			return t;
		});
		blockingIoExecutor=BlockingIoDispatcher.createExecutor(
				MastodonAPIController.BLOCKING_IO_POOL_SIZE,
				MastodonAPIController.BLOCKING_IO_KEEP_ALIVE_SECONDS
		);
		dispatcher=new BlockingIoDispatcher(singleApiExecutor, blockingIoExecutor);
	}

	@After
	public void tearDown(){
		blockingIoExecutor.shutdownNow();
		singleApiExecutor.shutdownNow();
	}

	@Test
	public void blockingIoExecutorConfigIsBoundedWithNamedDaemonThreadsAndCoreTimeout() throws Exception{
		assertEquals(4, blockingIoExecutor.getCorePoolSize());
		assertEquals(4, blockingIoExecutor.getMaximumPoolSize());
		assertEquals(30L, blockingIoExecutor.getKeepAliveTime(TimeUnit.SECONDS));
		assertTrue("core thread timeout should be enabled so idle threads are reclaimed",
				blockingIoExecutor.allowsCoreThreadTimeOut());

		CountDownLatch done=new CountDownLatch(1);
		AtomicReference<String> threadName=new AtomicReference<>();
		AtomicBoolean isDaemon=new AtomicBoolean(false);

		dispatcher.runBlockingIO(()->{
			Thread current=Thread.currentThread();
			threadName.set(current.getName());
			isDaemon.set(current.isDaemon());
			done.countDown();
		});

		assertTrue(done.await(2, TimeUnit.SECONDS));
		assertTrue("expected named blocking IO thread, got: "+threadName.get(),
				threadName.get()!=null && threadName.get().startsWith("MastodonAPIController-BlockingIO-"));
		assertTrue("blocking IO worker threads must be daemon threads", isDaemon.get());
	}

	@Test
	public void blockedRunBlockingIoDoesNotStallRunInBackgroundOrLightweightDispatch() throws Exception{
		// Saturate all 4 blocking I/O slots with a latch so any task mistakenly routed
		// to the blocking pool would block indefinitely, and any task sharing a single
		// thread with runBlockingIO would also stall.
		CountDownLatch blockingStarted=new CountDownLatch(4);
		CountDownLatch releaseBlocking=new CountDownLatch(1);

		for(int i=0; i<4; i++){
			dispatcher.runBlockingIO(()->{
				blockingStarted.countDown();
				try{
					releaseBlocking.await(5, TimeUnit.SECONDS);
				}catch(InterruptedException ignored){
					Thread.currentThread().interrupt();
				}
			});
		}
		assertTrue("all 4 blocking IO tasks should start concurrently",
				blockingStarted.await(2, TimeUnit.SECONDS));

		try{
			CountDownLatch backgroundDone=new CountDownLatch(1);
			CountDownLatch lightweightRequestDone=new CountDownLatch(1);
			AtomicReference<String> apiThreadName=new AtomicReference<>();

			long startNanos=System.nanoTime();
			dispatcher.runInBackground(()->{
				apiThreadName.set(Thread.currentThread().getName());
				backgroundDone.countDown();
			});
			dispatcher.dispatchRequest(false, lightweightRequestDone::countDown);

			assertTrue("runInBackground must complete immediately while runBlockingIO is blocked",
					backgroundDone.await(100, TimeUnit.MILLISECONDS));
			assertTrue("lightweight submitRequest must complete immediately while runBlockingIO is blocked",
					lightweightRequestDone.await(100, TimeUnit.MILLISECONDS));
			long elapsedMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-startNanos);
			assertTrue("dispatch delay should stay under 100 ms, was "+elapsedMs+" ms", elapsedMs<100);
			assertEquals("Test-MastodonAPIController", apiThreadName.get());
		}finally{
			releaseBlocking.countDown();
		}
	}

	@Test
	public void blockedHeavyRequestBodyDoesNotStallLightweightRequestDispatch() throws Exception{
		CountDownLatch heavyStarted=new CountDownLatch(1);
		CountDownLatch releaseHeavy=new CountDownLatch(1);
		AtomicReference<String> heavyThreadName=new AtomicReference<>();

		dispatcher.dispatchRequest(true, ()->{
			heavyThreadName.set(Thread.currentThread().getName());
			heavyStarted.countDown();
			try{
				releaseHeavy.await(5, TimeUnit.SECONDS);
			}catch(InterruptedException ignored){
				Thread.currentThread().interrupt();
			}
		});
		assertTrue(heavyStarted.await(2, TimeUnit.SECONDS));

		try{
			assertTrue("blocking-body request must run on blocking IO pool, got: "+heavyThreadName.get(),
					heavyThreadName.get()!=null && heavyThreadName.get().startsWith("MastodonAPIController-BlockingIO-"));

			CountDownLatch lightweightDone=new CountDownLatch(1);
			long startNanos=System.nanoTime();
			dispatcher.dispatchRequest(false, lightweightDone::countDown);
			assertTrue("lightweight request must not wait for blocking-body upload",
					lightweightDone.await(100, TimeUnit.MILLISECONDS));
			long elapsedMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-startNanos);
			assertTrue("lightweight dispatch delay should stay under 100 ms, was "+elapsedMs+" ms", elapsedMs<100);
		}finally{
			releaseHeavy.countDown();
		}
	}

	@Test
	public void runInBackgroundPreservesFifoOrderingOnSingleApiThread() throws Exception{
		int count=50;
		List<Integer> observed=Collections.synchronizedList(new ArrayList<>(count));
		CountDownLatch allDone=new CountDownLatch(count);

		for(int i=0; i<count; i++){
			final int index=i;
			dispatcher.runInBackground(()->{
				observed.add(index);
				allDone.countDown();
			});
		}

		assertTrue(allDone.await(2, TimeUnit.SECONDS));
		assertEquals(count, observed.size());
		for(int i=0; i<count; i++){
			assertEquals(Integer.valueOf(i), observed.get(i));
		}
	}

	@Test
	public void blockingIoPoolCapsConcurrencyAtFourThreads() throws Exception{
		int totalTasks=8;
		CountDownLatch firstWaveStarted=new CountDownLatch(4);
		CountDownLatch releaseFirstWave=new CountDownLatch(1);
		CountDownLatch allDone=new CountDownLatch(totalTasks);
		AtomicInteger active=new AtomicInteger(0);
		AtomicInteger maxObserved=new AtomicInteger(0);

		for(int i=0; i<totalTasks; i++){
			dispatcher.runBlockingIO(()->{
				int now=active.incrementAndGet();
				maxObserved.accumulateAndGet(now, Math::max);
				firstWaveStarted.countDown();
				try{
					releaseFirstWave.await(5, TimeUnit.SECONDS);
				}catch(InterruptedException ignored){
					Thread.currentThread().interrupt();
				}finally{
					active.decrementAndGet();
					allDone.countDown();
				}
			});
		}

		assertTrue(firstWaveStarted.await(2, TimeUnit.SECONDS));
		// Give any hypothetical 5th thread a brief window to start; pool must stay capped at 4.
		Thread.sleep(50);
		assertEquals("blocking IO pool must cap concurrent tasks at 4", 4, active.get());
		assertEquals("peak concurrency must never exceed 4", 4, maxObserved.get());

		releaseFirstWave.countDown();
		assertTrue("all queued blocking IO tasks should complete once slots free up",
				allDone.await(2, TimeUnit.SECONDS));
		assertTrue("peak concurrency must stay <= 4, was "+maxObserved.get(), maxObserved.get()<=4);
	}

	@Test
	public void hasBlockingRequestBodyHookAndOverridesExist() throws Exception{
		Method baseMethod=MastodonAPIRequest.class.getDeclaredMethod("hasBlockingRequestBody");
		assertTrue(Modifier.isProtected(baseMethod.getModifiers()));
		assertFalse(Modifier.isStatic(baseMethod.getModifiers()));
		assertEquals(boolean.class, baseMethod.getReturnType());

		Method uploadOverride=UploadAttachment.class.getDeclaredMethod("hasBlockingRequestBody");
		assertTrue(Modifier.isProtected(uploadOverride.getModifiers()));
		assertEquals(boolean.class, uploadOverride.getReturnType());

		Method updateCredsOverride=UpdateAccountCredentials.class.getDeclaredMethod("hasBlockingRequestBody");
		assertTrue(Modifier.isProtected(updateCredsOverride.getModifiers()));
		assertEquals(boolean.class, updateCredsOverride.getReturnType());
	}
}
