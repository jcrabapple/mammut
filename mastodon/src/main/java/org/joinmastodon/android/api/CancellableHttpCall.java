package org.joinmastodon.android.api;

import androidx.annotation.Nullable;
import okhttp3.Call;

/**
 * Synchronized cancellation handle for an in-flight OkHttp {@link Call} and any preceding
 * background work. External HTTP clients subclass this to preserve their public nested handle types.
 */
public class CancellableHttpCall{
	private boolean canceled;
	@Nullable
	private Call currentCall;

	public boolean isCanceled(){
		synchronized(this){
			return canceled;
		}
	}

	boolean attach(@Nullable Call call){
		synchronized(this){
			if(canceled)
				return false;
			currentCall=call;
			return true;
		}
	}

	public void cancel(){
		Call toCancel;
		synchronized(this){
			canceled=true;
			toCancel=currentCall;
			currentCall=null;
		}
		if(toCancel!=null)
			toCancel.cancel();
	}
}
