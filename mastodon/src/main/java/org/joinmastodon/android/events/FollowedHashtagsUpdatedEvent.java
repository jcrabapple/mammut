package org.joinmastodon.android.events;

public class FollowedHashtagsUpdatedEvent{
	public final String accountID;

	public FollowedHashtagsUpdatedEvent(String accountID){
		this.accountID=accountID;
	}
}
