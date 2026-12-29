package org.joinmastodon.android.api;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.AccountField;
import org.joinmastodon.android.model.Quote;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import okhttp3.Dns;
import okhttp3.OkHttpClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FediScrobbleClientTest{
	@Before
	public void setUp(){
		FediScrobbleClient.clearCaches();
		FediScrobbleClient.resetDiscoveryStatsForTest();
	}
	private static Account accountWithFields(AccountField... fields){
		Account acc=new Account();
		acc.fields=List.of(fields);
		return acc;
	}

	private static AccountField field(String name, String value, boolean verified){
		AccountField f=new AccountField();
		f.name=name;
		f.value=value;
		f.verifiedAt=verified ? Instant.now() : null;
		return f;
	}

	private static Status sampleStatus(StatusPrivacy visibility){
		Status s=new Status();
		s.id="112233";
		s.account=new Account();
		s.account.id="acct-1";
		s.createdAt=Instant.parse("2026-12-08T18:30:00Z");
		s.visibility=visibility;
		return s;
	}

	@Test
	public void discoversFediscrobbleAppUsersAndAtUrls(){
		Account a1=accountWithFields(field("Music", "<a href=\"https://fediscrobble.app/users/jason\" rel=\"me\">fediscrobble.app/users/jason</a>", true));
		FediScrobbleClient.ProfileTarget t1=FediScrobbleClient.discoverProfileTarget(a1, null);
		assertNotNull(t1);
		assertEquals("https://fediscrobble.app", t1.origin);
		assertEquals("jason", t1.handle);
		assertTrue(t1.verified);
		assertEquals("field", t1.source);
		assertEquals("https://fediscrobble.app/api/v1/actors/jason/now-playing", FediScrobbleClient.buildNowPlayingUrl(t1));
		assertEquals("https://fediscrobble.app/api/v1/actors/jason/at", FediScrobbleClient.buildAtUrl(t1));

		Account a2=accountWithFields(field("FediScrobble", "https://fediscrobble.app/@alice", false));
		FediScrobbleClient.ProfileTarget t2=FediScrobbleClient.discoverProfileTarget(a2, null);
		assertNotNull(t2);
		assertEquals("alice", t2.handle);
		assertFalse(t2.verified);
	}

	@Test
	public void discoversProfileFromBioHtmlWhenFieldsAreEmpty(){
		Account acc=new Account();
		acc.fields=Collections.emptyList();
		acc.note="<p>Operator of:<br><a href=\"https://feedecho.net\" rel=\"nofollow noopener\" target=\"_blank\">https://feedecho.net</a></p>"
				+"<p>Admin of:<br><a href=\"https://dmv.community\" rel=\"nofollow noopener\" target=\"_blank\">https://dmv.community</a></p>"
				+"<p>Fediscrobble:<br><a href=\"https://fediscrobble.app/@jcrabapple\" rel=\"nofollow noopener\" target=\"_blank\">https://fediscrobble.app/@jcrabapple</a></p>";

		FediScrobbleClient.ProfileTarget target=FediScrobbleClient.discoverProfileTarget(acc, null, false);
		assertNotNull(target);
		assertEquals("https://fediscrobble.app", target.origin);
		assertEquals("jcrabapple", target.handle);
		assertEquals("bio", target.source);
		assertFalse(target.verified);

		// When requireVerified is true, bio links are ignored because Mastodon only verifies profile fields.
		assertNull(FediScrobbleClient.discoverProfileTarget(acc, null, true));
	}

	@Test
	public void discoversCustomDomainBioLinksOnlyWhenExplicitlyConfigured(){
		Account customBio=new Account();
		customBio.fields=Collections.emptyList();
		customBio.note="<p>FediScrobble:<br><a href=\"https://music.example.org/@alice\">music.example.org/@alice</a></p>";
		// Unconfigured custom domain must be rejected even with a preceding FediScrobble label
		assertNull(FediScrobbleClient.discoverProfileTarget(customBio, null, false));

		// Explicitly configuring the custom origin allows discovery
		FediScrobbleClient.ProfileTarget found=FediScrobbleClient.discoverProfileTarget(customBio, "https://music.example.org", false);
		assertNotNull(found);
		assertEquals("https://music.example.org", found.origin);
		assertEquals("alice", found.handle);
		assertEquals("bio", found.source);

		// Unlabelled Mastodon @handle link in bio must NOT be mistaken for FediScrobble
		Account mastodonBio=new Account();
		mastodonBio.fields=Collections.emptyList();
		mastodonBio.note="<p>Follow me: <a href=\"https://mastodon.example.org/@alice\">@alice</a></p>";
		assertNull(FediScrobbleClient.discoverProfileTarget(mastodonBio, null, false));
	}

	@Test
	public void rejectsUnconfiguredCustomDomainsEvenWithMusicFieldLabels(){
		Account listeningField=accountWithFields(field("Now Playing", "<a href=\"https://spins.example.net/users/bob\">bob</a>", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(listeningField, null, false));
		FediScrobbleClient.ProfileTarget t1=FediScrobbleClient.discoverProfileTarget(listeningField, "https://spins.example.net", false);
		assertNotNull(t1);
		assertEquals("https://spins.example.net", t1.origin);
		assertEquals("bob", t1.handle);

		Account musicField=accountWithFields(field("Music", "https://tracks.example.net/@carol", true));
		assertNull(FediScrobbleClient.discoverProfileTarget(musicField, null, true));
		FediScrobbleClient.ProfileTarget t2=FediScrobbleClient.discoverProfileTarget(musicField, "https://tracks.example.net", true);
		assertNotNull(t2);
		assertEquals("https://tracks.example.net", t2.origin);
		assertEquals("carol", t2.handle);
	}

	@Test
	public void prefersVerifiedFieldAndSupportsCustomInstance(){
		Account acc=accountWithFields(
				field("Music", "<a href=\"https://fediscrobble.app/users/unverified\">link</a>", false),
				field("FediScrobble", "<a href=\"https://scrobble.snakepit.us/users/jason\" rel=\"me\">verified</a>", true)
		);
		FediScrobbleClient.ProfileTarget target=FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us");
		assertNotNull(target);
		assertEquals("https://scrobble.snakepit.us", target.origin);
		assertEquals("jason", target.handle);
		assertTrue(target.verified);
	}

	@Test
	public void respectsRequireVerifiedAndRejectsUnconfiguredFediscrobbleSubdomains(){
		Account unverified=accountWithFields(field("FediScrobble", "https://fediscrobble.snakepit.us/users/jason", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(unverified, null, false));
		assertNotNull(FediScrobbleClient.discoverProfileTarget(unverified, "https://fediscrobble.snakepit.us", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(unverified, "https://fediscrobble.snakepit.us", true));

		Account verifiedSubdomain=accountWithFields(field("Website", "<a href=\"https://fediscrobble.snakepit.us/users/jason\" rel=\"me\">me</a>", true));
		assertNull(FediScrobbleClient.discoverProfileTarget(verifiedSubdomain, null, true));
		FediScrobbleClient.ProfileTarget target=FediScrobbleClient.discoverProfileTarget(verifiedSubdomain, "https://fediscrobble.snakepit.us", true);
		assertNotNull(target);
		assertEquals("https://fediscrobble.snakepit.us", target.origin);
		assertEquals("jason", target.handle);
	}

	@Test
	public void rejectsUntrustedOriginsHttpIpLiteralsLocalHostsAndNonDefaultPorts(){
		Account external=accountWithFields(field("Music", "https://tracker.example.invalid/@viewer", false));
		Account spoofedPrefix=accountWithFields(field("Website", "https://fediscrobble.attacker.example.invalid/@viewer", false));
		Account spoofedSubdomain=accountWithFields(field("Website", "https://evil.fediscrobble.example.invalid/@viewer", false));
		Account loopback=accountWithFields(field("Music", "https://127.0.0.1:8443/@probe", false));
		Account rfc1918=accountWithFields(field("Music", "https://192.168.1.10:8443/@probe", false));
		Account httpLoopback=accountWithFields(field("Music", "http://127.0.0.1:8080/@probe", false));
		Account httpDefaultHost=accountWithFields(field("FediScrobble", "http://fediscrobble.app/@alice", false));
		Account ipv6Loopback=accountWithFields(field("Music", "https://[::1]/@probe", false));
		Account localhost=accountWithFields(field("Music", "https://localhost/@probe", false));
		Account dotLocal=accountWithFields(field("Music", "https://music.local/@probe", false));
		Account nonDefaultPort=accountWithFields(field("FediScrobble", "https://fediscrobble.app:8443/@alice", false));

		assertNull(FediScrobbleClient.discoverProfileTarget(external, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(spoofedPrefix, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(spoofedSubdomain, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(loopback, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(rfc1918, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(httpLoopback, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(httpDefaultHost, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(ipv6Loopback, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(localhost, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(dotLocal, "", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(nonDefaultPort, "", false));

		// www.fediscrobble.app on default HTTPS port canonicalizes to fediscrobble.app
		Account wwwDefault=accountWithFields(field("Website", "https://www.fediscrobble.app/@alice", false));
		FediScrobbleClient.ProfileTarget wwwTarget=FediScrobbleClient.discoverProfileTarget(wwwDefault, "", false);
		assertNotNull(wwwTarget);
		assertEquals("https://fediscrobble.app", wwwTarget.origin);
		assertEquals("alice", wwwTarget.handle);

		// Explicit custom origin with non-default port matches only that exact port
		Account customPortAcc=accountWithFields(field("FediScrobble", "https://scrobble.snakepit.us:8443/@jason", false));
		assertNull(FediScrobbleClient.discoverProfileTarget(customPortAcc, "https://scrobble.snakepit.us", false));
		FediScrobbleClient.ProfileTarget matchedCustomPort=FediScrobbleClient.discoverProfileTarget(customPortAcc, "https://scrobble.snakepit.us:8443", false);
		assertNotNull(matchedCustomPort);
		assertEquals("https://scrobble.snakepit.us:8443", matchedCustomPort.origin);
		assertEquals("jason", matchedCustomPort.handle);
	}

	@Test
	public void normalizeOriginRejectsHttpIpLiteralsAndLocalHosts(){
		assertEquals("https://scrobble.snakepit.us", FediScrobbleClient.normalizeOrigin("https://scrobble.snakepit.us/"));
		assertEquals("https://scrobble.snakepit.us:8443", FediScrobbleClient.normalizeOrigin("https://SCROBBLE.SNAKEPIT.US:8443/"));
		assertNull(FediScrobbleClient.normalizeOrigin("http://scrobble.snakepit.us"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://127.0.0.1:8443"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://192.168.1.10"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://169.254.169.254"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://[::1]:8443"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://localhost"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://sub.localhost"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://server.local"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://router"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://metadata.internal"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://nas.home.arpa"));
		assertNull(FediScrobbleClient.normalizeOrigin("https://printer.localdomain"));
		assertEquals("https://scrobble.snakepit.us", FediScrobbleClient.normalizeOrigin("https://scrobble.snakepit.us."));
		assertNull(FediScrobbleClient.normalizeOrigin("https://user:pass@scrobble.snakepit.us"));
	}

	@Test
	public void sanitizeHttpUrlAndEndpointBuildersEnforceHttpsAndPublicHosts(){
		assertEquals("https://coverartarchive.org/release/1/front.jpg",
				FediScrobbleClient.sanitizeHttpUrl("https://coverartarchive.org/release/1/front.jpg", null));
		assertNull(FediScrobbleClient.sanitizeHttpUrl("http://coverartarchive.org/release/1/front.jpg", null));
		assertNull(FediScrobbleClient.sanitizeHttpUrl("https://127.0.0.1/img.jpg", null));
		assertNull(FediScrobbleClient.sanitizeHttpUrl("https://localhost/img.jpg", null));
		assertNull(FediScrobbleClient.sanitizeHttpUrl("https://router/img.jpg", null));

		assertNull(FediScrobbleClient.buildNowPlayingUrl(new FediScrobbleClient.ProfileTarget("http://fediscrobble.app", "alice")));
		assertNull(FediScrobbleClient.buildNowPlayingUrl(new FediScrobbleClient.ProfileTarget("https://127.0.0.1", "alice")));
		assertNull(FediScrobbleClient.buildAtUrl(new FediScrobbleClient.ProfileTarget("http://fediscrobble.app", "alice")));
		assertNull(FediScrobbleClient.buildAtUrl(new FediScrobbleClient.ProfileTarget("https://localhost", "alice")));
	}

	@Test
	public void okHttpClientDisablesRedirectsAndSafeDnsBlocksNonPublicAddresses() throws Exception{
		OkHttpClient client=FediScrobbleClient.buildClient(new OkHttpClient());
		assertFalse(client.followRedirects());
		assertFalse(client.followSslRedirects());

		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("127.0.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("10.0.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("172.16.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("192.168.1.10")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("169.254.169.254")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("224.0.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("0.0.0.0")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("100.64.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("::1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("fe80::1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("fc00::1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("ff02::1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("198.18.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("192.0.0.1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByName("2001:db8::1")));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByAddress(new byte[]{
				0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 127, 0, 0, 1
		})));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByAddress(new byte[]{
				0, 0x64, (byte) 0xFF, (byte) 0x9B, 0, 0, 0, 0, 0, 0, 0, 0, 127, 0, 0, 1
		})));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByAddress(new byte[]{
				0, 0x64, (byte) 0xFF, (byte) 0x9B, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 169, (byte) 254, (byte) 169, (byte) 254
		})));
		assertTrue(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByAddress(new byte[]{
				0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xFF, (byte) 0xFF, 10, 0, 0, 1
		})));
		assertFalse(FediScrobbleClient.isBlockedInetAddress(InetAddress.getByAddress(new byte[]{
				0, 0x64, (byte) 0xFF, (byte) 0x9B, 0, 0, 0, 0, 0, 0, 0, 0, 93, (byte) 184, (byte) 216, 34
		})));

		InetAddress publicV4=InetAddress.getByName("93.184.216.34");
		InetAddress publicV6=InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946");
		assertFalse(FediScrobbleClient.isBlockedInetAddress(publicV4));
		assertFalse(FediScrobbleClient.isBlockedInetAddress(publicV6));

		Dns safePublicDns=FediScrobbleClient.createSafeDns(host->List.of(publicV4));
		assertEquals(List.of(publicV4), safePublicDns.lookup("fediscrobble.app"));

		Dns rebindingDns=FediScrobbleClient.createSafeDns(host->List.of(publicV4, InetAddress.getByName("127.0.0.1")));
		assertThrows(UnknownHostException.class, ()->rebindingDns.lookup("rebind.example.org"));
	}

	@Test
	public void defaultsFollowingOnlyToTrue(){
		assertTrue(GlobalUserPreferences.fediScrobbleFollowingOnly);
	}

	@Test
	public void ignoresUnrelatedProfileLinks(){
		Account acc=accountWithFields(
				field("Website", "<a href=\"https://jcrabapple.com\" rel=\"me\">blog</a>", true),
				field("Mastodon", "https://dmv.community/@jason", true)
		);
		assertNull(FediScrobbleClient.discoverProfileTarget(acc, FediScrobbleClient.DEFAULT_ORIGIN));
	}

	@Test
	public void checksPostPillEligibilityForDirectMessagesRepliesAndQuotes(){
		Status topLevel=sampleStatus(StatusPrivacy.PUBLIC);
		assertTrue(FediScrobbleClient.isStatusEligibleForPostPill(topLevel, true, true, false));
		assertTrue(FediScrobbleClient.isStatusEligibleForPostPill(topLevel, true, true, true));
		assertFalse(FediScrobbleClient.isStatusEligibleForPostPill(topLevel, false, true, false));
		assertFalse(FediScrobbleClient.isStatusEligibleForPostPill(topLevel, true, false, false));

		// Direct messages must never trigger external post-time lookups
		Status dm=sampleStatus(StatusPrivacy.DIRECT);
		assertFalse(FediScrobbleClient.isStatusEligibleForPostPill(dm, true, true, false));

		// Replies and quotes honor originalPostsOnly
		Status reply=sampleStatus(StatusPrivacy.PUBLIC);
		reply.inReplyToId="998877";
		assertTrue(FediScrobbleClient.isStatusEligibleForPostPill(reply, true, true, false));
		assertFalse(FediScrobbleClient.isStatusEligibleForPostPill(reply, true, true, true));

		Status quotePost=sampleStatus(StatusPrivacy.UNLISTED);
		quotePost.quote=new Quote();
		assertTrue(FediScrobbleClient.isStatusEligibleForPostPill(quotePost, true, true, false));
		assertFalse(FediScrobbleClient.isStatusEligibleForPostPill(quotePost, true, true, true));
	}

	@Test
	public void parsesLiveAndLastPlayedResponses(){
		String liveJson="{\"playing\":true,\"track\":\"New Scream\",\"artist\":\"Turnover\",\"album\":\"Peripheral Vision\",\"cover_url\":\"https://coverartarchive.org/release/123/front-500.jpg\",\"started_at\":null,\"url\":\"https://fediscrobble.app/users/jason\"}";
		FediScrobbleClient.NowPlayingResult live=FediScrobbleClient.parseNowPlayingResponse(liveJson);
		assertNotNull(live);
		assertTrue(live.playing);
		assertEquals("New Scream", live.track);
		assertEquals("Turnover", live.artist);
		assertEquals("Peripheral Vision", live.album);
		assertEquals("https://coverartarchive.org/release/123/front-500.jpg", live.coverUrl);

		String idleJson="{\"playing\":false,\"track\":\"Radio\",\"artist\":\"Alkaline Trio\",\"album\":null,\"cover_url\":null,\"started_at\":\"2026-12-08T10:00:00Z\",\"url\":\"https://fediscrobble.app/users/jason\"}";
		FediScrobbleClient.NowPlayingResult idle=FediScrobbleClient.parseNowPlayingResponse(idleJson);
		assertNotNull(idle);
		assertFalse(idle.playing);
		assertEquals("Radio", idle.track);
		assertNull(idle.album);

		assertNull(FediScrobbleClient.parseNowPlayingResponse("{\"playing\":false,\"track\":null,\"artist\":null}"));
	}

	@Test
	public void parsesBatchAtResponseAndSanitizesUnsafeUrls(){
		FediScrobbleClient.ProfileTarget target=new FediScrobbleClient.ProfileTarget("https://fediscrobble.app", "jcrabapple");
		String batchJson="{"
				+"\"results\":{"
				+"\"2026-12-08T18:30:00Z\":{\"matched\":true,\"live\":false,\"track\":\"Cutting My Fingers Off\",\"artist\":\"Turnover\",\"album\":\"Peripheral Vision\",\"cover_url\":\"https://coverartarchive.org/release/1/front.jpg\",\"url\":\"https://fediscrobble.app/users/jcrabapple\"},"
				+"\"2026-12-08T19:00:00Z\":{\"matched\":false,\"live\":false,\"track\":null,\"artist\":null,\"album\":null,\"cover_url\":null,\"url\":\"https://fediscrobble.app/users/jcrabapple\"},"
				+"\"2026-12-08T19:30:00Z\":{\"matched\":true,\"live\":true,\"track\":\"Dizzy On the Comedown\",\"artist\":\"Turnover\",\"album\":null,\"cover_url\":\"javascript:alert(1)\",\"url\":\"javascript:evil()\"}"
				+"}"
				+"}";

		Map<String, FediScrobbleClient.ListeningTrackResult> results=FediScrobbleClient.parseBatchAtResponse(batchJson, target);
		assertEquals(3, results.size());

		FediScrobbleClient.ListeningTrackResult matched=results.get("2026-12-08T18:30:00Z");
		assertNotNull(matched);
		assertTrue(matched.matched);
		assertFalse(matched.live);
		assertEquals("Cutting My Fingers Off", matched.track);
		assertEquals("Turnover", matched.artist);
		assertEquals("https://coverartarchive.org/release/1/front.jpg", matched.coverUrl);

		assertNull(results.get("2026-12-08T19:00:00Z"));

		FediScrobbleClient.ListeningTrackResult sanitized=results.get("2026-12-08T19:30:00Z");
		assertNotNull(sanitized);
		assertTrue(sanitized.live);
		assertNull(sanitized.coverUrl);
		assertEquals("https://fediscrobble.app/users/jcrabapple", sanitized.url);
	}

	@Test
	public void cachesPositiveAndNegativeDiscoveryResultsPerAccount(){
		Account matching=accountWithFields(
				field("Website", "<a href=\"https://example.org\" rel=\"me\">site</a>", true),
				field("Music", "<a href=\"https://fediscrobble.app/users/jason\" rel=\"me\">fediscrobble</a>", true)
		);
		matching.id="acct-matching";
		matching.note="<p>Just listening to records</p>";

		FediScrobbleClient.ProfileTarget first=FediScrobbleClient.discoverProfileTarget(matching, null, false);
		assertNotNull(first);
		assertEquals("jason", first.handle);
		assertEquals(1L, FediScrobbleClient.getDiscoveryComputeCount());
		long jsoupAfterFirst=FediScrobbleClient.getJsoupParseCount();
		assertEquals(2L, jsoupAfterFirst);

		// Second call must hit the cache with zero recomputation and zero Jsoup parses.
		FediScrobbleClient.ProfileTarget second=FediScrobbleClient.discoverProfileTarget(matching, null, false);
		assertSame(first, second);
		assertEquals(1L, FediScrobbleClient.getDiscoveryComputeCount());
		assertEquals(jsoupAfterFirst, FediScrobbleClient.getJsoupParseCount());

		// Non-matching account must also be cached as an explicit negative result.
		Account nonMatching=accountWithFields(
				field("Website", "<a href=\"https://jcrabapple.com\" rel=\"me\">blog</a>", true),
				field("GitHub", "<a href=\"https://github.com/jcrabapple\">github</a>", false)
		);
		nonMatching.id="acct-none";
		nonMatching.note="<p>Follow me: <a href=\"https://mastodon.example.org/@alice\">@alice</a></p>";

		assertNull(FediScrobbleClient.discoverProfileTarget(nonMatching, null, false));
		assertEquals(2L, FediScrobbleClient.getDiscoveryComputeCount());
		long jsoupAfterNegative=FediScrobbleClient.getJsoupParseCount();
		assertEquals(4L, jsoupAfterNegative);

		assertNull(FediScrobbleClient.discoverProfileTarget(nonMatching, null, false));
		assertEquals(2L, FediScrobbleClient.getDiscoveryComputeCount());
		assertEquals(jsoupAfterNegative, FediScrobbleClient.getJsoupParseCount());
	}

	@Test
	public void invalidatesDiscoveryCacheWhenAccountMetadataOrSettingsChange(){
		Account acc=new Account();
		acc.id="acct-mutable";
		AccountField f=field("Website", "<a href=\"https://scrobble.snakepit.us/users/jason\">link</a>", false);
		acc.fields=new ArrayList<>(List.of(f));
		acc.note="<p>Hello world</p>";

		// Initial miss: Website + non-default host without configuredOrigin -> null
		assertNull(FediScrobbleClient.discoverProfileTarget(acc, null, false));
		assertEquals(1L, FediScrobbleClient.getDiscoveryComputeCount());

		// Changing configuredOrigin produces a cache miss and matches custom host
		FediScrobbleClient.ProfileTarget withOrigin=FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us", false);
		assertNotNull(withOrigin);
		assertEquals("jason", withOrigin.handle);
		assertEquals(2L, FediScrobbleClient.getDiscoveryComputeCount());

		// Equivalent unnormalized origin (trailing slash) hits the same cache entry
		FediScrobbleClient.ProfileTarget withTrailingSlash=FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us/", false);
		assertSame(withOrigin, withTrailingSlash);
		assertEquals(2L, FediScrobbleClient.getDiscoveryComputeCount());

		// Changing requireVerified produces a cache miss and rejects unverified field
		assertNull(FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us", true));
		assertEquals(3L, FediScrobbleClient.getDiscoveryComputeCount());

		// Modifying field.verifiedAt produces a cache miss and now passes requireVerified=true
		f.verifiedAt=Instant.parse("2026-12-08T18:30:00Z");
		FediScrobbleClient.ProfileTarget verifiedTarget=FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us", true);
		assertNotNull(verifiedTarget);
		assertTrue(verifiedTarget.verified);
		assertEquals(4L, FediScrobbleClient.getDiscoveryComputeCount());

		// Modifying field.verifiedAt timestamp itself also misses the cache
		f.verifiedAt=Instant.parse("2026-12-09T18:30:00Z");
		assertNotNull(FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us", true));
		assertEquals(5L, FediScrobbleClient.getDiscoveryComputeCount());

		// Modifying field.name misses the cache, but still rejects unconfigured custom hosts
		f.name="Music";
		assertNull(FediScrobbleClient.discoverProfileTarget(acc, null, true));
		assertEquals(6L, FediScrobbleClient.getDiscoveryComputeCount());

		// Modifying field.value updates the discovered handle for the configured origin
		f.value="<a href=\"https://scrobble.snakepit.us/users/alice\">link</a>";
		FediScrobbleClient.ProfileTarget updatedValue=FediScrobbleClient.discoverProfileTarget(acc, "https://scrobble.snakepit.us", true);
		assertNotNull(updatedValue);
		assertEquals("alice", updatedValue.handle);
		assertEquals(7L, FediScrobbleClient.getDiscoveryComputeCount());

		// Clearing fields and modifying account.note falls back to bio discovery
		acc.fields.clear();
		acc.note="<p>FediScrobble:<br><a href=\"https://fediscrobble.app/@biohandle\">bio</a></p>";
		FediScrobbleClient.ProfileTarget fromBio=FediScrobbleClient.discoverProfileTarget(acc, null, false);
		assertNotNull(fromBio);
		assertEquals("biohandle", fromBio.handle);
		assertEquals("bio", fromBio.source);
		assertEquals(8L, FediScrobbleClient.getDiscoveryComputeCount());

		// Updating account.note again misses the cache and returns the new bio handle
		acc.note="<p>FediScrobble:<br><a href=\"https://fediscrobble.app/@updatedbio\">bio</a></p>";
		FediScrobbleClient.ProfileTarget updatedBio=FediScrobbleClient.discoverProfileTarget(acc, null, false);
		assertNotNull(updatedBio);
		assertEquals("updatedbio", updatedBio.handle);
		assertEquals(9L, FediScrobbleClient.getDiscoveryComputeCount());
	}

	@Test
	public void cachesAccountsWithNullIdUsingContentFingerprint(){
		Account a1=accountWithFields(field("Music", "https://fediscrobble.app/@alice", false));
		Account a2=accountWithFields(field("Music", "https://fediscrobble.app/@alice", false));
		Account a3=accountWithFields(field("Music", "https://fediscrobble.app/@bob", false));

		FediScrobbleClient.ProfileTarget t1=FediScrobbleClient.discoverProfileTarget(a1, null, false);
		FediScrobbleClient.ProfileTarget t2=FediScrobbleClient.discoverProfileTarget(a2, null, false);
		FediScrobbleClient.ProfileTarget t3=FediScrobbleClient.discoverProfileTarget(a3, null, false);

		assertNotNull(t1);
		assertSame(t1, t2);
		assertEquals("alice", t1.handle);
		assertNotNull(t3);
		assertEquals("bob", t3.handle);
		assertEquals(2L, FediScrobbleClient.getDiscoveryComputeCount());
	}

	@Test
	public void clearCachesEmptiesDiscoveryCache(){
		Account acc=accountWithFields(field("FediScrobble", "<a href=\"https://fediscrobble.app/@jason\">me</a>", true));
		acc.id="acct-clear";

		assertNotNull(FediScrobbleClient.discoverProfileTarget(acc, null, false));
		assertEquals(1, FediScrobbleClient.getDiscoveryCacheSize());
		assertEquals(1L, FediScrobbleClient.getDiscoveryComputeCount());

		FediScrobbleClient.clearCaches();
		assertEquals(0, FediScrobbleClient.getDiscoveryCacheSize());

		assertNotNull(FediScrobbleClient.discoverProfileTarget(acc, null, false));
		assertEquals(1, FediScrobbleClient.getDiscoveryCacheSize());
		assertEquals(2L, FediScrobbleClient.getDiscoveryComputeCount());
	}

	@Test
	public void discoveryCacheIsBoundedAtMaxCacheEntries(){
		int total=FediScrobbleClient.MAX_CACHE_ENTRIES+50;
		for(int i=0; i<total; i++){
			Account acc=new Account();
			acc.id="acct-"+i;
			acc.note="<p>Bio "+i+"</p>";
			acc.fields=Collections.emptyList();
			assertNull(FediScrobbleClient.discoverProfileTarget(acc, null, false));
		}
		assertEquals(FediScrobbleClient.MAX_CACHE_ENTRIES, FediScrobbleClient.getDiscoveryCacheSize());
	}

	@Test
	public void extractFirstUrlSkipsJsoupForPlainTextValues(){
		assertEquals("https://fediscrobble.app/@alice", FediScrobbleClient.extractFirstUrl("https://fediscrobble.app/@alice"));
		assertEquals("https://fediscrobble.app/users/bob", FediScrobbleClient.extractFirstUrl("Listen at https://fediscrobble.app/users/bob right now"));
		assertNull(FediScrobbleClient.extractFirstUrl("Just plain text without any url"));
		assertEquals(0L, FediScrobbleClient.getJsoupParseCount());

		assertEquals(
				"https://fediscrobble.app/users/jason",
				FediScrobbleClient.extractFirstUrl("<a href=\"https://fediscrobble.app/users/jason\" rel=\"me\">jason</a>")
		);
		assertEquals(1L, FediScrobbleClient.getJsoupParseCount());
	}

	@Test
	public void discoveryCacheIsThreadSafeUnderConcurrentAccess() throws Exception{
		List<Account> accounts=new ArrayList<>();
		for(int i=0; i<16; i++){
			Account acc=accountWithFields(
					field("Website", "<a href=\"https://example.org/"+i+"\" rel=\"me\">site</a>", true),
					field("FediScrobble", "<a href=\"https://fediscrobble.app/users/user"+i+"\" rel=\"me\">fs</a>", true)
			);
			acc.id="concurrent-"+i;
			accounts.add(acc);
		}

		ExecutorService pool=Executors.newFixedThreadPool(4);
		try{
			List<Callable<Void>> tasks=new ArrayList<>();
			for(int t=0; t<4; t++){
				final int worker=t;
				tasks.add(()->{
					for(int iter=0; iter<200; iter++){
						Account acc=accounts.get((iter+worker)%accounts.size());
						FediScrobbleClient.ProfileTarget target=FediScrobbleClient.discoverProfileTarget(acc, null, false);
						assertNotNull(target);
						assertEquals("user"+((iter+worker)%accounts.size()), target.handle);
						if(worker==0 && iter%50==0)
							FediScrobbleClient.clearCaches();
					}
					return null;
				});
			}
			for(Future<Void> f:pool.invokeAll(tasks)){
				f.get();
			}
		}finally{
			pool.shutdownNow();
		}
	}

	@Test
	public void benchmarkTimelineDiscoveryCacheReducesRuntimeAndJsoupParses(){
		// 40-status timeline across 8 recurring authors (5 statuses per author),
		// mixing verified HTML fields, bio-only matches, and non-matching accounts.
		List<Account> authors=new ArrayList<>();
		for(int i=0; i<8; i++){
			Account acc=new Account();
			acc.id="bench-author-"+i;
			if(i%3==0){
				acc.fields=List.of(
						field("Blog", "<a href=\"https://blog.example.org/u"+i+"\" rel=\"me\">blog</a>", true),
						field("GitHub", "<a href=\"https://github.com/u"+i+"\">github</a>", false),
						field("FediScrobble", "<a href=\"https://fediscrobble.app/users/user"+i+"\" rel=\"me\">fs</a>", true)
				);
				acc.note="<p>Music fan #"+i+"</p>";
			}else if(i%3==1){
				acc.fields=List.of(
						field("Website", "<a href=\"https://site.example.org/u"+i+"\" rel=\"me\">site</a>", true),
						field("Location", "Earth", false)
				);
				acc.note="<p>Bio paragraph one with <a href=\"https://example.org/a\">a link</a></p>"
						+"<p>FediScrobble:   <br>  <a href=\"https://fediscrobble.app/@biouser"+i+"\">https://fediscrobble.app/@biouser"+i+"</a></p>";
			}else{
				acc.fields=List.of(
						field("Website", "<a href=\"https://personal.example.org/u"+i+"\" rel=\"me\">site</a>", true),
						field("Mastodon", "<a href=\"https://mastodon.social/@u"+i+"\">@u"+i+"</a>", false),
						field("Pronouns", "they/them", false)
				);
				acc.note="<p>Just posting updates and photos <a href=\"https://photos.example.org/u"+i+"\">gallery</a></p>";
			}
			authors.add(acc);
		}

		List<Account> timeline40=new ArrayList<>(40);
		for(int i=0; i<40; i++){
			timeline40.add(authors.get(i%authors.size()));
		}

		// Warm up JIT
		for(int w=0; w<20; w++){
			FediScrobbleClient.clearCaches();
			for(Account a:timeline40)
				FediScrobbleClient.discoverProfileTarget(a, null, false);
		}

		// Verify Jsoup parse count on a single 40-status page:
		// Without caching (clearing before each status) vs with caching.
		FediScrobbleClient.clearCaches();
		FediScrobbleClient.resetDiscoveryStatsForTest();
		for(Account a:timeline40){
			FediScrobbleClient.clearCaches();
			FediScrobbleClient.discoverProfileTarget(a, null, false);
		}
		long uncachedJsoupPerPage=FediScrobbleClient.getJsoupParseCount();

		FediScrobbleClient.clearCaches();
		FediScrobbleClient.resetDiscoveryStatsForTest();
		for(Account a:timeline40){
			FediScrobbleClient.discoverProfileTarget(a, null, false);
		}
		long cachedJsoupFirstPage=FediScrobbleClient.getJsoupParseCount();
		assertTrue("Cached page should invoke far fewer Jsoup parses ("+cachedJsoupFirstPage+" vs "+uncachedJsoupPerPage+")",
				cachedJsoupFirstPage<uncachedJsoupPerPage);
		assertEquals(authors.size(), FediScrobbleClient.getDiscoveryComputeCount());

		// A second 40-status pass over the same authors triggers zero Jsoup parses and zero recomputations.
		for(Account a:timeline40){
			FediScrobbleClient.discoverProfileTarget(a, null, false);
		}
		assertEquals(cachedJsoupFirstPage, FediScrobbleClient.getJsoupParseCount());
		assertEquals(authors.size(), FediScrobbleClient.getDiscoveryComputeCount());

		// Measure runtime over 100 pages of 40 statuses each.
		int pages=100;
		long uncachedStart=System.nanoTime();
		for(int p=0; p<pages; p++){
			for(Account a:timeline40){
				FediScrobbleClient.clearCaches();
				FediScrobbleClient.discoverProfileTarget(a, null, false);
			}
		}
		long uncachedNanos=System.nanoTime()-uncachedStart;

		FediScrobbleClient.clearCaches();
		long cachedStart=System.nanoTime();
		for(int p=0; p<pages; p++){
			for(Account a:timeline40){
				FediScrobbleClient.discoverProfileTarget(a, null, false);
			}
		}
		long cachedNanos=System.nanoTime()-cachedStart;

		assertTrue("Cached discovery ("+cachedNanos+" ns) should be faster than uncached ("+uncachedNanos+" ns)",
				cachedNanos<uncachedNanos);
	}
}
