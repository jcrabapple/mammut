package org.joinmastodon.android.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.GlobalUserPreferences.ReadLaterService;
import org.joinmastodon.android.fragments.settings.SettingsAboutAppFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Card;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ReadLaterClientTest{

	private static Account makeAccount(String id, String displayName, String username, String acct){
		Account a=new Account();
		a.id=id;
		a.displayName=displayName;
		a.username=username;
		a.acct=acct;
		a.url="https://example.social/@"+username;
		return a;
	}

	private static Status makeStatus(String id, Account account, String htmlContent, Card card, String url){
		Status s=new Status();
		s.id=id;
		s.account=account;
		s.createdAt=Instant.parse("2026-12-12T12:00:00Z");
		s.content=htmlContent;
		s.card=card;
		s.url=url;
		s.uri=url;
		s.mentions=new ArrayList<>();
		s.tags=new ArrayList<>();
		s.mediaAttachments=new ArrayList<>();
		s.emojis=new ArrayList<>();
		return s;
	}

	@Test
	public void urlNormalizationValidatesHttpsAndStripsApiSuffixesForServersWhileKeepingWebhookQueries(){
		assertEquals("https://bookmarks.example.com",
				ReadLaterClient.normalizeServerBaseUrl("https://bookmarks.example.com/"));
		assertEquals("https://bookmarks.example.com",
				ReadLaterClient.normalizeServerBaseUrl("https://bookmarks.example.com/api/bookmarks/"));
		assertEquals("https://hoarder.example.com",
				ReadLaterClient.normalizeServerBaseUrl("https://hoarder.example.com/api/v1/bookmarks"));
		assertEquals("https://warden.example.com",
				ReadLaterClient.normalizeServerBaseUrl("https://warden.example.com/api/v1/links/"));
		assertEquals("https://wallabag.example.com",
				ReadLaterClient.normalizeServerBaseUrl("https://wallabag.example.com/api/entries.json"));
		assertEquals("https://home.example.com:8443/linkding",
				ReadLaterClient.normalizeServerBaseUrl("https://home.example.com:8443/linkding/api/bookmarks/"));

		assertNull(ReadLaterClient.normalizeServerBaseUrl("http://bookmarks.example.com"));
		assertNull(ReadLaterClient.normalizeServerBaseUrl("https://user:pass@bookmarks.example.com"));
		assertNull(ReadLaterClient.normalizeServerBaseUrl("https://bookmarks.example.com?foo=bar"));
		assertNull(ReadLaterClient.normalizeServerBaseUrl("https://bookmarks.example.com#section"));

		assertEquals("https://hooks.example.com/hook?token=secret123&src=mammut",
				ReadLaterClient.normalizeWebhookUrl("https://hooks.example.com/hook?token=secret123&src=mammut"));
		assertNull(ReadLaterClient.normalizeWebhookUrl("http://hooks.example.com/hook?token=1"));
		assertNull(ReadLaterClient.normalizeWebhookUrl("https://user:pass@hooks.example.com/hook"));
		assertNull(ReadLaterClient.normalizeWebhookUrl("https://hooks.example.com/hook#frag"));
	}

	@Test
	public void isConfiguredEnforcesPerServiceRequiredFields(){
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.OFF, "https://bookmarks.example.com", "tok", "", "", "", "", "")));

		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.LINKDING, "https://bookmarks.example.com", "tok", "", "", "", "", "")));
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.LINKDING, "https://bookmarks.example.com", "", "", "", "", "", "")));
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.LINKDING, "http://bookmarks.example.com", "tok", "", "", "", "", "")));

		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.KARAKEEP, "https://keep.example.com", "tok", "", "", "", "", "")));
		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.LINKWARDEN, "https://warden.example.com", "tok", "", "", "", "", "")));

		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.WALLABAG, "https://bag.example.com", "", "cid", "csec", "user", "pass", "")));
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.WALLABAG, "https://bag.example.com", "", "cid", "csec", "user", "", "")));

		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.RAINDROP, "", "raindrop-test-token", "", "", "", "", "")));
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.RAINDROP, "", "", "", "", "", "", "")));

		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.READWISE, "", "readwise-token", "", "", "", "", "")));
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.READWISE, "", "", "", "", "", "", "")));

		assertTrue(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.WEBHOOK, "https://hooks.example.com/save?k=1", "", "", "", "", "", "")));
		assertFalse(ReadLaterClient.isConfigured(new ReadLaterClient.Config(
				ReadLaterService.WEBHOOK, "", "optional-bearer", "", "", "", "", "")));
	}

	@Test
	public void buildsCleanItemWithCommentaryAttributionAndStripsRedundantTrailingUrl(){
		Account author=makeAccount("1", "Mara Voss :blobcat:", "mara", "mara@mastodon.social");
		Card card=new Card();
		card.url="https://example.org/deep-dive?utm_source=mastodon&fbclid=123#top";
		card.title="PostgreSQL Indexing Internals";
		card.type=Card.Type.LINK;

		String html="<p>Essential reading for storage engines.<br/>Section 3 is gold.</p>"
				+"<p><a href=\"https://example.org/deep-dive?utm_source=mastodon&fbclid=123#top\">"
				+"<span class=\"invisible\">https://</span><span class=\"ellipsis\">example.org/deep</span>"
				+"<span class=\"invisible\">-dive</span></a></p>";
		Status status=makeStatus("99", author, html, card, "https://mastodon.social/@mara/99?utm_medium=share");
		status.spoilerText="Database internals";

		ReadLaterClient.ReadLaterItem item=ReadLaterClient.buildItemFromCard(card, status, "#postgres, Engineering");
		assertEquals("https://example.org/deep-dive", item.url);
		assertEquals("example.org/deep-dive", item.canonicalKey);
		assertEquals("PostgreSQL Indexing Internals", item.title);
		assertEquals("Mara Voss", item.authorName);
		assertEquals("@mara@mastodon.social", item.authorHandle);
		assertEquals("https://mastodon.social/@mara/99", item.sourcePostUrl);
		assertEquals("[CW: Database internals]\n\nEssential reading for storage engines.\nSection 3 is gold.", item.commentary);
		assertEquals(List.of("postgres", "Engineering"), item.tags);

		String formatted=ReadLaterClient.buildFormattedNote(item);
		assertEquals(
				"[CW: Database internals]\n\nEssential reading for storage engines.\nSection 3 is gold.\n\n— Mara Voss (@mara@mastodon.social)\nhttps://mastodon.social/@mara/99",
				formatted);

		// URL-only status with no prose commentary -> Shared by attribution + post link
		Status urlOnlyStatus=makeStatus("100", author,
				"<p><a href=\"https://example.org/deep-dive\">https://example.org/deep-dive</a></p>",
				card,
				"https://mastodon.social/@mara/100");
		ReadLaterClient.ReadLaterItem urlOnlyItem=ReadLaterClient.buildItemFromCard(card, urlOnlyStatus, null);
		assertEquals("", urlOnlyItem.commentary);
		assertEquals("Shared by Mara Voss (@mara@mastodon.social)\nhttps://mastodon.social/@mara/100",
				ReadLaterClient.buildFormattedNote(urlOnlyItem));

		// Discover News card without owning status -> blank formatted note
		ReadLaterClient.ReadLaterItem discoverItem=ReadLaterClient.buildItemFromCard(card, null, "");
		assertEquals("", ReadLaterClient.buildFormattedNote(discoverItem));
	}

	@Test
	public void buildsAccuratePayloadsAndHeadersForAllSevenServices(){
		ReadLaterClient.ReadLaterItem item=new ReadLaterClient.ReadLaterItem(
				"https://example.org/article",
				"example.org/article",
				"Great Article",
				"Worth reading before Monday.",
				"Alice",
				"@alice@social.example",
				"https://social.example/@alice/42",
				List.of("tech", "reading"));
		String expectedNote=ReadLaterClient.buildFormattedNote(item);
		Instant fixedNow=Instant.parse("2026-12-13T01:30:00Z");

		// 1. Linkding
		ReadLaterClient.HttpSpec linkding=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.LINKDING, "https://ld.example/sub/api/bookmarks", "ldTok", "", "", "", "", ""),
				item, null, fixedNow);
		assertEquals("POST", linkding.method);
		assertEquals("https://ld.example/sub/api/bookmarks/", linkding.url);
		assertEquals("Token ldTok", linkding.authorizationHeader);
		JsonObject ldBody=JsonParser.parseString(linkding.jsonBody).getAsJsonObject();
		assertEquals("https://example.org/article", ldBody.get("url").getAsString());
		assertEquals("Great Article", ldBody.get("title").getAsString());
		assertEquals(expectedNote, ldBody.get("notes").getAsString());
		assertTrue(ldBody.get("unread").getAsBoolean());
		assertEquals(2, ldBody.getAsJsonArray("tag_names").size());

		// 2. Karakeep (+ tags payload helper)
		ReadLaterClient.HttpSpec karakeep=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.KARAKEEP, "https://kk.example", "kkTok", "", "", "", "", ""),
				item, null, fixedNow);
		assertEquals("https://kk.example/api/v1/bookmarks", karakeep.url);
		assertEquals("Bearer kkTok", karakeep.authorizationHeader);
		JsonObject kkBody=JsonParser.parseString(karakeep.jsonBody).getAsJsonObject();
		assertEquals("link", kkBody.get("type").getAsString());
		assertEquals("https://example.org/article", kkBody.get("url").getAsString());
		assertEquals("Great Article", kkBody.get("title").getAsString());
		assertEquals(expectedNote, kkBody.get("note").getAsString());
		JsonObject kkTags=JsonParser.parseString(ReadLaterClient.buildKarakeepTagsPayload(item.tags)).getAsJsonObject();
		assertEquals("tech", kkTags.getAsJsonArray("tags").get(0).getAsJsonObject().get("tagName").getAsString());

		// 3. Linkwarden
		ReadLaterClient.HttpSpec linkwarden=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.LINKWARDEN, "https://lw.example", "lwTok", "", "", "", "", ""),
				item, null, fixedNow);
		assertEquals("https://lw.example/api/v1/links", linkwarden.url);
		assertEquals("Bearer lwTok", linkwarden.authorizationHeader);
		JsonObject lwBody=JsonParser.parseString(linkwarden.jsonBody).getAsJsonObject();
		assertEquals("Great Article", lwBody.get("name").getAsString());
		assertEquals(expectedNote, lwBody.get("description").getAsString());
		JsonArray lwTags=lwBody.getAsJsonArray("tags");
		assertEquals("tech", lwTags.get(0).getAsJsonObject().get("name").getAsString());

		// 4. Wallabag (never sends "content", sets origin_url & comma tags, + annotation payload)
		ReadLaterClient.HttpSpec wallabag=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.WALLABAG, "https://wb.example", "", "cid", "csec", "u", "p", ""),
				item, "oauthAccessTok", fixedNow);
		assertEquals("https://wb.example/api/entries.json", wallabag.url);
		assertEquals("Bearer oauthAccessTok", wallabag.authorizationHeader);
		JsonObject wbBody=JsonParser.parseString(wallabag.jsonBody).getAsJsonObject();
		assertEquals("https://example.org/article", wbBody.get("url").getAsString());
		assertEquals("Great Article", wbBody.get("title").getAsString());
		assertEquals("https://social.example/@alice/42", wbBody.get("origin_url").getAsString());
		assertEquals("tech,reading", wbBody.get("tags").getAsString());
		assertFalse(wbBody.has("content"));
		JsonObject wbAnn=JsonParser.parseString(ReadLaterClient.buildWallabagAnnotationPayload(expectedNote)).getAsJsonObject();
		assertEquals(expectedNote, wbAnn.get("text").getAsString());

		// 5. Raindrop.io
		ReadLaterClient.HttpSpec raindrop=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.RAINDROP, "", "rdTok", "", "", "", "", ""),
				item, null, fixedNow);
		assertEquals("https://api.raindrop.io/rest/v1/raindrop", raindrop.url);
		assertEquals("Bearer rdTok", raindrop.authorizationHeader);
		JsonObject rdBody=JsonParser.parseString(raindrop.jsonBody).getAsJsonObject();
		assertEquals("https://example.org/article", rdBody.get("link").getAsString());
		assertEquals("Great Article", rdBody.get("title").getAsString());
		assertEquals(expectedNote, rdBody.get("note").getAsString());
		assertTrue(rdBody.has("pleaseParse"));
		assertEquals(2, rdBody.getAsJsonArray("tags").size());

		// 6. Readwise Reader
		ReadLaterClient.HttpSpec readwise=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.READWISE, "", "rwTok", "", "", "", "", ""),
				item, null, fixedNow);
		assertEquals("https://readwise.io/api/v3/save/", readwise.url);
		assertEquals("Token rwTok", readwise.authorizationHeader);
		JsonObject rwBody=JsonParser.parseString(readwise.jsonBody).getAsJsonObject();
		assertEquals("https://example.org/article", rwBody.get("url").getAsString());
		assertEquals("Great Article", rwBody.get("title").getAsString());
		assertEquals(expectedNote, rwBody.get("notes").getAsString());
		assertEquals("Mammut", rwBody.get("saved_using").getAsString());
		assertEquals(2, rwBody.getAsJsonArray("tags").size());

		// 7. Custom Webhook (with optional Bearer omitted + test payload)
		ReadLaterClient.HttpSpec webhookNoAuth=ReadLaterClient.buildSaveRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.WEBHOOK, "https://hooks.example.com/ingest?k=9", "", "", "", "", "", ""),
				item, null, fixedNow);
		assertEquals("https://hooks.example.com/ingest?k=9", webhookNoAuth.url);
		assertNull(webhookNoAuth.authorizationHeader);
		JsonObject whBody=JsonParser.parseString(webhookNoAuth.jsonBody).getAsJsonObject();
		assertEquals("https://example.org/article", whBody.get("url").getAsString());
		assertEquals("Great Article", whBody.get("title").getAsString());
		assertEquals(expectedNote, whBody.get("note").getAsString());
		assertEquals("Worth reading before Monday.", whBody.get("commentary").getAsString());
		assertEquals("Alice", whBody.get("author_name").getAsString());
		assertEquals("@alice@social.example", whBody.get("author_handle").getAsString());
		assertEquals("https://social.example/@alice/42", whBody.get("source_post_url").getAsString());
		assertEquals("Mammut", whBody.get("saved_using").getAsString());
		assertEquals("2026-12-13T01:30:00Z", whBody.get("saved_at").getAsString());

		ReadLaterClient.HttpSpec webhookTest=ReadLaterClient.buildTestRequestSpec(
				new ReadLaterClient.Config(ReadLaterService.WEBHOOK, "https://hooks.example.com/ingest?k=9", "whTok", "", "", "", "", ""),
				null, fixedNow);
		assertEquals("POST", webhookTest.method);
		assertEquals("Bearer whTok", webhookTest.authorizationHeader);
		JsonObject whTestBody=JsonParser.parseString(webhookTest.jsonBody).getAsJsonObject();
		assertTrue(whTestBody.get("test").getAsBoolean());
	}

	@Test
	public void tagParsingDeduplicatesTrimsAndStripsLeadingHashes(){
		assertEquals(List.of("tech", "News", "read-later"),
				ReadLaterClient.parseTags("#tech, News; tech, , ##TECH , read-later "));
		assertTrue(ReadLaterClient.parseTags("  , ; ").isEmpty());
		assertTrue(ReadLaterClient.parseTags(null).isEmpty());
	}

	@Test
	public void secretsAndEndpointsAreExcludedFromSettingsImportExportSchema(){
		assertEquals(ReadLaterService.OFF, GlobalUserPreferences.readLaterService);
		assertFalse(ReadLaterClient.isConfigured());
		assertNotNull(SettingsAboutAppFragment.SettingsSchema.GLOBAL);

		List<String> sensitiveOrPrivateKeys=List.of(
				"readLaterService",
				"readLaterServerUrl",
				"readLaterApiToken",
				"readLaterWallabagClientId",
				"readLaterWallabagClientSecret",
				"readLaterWallabagUsername",
				"readLaterWallabagPassword",
				"readLaterDefaultTags",
				"readLaterShowCardButton",
				"readLaterAlsoBookmark",
				"readLaterTrustUserCerts",
				"readLaterTrustedCertHost",
				"readLaterTrustedCertSha256"
		);
		for(String key:sensitiveOrPrivateKeys){
			assertFalse("Export schema must exclude "+key,
					SettingsAboutAppFragment.SettingsSchema.GLOBAL.containsKey(key));
		}
	}
}
