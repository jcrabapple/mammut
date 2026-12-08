package org.joinmastodon.android.api;

import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.AccountField;
import org.junit.Test;

import java.time.Instant;
import java.util.List;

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

	@Test
	public void discoversFediscrobbleAppUsersAndAtUrls(){
		Account a1=accountWithFields(field("Music", "<a href=\"https://fediscrobble.app/users/jason\" rel=\"me\">fediscrobble.app/users/jason</a>", true));
		FediScrobbleClient.ProfileTarget t1=FediScrobbleClient.discoverProfileTarget(a1, null);
		assertNotNull(t1);
		assertEquals("https://fediscrobble.app", t1.origin);
		assertEquals("jason", t1.handle);
		assertEquals("https://fediscrobble.app/api/v1/actors/jason/now-playing", FediScrobbleClient.buildNowPlayingUrl(t1));

		Account a2=accountWithFields(field("FediScrobble", "https://fediscrobble.app/@alice", false));
		FediScrobbleClient.ProfileTarget t2=FediScrobbleClient.discoverProfileTarget(a2, null);
		assertNotNull(t2);
		assertEquals("alice", t2.handle);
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
}
