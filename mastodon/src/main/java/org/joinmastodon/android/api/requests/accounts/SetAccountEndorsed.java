package org.joinmastodon.android.api.requests.accounts;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.model.Relationship;

public class SetAccountEndorsed extends MastodonAPIRequest<Relationship>{
	public SetAccountEndorsed(String id, boolean endorsed){
		super(HttpMethod.POST, buildPath(id, endorsed), Relationship.class);
		setRequestBody(new Object());
	}

	static String buildPath(String id, boolean endorsed){
		return "/accounts/"+id+"/"+(endorsed ? "pin" : "unpin");
	}
}
