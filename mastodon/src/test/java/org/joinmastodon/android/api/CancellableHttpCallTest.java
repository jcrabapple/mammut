package org.joinmastodon.android.api;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import androidx.annotation.NonNull;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;
import okio.Timeout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CancellableHttpCallTest{

	private static final class FakeCall implements Call{
		final AtomicInteger cancelCount=new AtomicInteger();
		private volatile boolean canceled;

		@NonNull
		@Override
		public Request request(){
			return new Request.Builder().url("https://example.com").build();
		}

		@NonNull
		@Override
		public Response execute() throws IOException{
			throw new UnsupportedOperationException();
		}

		@Override
		public void enqueue(@NonNull Callback responseCallback){
			throw new UnsupportedOperationException();
		}

		@Override
		public void cancel(){
			canceled=true;
			cancelCount.incrementAndGet();
		}

		@Override
		public boolean isExecuted(){
			return false;
		}

		@Override
		public boolean isCanceled(){
			return canceled;
		}

		@NonNull
		@Override
		public Timeout timeout(){
			return Timeout.NONE;
		}

		@NonNull
		@Override
		public Call clone(){
			return new FakeCall();
		}
	}

	@Test
	public void cancelBeforeAttachPreventsAttachingCall(){
		CancellableHttpCall handle=new CancellableHttpCall();
		assertFalse(handle.isCanceled());

		handle.cancel();
		assertTrue(handle.isCanceled());

		FakeCall call=new FakeCall();
		assertFalse(handle.attach(call));
		assertFalse(call.isCanceled());
		assertEquals(0, call.cancelCount.get());
	}

	@Test
	public void cancelDuringActiveCallCancelsAttachedCallOnce(){
		CancellableHttpCall handle=new CancellableHttpCall();
		FakeCall call=new FakeCall();

		assertTrue(handle.attach(call));
		assertFalse(handle.isCanceled());
		assertFalse(call.isCanceled());

		handle.cancel();
		assertTrue(handle.isCanceled());
		assertTrue(call.isCanceled());
		assertEquals(1, call.cancelCount.get());

		// Repeated cancel should not cancel the already-cleared OkHttp call again.
		handle.cancel();
		assertTrue(handle.isCanceled());
		assertEquals(1, call.cancelCount.get());
	}

	@Test
	public void reattachingCallCancelsLatestActiveCall(){
		CancellableHttpCall handle=new CancellableHttpCall();
		FakeCall first=new FakeCall();
		FakeCall second=new FakeCall();

		assertTrue(handle.attach(first));
		assertTrue(handle.attach(second));

		handle.cancel();
		assertFalse(first.isCanceled());
		assertTrue(second.isCanceled());
		assertEquals(1, second.cancelCount.get());
	}

	@Test
	public void clientHandleSubclassesShareCancellationStateMachine(){
		CancellableHttpCall[] handles={
				new AltTextGeneratorClient.Handle(),
				new ReadLaterClient.Handle(),
				new LibreTranslateClient.TranslationHandle(),
				new FediScrobbleClient.CallHandle()
		};
		for(CancellableHttpCall handle:handles){
			FakeCall call=new FakeCall();
			assertFalse(handle.isCanceled());
			assertTrue(handle.attach(call));
			handle.cancel();
			assertTrue(handle.isCanceled());
			assertTrue(call.isCanceled());
			assertFalse(handle.attach(new FakeCall()));
		}
	}
}
