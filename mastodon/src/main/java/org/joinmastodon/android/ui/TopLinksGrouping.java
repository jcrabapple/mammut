package org.joinmastodon.android.ui;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Mention;
import org.joinmastodon.android.model.Status;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import androidx.annotation.Nullable;
import okhttp3.HttpUrl;

/**
 * Pure JVM link extraction, URL canonicalization, and Nuzzel-style grouping for
 * {@link org.joinmastodon.android.fragments.TopLinksFragment}. Zero Android dependencies
 * so every rule can be pinned by JVM unit tests.
 */
public final class TopLinksGrouping{
	private static final Set<String> TRACKING_PREFIXES=Set.of(
			"utm_", "oly_", "vero_", "ml_subscriber", "oft_", "guce_", "bento_", "ns_"
	);

	private static final Set<String> TRACKING_PARAMS=Set.of(
			"fbclid", "gclid", "msclkid", "mc_eid", "mc_cid", "mibexid", "dclid", "_openstat",
			"wickedid", "yclid", "__s", "rb_clickid", "s_cid", "twclid", "gbraid", "wbraid",
			"_hsenc", "__hssc", "__hstc", "__hsfp", "hsctatracking", "igshid",
			"ad_id", "adset_id", "campaign_id", "ad_name", "adset_name", "campaign_name",
			"placement", "share_id", "ref", "ref_src", "ref_url", "ref_share",
			"si", "smid", "s", "feature", "guccounter", "ocid", "taid", "nlid",
			"curator", "src", "source", "campaign", "medium"
	);

	private static final Set<String> YOUTUBE_NOISE_PARAMS=Set.of(
			"t", "time_continue", "list", "index", "pp", "ab_channel"
	);

	private static final List<String> MEDIA_EXTENSIONS=List.of(
			".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg",
			".mp4", ".mov", ".webm", ".mp3", ".ogg", ".wav"
	);

	private TopLinksGrouping(){}

	public static final class CanonicalUrl{
		public final String canonicalKey;
		public final String cleanUrl;
		public final String displayHost;

		public CanonicalUrl(String canonicalKey, String cleanUrl, String displayHost){
			this.canonicalKey=canonicalKey;
			this.cleanUrl=cleanUrl;
			this.displayHost=displayHost;
		}
	}

	public static final class ExtractedLink{
		public final CanonicalUrl url;
		@Nullable
		public final Card card;

		public ExtractedLink(CanonicalUrl url, @Nullable Card card){
			this.url=url;
			this.card=card;
		}
	}

	public static final class LinkGroup{
		public final String canonicalKey;
		public final String cleanUrl;
		public final String displayHost;
		public final Card card;
		public final List<Account> sharers;
		public final List<Status> posts;
		public final long latestActivityMillis;

		private LinkGroup(
				String canonicalKey,
				String cleanUrl,
				String displayHost,
				Card card,
				List<Account> sharers,
				List<Status> posts,
				long latestActivityMillis){
			this.canonicalKey=canonicalKey;
			this.cleanUrl=cleanUrl;
			this.displayHost=displayHost;
			this.card=card;
			this.sharers=sharers;
			this.posts=posts;
			this.latestActivityMillis=latestActivityMillis;
		}

		public int getUniqueSharerCount(){
			return sharers.size();
		}
	}

	public static final class Result{
		public final List<LinkGroup> multiShared;
		public final List<LinkGroup> singleShared;
		public final List<LinkGroup> all;
		public final int totalLinkCount;
		public final int multiSharedCount;

		private Result(List<LinkGroup> multiShared, List<LinkGroup> singleShared){
			this.multiShared=Collections.unmodifiableList(multiShared);
			this.singleShared=Collections.unmodifiableList(singleShared);
			ArrayList<LinkGroup> combined=new ArrayList<>(multiShared.size()+singleShared.size());
			combined.addAll(multiShared);
			combined.addAll(singleShared);
			this.all=Collections.unmodifiableList(combined);
			this.totalLinkCount=combined.size();
			this.multiSharedCount=multiShared.size();
		}
	}

	@Nullable
	public static CanonicalUrl canonicalizeUrl(@Nullable String rawUrl){
		if(rawUrl==null)
			return null;
		String trimmed=rawUrl.trim();
		if(trimmed.isEmpty())
			return null;
		HttpUrl parsed=HttpUrl.parse(trimmed);
		if(parsed==null)
			return null;
		String scheme=parsed.scheme();
		if(!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
			return null;
		String rawHost=parsed.host().toLowerCase(Locale.US);
		if(rawHost.isEmpty())
			return null;

		String displayHost=rawHost.startsWith("www.") && rawHost.indexOf('.', 4)>=0
				? rawHost.substring(4)
				: rawHost;
		String normalizedHost=stripMobileSubdomainPrefixes(rawHost);

		// Clean URL keeps original scheme/host/path (with tracking params and fragment stripped)
		HttpUrl.Builder cleanBuilder=parsed.newBuilder().fragment(null).query(null);
		List<QueryParam> keptParams=new ArrayList<>();
		for(int i=0;i<parsed.querySize();i++){
			String name=parsed.queryParameterName(i);
			String value=parsed.queryParameterValue(i);
			if(isTrackingParameter(name))
				continue;
			cleanBuilder.addQueryParameter(name, value);
			keptParams.add(new QueryParam(name, value));
		}
		String cleanUrl=cleanBuilder.build().toString();

		String normalizedPath=normalizePath(parsed.encodedPath());

		// Canonicalize YouTube short links and watch URLs onto youtube.com/watch?v=<id>
		if("youtu.be".equals(normalizedHost)){
			List<String> segments=parsed.pathSegments();
			if(!segments.isEmpty() && !segments.get(0).isEmpty()){
				String videoId=segments.get(0);
				String canonicalKey="youtube.com/watch?"+HttpUrl.parse("https://youtube.com/watch")
						.newBuilder().addQueryParameter("v", videoId).build().encodedQuery();
				return new CanonicalUrl(canonicalKey, cleanUrl, displayHost);
			}
		}

		boolean isYoutubeWatch="youtube.com".equals(normalizedHost) && "/watch".equals(normalizedPath);
		StringBuilder canonicalQuery=new StringBuilder();
		List<QueryParam> canonicalParams=new ArrayList<>(keptParams.size());
		for(QueryParam param:keptParams){
			if(isYoutubeWatch && YOUTUBE_NOISE_PARAMS.contains(param.name.toLowerCase(Locale.US)))
				continue;
			canonicalParams.add(param);
		}
		canonicalParams.sort((a, b)->{
			int c=a.name.compareTo(b.name);
			if(c!=0)
				return c;
			if(a.value==null && b.value==null)
				return 0;
			if(a.value==null)
				return -1;
			if(b.value==null)
				return 1;
			return a.value.compareTo(b.value);
		});
		if(!canonicalParams.isEmpty()){
			HttpUrl.Builder queryBuilder=new HttpUrl.Builder().scheme("https").host("example.com");
			for(QueryParam p:canonicalParams){
				queryBuilder.addQueryParameter(p.name, p.value);
			}
			String encodedQuery=queryBuilder.build().encodedQuery();
			if(encodedQuery!=null && !encodedQuery.isEmpty())
				canonicalQuery.append('?').append(encodedQuery);
		}

		String canonicalKey=normalizedHost+normalizedPath+canonicalQuery;
		return new CanonicalUrl(canonicalKey, cleanUrl, displayHost);
	}

	public static final class LinkExtractionCache{
		private final Map<String, CacheEntry> entries=new LinkedHashMap<>();
		private int extractionCount;
		private int hitCount;

		public void clear(){
			entries.clear();
		}

		public void evict(@Nullable String statusId){
			if(statusId==null)
				return;
			entries.remove(statusId);
			entries.values().removeIf(e->statusId.equals(e.contentId));
		}

		public void evict(@Nullable Status status){
			if(status==null)
				return;
			if(status.id!=null)
				entries.remove(status.id);
			Status content=status.getContentStatus();
			if(content!=null && content.id!=null)
				evict(content.id);
		}

		public int size(){
			return entries.size();
		}

		public int getExtractionCount(){
			return extractionCount;
		}

		public int getHitCount(){
			return hitCount;
		}

		List<ExtractedLink> getOrExtract(Status wrapper, Status content){
			String cacheKey=wrapper.id!=null ? wrapper.id : content.id;
			if(cacheKey==null){
				extractionCount++;
				return extractLinksUncached(wrapper, content);
			}
			CacheEntry existing=entries.get(cacheKey);
			if(existing!=null && existing.matches(wrapper, content)){
				hitCount++;
				return existing.links;
			}
			extractionCount++;
			List<ExtractedLink> extracted=Collections.unmodifiableList(extractLinksUncached(wrapper, content));
			entries.put(cacheKey, CacheEntry.of(wrapper, content, extracted));
			return extracted;
		}
	}

	private static final class CacheEntry{
		@Nullable
		final String contentId;
		@Nullable
		final Object editedAt;
		@Nullable
		final String contentHtml;
		final boolean hasCard;
		@Nullable
		final String cardUrl;
		@Nullable
		final String cardTitle;
		@Nullable
		final String cardImage;
		@Nullable
		final String cardDescription;
		@Nullable
		final String cardProviderName;
		@Nullable
		final String wrapperUrl;
		@Nullable
		final String wrapperUri;
		@Nullable
		final String contentUrl;
		@Nullable
		final String contentUri;
		@Nullable
		final String quotedUrl;
		@Nullable
		final String quotedUri;
		final List<String> mentionUrls;
		final List<String> tagUrls;
		final List<ExtractedLink> links;

		private CacheEntry(
				@Nullable String contentId,
				@Nullable Object editedAt,
				@Nullable String contentHtml,
				boolean hasCard,
				@Nullable String cardUrl,
				@Nullable String cardTitle,
				@Nullable String cardImage,
				@Nullable String cardDescription,
				@Nullable String cardProviderName,
				@Nullable String wrapperUrl,
				@Nullable String wrapperUri,
				@Nullable String contentUrl,
				@Nullable String contentUri,
				@Nullable String quotedUrl,
				@Nullable String quotedUri,
				List<String> mentionUrls,
				List<String> tagUrls,
				List<ExtractedLink> links){
			this.contentId=contentId;
			this.editedAt=editedAt;
			this.contentHtml=contentHtml;
			this.hasCard=hasCard;
			this.cardUrl=cardUrl;
			this.cardTitle=cardTitle;
			this.cardImage=cardImage;
			this.cardDescription=cardDescription;
			this.cardProviderName=cardProviderName;
			this.wrapperUrl=wrapperUrl;
			this.wrapperUri=wrapperUri;
			this.contentUrl=contentUrl;
			this.contentUri=contentUri;
			this.quotedUrl=quotedUrl;
			this.quotedUri=quotedUri;
			this.mentionUrls=mentionUrls;
			this.tagUrls=tagUrls;
			this.links=links;
		}

		static CacheEntry of(Status wrapper, Status content, List<ExtractedLink> links){
			Card card=content.card;
			Status quoted=content.quote!=null ? content.quote.quotedStatus : null;
			List<String> mentionUrls;
			if(content.mentions==null || content.mentions.isEmpty()){
				mentionUrls=Collections.emptyList();
			}else{
				mentionUrls=new ArrayList<>(content.mentions.size());
				for(Mention m:content.mentions){
					mentionUrls.add(m!=null ? m.url : null);
				}
			}
			List<String> tagUrls;
			if(content.tags==null || content.tags.isEmpty()){
				tagUrls=Collections.emptyList();
			}else{
				tagUrls=new ArrayList<>(content.tags.size());
				for(Hashtag t:content.tags){
					tagUrls.add(t!=null ? t.url : null);
				}
			}
			return new CacheEntry(
					content.id,
					content.editedAt,
					content.content,
					card!=null,
					card!=null ? card.url : null,
					card!=null ? card.title : null,
					card!=null ? card.image : null,
					card!=null ? card.description : null,
					card!=null ? card.providerName : null,
					wrapper.url,
					wrapper.uri,
					content.url,
					content.uri,
					quoted!=null ? quoted.url : null,
					quoted!=null ? quoted.uri : null,
					mentionUrls,
					tagUrls,
					links);
		}

		boolean matches(Status wrapper, Status content){
			if(!Objects.equals(contentId, content.id)
					|| !Objects.equals(editedAt, content.editedAt)
					|| !Objects.equals(contentHtml, content.content)
					|| !Objects.equals(wrapperUrl, wrapper.url)
					|| !Objects.equals(wrapperUri, wrapper.uri)
					|| !Objects.equals(contentUrl, content.url)
					|| !Objects.equals(contentUri, content.uri)){
				return false;
			}
			Card card=content.card;
			if(hasCard!=(card!=null))
				return false;
			if(card!=null){
				if(!Objects.equals(cardUrl, card.url)
						|| !Objects.equals(cardTitle, card.title)
						|| !Objects.equals(cardImage, card.image)
						|| !Objects.equals(cardDescription, card.description)
						|| !Objects.equals(cardProviderName, card.providerName)){
					return false;
				}
			}
			Status quoted=content.quote!=null ? content.quote.quotedStatus : null;
			if(!Objects.equals(quotedUrl, quoted!=null ? quoted.url : null)
					|| !Objects.equals(quotedUri, quoted!=null ? quoted.uri : null)){
				return false;
			}
			int mSize=content.mentions!=null ? content.mentions.size() : 0;
			if(mentionUrls.size()!=mSize)
				return false;
			for(int i=0;i<mSize;i++){
				Mention m=content.mentions.get(i);
				if(!Objects.equals(mentionUrls.get(i), m!=null ? m.url : null))
					return false;
			}
			int tSize=content.tags!=null ? content.tags.size() : 0;
			if(tagUrls.size()!=tSize)
				return false;
			for(int i=0;i<tSize;i++){
				Hashtag t=content.tags.get(i);
				if(!Objects.equals(tagUrls.get(i), t!=null ? t.url : null))
					return false;
			}
			return true;
		}
	}

	public static boolean areExtractedLinksEquivalent(@Nullable List<ExtractedLink> a, @Nullable List<ExtractedLink> b){
		if(a==b)
			return true;
		if(a==null || b==null || a.size()!=b.size())
			return false;
		for(int i=0;i<a.size();i++){
			ExtractedLink la=a.get(i);
			ExtractedLink lb=b.get(i);
			if(!Objects.equals(la.url.canonicalKey, lb.url.canonicalKey)
					|| !Objects.equals(la.url.cleanUrl, lb.url.cleanUrl)){
				return false;
			}
			Card ca=la.card;
			Card cb=lb.card;
			if((ca==null)!=(cb==null))
				return false;
			if(ca!=null){
				if(!Objects.equals(ca.url, cb.url)
						|| !Objects.equals(ca.title, cb.title)
						|| !Objects.equals(ca.image, cb.image)
						|| !Objects.equals(ca.description, cb.description)
						|| !Objects.equals(ca.providerName, cb.providerName)){
					return false;
				}
			}
		}
		return true;
	}

	public static List<ExtractedLink> extractLinks(@Nullable Status status){
		return extractLinks(status, null);
	}

	public static List<ExtractedLink> extractLinks(@Nullable Status status, @Nullable LinkExtractionCache cache){
		if(status==null)
			return Collections.emptyList();
		Status content=status.getContentStatus();
		if(content==null)
			return Collections.emptyList();
		if(cache!=null)
			return cache.getOrExtract(status, content);
		return extractLinksUncached(status, content);
	}

	private static List<ExtractedLink> extractLinksUncached(Status status, Status content){
		Set<String> excludedKeys=buildExcludedKeys(status, content);
		List<ExtractedLink> extracted=new ArrayList<>();
		Set<String> seenKeys=new HashSet<>();

		// Primary source: server-resolved link preview Card
		if(content.card!=null && content.card.url!=null){
			CanonicalUrl canonical=canonicalizeUrl(content.card.url);
			if(canonical!=null
					&& !excludedKeys.contains(canonical.canonicalKey)
					&& !isFediverseProfileOrStatusUrl(canonical.cleanUrl)
					&& !isDirectMediaUrl(canonical.cleanUrl)){
				seenKeys.add(canonical.canonicalKey);
				extracted.add(new ExtractedLink(canonical, content.card));
			}
		}

		// Secondary source: HTML anchors (handles media+link or multi-link posts where Card is absent)
		if(content.content!=null && !content.content.isEmpty()){
			Document doc=Jsoup.parseBodyFragment(content.content);
			for(Element a:doc.select("a[href]")){
				if(a.hasClass("mention") || a.hasClass("hashtag") || "tag".equalsIgnoreCase(a.attr("rel")))
					continue;
				String linkText=a.text().trim();
				if(linkText.startsWith("#") || linkText.startsWith("@"))
					continue;
				String href=a.attr("href");
				CanonicalUrl canonical=canonicalizeUrl(href);
				if(canonical==null)
					continue;
				if(seenKeys.contains(canonical.canonicalKey) || excludedKeys.contains(canonical.canonicalKey))
					continue;
				if(isFediverseProfileOrStatusUrl(canonical.cleanUrl) || isDirectMediaUrl(canonical.cleanUrl))
					continue;
				seenKeys.add(canonical.canonicalKey);
				extracted.add(new ExtractedLink(canonical, null));
			}
		}

		return extracted;
	}

	public static Result group(@Nullable List<Status> statuses){
		return group(statuses, true, null);
	}

	public static Result group(@Nullable List<Status> statuses, boolean includeBoosts){
		return group(statuses, includeBoosts, null);
	}

	public static Result group(@Nullable List<Status> statuses, boolean includeBoosts, @Nullable LinkExtractionCache cache){
		if(statuses==null || statuses.isEmpty())
			return new Result(Collections.emptyList(), Collections.emptyList());

		Map<String, MutableLinkGroup> groupsByKey=new LinkedHashMap<>();
		for(Status wrapper:statuses){
			if(wrapper==null || wrapper.account==null || wrapper.account.id==null)
				continue;
			if(!includeBoosts && wrapper.reblog!=null)
				continue;
			List<ExtractedLink> links=extractLinks(wrapper, cache);
			if(links.isEmpty())
				continue;
			long wrapperTimeMillis=wrapper.createdAt!=null ? wrapper.createdAt.toEpochMilli() : 0L;
			Status contentStatus=wrapper.getContentStatus();
			String contentId=contentStatus!=null && contentStatus.id!=null ? contentStatus.id : wrapper.id;

			for(ExtractedLink link:links){
				MutableLinkGroup group=groupsByKey.computeIfAbsent(
						link.url.canonicalKey,
						k->new MutableLinkGroup(link.url));
				group.addOccurrence(wrapper, contentId, wrapperTimeMillis, link.card);
			}
		}

		List<LinkGroup> multi=new ArrayList<>();
		List<LinkGroup> single=new ArrayList<>();
		for(MutableLinkGroup mg:groupsByKey.values()){
			LinkGroup built=mg.build();
			if(built.getUniqueSharerCount()>=2){
				multi.add(built);
			}else{
				single.add(built);
			}
		}

		multi.sort((a, b)->{
			int cmp=Integer.compare(b.getUniqueSharerCount(), a.getUniqueSharerCount());
			if(cmp!=0)
				return cmp;
			cmp=Integer.compare(b.posts.size(), a.posts.size());
			if(cmp!=0)
				return cmp;
			return Long.compare(b.latestActivityMillis, a.latestActivityMillis);
		});

		single.sort(Comparator.comparingLong((LinkGroup g)->g.latestActivityMillis).reversed());

		return new Result(multi, single);
	}

	private static Set<String> buildExcludedKeys(Status wrapper, Status content){
		Set<String> excluded=new HashSet<>();
		addExcludedKey(excluded, wrapper.url);
		addExcludedKey(excluded, wrapper.uri);
		addExcludedKey(excluded, content.url);
		addExcludedKey(excluded, content.uri);
		if(content.mentions!=null){
			for(Mention m:content.mentions){
				if(m!=null)
					addExcludedKey(excluded, m.url);
			}
		}
		if(content.tags!=null){
			for(Hashtag t:content.tags){
				if(t!=null)
					addExcludedKey(excluded, t.url);
			}
		}
		if(content.quote!=null && content.quote.quotedStatus!=null){
			addExcludedKey(excluded, content.quote.quotedStatus.url);
			addExcludedKey(excluded, content.quote.quotedStatus.uri);
		}
		return excluded;
	}

	private static void addExcludedKey(Set<String> excluded, @Nullable String rawUrl){
		CanonicalUrl canonical=canonicalizeUrl(rawUrl);
		if(canonical!=null)
			excluded.add(canonical.canonicalKey);
	}

	private static String stripMobileSubdomainPrefixes(String host){
		String h=host;
		boolean changed;
		do{
			changed=false;
			for(String prefix:List.of("www.", "m.", "mobile.", "amp.")){
				if(h.startsWith(prefix) && h.indexOf('.', prefix.length())>=0){
					h=h.substring(prefix.length());
					changed=true;
					break;
				}
			}
		}while(changed);
		return h;
	}

	private static String normalizePath(@Nullable String rawPath){
		String path=(rawPath==null || rawPath.isEmpty()) ? "/" : rawPath;
		while(path.length()>1 && path.endsWith("/")){
			path=path.substring(0, path.length()-1);
		}
		String lower=path.toLowerCase(Locale.US);
		if(lower.endsWith("/amp")){
			path=path.substring(0, path.length()-4);
			if(path.isEmpty())
				path="/";
		}
		return path;
	}

	private static boolean isTrackingParameter(@Nullable String name){
		if(name==null || name.isEmpty())
			return false;
		String lower=name.toLowerCase(Locale.US);
		if(TRACKING_PARAMS.contains(lower))
			return true;
		for(String prefix:TRACKING_PREFIXES){
			if(lower.startsWith(prefix))
				return true;
		}
		return false;
	}

	private static boolean isFediverseProfileOrStatusUrl(String url){
		HttpUrl parsed=HttpUrl.parse(url);
		if(parsed==null)
			return false;
		List<String> segments=parsed.pathSegments();
		// HttpUrl returns [""] for root "/"
		if(segments.isEmpty() || (segments.size()==1 && segments.get(0).isEmpty()))
			return false;
		String first=segments.get(0);
		if(first.startsWith("@")){
			if(segments.size()==1 || (segments.size()==2 && segments.get(1).isEmpty()))
				return true;
			// Mastodon status URLs use numeric post IDs in segment 1; Medium uses article slugs
			if(segments.size()==2 && isAllDigits(segments.get(1)))
				return true;
			if(segments.size()==3 && isAllDigits(segments.get(1)) && "embed".equalsIgnoreCase(segments.get(2)))
				return true;
		}
		String lowerFirst=first.toLowerCase(Locale.US);
		if("users".equals(lowerFirst) && segments.size()>=2)
			return true;
		if("tags".equals(lowerFirst) && segments.size()==2 && !segments.get(1).isEmpty())
			return true;
		if("notes".equals(lowerFirst) && segments.size()==2 && !segments.get(1).isEmpty())
			return true;
		if(("notice".equals(lowerFirst) || "objects".equals(lowerFirst)) && segments.size()==2 && !segments.get(1).isEmpty())
			return true;
		return false;
	}

	private static boolean isDirectMediaUrl(String url){
		HttpUrl parsed=HttpUrl.parse(url);
		if(parsed==null)
			return false;
		String lowerPath=parsed.encodedPath().toLowerCase(Locale.US);
		for(String ext:MEDIA_EXTENSIONS){
			if(lowerPath.endsWith(ext))
				return true;
		}
		return false;
	}

	private static boolean isAllDigits(String s){
		if(s==null || s.isEmpty())
			return false;
		for(int i=0;i<s.length();i++){
			char c=s.charAt(i);
			if(c<'0' || c>'9')
				return false;
		}
		return true;
	}

	private static int scoreCard(@Nullable Card c){
		if(c==null)
			return 0;
		boolean hasTitle=c.title!=null && !c.title.trim().isEmpty();
		boolean hasImage=c.image!=null && !c.image.trim().isEmpty();
		if(hasTitle && hasImage)
			return 3;
		if(hasTitle)
			return 2;
		return 1;
	}

	static Card copyCardWithCleanUrl(Card src, String cleanUrl){
		Card copy=new Card();
		copy.url=cleanUrl;
		copy.title=src.title;
		copy.description=src.description!=null ? src.description : "";
		copy.type=src.type!=null ? src.type : Card.Type.LINK;
		copy.authorName=src.authorName;
		copy.authorUrl=src.authorUrl;
		copy.providerName=src.providerName;
		copy.providerUrl=src.providerUrl;
		copy.width=src.width;
		copy.height=src.height;
		copy.image=src.image;
		copy.embedUrl=src.embedUrl;
		copy.blurhash=src.blurhash;
		copy.history=src.history;
		copy.publishedAt=src.publishedAt;
		copy.authorAccount=src.authorAccount;
		copy.authors=src.authors;
		copy.blurhashPlaceholder=src.blurhashPlaceholder;
		return copy;
	}

	static Card buildFallbackCard(String cleanUrl, String displayHost){
		Card card=new Card();
		card.url=cleanUrl;
		card.providerName=displayHost;
		card.type=Card.Type.LINK;
		card.description="";
		card.title=deriveTitleFromUrl(cleanUrl, displayHost);
		return card;
	}

	static String deriveTitleFromUrl(String cleanUrl, String displayHost){
		HttpUrl parsed=HttpUrl.parse(cleanUrl);
		if(parsed==null)
			return displayHost;
		List<String> segments=parsed.pathSegments();
		String candidate="";
		for(int i=segments.size()-1;i>=0;i--){
			String seg=segments.get(i);
			if(seg!=null && !seg.trim().isEmpty()){
				candidate=seg.trim();
				break;
			}
		}
		if(!candidate.isEmpty()){
			String decoded=decodeUrlComponent(candidate);
			// Strip trailing web extensions like .html, .htm, .php, .aspx
			decoded=decoded.replaceFirst("(?i)\\.(html?|php|aspx?)$", "");
			String readable=decoded.replace('-', ' ').replace('_', ' ').replaceAll("\\s+", " ").trim();
			if(containsLetter(readable) && !isAllDigits(decoded)
					&& !"watch".equalsIgnoreCase(readable) && !"index".equalsIgnoreCase(readable)){
				if(Character.isLowerCase(readable.charAt(0))){
					readable=Character.toUpperCase(readable.charAt(0))+readable.substring(1);
				}
				return readable;
			}
		}
		String path=parsed.encodedPath();
		String query=parsed.query();
		StringBuilder fallback=new StringBuilder(displayHost);
		if(path!=null && !path.isEmpty() && !"/".equals(path))
			fallback.append(path);
		if(query!=null && !query.isEmpty())
			fallback.append('?').append(query);
		return fallback.toString();
	}

	private static String decodeUrlComponent(String raw){
		try{
			return URLDecoder.decode(raw, StandardCharsets.UTF_8.name());
		}catch(Exception x){
			return raw;
		}
	}

	private static boolean containsLetter(String s){
		for(int i=0;i<s.length();i++){
			if(Character.isLetter(s.charAt(i)))
				return true;
		}
		return false;
	}

	private static final class QueryParam{
		final String name;
		@Nullable
		final String value;

		QueryParam(String name, @Nullable String value){
			this.name=name;
			this.value=value;
		}
	}

	private static final class MutableLinkGroup{
		final CanonicalUrl primaryUrl;
		final Map<String, AccountEntry> sharersById=new LinkedHashMap<>();
		final Map<String, StatusEntry> postsByContentId=new LinkedHashMap<>();
		Card bestCard;
		int bestCardScore;
		long latestActivityMillis;

		MutableLinkGroup(CanonicalUrl primaryUrl){
			this.primaryUrl=primaryUrl;
		}

		void addOccurrence(Status wrapper, String contentId, long timeMillis, @Nullable Card candidateCard){
			if(timeMillis>latestActivityMillis)
				latestActivityMillis=timeMillis;

			int candidateScore=scoreCard(candidateCard);
			if(candidateScore>bestCardScore){
				bestCard=candidateCard;
				bestCardScore=candidateScore;
			}

			String accountId=wrapper.account.id;
			AccountEntry existingSharer=sharersById.get(accountId);
			if(existingSharer==null){
				sharersById.put(accountId, new AccountEntry(wrapper.account, timeMillis));
			}else if(timeMillis>existingSharer.latestTimeMillis){
				existingSharer.latestTimeMillis=timeMillis;
			}

			StatusEntry existingPost=postsByContentId.get(contentId);
			if(existingPost==null){
				postsByContentId.put(contentId, new StatusEntry(wrapper, timeMillis));
			}else{
				// Prefer the non-reblog original post if both original and boost appear
				boolean existingIsOriginal=existingPost.status.reblog==null;
				boolean candidateIsOriginal=wrapper.reblog==null;
				if(!existingIsOriginal && candidateIsOriginal){
					existingPost.status=wrapper;
					existingPost.sortTimeMillis=Math.max(existingPost.sortTimeMillis, timeMillis);
				}else if(timeMillis>existingPost.sortTimeMillis && existingIsOriginal==candidateIsOriginal){
					existingPost.sortTimeMillis=timeMillis;
				}
			}
		}

		LinkGroup build(){
			List<AccountEntry> sharerEntries=new ArrayList<>(sharersById.values());
			sharerEntries.sort((a, b)->Long.compare(b.latestTimeMillis, a.latestTimeMillis));
			List<Account> sharers=new ArrayList<>(sharerEntries.size());
			for(AccountEntry e:sharerEntries){
				sharers.add(e.account);
			}

			List<StatusEntry> postEntries=new ArrayList<>(postsByContentId.values());
			postEntries.sort((a, b)->Long.compare(b.sortTimeMillis, a.sortTimeMillis));
			List<Status> posts=new ArrayList<>(postEntries.size());
			for(StatusEntry e:postEntries){
				posts.add(e.status);
			}

			Card resolvedCard;
			if(bestCard!=null && bestCardScore>=2){
				resolvedCard=copyCardWithCleanUrl(bestCard, primaryUrl.cleanUrl);
			}else{
				resolvedCard=buildFallbackCard(primaryUrl.cleanUrl, primaryUrl.displayHost);
				if(bestCard!=null && bestCard.image!=null && !bestCard.image.trim().isEmpty()){
					resolvedCard.image=bestCard.image;
					resolvedCard.width=bestCard.width;
					resolvedCard.height=bestCard.height;
					resolvedCard.blurhash=bestCard.blurhash;
					resolvedCard.blurhashPlaceholder=bestCard.blurhashPlaceholder;
				}
			}
			// Guarantee non-null url/host for LinkCardHolder
			if(resolvedCard.url==null || HttpUrl.parse(resolvedCard.url)==null){
				resolvedCard.url=primaryUrl.cleanUrl;
			}

			return new LinkGroup(
					primaryUrl.canonicalKey,
					primaryUrl.cleanUrl,
					primaryUrl.displayHost,
					resolvedCard,
					Collections.unmodifiableList(sharers),
					Collections.unmodifiableList(posts),
					latestActivityMillis);
		}
	}

	private static final class AccountEntry{
		final Account account;
		long latestTimeMillis;

		AccountEntry(Account account, long latestTimeMillis){
			this.account=account;
			this.latestTimeMillis=latestTimeMillis;
		}
	}

	private static final class StatusEntry{
		Status status;
		long sortTimeMillis;

		StatusEntry(Status status, long sortTimeMillis){
			this.status=status;
			this.sortTimeMillis=sortTimeMillis;
		}
	}
}
