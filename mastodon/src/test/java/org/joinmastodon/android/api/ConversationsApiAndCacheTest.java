package org.joinmastodon.android.api;

import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.joinmastodon.android.api.requests.conversations.DeleteConversation;
import org.joinmastodon.android.api.requests.conversations.GetConversations;
import org.joinmastodon.android.api.requests.conversations.MarkConversationAsRead;
import org.joinmastodon.android.api.requests.statuses.SetStatusConversationMuted;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.Status;
import org.junit.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ConversationsApiAndCacheTest{
	@Test
	public void conversationApiRequestsHaveExpectedHierarchyAndConstructors() throws Exception{
		assertTrue(HeaderPaginationRequest.class.isAssignableFrom(GetConversations.class));
		assertNotNull(GetConversations.class.getConstructor(String.class, int.class));
		assertNotNull(GetConversations.class.getConstructor(String.class, String.class, String.class, int.class));

		assertTrue(MastodonAPIRequest.class.isAssignableFrom(MarkConversationAsRead.class));
		assertNotNull(MarkConversationAsRead.class.getConstructor(String.class));

		assertTrue(ResultlessMastodonAPIRequest.class.isAssignableFrom(DeleteConversation.class));
		assertNotNull(DeleteConversation.class.getConstructor(String.class));

		assertTrue(MastodonAPIRequest.class.isAssignableFrom(SetStatusConversationMuted.class));
		assertNotNull(SetStatusConversationMuted.class.getConstructor(String.class, boolean.class));
	}

	@Test
	public void cacheHelperCreatesConversationsTableAndCountsUnread(){
		assertEquals(6, CacheController.DB_VERSION);
		String sql=CacheController.ConversationsCacheHelper.CREATE_CONVERSATIONS_TABLE_SQL;
		assertTrue(sql.contains("CREATE TABLE `conversations`"));
		assertTrue(sql.contains("`id`"));
		assertTrue(sql.contains("`json`"));
		assertTrue(sql.contains("`unread`"));
		assertTrue(sql.contains("`time`"));

		Conversation c1=new Conversation();
		c1.id="1";
		c1.unread=true;
		c1.lastStatus=new Status();
		c1.lastStatus.createdAt=Instant.ofEpochSecond(1700000000L);

		Conversation c2=new Conversation();
		c2.id="2";
		c2.unread=false;
		c2.lastStatus=null;

		assertEquals(1700000000L, CacheController.ConversationsCacheHelper.sortEpochSeconds(c1));
		assertEquals(0L, CacheController.ConversationsCacheHelper.sortEpochSeconds(c2));
		assertEquals(0L, CacheController.ConversationsCacheHelper.sortEpochSeconds(null));
		assertEquals(1, CacheController.ConversationsCacheHelper.countUnread(Arrays.asList(c1, c2, null)));
		assertEquals(0, CacheController.ConversationsCacheHelper.countUnread(Collections.emptyList()));
	}

	@Test
	public void markJsonUnreadFalseFlipsUnreadFlag(){
		String before="{\"id\":\"10\",\"unread\":true,\"accounts\":[]}";
		String after=CacheController.ConversationsCacheHelper.markJsonUnreadFalse(before);
		assertEquals("{\"id\":\"10\",\"unread\":false,\"accounts\":[]}", after);
		assertFalse(after.contains("\"unread\":true"));
		assertNull(CacheController.ConversationsCacheHelper.markJsonUnreadFalse(null));
	}
}
