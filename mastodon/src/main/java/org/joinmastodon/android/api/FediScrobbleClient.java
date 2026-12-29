package org.joinmastodon.android.api;

import android.os.Handler;
import android.os.Looper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.api.requests.accounts.GetAccountRelationships;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.AccountField;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URLDecoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import okhttp3.Call;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * MAMMUT: FediScrobble profile & post-time listening pill client.
 *
 * Discovers a user's FediScrobble profile from Mastodon profile metadata fields
 * ({@code account.fields}) or profile bio HTML ({@code account.note}), fetches
 * live Now Playing / Last Played status for profile headers, and auto-batches
 * post-time lookups ({@code POST /api/v1/actors/{handle}/at}) across timeline rows.
 */
public class FediScrobbleClient{
	public static final String DEFAULT_ORIGIN="https://fediscrobble.app";
	static final int MAX_RESPONSE_BYTES=256*1024;
	static final int DEFAULT_WINDOW_SECONDS=300;
	static final int MAX_BATCH_TIMESTAMPS=50;
	private static final long BATCH_DELAY_MS=25L;
	private static final long NOW_PLAYING_CACHE_TTL_MS=20_000L;
	private static final long LIVE_AT_CACHE_TTL_MS=30_000L;
	private static final long HISTORICAL_AT_CACHE_TTL_MS=60L*60L*1000L;
	private static final long ORIGIN_BACKOFF_MS=60_000L;
	private static final long FOLLOWING_CACHE_TTL_MS=5L*60L*1000L;
	static final int MAX_CACHE_ENTRIES=2000;

	private static final MediaType JSON_MEDIA_TYPE=MediaType.parse("application/json; charset=utf-8");

	private static final Pattern BARE_HTTPS_URL=Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
	private static final Pattern BIO_ANCHOR_TAG_RE=Pattern.compile(
			"<a\\b[^>]*\\bhref=[\"'](https?://[^\"']+)[\"'][^>]*>",
			Pattern.CASE_INSENSITIVE
	);

	private static volatile OkHttpClient shortTimeoutClient;
	private static volatile Handler mainHandler;

	private static final Object CACHE_LOCK=new Object();
	private static final LinkedHashMap<String, CacheEntry<ListeningTrackResult>> AT_CACHE=new LinkedHashMap<>(128, 0.75f, true){
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, CacheEntry<ListeningTrackResult>> eldest){
			return size()>MAX_CACHE_ENTRIES;
		}
	};
	private static final LinkedHashMap<String, CacheEntry<NowPlayingResult>> NOW_PLAYING_CACHE=new LinkedHashMap<>(64, 0.75f, true){
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, CacheEntry<NowPlayingResult>> eldest){
			return size()>256;
		}
	};
	private static final ProfileTarget NEGATIVE_DISCOVERY_SENTINEL=new ProfileTarget("", "", false, "");
	private static final LinkedHashMap<DiscoveryCacheKey, ProfileTarget> DISCOVERY_CACHE=new LinkedHashMap<>(128, 0.75f, true){
		@Override
		protected boolean removeEldestEntry(Map.Entry<DiscoveryCacheKey, ProfileTarget> eldest){
			return size()>MAX_CACHE_ENTRIES;
		}
	};
	private static final AtomicLong DISCOVERY_COMPUTE_COUNT=new AtomicLong();
	private static final AtomicLong JSOUP_PARSE_COUNT=new AtomicLong();
	private static final ConcurrentHashMap<String, Long> ORIGIN_BACKOFF_UNTIL=new ConcurrentHashMap<>();

	private static final Object BATCH_LOCK=new Object();
	private static final Map<String, PendingAuthorBatch> PENDING_BATCHES=new HashMap<>();

	private static final Object FOLLOWING_LOCK=new Object();
	private static final LinkedHashMap<String, CacheEntry<Boolean>> FOLLOWING_CACHE=new LinkedHashMap<>(128, 0.75f, true){
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, CacheEntry<Boolean>> eldest){
			return size()>MAX_CACHE_ENTRIES;
		}
	};
	private static final Map<String, PendingFollowingBatch> PENDING_FOLLOWING_BATCHES=new HashMap<>();

	private static final class CacheEntry<T>{
		@Nullable
		final T value;
		final long expiresAtMs;

		CacheEntry(@Nullable T value, long expiresAtMs){
			this.value=value;
			this.expiresAtMs=expiresAtMs;
		}
	}

	private static final class DiscoveryCacheKey{
		@Nullable
		final String accountId;
		@Nullable
		final String normalizedOrigin;
		final boolean requireVerified;
		final long contentHash1;
		final long contentHash2;
		final int contentLength;
		final int hashCode;

		DiscoveryCacheKey(@Nullable String accountId, @Nullable String normalizedOrigin, boolean requireVerified,
						  long contentHash1, long contentHash2, int contentLength){
			this.accountId=accountId;
			this.normalizedOrigin=normalizedOrigin;
			this.requireVerified=requireVerified;
			this.contentHash1=contentHash1;
			this.contentHash2=contentHash2;
			this.contentLength=contentLength;
			int h=Objects.hashCode(accountId);
			h=31*h+Objects.hashCode(normalizedOrigin);
			h=31*h+(requireVerified ? 1231 : 1237);
			h=31*h+Long.hashCode(contentHash1);
			h=31*h+Long.hashCode(contentHash2);
			h=31*h+contentLength;
			this.hashCode=h;
		}

		@Override
		public boolean equals(Object o){
			if(this==o) return true;
			if(!(o instanceof DiscoveryCacheKey that)) return false;
			return requireVerified==that.requireVerified
					&& contentHash1==that.contentHash1
					&& contentHash2==that.contentHash2
					&& contentLength==that.contentLength
					&& Objects.equals(accountId, that.accountId)
					&& Objects.equals(normalizedOrigin, that.normalizedOrigin);
		}

		@Override
		public int hashCode(){
			return hashCode;
		}
	}

	private static final class PendingItem{
		final String isoTimestamp;
		final CallHandle handle;
		final Callback<ListeningTrackResult> callback;

		PendingItem(String isoTimestamp, CallHandle handle, Callback<ListeningTrackResult> callback){
			this.isoTimestamp=isoTimestamp;
			this.handle=handle;
			this.callback=callback;
		}
	}

	private static final class PendingAuthorBatch{
		final ProfileTarget target;
		final List<PendingItem> items=new ArrayList<>();
		boolean scheduled;

		PendingAuthorBatch(ProfileTarget target){
			this.target=target;
		}
	}

	private static final class PendingFollowingBatch{
		final String sessionAccountID;
		final Map<String, List<Consumer<Boolean>>> callbacksByTarget=new LinkedHashMap<>();
		boolean scheduled;

		PendingFollowingBatch(String sessionAccountID){
			this.sessionAccountID=sessionAccountID;
		}
	}

	public static final class ProfileTarget{
		public final String origin;
		public final String handle;
		public final boolean verified;
		public final String source; // "field" | "bio"

		public ProfileTarget(String origin, String handle){
			this(origin, handle, false, "field");
		}

		public ProfileTarget(String origin, String handle, boolean verified, String source){
			this.origin=origin;
			this.handle=handle;
			this.verified=verified;
			this.source=source;
		}

		public String profileUrl(){
			HttpUrl base=HttpUrl.parse(origin);
			if(base==null)
				return origin+"/users/"+handle;
			return base.newBuilder()
					.addPathSegment("users")
					.addPathSegment(handle)
					.build()
					.toString();
		}

		@Override
		public boolean equals(Object o){
			if(this==o) return true;
			if(!(o instanceof ProfileTarget that)) return false;
			return Objects.equals(origin, that.origin) && Objects.equals(handle, that.handle);
		}

		@Override
		public int hashCode(){
			return Objects.hash(origin, handle);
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

	public static final class ListeningTrackResult{
		public final boolean matched;
		public final boolean live;
		public final String track;
		public final String artist;
		@Nullable
		public final String album;
		@Nullable
		public final String coverUrl;
		public final String url;

		public ListeningTrackResult(boolean matched, boolean live, String track, String artist,
									@Nullable String album, @Nullable String coverUrl, String url){
			this.matched=matched;
			this.live=live;
			this.track=track;
			this.artist=artist;
			this.album=album;
			this.coverUrl=coverUrl;
			this.url=url;
		}
	}

	public static final class AtCacheLookup{
		public final boolean hit;
		@Nullable
		public final ListeningTrackResult track;

		private AtCacheLookup(boolean hit, @Nullable ListeningTrackResult track){
			this.hit=hit;
			this.track=track;
		}

		public static AtCacheLookup miss(){
			return new AtCacheLookup(false, null);
		}

		public static AtCacheLookup hit(@Nullable ListeningTrackResult track){
			return new AtCacheLookup(true, track);
		}
	}

	public static final class CallHandle{
		private boolean canceled;
		@Nullable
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

	private static boolean isBlank(@Nullable String s){
		return s==null || s.trim().isEmpty();
	}

	static OkHttpClient buildClient(OkHttpClient base){
		return base.newBuilder()
				.connectTimeout(2500, TimeUnit.MILLISECONDS)
				.writeTimeout(2500, TimeUnit.MILLISECONDS)
				.readTimeout(2500, TimeUnit.MILLISECONDS)
				.followRedirects(false)
				.followSslRedirects(false)
				.dns(createSafeDns(Dns.SYSTEM))
				.build();
	}

	static Dns createSafeDns(Dns delegate){
		return hostname->{
			List<InetAddress> addresses=delegate.lookup(hostname);
			if(addresses==null || addresses.isEmpty())
				throw new UnknownHostException("No addresses resolved for "+hostname);
			for(InetAddress address:addresses){
				if(isBlockedInetAddress(address))
					throw new UnknownHostException("Blocked non-public address for "+hostname);
			}
			return addresses;
		};
	}

	private static boolean isBlockedIpv4(int b0, int b1, int b2, int b3){
		// 0.0.0.0/8 ("this network")
		if(b0==0)
			return true;
		// 10.0.0.0/8 (RFC 1918)
		if(b0==10)
			return true;
		// 100.64.0.0/10 (CGNAT / shared address space, RFC 6598)
		if(b0==100 && (b1 & 0xC0)==64)
			return true;
		// 127.0.0.0/8 (loopback)
		if(b0==127)
			return true;
		// 169.254.0.0/16 (link-local)
		if(b0==169 && b1==254)
			return true;
		// 172.16.0.0/12 (RFC 1918)
		if(b0==172 && (b1 & 0xF0)==16)
			return true;
		// 192.0.0.0/24 (IETF protocol assignments)
		if(b0==192 && b1==0 && b2==0)
			return true;
		// 192.168.0.0/16 (RFC 1918)
		if(b0==192 && b1==168)
			return true;
		// 198.18.0.0/15 (RFC 2544 benchmarking)
		if(b0==198 && (b1 & 0xFE)==18)
			return true;
		// 224.0.0.0/4 (multicast) and 240.0.0.0/4 (reserved / broadcast)
		return b0>=224;
	}

	private static boolean allZero(byte[] bytes, int from, int toExclusive){
		for(int i=from; i<toExclusive; i++){
			if(bytes[i]!=0)
				return false;
		}
		return true;
	}

	static boolean isBlockedInetAddress(@Nullable InetAddress address){
		if(address==null)
			return true;
		if(address.isAnyLocalAddress()
				|| address.isLoopbackAddress()
				|| address.isLinkLocalAddress()
				|| address.isSiteLocalAddress()
				|| address.isMulticastAddress()){
			return true;
		}
		byte[] bytes=address.getAddress();
		if(bytes.length==4){
			return isBlockedIpv4(bytes[0] & 0xFF, bytes[1] & 0xFF, bytes[2] & 0xFF, bytes[3] & 0xFF);
		}else if(bytes.length==16){
			int b0=bytes[0] & 0xFF;
			int b1=bytes[1] & 0xFF;
			int b2=bytes[2] & 0xFF;
			int b3=bytes[3] & 0xFF;
			// fc00::/7 (IPv6 Unique Local Address, RFC 4193)
			if((b0 & 0xFE)==0xFC)
				return true;
			// 2001:db8::/32 (documentation range, RFC 3849)
			if(b0==0x20 && b1==0x01 && b2==0x0D && b3==0xB8)
				return true;
			// Check embedded IPv4 addresses: ::ffff:0:0/96, ::/96, ::ffff:0:0:0/96, and NAT64 64:ff9b::/96.
			boolean isIpv4Mapped=allZero(bytes, 0, 10) && (bytes[10] & 0xFF)==0xFF && (bytes[11] & 0xFF)==0xFF;
			boolean isIpv4Compatible=allZero(bytes, 0, 12);
			boolean isSiitTranslated=allZero(bytes, 0, 8) && (bytes[8] & 0xFF)==0xFF && (bytes[9] & 0xFF)==0xFF && bytes[10]==0 && bytes[11]==0;
			boolean isNat64WellKnown=b0==0x00 && b1==0x64 && b2==0xFF && b3==0x9B && allZero(bytes, 4, 12);
			if(isIpv4Mapped || isIpv4Compatible || isSiitTranslated || isNat64WellKnown){
				return isBlockedIpv4(bytes[12] & 0xFF, bytes[13] & 0xFF, bytes[14] & 0xFF, bytes[15] & 0xFF);
			}
		}
		return false;
	}

	private static OkHttpClient getClient(){
		OkHttpClient c=shortTimeoutClient;
		if(c!=null)
			return c;
		synchronized(FediScrobbleClient.class){
			if(shortTimeoutClient==null){
				shortTimeoutClient=buildClient(MastodonAPIController.getHttpClient());
			}
			return shortTimeoutClient;
		}
	}

	private static Handler getMainHandler(){
		Handler h=mainHandler;
		if(h!=null)
			return h;
		synchronized(FediScrobbleClient.class){
			if(mainHandler==null)
				mainHandler=new Handler(Looper.getMainLooper());
			return mainHandler;
		}
	}

	public static void clearCaches(){
		synchronized(CACHE_LOCK){
			AT_CACHE.clear();
			NOW_PLAYING_CACHE.clear();
			DISCOVERY_CACHE.clear();
		}
		ORIGIN_BACKOFF_UNTIL.clear();
	}

	static int getDiscoveryCacheSize(){
		synchronized(CACHE_LOCK){
			return DISCOVERY_CACHE.size();
		}
	}

	static long getDiscoveryComputeCount(){
		return DISCOVERY_COMPUTE_COUNT.get();
	}

	static long getJsoupParseCount(){
		return JSOUP_PARSE_COUNT.get();
	}

	static void resetDiscoveryStatsForTest(){
		DISCOVERY_COMPUTE_COUNT.set(0L);
		JSOUP_PARSE_COUNT.set(0L);
	}

	private static boolean isOriginBackedOff(String origin){
		Long until=ORIGIN_BACKOFF_UNTIL.get(origin);
		if(until==null)
			return false;
		if(until>System.currentTimeMillis())
			return true;
		ORIGIN_BACKOFF_UNTIL.remove(origin, until);
		return false;
	}

	private static void markOriginBackoff(String origin){
		ORIGIN_BACKOFF_UNTIL.put(origin, System.currentTimeMillis()+ORIGIN_BACKOFF_MS);
	}

	@Nullable
	public static String sanitizeHttpUrl(@Nullable String rawUrl, @Nullable String fallback){
		if(!isBlank(rawUrl)){
			HttpUrl parsed=HttpUrl.parse(rawUrl.trim());
			if(parsed!=null && parsed.isHttps()
					&& !isDisallowedHost(parsed.host())
					&& parsed.encodedUsername().isEmpty() && parsed.encodedPassword().isEmpty()){
				return parsed.toString();
			}
		}
		return fallback;
	}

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
		String host=stripTrailingDots(parsed.host().toLowerCase(Locale.ROOT));
		if(isDisallowedHost(host))
			return null;
		return "https://"+host+(parsed.port()!=443 ? ":"+parsed.port() : "");
	}

	private static String stripTrailingDots(String host){
		while(host.endsWith("."))
			host=host.substring(0, host.length()-1);
		return host;
	}

	public static boolean isStatusEligibleForPostPill(@Nullable Status status){
		return isStatusEligibleForPostPill(
				status,
				GlobalUserPreferences.fediScrobbleEnabled,
				GlobalUserPreferences.fediScrobbleShowOnPosts,
				GlobalUserPreferences.fediScrobbleOriginalPostsOnly
		);
	}

	public static boolean isStatusEligibleForPostPill(@Nullable Status status, boolean enabled, boolean showOnPosts, boolean originalPostsOnly){
		if(!enabled || !showOnPosts || status==null || status.account==null || status.createdAt==null)
			return false;
		if(status.visibility==StatusPrivacy.DIRECT)
			return false;
		if(originalPostsOnly){
			boolean isReply=!isBlank(status.inReplyToId) || !isBlank(status.inReplyToAccountId);
			boolean isQuote=status.quote!=null;
			if(isReply || isQuote)
				return false;
		}
		return true;
	}

	@Nullable
	public static ProfileTarget discoverProfileTarget(@Nullable Account account, @Nullable String configuredOrigin){
		return discoverProfileTarget(account, configuredOrigin, false);
	}

	/**
	 * Inspect an account's profile metadata fields ({@code account.fields}) and optional
	 * profile bio HTML ({@code account.note}) for a FediScrobble profile URL.
	 *
	 * Prefers verified fields ({@code verifiedAt != null}) over unverified ones.
	 * When {@code requireVerified} is true, unverified fields and bio links are ignored.
	 */
	@Nullable
	public static ProfileTarget discoverProfileTarget(@Nullable Account account, @Nullable String configuredOrigin, boolean requireVerified){
		if(account==null)
			return null;
		String normConfigured=normalizeOrigin(configuredOrigin);
		DiscoveryCacheKey cacheKey=buildDiscoveryCacheKey(account, normConfigured, requireVerified);
		ProfileTarget cached;
		synchronized(CACHE_LOCK){
			cached=DISCOVERY_CACHE.get(cacheKey);
		}
		if(cached!=null)
			return cached==NEGATIVE_DISCOVERY_SENTINEL ? null : cached;

		DISCOVERY_COMPUTE_COUNT.incrementAndGet();
		ProfileTarget computed=computeProfileTarget(account, normConfigured, requireVerified);
		synchronized(CACHE_LOCK){
			DISCOVERY_CACHE.put(cacheKey, computed!=null ? computed : NEGATIVE_DISCOVERY_SENTINEL);
		}
		return computed;
	}

	private static DiscoveryCacheKey buildDiscoveryCacheKey(Account account, @Nullable String normConfigured, boolean requireVerified){
		String accountId=(account.id!=null && !account.id.isEmpty()) ? account.id : null;
		long h1=0xcbf29ce484222325L; // FNV-1a 64-bit offset basis
		long h2=0x9e3779b97f4a7c15L; // Golden ratio seed for independent second 64-bit lane
		int totalLen=0;

		if(account.note!=null){
			int noteLen=account.note.length();
			totalLen+=noteLen;
			h1=mixLong(h1, noteLen, 0x100000001b3L);
			h2=mixLong(h2, noteLen ^ 0x11L, 0xbf58476d1ce4e5b9L);
			for(int i=0; i<noteLen; i++){
				char c=account.note.charAt(i);
				h1=(h1 ^ c)*0x100000001b3L;
				h2=(h2*31L+c) ^ (h2 >>> 27);
			}
		}else{
			h1=mixLong(h1, -1L, 0x100000001b3L);
			h2=mixLong(h2, -1L, 0xbf58476d1ce4e5b9L);
		}

		int fieldCount=account.fields!=null ? account.fields.size() : 0;
		h1=mixLong(h1, fieldCount, 0x100000001b3L);
		h2=mixLong(h2, fieldCount ^ 0x22L, 0xbf58476d1ce4e5b9L);
		if(fieldCount>0){
			for(AccountField field:account.fields){
				if(field==null){
					h1=mixLong(h1, -2L, 0x100000001b3L);
					h2=mixLong(h2, -2L, 0xbf58476d1ce4e5b9L);
					continue;
				}
				if(field.name!=null){
					int len=field.name.length();
					totalLen+=len;
					h1=mixLong(h1, len, 0x100000001b3L);
					h2=mixLong(h2, len ^ 0x33L, 0xbf58476d1ce4e5b9L);
					for(int i=0; i<len; i++){
						char c=field.name.charAt(i);
						h1=(h1 ^ c)*0x100000001b3L;
						h2=(h2*31L+c) ^ (h2 >>> 27);
					}
				}else{
					h1=mixLong(h1, -3L, 0x100000001b3L);
					h2=mixLong(h2, -3L, 0xbf58476d1ce4e5b9L);
				}

				if(field.value!=null){
					int len=field.value.length();
					totalLen+=len;
					h1=mixLong(h1, len, 0x100000001b3L);
					h2=mixLong(h2, len ^ 0x44L, 0xbf58476d1ce4e5b9L);
					for(int i=0; i<len; i++){
						char c=field.value.charAt(i);
						h1=(h1 ^ c)*0x100000001b3L;
						h2=(h2*31L+c) ^ (h2 >>> 27);
					}
				}else{
					h1=mixLong(h1, -4L, 0x100000001b3L);
					h2=mixLong(h2, -4L, 0xbf58476d1ce4e5b9L);
				}

				if(field.verifiedAt!=null){
					long sec=field.verifiedAt.getEpochSecond();
					int nano=field.verifiedAt.getNano();
					h1=mixLong(h1, 1L, 0x100000001b3L);
					h1=mixLong(h1, sec, 0x100000001b3L);
					h1=mixLong(h1, nano, 0x100000001b3L);
					h2=mixLong(h2, sec ^ 0x55L, 0xbf58476d1ce4e5b9L);
					h2=mixLong(h2, nano ^ 0x66L, 0xbf58476d1ce4e5b9L);
				}else{
					h1=mixLong(h1, 0L, 0x100000001b3L);
					h2=mixLong(h2, -5L, 0xbf58476d1ce4e5b9L);
				}
			}
		}

		return new DiscoveryCacheKey(accountId, normConfigured, requireVerified, h1, h2, totalLen);
	}

	private static long mixLong(long state, long value, long prime){
		state=(state ^ value)*prime;
		return state ^ (state >>> 32);
	}

	@Nullable
	private static ProfileTarget computeProfileTarget(Account account, @Nullable String normConfigured, boolean requireVerified){
		String customHost=null;
		int customPort=443;
		if(normConfigured!=null){
			HttpUrl parsed=HttpUrl.parse(normConfigured);
			if(parsed!=null){
				customHost=parsed.host().toLowerCase(Locale.ROOT);
				customPort=parsed.port();
			}
		}

		ProfileTarget unverifiedFieldMatch=null;
		if(account.fields!=null && !account.fields.isEmpty()){
			for(AccountField field:account.fields){
				if(field==null || field.value==null)
					continue;
				boolean verified=field.verifiedAt!=null;
				if(requireVerified && !verified)
					continue;
				String candidateUrl=extractFirstUrl(field.value);
				if(candidateUrl==null)
					continue;
				ProfileTarget target=parseProfileUrl(candidateUrl, customHost, customPort, verified, "field");
				if(target==null)
					continue;
				if(verified)
					return target;
				if(unverifiedFieldMatch==null)
					unverifiedFieldMatch=target;
			}
		}

		if(unverifiedFieldMatch!=null)
			return requireVerified ? null : unverifiedFieldMatch;

		// Fallback: inspect account.note (bio HTML) when rel="me" verification isn't required
		if(!requireVerified && !isBlank(account.note)){
			ProfileTarget bioMatch=discoverFromBioHtml(account.note, customHost, customPort);
			if(bioMatch!=null)
				return bioMatch;
		}

		return null;
	}

	@Nullable
	static ProfileTarget discoverFromBioHtml(String bioHtml, @Nullable String customHost, int customPort){
		List<String> candidates=extractBioLinkCandidates(bioHtml);
		for(String candidateUrl:candidates){
			ProfileTarget target=parseProfileUrl(candidateUrl, customHost, customPort, false, "bio");
			if(target!=null)
				return target;
		}
		return null;
	}

	private static List<String> extractBioLinkCandidates(String html){
		List<String> out=new ArrayList<>();
		Matcher anchorMatcher=BIO_ANCHOR_TAG_RE.matcher(html);
		while(anchorMatcher.find()){
			String href=anchorMatcher.group(1);
			if(isBlank(href))
				continue;
			out.add(href.trim());
		}
		if(out.isEmpty()){
			Matcher plainMatcher=BARE_HTTPS_URL.matcher(html);
			while(plainMatcher.find()){
				out.add(plainMatcher.group().trim());
			}
		}
		return out;
	}

	@Nullable
	static String extractFirstUrl(String htmlOrText){
		if(htmlOrText.indexOf('<')>=0){
			JSOUP_PARSE_COUNT.incrementAndGet();
			Document doc=Jsoup.parseBodyFragment(htmlOrText);
			Element link=doc.selectFirst("a[href]");
			if(link!=null){
				String href=link.attr("href").trim();
				if(!href.isEmpty())
					return href;
			}
		}
		Matcher m=BARE_HTTPS_URL.matcher(htmlOrText);
		return m.find() ? m.group() : null;
	}

	static boolean isDisallowedHost(@Nullable String host){
		if(isBlank(host))
			return true;
		String lower=stripTrailingDots(host.trim().toLowerCase(Locale.ROOT));
		if(lower.isEmpty())
			return true;
		if("localhost".equals(lower) || lower.endsWith(".localhost")
				|| "local".equals(lower) || lower.endsWith(".local")
				|| "internal".equals(lower) || lower.endsWith(".internal")
				|| "home.arpa".equals(lower) || lower.endsWith(".home.arpa")
				|| "localdomain".equals(lower) || lower.endsWith(".localdomain")){
			return true;
		}
		if(lower.indexOf(':')>=0 || lower.indexOf('[')>=0 || lower.indexOf(']')>=0)
			return true;
		int lastDot=lower.lastIndexOf('.');
		if(lastDot<0)
			return true;
		String lastLabel=lower.substring(lastDot+1);
		if(lastLabel.isEmpty())
			return true;
		boolean allDigits=true;
		for(int i=0; i<lastLabel.length(); i++){
			char c=lastLabel.charAt(i);
			if(c<'0' || c>'9'){
				allDigits=false;
				break;
			}
		}
		return allDigits;
	}

	static boolean isKnownFediScrobbleHost(String lowerHost, @Nullable String customHost){
		return "fediscrobble.app".equals(lowerHost)
				|| "www.fediscrobble.app".equals(lowerHost)
				|| (customHost!=null && customHost.equals(lowerHost));
	}

	@Nullable
	static ProfileTarget parseProfileUrl(String rawUrl, @Nullable String customHost, int customPort, boolean verified, String source){
		HttpUrl url=HttpUrl.parse(rawUrl);
		if(url==null || !url.isHttps())
			return null;
		if(!url.encodedUsername().isEmpty() || !url.encodedPassword().isEmpty())
			return null;
		String host=stripTrailingDots(url.host().toLowerCase(Locale.ROOT));
		if(isDisallowedHost(host))
			return null;
		if(!isKnownFediScrobbleHost(host, customHost))
			return null;
		boolean matchesDefaultOrigin=("fediscrobble.app".equals(host) || "www.fediscrobble.app".equals(host))
				&& url.port()==443;
		boolean matchesCustomOrigin=customHost!=null && customHost.equals(host) && url.port()==customPort;
		if(!matchesDefaultOrigin && !matchesCustomOrigin)
			return null;

		List<String> segments=new ArrayList<>();
		for(String seg:url.pathSegments()){
			if(!seg.isEmpty())
				segments.add(seg);
		}
		String rawHandle=null;
		if(segments.size()==2 && "users".equals(segments.get(0)) && !segments.get(1).isEmpty()){
			rawHandle=segments.get(1);
		}else if(segments.size()==1 && segments.get(0).startsWith("@") && segments.get(0).length()>1){
			rawHandle=segments.get(0).substring(1);
		}
		if(isBlank(rawHandle))
			return null;
		String handle;
		try{
			handle=URLDecoder.decode(rawHandle, StandardCharsets.UTF_8.name());
		}catch(Exception e){
			handle=rawHandle;
		}
		String canonicalHost="www.fediscrobble.app".equals(host) ? "fediscrobble.app" : host;
		String origin="https://"+canonicalHost+(url.port()!=443 ? ":"+url.port() : "");
		return new ProfileTarget(origin, handle, verified, source);
	}

	@Nullable
	public static String buildNowPlayingUrl(@Nullable ProfileTarget target){
		if(target==null || isBlank(target.origin) || isBlank(target.handle))
			return null;
		HttpUrl base=HttpUrl.parse(target.origin);
		if(base==null || !base.isHttps() || isDisallowedHost(base.host()))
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
	public static String buildAtUrl(@Nullable ProfileTarget target){
		if(target==null || isBlank(target.origin) || isBlank(target.handle))
			return null;
		HttpUrl base=HttpUrl.parse(target.origin);
		if(base==null || !base.isHttps() || isDisallowedHost(base.host()))
			return null;
		return base.newBuilder()
				.addPathSegment("api")
				.addPathSegment("v1")
				.addPathSegment("actors")
				.addPathSegment(target.handle)
				.addPathSegment("at")
				.build()
				.toString();
	}

	@Nullable
	public static NowPlayingResult parseNowPlayingResponse(@Nullable String json){
		return parseNowPlayingResponse(json, null);
	}

	@Nullable
	public static NowPlayingResult parseNowPlayingResponse(@Nullable String json, @Nullable ProfileTarget target){
		if(isBlank(json))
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
			String coverUrl=sanitizeHttpUrl(getStringOrNull(obj, "cover_url"), null);
			String startedAt=getStringOrNull(obj, "started_at");
			String fallbackUrl=target!=null ? target.profileUrl() : null;
			String url=sanitizeHttpUrl(getStringOrNull(obj, "url"), fallbackUrl);
			return new NowPlayingResult(playing, track, artist, album, coverUrl, startedAt, url);
		}catch(Exception e){
			return null;
		}
	}

	@Nullable
	public static ListeningTrackResult parseSingleAtObject(@Nullable JsonObject obj, @Nullable ProfileTarget target){
		if(obj==null)
			return null;
		boolean matched=obj.has("matched") && !obj.get("matched").isJsonNull() && obj.get("matched").getAsBoolean();
		if(!matched)
			return null;
		String track=getStringOrNull(obj, "track");
		String artist=getStringOrNull(obj, "artist");
		if(track==null || artist==null)
			return null;
		boolean live=obj.has("live") && !obj.get("live").isJsonNull() && obj.get("live").getAsBoolean();
		String album=getStringOrNull(obj, "album");
		String coverUrl=sanitizeHttpUrl(getStringOrNull(obj, "cover_url"), null);
		String fallbackUrl=target!=null ? target.profileUrl() : DEFAULT_ORIGIN;
		String url=sanitizeHttpUrl(getStringOrNull(obj, "url"), fallbackUrl);
		return new ListeningTrackResult(true, live, track, artist, album, coverUrl, url!=null ? url : fallbackUrl);
	}

	public static Map<String, ListeningTrackResult> parseBatchAtResponse(@Nullable String json, @Nullable ProfileTarget target){
		Map<String, ListeningTrackResult> out=new HashMap<>();
		if(isBlank(json))
			return out;
		try{
			JsonElement rootEl=JsonParser.parseString(json);
			if(!rootEl.isJsonObject())
				return out;
			JsonObject root=rootEl.getAsJsonObject();
			if(!root.has("results") || !root.get("results").isJsonObject())
				return out;
			JsonObject results=root.getAsJsonObject("results");
			for(Map.Entry<String, JsonElement> entry:results.entrySet()){
				JsonElement val=entry.getValue();
				if(val!=null && val.isJsonObject()){
					ListeningTrackResult parsed=parseSingleAtObject(val.getAsJsonObject(), target);
					out.put(entry.getKey(), parsed);
				}else{
					out.put(entry.getKey(), null);
				}
			}
		}catch(Exception ignored){}
		return out;
	}

	@Nullable
	private static String getStringOrNull(JsonObject obj, String key){
		if(!obj.has(key) || obj.get(key).isJsonNull())
			return null;
		String val=obj.get(key).getAsString().trim();
		return val.isEmpty() ? null : val;
	}

	private static String buildAtCacheKey(ProfileTarget target, String isoTs){
		return target.origin+"|"+target.handle.toLowerCase(Locale.ROOT)+"|"+isoTs;
	}

	private static String buildNowPlayingCacheKey(ProfileTarget target){
		return target.origin+"|"+target.handle.toLowerCase(Locale.ROOT);
	}

	private static long computeAtCacheTtlMs(Instant ts){
		long ageMs=Math.abs(System.currentTimeMillis()-ts.toEpochMilli());
		return ageMs>10L*60L*1000L ? HISTORICAL_AT_CACHE_TTL_MS : LIVE_AT_CACHE_TTL_MS;
	}

	public static AtCacheLookup getCachedListeningAt(@Nullable ProfileTarget target, @Nullable Instant createdAt){
		if(target==null || createdAt==null)
			return AtCacheLookup.miss();
		String key=buildAtCacheKey(target, createdAt.toString());
		long now=System.currentTimeMillis();
		synchronized(CACHE_LOCK){
			CacheEntry<ListeningTrackResult> entry=AT_CACHE.get(key);
			if(entry==null)
				return AtCacheLookup.miss();
			if(entry.expiresAtMs<=now){
				AT_CACHE.remove(key);
				return AtCacheLookup.miss();
			}
			return AtCacheLookup.hit(entry.value);
		}
	}

	@Nullable
	public static CallHandle fetchListeningAt(ProfileTarget target, Instant createdAt, Callback<ListeningTrackResult> callback){
		CallHandle handle=new CallHandle();
		if(target==null || createdAt==null){
			UiUtils.runOnUiThread(()->{
				if(!handle.isCanceled())
					callback.onError(new MastodonErrorResponse("Invalid FediScrobble target", -1, null));
			});
			return handle;
		}
		AtCacheLookup cached=getCachedListeningAt(target, createdAt);
		if(cached.hit){
			ListeningTrackResult track=cached.track;
			UiUtils.runOnUiThread(()->{
				if(handle.isCanceled())
					return;
				if(track!=null)
					callback.onSuccess(track);
				else
					callback.onError(new MastodonErrorResponse("No match", 404, null));
			});
			return handle;
		}
		if(isOriginBackedOff(target.origin)){
			UiUtils.runOnUiThread(()->{
				if(!handle.isCanceled())
					callback.onError(new MastodonErrorResponse("Origin backed off", 503, null));
			});
			return handle;
		}

		String isoTs=createdAt.toString();
		String batchKey=target.origin+"|"+target.handle.toLowerCase(Locale.ROOT);
		synchronized(BATCH_LOCK){
			PendingAuthorBatch batch=PENDING_BATCHES.get(batchKey);
			if(batch==null){
				batch=new PendingAuthorBatch(target);
				PENDING_BATCHES.put(batchKey, batch);
			}
			batch.items.add(new PendingItem(isoTs, handle, callback));
			if(!batch.scheduled){
				batch.scheduled=true;
				getMainHandler().postDelayed(()->flushAuthorBatch(batchKey), BATCH_DELAY_MS);
			}
		}
		return handle;
	}

	private static void flushAuthorBatch(String batchKey){
		PendingAuthorBatch batch;
		synchronized(BATCH_LOCK){
			batch=PENDING_BATCHES.remove(batchKey);
		}
		if(batch==null || batch.items.isEmpty())
			return;

		List<PendingItem> activeItems=new ArrayList<>();
		LinkedHashSet<String> uniqueTimestamps=new LinkedHashSet<>();
		for(PendingItem item:batch.items){
			if(!item.handle.isCanceled()){
				activeItems.add(item);
				uniqueTimestamps.add(item.isoTimestamp);
			}
		}
		if(activeItems.isEmpty())
			return;

		if(isOriginBackedOff(batch.target.origin)){
			failBatchItems(activeItems, "Origin backed off", 503, null);
			return;
		}

		String endpoint=buildAtUrl(batch.target);
		if(endpoint==null){
			failBatchItems(activeItems, "Invalid FediScrobble URL", -1, null);
			return;
		}

		List<String> allTs=new ArrayList<>(uniqueTimestamps);
		for(int start=0; start<allTs.size(); start+=MAX_BATCH_TIMESTAMPS){
			int end=Math.min(allTs.size(), start+MAX_BATCH_TIMESTAMPS);
			List<String> chunkTs=allTs.subList(start, end);
			Set<String> chunkSet=new LinkedHashSet<>(chunkTs);
			List<PendingItem> chunkItems=new ArrayList<>();
			for(PendingItem item:activeItems){
				if(chunkSet.contains(item.isoTimestamp))
					chunkItems.add(item);
			}
			executeBatchChunk(batch.target, endpoint, chunkTs, chunkItems);
		}
	}

	private static void executeBatchChunk(ProfileTarget target, String endpoint, List<String> chunkTs, List<PendingItem> chunkItems){
		JsonObject payload=new JsonObject();
		JsonArray tsArr=new JsonArray();
		for(String ts:chunkTs)
			tsArr.add(ts);
		payload.add("timestamps", tsArr);
		payload.addProperty("window", DEFAULT_WINDOW_SECONDS);

		// OkHttp 3.x parameter order: RequestBody.create(MediaType, String)
		RequestBody reqBody=RequestBody.create(JSON_MEDIA_TYPE, payload.toString());
		Request req=new Request.Builder()
				.url(endpoint)
				.header("Accept", "application/json")
				.post(reqBody)
				.build();

		Call call=getClient().newCall(req);
		call.enqueue(new okhttp3.Callback(){
			@Override
			public void onFailure(Call call, IOException e){
				markOriginBackoff(target.origin);
				failBatchItems(chunkItems, e.getMessage(), -1, e);
			}

			@Override
			public void onResponse(Call call, Response response){
				try(response){
					int code=response.code();
					if(!response.isSuccessful() || response.body()==null){
						if(code>=500)
							markOriginBackoff(target.origin);
						failBatchItems(chunkItems, "HTTP "+code, code, null);
						return;
					}
					String body=readCapped(response.body().byteStream(), MAX_RESPONSE_BYTES);
					Map<String, ListeningTrackResult> parsedMap=parseBatchAtResponse(body, target);
					long now=System.currentTimeMillis();
					synchronized(CACHE_LOCK){
						for(String ts:chunkTs){
							ListeningTrackResult res=parsedMap.get(ts);
							long ttl=HISTORICAL_AT_CACHE_TTL_MS;
							try{
								ttl=computeAtCacheTtlMs(Instant.parse(ts));
							}catch(Exception ignored){}
							AT_CACHE.put(buildAtCacheKey(target, ts), new CacheEntry<>(res, now+ttl));
						}
					}
					UiUtils.runOnUiThread(()->{
						for(PendingItem item:chunkItems){
							if(item.handle.isCanceled())
								continue;
							ListeningTrackResult res=parsedMap.get(item.isoTimestamp);
							if(res!=null)
								item.callback.onSuccess(res);
							else
								item.callback.onError(new MastodonErrorResponse("No match", 404, null));
						}
					});
				}catch(Exception e){
					markOriginBackoff(target.origin);
					failBatchItems(chunkItems, e.getMessage(), -1, e);
				}
			}
		});
	}

	private static void failBatchItems(List<PendingItem> items, @Nullable String msg, int code, @Nullable Throwable err){
		UiUtils.runOnUiThread(()->{
			for(PendingItem item:items){
				if(!item.handle.isCanceled())
					item.callback.onError(new MastodonErrorResponse(msg, code, err));
			}
		});
	}

	@Nullable
	public static CallHandle fetchNowPlaying(ProfileTarget target, Callback<NowPlayingResult> callback){
		String endpoint=buildNowPlayingUrl(target);
		if(endpoint==null){
			UiUtils.runOnUiThread(()->callback.onError(new MastodonErrorResponse("Invalid FediScrobble target", -1, null)));
			return null;
		}
		CallHandle handle=new CallHandle();
		String cacheKey=buildNowPlayingCacheKey(target);
		long now=System.currentTimeMillis();
		synchronized(CACHE_LOCK){
			CacheEntry<NowPlayingResult> cached=NOW_PLAYING_CACHE.get(cacheKey);
			if(cached!=null){
				if(cached.expiresAtMs>now){
					NowPlayingResult val=cached.value;
					UiUtils.runOnUiThread(()->{
						if(handle.isCanceled())
							return;
						if(val!=null)
							callback.onSuccess(val);
						else
							callback.onError(new MastodonErrorResponse("No listening data", 404, null));
					});
					return handle;
				}else{
					NOW_PLAYING_CACHE.remove(cacheKey);
				}
			}
		}

		if(isOriginBackedOff(target.origin)){
			UiUtils.runOnUiThread(()->{
				if(!handle.isCanceled())
					callback.onError(new MastodonErrorResponse("Origin backed off", 503, null));
			});
			return handle;
		}

		Request req=new Request.Builder()
				.url(endpoint)
				.header("Accept", "application/json")
				.get()
				.build();
		Call call=getClient().newCall(req);
		if(!handle.attach(call))
			return handle;
		call.enqueue(new okhttp3.Callback(){
			@Override
			public void onFailure(Call call, IOException e){
				if(handle.isCanceled() || call.isCanceled())
					return;
				markOriginBackoff(target.origin);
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
					int code=response.code();
					if(!response.isSuccessful() || response.body()==null){
						if(code>=500)
							markOriginBackoff(target.origin);
						UiUtils.runOnUiThread(()->{
							if(!handle.isCanceled())
								callback.onError(new MastodonErrorResponse("HTTP "+code, code, null));
						});
						return;
					}
					String body=readCapped(response.body().byteStream(), MAX_RESPONSE_BYTES);
					NowPlayingResult parsed=parseNowPlayingResponse(body, target);
					synchronized(CACHE_LOCK){
						NOW_PLAYING_CACHE.put(cacheKey, new CacheEntry<>(parsed, System.currentTimeMillis()+NOW_PLAYING_CACHE_TTL_MS));
					}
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
					markOriginBackoff(target.origin);
					UiUtils.runOnUiThread(()->{
						if(!handle.isCanceled())
							callback.onError(new MastodonErrorResponse(e.getMessage(), -1, e));
					});
				}
			}
		});
		return handle;
	}

	public static void recordRelationship(@Nullable String sessionAccountID, @Nullable String targetAccountID, boolean following){
		if(isBlank(sessionAccountID) || isBlank(targetAccountID))
			return;
		String key=sessionAccountID+"|"+targetAccountID;
		synchronized(FOLLOWING_LOCK){
			FOLLOWING_CACHE.put(key, new CacheEntry<>(following, System.currentTimeMillis()+FOLLOWING_CACHE_TTL_MS));
		}
	}

	public static void checkIsFollowing(@Nullable String sessionAccountID, @Nullable String targetAccountID, Consumer<Boolean> callback){
		if(isBlank(sessionAccountID) || isBlank(targetAccountID)){
			callback.accept(false);
			return;
		}
		try{
			AccountSession session=AccountSessionManager.getInstance().tryGetAccount(sessionAccountID);
			if(session!=null && session.self!=null && targetAccountID.equals(session.self.id)){
				callback.accept(true);
				return;
			}
		}catch(Exception ignored){}

		String key=sessionAccountID+"|"+targetAccountID;
		long now=System.currentTimeMillis();
		synchronized(FOLLOWING_LOCK){
			CacheEntry<Boolean> cached=FOLLOWING_CACHE.get(key);
			if(cached!=null){
				if(cached.expiresAtMs>now){
					callback.accept(Boolean.TRUE.equals(cached.value));
					return;
				}
				FOLLOWING_CACHE.remove(key);
			}

			PendingFollowingBatch batch=PENDING_FOLLOWING_BATCHES.get(sessionAccountID);
			if(batch==null){
				batch=new PendingFollowingBatch(sessionAccountID);
				PENDING_FOLLOWING_BATCHES.put(sessionAccountID, batch);
			}
			batch.callbacksByTarget.computeIfAbsent(targetAccountID, k->new ArrayList<>()).add(callback);
			if(!batch.scheduled){
				batch.scheduled=true;
				getMainHandler().postDelayed(()->flushFollowingBatch(sessionAccountID), BATCH_DELAY_MS);
			}
		}
	}

	private static void flushFollowingBatch(String sessionAccountID){
		PendingFollowingBatch batch;
		synchronized(FOLLOWING_LOCK){
			batch=PENDING_FOLLOWING_BATCHES.remove(sessionAccountID);
		}
		if(batch==null || batch.callbacksByTarget.isEmpty())
			return;

		Set<String> targetIds=new LinkedHashSet<>(batch.callbacksByTarget.keySet());
		new GetAccountRelationships(targetIds)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(List<Relationship> result){
						Map<String, Boolean> map=new HashMap<>();
						if(result!=null){
							for(Relationship r:result){
								if(r!=null && r.id!=null){
									map.put(r.id, r.following);
									recordRelationship(sessionAccountID, r.id, r.following);
								}
							}
						}
						for(Map.Entry<String, List<Consumer<Boolean>>> entry:batch.callbacksByTarget.entrySet()){
							boolean allowed=Boolean.TRUE.equals(map.get(entry.getKey()));
							if(!map.containsKey(entry.getKey()))
								recordRelationship(sessionAccountID, entry.getKey(), false);
							for(Consumer<Boolean> cb:entry.getValue())
								cb.accept(allowed);
						}
					}

					@Override
					public void onError(ErrorResponse error){
						for(List<Consumer<Boolean>> cbs:batch.callbacksByTarget.values()){
							for(Consumer<Boolean> cb:cbs)
								cb.accept(false);
						}
					}
				})
				.exec(sessionAccountID);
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
