package org.joinmastodon.android.model;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.joinmastodon.android.api.ObjectValidationException;
import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ConversationModelTest{
	private static final Gson GSON=new GsonBuilder()
			.disableHtmlEscaping()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.create();

	@Test
	public void deserializesConversationWithLastStatus() throws Exception{
		String json="""
				{
					"id": "418450",
					"unread": true,
					"accounts": [
						{
							"id": "1",
							"username": "alice",
							"acct": "alice@example.social",
							"display_name": "Alice",
							"url": "https://example.social/@alice",
							"avatar": "https://example.social/a.png",
							"avatar_static": "https://example.social/a.png",
							"header": "https://example.social/h.png",
							"header_static": "https://example.social/h.png",
							"note": "",
							"created_at": "2020-01-01T00:00:00.000Z"
						}
					],
					"last_status": {
						"id": "10999",
						"created_at": "2026-06-01T12:00:00.000Z",
						"visibility": "direct",
						"content": "<p>Hello there</p>",
						"muted": false,
						"account": {
							"id": "1",
							"username": "alice",
							"acct": "alice@example.social",
							"display_name": "Alice",
							"url": "https://example.social/@alice",
							"avatar": "https://example.social/a.png",
							"avatar_static": "https://example.social/a.png",
							"header": "https://example.social/h.png",
							"header_static": "https://example.social/h.png",
							"note": "",
							"created_at": "2020-01-01T00:00:00.000Z"
						}
					}
				}
				""";

		Conversation c=GSON.fromJson(json, Conversation.class);

		assertEquals("418450", c.getID());
		assertTrue(c.unread);
		assertEquals(1, c.accounts.size());
		assertEquals("Alice", c.formatParticipantNames());
		assertNotNull(c.lastStatus);
		assertEquals("10999", c.lastStatus.id);
		assertEquals(StatusPrivacy.DIRECT, c.lastStatus.visibility);
		assertEquals("1", c.getAccountID());
		assertEquals(Instant.parse("2026-06-01T12:00:00.000Z").getEpochSecond(), c.getSortEpochSeconds());
	}

	@Test
	public void handlesNullLastStatusWithoutCrashing() throws Exception{
		String json="""
				{
					"id": "418451",
					"unread": false,
					"accounts": [
						{
							"id": "2",
							"username": "bob",
							"acct": "bob@example.social",
							"display_name": "",
							"url": "https://example.social/@bob",
							"avatar": "https://example.social/b.png",
							"avatar_static": "https://example.social/b.png",
							"header": "https://example.social/h.png",
							"header_static": "https://example.social/h.png",
							"note": "",
							"created_at": "2020-01-01T00:00:00.000Z"
						}
					],
					"last_status": null
				}
				""";

		Conversation c=GSON.fromJson(json, Conversation.class);

		assertEquals("418451", c.getID());
		assertFalse(c.unread);
		assertNull(c.lastStatus);
		assertEquals("2", c.getAccountID());
		assertEquals("@bob@example.social", c.formatParticipantNames());
		assertEquals(0L, c.getSortEpochSeconds());

		Conversation emptyAccounts=new Conversation();
		emptyAccounts.id="418452";
		emptyAccounts.accounts=Collections.emptyList();
		emptyAccounts.postprocess();
		assertEquals("418452", emptyAccounts.getID());
		assertNull(emptyAccounts.getAccountID());
	}

	@Test(expected=ObjectValidationException.class)
	public void rejectsMissingRequiredId() throws Exception{
		Conversation c=new Conversation();
		c.accounts=Collections.emptyList();
		c.postprocess();
	}

	@Test
	public void formatsMultipleParticipantsWithFallbacks(){
		Account a1=new Account();
		a1.displayName="Alice";
		Account a2=new Account();
		a2.displayName="";
		a2.acct="bob@mastodon.social";
		Account a3=new Account();
		a3.username="carol";

		assertEquals("Alice, @bob@mastodon.social, @carol",
				Conversation.formatParticipantNames(Arrays.asList(a1, null, a2, a3)));
		assertEquals("", Conversation.formatParticipantNames(null));
	}
}
