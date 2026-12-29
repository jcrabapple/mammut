package org.joinmastodon.android.api;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.util.Pair;

import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.BaseModel;
import org.joinmastodon.android.model.Token;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.M3LoadingDialog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import androidx.annotation.CallSuper;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import okhttp3.Call;
import okhttp3.RequestBody;
import okhttp3.Response;

public abstract class MastodonAPIRequest<T> extends APIRequest<T>{
	protected static final String TAG="MastodonAPIRequest";

	private String domain;
	private AccountSession account;
	private String path;
	private String method;
	private Object requestBody;
	private List<Pair<String, String>> queryParams;
	Class<T> respClass;
	TypeToken<T> respTypeToken;
	/** F9 (audit R2 F9): cancellation flag + the in-flight call, one monitor — see {@link EnqueueGate}. */
	final EnqueueGate gate=new EnqueueGate();
	Token token;
	Map<String, String> headers;
	long timeout;
	boolean cacheable;
	private AlertDialog progressDialog;
	protected boolean removeUnsupportedItems;

	public MastodonAPIRequest(HttpMethod method, String path, Class<T> respClass){
		this.path=path;
		this.method=method.toString();
		this.respClass=respClass;
	}

	public MastodonAPIRequest(HttpMethod method, String path, TypeToken<T> respTypeToken){
		this.path=path;
		this.method=method.toString();
		this.respTypeToken=respTypeToken;
	}

	@Override
	public synchronized void cancel(){
		if(BuildConfig.DEBUG)
			Log.d(TAG, "canceling request "+this);
		gate.cancel();
		releaseRequestResources();
		dismissProgressDialogSafely();
	}

	/**
	 * Hook for requests holding temporary request-body files (e.g. resized images) to release
	 * them on terminal completion, pre-enqueue cancel, or body-build failure.
	 */
	protected void releaseRequestResources(){}

	@Override
	public APIRequest<T> exec(){
		throw new UnsupportedOperationException("Use exec(accountID) or execNoAuth(domain)");
	}

	public MastodonAPIRequest<T> exec(String accountID){
		try{
			account=AccountSessionManager.getInstance().getAccount(accountID);
			domain=account.domain;
			account.getApiController().submitRequest(this);
		}catch(Exception x){
			Log.e(TAG, "exec: this shouldn't happen, but it still did", x);
			invokeErrorCallback(new MastodonErrorResponse(x.getLocalizedMessage(), -1, x));
		}
		return this;
	}

	public MastodonAPIRequest<T> execNoAuth(String domain){
		this.domain=domain;
		AccountSessionManager.getInstance().getUnauthenticatedApiController().submitRequest(this);
		return this;
	}

	public MastodonAPIRequest<T> exec(String domain, Token token){
		this.domain=domain;
		this.token=token;
		AccountSessionManager.getInstance().getUnauthenticatedApiController().submitRequest(this);
		return this;
	}

	// MOSHIDON:
	public MastodonAPIRequest<T> wrapProgress(Context context, @StringRes int message, boolean cancelable){
		return wrapProgress(context, message, cancelable, null);
	}

	// MOSHIDON: custom dialogs
	public MastodonAPIRequest<T> wrapProgress(Context context, @StringRes int message, boolean cancelable, Consumer<M3AlertDialogBuilder> transform){
		progressDialog=M3LoadingDialog.createIndeterminate(
				context,
				context.getString(message),
				cancelable,
				cancelable ? dialog->cancel() : null,
				transform
		);
		progressDialog.show();
		return this;
	}

	protected void setRequestBody(Object body){
		requestBody=body;
	}

	protected void addQueryParameter(String key, String value){
		if(queryParams==null)
			queryParams=new ArrayList<>();
		queryParams.add(new Pair<>(key, value));
	}

	protected void addHeader(String key, String value){
		if(headers==null)
			headers=new HashMap<>();
		headers.put(key, value);
	}

	protected void setTimeout(long timeout){
		this.timeout=timeout;
	}

	protected void setCacheable(){
		cacheable=true;
	}

	protected String getPathPrefix(){
		return "/api/v1";
	}

	public Uri getURL(){
		Uri.Builder builder=new Uri.Builder()
				.scheme("https")
				.authority(domain)
				.path(getPathPrefix()+path);
		if(queryParams!=null){
			for(Pair<String, String> param:queryParams){
				builder.appendQueryParameter(param.first, param.second);
			}
		}
		return builder.build();
	}

	public String getMethod(){
		return method;
	}

	public RequestBody getRequestBody() throws IOException{
		if(requestBody instanceof RequestBody rb)
			return rb;
		return requestBody==null ? null : new JsonObjectRequestBody(requestBody);
	}

	/**
	 * Returns {@code true} when {@link #getRequestBody()} performs blocking disk or CPU work
	 * (such as decoding, resizing, or fsyncing media) and should therefore be dispatched on
	 * {@link MastodonAPIController}'s bounded blocking I/O executor instead of the single API
	 * dispatch thread.
	 */
	protected boolean hasBlockingRequestBody(){
		return false;
	}

	@Override
	public MastodonAPIRequest<T> setCallback(Callback<T> callback){
		if(callback==null){
			super.setCallback(null);
			return this;
		}
		// MAMMUT: Wave 3 Q-H13 — recheck cancellation on the UI thread immediately before
		// delivering callbacks so a UI-thread cancel() that landed after OkHttp posted the
		// completion runnable never delivers stale results.
		super.setCallback(new Callback<>(){
			@Override
			public void onSuccess(T result){
				if(!gate.isCanceled())
					callback.onSuccess(result);
			}

			@Override
			public void onError(ErrorResponse error){
				if(!gate.isCanceled())
					callback.onError(error);
			}
		});
		return this;
	}

	@CallSuper
	public void validateAndPostprocessResponse(T respObj, Response httpResponse) throws IOException{
		if(respObj==null && (respTypeToken!=null || respClass!=null)){
			throw new ObjectValidationException("Server response is empty");
		}else if(respObj instanceof BaseModel){
			((BaseModel) respObj).postprocess();
		}else if(respObj instanceof List<?> respList){
			if(removeUnsupportedItems){
				Iterator<?> itr=respList.iterator();
				while(itr.hasNext()){
					Object item=itr.next();
					if(item instanceof BaseModel bm){
						try{
							bm.postprocess();
						}catch(ObjectValidationException x){
							Log.w(TAG, "Removing invalid object from list", x);
							itr.remove();
						}
					}else if(item==null){
						Log.w(TAG, "Removing null object from list");
						itr.remove();
					}
				}
			}else{
				for(Object item:respList){
					if(item instanceof BaseModel bm)
						bm.postprocess();
					else if(item==null)
						throw new ObjectValidationException("null item in list");
				}
			}
		}
	}

	void onError(ErrorResponse err){
		if(!gate.isCanceled())
			invokeErrorCallback(err);
	}

	void onError(String msg, int httpStatus, Throwable exception){
		if(!gate.isCanceled())
			invokeErrorCallback(new MastodonErrorResponse(msg, httpStatus, exception));
	}

	void onSuccess(T resp){
		if(!gate.isCanceled())
			invokeSuccessCallback(resp);
	}

	@Override
	protected void onRequestDone(){
		releaseRequestResources();
		dismissProgressDialogSafely();
	}

	private void dismissProgressDialogSafely(){
		AlertDialog dlg=progressDialog;
		progressDialog=null;
		if(dlg==null)
			return;
		Runnable dismiss=()->{
			try{
				if(dlg.isShowing())
					dlg.dismiss();
			}catch(IllegalArgumentException ignored){
				// Activity window already detached before request finished.
			}
		};
		if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
			dismiss.run();
		else
			org.joinmastodon.android.ui.utils.UiUtils.runOnUiThread(dismiss);
	}

	public enum HttpMethod{
		GET,
		POST,
		PUT,
		DELETE,
		PATCH
	}

	/**
	 * Audit R2 F9 — the cancellation protocol shared by MastodonAPIRequest and
	 * MastodonAPIController. The controller builds the request body on the API
	 * worker before it owns an OkHttp call, so a plain boolean {@code canceled}
	 * raced body construction: the worker passed the early canceled check,
	 * built the body, and enqueued anyway, sending bytes for a request the
	 * caller believed was dead (orphaning the attachment server-side). Every
	 * transition here happens under this gate's monitor, so the flag is safely
	 * visible across threads, and {@link #claim(Call)} is the recheck under
	 * that monitor immediately before enqueue: a request canceled while its
	 * body was being constructed never reaches the wire.
	 */
	public static final class EnqueueGate{
		private boolean canceled;
		private Call call;

		/** Marks the request canceled and cancels the in-flight call, if any. Idempotent. */
		public void cancel(){
			Call c;
			synchronized(this){
				canceled=true;
				c=call;
			}
			if(c!=null)
				c.cancel();
		}

		/**
		 * Rechecks cancellation under the monitor and, while the request is still
		 * live, claims the call slot. Returns false when the request was canceled
		 * while its body was being constructed — the caller must not enqueue.
		 */
		public boolean claim(@Nullable Call call){
			synchronized(this){
				if(canceled)
					return false;
				this.call=call;
				return true;
			}
		}

		/** Releases the call slot once the call has terminated. Idempotent. */
		public void release(){
			synchronized(this){
				call=null;
			}
		}

		public boolean isCanceled(){
			synchronized(this){
				return canceled;
			}
		}
	}
}
