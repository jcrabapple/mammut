package org.joinmastodon.android.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.AccountField;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;

/**
 * MAMMUT: FediScrobble profile integration.
 * Discovers a user's FediScrobble profile from their Mastodon profile metadata fields
 * (e.g. a verified link to https://fediscrobble.app/users/<handle> or a custom instance)
 * and fetches their live Now Playing / Last Played status from the CORS-enabled read API.
 */
public class FediScrobbleClient{
	public static final String DEFAULT_ORIGIN="https://fediscrobble.app";
	static final int MAX_RESPONSE_BYTES=256*1024;
	private static final Pattern BARE_HTTPS_URL=Pattern.compile("https://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);

	public static final class ProfileTarget{
		public final String origin;
		public final String handle;

		public ProfileTarget(String origin, String handle){
			this.origin=origin;
			this.handle=handle;
		}
	}

	public static final class NowPlayingResult{
		public final boolean playing;
		public final String track;
		public final String artist;
		@Nullable
		public final String album;
		@Nullable
		public final String coverUrl;
		@Nullable
		public final String startedAt;
		@Nullable
		public final String url;

		public NowPlayingResult(boolean playing, String track, String artist, @Nullable String album,
								@Nullable String coverUrl, @Nullable String startedAt, @Nullable String url){
			this.playing=playing;
			this.track=track;
			this.artist=artist;
			this.album=album;
			this.coverUrl=coverUrl;
			this.startedAt=startedAt;
			this.url=url;
		}
	}

	public static final class CallHandle{
		private boolean canceled;
		private Call call;

		public boolean isCanceled(){
			synchronized(this){
				return canceled;
			}
		}

		boolean attach(Call call){
			synchronized(this){
				if(canceled)
					return false;
				this.call=call;
				return true;
			}
		}

		public void cancel(){
			Call toCancel;
			synchronized(this){
				canceled=true;
				toCancel=call;
				call=null;
			}
			if(toCancel!=null)
				toCancel.cancel();
		}
	}

	private FediScrobbleClient(){}

	@Nullable
	public static String normalizeOrigin(@Nullable String raw){
		if(raw==null)
			return null;
		String trimmed=raw.trim();
		if(trimmed.isEmpty())
			return null;
		if(!trimmed.regionMatches(true, 0, "https://", 0, 8))
			return null;
		while(trimmed.endsWith("/"))
			trimmed=trimmed.substring(0, trimmed.length()-1);
		HttpUrl parsed=HttpUrl.parse(trimmed);
		if(parsed==null || !parsed.isHttps() || parsed.host().isEmpty())
			return null;
		if(!parsed.encodedUsername().isEmpty() || !parsed.encodedPassword().isEmpty())
			return null;
		return parsed.scheme()+"://"+parsed.host()+(parsed.port()!=443 ? ":"+parsed.port() : "");
	}

	@Nullable
	public static ProfileTarget discoverProfileTarget(@Nullable Account account, @Nullable String configuredOrigin){
		return discoverProfileTarget(account, configuredOrigin, false);
	}

	/**
	 * Inspect an account's profile fields for a FediScrobble profile URL.
	 * Prefers verified fields ({@code verifiedAt != null}) over unverified ones.
	 * When {@code requireVerified} is true, unverified fields are ignored.
	 */
	@Nullable
	public static ProfileTarget discoverProfileTarget(@Nullable Account account, @Nullable String configuredOrigin, boolean requireVerified){
		if(account==null || account.fields==null || account.fields.isEmpty())
			return null;
		String customHost=null;
		String normConfigured=normalizeOrigin(configuredOrigin);
		if(normConfigured!=null){
			HttpUrl parsed=HttpUrl.parse(normConfigured);
			if(parsed!=null)
				customHost=parsed.host().toLowerCase(Locale.ROOT);
		}

		ProfileTarget unverifiedMatch=null;
		for(AccountField field:account.fields){
			if(field==null || field.value==null)
				continue;
			if(requireVerified && field.verifiedAt==null)
				continue;
			boolean labelMentionsFediScrobble=field.name!=null && (
					field.name.toLowerCase(Locale.ROOT).contains("fediscrobble")
					|| field.name.toLowerCase(Locale.ROOT).contains("scrobble"));
			String candidateUrl=extractFirstUrl(field.value);
			if(candidateUrl==null)
				continue;
			ProfileTarget target=parseProfileUrl(candidateUrl, customHost, labelMentionsFediScrobble);
			if(target==null)
				continue;
			if(field.verifiedAt!=null)
				return target;
			if(unverifiedMatch==null)
				unverifiedMatch=target;
		}
		return requireVerified ? null : unverifiedMatch;
	}

	@Nullable
	static String extractFirstUrl(String htmlOrText){
		Document doc=Jsoup.parseBodyFragment(htmlOrText);
		Element link=doc.selectFirst("a[href]");
		if(link!=null){
			String href=link.attr("href").trim();
			if(!href.isEmpty())
				return href;
		}
		Matcher m=BARE_HTTPS_URL.matcher(htmlOrText);
		return m.find() ? m.group() : null;
	}

	@Nullable
	static ProfileTarget parseProfileUrl(String rawUrl, @Nullable String customHost, boolean labelMentionsFediScrobble){
		HttpUrl url=HttpUrl.parse(rawUrl);
		if(url==null || !url.isHttps())
			return null;
		String host=url.host().toLowerCase(Locale.ROOT);
		boolean knownHost="fediscrobble.app".equals(host)
				|| "www.fediscrobble.app".equals(host)
				|| host.startsWith("fediscrobble.")
				|| host.contains(".fediscrobble.")
				|| (customHost!=null && customHost.equals(host));
		if(!knownHost && !labelMentionsFediScrobble)
			return null;

		List<String> segments=url.pathSegments();
		String handle=null;
		if(segments.size()>=2 && "users".equals(segments.get(0)) && !segments.get(1).isEmpty()){
			handle=segments.get(1);
		}else if(segments.size()>=1 && segments.get(0).startsWith("@") && segments.get(0).length()>1){
			handle=segments.get(0).substring(1);
		}
		if(handle==null)
			return null;
		String origin=url.scheme()+"://"+url.host()+(url.port()!=443 ? ":"+url.port() : "");
		return new ProfileTarget(origin, handle);
	}

	@Nullable
	public static String buildNowPlayingUrl(@Nullable ProfileTarget target){
		if(target==null || target.origin==null || target.handle==null || target.handle.isEmpty())
			return null;
		HttpUrl base=HttpUrl.parse(target.origin);
		if(base==null)
			return null;
		return base.newBuilder()
				.addPathSegment("api")
				.addPathSegment("v1")
				.addPathSegment("actors")
				.addPathSegment(target.handle)
				.addPathSegment("now-playing")
				.build()
				.toString();
	}

	@Nullable
	public static NowPlayingResult parseNowPlayingResponse(@Nullable String json){
		if(json==null || json.trim().isEmpty())
			return null;
		try{
			JsonElement rootEl=JsonParser.parseString(json);
			if(!rootEl.isJsonObject())
				return null;
			JsonObject obj=rootEl.getAsJsonObject();
			boolean playing=obj.has("playing") && !obj.get("playing").isJsonNull() && obj.get("playing").getAsBoolean();
			String track=getStringOrNull(obj, "track");
			String artist=getStringOrNull(obj, "artist");
			if(track==null || artist==null)
				return null;
			String album=getStringOrNull(obj, "album");
			String coverUrl=getStringOrNull(obj, "cover_url");
			String startedAt=getStringOrNull(obj, "started_at");
			String url=getStringOrNull(obj, "url");
			return new NowPlayingResult(playing, track, artist, album, coverUrl, startedAt, url);
		}catch(Exception e){
			return null;
		}
	}

	@Nullable
	private static String getStringOrNull(JsonObject obj, String key){
		if(!obj.has(key) || obj.get(key).isJsonNull())
			return null;
		String val=obj.get(key).getAsString().trim();
		return val.isEmpty() ? null : val;
	}

	@Nullable
	public static CallHandle fetchNowPlaying(ProfileTarget target, Callback<NowPlayingResult> callback){
		String endpoint=buildNowPlayingUrl(target);
		if(endpoint==null){
			UiUtils.runOnUiThread(()->callback.onError(new MastodonErrorResponse("Invalid FediScrobble target", -1, null)));
			return null;
		}
		CallHandle handle=new CallHandle();
		Request req=new Request.Builder()
				.url(endpoint)
				.header("Accept", "application/json")
				.get()
				.build();
		Call call=MastodonAPIController.getHttpClient().newCall(req);
		if(!handle.attach(call))
			return handle;
		call.enqueue(new okhttp3.Callback(){
			@Override
			public void onFailure(Call call, IOException e){
				if(handle.isCanceled() || call.isCanceled())
					return;
				UiUtils.runOnUiThread(()->{
					if(!handle.isCanceled())
						callback.onError(new MastodonErrorResponse(e.getMessage(), -1, e));
				});
			}

			@Override
			public void onResponse(Call call, Response response){
				try(response){
					if(handle.isCanceled() || call.isCanceled())
						return;
					if(!response.isSuccessful() || response.body()==null){
						int code=response.code();
						UiUtils.runOnUiThread(()->{
							if(!handle.isCanceled())
								callback.onError(new MastodonErrorResponse("HTTP "+code, code, null));
						});
						return;
					}
					String body=readCapped(response.body().byteStream(), MAX_RESPONSE_BYTES);
					NowPlayingResult parsed=parseNowPlayingResponse(body);
					UiUtils.runOnUiThread(()->{
						if(handle.isCanceled())
							return;
						if(parsed!=null)
							callback.onSuccess(parsed);
						else
							callback.onError(new MastodonErrorResponse("No listening data", 404, null));
					});
				}catch(Exception e){
					if(handle.isCanceled() || call.isCanceled())
						return;
					UiUtils.runOnUiThread(()->{
						if(!handle.isCanceled())
							callback.onError(new MastodonErrorResponse(e.getMessage(), -1, e));
					});
				}
			}
		});
		return handle;
	}

	private static String readCapped(InputStream in, int maxBytes) throws IOException{
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] buf=new byte[4096];
		int total=0;
		int n;
		while((n=in.read(buf))!=-1){
			int toWrite=Math.min(n, maxBytes-total);
			if(toWrite>0){
				out.write(buf, 0, toWrite);
				total+=toWrite;
			}
			if(total>=maxBytes)
				break;
		}
		return out.toString(StandardCharsets.UTF_8);
	}
}
