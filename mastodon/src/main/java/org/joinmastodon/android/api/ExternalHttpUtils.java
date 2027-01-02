package org.joinmastodon.android.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.ui.utils.UiUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import okhttp3.HttpUrl;

/**
 * Shared strict HTTPS URL validation, capped response stream reading, HTTP error extraction,
 * and cancellation-aware UI callback delivery for standalone external HTTP clients in
 * {@code org.joinmastodon.android.api}.
 */
final class ExternalHttpUtils{
	static final int MAX_ERROR_MESSAGE_LENGTH=320;

	private ExternalHttpUtils(){}

	@Nullable
	static HttpUrl parseStrictHttpsUrl(@Nullable String raw){
		return parseStrictHttpsUrl(raw, true, false, false);
	}

	@Nullable
	static HttpUrl parseStrictHttpsUrl(
			@Nullable String raw,
			boolean stripTrailingSlashes,
			boolean allowQuery,
			boolean allowFragment){
		if(raw==null)
			return null;
		String u=raw.trim();
		if(!u.regionMatches(true, 0, "https://", 0, 8))
			return null;
		if(stripTrailingSlashes){
			while(u.endsWith("/"))
				u=u.substring(0, u.length()-1);
		}
		if(u.length()<=8)
			return null;
		HttpUrl parsed=HttpUrl.parse(u);
		if(parsed==null || !parsed.isHttps() || parsed.host().isEmpty())
			return null;
		if(!parsed.encodedUsername().isEmpty() || !parsed.encodedPassword().isEmpty())
			return null;
		if(!allowQuery && parsed.encodedQuery()!=null)
			return null;
		if(!allowFragment && parsed.fragment()!=null)
			return null;
		return parsed;
	}

	static String readCapped(InputStream in, int maxBytes) throws IOException{
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] buf=new byte[8192];
		int total=0;
		int read;
		while((read=in.read(buf))!=-1){
			total+=read;
			if(total>maxBytes)
				throw new IOException("Response exceeds "+maxBytes+" bytes");
			out.write(buf, 0, read);
		}
		return out.toString(StandardCharsets.UTF_8.name());
	}

	static String extractErrorMessage(
			int httpCode,
			@Nullable String responseBody,
			boolean includeErrorDescription,
			String authFailureMessage,
			String notFoundMessage){
		String detail=parseErrorDetail(responseBody, includeErrorDescription);
		if(detail!=null && !detail.isEmpty()){
			if(detail.length()>MAX_ERROR_MESSAGE_LENGTH)
				detail=detail.substring(0, MAX_ERROR_MESSAGE_LENGTH-1)+"…";
			return detail+" (HTTP "+httpCode+")";
		}
		if(httpCode==401 || httpCode==403)
			return authFailureMessage;
		if(httpCode==404)
			return notFoundMessage;
		if(httpCode==429)
			return "Rate limit exceeded (HTTP 429). Please try again shortly.";
		if(httpCode>=500)
			return "Server error (HTTP "+httpCode+"). Please try again later.";
		return "Request failed (HTTP "+httpCode+").";
	}

	@Nullable
	static String parseErrorDetail(@Nullable String body, boolean includeErrorDescription){
		if(body==null || body.trim().isEmpty())
			return null;
		try{
			JsonElement root=JsonParser.parseString(body);
			if(!root.isJsonObject())
				return null;
			JsonObject obj=root.getAsJsonObject();
			if(includeErrorDescription && obj.has("error_description") && obj.get("error_description").isJsonPrimitive())
				return obj.get("error_description").getAsString().trim();
			if(obj.has("error")){
				JsonElement err=obj.get("error");
				if(err.isJsonObject()){
					JsonObject errObj=err.getAsJsonObject();
					if(errObj.has("message") && errObj.get("message").isJsonPrimitive())
						return errObj.get("message").getAsString().trim();
				}else if(err.isJsonPrimitive()){
					return err.getAsString().trim();
				}
			}
			if(obj.has("message") && obj.get("message").isJsonPrimitive())
				return obj.get("message").getAsString().trim();
			if(obj.has("detail") && obj.get("detail").isJsonPrimitive())
				return obj.get("detail").getAsString().trim();
		}catch(Exception ignored){
		}
		return null;
	}

	static <T> void deliverSuccess(CancellableHttpCall handle, Callback<T> callback, T result){
		UiUtils.runOnUiThread(()->{
			if(!handle.isCanceled())
				callback.onSuccess(result);
		});
	}

	static <T> void deliverError(CancellableHttpCall handle, Callback<T> callback, MastodonErrorResponse err){
		UiUtils.runOnUiThread(()->{
			if(!handle.isCanceled())
				callback.onError(err);
		});
	}
}
