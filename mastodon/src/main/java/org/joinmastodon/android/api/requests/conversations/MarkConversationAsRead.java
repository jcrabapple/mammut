package org.joinmastodon.android.api.requests.conversations;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Conversation;

public class MarkConversationAsRead extends MastodonAPIRequest<Conversation>{
	public MarkConversationAsRead(String id){
		super(HttpMethod.POST, "/conversations/"+id+"/read", Conversation.class);
		setRequestBody(new Object());
	}
}
