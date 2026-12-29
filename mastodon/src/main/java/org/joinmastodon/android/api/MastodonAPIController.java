package org.joinmastodon.android.api;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonIOException;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.joinmastodon.android.api.gson.SafeEnumSetTypeAdapterFactory;
import org.joinmastodon.android.api.requests.async_refreshes.GetAsyncRefresh;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.model.AsyncRefresh;
import org.joinmastodon.android.model.Status;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.utils.WorkerThread;
import okhttp3.Cache;
import okhttp3.CacheControl;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class MastodonAPIController{
	private static final String TAG="MastodonAPIController";

	// MOSHIDON:
	public static final Gson gsonWithoutDeserializer = new GsonBuilder()
			.disableHtmlEscaping()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.registerTypeAdapterFactory(new SafeEnumSetTypeAdapterFactory())
			.create();
	public static final Gson gson = gsonWithoutDeserializer.newBuilder()
			.registerTypeAdapter(Status.class, new Status.StatusDeserializer())
			.create();

	static final int BLOCKING_IO_POOL_SIZE=4;
	static final long BLOCKING_IO_KEEP_ALIVE_SECONDS=30L;

	private static WorkerThread thread=new WorkerThread("MastodonAPIController");
	private static final BlockingIoDispatcher dispatcher=new BlockingIoDispatcher(
			action->thread.postRunnable(action, 0),
			BlockingIoDispatcher.createExecutor(BLOCKING_IO_POOL_SIZE, BLOCKING_IO_KEEP_ALIVE_SECONDS)
	);
	private static OkHttpClient httpClient=new OkHttpClient.Builder()
			.connectTimeout(60, TimeUnit.SECONDS)
			.writeTimeout(60, TimeUnit.SECONDS)
			.readTimeout(60, TimeUnit.SECONDS)
			.cache(new Cache(new File(MastodonApp.context.getCacheDir(), "http"), 10*1024*1024))
			.build();
	private static Handler uiThreadHandler=new Handler(Looper.getMainLooper());

	private static final CacheControl NO_CACHE_WHATSOEVER=new CacheControl.Builder().noCache().noStore().build();

	private AccountSession session;
	private HashMap<String, AsyncRefreshPollRecord> asyncRefreshPolls=new HashMap<>();

	static{
		thread.start();
	}

	public MastodonAPIController(@Nullable AccountSession session){
		this.session=session;
	}

	public <T> void submitRequest(final MastodonAPIRequest<T> req){
		dispatcher.dispatchRequest(req.hasBlockingRequestBody(), ()->{
			try{
				// Audit R2 F9: cheap lock-free pre-check; the authoritative recheck is
				// gate.claim() after the body has been constructed.
				if(req.gate.isCanceled())
					return;
				Request.Builder builder=new Request.Builder()
						.url(req.getURL().toString())
						.method(req.getMethod(), req.getRequestBody())
						.header("User-Agent", "MastodonAndroid/"+BuildConfig.VERSION_NAME);

				String token=null;
				if(session!=null)
					token=session.token.accessToken;
				else if(req.token!=null)
					token=req.token.accessToken;

				if(token!=null)
					builder.header("Authorization", "Bearer "+token);

				if(!req.cacheable)
					builder.cacheControl(NO_CACHE_WHATSOEVER);

				if(req.headers!=null){
					for(Map.Entry<String, String> header:req.headers.entrySet()){
						builder.header(header.getKey(), header.getValue());
					}
				}

				Request hreq=builder.build();
				Call call=httpClient.newCall(hreq);
				// Audit R2 F9: recheck cancellation under the request monitor immediately
				// before enqueue. A cancel that landed while getRequestBody() was building
				// the body (staging + resize read) wins here — the call is never enqueued,
				// so zero bytes hit the wire for a canceled upload and no orphaned
				// attachment can appear server-side.
				if(!req.gate.claim(call)){
					req.releaseRequestResources();
					return;
				}
				if(req.timeout>0){
					call.timeout().timeout(req.timeout, TimeUnit.MILLISECONDS);
				}

				if(BuildConfig.DEBUG)
					Log.d(TAG, logTag(session)+"Sending request: "+hreq);

				call.enqueue(new Callback(){
					@Override
					public void onFailure(@NonNull Call call, @NonNull IOException e){
						if(req.gate.isCanceled()){
							req.gate.release();
							req.releaseRequestResources();
							return;
						}
						if(BuildConfig.DEBUG)
							Log.w(TAG, logTag(session)+""+hreq+" failed", e);
						req.gate.release();
						req.onError(e.getLocalizedMessage(), 0, e);
					}

					@Override
					public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException{
						if(req.gate.isCanceled()){
							req.gate.release();
							req.releaseRequestResources();
							response.close();
							return;
						}
						if(BuildConfig.DEBUG)
							Log.d(TAG, logTag(session)+hreq+" received response: "+response);
						req.gate.release();
						if(BuildConfig.DEBUG){
							String deprecationHeader=response.header("Deprecation");
							if(deprecationHeader!=null && deprecationHeader.startsWith("@")){
								try{
									Instant date=Instant.ofEpochSecond(Long.parseLong(deprecationHeader.substring(1)));
									String msg=hreq.url().encodedPath();
									if(date.isAfter(Instant.now()))
										msg+=" will be deprecated on ";
									else
										msg+=" is deprecated as of ";
									msg+=date.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
									Log.w(TAG, logTag(session)+msg);
									final String finalMsg=msg;
									uiThreadHandler.post(()->Toast.makeText(MastodonApp.context, finalMsg, Toast.LENGTH_SHORT).show());
								}catch(NumberFormatException ignored){}
							}
						}
						try(ResponseBody body=response.body()){
							Reader reader=body.charStream();
							if(response.isSuccessful()){
								T respObj;
								try{
									if(BuildConfig.DEBUG){
										JsonElement respJson=JsonParser.parseReader(reader);
										Log.d(TAG, logTag(session)+"response body: "+respJson);
										if(req.respTypeToken!=null)
											respObj=gson.fromJson(respJson, req.respTypeToken.getType());
										else if(req.respClass!=null)
											respObj=gson.fromJson(respJson, req.respClass);
										else
											respObj=null;
									}else{
										if(req.respTypeToken!=null)
											respObj=gson.fromJson(reader, req.respTypeToken.getType());
										else if(req.respClass!=null)
											respObj=gson.fromJson(reader, req.respClass);
										else
											respObj=null;
									}
								}catch(JsonIOException|JsonSyntaxException x){
									if(BuildConfig.DEBUG)
										Log.w(TAG, logTag(session)+response+" error parsing or reading body", x);
									req.onError(x.getLocalizedMessage(), response.code(), x);
									return;
								}

								try{
									req.validateAndPostprocessResponse(respObj, response);
								}catch(IOException x){
									if(BuildConfig.DEBUG)
										Log.w(TAG, logTag(session)+response+" error post-processing or validating response", x);
									req.onError(x.getLocalizedMessage(), response.code(), x);
									return;
								}

								if(BuildConfig.DEBUG)
									Log.d(TAG, logTag(session)+response+" parsed successfully: "+respObj);

								req.onSuccess(respObj);
							}else{
								try{
									JsonObject error=JsonParser.parseReader(reader).getAsJsonObject();
									if(BuildConfig.DEBUG)
										Log.w(TAG, logTag(session)+response+" received error: "+error);
									if(error.has("details")){
										MastodonDetailedErrorResponse err=new MastodonDetailedErrorResponse(error.get("error").getAsString(), response.code(), null);
										HashMap<String, List<MastodonDetailedErrorResponse.FieldError>> details=new HashMap<>();
										JsonObject errorDetails=error.getAsJsonObject("details");
										for(String key:errorDetails.keySet()){
											ArrayList<MastodonDetailedErrorResponse.FieldError> fieldErrors=new ArrayList<>();
											for(JsonElement el:errorDetails.getAsJsonArray(key)){
												JsonObject eobj=el.getAsJsonObject();
												MastodonDetailedErrorResponse.FieldError fe=new MastodonDetailedErrorResponse.FieldError();
												fe.description=eobj.get("description").getAsString();
												fe.error=eobj.get("error").getAsString();
												fieldErrors.add(fe);
											}
											details.put(key, fieldErrors);
										}
										err.detailedErrors=details;
										req.onError(err);
									}else{
										req.onError(error.get("error").getAsString(), response.code(), null);
									}
								}catch(JsonIOException|JsonSyntaxException x){
									req.onError(response.code()+" "+response.message(), response.code(), x);
								}catch(Exception x){
									req.onError("Error parsing an API error", response.code(), x);
								}
							}
						}catch(Exception x){
							Log.w(TAG, "onResponse: error processing response", x);
							onFailure(call, (IOException) new IOException(x).fillInStackTrace());
						}
					}
				});
			}catch(Exception x){
				req.releaseRequestResources();
				if(BuildConfig.DEBUG)
					Log.w(TAG, logTag(session)+"error creating and sending http request", x);
				req.onError(x.getLocalizedMessage(), 0, x);
			}
		});
	}

	public static void runInBackground(Runnable action){
		dispatcher.runInBackground(action);
	}

	/**
	 * Executes heavy blocking I/O or CPU work (such as synchronous HTTP/TLS calls,
	 * media staging, bitmap decoding/encoding, or disk cache clearing) on a dedicated
	 * bounded thread pool so it cannot stall lightweight API request dispatch on
	 * {@link #thread}.
	 */
	public static void runBlockingIO(Runnable action){
		dispatcher.runBlockingIO(action);
	}

	public static OkHttpClient getHttpClient(){
		return httpClient;
	}

	private static String logTag(AccountSession session){
		return "["+(session==null ? "no-auth" : session.getID())+"] ";
	}

	public void startPollingAsyncRefresh(AsyncRefreshHeader header, Consumer<AsyncRefresh> callback){
		AsyncRefreshPollRecord r;
		synchronized(asyncRefreshPolls){
			AsyncRefreshPollRecord existingRecord=asyncRefreshPolls.get(header.id);
			if(existingRecord!=null){
				if(existingRecord.callbacks.contains(callback))
					throw new IllegalStateException("This callback is already polling this async refresh");
				existingRecord.callbacks.add(callback);
				return;
			}
			r=new AsyncRefreshPollRecord();
			r.callbacks.add(callback);
			r.retryInterval=Math.max(1, Math.min(3600, header.retryInterval));
			r.upcomingApiCall=()->doAsyncRefreshPoll(header.id, r);
			asyncRefreshPolls.put(header.id, r);
		}
		thread.postRunnable(r.upcomingApiCall, r.retryInterval*1000);
		if(BuildConfig.DEBUG)
			Log.d(TAG, "Starting async refresh poll for id "+header.id);
	}

	private void doAsyncRefreshPoll(String id, AsyncRefreshPollRecord r){
		synchronized(asyncRefreshPolls){
			if(asyncRefreshPolls.get(id)!=r)
				return;
			r.currentApiCall=new GetAsyncRefresh(id)
					.setCallback(new me.grishka.appkit.api.Callback<>(){
						@Override
						public void onSuccess(GetAsyncRefresh.Response result){
							AsyncRefresh ar=result.asyncRefresh;
							if(ar!=null && ar.status==AsyncRefresh.RefreshStatus.FINISHED){
								List<Consumer<AsyncRefresh>> snapshot;
								synchronized(asyncRefreshPolls){
									snapshot=new ArrayList<>(r.callbacks);
									asyncRefreshPolls.remove(id, r);
									r.currentApiCall=null;
								}
								for(Consumer<AsyncRefresh> callback:snapshot){
									callback.accept(ar);
								}
							}else if(ar!=null && ar.status==AsyncRefresh.RefreshStatus.RUNNING){
								boolean stillActive;
								synchronized(asyncRefreshPolls){
									r.resultCount=ar.resultCount;
									r.currentApiCall=null;
									stillActive=asyncRefreshPolls.get(id)==r;
								}
								if(stillActive)
									thread.postRunnable(r.upcomingApiCall, r.retryInterval*1000);
							}else{
								synchronized(asyncRefreshPolls){
									asyncRefreshPolls.remove(id, r);
									r.currentApiCall=null;
								}
							}
						}

						@Override
						public void onError(ErrorResponse error){
							if(BuildConfig.DEBUG)
								Log.w(TAG, "Async refresh "+id+" polling failed");
							synchronized(asyncRefreshPolls){
								asyncRefreshPolls.remove(id, r);
								r.currentApiCall=null;
							}
						}
					})
					.exec(session.getID());
		}
	}

	public void cancelPollingAsyncRefresh(String id, Consumer<AsyncRefresh> callback){
		MastodonAPIRequest<?> toCancel=null;
		Runnable toRemove=null;
		synchronized(asyncRefreshPolls){
			AsyncRefreshPollRecord r=asyncRefreshPolls.get(id);
			if(r==null)
				return;
			r.callbacks.remove(callback);
			if(r.callbacks.isEmpty()){
				if(BuildConfig.DEBUG)
					Log.d(TAG, "Canceling async refresh poll "+id+" because there are no callbacks left");
				asyncRefreshPolls.remove(id, r);
				toRemove=r.upcomingApiCall;
				toCancel=r.currentApiCall;
				r.currentApiCall=null;
			}
		}
		if(toRemove!=null){
			android.os.Handler h=thread.handler;
			if(h!=null)
				h.removeCallbacks(toRemove);
		}
		if(toCancel!=null)
			toCancel.cancel();
	}

	public int getAsyncRefreshResultCount(String id){
		synchronized(asyncRefreshPolls){
			AsyncRefreshPollRecord r=asyncRefreshPolls.get(id);
			return r==null ? 0 : r.resultCount;
		}
	}

	private static class AsyncRefreshPollRecord{
		public ArrayList<Consumer<AsyncRefresh>> callbacks=new ArrayList<>();
		public int retryInterval;
		public Runnable upcomingApiCall;
		public MastodonAPIRequest<?> currentApiCall;
		public int resultCount;
	}

	/**
	 * Pure-Java routing seam shared by {@link MastodonAPIController} and JVM concurrency tests.
	 * Isolates blocking request-body construction and heavy blocking I/O onto a bounded
	 * {@link ThreadPoolExecutor} while preserving single-threaded FIFO dispatch on the API
	 * worker for lightweight requests and state-mutating background tasks.
	 */
	static final class BlockingIoDispatcher{
		private final Executor apiExecutor;
		private final ThreadPoolExecutor blockingIoExecutor;

		BlockingIoDispatcher(Executor apiExecutor, ThreadPoolExecutor blockingIoExecutor){
			this.apiExecutor=apiExecutor;
			this.blockingIoExecutor=blockingIoExecutor;
		}

		static ThreadPoolExecutor createExecutor(int maxThreads, long keepAliveSeconds){
			AtomicInteger threadCounter=new AtomicInteger(1);
			ThreadPoolExecutor executor=new ThreadPoolExecutor(
					maxThreads,
					maxThreads,
					keepAliveSeconds,
					TimeUnit.SECONDS,
					new LinkedBlockingQueue<>(),
					r->{
						Thread t=new Thread(r, "MastodonAPIController-BlockingIO-"+threadCounter.getAndIncrement());
						t.setDaemon(true);
						return t;
					}
			);
			executor.allowCoreThreadTimeOut(true);
			return executor;
		}

		void runInBackground(Runnable action){
			apiExecutor.execute(action);
		}

		void runBlockingIO(Runnable action){
			blockingIoExecutor.execute(action);
		}

		void dispatchRequest(boolean hasBlockingRequestBody, Runnable task){
			if(hasBlockingRequestBody)
				blockingIoExecutor.execute(task);
			else
				apiExecutor.execute(task);
		}

		ThreadPoolExecutor getBlockingIoExecutor(){
			return blockingIoExecutor;
		}
	}
}
