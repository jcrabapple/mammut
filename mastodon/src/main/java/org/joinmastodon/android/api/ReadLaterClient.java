package org.joinmastodon.android.api;

import android.content.Context;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.ReadLaterService;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.TopLinksGrouping;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * MAMMUT: Client-side "Send Link to Read-Later" integration supporting Linkding, Karakeep,
 * Linkwarden, Wallabag, Raindrop.io, Readwise Reader, and Custom Webhooks.
 *
 * All URL normalization, commentary/attribution formatting, and per-service HTTP specs
 * (method, URL, auth header, JSON body) are pure JVM methods with zero Android dependencies
 * so every provider contract is directly unit-tested.
 */
public final class ReadLaterClient{
	public static final String RAINDROP_API_ORIGIN="https://api.raindrop.io";
	public static final String READWISE_API_ORIGIN="https://readwise.io";
	public static final String SAVED_USING_MAMMUT="Mammut";

	static final int MAX_RESPONSE_BYTES=256*1024;
	private static final int TIMEOUT_SECONDS=20;
	private static final int MAX_ERROR_MESSAGE_LENGTH=320;
	private static final int MAX_SAVED_CACHE=500;
	private static final long WALLABAG_EXPIRY_MARGIN_MS=60_000L;

	private static final Gson GSON=new Gson();
	private static final MediaType JSON=MediaType.get("application/json; charset=utf-8");

	private static final String[] SERVER_API_SUFFIXES={
			"/api/v1/bookmarks",
			"/api/v1/links",
			"/api/bookmarks",
			"/api/entries.json",
			"/api/entries",
			"/api/v1",
			"/api"
	};

	private static final Pattern TRAILING_URL_RE=Pattern.compile("(?i)(?:^|\\s+)https?://\\S+\\s*$");

	private static final Object STATE_LOCK=new Object();
	private static final Set<String> IN_FLIGHT_KEYS=new HashSet<>();
	private static final LinkedHashMap<String, Boolean> SAVED_KEYS=new LinkedHashMap<>(128, 0.75f, true){
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest){
			return size()>MAX_SAVED_CACHE;
		}
	};
	private static final Map<String, TokenCacheEntry> WALLABAG_TOKENS=new HashMap<>();

	private static volatile OkHttpClient httpClient;
	private static String cachedScopedClientKey;
	private static OkHttpClient cachedScopedClient;

	private ReadLaterClient(){}

	/** Immutable snapshot of the read-later configuration. */
	public static final class Config{
		public final ReadLaterService service;
		public final String serverUrl;
		public final String apiToken;
		public final String wallabagClientId;
		public final String wallabagClientSecret;
		public final String wallabagUsername;
		public final String wallabagPassword;
		public final String defaultTags;
		public final boolean trustUserCerts;
		public final String trustedCertHost;
		public final String trustedCertSha256;

		public Config(
				@Nullable ReadLaterService service,
				@Nullable String serverUrl,
				@Nullable String apiToken,
				@Nullable String wallabagClientId,
				@Nullable String wallabagClientSecret,
				@Nullable String wallabagUsername,
				@Nullable String wallabagPassword,
				@Nullable String defaultTags){
			this(service, serverUrl, apiToken, wallabagClientId, wallabagClientSecret,
					wallabagUsername, wallabagPassword, defaultTags, false, "", "");
		}

		public Config(
				@Nullable ReadLaterService service,
				@Nullable String serverUrl,
				@Nullable String apiToken,
				@Nullable String wallabagClientId,
				@Nullable String wallabagClientSecret,
				@Nullable String wallabagUsername,
				@Nullable String wallabagPassword,
				@Nullable String defaultTags,
				boolean trustUserCerts,
				@Nullable String trustedCertHost,
				@Nullable String trustedCertSha256){
			this.service=service==null ? ReadLaterService.OFF : service;
			this.serverUrl=nonNullTrimmed(serverUrl);
			this.apiToken=nonNullTrimmed(apiToken);
			this.wallabagClientId=nonNullTrimmed(wallabagClientId);
			this.wallabagClientSecret=nonNullTrimmed(wallabagClientSecret);
			this.wallabagUsername=nonNullTrimmed(wallabagUsername);
			this.wallabagPassword=wallabagPassword==null ? "" : wallabagPassword;
			this.defaultTags=nonNullTrimmed(defaultTags);
			this.trustUserCerts=trustUserCerts;
			this.trustedCertHost=nonNullTrimmed(trustedCertHost);
			this.trustedCertSha256=ReadLaterTlsHelper.normalizeFingerprint(trustedCertSha256);
		}

		public static Config fromPreferences(){
			return new Config(
					GlobalUserPreferences.readLaterService,
					GlobalUserPreferences.readLaterServerUrl,
					GlobalUserPreferences.readLaterApiToken,
					GlobalUserPreferences.readLaterWallabagClientId,
					GlobalUserPreferences.readLaterWallabagClientSecret,
					GlobalUserPreferences.readLaterWallabagUsername,
					GlobalUserPreferences.readLaterWallabagPassword,
					GlobalUserPreferences.readLaterDefaultTags,
					GlobalUserPreferences.readLaterTrustUserCerts,
					GlobalUserPreferences.readLaterTrustedCertHost,
					GlobalUserPreferences.readLaterTrustedCertSha256
			);
		}
	}

	/** Clean extracted item + poster commentary/attribution ready to send to any provider. */
	public static final class ReadLaterItem{
		public final String url;
		public final String canonicalKey;
		public final String title;
		public final String commentary;
		public final String authorName;
		public final String authorHandle;
		public final String sourcePostUrl;
		public final List<String> tags;

		public ReadLaterItem(
				String url,
				String canonicalKey,
				@Nullable String title,
				@Nullable String commentary,
				@Nullable String authorName,
				@Nullable String authorHandle,
				@Nullable String sourcePostUrl,
				@Nullable List<String> tags){
			this.url=nonNullTrimmed(url);
			this.canonicalKey=nonNullTrimmed(canonicalKey);
			this.title=nonNullTrimmed(title);
			this.commentary=commentary==null ? "" : commentary.trim();
			this.authorName=nonNullTrimmed(authorName);
			this.authorHandle=nonNullTrimmed(authorHandle);
			this.sourcePostUrl=nonNullTrimmed(sourcePostUrl);
			this.tags=tags==null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(tags));
		}
	}

	/** Selectable external link found inside a Mastodon status. */
	public static final class LinkCandidate{
		public final String url;
		public final String canonicalKey;
		public final String title;
		public final String displayHost;
		@Nullable
		public final Card card;

		public LinkCandidate(String url, String canonicalKey, @Nullable String title, String displayHost, @Nullable Card card){
			this.url=url;
			this.canonicalKey=canonicalKey;
			this.title=title==null ? "" : title.trim();
			this.displayHost=displayHost==null ? "" : displayHost;
			this.card=card;
		}
	}

	/** Pure HTTP specification returned by per-service request builders. */
	public static final class HttpSpec{
		public final String method;
		public final String url;
		@Nullable
		public final String authorizationHeader;
		@Nullable
		public final String jsonBody;

		public HttpSpec(String method, String url, @Nullable String authorizationHeader, @Nullable String jsonBody){
			this.method=method;
			this.url=url;
			this.authorizationHeader=authorizationHeader;
			this.jsonBody=jsonBody;
		}
	}

	/** Cancellable handle covering any multi-step HTTP flow. */
	public static final class Handle{
		private boolean canceled;
		private Call currentCall;

		public boolean isCanceled(){
			synchronized(this){
				return canceled;
			}
		}

		boolean attach(Call call){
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

	private static final class TokenCacheEntry{
		final String accessToken;
		final long expiresAtMillis;

		TokenCacheEntry(String accessToken, long expiresAtMillis){
			this.accessToken=accessToken;
			this.expiresAtMillis=expiresAtMillis;
		}
	}

	public static boolean isConfigured(){
		return isConfigured(Config.fromPreferences());
	}

	public static boolean isConfigured(@Nullable Config cfg){
		if(cfg==null || cfg.service==ReadLaterService.OFF)
			return false;
		return switch(cfg.service){
			case LINKDING, KARAKEEP, LINKWARDEN ->
					normalizeServerBaseUrl(cfg.serverUrl)!=null && !cfg.apiToken.isEmpty();
			case WALLABAG ->
					normalizeServerBaseUrl(cfg.serverUrl)!=null
							&& !cfg.wallabagClientId.isEmpty()
							&& !cfg.wallabagClientSecret.isEmpty()
							&& !cfg.wallabagUsername.isEmpty()
							&& !cfg.wallabagPassword.isEmpty();
			case RAINDROP, READWISE -> !cfg.apiToken.isEmpty();
			case WEBHOOK -> normalizeWebhookUrl(cfg.serverUrl)!=null;
			default -> false;
		};
	}

	/**
	 * Normalize a self-hosted read-later server base URL (Linkding, Karakeep, Linkwarden, Wallabag).
	 * Strictly requires {@code https://}, rejects embedded credentials, query strings, or fragments,
	 * strips accidentally pasted API path suffixes, and preserves reverse-proxy subpaths.
	 */
	@Nullable
	public static String normalizeServerBaseUrl(@Nullable String raw){
		if(raw==null)
			return null;
		String u=raw.trim();
		if(!u.regionMatches(true, 0, "https://", 0, 8))
			return null;
		while(u.endsWith("/"))
			u=u.substring(0, u.length()-1);
		if(u.length()<=8)
			return null;
		HttpUrl parsed=HttpUrl.parse(u);
		if(parsed==null || !parsed.isHttps() || parsed.host().isEmpty())
			return null;
		if(!parsed.encodedUsername().isEmpty() || !parsed.encodedPassword().isEmpty())
			return null;
		if(parsed.encodedQuery()!=null || parsed.fragment()!=null)
			return null;

		String canonical=parsed.toString();
		while(canonical.endsWith("/"))
			canonical=canonical.substring(0, canonical.length()-1);

		String lower=canonical.toLowerCase(Locale.ROOT);
		for(String suffix:SERVER_API_SUFFIXES){
			if(lower.endsWith(suffix)){
				canonical=canonical.substring(0, canonical.length()-suffix.length());
				break;
			}
		}
		while(canonical.endsWith("/"))
			canonical=canonical.substring(0, canonical.length()-1);
		return canonical.length()>8 ? canonical : null;
	}

	/**
	 * Normalize a custom webhook URL. Requires {@code https://} with no embedded credentials
	 * or fragment, while intentionally preserving query parameters used as webhook tokens.
	 */
	@Nullable
	public static String normalizeWebhookUrl(@Nullable String raw){
		if(raw==null)
			return null;
		String u=raw.trim();
		if(!u.regionMatches(true, 0, "https://", 0, 8))
			return null;
		if(u.length()<=8)
			return null;
		HttpUrl parsed=HttpUrl.parse(u);
		if(parsed==null || !parsed.isHttps() || parsed.host().isEmpty())
			return null;
		if(!parsed.encodedUsername().isEmpty() || !parsed.encodedPassword().isEmpty())
			return null;
		if(parsed.fragment()!=null)
			return null;
		return parsed.toString();
	}

	/** Parse comma/semicolon-separated default tags, stripping leading {@code #} and deduplicating. */
	public static List<String> parseTags(@Nullable String raw){
		if(raw==null || raw.trim().isEmpty())
			return Collections.emptyList();
		String[] parts=raw.split("[,;]+");
		List<String> out=new ArrayList<>();
		Set<String> seenLower=new HashSet<>();
		for(String part:parts){
			String tag=part.trim();
			while(tag.startsWith("#"))
				tag=tag.substring(1).trim();
			if(tag.isEmpty())
				continue;
			String lower=tag.toLowerCase(Locale.ROOT);
			if(seenLower.add(lower))
				out.add(tag);
		}
		return out;
	}

	/** Extract selectable external links from a status using the same rules as Top Links. */
	public static List<LinkCandidate> extractLinkCandidates(@Nullable Status status){
		if(status==null)
			return Collections.emptyList();
		List<TopLinksGrouping.ExtractedLink> extracted=TopLinksGrouping.extractLinks(status);
		if(extracted.isEmpty())
			return Collections.emptyList();
		List<LinkCandidate> out=new ArrayList<>(extracted.size());
		for(TopLinksGrouping.ExtractedLink link:extracted){
			String title=(link.card!=null && link.card.title!=null) ? link.card.title.trim() : "";
			out.add(new LinkCandidate(link.url.cleanUrl, link.url.canonicalKey, title, link.url.displayHost, link.card));
		}
		return out;
	}

	/** Build a {@link ReadLaterItem} from a preview {@link Card} and optional owning {@link Status}. */
	public static ReadLaterItem buildItemFromCard(Card card, @Nullable Status status, @Nullable String defaultTags){
		String rawUrl=card!=null && card.url!=null ? card.url.trim() : "";
		TopLinksGrouping.CanonicalUrl canonical=TopLinksGrouping.canonicalizeUrl(rawUrl);
		String title=card!=null && card.title!=null ? card.title.trim() : "";
		return buildItem(rawUrl, canonical, title, status, defaultTags);
	}

	/**
	 * Build a {@link ReadLaterItem} from a {@link Status}, using {@code chosenLink} when supplied
	 * or falling back to the Mastodon post's permalink when the post has no external links.
	 */
	public static ReadLaterItem buildItemFromStatus(Status status, @Nullable LinkCandidate chosenLink, @Nullable String defaultTags){
		if(chosenLink!=null){
			return buildItem(
					chosenLink.url,
					TopLinksGrouping.canonicalizeUrl(chosenLink.url),
					chosenLink.title,
					status,
					defaultTags);
		}
		Status content=status.getContentStatus();
		String postUrl=firstNonEmpty(content!=null ? content.url : null, status.url);
		TopLinksGrouping.CanonicalUrl canonical=TopLinksGrouping.canonicalizeUrl(postUrl);
		return buildItem(postUrl, canonical, "", status, defaultTags);
	}

	private static ReadLaterItem buildItem(
			String rawUrl,
			@Nullable TopLinksGrouping.CanonicalUrl canonical,
			@Nullable String title,
			@Nullable Status status,
			@Nullable String defaultTags){
		String cleanUrl=canonical!=null ? canonical.cleanUrl : rawUrl;
		String canonicalKey=canonical!=null ? canonical.canonicalKey : rawUrl;
		String displayHost=canonical!=null ? canonical.displayHost : "";

		String commentary="";
		String authorName="";
		String authorHandle="";
		String sourcePostUrl="";

		if(status!=null){
			Status content=status.getContentStatus();
			if(content==null)
				content=status;

			Account author=content.account!=null ? content.account : status.account;
			authorName=cleanDisplayName(author);
			authorHandle=normalizeHandle(author);

			String rawPostUrl=firstNonEmpty(content.url, status.url);
			TopLinksGrouping.CanonicalUrl postCanonical=TopLinksGrouping.canonicalizeUrl(rawPostUrl);
			if(postCanonical!=null){
				sourcePostUrl=postCanonical.cleanUrl;
			}else if(rawPostUrl.regionMatches(true, 0, "https://", 0, 8)
					|| rawPostUrl.regionMatches(true, 0, "http://", 0, 7)){
				sourcePostUrl=rawPostUrl;
			}

			String bodyText=extractCommentaryText(content.content, canonicalKey, displayHost, cleanUrl);
			String spoiler=content.spoilerText!=null ? content.spoilerText.trim() : "";
			if(!spoiler.isEmpty() && !bodyText.isEmpty()){
				commentary="[CW: "+spoiler+"]\n\n"+bodyText;
			}else if(!spoiler.isEmpty()){
				commentary="[CW: "+spoiler+"]";
			}else{
				commentary=bodyText;
			}
		}

		return new ReadLaterItem(
				cleanUrl,
				canonicalKey,
				title,
				commentary,
				authorName,
				authorHandle,
				sourcePostUrl,
				parseTags(defaultTags));
	}

	static String extractCommentaryText(
			@Nullable String html,
			@Nullable String savedCanonicalKey,
			@Nullable String savedHost,
			@Nullable String savedCleanUrl){
		if(html==null || html.trim().isEmpty())
			return "";
		Document doc=Jsoup.parseBodyFragment(html);
		doc.outputSettings(new Document.OutputSettings().prettyPrint(false));

		// Drop redundant anchor text that merely repeats the saved article URL
		if(savedCanonicalKey!=null && !savedCanonicalKey.isEmpty()){
			for(Element a:doc.select("a[href]")){
				String href=a.attr("href");
				TopLinksGrouping.CanonicalUrl c=TopLinksGrouping.canonicalizeUrl(href);
				if(c!=null && savedCanonicalKey.equals(c.canonicalKey)){
					String anchorText=a.text().trim();
					if(looksLikeUrlText(anchorText, href, savedHost)){
						a.remove();
					}
				}
			}
		}

		for(Element br:doc.select("br")){
			br.replaceWith(new TextNode("\n"));
		}
		for(Element block:doc.select("p, blockquote, li, div")){
			block.appendChild(new TextNode("\n\n"));
		}

		String text=doc.body().wholeText();
		text=text.replace('\u00A0', ' ');
		text=text.replace("\r\n", "\n").replace('\r', '\n');
		text=text.replaceAll("[ \\t]+\\n", "\n");
		text=text.replaceAll("\\n[ \\t]+", "\n");
		text=text.replaceAll("\\n{3,}", "\n\n");
		text=text.replaceAll("[ \\t]{2,}", " ");
		text=text.trim();

		if(!text.isEmpty() && savedCanonicalKey!=null && !savedCanonicalKey.isEmpty()){
			text=stripTrailingSavedUrl(text, savedCanonicalKey, savedCleanUrl);
		}
		return text;
	}

	private static String stripTrailingSavedUrl(String text, String savedCanonicalKey, @Nullable String savedCleanUrl){
		String current=text;
		for(int i=0;i<2;i++){
			String trimmed=current.trim();
			if(savedCleanUrl!=null && !savedCleanUrl.isEmpty() && trimmed.endsWith(savedCleanUrl)){
				current=trimmed.substring(0, trimmed.length()-savedCleanUrl.length()).trim();
				continue;
			}
			var m=TRAILING_URL_RE.matcher(trimmed);
			if(m.find()){
				String candidate=trimmed.substring(m.start(), m.end()).trim();
				TopLinksGrouping.CanonicalUrl parsed=TopLinksGrouping.canonicalizeUrl(candidate);
				if(parsed!=null && savedCanonicalKey.equals(parsed.canonicalKey)){
					current=trimmed.substring(0, m.start()).trim();
					continue;
				}
			}
			break;
		}
		return current;
	}

	private static boolean looksLikeUrlText(String anchorText, String href, @Nullable String host){
		if(anchorText.isEmpty())
			return true;
		String stripped=anchorText.replace("\u2026", "").replace("...", "").trim();
		if(stripped.isEmpty())
			return true;
		String lower=stripped.toLowerCase(Locale.ROOT);
		if(lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www."))
			return true;
		if(host!=null && !host.isEmpty() && lower.startsWith(host.toLowerCase(Locale.ROOT)))
			return true;
		return href!=null && href.toLowerCase(Locale.ROOT).contains(lower) && lower.contains("/");
	}

	private static String cleanDisplayName(@Nullable Account account){
		if(account==null)
			return "";
		if(account.displayName!=null && !account.displayName.trim().isEmpty()){
			String cleaned=account.displayName.replaceAll(":([a-zA-Z0-9_]+):", "").replaceAll("\\s+", " ").trim();
			if(!cleaned.isEmpty())
				return cleaned;
		}
		return account.username==null ? "" : account.username.trim();
	}

	private static String normalizeHandle(@Nullable Account account){
		if(account==null)
			return "";
		String acct=nonNullTrimmed(account.acct);
		if(acct.isEmpty())
			acct=nonNullTrimmed(account.username);
		if(acct.isEmpty())
			return "";
		return acct.startsWith("@") ? acct : "@"+acct;
	}

	/** Format commentary + author attribution + Mastodon post link into a clean human note. */
	public static String buildFormattedNote(@Nullable ReadLaterItem item){
		if(item==null)
			return "";
		String attribution=formatAttribution(item.authorName, item.authorHandle);
		boolean hasCommentary=!item.commentary.isEmpty();
		boolean hasAttribution=!attribution.isEmpty();
		boolean hasSource=!item.sourcePostUrl.isEmpty() && !item.sourcePostUrl.equals(item.url);

		StringBuilder sb=new StringBuilder();
		if(hasCommentary){
			sb.append(item.commentary);
			if(hasAttribution || hasSource){
				sb.append("\n\n");
				if(hasAttribution)
					sb.append("— ").append(attribution);
				if(hasSource){
					if(hasAttribution)
						sb.append('\n');
					sb.append(item.sourcePostUrl);
				}
			}
		}else if(hasAttribution){
			sb.append("Shared by ").append(attribution);
			if(hasSource)
				sb.append('\n').append(item.sourcePostUrl);
		}else if(hasSource){
			sb.append(item.sourcePostUrl);
		}
		return sb.toString().trim();
	}

	private static String formatAttribution(String authorName, String authorHandle){
		boolean hasName=!authorName.isEmpty();
		boolean hasHandle=!authorHandle.isEmpty();
		if(hasName && hasHandle){
			String bareHandle=authorHandle.startsWith("@") ? authorHandle.substring(1) : authorHandle;
			if(authorName.equalsIgnoreCase(bareHandle) || authorName.equalsIgnoreCase(authorHandle))
				return authorHandle;
			return authorName+" ("+authorHandle+")";
		}
		return hasHandle ? authorHandle : authorName;
	}

	/** Build the exact save HTTP request spec for any configured service. */
	public static HttpSpec buildSaveRequestSpec(Config cfg, ReadLaterItem item, @Nullable String wallabagAccessToken){
		return buildSaveRequestSpec(cfg, item, wallabagAccessToken, Instant.now());
	}

	static HttpSpec buildSaveRequestSpec(Config cfg, ReadLaterItem item, @Nullable String wallabagAccessToken, Instant now){
		String note=buildFormattedNote(item);
		return switch(cfg.service){
			case LINKDING -> {
				String base=requireServerBase(cfg.serverUrl);
				JsonObject obj=new JsonObject();
				obj.addProperty("url", item.url);
				if(!item.title.isEmpty())
					obj.addProperty("title", item.title);
				if(!note.isEmpty())
					obj.addProperty("notes", note);
				if(!item.tags.isEmpty())
					obj.add("tag_names", toStringArray(item.tags));
				obj.addProperty("unread", true);
				yield new HttpSpec("POST", base+"/api/bookmarks/", "Token "+cfg.apiToken, GSON.toJson(obj));
			}
			case KARAKEEP -> {
				String base=requireServerBase(cfg.serverUrl);
				JsonObject obj=new JsonObject();
				obj.addProperty("type", "link");
				obj.addProperty("url", item.url);
				if(!item.title.isEmpty())
					obj.addProperty("title", item.title);
				if(!note.isEmpty())
					obj.addProperty("note", note);
				yield new HttpSpec("POST", base+"/api/v1/bookmarks", "Bearer "+cfg.apiToken, GSON.toJson(obj));
			}
			case LINKWARDEN -> {
				String base=requireServerBase(cfg.serverUrl);
				JsonObject obj=new JsonObject();
				obj.addProperty("url", item.url);
				if(!item.title.isEmpty())
					obj.addProperty("name", item.title);
				if(!note.isEmpty())
					obj.addProperty("description", note);
				if(!item.tags.isEmpty()){
					JsonArray tagsArr=new JsonArray();
					for(String t:item.tags){
						JsonObject tagObj=new JsonObject();
						tagObj.addProperty("name", t);
						tagsArr.add(tagObj);
					}
					obj.add("tags", tagsArr);
				}
				yield new HttpSpec("POST", base+"/api/v1/links", "Bearer "+cfg.apiToken, GSON.toJson(obj));
			}
			case WALLABAG -> {
				String base=requireServerBase(cfg.serverUrl);
				JsonObject obj=new JsonObject();
				obj.addProperty("url", item.url);
				if(!item.title.isEmpty())
					obj.addProperty("title", item.title);
				if(!item.sourcePostUrl.isEmpty() && !item.sourcePostUrl.equals(item.url))
					obj.addProperty("origin_url", item.sourcePostUrl);
				if(!item.tags.isEmpty())
					obj.addProperty("tags", String.join(",", item.tags));
				String bearer=wallabagAccessToken==null ? "" : wallabagAccessToken;
				yield new HttpSpec("POST", base+"/api/entries.json", "Bearer "+bearer, GSON.toJson(obj));
			}
			case RAINDROP -> {
				JsonObject obj=new JsonObject();
				obj.addProperty("link", item.url);
				if(!item.title.isEmpty())
					obj.addProperty("title", item.title);
				if(!note.isEmpty())
					obj.addProperty("note", note);
				if(!item.tags.isEmpty())
					obj.add("tags", toStringArray(item.tags));
				obj.add("pleaseParse", new JsonObject());
				yield new HttpSpec("POST", RAINDROP_API_ORIGIN+"/rest/v1/raindrop", "Bearer "+cfg.apiToken, GSON.toJson(obj));
			}
			case READWISE -> {
				JsonObject obj=new JsonObject();
				obj.addProperty("url", item.url);
				if(!item.title.isEmpty())
					obj.addProperty("title", item.title);
				if(!note.isEmpty())
					obj.addProperty("notes", note);
				if(!item.tags.isEmpty())
					obj.add("tags", toStringArray(item.tags));
				obj.addProperty("saved_using", SAVED_USING_MAMMUT);
				yield new HttpSpec("POST", READWISE_API_ORIGIN+"/api/v3/save/", "Token "+cfg.apiToken, GSON.toJson(obj));
			}
			case WEBHOOK -> {
				String url=normalizeWebhookUrl(cfg.serverUrl);
				if(url==null)
					throw new IllegalArgumentException("Invalid webhook URL");
				JsonObject obj=new JsonObject();
				obj.addProperty("url", item.url);
				obj.addProperty("title", item.title);
				obj.addProperty("note", note);
				obj.addProperty("commentary", item.commentary);
				obj.addProperty("author_name", item.authorName);
				obj.addProperty("author_handle", item.authorHandle);
				obj.addProperty("source_post_url", item.sourcePostUrl);
				obj.add("tags", toStringArray(item.tags));
				obj.addProperty("saved_using", SAVED_USING_MAMMUT);
				obj.addProperty("saved_at", now.toString());
				String auth=cfg.apiToken.isEmpty() ? null : "Bearer "+cfg.apiToken;
				yield new HttpSpec("POST", url, auth, GSON.toJson(obj));
			}
			default -> throw new IllegalStateException("Read-later service is disabled");
		};
	}

	/** Build the HTTP request spec for testing credentials/connectivity. */
	public static HttpSpec buildTestRequestSpec(Config cfg, @Nullable String wallabagAccessToken){
		return buildTestRequestSpec(cfg, wallabagAccessToken, Instant.now());
	}

	static HttpSpec buildTestRequestSpec(Config cfg, @Nullable String wallabagAccessToken, Instant now){
		return switch(cfg.service){
			case LINKDING -> new HttpSpec("GET", requireServerBase(cfg.serverUrl)+"/api/bookmarks/?limit=1", "Token "+cfg.apiToken, null);
			case KARAKEEP -> new HttpSpec("GET", requireServerBase(cfg.serverUrl)+"/api/v1/users/me", "Bearer "+cfg.apiToken, null);
			case LINKWARDEN -> new HttpSpec("GET", requireServerBase(cfg.serverUrl)+"/api/v1/collections", "Bearer "+cfg.apiToken, null);
			case WALLABAG -> new HttpSpec("GET", requireServerBase(cfg.serverUrl)+"/api/entries.json?perPage=1", "Bearer "+(wallabagAccessToken==null ? "" : wallabagAccessToken), null);
			case RAINDROP -> new HttpSpec("GET", RAINDROP_API_ORIGIN+"/rest/v1/user", "Bearer "+cfg.apiToken, null);
			case READWISE -> new HttpSpec("GET", READWISE_API_ORIGIN+"/api/v2/auth/", "Token "+cfg.apiToken, null);
			case WEBHOOK -> {
				String url=normalizeWebhookUrl(cfg.serverUrl);
				if(url==null)
					throw new IllegalArgumentException("Invalid webhook URL");
				JsonObject obj=new JsonObject();
				obj.addProperty("test", true);
				obj.addProperty("url", "https://example.com");
				obj.addProperty("title", "Mammut read-later connection test");
				obj.addProperty("note", "Test payload sent from Mammut.");
				obj.addProperty("saved_using", SAVED_USING_MAMMUT);
				obj.addProperty("saved_at", now.toString());
				String auth=cfg.apiToken.isEmpty() ? null : "Bearer "+cfg.apiToken;
				yield new HttpSpec("POST", url, auth, GSON.toJson(obj));
			}
			default -> throw new IllegalStateException("Read-later service is disabled");
		};
	}

	public static String buildKarakeepTagsPayload(List<String> tags){
		JsonObject root=new JsonObject();
		JsonArray arr=new JsonArray();
		for(String t:tags){
			JsonObject tagObj=new JsonObject();
			tagObj.addProperty("tagName", t);
			arr.add(tagObj);
		}
		root.add("tags", arr);
		return GSON.toJson(root);
	}

	public static String buildWallabagAnnotationPayload(String noteText){
		JsonObject obj=new JsonObject();
		obj.addProperty("text", noteText);
		obj.addProperty("quote", "");
		obj.add("ranges", new JsonArray());
		return GSON.toJson(obj);
	}

	@Nullable
	static String extractIdFromJson(@Nullable String json){
		if(json==null || json.trim().isEmpty())
			return null;
		try{
			JsonElement root=JsonParser.parseString(json);
			if(!root.isJsonObject())
				return null;
			JsonObject obj=root.getAsJsonObject();
			if(obj.has("id") && obj.get("id").isJsonPrimitive()){
				String id=obj.get("id").getAsString().trim();
				return id.isEmpty() ? null : id;
			}
		}catch(Exception ignored){
		}
		return null;
	}

	/** Extract a concise, user-facing error message from an HTTP response. */
	public static String extractErrorMessage(int httpCode, @Nullable String responseBody){
		String detail=parseErrorDetail(responseBody);
		if(detail!=null && !detail.isEmpty()){
			if(detail.length()>MAX_ERROR_MESSAGE_LENGTH)
				detail=detail.substring(0, MAX_ERROR_MESSAGE_LENGTH-1)+"…";
			return detail+" (HTTP "+httpCode+")";
		}
		if(httpCode==401 || httpCode==403)
			return "Authentication failed (HTTP "+httpCode+"). Check your credentials.";
		if(httpCode==404)
			return "Endpoint not found (HTTP 404). Check your server URL.";
		if(httpCode==429)
			return "Rate limit exceeded (HTTP 429). Please try again shortly.";
		if(httpCode>=500)
			return "Server error (HTTP "+httpCode+"). Please try again later.";
		return "Request failed (HTTP "+httpCode+").";
	}

	@Nullable
	private static String parseErrorDetail(@Nullable String body){
		if(body==null || body.trim().isEmpty())
			return null;
		try{
			JsonElement root=JsonParser.parseString(body);
			if(!root.isJsonObject())
				return null;
			JsonObject obj=root.getAsJsonObject();
			if(obj.has("error_description") && obj.get("error_description").isJsonPrimitive())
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

	public static boolean isSavedInSession(@Nullable String canonicalKey){
		if(canonicalKey==null || canonicalKey.isEmpty())
			return false;
		synchronized(STATE_LOCK){
			return SAVED_KEYS.containsKey(canonicalKey);
		}
	}

	public static boolean isInFlight(@Nullable String canonicalKey){
		if(canonicalKey==null || canonicalKey.isEmpty())
			return false;
		synchronized(STATE_LOCK){
			return IN_FLIGHT_KEYS.contains(canonicalKey);
		}
	}

	public static void clearSessionState(){
		synchronized(STATE_LOCK){
			SAVED_KEYS.clear();
			IN_FLIGHT_KEYS.clear();
		}
	}

	public static boolean isSelfHostedService(@Nullable ReadLaterService service){
		return service==ReadLaterService.LINKDING
				|| service==ReadLaterService.KARAKEEP
				|| service==ReadLaterService.LINKWARDEN
				|| service==ReadLaterService.WALLABAG
				|| service==ReadLaterService.WEBHOOK;
	}

	public static boolean isCertificateError(@Nullable ErrorResponse error){
		return error instanceof MastodonErrorResponse mer
				&& ReadLaterTlsHelper.isCertificateException(mer.underlyingException);
	}

	public static void clearTokenCache(){
		synchronized(STATE_LOCK){
			WALLABAG_TOKENS.clear();
		}
		clearClientCache();
	}

	public static void clearClientCache(){
		synchronized(ReadLaterClient.class){
			cachedScopedClientKey=null;
			cachedScopedClient=null;
		}
	}

	/** Inspect a self-hosted server's presented leaf TLS certificate on a background thread. */
	public static void inspectCertificate(
			String serverUrl,
			boolean trustUserCerts,
			Callback<ReadLaterTlsHelper.ServerCertInfo> callback){
		MastodonAPIController.runInBackground(()->{
			try{
				ReadLaterTlsHelper.ServerCertInfo info=ReadLaterTlsHelper.inspectServerCertificate(serverUrl, trustUserCerts);
				UiUtils.runOnUiThread(()->callback.onSuccess(info));
			}catch(Exception e){
				String msg=(e.getMessage()!=null && !e.getMessage().trim().isEmpty())
						? e.getMessage().trim()
						: e.getClass().getSimpleName();
				UiUtils.runOnUiThread(()->callback.onError(new MastodonErrorResponse(msg, 0, e)));
			}
		});
	}

	/** Test connection/credentials for the provided read-later {@link Config}. */
	public static Handle testConnection(Config cfg, Callback<Void> callback){
		Handle handle=new Handle();
		if(!isConfigured(cfg)){
			deliverError(handle, callback, new MastodonErrorResponse("Read-later settings are incomplete.", 0, null));
			return handle;
		}
		if(cfg.service==ReadLaterService.WALLABAG){
			clearCachedWallabagToken(cfg);
			MastodonAPIController.runInBackground(()->{
				if(handle.isCanceled())
					return;
				String token;
				try{
					token=fetchAndCacheWallabagToken(cfg, handle);
				}catch(Exception e){
					handleFailureException(handle, callback, e, "Authentication failed.");
					return;
				}
				if(handle.isCanceled())
					return;
				try{
					executeSpecSync(cfg, buildTestRequestSpec(cfg, token), handle);
					deliverSuccess(handle, callback, null);
				}catch(Exception e){
					handleFailureException(handle, callback, e, "Connection test failed.");
				}
			});
			return handle;
		}

		MastodonAPIController.runInBackground(()->{
			if(handle.isCanceled())
				return;
			try{
				executeSpecSync(cfg, buildTestRequestSpec(cfg, null), handle);
				deliverSuccess(handle, callback, null);
			}catch(Exception e){
				handleFailureException(handle, callback, e, "Connection test failed.");
			}
		});
		return handle;
	}

	/** Send {@code item} (URL + optional commentary/attribution/tags) to the configured service. */
	public static Handle save(Config cfg, ReadLaterItem item, Callback<Void> callback){
		Handle handle=new Handle();
		if(!isConfigured(cfg)){
			deliverError(handle, callback, new MastodonErrorResponse("Read-later is not configured.", 0, null));
			return handle;
		}
		if(item==null || item.url.isEmpty()){
			deliverError(handle, callback, new MastodonErrorResponse("No valid URL found to save.", 0, null));
			return handle;
		}

		final String trackingKey=item.canonicalKey.isEmpty() ? item.url : item.canonicalKey;
		markInFlight(trackingKey, true);

		MastodonAPIController.runInBackground(()->{
			try{
				if(handle.isCanceled())
					return;
				if(cfg.service==ReadLaterService.WALLABAG){
					saveWallabagFlow(cfg, item, handle);
				}else{
					HttpSpec spec=buildSaveRequestSpec(cfg, item, null);
					String responseBody=executeSpecSync(cfg, spec, handle);
					if(cfg.service==ReadLaterService.KARAKEEP && !item.tags.isEmpty() && !handle.isCanceled()){
						attachKarakeepTagsBestEffort(cfg, responseBody, item.tags, handle);
					}
				}
				markSaved(trackingKey);
				deliverSuccess(handle, callback, null);
			}catch(Exception e){
				handleFailureException(handle, callback, e, "Failed to save link.");
			}finally{
				markInFlight(trackingKey, false);
			}
		});
		return handle;
	}

	private static void saveWallabagFlow(Config cfg, ReadLaterItem item, Handle handle) throws IOException{
		String token=getOrFetchWallabagToken(cfg, handle);
		String responseBody;
		try{
			responseBody=executeSpecSync(cfg, buildSaveRequestSpec(cfg, item, token), handle);
		}catch(HttpFailureException httpEx){
			if(httpEx.httpCode==401 && !handle.isCanceled()){
				clearCachedWallabagToken(cfg);
				token=fetchAndCacheWallabagToken(cfg, handle);
				responseBody=executeSpecSync(cfg, buildSaveRequestSpec(cfg, item, token), handle);
			}else{
				throw httpEx;
			}
		}
		String note=buildFormattedNote(item);
		if(!note.isEmpty() && !handle.isCanceled()){
			attachWallabagAnnotationBestEffort(cfg, token, responseBody, note, handle);
		}
	}

	private static void attachKarakeepTagsBestEffort(Config cfg, String createResponseBody, List<String> tags, Handle handle){
		String id=extractIdFromJson(createResponseBody);
		if(id==null)
			return;
		try{
			String base=requireServerBase(cfg.serverUrl);
			HttpUrl tagUrl=HttpUrl.parse(base).newBuilder()
					.addPathSegment("api")
					.addPathSegment("v1")
					.addPathSegment("bookmarks")
					.addPathSegment(id)
					.addPathSegment("tags")
					.build();
			HttpSpec tagSpec=new HttpSpec(
					"POST",
					tagUrl.toString(),
					"Bearer "+cfg.apiToken,
					buildKarakeepTagsPayload(tags));
			executeSpecSync(cfg, tagSpec, handle);
		}catch(Exception ignored){
			// Bookmark was already created; don't fail the save if optional tag attachment rejects.
		}
	}

	private static void attachWallabagAnnotationBestEffort(Config cfg, String token, String createResponseBody, String note, Handle handle){
		String entryId=extractIdFromJson(createResponseBody);
		if(entryId==null)
			return;
		try{
			long numericId=Long.parseLong(entryId);
			String base=requireServerBase(cfg.serverUrl);
			HttpSpec annotationSpec=new HttpSpec(
					"POST",
					base+"/api/annotations/"+numericId+".json",
					"Bearer "+token,
					buildWallabagAnnotationPayload(note));
			executeSpecSync(cfg, annotationSpec, handle);
		}catch(Exception ignored){
			// Entry was already created; ignore best-effort annotation error.
		}
	}

	private static String getOrFetchWallabagToken(Config cfg, Handle handle) throws IOException{
		String cacheKey=wallabagCacheKey(cfg);
		long now=System.currentTimeMillis();
		synchronized(STATE_LOCK){
			TokenCacheEntry cached=WALLABAG_TOKENS.get(cacheKey);
			if(cached!=null && cached.expiresAtMillis>now)
				return cached.accessToken;
		}
		return fetchAndCacheWallabagToken(cfg, handle);
	}

	private static String fetchAndCacheWallabagToken(Config cfg, Handle handle) throws IOException{
		String base=requireServerBase(cfg.serverUrl);
		RequestBody form=new FormBody.Builder()
				.add("grant_type", "password")
				.add("client_id", cfg.wallabagClientId)
				.add("client_secret", cfg.wallabagClientSecret)
				.add("username", cfg.wallabagUsername)
				.add("password", cfg.wallabagPassword)
				.build();
		Request req=new Request.Builder()
				.url(base+"/oauth/v2/token")
				.post(form)
				.header("Accept", "application/json")
				.build();
		String body=executeRawSync(cfg, req, handle);
		JsonObject obj;
		try{
			obj=JsonParser.parseString(body).getAsJsonObject();
		}catch(Exception e){
			throw new IOException("Invalid token response from Wallabag.", e);
		}
		if(!obj.has("access_token") || !obj.get("access_token").isJsonPrimitive())
			throw new IOException("Wallabag response did not include access_token.");
		String accessToken=obj.get("access_token").getAsString().trim();
		if(accessToken.isEmpty())
			throw new IOException("Wallabag returned an empty access_token.");
		long expiresInSec=3600L;
		if(obj.has("expires_in") && obj.get("expires_in").isJsonPrimitive()){
			try{
				expiresInSec=Math.max(120L, obj.get("expires_in").getAsLong());
			}catch(Exception ignored){
			}
		}
		long expiresAt=System.currentTimeMillis()+Math.max(30_000L, (expiresInSec*1000L)-WALLABAG_EXPIRY_MARGIN_MS);
		synchronized(STATE_LOCK){
			WALLABAG_TOKENS.put(wallabagCacheKey(cfg), new TokenCacheEntry(accessToken, expiresAt));
		}
		return accessToken;
	}

	private static void clearCachedWallabagToken(Config cfg){
		String cacheKey=wallabagCacheKey(cfg);
		synchronized(STATE_LOCK){
			WALLABAG_TOKENS.remove(cacheKey);
		}
	}

	private static String wallabagCacheKey(Config cfg){
		String base=normalizeServerBaseUrl(cfg.serverUrl);
		return (base==null ? cfg.serverUrl : base)+"\n"+cfg.wallabagClientId+"\n"+cfg.wallabagUsername;
	}

	private static String executeSpecSync(Config cfg, HttpSpec spec, Handle handle) throws IOException{
		Request.Builder rb=new Request.Builder()
				.url(spec.url)
				.header("Accept", "application/json");
		if(spec.authorizationHeader!=null && !spec.authorizationHeader.isEmpty())
			rb.header("Authorization", spec.authorizationHeader);
		if("GET".equals(spec.method)){
			rb.get();
		}else{
			rb.method(spec.method, RequestBody.create(spec.jsonBody==null ? "{}" : spec.jsonBody, JSON));
		}
		return executeRawSync(cfg, rb.build(), handle);
	}

	private static String executeRawSync(Config cfg, Request req, Handle handle) throws IOException{
		Call call=getClient(cfg, req.url().toString()).newCall(req);
		if(!handle.attach(call))
			throw new IOException("Canceled");
		try(Response response=call.execute()){
			String body=response.body()!=null
					? readCapped(response.body().byteStream(), MAX_RESPONSE_BYTES)
					: "";
			if(!response.isSuccessful()){
				throw new HttpFailureException(response.code(), extractErrorMessage(response.code(), body));
			}
			return body;
		}
	}

	private static OkHttpClient getClient(){
		OkHttpClient c=httpClient;
		if(c==null){
			synchronized(ReadLaterClient.class){
				c=httpClient;
				if(c==null){
					c=MastodonAPIController.getHttpClient().newBuilder()
							.connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
							.readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
							.writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
							.build();
					httpClient=c;
				}
			}
		}
		return c;
	}

	private static OkHttpClient getClient(@Nullable Config cfg, @Nullable String targetUrl){
		OkHttpClient base=getClient();
		if(cfg==null || !isSelfHostedService(cfg.service))
			return base;
		String targetHostPort=ReadLaterTlsHelper.hostPortKey(targetUrl);
		String key=cfg.trustUserCerts+"|"+targetHostPort+"|"
				+cfg.trustedCertHost.toLowerCase(Locale.ROOT)+"|"+cfg.trustedCertSha256;
		synchronized(ReadLaterClient.class){
			if(key.equals(cachedScopedClientKey) && cachedScopedClient!=null)
				return cachedScopedClient;
			OkHttpClient built=ReadLaterTlsHelper.buildClient(
					base,
					cfg.trustUserCerts,
					targetUrl,
					cfg.trustedCertHost,
					cfg.trustedCertSha256);
			cachedScopedClientKey=key;
			cachedScopedClient=built;
			return built;
		}
	}

	private static void markInFlight(String key, boolean inFlight){
		synchronized(STATE_LOCK){
			if(inFlight)
				IN_FLIGHT_KEYS.add(key);
			else
				IN_FLIGHT_KEYS.remove(key);
		}
	}

	private static void markSaved(String key){
		synchronized(STATE_LOCK){
			SAVED_KEYS.put(key, Boolean.TRUE);
		}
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

	private static void handleFailureException(Handle handle, Callback<?> callback, Exception e, String fallbackMsg){
		if(handle.isCanceled())
			return;
		if(e instanceof HttpFailureException hfe){
			deliverError(handle, callback, new MastodonErrorResponse(hfe.getMessage(), hfe.httpCode, null));
			return;
		}
		if(ReadLaterTlsHelper.isCertificateException(e)){
			deliverError(handle, callback, new MastodonErrorResponse(getUntrustedCertMessage(), 0, e));
			return;
		}
		String msg=(e instanceof IOException ioe && ioe.getMessage()!=null && !ioe.getMessage().trim().isEmpty())
				? ioe.getMessage().trim()
				: fallbackMsg;
		deliverError(handle, callback, new MastodonErrorResponse(msg, 0, e));
	}

	private static String getUntrustedCertMessage(){
		Context ctx=MastodonApp.context;
		if(ctx!=null){
			try{
				return ctx.getString(R.string.read_later_error_untrusted_cert);
			}catch(Exception ignored){
			}
		}
		return "Untrusted server certificate. Open Read-later settings and test the connection to inspect or trust a self-signed certificate.";
	}

	private static <T> void deliverSuccess(Handle handle, Callback<T> callback, T result){
		UiUtils.runOnUiThread(()->{
			if(!handle.isCanceled())
				callback.onSuccess(result);
		});
	}

	private static <T> void deliverError(Handle handle, Callback<T> callback, MastodonErrorResponse err){
		UiUtils.runOnUiThread(()->{
			if(!handle.isCanceled())
				callback.onError(err);
		});
	}

	private static String requireServerBase(@Nullable String serverUrl){
		String normalized=normalizeServerBaseUrl(serverUrl);
		if(normalized==null)
			throw new IllegalArgumentException("Invalid server URL");
		return normalized;
	}

	private static JsonArray toStringArray(List<String> values){
		JsonArray arr=new JsonArray();
		for(String v:values){
			arr.add(v);
		}
		return arr;
	}

	private static String nonNullTrimmed(@Nullable String s){
		return s==null ? "" : s.trim();
	}

	private static String firstNonEmpty(@Nullable String first, @Nullable String second){
		if(first!=null && !first.trim().isEmpty())
			return first.trim();
		return second==null ? "" : second.trim();
	}

	private static final class HttpFailureException extends IOException{
		final int httpCode;

		HttpFailureException(int httpCode, String message){
			super(message);
			this.httpCode=httpCode;
		}
	}
}
