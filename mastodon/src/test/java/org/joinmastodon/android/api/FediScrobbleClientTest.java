package org.joinmastodon.android.api;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.AccountField;
import org.joinmastodon.android.model.Quote;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.junit.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FediScrobbleClientTest{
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
	public void discoversCustomDomainBioLinksOnlyWithImmediatePrecedingLabelHint(){
		Account customBio=new Account();
		customBio.fields=Collections.emptyList();
		customBio.note="<p>FediScrobble:<br><a href=\"https://music.example.org/@alice\">music.example.org/@alice</a></p>";
		FediScrobbleClient.ProfileTarget found=FediScrobbleClient.discoverProfileTarget(customBio, null, false);
		assertNotNull(found);
		assertEquals("https://music.example.org", found.origin);
		assertEquals("alice", found.handle);
		assertEquals("bio", found.source);

		// Unlabelled Mastodon @handle link in bio must NOT be mistaken for FediScrobble
		Account mastodonBio=new Account();
		mastodonBio.fields=Collections.emptyList();
		mastodonBio.note="<p>Follow me: <a href=\"https://mastodon.example.org/@alice\">@alice</a></p>";
		assertNull(FediScrobbleClient.discoverProfileTarget(mastodonBio, null, false));

		// Clause boundary prevents an earlier "FediScrobble" mention from matching a subsequent unrelated link
		Account separatedClauses=new Account();
		separatedClauses.fields=Collections.emptyList();
		separatedClauses.note="<p>FediScrobble: <a href=\"https://example.org/about\">about</a> | <a href=\"https://mastodon.example.org/@alice\">@alice</a></p>";
		assertNull(FediScrobbleClient.discoverProfileTarget(separatedClauses, null, false));
	}

	@Test
	public void discoversExtendedFieldLabelsOnCustomDomains(){
		Account listeningField=accountWithFields(field("Now Playing", "<a href=\"https://spins.example.net/users/bob\">bob</a>", false));
		FediScrobbleClient.ProfileTarget t1=FediScrobbleClient.discoverProfileTarget(listeningField, null, false);
		assertNotNull(t1);
		assertEquals("https://spins.example.net", t1.origin);
		assertEquals("bob", t1.handle);

		Account musicField=accountWithFields(field("Music", "https://tracks.example.net/@carol", true));
		FediScrobbleClient.ProfileTarget t2=FediScrobbleClient.discoverProfileTarget(musicField, null, true);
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
	public void respectsRequireVerifiedAndDiscoversFediscrobbleSubdomains(){
		Account unverified=accountWithFields(field("FediScrobble", "https://fediscrobble.snakepit.us/users/jason", false));
		assertNotNull(FediScrobbleClient.discoverProfileTarget(unverified, null, false));
		assertNull(FediScrobbleClient.discoverProfileTarget(unverified, null, true));

		Account verifiedSubdomain=accountWithFields(field("Website", "<a href=\"https://fediscrobble.snakepit.us/users/jason\" rel=\"me\">me</a>", true));
		FediScrobbleClient.ProfileTarget target=FediScrobbleClient.discoverProfileTarget(verifiedSubdomain, null, true);
		assertNotNull(target);
		assertEquals("https://fediscrobble.snakepit.us", target.origin);
		assertEquals("jason", target.handle);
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
}
