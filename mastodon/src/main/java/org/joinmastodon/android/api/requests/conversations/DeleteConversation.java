package org.joinmastodon.android.api.requests.conversations;

import org.joinmastodon.android.api.ResultlessMastodonAPIRequest;

public class DeleteConversation extends ResultlessMastodonAPIRequest{
	public DeleteConversation(String id){
		super(HttpMethod.DELETE, "/conversations/"+id);
	}
}
