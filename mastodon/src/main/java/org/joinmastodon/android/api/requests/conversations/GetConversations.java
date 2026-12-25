package org.joinmastodon.android.api.requests.conversations;

import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.joinmastodon.android.model.Conversation;

public class GetConversations extends HeaderPaginationRequest<Conversation>{
	public GetConversations(String maxID, int limit){
		this(maxID, null, null, limit);
	}

	public GetConversations(String maxID, String sinceID, String minID, int limit){
		super(HttpMethod.GET, "/conversations", new TypeToken<>(){});
		if(maxID!=null)
			addQueryParameter("max_id", maxID);
		if(sinceID!=null)
			addQueryParameter("since_id", sinceID);
		if(minID!=null)
			addQueryParameter("min_id", minID);
		if(limit>0)
			addQueryParameter("limit", ""+limit);
	}
}
