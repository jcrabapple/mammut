package org.joinmastodon.android.ui;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.fragments.settings.SettingsAboutAppFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Mention;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TopLinksGroupingTest{

	private static Account makeAccount(String id, String username){
		Account a=new Account();
		a.id=id;
		a.username=username;
		a.displayName=username;
		a.acct=username+"@example.social";
		a.url="https://example.social/@"+username;
		return a;
	}

	private static Card makeCard(String url, String title, String image){
		Card c=new Card();
		c.url=url;
		c.title=title;
		c.description="";
		c.type=Card.Type.LINK;
		c.image=image;
		return c;
	}

	private static Status makeStatus(String id, Account account, long epochMillis, Card card, String htmlContent){
		Status s=new Status();
		s.id=id;
		s.account=account;
		s.createdAt=Instant.ofEpochMilli(epochMillis);
		s.url="https://example.social/@"+account.username+"/"+id;
		s.uri="https://example.social/users/"+account.username+"/statuses/"+id;
		s.card=card;
		s.content=htmlContent;
		s.mentions=new ArrayList<>();
		s.tags=new ArrayList<>();
		s.mediaAttachments=new ArrayList<>();
		s.emojis=new ArrayList<>();
		return s;
	}

	private static Status makeBoost(String boostId, Account booster, long epochMillis, Status original){
		Status boost=makeStatus(boostId, booster, epochMillis, null, "");
		boost.reblog=original;
		boost.url=original.url;
		return boost;
	}

	@Test
	public void canonicalizationMergesVariantsAndStripsTrackingWhileKeepingMeaningfulParams(){
		TopLinksGrouping.CanonicalUrl u1=TopLinksGrouping.canonicalizeUrl(
				"http://www.example.com/news/story-one/?utm_source=mastodon&b=2&fbclid=xyz&a=1#section");
		TopLinksGrouping.CanonicalUrl u2=TopLinksGrouping.canonicalizeUrl(
				"https://mobile.example.com/news/story-one/amp/?a=1&ref=share&b=2&gclid=999");
		TopLinksGrouping.CanonicalUrl u3=TopLinksGrouping.canonicalizeUrl(
				"https://m.example.com/news/story-one?b=2&a=1&si=abc&smid=tw-share");
		TopLinksGrouping.CanonicalUrl different=TopLinksGrouping.canonicalizeUrl(
				"https://example.com/news/story-one?id=42&p=7");

		assertNotNull(u1);
		assertNotNull(u2);
		assertNotNull(u3);
		assertNotNull(different);

		assertEquals(u1.canonicalKey, u2.canonicalKey);
		assertEquals(u1.canonicalKey, u3.canonicalKey);
		assertEquals("example.com/news/story-one?a=1&b=2", u1.canonicalKey);
		assertEquals("example.com/news/story-one?id=42&p=7", different.canonicalKey);
		assertTrue(!u1.cleanUrl.contains("utm_source") && !u1.cleanUrl.contains("fbclid") && !u1.cleanUrl.contains("#"));
		assertNull(TopLinksGrouping.canonicalizeUrl("mailto:user@example.com"));
	}

	@Test
	public void youtubeShortAndWatchUrlsMergeIntoSameGroup(){
		Account alice=makeAccount("1", "alice");
		Account bob=makeAccount("2", "bob");

		Status s1=makeStatus("101", alice, 2000L, makeCard("https://youtu.be/abc123?si=xyz", "Talk", "https://i.ytimg.com/vi/abc123/hqdefault.jpg"), "");
		Status s2=makeStatus("102", bob, 1000L, makeCard("https://www.youtube.com/watch?v=abc123&t=45s", "Talk", null), "");

		TopLinksGrouping.Result result=TopLinksGrouping.group(List.of(s1, s2));

		assertEquals(1, result.totalLinkCount);
		assertEquals(1, result.multiSharedCount);
		TopLinksGrouping.LinkGroup group=result.multiShared.get(0);
		assertEquals("youtube.com/watch?v=abc123", group.canonicalKey);
		assertEquals(2, group.getUniqueSharerCount());
		assertEquals(2, group.posts.size());
	}

	@Test
	public void ranksMultiSharerLinksFirstAndDeduplicatesSameAuthorShares(){
		Account alice=makeAccount("1", "alice");
		Account bob=makeAccount("2", "bob");
		Account carol=makeAccount("3", "carol");

		// Alice alone shares linkA twice -> uniqueSharerCount == 1 (must stay singleShared)
		Status a1=makeStatus("201", alice, 5000L, makeCard("https://example.org/linkA", "Link A", null), "");
		Status a2=makeStatus("202", alice, 4000L, makeCard("https://example.org/linkA?utm_medium=social", "Link A", null), "");

		// Alice + Bob share linkB -> uniqueSharerCount == 2
		Status b1=makeStatus("203", alice, 3000L, makeCard("https://example.org/linkB", "Link B", null), "");
		Status b2=makeStatus("204", bob, 2500L, makeCard("https://example.org/linkB", "Link B", null), "");

		// Alice + Bob + Carol share linkC (earlier timestamp, still ranks above 2-sharer linkB)
		Status c1=makeStatus("205", alice, 1000L, makeCard("https://example.org/linkC", "Link C", null), "");
		Status c2=makeStatus("206", bob, 900L, makeCard("https://example.org/linkC", "Link C", null), "");
		Status c3=makeStatus("207", carol, 800L, makeCard("https://example.org/linkC", "Link C", null), "");

		TopLinksGrouping.Result result=TopLinksGrouping.group(List.of(a1, a2, b1, b2, c1, c2, c3));

		assertEquals(2, result.multiShared.size());
		assertEquals(1, result.singleShared.size());
		assertEquals("example.org/linkC", result.multiShared.get(0).canonicalKey);
		assertEquals(3, result.multiShared.get(0).getUniqueSharerCount());
		assertEquals("example.org/linkB", result.multiShared.get(1).canonicalKey);
		assertEquals(2, result.multiShared.get(1).getUniqueSharerCount());
		assertEquals("example.org/linkA", result.singleShared.get(0).canonicalKey);
		assertEquals(1, result.singleShared.get(0).getUniqueSharerCount());
		assertEquals(2, result.singleShared.get(0).posts.size());
	}

	@Test
	public void boostCountsBothSharersWhenEnabledAndExcludesBoostsWhenDisabled(){
		Account alice=makeAccount("1", "alice");
		Account bob=makeAccount("2", "bob");
		Account dave=makeAccount("4", "dave");

		Status original=makeStatus("301", alice, 1000L, makeCard("https://news.example.com/post", "Big News", null), "");
		Status boost=makeBoost("302", bob, 2000L, original);
		Status boostOnlyOriginal=makeStatus("303", dave, 900L, makeCard("https://news.example.com/boost-only", "Boost Only", null), "");
		Status boostOnlyWrapper=makeBoost("304", bob, 2500L, boostOnlyOriginal);

		// With includeBoosts = true:
		TopLinksGrouping.Result withBoosts=TopLinksGrouping.group(List.of(boostOnlyWrapper, boost, original), true);
		assertEquals(1, withBoosts.multiShared.size());
		assertEquals(1, withBoosts.singleShared.size());
		TopLinksGrouping.LinkGroup g=withBoosts.multiShared.get(0);
		assertEquals(2, g.getUniqueSharerCount());
		assertEquals("bob", g.sharers.get(0).id.equals("2") ? "bob" : "alice");
		assertEquals(1, g.posts.size());
		assertSame(original, g.posts.get(0));

		// With includeBoosts = false: boosts are skipped completely
		TopLinksGrouping.Result withoutBoosts=TopLinksGrouping.group(List.of(boostOnlyWrapper, boost, original), false);
		assertEquals(0, withoutBoosts.multiShared.size());
		assertEquals(1, withoutBoosts.singleShared.size());
		assertEquals("news.example.com/post", withoutBoosts.singleShared.get(0).canonicalKey);
		assertEquals(1, withoutBoosts.singleShared.get(0).getUniqueSharerCount());
	}

	@Test
	public void extractsExternalHtmlLinksWithFallbackCardAndIgnoresInternalOrMediaLinks(){
		Account alice=makeAccount("1", "alice");
		String html="<p>Read <a href=\"https://blog.example.dev/2026/my-great-article-2026.html?utm_source=fedi\">this</a> "
				+"cc <a class=\"mention\" href=\"https://other.social/@bob\">@bob</a> "
				+"<a class=\"hashtag\" rel=\"tag\" href=\"https://example.social/tags/java\">#java</a> "
				+"<a href=\"https://flipboard.com/@quartz/quartz-en-espanol\">@quartz-en-espa-ol-quartz</a> "
				+"<a href=\"https://remote.example/topic/rust\">#rustlang</a> "
				+"<a href=\"https://mastodon.social/@Gargron/10987654321\">post</a> "
				+"<a href=\"https://pleroma.example/notice/9f8e7d6c\">pleroma notice</a> "
				+"<a href=\"https://akkoma.example/objects/1234-5678\">akkoma object</a> "
				+"<a href=\"https://cdn.example.dev/photo.jpg\">img</a> "
				+"<a href=\"https://cdn.example.dev/clip.mp4\">vid</a></p>";
		Status s=makeStatus("401", alice, 1000L, null, html);
		Mention m=new Mention();
		m.id="9";
		m.username="bob";
		m.acct="bob@other.social";
		m.url="https://other.social/@bob";
		s.mentions.add(m);
		Hashtag h=new Hashtag();
		h.name="java";
		h.url="https://example.social/tags/java";
		s.tags.add(h);

		TopLinksGrouping.Result result=TopLinksGrouping.group(List.of(s));

		assertEquals(1, result.totalLinkCount);
		TopLinksGrouping.LinkGroup group=result.all.get(0);
		assertEquals("blog.example.dev/2026/my-great-article-2026.html", group.canonicalKey);
		assertNotNull(group.card);
		assertEquals("blog.example.dev", group.card.providerName);
		assertEquals("My great article 2026", group.card.title);
	}

	@Test
	public void prefersCardWithTitleAndImageAndCleansUrlWithoutMutatingSourceCard(){
		Account alice=makeAccount("1", "alice");
		Account bob=makeAccount("2", "bob");
		Account carol=makeAccount("3", "carol");

		Status htmlOnly=makeStatus("501", alice, 3000L, null, "<a href=\"https://example.com/essay\">link</a>");
		Card titleOnly=makeCard("https://example.com/essay", "Title Only", null);
		Status withTitleOnly=makeStatus("502", bob, 2000L, titleOnly, "");
		Card rich=makeCard("https://example.com/essay?utm_source=x&fbclid=123", "Rich Card Title", "https://example.com/thumb.png");
		Status withRich=makeStatus("503", carol, 1000L, rich, "");

		TopLinksGrouping.Result result=TopLinksGrouping.group(List.of(htmlOnly, withTitleOnly, withRich));

		assertEquals(1, result.multiShared.size());
		TopLinksGrouping.LinkGroup g=result.multiShared.get(0);
		assertNotSame(rich, g.card);
		assertEquals("https://example.com/essay", g.card.url);
		assertEquals("https://example.com/essay?utm_source=x&fbclid=123", rich.url);
		assertEquals("Rich Card Title", g.card.title);
		assertEquals("https://example.com/thumb.png", g.card.image);
	}

	@Test
	public void preferencesDefaultOptInFalseNormalizesWindowAndRegistersImportSchema(){
		assertFalse(GlobalUserPreferences.topLinksEnabled);
		assertEquals(12, GlobalUserPreferences.normalizeTopLinksWindowHours(12));
		assertEquals(24, GlobalUserPreferences.normalizeTopLinksWindowHours(24));
		assertEquals(48, GlobalUserPreferences.normalizeTopLinksWindowHours(48));
		assertEquals(24, GlobalUserPreferences.normalizeTopLinksWindowHours(0));
		assertEquals(24, GlobalUserPreferences.normalizeTopLinksWindowHours(36));
		assertEquals(24, GlobalUserPreferences.normalizeTopLinksWindowHours(999));

		assertNotNull(SettingsAboutAppFragment.SettingsSchema.GLOBAL.get("topLinksEnabled"));
		assertNotNull(SettingsAboutAppFragment.SettingsSchema.GLOBAL.get("topLinksWindowHours"));
		assertNotNull(SettingsAboutAppFragment.SettingsSchema.GLOBAL.get("topLinksIncludeBoosts"));
		assertNotNull(SettingsAboutAppFragment.SettingsSchema.GLOBAL.get("topLinksMultiSharerOnly"));
	}
}
